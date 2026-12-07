package wiremap.model
package formatter

class ContextFormatterSuite extends munit.FunSuite {

  private def context(text: String): String =
    Contexts.parseContext(ContextExamples.orderFile, text).fold(ps => fail(ps.map(_.render).mkString("\n")), Contexts.format)

  private def job(text: String): String =
    Contexts.parseJob(ContextExamples.captureFile, text).fold(ps => fail(ps.map(_.render).mkString("\n")), Contexts.format)

  test("canonical input formats byte for byte, and formatting the output again changes nothing") {
    val once  = ContextExamples.files.map((file, text) => Contexts.format(ContextExamples.parse(file, text)))
    assertEquals(once, ContextExamples.files.map(_._2))
    val twice = ContextExamples.files.map(_._1).zip(once).map((file, text) => Contexts.format(ContextExamples.parse(file, text)))
    assertEquals(twice, once)
  }

  test("a context prints its aggregate, then its commands by id, then its events by id, and edges in the order things happen") {
    assertEquals(
      context(
        """context order as Order {
          |  event order-placed as OrderPlaced {
          |    create nightly-report
          |    trigger reserve-stock
          |    to shipped
          |    to created
          |    from none
          |  }
          |  command ship-order as ShipOrder {
          |    emit order-shipped
          |    in paid
          |  }
          |  command cancel-order as CancelOrder {
          |    emit order-cancelled
          |  }
          |  aggregate order as Order {
          |    state shipped as Shipped
          |    state created as Created
          |  }
          |}
          |""".stripMargin
      ),
      """context order as Order {
        |  aggregate order as Order {
        |    state created as Created
        |    state shipped as Shipped
        |  }
        |  command cancel-order as CancelOrder {
        |    emit order-cancelled
        |  }
        |  command ship-order as ShipOrder {
        |    in paid
        |    emit order-shipped
        |  }
        |  event order-placed as OrderPlaced {
        |    from none
        |    to created
        |    to shipped
        |    trigger reserve-stock
        |    create nightly-report
        |  }
        |}
        |""".stripMargin
    )
    assertEquals(
      job("job x as X in s {\n  trigger b\n  call a\n  call c\n}\n"),
      "job x as X in s {\n  call a\n  call c\n  trigger b\n}\n"
    )
  }

  test("a comment moves with the line it belongs to, at any depth") {
    val text =
      """# The order.
        |context order as Order {
        |  # Its state.
        |  aggregate order as Order {
        |    # Starts here.
        |    state created as Created
        |  }
        |  # Places it.
        |  command place-order as PlaceOrder {
        |    # The fact.
        |    emit order-placed
        |    # Nothing else yet.
        |  }
        |  # Left for later.
        |}
        |# The end.
        |""".stripMargin
    assertEquals(context(text), text)
    assertEquals(
      context("context order as Order {\n  event e as E\n  # Places it.\n  command c as C\n}\n"),
      "context order as Order {\n  # Places it.\n  command c as C\n  event e as E\n}\n"
    )
  }

  test("ids sort by code point") {
    assertEquals(
      context("context order as Order {\n  command zeta as Zeta\n  command alpha as Alpha\n  command Alpha as Alpha\n}\n"),
      "context order as Order {\n  command Alpha as Alpha\n  command alpha as Alpha\n  command zeta as Zeta\n}\n"
    )
  }

  test("a job's `after` is written as read, and a name comes right after the id") {
    assertEquals(
      job("job   capture-payment   as CapturePayment in  payment-service after   two days  {\n}\n"),
      "job capture-payment as CapturePayment in payment-service after two days\n"
    )
  }
}
