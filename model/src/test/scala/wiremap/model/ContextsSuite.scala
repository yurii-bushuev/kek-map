package wiremap.model

class ContextsSuite extends munit.FunSuite {

  private def parsed(file: String, text: String): Context = Contexts.parseContext(file, text) match {
    case Right(got)    => got.declaration
    case Left(problem) => fail(problem.map(_.render).mkString("\n"))
  }

  private def named(model: Model, id: String): (NodeKind, String) =
    model.nodes.find(_.id.value == id).fold(fail(s"no node `$id`"))(n => (n.kind, n.name.getOrElse("")))

  test("the contexts as the viewer draws them: a group per context and per external, and a node per job") {
    val model = Contexts.toModel(ContextExamples.all)
    assertEquals(model.nodes.size, 19)
    assertEquals(model.groups.map(_.id.value), List("order", "stock", "payment", "wallet", "payment-provider"))
    assertEquals(named(model, "order"), (NodeKind.Aggregate, "Order"))
    assertEquals(named(model, "place-order"), (NodeKind.Command, "PlaceOrder"))
    assertEquals(named(model, "order-placed"), (NodeKind.Event, "OrderPlaced"))
    assertEquals(named(model, "capture-payment"), (NodeKind.Job, "CapturePayment"))
    assertEquals(named(model, "capture-on-provider"), (NodeKind.Command, "CaptureOnProvider"))
    assertEquals(
      model.groups.headOption.map(_.members.map(_.node.value)),
      Some(List("order", "cancel-order", "pay-order", "place-order", "ship-order", "order-cancelled", "order-paid", "order-placed", "order-shipped"))
    )
    val edges = model.nodes.flatMap(n => n.edges.map(e => (n.id.value, e.kind.keyword, e.target.value))).sorted
    assert(edges.contains(("place-order", "emit", "order-placed")))
    assert(edges.contains(("order-placed", "trigger", "reserve-stock")))
    assert(edges.contains(("order-paid", "create", "capture-payment")))
    assert(edges.contains(("capture-payment", "call", "capture-on-provider")))
    assert(edges.contains(("capture-payment", "trigger", "record-capture")))
    assertEquals(model.nodes.find(_.id.value == "order").map(_.edges), Some(List.empty[Edge]))
    assertEquals(model.rules, Nil)
  }

  test("an aggregate is drawn under its context's id, named as the aggregate, else as the context, else by its own id") {
    val bare  = "context wallet as Wallet {\n  aggregate credit\n  command debit as Debit\n}\n"
    assertEquals(named(Contexts.toModel(ContextExamples.withContexts((ContextExamples.walletFile, bare))), "wallet"), (NodeKind.Aggregate, "Wallet"))
    val plain = "context wallet {\n  aggregate credit\n  command debit as Debit\n}\n"
    assertEquals(named(Contexts.toModel(ContextExamples.withContexts((ContextExamples.walletFile, plain))), "wallet"), (NodeKind.Aggregate, "credit"))
  }

  test("a context's aggregate is the first one it declares, and its commands and events are in the order it declares them") {
    val c = parsed(
      ContextExamples.orderFile,
      "context order as Order {\n  event e as E\n  aggregate b\n  command c as C\n  aggregate a\n}\n"
    )
    assertEquals(c.id, NodeId("order"))
    assertEquals(c.aggregate.map(_.id), Some(NodeId("b")))
    assertEquals(c.commands.map(_.id.value), List("c"))
    assertEquals(c.events.map(_.id.value), List("e"))
  }

  test("the files of a model are its contexts, then its jobs, then its externals") {
    assertEquals(ContextExamples.all.files.map(_.file), ContextExamples.files.map(_._1))
    assertEquals(
      ContextExamples.all.files.map(_.declaration.id.value),
      List("order", "stock", "payment", "wallet", "capture-payment", "payment-provider")
    )
  }
}
