package wiremap.model
package parser

import scala.collection.mutable.ListBuffer

private[model] object Lexer {

  enum Line {

    // A line that is neither blank, a comment nor a closing brace, without its indentation and trailing spaces.
    case Content(number: Int, indent: Int, text: String, comments: List[String])
    case Close(number: Int, comments: List[String])
  }

  final private case class Lexed(lines: List[Line], trailingComments: List[String], problems: List[Problem])

  // What a line of a block reads as: its next item, or the block it opens inside it, whose element becomes that item when it closes.
  enum Item[+I] {
    case One(item: I)
    case Nested(block: Block[?, I])
  }

  // A block being read: `add` reads its next line and says why it is wrong, if it is, or the block the line opens inside it; `close` builds
  // the block's element from its items and the comments before its closing brace.
  final case class Block[I, +E](add: Line.Content => Either[String, Item[I]], close: (List[I], List[String]) => E)

  def block[I, E](item: Line.Content => Either[String, I])(build: (List[I], List[String]) => E): Block[I, E] =
    Block(line => item(line).map(Item.One.apply), build)

  // A block being read, with the items read into it and what takes its element when it closes.
  final private class Reading[I, E](val block: Block[I, E], val line: Int, takes: E => Any) {
    val items: ListBuffer[I] = ListBuffer.empty

    def close(closing: List[String]): Unit = takes(block.close(items.toList, closing)): Unit
  }

  // `top` parses a top-level line into an element, or into the block it opens, whose element is that element.
  def parse[E](
    file: String,
    text: String,
    top: Line.Content => Either[String, Either[E, Block[?, E]]]
  ): Either[List[Problem], (List[E], List[String])] = {
    val lexed              = lex(file, text)
    val (problems, blocks) = elements(file, lexed.lines, top)
    val all                = lexed.problems ++ problems
    if (all.nonEmpty) Left(all) else Right((blocks, lexed.trailingComments))
  }

  private def lex(file: String, text: String): Lexed = {
    val problems = ListBuffer.empty[Problem]
    val lines    = ListBuffer.empty[Line]
    var comments = List.empty[String] // newest first
    val body     =
      if (text.startsWith("\uFEFF")) {
        problems += Problem(file, Some(1), "the file starts with a byte order mark")
        text.drop(1)
      } else text
    val raw      = body.split("\n", -1).toList
    val complete = if (body.endsWith("\n")) raw.dropRight(1) else raw
    val ended    = raw.length - 1
    complete.zipWithIndex.foreach { (rawLine, index) =>
      val number = index + 1
      val line   = if (index < ended) rawLine.stripSuffix("\r") else rawLine
      if (line.contains('\r')) problems += Problem(file, Some(number), "a CR is not followed by LF")
      else if (line.contains('\t')) problems += Problem(file, Some(number), "the line contains a TAB")
      else {
        val trimmed = line.reverse.dropWhile(_ == ' ').reverse
        val text    = trimmed.dropWhile(_ == ' ')
        if (text.isEmpty) ()
        else if (text.startsWith("#")) comments = text.drop(1) :: comments
        else {
          lines += (if (text == "}") Line.Close(number, comments.reverse)
                    else Line.Content(number, trimmed.length - text.length, text, comments.reverse))
          comments = Nil
        }
      }
    }
    Lexed(lines.toList, comments.reverse, problems.toList)
  }

  // Reads the lines of a file. A top-level line that opens a block starts one of the file's elements; a line inside a block may open a
  // block of its own, whose element becomes an item of the block around it, and a `}` closes the innermost block open.
  private def elements[E](
    file: String,
    lines: List[Line],
    top: Line.Content => Either[String, Either[E, Block[?, E]]]
  ): (List[Problem], List[E]) = {
    val problems                                                           = ListBuffer.empty[Problem]
    val out                                                                = ListBuffer.empty[E]
    // The blocks being read, the innermost first.
    var open                                                               = List.empty[Reading[?, ?]]
    // How deep inside the blocks of a top-level line that doesn't parse, whose lines are skipped.
    var skipped                                                            = 0
    def problem(line: Int, message: String): Unit                          = problems += Problem(file, Some(line), message)
    def opened[I, A](block: Block[I, A], line: Int, takes: A => Any): Unit =
      open = new Reading(block, line, takes) :: open
    // Closes the innermost block, which hands its element to the block around it, or to the file's elements.
    def close(closing: List[String], unclosed: Boolean): Unit              =
      open.headOption.foreach { innermost =>
        if (unclosed) problem(innermost.line, "the block opened on this line is not closed")
        open = open.tail
        innermost.close(closing)
      }
    // Reads the innermost block's next line, which may open a block of its own inside it.
    def read[I](reading: Reading[I, ?], line: Line.Content): Unit          =
      reading.block.add(line) match {
        case Left(message)             => problem(line.number, message)
        case Right(Item.One(item))     => reading.items += item
        case Right(Item.Nested(block)) => opened(block, line.number, reading.items.+=)
      }

    lines.foreach {
      case Line.Close(number, comments)                               =>
        if (open.nonEmpty) close(comments, unclosed = false)
        else if (skipped > 0) skipped -= 1
        else problem(number, "`}` closes no block")
      case line @ Line.Content(number, indent, text, _) if indent > 0 =>
        open match {
          case reading :: _ => read(reading, line)
          case Nil          =>
            if (skipped > 0) { if (text.endsWith("{")) skipped += 1 }
            else problem(number, "an indented line outside a block")
        }
      case line @ Line.Content(number, _, text, _)                    =>
        while (open.nonEmpty) close(Nil, unclosed = true)
        skipped = 0
        top(line) match {
          case Left(message)        =>
            problem(number, message)
            skipped = if (text.endsWith("{")) 1 else 0
          case Right(Left(element)) => out += element
          case Right(Right(block))  => opened(block, number, out.+=)
        }
    }
    while (open.nonEmpty) close(Nil, unclosed = true)
    (problems.toList, out.toList)
  }
}
