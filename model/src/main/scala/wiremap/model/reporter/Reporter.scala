package wiremap.model
package reporter

import wiremap.model.differ.Differ
import wiremap.model.formatter.Formatter

private[model] object Reporter {

  def apply(base: Model, baseEvidence: Evidence, head: Model, headEvidence: Evidence): String = {
    val diff   = Differ(base, head)
    val before = Anchors(baseEvidence)
    val after  = Anchors(headEvidence)

    val nodes  = flat(
      diff.nodes.added.map(n => Item(Formatter.nodeLine(n), after.node(n.id))),
      diff.nodes.removed.map(n => Item(Formatter.nodeLine(n), before.node(n.id))),
      diff.nodes.changed.map(c => Item(Formatter.nodeLine(c.head), nodeChanges(c.base, c.head) ++ after.node(c.head.id)))
    )
    val edges  = List(
      "Added"   -> diff.edges.added.map(e => Item(edgeLine(e), after.edge(e))),
      "Removed" -> diff.edges.removed.map(e => Item(edgeLine(e), before.edge(e))),
      "Changed" -> diff.edges.changed.map(c => Item(edgeLine(c.head), edgeChanges(c.base.edge, c.head.edge) ++ after.edge(c.head)))
    ).filter(_._2.nonEmpty).flatMap((title, items) => List(List(s"### $title"), listed(items)))
    val groups = flat(
      diff.groups.added.map(g => Item(groupLine(g), groupItems(g) ++ after.group(g.id))),
      diff.groups.removed.map(g => Item(groupLine(g), groupItems(g) ++ before.group(g.id))),
      diff.groups.changed.map(c => Item(groupLine(c.head), groupChanges(c.base, c.head) ++ after.group(c.head.id)))
    )
    val rules  = flat(diff.rules.added.map(r => Item(Formatter.rule(r), Nil)), diff.rules.removed.map(r => Item(Formatter.rule(r), Nil)), Nil)

    val movedNodes  = kept(head.nodes, diff.nodes)(_.id).flatMap(n => moved(Formatter.nodeLine(n), before.node(n.id), after.node(n.id)))
    val movedEdges  = kept(Differ.edges(head), diff.edges)(Differ.edgeKey).flatMap(e => moved(edgeLine(e), before.edge(e), after.edge(e)))
    val movedGroups = kept(head.groups, diff.groups)(_.id).flatMap(g => moved(groupLine(g), before.group(g.id), after.group(g.id)))
    val anchors     = movedNodes ++ movedEdges ++ movedGroups

    val counts   = List(
      changes(diff.nodes, "node", "nodes"),
      changes(diff.edges, "edge", "edges"),
      changes(diff.groups, "group", "groups"),
      changes(Changes(diff.rules.added, diff.rules.removed, Nil), "rule", "rules")
    ).filter(_.nonEmpty).map(_.mkString(", "))
    val movedOn  = enumerate(List(noun(movedNodes, "node", "nodes"), noun(movedEdges, "edge", "edges"), noun(movedGroups, "group", "groups")).flatten)
    val summary  =
      if (counts.nonEmpty) (counts ++ Option.when(anchors.nonEmpty)(s"anchors moved on $movedOn")).mkString("", "; ", ".")
      else if (anchors.nonEmpty) s"No architecture change. Anchors moved on $movedOn."
      else "No architecture change."
    val sections =
      List("Nodes" -> nodes, "Edges" -> edges, "Groups" -> groups, "Rules" -> rules, "Anchors moved" -> List(listed(anchors)))
        .filter(_._2.exists(_.nonEmpty))
        .flatMap((title, blocks) => List(s"## $title") :: blocks)
    (List("# Architecture change") :: List(summary) :: sections).map(_.mkString("\n")).mkString("", "\n\n", "\n")
  }

  // An item of the report in model syntax, followed by its changes and anchors, each on a line of its own.
  final private case class Item(line: String, details: List[String])

  private def listed(items: List[Item], prefix: String = ""): List[String] =
    items.flatMap(i => s"- $prefix${code(i.line)}" :: i.details.map(d => s"  - $d"))

  // A section that lists its added, removed and changed items in one list.
  private def flat(added: List[Item], removed: List[Item], changed: List[Item]): List[List[String]] =
    List(listed(added, "added ") ++ listed(removed, "removed ") ++ listed(changed, "changed "))

  // The head's items that the base has too and that the head doesn't change, since a change already lists the head's anchors.
  private def kept[A, K](head: List[A], changes: Changes[A])(key: A => K): List[A] = {
    val inDiff = (changes.added ++ changes.changed.map(_.head)).map(key).toSet
    head.distinctBy(key).filterNot(a => inDiff(key(a)))
  }

  private def changes[A](c: Changes[A], one: String, many: String): List[String] =
    List("added" -> c.added, "removed" -> c.removed, "changed" -> c.changed).flatMap((what, items) => noun(items, one, many).map(n => s"$n $what"))

  private def noun(items: List[?], one: String, many: String): Option[String] =
    items.size match {
      case 0 => None
      case 1 => Some(s"1 $one")
      case n => Some(s"$n $many")
    }

  private def enumerate(parts: List[String]): String = parts.reverse match {
    case Nil          => ""
    case last :: Nil  => last
    case last :: rest => s"${rest.reverse.mkString(", ")} and $last"
  }

  private def edgeLine(e: EdgeOf): String = s"${e.source.value} ${Formatter.edgeLine(e.edge)}"

  private def groupLine(g: Group): String = s"group ${g.id.value}"

  private def groupItems(g: Group): List[String] =
    List("members" -> g.members.map(_.node.value), "groups" -> g.groups.map(_.group.value)).collect {
      case (label, items) if items.nonEmpty => s"$label: ${code(list(items))}"
    }

  private def moved(line: String, base: List[String], head: List[String]): Option[Item] = {
    val removed = base.distinct.filterNot(head.contains)
    val added   = head.distinct.filterNot(base.contains)
    Option.when(removed.nonEmpty || added.nonEmpty)(Item(line, removed.map(a => s"removed $a") ++ added.map(a => s"added $a")))
  }

  private def nodeChanges(base: Node, head: Node): List[String] =
    List(
      change("kind", Some(base.kind.keyword), Some(head.kind.keyword)),
      change("name", base.name, head.name),
      change("tech", base.tech, head.tech),
      change("presence", Some(presence(base.presence)), Some(presence(head.presence)))
    ).flatten

  private def presence(p: Presence): String = p match {
    case Presence.Built   => "built"
    case Presence.Outside => "outside"
    case Presence.Planned => "planned"
  }

  private def edgeChanges(base: Edge, head: Edge): List[String] =
    List(
      change("presence", Some(edgePresence(base)), Some(edgePresence(head))),
      change("via", base.via, head.via)
    ).flatten

  private def edgePresence(e: Edge): String = if (e.planned) "planned" else "built"

  private def groupChanges(base: Group, head: Group): List[String] =
    List(
      listChange("members", base.members.map(_.node.value), head.members.map(_.node.value)),
      listChange("groups", base.groups.map(_.group.value), head.groups.map(_.group.value))
    ).flatten

  private def change(label: String, base: Option[String], head: Option[String]): Option[String] =
    Option.when(base != head)(s"$label: ${base.fold("none")(code)} → ${head.fold("none")(code)}")

  // Lists are compared as sets, as the model diff compares them.
  private def listChange(label: String, base: List[String], head: List[String]): Option[String] =
    change(label, Option.when(base.nonEmpty)(list(base)), Option.when(head.nonEmpty)(list(head)))
      .filter(_ => base.toSet != head.toSet)

  private def list(items: List[String]): String = items.distinct.sorted(using Formatter.byCodePoint).mkString(", ")

  // A Markdown code span that holds any text: its fence is longer than any run of backticks in the text, and it is padded with a space when
  // the text starts or ends with a backtick, or with a space at both ends, which the span would otherwise strip.
  private def code(text: String): String = {
    val longest = "`+".r.findAllIn(text).map(_.length).maxOption.getOrElse(0)
    val fence   = "`" * (longest + 1)
    val pad     = if (text.startsWith("`") || text.endsWith("`") || (text.startsWith(" ") && text.endsWith(" "))) " " else ""
    s"$fence$pad$text$pad$fence"
  }

  // The anchors of each item, as code spans in the evidence syntax: a node's own and tech anchors, an edge's, a group's own and member anchors.
  final private class Anchors(evidence: Evidence) {

    private val nodes  = evidence.nodes.groupBy(_.id)
    private val groups = evidence.groups.groupBy(_.id)

    def node(id: NodeId): List[String] =
      nodes
        .getOrElse(id, Nil)
        .flatMap(b => b.own.map(a => Formatter.proof(a.proof)) ++ b.tech.map(t => s"on ${t.tech} ${Formatter.proof(t.anchor.proof)}"))
        .map(code)

    def edge(e: EdgeOf): List[String] =
      nodes
        .getOrElse(e.source, Nil)
        .flatMap(_.edges)
        .filter(a => a.kind == e.edge.kind && a.target == e.edge.target)
        .map(a => code(Formatter.proof(a.anchor.proof)))

    def group(id: GroupId): List[String] =
      groups
        .getOrElse(id, Nil)
        .flatMap(b => b.own.map(a => Formatter.proof(a.proof)) ++ b.members.map(m => s"member ${m.node.value} ${Formatter.proof(m.anchor.proof)}"))
        .map(code)
  }
}
