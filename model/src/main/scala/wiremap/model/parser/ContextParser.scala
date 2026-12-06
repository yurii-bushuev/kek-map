package wiremap.model
package parser

import fastparse.*
import fastparse.NoWhitespace.*

import wiremap.model.parser.Parser.{end, keywordOf, name, nodeId, opening, run, sp, word}

// The grammar of the lines of a context file, a job file and an external file, after the lexer has removed their indentation.
private[model] object ContextParser {

  type Line = Lexer.Line.Content

  // A context's head line, which opens the block of its aggregate, commands and events.
  def contextTop(line: Line): Either[String, Parser.Top[Context]] = run(line, contextHead(line)(using _))

  // A job's head line.
  def jobTop(line: Line): Either[String, Parser.Top[Job]] = run(line, jobHead(line)(using _))

  // An external's head line.
  def externalTop(line: Line): Either[String, Parser.Top[External]] = run(line, externalHead(line)(using _))

  // `as <name>`, which a command, an event, a job and a state MUST have.
  private def called[$: P]: P[String] = P((sp ~ word("as")).opaque("`as <name>`") ~/ sp ~ name)

  // `as <name>`, which a context, an aggregate and an external MAY have.
  private def named[$: P]: P[String] = P(sp ~ word("as") ~/ sp ~ name)

  // `in <service>`, which a job MUST have.
  private def service[$: P]: P[NodeId] = P((sp ~ word("in")).opaque("`in <service>`") ~/ sp ~ nodeId)

  // What follows `after`, up to the spaces and the `{` that open the job's block, or to the end of the line.
  private def after[$: P]: P[String] = P((!(Parser.open ~ end) ~ AnyChar).rep(1).!).opaque("some text")

  private def contextHead[$: P](line: Line): P[Parser.Top[Context]] =
    P(word("context") ~/ sp ~ nodeId ~ named.? ~ Parser.open ~ end).map { (id, name) =>
      Right(
        Lexer.Block(contextItem, (items: List[ContextItem], closing: List[String]) => Context(id, name, items, line.comments, closing, line.number))
      )
    }

  private def jobHead[$: P](line: Line): P[Parser.Top[Job]] =
    P(
      word("job") ~/ sp ~ nodeId ~ called ~ service ~ (sp ~ word("after") ~/ sp ~ after).? ~ Parser.open.!.? ~ end
    ).map { (id, name, in, waits, opens) =>
      opening(opens, edge(EdgeKind.Call, EdgeKind.Trigger))((edges, closing) => Job(id, name, in, waits, edges, line.comments, closing, line.number))
    }

  private def externalHead[$: P](line: Line): P[Parser.Top[External]] =
    P(word("external") ~/ sp ~ nodeId ~ named.? ~ Parser.open.!.? ~ end).map { (id, name, opens) =>
      opening(opens, externalCommand)((commands, closing) => External(id, name, commands, line.comments, closing, line.number))
    }

  // A line of a context's block: its aggregate, a command or an event, each with a block of its own or without one.
  private def contextItem(line: Line): Either[String, Lexer.Item[ContextItem]] =
    run(line, itemHead(line)(using _))

  private def itemHead[$: P](line: Line): P[Lexer.Item[ContextItem]] =
    P(aggregateHead(line) | commandHead(line) | eventHead(line))

  private def aggregateHead[$: P](line: Line): P[Lexer.Item[ContextItem]] =
    P(word("aggregate") ~/ sp ~ nodeId ~ named.? ~ Parser.open.!.? ~ end).map { (id, name, opens) =>
      def built(states: List[State], closing: List[String]): Aggregate = Aggregate(id, name, states, line.comments, closing, line.number)
      opens.fold[Lexer.Item[ContextItem]](Lexer.Item.One(built(Nil, Nil)))(_ => Lexer.Item.Nested(Lexer.block(state)(built)))
    }

  // A command's block says in which states the command applies, then which events it emits.
  private def commandHead[$: P](line: Line): P[Lexer.Item[ContextItem]] =
    P(word("command") ~/ sp ~ nodeId ~ called ~ Parser.open.!.? ~ end).map { (id, name, opens) =>
      def built(edges: List[Edge], closing: List[String]): Command = Command(id, name, edges, line.comments, closing, line.number)
      opens.fold[Lexer.Item[ContextItem]](Lexer.Item.One(built(Nil, Nil)))(_ =>
        Lexer.Item.Nested(Lexer.block(edge(EdgeKind.In, EdgeKind.Emit))(built))
      )
    }

  // An event's block says from which states it applies, to which one it moves the aggregate, then what it triggers and creates.
  private def eventHead[$: P](line: Line): P[Lexer.Item[ContextItem]] =
    P(word("event") ~/ sp ~ nodeId ~ called ~ Parser.open.!.? ~ end).map { (id, name, opens) =>
      def built(edges: List[Edge], closing: List[String]): Event = Event(id, name, edges, line.comments, closing, line.number)
      opens.fold[Lexer.Item[ContextItem]](Lexer.Item.One(built(Nil, Nil)))(_ =>
        Lexer.Item.Nested(Lexer.block(edge(EdgeKind.From, EdgeKind.To, EdgeKind.Trigger, EdgeKind.Create))(built))
      )
    }

  // `state <id> as <name>`.
  private def state(line: Line): Either[String, State] =
    run(line, stateLine(using _)).map((id, name) => State(id, name, line.comments, line.number))

  private def stateLine[$: P]: P[(NodeId, String)] = P(word("state") ~/ sp ~ nodeId ~ called ~ end)

  // A line that starts with one of the kinds given, which the block of a command, an event or a job reads as an edge. Where a state is
  // named, `none` is read as an id like any other, which the viewer draws by nothing.
  private def edge(kinds: EdgeKind*): Line => Either[String, Edge] = line =>
    run(line, edgeLine(kinds)(using _)).map((kind, target) => Edge(kind, target, planned = false, via = None, line.comments, line.number))

  private def edgeLine[$: P](kinds: Seq[EdgeKind]): P[(EdgeKind, NodeId)] =
    P(keywordOf(kinds.toArray, _.keyword, kinds.map(k => s"`${k.keyword}`").mkString(" or ")) ~/ sp ~ nodeId ~ end)

  // `command <id> as <name>`, a command of an external's API.
  private def externalCommand(line: Line): Either[String, Command] =
    run(line, externalCommandLine(using _)).map((id, name) => Command(id, name, Nil, line.comments, Nil, line.number))

  private def externalCommandLine[$: P]: P[(NodeId, String)] = P(word("command") ~/ sp ~ nodeId ~ called ~ end)
}
