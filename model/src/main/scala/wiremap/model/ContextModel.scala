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

  // The contexts as the viewer draws them: a group for each context, around its aggregate, commands and events, a group for each external,
  // around its commands, and a node for each job. A context has one aggregate, so the aggregate is the node of the context's id.
  def toModel(model: ContextModel): Model = {
    val contexts  = model.contexts.map(_.declaration).map { c =>
      val members = c.aggregate.toList.map { a =>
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
      } ++ c.commands.map(command) ++ c.events.map(event)
      (members, Group(GroupId(c.id.value), members.map(n => Member(n.id, Nil, n.line)), Nil, c.comments, c.closingComments, c.line))
    }
    val externals = model.externals.map(_.declaration).map { e =>
      val members = e.commands.map(command)
      (members, Group(GroupId(e.id.value), members.map(n => Member(n.id, Nil, n.line)), Nil, e.comments, e.closingComments, e.line))
    }
    val jobs      = model.jobs.map(_.declaration).map(job)
    Model(
      (contexts ++ externals).flatMap(_._1) ++ jobs,
      (contexts ++ externals).map(_._2),
      Nil,
      Nil
    )
  }

  private def command(c: Command): Node =
    Node(NodeKind.Command, c.id, Some(c.name), None, Presence.Built, c.edges, c.comments, c.closingComments, c.line)

  private def event(e: Event): Node =
    Node(NodeKind.Event, e.id, Some(e.name), None, Presence.Built, e.edges, e.comments, e.closingComments, e.line)

  private def job(j: Job): Node =
    Node(NodeKind.Job, j.id, Some(j.name), None, Presence.Built, j.edges, j.comments, j.closingComments, j.line)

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
