package wiremap.model
package validator

class ContextValidatorSuite extends munit.FunSuite {

  private def problems(model: ContextModel): List[String] = Contexts.validate(model).map(_.render)

  private val order    = ContextExamples.orderFile
  private val stock    = ContextExamples.stockFile
  private val wallet   = ContextExamples.walletFile
  private val capture  = ContextExamples.captureFile
  private val provider = ContextExamples.providerFile

  private val contexts: List[(String, String)] = ContextExamples.contexts
  private val job: List[(String, String)]      = List((capture, ContextExamples.capture))
  private val external: List[(String, String)] = List((provider, ContextExamples.provider))

  private def build(contexts: List[(String, String)], jobs: List[(String, String)] = Nil, externals: List[(String, String)] = Nil): ContextModel =
    ContextExamples.build(contexts, jobs, externals)

  private val spelling = "with case ignored, it must equal the id without its `-`, `_` and `.`"

  test("the examples are valid, and so is a wallet on its own") {
    assertEquals(problems(ContextExamples.all), Nil)
    assertEquals(problems(build(List((wallet, ContextExamples.wallet)))), Nil)
  }

  test("a file is named after the id of what it declares") {
    val must = "it is named after the id it declares"
    assertEquals(
      problems(build(("wiremap/context/orders.txt", ContextExamples.order) :: contexts.tail, job, external)),
      List(s"wiremap/context/orders.txt:2: the file must be `wiremap/context/order.txt`: $must")
    )
    assertEquals(
      problems(build(contexts, List(("wiremap/job/other.txt", ContextExamples.capture)), external)),
      List(s"wiremap/job/other.txt:2: the file must be `wiremap/job/capture-payment.txt`: $must")
    )
    assertEquals(
      problems(build(contexts, job, List(("wiremap/external/provider.txt", ContextExamples.provider)))),
      List(s"wiremap/external/provider.txt:1: the file must be `wiremap/external/payment-provider.txt`: $must")
    )
  }

  test("a context has one aggregate and a command") {
    assertEquals(
      problems(build(List((order, "context order as Order {\n  command a as A\n}\n")))),
      List(s"$order:1: context `order` has no aggregate")
    )
    assertEquals(
      problems(build(List((order, "context order as Order {\n  aggregate a\n  aggregate b\n  command c as C\n}\n")))),
      List(s"$order:1: context `order` declares 2 aggregates, on lines 2, 3: it has one")
    )
    assertEquals(problems(build(List((order, "context order as Order {\n  aggregate a\n}\n")))), List(s"$order:1: context `order` has no command"))
  }

  test("a name is UpperCamelCase and spells its id, on a context, an aggregate, a command, an event and a state") {
    val camel = "is not UpperCamelCase: an uppercase letter, then letters and digits"
    assertEquals(
      problems(build(List((order, "context order as order {\n  aggregate a as B\n  command c as Cc\n  event e as e\n}\n")))),
      List(
        s"$order:1: the name `order` $camel",
        s"$order:2: the name `B` does not spell `a`: $spelling",
        s"$order:3: the name `Cc` does not spell `c`: $spelling",
        s"$order:4: the name `e` $camel",
        s"$order:4: event `e` is emitted by no command"
      )
    )
    assertEquals(
      problems(
        build(
          List(
            (
              order,
              "context order as Order {\n  aggregate a {\n    state s as State\n    state s as State\n    state t as Other\n  }\n  command c as C\n}\n"
            )
          )
        )
      ),
      List(
        s"$order:3: the name `State` does not spell `s`: $spelling",
        s"$order:4: the name `State` does not spell `s`: $spelling",
        s"$order:4: state `s` is already listed on line 3",
        s"$order:5: the name `Other` does not spell `t`: $spelling"
      )
    )
  }

  test("an emit reaches an event of its own context") {
    assertEquals(
      problems(
        build(
          List(
            (order, "context order as Order {\n  aggregate a\n  command c as C {\n    emit stock-reserved\n  }\n}\n"),
            (stock, "context stock as Stock {\n  aggregate s\n  command d as D\n  event stock-reserved as StockReserved\n}\n")
          )
        )
      ),
      List(s"$order:4: an emit edge cannot target `stock-reserved`, an event of the context `stock`")
    )
    assertEquals(
      problems(build(List((order, "context order as Order {\n  aggregate a\n  command c as C {\n    emit e\n  }\n  event lonely as Lonely\n}\n")))),
      List(s"$order:4: undeclared event `e`", s"$order:6: event `lonely` is emitted by no command")
    )
  }

  test("a trigger reaches a command of a context, and a call a command of an external") {
    assertEquals(
      problems(
        build(
          List((order, "context order as Order {\n  aggregate a\n  command c as C {\n    emit e\n  }\n  event e as E {\n    trigger pay\n  }\n}\n")),
          externals = List(("wiremap/external/gateway.txt", "external gateway {\n  command pay as Pay\n}\n"))
        )
      ),
      List(
        s"$order:7: a trigger edge cannot target `pay`, a command of an external",
        "wiremap/external/gateway.txt:2: `pay` is called by no job: a command of an external has no use on its own"
      )
    )
    assertEquals(
      problems(
        build(
          List((order, "context order as Order {\n  aggregate a\n  command c as C {\n    emit e\n  }\n  event e as E {\n    create j\n  }\n}\n")),
          List(("wiremap/job/j.txt", "job j as J in s {\n  call c\n}\n"))
        )
      ),
      List("wiremap/job/j.txt:2: a call edge cannot target `c`, a command of the context `order`")
    )
  }

  test("a create reaches a job") {
    assertEquals(
      problems(
        build(List((order, "context order as Order {\n  aggregate a\n  command c as C {\n    emit e\n  }\n  event e as E {\n    create c\n  }\n}\n")))
      ),
      List(s"$order:7: a create edge cannot target `c`, a command of the context `order`")
    )
    assertEquals(
      problems(
        build(
          List((order, "context order as Order {\n  aggregate a\n  command c as C\n  event e as E {\n    trigger nope\n    create nothing\n  }\n}\n"))
        )
      ),
      List(s"$order:4: event `e` is emitted by no command", s"$order:5: undeclared command `nope`", s"$order:6: undeclared job `nothing`")
    )
  }

  test("an edge is listed once") {
    assertEquals(
      problems(
        build(
          List(
            (
              order,
              "context order as Order {\n  aggregate order as Order\n  command place-order as PlaceOrder {\n    emit order-placed\n    emit order-placed\n  }\n  event order-placed as OrderPlaced\n}\n"
            )
          )
        )
      ),
      List(s"$order:5: `place-order` already has an emit edge to `order-placed` on line 4")
    )
    assertEquals(
      problems(
        build(
          contexts,
          List((capture, "job capture-payment as CapturePayment in payment-service {\n  call capture-on-provider\n  call capture-on-provider\n}\n")),
          external
        )
      ),
      List(s"$capture:3: `capture-payment` already has a call edge to `capture-on-provider` on line 2")
    )
  }

  test("an `in`, a `from` or a `to` names a state of its own aggregate, or `none`") {
    val shop  =
      """context order as Order {
        |  aggregate order as Order {
        |    state created as Created
        |    state paid as Paid
        |  }
        |  command place-order as PlaceOrder {
        |    in none
        |    in missing
        |    emit order-placed
        |  }
        |  event order-placed as OrderPlaced {
        |    from none
        |    from order
        |    to created
        |    to paid
        |  }
        |}
        |""".stripMargin
    assertEquals(
      problems(build(List((order, shop)))),
      List(
        s"$order:8: undeclared state `missing`",
        s"$order:13: `order` is a context, not a state of the context's aggregate"
      )
    )
    // An id the contexts share declares no state, even in the context that names it.
    assertEquals(
      problems(
        build(
          List(
            (
              order,
              """context order as Order {
                |  aggregate order as Order {
                |    state created as Created
                |  }
                |  command c as C {
                |    in c
                |    emit e
                |  }
                |  event e as E {
                |    from e
                |    to created
                |  }
                |}
                |""".stripMargin
            )
          )
        )
      ),
      List(
        s"$order:6: `c` is a command of the context `order`, not a state of the context's aggregate",
        s"$order:10: `e` is an event of the context `order`, not a state of the context's aggregate"
      )
    )
    // No state is called `none`, and an edge that names a state is listed once like any other.
    assertEquals(
      problems(
        build(
          List(
            (
              order,
              """context order as Order {
                |  aggregate order as Order {
                |    state none as None
                |    state created as Created
                |  }
                |  command c as C {
                |    in created
                |    in created
                |    in none
                |    emit e
                |  }
                |  event e as E
                |}
                |""".stripMargin
            )
          )
        )
      ),
      List(
        s"$order:3: `none` names the absence of a state, so no state has it as its id",
        s"$order:8: `c` already has an in edge to `created` on line 7"
      )
    )
    // Whether a command's `in` lines and its events' `from` lines agree, and whether a state is ever entered, is left to the files' author.
    val loose =
      """context order as Order {
        |  aggregate order as Order {
        |    state created as Created
        |    state paid as Paid
        |  }
        |  command pay-order as PayOrder {
        |    in paid
        |    emit order-paid
        |  }
        |  event order-paid as OrderPaid {
        |    from created
        |    to paid
        |  }
        |}
        |""".stripMargin
    assertEquals(problems(build(List((order, loose)))), Nil)
  }

  test("an event moves the aggregate to several states when where it is applied decides where, and names each of them once") {
    val cancelling =
      """context order as Order {
        |  aggregate order as Order {
        |    state cancelled as Cancelled
        |    state created as Created
        |    state paid as Paid
        |  }
        |  command cancel-order as CancelOrder {
        |    in created
        |    in paid
        |    emit order-cancelled
        |  }
        |  event order-cancelled as OrderCancelled {
        |    from created
        |    from paid
        |    to cancelled
        |    to paid
        |  }
        |}
        |""".stripMargin
    assertEquals(problems(build(List((order, cancelling)))), Nil)
    assertEquals(
      problems(build(List((order, cancelling.replace("    to paid\n", "    to cancelled\n    to paid\n"))))),
      List(s"$order:16: `order-cancelled` already has a to edge to `cancelled` on line 15")
    )
  }

  test("an event is emitted, a job is created, and a command of an external is called") {
    assertEquals(
      problems(
        build(
          List((wallet, ContextExamples.wallet)),
          List((capture, "job capture-payment as CapturePayment in payment-service {\n  call capture-on-provider\n}\n")),
          external
        )
      ),
      List(s"$capture:1: job `capture-payment` is created by no event")
    )
    assertEquals(
      problems(
        build(
          List((wallet, ContextExamples.wallet)),
          externals = List(("wiremap/external/gateway.txt", "external gateway {\n  command pay as Pay\n}\n"))
        )
      ),
      List("wiremap/external/gateway.txt:2: `pay` is called by no job: a command of an external has no use on its own")
    )
  }

  test("a job has a `call` or a `trigger` line, and an external a command") {
    assertEquals(
      problems(
        build(
          List((order, "context order as Order {\n  aggregate a\n  command c as C {\n    emit e\n  }\n  event e as E {\n    create j\n  }\n}\n")),
          List(("wiremap/job/j.txt", "job j as J in s\n"))
        )
      ),
      List("wiremap/job/j.txt:1: job `j` has neither a `call` nor a `trigger` line")
    )
    assertEquals(
      problems(build(List((wallet, ContextExamples.wallet)), externals = List(("wiremap/external/gateway.txt", "external gateway\n")))),
      List("wiremap/external/gateway.txt:1: external `gateway` has no command")
    )
  }

  test("an id is declared once in the namespace the contexts share") {
    assertEquals(
      problems(
        build(
          List(
            (
              order,
              "context order as Order {\n  aggregate a\n  command c as C {\n    emit e\n  }\n  event e as E {\n    create order\n  }\n  event c as C2\n}\n"
            )
          ),
          List(("wiremap/job/order.txt", "job order as Order2 in s {\n  call pay\n}\n")),
          List(("wiremap/external/e.txt", "external e {\n  command pay as Pay\n}\n"))
        )
      ),
      List(
        s"$order:7: a create edge cannot target `order`, a context",
        s"$order:9: `c` is already declared as a command on line 3",
        s"$order:9: the name `C2` does not spell `c`: $spelling",
        s"$order:9: event `c` is emitted by no command",
        s"wiremap/external/e.txt:1: `e` is already declared as an event in $order",
        "wiremap/job/order.txt:1: `order` is already declared as a context in wiremap/context/order.txt",
        s"wiremap/job/order.txt:1: the name `Order2` does not spell `order`: $spelling"
      )
    )
  }
}
