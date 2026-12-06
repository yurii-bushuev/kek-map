package wiremap.model
package parser

import wiremap.model.Contexts

class ContextParserSuite extends munit.FunSuite {

  private def errors(parsed: Either[List[Problem], ?]): List[String] = parsed.left.map(_.map(_.render)).left.getOrElse(Nil)

  private def context(text: String): String =
    Contexts.parseContext(ContextExamples.orderFile, text).fold(ps => fail(ps.map(_.render).mkString("\n")), Contexts.format)

  private def job(text: String): String =
    Contexts.parseJob(ContextExamples.captureFile, text).fold(ps => fail(ps.map(_.render).mkString("\n")), Contexts.format)

  private def external(text: String): String =
    Contexts.parseExternal(ContextExamples.providerFile, text).fold(ps => fail(ps.map(_.render).mkString("\n")), Contexts.format)

  private val order: String    = ContextExamples.orderFile
  private val capture: String  = ContextExamples.captureFile
  private val provider: String = ContextExamples.providerFile

  test("a context holds its aggregate, its commands and its events, each with a block or without one") {
    assertEquals(context(ContextExamples.order), ContextExamples.order)
    assertEquals(job(ContextExamples.capture), ContextExamples.capture)
    assertEquals(external(ContextExamples.provider), ContextExamples.provider)
    assertEquals(
      Contexts.parseContext(order, ContextExamples.order).map(_.declaration.items.size),
      Right(9)
    )
  }

  test("loose whitespace, CRLF, blank lines and a missing final newline are accepted") {
    assertEquals(
      context("context   order{  \r\n  aggregate  wallet as Wallet\r\n\r\n  # doc\n  command   debit as Debit  {\n    emit  wallet-debited\n  }\n}"),
      "context order {\n  aggregate wallet as Wallet\n  # doc\n  command debit as Debit {\n    emit wallet-debited\n  }\n}\n"
    )
    assertEquals(
      job("job   capture-payment   as CapturePayment in  payment-service after   two days  {\n  trigger  b\n call a\n}"),
      "job capture-payment as CapturePayment in payment-service after two days {\n  call a\n  trigger b\n}\n"
    )
  }

  test("a job's `after` takes the rest of its line up to the block, and a job without one has no `after`") {
    assertEquals(job("job x as X in s after 5m{\n}\n"), "job x as X in s after 5m\n")
    assertEquals(job("job x as X in s after a { b {\n  call c\n}\n"), "job x as X in s after a { b {\n  call c\n}\n")
    assertEquals(
      job("job capture-payment as CapturePayment in payment-service {\n  call a\n}\n"),
      "job capture-payment as CapturePayment in payment-service {\n  call a\n}\n"
    )
  }

  test("a block with nothing in it is a bare line, unless it holds a comment") {
    assertEquals(
      context("context order as Order {\n  aggregate order as Order\n  command a as A {\n  }\n  event e as E {\n    # Later.\n  }\n}\n"),
      "context order as Order {\n  aggregate order as Order\n  command a as A\n  event e as E {\n    # Later.\n  }\n}\n"
    )
    assertEquals(job("job x as X in s {\n  # Nothing yet.\n}\n"), "job x as X in s {\n  # Nothing yet.\n}\n")
    assertEquals(external("external p as P\n"), "external p as P\n")
  }

  test("any word may be an id, and a name is one token after `as`") {
    assertEquals(
      context("context order as Order {\n  command as as As\n  command call as Call {\n    emit event\n  }\n  event event as Event\n}\n"),
      "context order as Order {\n  command as as As\n  command call as Call {\n    emit event\n  }\n  event event as Event\n}\n"
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  command place-order\n}\n")),
      List(s"$order:2: column 22: expected `as <name>`, found the end of the line")
    )
  }

  test("each block reads the lines of its kind only") {
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  command a as A {\n    trigger b\n  }\n}\n")),
      List(s"$order:3: column 5: expected `in` or `emit`, found `trigger b`")
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  event a as A {\n    emit b\n  }\n}\n")),
      List(s"$order:3: column 5: expected `from` or `to` or `trigger` or `create`, found `emit b`")
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  aggregate a {\n    create b\n  }\n}\n")),
      List(s"$order:3: column 5: expected `state`, found `create b`")
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  state a as A\n}\n")),
      List(s"$order:2: column 3: expected `aggregate` or `command` or `event`, found `state a as A`")
    )
    assertEquals(
      errors(Contexts.parseJob(capture, "job x as X in s {\n  emit a\n}\n")),
      List(s"$capture:2: column 3: expected `call` or `trigger`, found `emit a`")
    )
    assertEquals(
      errors(Contexts.parseExternal(provider, "external p {\n  call a\n}\n")),
      List(s"$provider:2: column 3: expected `command`, found `call a`")
    )
  }

  test("a command's `in` lines and an event's `from` and `to` lines take a state or `none`, and any word but `any` and `group` is one") {
    assertEquals(
      context(
        """context order as Order {
          |  aggregate a as A {
          |    state none as None
          |    state in as In
          |  }
          |  command c as C {
          |    emit e
          |    in in
          |    in none
          |  }
          |  event e as E {
          |    create j
          |    from in
          |    to none
          |  }
          |}
          |""".stripMargin
      ),
      """context order as Order {
        |  aggregate a as A {
        |    state in as In
        |    state none as None
        |  }
        |  command c as C {
        |    in in
        |    in none
        |    emit e
        |  }
        |  event e as E {
        |    from in
        |    to none
        |    create j
        |  }
        |}
        |""".stripMargin
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  command c as C {\n    in any\n  }\n}\n")),
      List(s"$order:3: column 8: expected a node id, found `any`")
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  event e as E {\n    in created\n  }\n}\n")),
      List(s"$order:3: column 5: expected `from` or `to` or `trigger` or `create`, found `in created`")
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n  command c as C {\n    from created\n  }\n}\n")),
      List(s"$order:3: column 5: expected `in` or `emit`, found `from created`")
    )
  }

  test("a job says its service and its name, and its `after` says something") {
    assertEquals(
      errors(Contexts.parseJob(capture, "job x as X\n")),
      List(s"$capture:1: column 11: expected `in <service>`, found the end of the line")
    )
    assertEquals(errors(Contexts.parseJob(capture, "job x in s\n")), List(s"$capture:1: column 6: expected `as <name>`, found ` in s`"))
    assertEquals(errors(Contexts.parseJob(capture, "job x as X in s after {\n}\n")), List(s"$capture:1: column 23: expected some text, found `{`"))
    assertEquals(errors(Contexts.parseJob(capture, "context x\n")), List(s"$capture:1: column 1: expected `job`, found `context x`"))
    assertEquals(job("job capture-payment as CapturePayment in payment-service\n"), "job capture-payment as CapturePayment in payment-service\n")
  }

  test("an external's command has a name") {
    assertEquals(
      errors(Contexts.parseExternal(provider, "external p {\n  command a\n}\n")),
      List(s"$provider:2: column 12: expected `as <name>`, found the end of the line")
    )
  }

  test("a context opens a block, a file declares one thing, and a file that declares nothing is a problem") {
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order\n")),
      List(s"$order:1: column 23: expected `{`, found the end of the line")
    )
    assertEquals(
      errors(Contexts.parseContext(order, "context order as Order {\n}\ncontext wallet as Wallet {\n}\n")),
      List(s"$order:3: the file declares one thing, and this line starts another")
    )
    assertEquals(errors(Contexts.parseContext(order, "")), List(s"$order: the file declares nothing"))
    assertEquals(errors(Contexts.parseContext(order, "# Nothing yet.\n")), List(s"$order: the file declares nothing"))
  }

  test("every block a file leaves open is reported, the innermost first") {
    assertEquals(
      errors(
        Contexts.parseContext(order, "context order as Order {\n  aggregate order as Order {\n    state a as A\ncontext wallet as Wallet {\n}\n")
      ),
      List(
        s"$order:2: the block opened on this line is not closed",
        s"$order:1: the block opened on this line is not closed",
        s"$order:4: the file declares one thing, and this line starts another"
      )
    )
  }

  test("the block of a head line that doesn't parse is skipped, with the blocks inside it") {
    assertEquals(
      errors(
        Contexts
          .parseContext(order, "context order Order {\n  aggregate order as Order {\n    state a as A\n  }\n  command b as B {\n    emit a\n  }\n}\n")
      ),
      List(s"$order:1: column 14: expected `{`, found ` Order {`")
    )
  }

  test("an indented line outside a block, a stray brace and a TAB are located") {
    assertEquals(errors(Contexts.parseContext(order, "  command a as A\n")), List(s"$order:1: an indented line outside a block"))
    assertEquals(errors(Contexts.parseContext(order, "}\n")), List(s"$order:1: `}` closes no block"))
    assertEquals(errors(Contexts.parseContext(order, "context order as Order {\n\tcommand a as A\n}\n")), List(s"$order:2: the line contains a TAB"))
  }

  test("the model file and the evidence file refuse the kinds of the contexts") {
    assertEquals(
      Wiremap.parseModel("command a as A\n").left.map(_.map(_.render)).left.getOrElse(Nil),
      List("wiremap/model.txt:1: column 1: expected `group` or `rule` or a node kind, found `command a as A`")
    )
    assertEquals(
      Wiremap.parseModel("service a {\n  emit b\n}\n").left.map(_.map(_.render)).left.getOrElse(Nil),
      List("wiremap/model.txt:2: column 3: expected an edge kind, found `emit b`")
    )
  }
}
