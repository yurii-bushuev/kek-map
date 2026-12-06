package wiremap.model
package formatter

class FormatterSuite extends munit.FunSuite {

  private val canonicalModel =
    """# The shop.
      |service checkout {
      |  # Pays first.
      |  call api.pay.example.com
      |  call fraud-check planned via gateway
      |  write orders-db
      |  publish order-placed
      |  # Nothing else.
      |}
      |service fraud-check as FraudCheck on go planned
      |service idle {
      |  # Will call checkout.
      |}
      |store Invoicing
      |store orders-db on postgres
      |channel order-placed on kafka outside
      |external api.pay.example.com as ApiPayExampleCom outside {
      |  call checkout
      |}
      |actor user {
      |  call checkout via ingress-nginx
      |}
      |
      |# The teams.
      |group orders {
      |  member checkout
      |  member orders-db
      |}
      |group shop {
      |  member user
      |  group orders
      |}
      |group spare {
      |  # Empty for now.
      |}
      |
      |rule no call, publish from any service, group orders to orders-db except from checkout to orders-db except to idle
      |rule no edge from user to any store
      |rule no edge to any store on postgres except from any service on scala
      |rule no read to orders-db except from group orders
      |# The end.
      |""".stripMargin

  private val canonicalEvidence =
    """service checkout {
      |  at deploy/compose.yaml | checkout:
      |  # The client.
      |  on scala at build.sbt | scalaVersion := "3.7.0"
      |  call api.pay.example.com at src/pay.go | pay.NewClient(cfg.PayURL)
      |  call api.pay.example.com known | the URL is set in the cloud console
      |  write orders-db at src/db.go | a | b
      |}
      |store orders-db {
      |  on postgres at deploy/compose.yaml | image: postgres:16
      |  # Nothing yet.
      |}
      |
      |group orders {
      |  at CODEOWNERS | /src/ @shop/orders
      |  member checkout at docs/teams.md | - checkout
      |}
      |""".stripMargin

  private def model(text: String): String =
    Wiremap.parseModel(text).fold(problems => fail(problems.map(_.render).mkString("\n")), Wiremap.formatModel)

  private def evidence(text: String): String =
    Wiremap.parseEvidence(text).fold(problems => fail(problems.map(_.render).mkString("\n")), Wiremap.formatEvidence)

  test("canonical input formats byte for byte") {
    assertEquals(model(canonicalModel), canonicalModel)
    assertEquals(evidence(canonicalEvidence), canonicalEvidence)
  }

  test("formatting twice changes nothing") {
    val messy         = "service b {\n  call  a   via  x\n}\n\n\nservice a\nrule  no  edge\n# end\n"
    assertEquals(model(model(messy)), model(messy))
    val messyEvidence = "store b {\n}\nservice a {\n  call b   at x.go   |   y\n  at d.yaml | a:\n}"
    assertEquals(evidence(evidence(messyEvidence)), evidence(messyEvidence))
  }

  test("empty files format as empty files") {
    assertEquals(model(""), "")
    assertEquals(evidence("\n\n"), "")
  }

  test("an empty model block prints as a bare line, unless it holds a comment") {
    assertEquals(model("service a {\n}\ngroup g {\n}\n"), "service a\n\ngroup g\n")
    assertEquals(model("service a {\n  # kept\n}\n"), "service a {\n  # kept\n}\n")
  }

  test("an empty evidence block stays a block") {
    assertEquals(evidence("store b {}\n".replace("{}", "{\n}")), "store b {\n}\n")
  }

  test("declarations out of order print sorted, lists included") {
    val messy  =
      """rule no write to b except from z, a
        |group g {
        |  group h
        |  member b
        |}
        |actor user
        |store b
        |service Z {
        |  write b
        |  call a
        |}
        |job n {
        |  read b
        |}
        |service a
        |rule no consume, call from b
        |""".stripMargin
    val sorted =
      """service Z {
        |  call a
        |  write b
        |}
        |service a
        |job n {
        |  read b
        |}
        |store b
        |actor user
        |
        |group g {
        |  member b
        |  group h
        |}
        |
        |rule no call, consume from b
        |rule no write to b except from a, z
        |""".stripMargin
    assertEquals(model(messy), sorted)
  }

  test("sorting is by code point and stable") {
    assertEquals(model("service b\nservice a\nservice B\nservice 𝐀\nservice ａ\n"), "service B\nservice a\nservice b\nservice ａ\nservice 𝐀\n")
    assertEquals(
      evidence("service a {\n  at z | 2\n  at a | 1\n  call b at y | 4\n  call b known | 3\n}\n"),
      "service a {\n  at z | 2\n  at a | 1\n  call b at y | 4\n  call b known | 3\n}\n"
    )
  }

  test("a node's tech anchors come after its own anchors and before its edges', sorted by tech and stable") {
    assertEquals(
      evidence("service a {\n  call b at x | 1\n  on scala known | 2\n  on go at z | 3\n  at y | 4\n  on go at a | 5\n}\n"),
      "service a {\n  at y | 4\n  on go at z | 3\n  on go at a | 5\n  on scala known | 2\n  call b at x | 1\n}\n"
    )
  }

  test("comments move with the line they belong to") {
    val input  = "# b\nservice b\n# a\nservice a {\n  # to c\n  call c\n  # to b\n  call b\n}\n\n\n# end\n"
    val output = "# a\nservice a {\n  # to b\n  call b\n  # to c\n  call c\n}\n# b\nservice b\n# end\n"
    assertEquals(model(input), output)
  }
}
