package wiremap.model
package formatter

private[model] object Formatter {

  // `String#compareTo` compares UTF-16 code units, which orders characters outside the Basic Multilingual Plane differently from code
  // points.
  val byCodePoint: Ordering[String] = (a, b) => CodePoints.compare(CodePoints.of(a), CodePoints.of(b))

  private given Ordering[String] = byCodePoint

  def model(model: Model): String = {
    val nodes  = model.nodes.sortBy(n => (n.kind.ordinal, n.id.value)).flatMap(node)
    val groups = model.groups.sortBy(_.id.value).flatMap(group)
    val rules  = model.rules.map(r => (r, rule(r))).sortBy(_._2).flatMap((r, text) => comments(r.comments, "") :+ text)
    file(List(nodes, groups, rules), model.trailingComments)
  }

  def evidence(evidence: Evidence): String = {
    val nodes  = evidence.nodes.sortBy(n => (n.kind.ordinal, n.id.value)).flatMap { n =>
      val tech  = n.tech.sortBy(_.tech).flatMap(t => anchor(s"on ${t.tech} ", t.anchor))
      val edges = n.edges.sortBy(e => (e.kind.ordinal, e.target.value)).flatMap(e => anchor(s"${e.kind.keyword} ${e.target.value} ", e.anchor))
      block(n.comments, s"${n.kind.keyword} ${n.id.value}", n.own.flatMap(anchor("", _)) ++ tech ++ edges, n.closingComments)
    }
    val groups = evidence.groups.sortBy(_.id.value).flatMap { g =>
      val members = g.members.sortBy(_.node.value).flatMap(m => anchor(s"member ${m.node.value} ", m.anchor))
      block(g.comments, s"group ${g.id.value}", g.own.flatMap(anchor("", _)) ++ members, g.closingComments)
    }
    file(List(nodes, groups), evidence.trailingComments)
  }

  def rule(rule: Rule): String = {
    val kinds      = rule.kinds match {
      case RuleKinds.AnyEdge     => "edge"
      case RuleKinds.Only(kinds) => kinds.sortBy(_.ordinal).map(_.keyword).mkString(", ")
    }
    val from       = clause("from", rule.from.map(_.map(selector)))
    val to         = clause("to", rule.to.map(_.map(selector)))
    val exceptions = rule.exceptions.map(exception).sorted.map(e => s" except $e").mkString
    s"rule no $kinds$from$to$exceptions"
  }

  def proof(proof: Proof): String = proof match {
    case Proof.At(path, snippet) => s"at $path | $snippet"
    case Proof.Known(text)       => s"known | $text"
  }

  def edge(source: NodeId, edge: Edge): String = s"${source.value} ${edge.kind.keyword} ${edge.target.value}"

  private def file(sections: List[List[String]], trailing: List[String]): String = {
    val body  = sections.filter(_.nonEmpty).map(_.mkString("\n")).mkString("\n\n")
    val lines = (if (body.isEmpty) Nil else List(body)) ++ comments(trailing, "")
    if (lines.isEmpty) "" else lines.mkString("", "\n", "\n")
  }

  private[model] def comments(comments: List[String], indent: String): List[String] = comments.map(c => s"$indent#$c")

  private def node(node: Node): List[String] = {
    val edges = node.edges.sortBy(e => (e.kind.ordinal, e.target.value)).flatMap(e => comments(e.comments, "  ") :+ s"  ${edgeLine(e)}")
    modelBlock(node.comments, nodeLine(node), edges, node.closingComments)
  }

  def nodeLine(node: Node): String = {
    val marker = node.presence match {
      case Presence.Built   => ""
      case Presence.Outside => " outside"
      case Presence.Planned => " planned"
    }
    val name   = node.name.fold("")(n => s" as $n")
    val tech   = node.tech.fold("")(t => s" on $t")
    s"${node.kind.keyword} ${node.id.value}$name$tech$marker"
  }

  def edgeLine(edge: Edge): String = {
    val planned = if (edge.planned) " planned" else ""
    val via     = edge.via.map(v => s" via $v").getOrElse("")
    s"${edge.kind.keyword} ${edge.target.value}$planned$via"
  }

  private def group(group: Group): List[String] = {
    val members = group.members.sortBy(_.node.value).flatMap(m => comments(m.comments, "  ") :+ s"  member ${m.node.value}")
    val inner   = group.groups.sortBy(_.group.value).flatMap(g => comments(g.comments, "  ") :+ s"  group ${g.group.value}")
    modelBlock(group.comments, s"group ${group.id.value}", members ++ inner, group.closingComments)
  }

  // A model block keeps its braces when it holds a comment, so that the comment keeps its place.
  private def modelBlock(before: List[String], head: String, lines: List[String], closing: List[String]): List[String] =
    if (lines.isEmpty && closing.isEmpty) comments(before, "") :+ head
    else block(before, head, lines, closing)

  private def block(before: List[String], head: String, lines: List[String], closing: List[String]): List[String] =
    (comments(before, "") :+ s"$head {") ++ lines ++ comments(closing, "  ") :+ "}"

  private def anchor(key: String, anchor: Anchor): List[String] = comments(anchor.comments, "  ") :+ s"  $key${proof(anchor.proof)}"

  private def clause(keyword: String, items: Option[List[String]]): String =
    items.fold("")(_.sorted.mkString(s" $keyword ", ", ", ""))

  def selector(selector: NodeSelector): String = selector match {
    case NodeSelector.Id(id)             => id.value
    case NodeSelector.OfKind(kind, tech) => s"any ${kind.keyword}${tech.fold("")(t => s" on $t")}"
    case NodeSelector.InGroup(group)     => s"group ${group.value}"
  }

  def exception(exception: RuleException): String = exception match {
    case RuleException.From(from, to) => s"from ${from.map(selector).sorted.mkString(", ")}${clause("to", to.map(_.map(selector)))}"
    case RuleException.To(to)         => s"to ${to.map(selector).sorted.mkString(", ")}"
  }
}
