package wiremap.model
package formatter

private[model] object ContextFormatter {

  private given Ordering[String] = Formatter.byCodePoint

  // A file: its declaration, then the comments after it.
  def file(file: ContextFile[? <: Declaration]): String =
    (declaration(file.declaration) ++ Formatter.comments(file.trailingComments, "")).mkString("", "\n", "\n")

  def declaration(declaration: Declaration): List[String] = declaration match {
    case c: Context  => context(c)
    case j: Job      => job(j)
    case e: External => external(e)
  }

  // The aggregate, then the commands by id, then the events by id.
  private def context(c: Context): List[String] = {
    val items = c.aggregate.toList.flatMap(aggregate) ++ c.commands.sortBy(_.id.value).flatMap(command) ++ c.events.sortBy(_.id.value).flatMap(event)
    block(c.comments, s"context ${c.id.value}${named(c.name)}", items, c.closingComments, 0)
  }

  private def aggregate(a: Aggregate): List[String] =
    block(a.comments, s"aggregate ${a.id.value}${named(a.name)}", a.states.sortBy(_.id.value).flatMap(state), a.closingComments, 1)

  private def state(s: State): List[String] = Formatter.comments(s.comments, "    ") :+ s"    state ${s.id.value} as ${s.name}"

  private def command(c: Command): List[String] =
    block(c.comments, s"command ${c.id.value} as ${c.name}", edges(c.edges, 2), c.closingComments, 1)

  private def event(e: Event): List[String] =
    block(e.comments, s"event ${e.id.value} as ${e.name}", edges(e.edges, 2), e.closingComments, 1)

  private def job(j: Job): List[String] =
    block(
      j.comments,
      s"job ${j.id.value} as ${j.name} in ${j.service.value}${j.after.fold("")(a => s" after $a")}",
      edges(j.edges, 1),
      j.closingComments,
      0
    )

  private def external(e: External): List[String] =
    block(e.comments, s"external ${e.id.value}${named(e.name)}", e.commands.sortBy(_.id.value).flatMap(api), e.closingComments, 0)

  private def api(c: Command): List[String] =
    Formatter.comments(c.comments, "  ") :+ s"  command ${c.id.value} as ${c.name}"

  // The edges in the order things happen: the lines that name a state, `in`, `from` then `to`, then a `call`, an `emit`, a `trigger` and a
  // `create`; by target among their kind. On lines indented for a block at `depth`.
  private def edges(edges: List[Edge], depth: Int): List[String] = {
    val rank =
      Map(EdgeKind.In -> 0, EdgeKind.From -> 1, EdgeKind.To -> 2, EdgeKind.Call -> 3, EdgeKind.Emit -> 4, EdgeKind.Trigger -> 5, EdgeKind.Create -> 6)
    edges
      .sortBy(e => (rank.getOrElse(e.kind, rank.size), e.target.value))
      .flatMap(e => Formatter.comments(e.comments, "  " * depth) :+ s"${"  " * depth}${Formatter.edgeLine(e)}")
  }

  private def named(name: Option[String]): String = name.fold("")(n => s" as $n")

  // A block whose head is indented for `depth`: a bare head when it holds nothing, and braces when it holds a comment, so that the
  // comment keeps its place.
  private def block(before: List[String], head: String, lines: List[String], closing: List[String], depth: Int): List[String] = {
    val own = "  " * depth
    if (lines.isEmpty && closing.isEmpty) Formatter.comments(before, own) :+ s"$own$head"
    else (Formatter.comments(before, own) :+ s"$own$head {") ++ lines ++ Formatter.comments(closing, s"$own  ") :+ s"$own}"
  }
}
