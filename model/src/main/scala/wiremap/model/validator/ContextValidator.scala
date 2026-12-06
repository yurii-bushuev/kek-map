package wiremap.model
package validator

import wiremap.model.formatter.Formatter

/**
  * The rules the contexts of a repository MUST meet, read from the contexts alone.
  */
final private[model] class ContextValidator(model: ContextModel) {

  private given Ordering[String] = Formatter.byCodePoint

  // What declares an id of the namespace the contexts share.
  private enum Kind(val what: String) {
    case Context  extends Kind("context")
    case Job      extends Kind("job")
    case External extends Kind("external")
    case Command  extends Kind("command")
    case Event    extends Kind("event")
  }

  // An id of that namespace, with what declares it, where, and the context a command or an event belongs to.
  final private case class Declared(id: NodeId, kind: Kind, file: String, line: Int, context: Option[NodeId])

  // An edge with its file, and the context its source belongs to.
  final private case class Started(edge: Edge, file: String, context: Option[NodeId])

  private val declared: List[Declared] =
    model.contexts.flatMap { f =>
      val c = f.declaration
      Declared(c.id, Kind.Context, f.file, c.line, None) ::
        c.items.flatMap {
          case _: Aggregate => Nil
          case b: Command   => List(Declared(b.id, Kind.Command, f.file, b.line, Some(c.id)))
          case e: Event     => List(Declared(e.id, Kind.Event, f.file, e.line, Some(c.id)))
        }
    } ++
      model.jobs.flatMap(f => List(Declared(f.declaration.id, Kind.Job, f.file, f.declaration.line, None))) ++
      model.externals.flatMap { f =>
        val e = f.declaration
        Declared(e.id, Kind.External, f.file, e.line, None) :: e.commands.map(c => Declared(c.id, Kind.Command, f.file, c.line, None))
      }

  // The first declaration of each id.
  private val byId: Map[NodeId, Declared] = declared.distinctBy(_.id).map(d => d.id -> d).toMap

  // Every edge with its file and the context its source belongs to. Those that name a state of the edge's own aggregate are kept apart
  // from those that reach a declaration of the namespace the contexts share.
  private val started: List[Started] =
    model.contexts.flatMap { f =>
      val c = f.declaration
      c.items.flatMap {
        case _: Aggregate => Nil
        case b: Command   => b.edges.map(Started(_, f.file, Some(c.id)))
        case e: Event     => e.edges.map(Started(_, f.file, Some(c.id)))
      }
    } ++ model.jobs.flatMap(f => f.declaration.edges.map(Started(_, f.file, None)))

  private val edges: List[Started]    = started.filterNot(s => EdgeKind.States.contains(s.edge.kind))
  private val toStates: List[Started] = started.filter(s => EdgeKind.States.contains(s.edge.kind))

  // The ids each edge kind reaches.
  private val reached: Map[EdgeKind, Set[NodeId]] = edges.groupBy(_.edge.kind).map((kind, es) => kind -> es.map(_.edge.target).toSet)

  // The states of each context's aggregate, the only ones its `in`, `from` and `to` lines may name.
  private val states: Map[NodeId, Set[NodeId]] =
    model.contexts.map(f => f.declaration.id -> f.declaration.aggregate.map(_.states.map(_.id)).getOrElse(Nil).toSet).toMap

  def problems: List[Problem] =
    (fileNames ++ declaredTwice ++ model.contexts.flatMap(contextProblems) ++ model.jobs.flatMap(jobProblems) ++
      model.externals.flatMap(externalProblems) ++ edges.flatMap(edgeProblems) ++ toStates.flatMap(stateProblem) ++ orphans)
      .sortBy(p => (p.file, p.line.getOrElse(0)))

  private def at(file: String): (Int, String) => Problem = (line, message) => Problem(file, Some(line), message)

  // Each item whose key was met before, with the line it was first met on.
  private def twice[A, K](items: List[A])(key: A => K, line: A => Int): List[(A, Int)] =
    items
      .foldLeft((Map.empty[K, Int], List.empty[(A, Int)])) { case ((seen, found), item) =>
        seen.get(key(item)) match {
          case Some(first) => (seen, (item, first) :: found)
          case None        => (seen + (key(item) -> line(item)), found)
        }
      }
      ._2
      .reverse

  // A file is named after the id of what it declares.
  private def named[D <: Declaration](directory: String, files: List[ContextFile[D]]): List[Problem] =
    files.flatMap { f =>
      val d        = f.declaration
      val expected = s"$directory/${d.id.value}.txt"
      Option.when(f.file != expected)(Problem(f.file, Some(d.line), s"the file must be `$expected`: it is named after the id it declares")).toList
    }

  private def fileNames: List[Problem] =
    named(Contexts.ContextDirectory, model.contexts) ++ named(Contexts.JobDirectory, model.jobs) ++ named(Contexts.ExternalDirectory, model.externals)

  // An id of the namespace the contexts share is declared once.
  private def declaredTwice: List[Problem] =
    declared
      .foldLeft((Map.empty[NodeId, Declared], List.empty[Problem])) { case ((seen, found), d) =>
        seen.get(d.id) match {
          case Some(first) =>
            val where = if (first.file == d.file) s"on line ${first.line}" else s"in ${first.file}"
            (seen, at(d.file)(d.line, s"`${d.id.value}` is already declared as ${an(first.kind.what)} $where") :: found)
          case None        => (seen + (d.id -> d), found)
        }
      }
      ._2
      .reverse

  // A context has one aggregate and a command; its names, its states, and the edges of its commands and of its events are well formed.
  private def contextProblems(f: ContextFile[Context]): List[Problem] = {
    val c          = f.declaration
    val aggregates = c.items.flatMap { case a: Aggregate => List(a); case _ => Nil }
    val shape      =
      if (aggregates.isEmpty) List(at(f.file)(c.line, s"context `${c.id.value}` has no aggregate"))
      else if (aggregates.lengthIs > 1)
        List(
          at(f.file)(
            c.line,
            s"context `${c.id.value}` declares ${aggregates.length} aggregates, on lines ${aggregates.map(_.line).mkString(", ")}: it has one"
          )
        )
      else Nil
    val commands   = if (c.commands.isEmpty) List(at(f.file)(c.line, s"context `${c.id.value}` has no command")) else Nil
    shape ++ commands ++ c.name.toList.flatMap(Names.problem(c.id, _)).map(at(f.file)(c.line, _)) ++
      aggregates.flatMap { a =>
        a.name.toList.flatMap(Names.problem(a.id, _)).map(at(f.file)(a.line, _)) ++
          a.states.flatMap(s => Names.problem(s.id, s.name).map(at(f.file)(s.line, _))) ++
          a.states
            .filter(_.id == Contexts.NoState)
            .map(s => at(f.file)(s.line, "`none` names the absence of a state, so no state has it as its id")) ++
          twice(a.states)(_.id, _.line).map((s, first) => at(f.file)(s.line, s"state `${s.id.value}` is already listed on line $first"))
      } ++ c.commands.flatMap(c => behaviour(c.id, c.name, c.edges, c.line, f.file)) ++
      c.events.flatMap(e => behaviour(e.id, e.name, e.edges, e.line, f.file) ++ oneDestination(e, f.file))
  }

  // An event moves the aggregate to one state at most: each `to` line after its first, with the line of the first.
  private def oneDestination(e: Event, file: String): List[Problem] =
    twice(e.edges.filter(_.kind == EdgeKind.To))(_.kind, _.line).map((edge, first) =>
      at(file)(edge.line, s"`${e.id.value}` already moves the aggregate to a state on line $first: an event has one `to` line")
    )

  // The name of a command or of an event, and that it lists none of its edges twice.
  private def behaviour(id: NodeId, name: String, edges: List[Edge], line: Int, file: String): List[Problem] =
    Names.problem(id, name).map(at(file)(line, _)).toList ++ listedTwice(id, edges, file)

  // An edge its source lists twice, with the line of the first.
  private def listedTwice(source: NodeId, edges: List[Edge], file: String): List[Problem] =
    twice(edges)(e => (e.kind, e.target), _.line)
      .map((e, first) => at(file)(e.line, s"`${source.value}` already has ${an(s"${e.kind.keyword} edge")} to `${e.target.value}` on line $first"))

  // A job's name, and that it does something: a `call` or a `trigger` line.
  private def jobProblems(f: ContextFile[Job]): List[Problem] = {
    val j     = f.declaration
    val empty = if (j.edges.isEmpty) List(at(f.file)(j.line, s"job `${j.id.value}` has neither a `call` nor a `trigger` line")) else Nil
    empty ++ Names.problem(j.id, j.name).map(at(f.file)(j.line, _)).toList ++ listedTwice(j.id, j.edges, f.file)
  }

  // An external's name, that it has a command, and the names of its commands.
  private def externalProblems(f: ContextFile[External]): List[Problem] = {
    val e     = f.declaration
    val empty = if (e.commands.isEmpty) List(at(f.file)(e.line, s"external `${e.id.value}` has no command")) else Nil
    empty ++ e.name.toList.flatMap(Names.problem(e.id, _)).map(at(f.file)(e.line, _)) ++
      e.commands.flatMap(c => Names.problem(c.id, c.name).map(at(f.file)(c.line, _)))
  }

  // An edge reaches what its kind reaches: an emit an event of its own context, a trigger a command of a context, a create a job, and a
  // call a command of an external.
  private def edgeProblems(s: Started): List[Problem] = {
    val e            = s.edge
    val (need, fits) = rule(e.kind, s.context)
    byId.get(e.target) match {
      case None    => List(at(s.file)(e.line, s"undeclared $need `${e.target.value}`"))
      case Some(d) =>
        if (fits(d)) Nil
        else List(at(s.file)(e.line, s"${an(s"${e.kind.keyword} edge")} cannot target `${e.target.value}`, ${described(d)}"))
    }
  }

  // An `in`, a `from` or a `to` names a state of the aggregate of its own context, or `none`, which is no state. Whether a command's `in`
  // and its events' `from` agree, and whether every state is reached, is left to whoever writes the files.
  private def stateProblem(s: Started): List[Problem] = {
    val e   = s.edge
    val own = s.context.flatMap(states.get).getOrElse(Set.empty)
    if (e.target == Contexts.NoState || own(e.target)) Nil
    else
      byId.get(e.target) match {
        case None    => List(at(s.file)(e.line, s"undeclared state `${e.target.value}`"))
        case Some(d) => List(at(s.file)(e.line, s"`${e.target.value}` is ${described(d)}, not a state of the context's aggregate"))
      }
  }

  // `a` or `an` before a lowercase word, as the word needs.
  private def an(word: String): String = if ("aeiou".contains(word.take(1))) s"an $word" else s"a $word"

  // What an edge's kind reaches, and whether a declaration is it.
  private def rule(kind: EdgeKind, own: Option[NodeId]): (String, Declared => Boolean) = kind match {
    case EdgeKind.Emit                                                        => ("event", d => d.kind == Kind.Event && d.context == own)
    case EdgeKind.Trigger                                                     => ("command", d => d.kind == Kind.Command && d.context.isDefined)
    case EdgeKind.Create                                                      => ("job", d => d.kind == Kind.Job)
    case EdgeKind.Call                                                        => ("command", d => d.kind == Kind.Command && d.context.isEmpty)
    // The kinds of the model file, which no file of the contexts writes: any declared node is taken for their target.
    case EdgeKind.Read | EdgeKind.Write | EdgeKind.Publish | EdgeKind.Consume => ("node", _ => true)
    // Never reached: an edge that names a state is checked against the states of its aggregate, which declare no id of the namespace.
    case EdgeKind.In | EdgeKind.From | EdgeKind.To                            => ("state", _ => false)
  }

  // What an id declares, as a sentence would say it after `, `.
  private def described(d: Declared): String = d.kind match {
    case Kind.Context  => "a context"
    case Kind.Job      => "a job"
    case Kind.External => "an external"
    case Kind.Command  => d.context.fold("a command of an external")(c => s"a command of the context `$c`")
    case Kind.Event    => d.context.fold("an event")(c => s"an event of the context `$c`")
  }

  // What nothing reaches: an event no command emits, a job no event creates, and a command of an external no job calls.
  private def orphans: List[Problem] =
    declared.collect {
      case d if d.kind == Kind.Event && !reached.getOrElse(EdgeKind.Emit, Set.empty)(d.id)                        =>
        at(d.file)(d.line, s"event `${d.id.value}` is emitted by no command")
      case d if d.kind == Kind.Job && !reached.getOrElse(EdgeKind.Create, Set.empty)(d.id)                        =>
        at(d.file)(d.line, s"job `${d.id.value}` is created by no event")
      case d if d.kind == Kind.Command && d.context.isEmpty && !reached.getOrElse(EdgeKind.Call, Set.empty)(d.id) =>
        at(d.file)(d.line, s"`${d.id.value}` is called by no job: a command of an external has no use on its own")
    }
}
