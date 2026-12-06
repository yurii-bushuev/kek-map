package wiremap.model

import wiremap.model.formatter.ContextFormatter
import wiremap.model.parser.{ContextParser, Lexer, Parser}
import wiremap.model.validator.ContextValidator

/**
  * What a context file declares: a context, a job or an external, each named by the id on its head line.
  */
sealed trait Declaration {
  def id: NodeId
  def line: Int
}

/**
  * What a context declares: its aggregate, a command or an event.
  */
sealed trait ContextItem

/**
  * A file under `wiremap/` that declares a context, a job or an external, with the comments after the declaration.
  */
final case class ContextFile[+D <: Declaration](file: String, declaration: D, trailingComments: List[String])

/**
  * The context files of a repository, by what they declare.
  */
final case class ContextModel(
  contexts: List[ContextFile[Context]],
  jobs: List[ContextFile[Job]],
  externals: List[ContextFile[External]]
) {

  // Every file, the contexts first, then the jobs, then the externals.
  def files: List[ContextFile[Declaration]] = contexts ++ jobs ++ externals
}

/**
  * A bounded context: the behaviour of one aggregate, told by its commands and its events.
  */
final case class Context(
  id: NodeId,
  name: Option[String],
  items: List[ContextItem],
  comments: List[String],
  closingComments: List[String],
  line: Int
) extends Declaration {

  // The first aggregate the context declares, when it declares one.
  def aggregate: Option[Aggregate] = items.flatMap { case a: Aggregate => List(a); case _ => Nil }.headOption

  // The context's commands, in the order it declares them.
  def commands: List[Command] = items.flatMap { case c: Command => List(c); case _ => Nil }

  // The context's events, in the order it declares them.
  def events: List[Event] = items.flatMap { case e: Event => List(e); case _ => Nil }
}

/**
  * The aggregate of a context, with its states when it has any.
  */
final case class Aggregate(
  id: NodeId,
  name: Option[String],
  states: List[State],
  comments: List[String],
  closingComments: List[String],
  line: Int
) extends ContextItem

/**
  * A state of an aggregate.
  */
final case class State(id: NodeId, name: String, comments: List[String], line: Int)

/**
  * A command applied to the aggregate of its context, or, in an external, a command of that external's API.
  */
final case class Command(
  id: NodeId,
  name: String,
  edges: List[Edge],
  comments: List[String],
  closingComments: List[String],
  line: Int
) extends ContextItem

/**
  * An event a command of its context emits.
  */
final case class Event(
  id: NodeId,
  name: String,
  edges: List[Edge],
  comments: List[String],
  closingComments: List[String],
  line: Int
) extends ContextItem

/**
  * Deferred work that belongs to a service, which an event creates.
  */
final case class Job(
  id: NodeId,
  name: String,
  service: NodeId,
  after: Option[String],
  edges: List[Edge],
  comments: List[String],
  closingComments: List[String],
  line: Int
) extends Declaration

/**
  * A system outside the repository that the contexts use, told by the commands of its API.
  */
final case class External(
  id: NodeId,
  name: Option[String],
  commands: List[Command],
  comments: List[String],
  closingComments: List[String],
  line: Int
) extends Declaration

/**
  * Parses, formats, validates and draws the contexts of a repository, as `skills/wiremap/format.md` describes them.
  */
object Contexts {

  val ContextDirectory: String  = "wiremap/context"
  val JobDirectory: String      = "wiremap/job"
  val ExternalDirectory: String = "wiremap/external"

  def parseContext(file: String, text: String): Either[List[Problem], ContextFile[Context]] =
    declared(file, text, ContextParser.contextTop)

  def parseJob(file: String, text: String): Either[List[Problem], ContextFile[Job]] =
    declared(file, text, ContextParser.jobTop)

  def parseExternal(file: String, text: String): Either[List[Problem], ContextFile[External]] =
    declared(file, text, ContextParser.externalTop)

  def format(file: ContextFile[? <: Declaration]): String = ContextFormatter.file(file)

  def validate(model: ContextModel): List[Problem] = ContextValidator(model).problems

  // What an `in`, a `from` or a `to` line names when there is no state, as for the command that creates the aggregate.
  val NoState: NodeId = NodeId("none")

  // The id of the node a state is drawn as: the id of the aggregate's node, a dot, and the state's own id, which is local to the aggregate.
  def stateId(context: NodeId, state: NodeId): NodeId = NodeId(s"${context.value}.${state.value}")

  // The contexts as the viewer draws them: a group for each context, around its aggregate, its commands and its events and a group of its
  // own for the states of its aggregate, a group for each external, around its commands, and a node for each job. A context has one
  // aggregate, so the aggregate is the node of the context's id, and each of its states a node under `stateId`. An edge that names a
  // state reaches the node of that state, and one that names `NoState` is drawn by nothing.
  def toModel(model: ContextModel): Model = {
    val contexts  = model.contexts.map(_.declaration).map { c =>
      val holder   = c.aggregate.map { a =>
        Node(
          NodeKind.Aggregate,
          c.id,
          a.name.orElse(c.name).orElse(Some(a.id.value)),
          None,
          Presence.Built,
          Nil,
          a.comments,
          a.closingComments,
          a.line
        )
      }
      val states   = c.aggregate.toList.flatMap(_.states).map { s =>
        Node(NodeKind.State, stateId(c.id, s.id), Some(s.name), None, Presence.Built, Nil, s.comments, Nil, s.line)
      }
      val commands = c.commands.map(command(_, Some(c.id)))
      val events   = c.events.map(event(_, Some(c.id)))
      val members  = holder.toList ++ commands ++ events
      // The states, around the aggregate that holds them, in a region of its own inside the context's.
      val inner    = Option.when(states.nonEmpty)(
        Group(GroupId(s"${c.id.value}.states"), (holder.toList ++ states).map(n => Member(n.id, Nil, n.line)), Nil, Nil, Nil, c.line)
      )
      val context  = Group(
        GroupId(c.id.value),
        members.map(n => Member(n.id, Nil, n.line)),
        inner.map(g => InnerGroup(g.id, Nil, g.line)).toList,
        c.comments,
        c.closingComments,
        c.line
      )
      (members ++ states, context :: inner.toList)
    }
    val externals = model.externals.map(_.declaration).map { e =>
      val members = e.commands.map(command(_, None))
      val group   = Group(GroupId(e.id.value), members.map(n => Member(n.id, Nil, n.line)), Nil, e.comments, e.closingComments, e.line)
      (members, List(group))
    }
    val jobs      = model.jobs.map(_.declaration).map(job)
    Model(
      (contexts ++ externals).flatMap(_._1) ++ jobs,
      (contexts ++ externals).flatMap(_._2),
      Nil,
      Nil
    )
  }

  // A command with the edges the viewer draws: those that name a state reach the nodes of those states of the context `own`, which an
  // external's command has none of.
  private def command(c: Command, own: Option[NodeId]): Node =
    Node(NodeKind.Command, c.id, Some(c.name), None, Presence.Built, c.edges.flatMap(drawn(_, own)), c.comments, c.closingComments, c.line)

  private def event(e: Event, own: Option[NodeId]): Node =
    Node(NodeKind.Event, e.id, Some(e.name), None, Presence.Built, e.edges.flatMap(drawn(_, own)), e.comments, e.closingComments, e.line)

  private def job(j: Job): Node =
    Node(NodeKind.Job, j.id, Some(j.name), None, Presence.Built, j.edges, j.comments, j.closingComments, j.line)

  // An edge as the viewer draws it, which is the edge itself but for one that names a state: that reaches the node of the state under the
  // id of its context's, or is left out when it names `NoState`.
  private def drawn(e: Edge, own: Option[NodeId]): Option[Edge] =
    if (EdgeKind.States.contains(e.kind)) own.filter(_ => e.target != NoState).map(c => e.copy(target = stateId(c, e.target))) else Some(e)

  // Reads a file that declares one thing: the file's first line is the declaration's head, and any other line at its level starts another.
  private def declared[D <: Declaration](
    file: String,
    text: String,
    top: Parser.Line => Either[String, Parser.Top[D]]
  ): Either[List[Problem], ContextFile[D]] = {
    var first = true
    val read  = Lexer.parse(
      file,
      text,
      line =>
        if (first) { first = false; top(line) }
        else Left("the file declares one thing, and this line starts another")
    )
    read.flatMap { (declarations, trailing) =>
      declarations match {
        case List(declaration) => Right(ContextFile(file, declaration, trailing))
        case _                 => Left(List(Problem(file, None, "the file declares nothing")))
      }
    }
  }
}
