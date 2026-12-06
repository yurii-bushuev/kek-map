package wiremap.model

class ContextsSuite extends munit.FunSuite {

  private def parsed(file: String, text: String): Context = Contexts.parseContext(file, text) match {
    case Right(got)    => got.declaration
    case Left(problem) => fail(problem.map(_.render).mkString("\n"))
  }

  private def named(model: Model, id: String): (NodeKind, String) =
    model.nodes.find(_.id.value == id).fold(fail(s"no node `$id`"))(n => (n.kind, n.name.getOrElse("")))

  test("the contexts as the viewer draws them: a group per context and per external, a group for the states of an aggregate, and a node per job") {
    val model = Contexts.toModel(ContextExamples.all)
    assertEquals(model.nodes.size, 23)
    assertEquals(model.groups.map(_.id.value), List("order", "order.states", "stock", "payment", "wallet", "payment-provider"))
    assertEquals(named(model, "order"), (NodeKind.Aggregate, "Order"))
    assertEquals(named(model, "place-order"), (NodeKind.Command, "PlaceOrder"))
    assertEquals(named(model, "order-placed"), (NodeKind.Event, "OrderPlaced"))
    assertEquals(named(model, "order.created"), (NodeKind.State, "Created"))
    assertEquals(named(model, "capture-payment"), (NodeKind.Job, "CapturePayment"))
    assertEquals(named(model, "capture-on-provider"), (NodeKind.Command, "CaptureOnProvider"))
    assertEquals(
      model.groups.headOption.map(_.members.map(_.node.value)),
      Some(List("order", "cancel-order", "pay-order", "place-order", "ship-order", "order-cancelled", "order-paid", "order-placed", "order-shipped"))
    )
    // The states, around the aggregate that holds them, are a group inside the context's; an aggregate without states has none.
    assertEquals(model.groups.headOption.map(_.groups.map(_.group.value)), Some(List("order.states")))
    assertEquals(
      model.groups.lift(1).map(_.members.map(_.node.value)),
      Some(List("order", "order.cancelled", "order.created", "order.paid", "order.shipped"))
    )
    assertEquals(model.groups.find(_.id.value == "wallet").map(_.groups), Some(Nil))
    val edges = model.nodes.flatMap(n => n.edges.map(e => (n.id.value, e.kind.keyword, e.target.value))).sorted
    assert(edges.contains(("place-order", "emit", "order-placed")))
    assert(edges.contains(("order-placed", "trigger", "reserve-stock")))
    assert(edges.contains(("order-paid", "create", "capture-payment")))
    assert(edges.contains(("capture-payment", "call", "capture-on-provider")))
    assert(edges.contains(("capture-payment", "trigger", "record-capture")))
    // An edge that names a state reaches the node of that state, under the id of its context's, and one that names `none` is drawn by nothing.
    assert(edges.contains(("pay-order", "in", "order.created")))
    assert(edges.contains(("order-cancelled", "from", "order.paid")))
    assert(edges.contains(("order-shipped", "to", "order.shipped")))
    assert(edges.forall(_._3 != "none"))
    assertEquals(model.nodes.find(_.id.value == "order").map(_.edges), Some(List.empty[Edge]))
    assertEquals(model.rules, Nil)
  }

  test("a state's node is named after the aggregate's node, a dot, and the state's own id") {
    assertEquals(Contexts.stateId(NodeId("order"), NodeId("created")), NodeId("order.created"))
    assertEquals(Contexts.stateId(NodeId("wallet"), NodeId("credit.open")), NodeId("wallet.credit.open"))
    assertEquals(Contexts.NoState, NodeId("none"))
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
