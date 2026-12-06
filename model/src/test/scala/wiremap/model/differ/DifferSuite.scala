package wiremap.model
package differ

class DifferSuite extends munit.FunSuite {

  private def model(text: String): Model =
    Wiremap.parseModel(text).fold(problems => fail(problems.map(_.render).mkString("\n")), identity)

  private def diff(base: String, head: String): ModelDiff = Wiremap.diff(model(base), model(head))

  private def ids[A](as: List[A])(id: A => String): List[String] = as.map(id)

  private def edge(e: EdgeOf): String = s"${e.source.value} ${e.edge.kind.keyword} ${e.edge.target.value}"

  private def member(m: Membership): String = s"${m.group.value} ${m.node.value}"

  private val shop =
    """service checkout {
      |  call payments via gateway
      |  write orders-db
      |  publish order-placed
      |}
      |service payments
      |store orders-db
      |channel order-placed
      |actor user {
      |  call checkout
      |}
      |
      |group orders {
      |  member checkout
      |  member orders-db
      |}
      |
      |rule no edge from user to any store
      |""".stripMargin

  test("the same model gives an empty diff") {
    val d = diff(shop, shop)
    assert(d.isEmpty, d)
  }

  test("comments, line numbers and the order of nodes, edges and members are not compared") {
    val reordered =
      """# The shop, written in another order.
        |actor user {
        |  call checkout
        |}
        |channel order-placed
        |store orders-db
        |service payments
        |service checkout {
        |  # Publishes first.
        |  publish order-placed
        |  write orders-db
        |  call payments via gateway
        |}
        |
        |group orders {
        |  member orders-db
        |  # The front.
        |  member checkout
        |}
        |
        |# No shortcut.
        |rule no edge from user to any store
        |""".stripMargin
    val d         = diff(shop, reordered)
    assert(d.isEmpty, d)
  }

  test("nodes added, removed, and changed in kind or presence") {
    val head = shop
      .replace("service payments\n", "external payments outside\nservice fraud {\n  call payments\n}\n")
      .replace("channel order-placed\n", "channel order-placed planned\n")
      .replace("store orders-db\n", "")
      .replace("  write orders-db\n", "")
      .replace("  member orders-db\n", "")
    val d    = diff(shop, head)
    assertEquals(ids(d.nodes.added)(_.id.value), List("fraud"))
    assertEquals(ids(d.nodes.removed)(_.id.value), List("orders-db"))
    assertEquals(
      d.nodes.changed.map(c => (c.base.id.value, c.head.kind, c.head.presence)),
      List(
        ("payments", NodeKind.External, Presence.Outside),
        ("order-placed", NodeKind.Channel, Presence.Planned)
      )
    )
  }

  test("a service that becomes a job is changed in kind, and keeps its edges") {
    val head = shop.replace("service checkout {", "job checkout {")
    val d    = diff(shop, head)
    assertEquals(d.nodes.changed.map(c => (c.base.kind, c.head.kind)), List((NodeKind.Service, NodeKind.Job)))
    assert(d.edges.isEmpty)
  }

  test("a node given a name, renamed or losing its name is changed, and its edges are not") {
    val named   = shop.replace("store orders-db\n", "store orders-db as OrdersDb\n").replace("service payments\n", "service payments as Payments\n")
    val renamed = named.replace("as OrdersDb", "as OrdersDB").replace("service payments as Payments\n", "service payments\n")
    assertEquals(
      diff(shop, named).nodes.changed.map(c => (c.head.id.value, c.base.name, c.head.name)),
      List(("payments", None, Some("Payments")), ("orders-db", None, Some("OrdersDb")))
    )
    val d       = diff(named, renamed)
    assertEquals(
      d.nodes.changed.map(c => (c.head.id.value, c.base.name, c.head.name)),
      List(("payments", Some("Payments"), None), ("orders-db", Some("OrdersDb"), Some("OrdersDB")))
    )
    assert(d.nodes.added.isEmpty && d.nodes.removed.isEmpty && d.edges.isEmpty, d)
  }

  test("a node that gains, changes or loses its tech is changed, and its edges are not") {
    val built   = shop.replace("store orders-db\n", "store orders-db on postgres\n").replace("service checkout {", "service checkout on scala {")
    val changed = built.replace("on postgres", "on mysql").replace("service checkout on scala {", "service checkout {")
    assertEquals(
      diff(shop, built).nodes.changed.map(c => (c.head.id.value, c.base.tech, c.head.tech)),
      List(("checkout", None, Some("scala")), ("orders-db", None, Some("postgres")))
    )
    val d       = diff(built, changed)
    assertEquals(
      d.nodes.changed.map(c => (c.head.id.value, c.base.tech, c.head.tech)),
      List(("checkout", Some("scala"), None), ("orders-db", Some("postgres"), Some("mysql")))
    )
    assert(d.nodes.added.isEmpty && d.nodes.removed.isEmpty && d.edges.isEmpty, d)
    assert(diff(built, built).isEmpty)
  }

  test("edges added and removed, with the edges of a node added or removed whole") {
    val head = shop
      .replace("  write orders-db\n", "")
      .replace("service payments\n", "service payments {\n  read orders-db\n}\n")
      .replace("actor user {\n  call checkout\n}\n", "")
    val d    = diff(shop, head)
    assertEquals(ids(d.edges.added)(edge), List("payments read orders-db"))
    assertEquals(ids(d.edges.removed)(edge), List("checkout write orders-db", "user call checkout"))
    assertEquals(d.edges.changed, Nil)
  }

  test("an edge of another kind between the same nodes is another edge") {
    val d = diff(shop, shop.replace("write orders-db", "read orders-db"))
    assertEquals(ids(d.edges.added)(edge), List("checkout read orders-db"))
    assertEquals(ids(d.edges.removed)(edge), List("checkout write orders-db"))
  }

  test("edges changed in planned or via") {
    val head = shop.replace("call payments via gateway", "call payments planned").replace("publish order-placed", "publish order-placed via outbox")
    val d    = diff(shop, head)
    assertEquals(
      d.edges.changed.map(c => (edge(c.head), c.base.edge.planned, c.head.edge.planned, c.base.edge.via, c.head.edge.via)),
      List(
        ("checkout call payments", false, true, Some("gateway"), None),
        ("checkout publish order-placed", false, false, None, Some("outbox"))
      )
    )
  }

  test("groups added, removed, and changed in their members or inner groups, with each membership") {
    val base   = shop + "\ngroup payments-team {\n  member payments\n}\n"
    val head   = shop
      .replace("  member orders-db\n", "  member payments\n")
      .replace("group orders {", "group platform {\n  group orders\n}\ngroup orders {")
    val d      = diff(base, head)
    assertEquals(ids(d.groups.added)(_.id.value), List("platform"))
    assertEquals(ids(d.groups.removed)(_.id.value), List("payments-team"))
    assertEquals(d.groups.changed.map(_.head.id.value), List("orders"))
    assertEquals(ids(d.members.added)(member), List("orders payments"))
    assertEquals(ids(d.members.removed)(member), List("orders orders-db", "payments-team payments"))
    val nested = diff(head, head.replace("  group orders\n", ""))
    assertEquals(
      nested.groups.changed.map(c => (c.head.id.value, c.base.groups.map(_.group.value), c.head.groups)),
      List(("platform", List("orders"), Nil))
    )
    assert(nested.members.isEmpty)
  }

  test("rules added and removed, matched by their clauses") {
    val head = shop.replace(
      "rule no edge from user to any store\n",
      "rule no edge from user to any store except to orders-db\nrule no call to payments\n"
    )
    val d    = diff(shop, head)
    assertEquals(
      d.rules.added.map(Wiremap.formatRule),
      List("rule no edge from user to any store except to orders-db", "rule no call to payments")
    )
    assertEquals(d.rules.removed.map(Wiremap.formatRule), List("rule no edge from user to any store"))
  }

  test("rules that differ only in the order of their kinds, selectors or exceptions are the same rule") {
    val base = shop.replace(
      "rule no edge from user to any store\n",
      "rule no write, call from user, checkout to orders-db except from user except to payments\n"
    )
    val head = shop.replace(
      "rule no edge from user to any store\n",
      "rule no call, write from checkout, user to orders-db except to payments except from user\n"
    )
    assert(diff(base, head).isEmpty)
  }

  test("a model that repeats an id is compared on the first of them") {
    val twice = shop.replace("service payments\n", "service payments\nservice payments {\n  call checkout\n}\n")
    assert(diff(shop, twice).isEmpty)
  }
}
