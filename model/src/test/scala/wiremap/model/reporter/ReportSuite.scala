package wiremap.model
package reporter

import scala.util.Using

class ReportSuite extends munit.FunSuite {

  private def model(text: String): Model =
    Wiremap.parseModel(text).fold(problems => fail(problems.map(_.render).mkString("\n")), identity)

  private def evidence(text: String): Evidence =
    Wiremap.parseEvidence(text).fold(problems => fail(problems.map(_.render).mkString("\n")), identity)

  private def report(base: String, baseEvidence: String, head: String, headEvidence: String): String =
    Wiremap.report(model(base), evidence(baseEvidence), model(head), evidence(headEvidence))

  private def resource(path: String): String =
    Option(getClass.getResourceAsStream(path)).fold(fail(s"no resource $path"))(Using.resource(_)(s => new String(s.readAllBytes(), "UTF-8")))

  test("added and removed nodes and edges, with the head's anchors for added items and the base's for removed ones") {
    val base         =
      """service checkout {
        |  call legacy-pay
        |}
        |service legacy-pay
        |""".stripMargin
    val baseEvidence =
      """service checkout {
        |  at deploy.yaml | checkout:
        |  call legacy-pay at src/checkout.go | legacypay.New()
        |}
        |service legacy-pay {
        |  at deploy.yaml | legacy-pay:
        |}
        |""".stripMargin
    val head         =
      """service checkout {
        |  call payments
        |  write orders-db
        |}
        |service payments on go
        |store orders-db
        |""".stripMargin
    val headEvidence =
      """service checkout {
        |  at deploy.yaml | checkout:
        |  call payments at src/checkout.go | payments.New()
        |  write orders-db at src/checkout.go | db.Open()
        |  write orders-db at .env | DB=orders-db
        |}
        |service payments {
        |  at deploy.yaml | payments:
        |  on go at payments/go.mod | go 1.22
        |}
        |store orders-db {
        |  at deploy.yaml | orders-db:
        |}
        |""".stripMargin
    assertNoDiff(
      report(base, baseEvidence, head, headEvidence),
      """# Architecture change
        |
        |2 nodes added, 1 node removed; 2 edges added, 1 edge removed.
        |
        |## Nodes
        |
        |- added `service payments on go`
        |  - `at deploy.yaml | payments:`
        |  - `on go at payments/go.mod | go 1.22`
        |- added `store orders-db`
        |  - `at deploy.yaml | orders-db:`
        |- removed `service legacy-pay`
        |  - `at deploy.yaml | legacy-pay:`
        |
        |## Edges
        |
        |### Added
        |
        |- `checkout call payments`
        |  - `at src/checkout.go | payments.New()`
        |- `checkout write orders-db`
        |  - `at src/checkout.go | db.Open()`
        |  - `at .env | DB=orders-db`
        |
        |### Removed
        |
        |- `checkout call legacy-pay`
        |  - `at src/checkout.go | legacypay.New()`
        |""".stripMargin
    )
  }

  test("a changed via, an edge that is built, and an edge whose anchors alone moved") {
    val base         =
      """service checkout {
        |  call fraud planned
        |  call payments
        |}
        |service fraud
        |service payments
        |actor user {
        |  call checkout via ingress
        |}
        |""".stripMargin
    val baseEvidence =
      """service checkout {
        |  call payments at src/checkout.go | payments.New()
        |}
        |actor user {
        |  call checkout at deploy/ingress.yaml | service: checkout
        |}
        |""".stripMargin
    val head         =
      """service checkout {
        |  call fraud
        |  call payments
        |}
        |service fraud
        |service payments
        |actor user {
        |  call checkout via gateway
        |}
        |""".stripMargin
    val headEvidence =
      """service checkout {
        |  call fraud at src/checkout.go | fraud.New()
        |  call payments at src/payments.go | payments.New()
        |}
        |actor user {
        |  call checkout at deploy/ingress.yaml | service: checkout
        |}
        |""".stripMargin
    assertNoDiff(
      report(base, baseEvidence, head, headEvidence),
      """# Architecture change
        |
        |2 edges changed; anchors moved on 1 edge.
        |
        |## Edges
        |
        |### Changed
        |
        |- `checkout call fraud`
        |  - presence: `planned` → `built`
        |  - `at src/checkout.go | fraud.New()`
        |- `user call checkout via gateway`
        |  - via: `ingress` → `gateway`
        |  - `at deploy/ingress.yaml | service: checkout`
        |
        |## Anchors moved
        |
        |- `checkout call payments`
        |  - removed `at src/checkout.go | payments.New()`
        |  - added `at src/payments.go | payments.New()`
        |""".stripMargin
    )
  }

  test("a changed name, tech and presence of nodes, with the head's anchors") {
    val base         =
      """service cartservice on python
        |service fraud
        |store cache on redis
        |""".stripMargin
    val baseEvidence =
      """service cartservice {
        |  at deploy.yaml | cartservice:
        |  on python at cart/requirements.txt | grpcio
        |}
        |service fraud {
        |  at deploy.yaml | fraud:
        |}
        |store cache {
        |  at deploy.yaml | cache:
        |  on redis at deploy.yaml | image: redis:7
        |}
        |""".stripMargin
    val head         =
      """service cartservice as CartService on java
        |service fraud planned
        |store cache on redis
        |""".stripMargin
    val headEvidence =
      """service cartservice {
        |  at deploy.yaml | cartservice:
        |  on java at cart/pom.xml | <artifactId>cart</artifactId>
        |}
        |store cache {
        |  at deploy.yaml | cache:
        |  on redis at deploy.yaml | image: redis:7
        |}
        |""".stripMargin
    assertNoDiff(
      report(base, baseEvidence, head, headEvidence),
      """# Architecture change
        |
        |2 nodes changed.
        |
        |## Nodes
        |
        |- changed `service cartservice as CartService on java`
        |  - name: none → `CartService`
        |  - tech: `python` → `java`
        |  - `at deploy.yaml | cartservice:`
        |  - `on java at cart/pom.xml | <artifactId>cart</artifactId>`
        |- changed `service fraud planned`
        |  - presence: `built` → `planned`
        |""".stripMargin
    )
  }

  private val unchanged =
    """service checkout on go {
      |  call payments
      |}
      |service payments
      |
      |group shop {
      |  member checkout
      |  member payments
      |}
      |""".stripMargin

  private val unchangedEvidence =
    """service checkout {
      |  at deploy.yaml | checkout:
      |  on go at go.mod | go 1.21
      |  call payments at src/main.go | payments.New()
      |}
      |service payments {
      |  at deploy.yaml | payments:
      |}
      |
      |group shop {
      |  member checkout at docs/teams.md | - checkout
      |  member payments at docs/teams.md | - payments
      |}
      |""".stripMargin

  test("only anchors changed: no architecture change, then the anchors each node, edge and group lost and gained") {
    val headEvidence =
      """service checkout {
        |  at deploy.yaml | checkout:
        |  on go at go.mod | go 1.22
        |  call payments at src/main.go | payments.Dial()
        |  call payments at .env | PAYMENTS=payments:9000
        |}
        |service payments {
        |  at deploy.yaml | payments:
        |}
        |
        |group shop {
        |  at docs/teams.md | The shop team runs checkout and payments.
        |}
        |""".stripMargin
    assertNoDiff(
      report(unchanged, unchangedEvidence, unchanged, headEvidence),
      """# Architecture change
        |
        |No architecture change. Anchors moved on 1 node, 1 edge and 1 group.
        |
        |## Anchors moved
        |
        |- `service checkout on go`
        |  - removed `on go at go.mod | go 1.21`
        |  - added `on go at go.mod | go 1.22`
        |- `checkout call payments`
        |  - removed `at src/main.go | payments.New()`
        |  - added `at src/main.go | payments.Dial()`
        |  - added `at .env | PAYMENTS=payments:9000`
        |- `group shop`
        |  - removed `member checkout at docs/teams.md | - checkout`
        |  - removed `member payments at docs/teams.md | - payments`
        |  - added `at docs/teams.md | The shop team runs checkout and payments.`
        |""".stripMargin
    )
  }

  test("nothing changed: no architecture change and nothing else") {
    assertEquals(report(unchanged, unchangedEvidence, unchanged, unchangedEvidence), "# Architecture change\n\nNo architecture change.\n")
  }

  test("groups added, removed and changed, with their members and inner groups") {
    val base         =
      """service billing
        |service checkout
        |service storefront
        |
        |group legacy {
        |  member storefront
        |}
        |group orders {
        |  member checkout
        |}
        |group payments {
        |  member billing
        |}
        |""".stripMargin
    val baseEvidence =
      """group legacy {
        |  at docs/legacy.md | storefront is legacy
        |}
        |group orders {
        |  member checkout at docs/teams.md | - checkout: orders team
        |}
        |group payments {
        |  at docs/teams.md | payments team
        |}
        |""".stripMargin
    val head         =
      """service billing
        |service checkout
        |service storefront
        |
        |group orders {
        |  member checkout
        |  member storefront
        |}
        |group payments {
        |  member billing
        |}
        |group shop {
        |  group orders
        |  group payments
        |}
        |""".stripMargin
    val headEvidence =
      """group orders {
        |  member checkout at docs/teams.md | - checkout: orders team
        |  member storefront at docs/teams.md | - storefront: orders team
        |}
        |group payments {
        |  at docs/teams.md | payments team
        |}
        |group shop {
        |  at docs/teams.md | The shop department
        |}
        |""".stripMargin
    assertNoDiff(
      report(base, baseEvidence, head, headEvidence),
      """# Architecture change
        |
        |1 group added, 1 group removed, 1 group changed.
        |
        |## Groups
        |
        |- added `group shop`
        |  - groups: `orders, payments`
        |  - `at docs/teams.md | The shop department`
        |- removed `group legacy`
        |  - members: `storefront`
        |  - `at docs/legacy.md | storefront is legacy`
        |- changed `group orders`
        |  - members: `checkout` → `checkout, storefront`
        |  - `member checkout at docs/teams.md | - checkout: orders team`
        |  - `member storefront at docs/teams.md | - storefront: orders team`
        |""".stripMargin
    )
  }

  test("rules added and removed") {
    val base =
      """rule no edge from storefront to any store
        |rule no write to orders-db except from checkout
        |""".stripMargin
    val head =
      """rule no read to any store on postgres except from any service on go
        |rule no write to orders-db except from checkout
        |""".stripMargin
    assertNoDiff(
      report(base, "", head, ""),
      """# Architecture change
        |
        |1 rule added, 1 rule removed.
        |
        |## Rules
        |
        |- added `rule no read to any store on postgres except from any service on go`
        |- removed `rule no edge from storefront to any store`
        |""".stripMargin
    )
  }

  test("an empty base, as when the base has no wiremap/, reports everything as added") {
    val head         =
      """service checkout {
        |  write orders-db
        |}
        |store orders-db
        |
        |group shop {
        |  member checkout
        |  member orders-db
        |}
        |
        |rule no write to orders-db except from checkout
        |""".stripMargin
    val headEvidence =
      """service checkout {
        |  at deploy.yaml | checkout:
        |  write orders-db at src/main.go | db.Open()
        |}
        |store orders-db {
        |  at deploy.yaml | orders-db:
        |}
        |
        |group shop {
        |  at docs/teams.md | shop
        |}
        |""".stripMargin
    assertNoDiff(
      report("", "", head, headEvidence),
      """# Architecture change
        |
        |2 nodes added; 1 edge added; 1 group added; 1 rule added.
        |
        |## Nodes
        |
        |- added `service checkout`
        |  - `at deploy.yaml | checkout:`
        |- added `store orders-db`
        |  - `at deploy.yaml | orders-db:`
        |
        |## Edges
        |
        |### Added
        |
        |- `checkout write orders-db`
        |  - `at src/main.go | db.Open()`
        |
        |## Groups
        |
        |- added `group shop`
        |  - members: `checkout, orders-db`
        |  - `at docs/teams.md | shop`
        |
        |## Rules
        |
        |- added `rule no write to orders-db except from checkout`
        |""".stripMargin
    )
  }

  test("a snippet with backticks keeps its code span whole") {
    val head         = "service checkout\n"
    val headEvidence =
      """service checkout {
        |  at README.md | run `make` and ``make test``
        |  known | `checkout` is deployed by hand
        |}
        |""".stripMargin
    assertNoDiff(
      report("", "", head, headEvidence),
      """# Architecture change
        |
        |1 node added.
        |
        |## Nodes
        |
        |- added `service checkout`
        |  - ``` at README.md | run `make` and ``make test`` ```
        |  - ``known | `checkout` is deployed by hand``
        |""".stripMargin
    )
  }

  // The base and head models of three otel-demo pull requests: Kafka with accounting and fraud detection (#457), flagd replacing the feature
  // flag service (#1388), and the recommendation service rewritten from Python to Java, which moves only its language and two anchors (#3966).
  List("457", "1388", "3966").foreach { pr =>
    def side(name: String, file: String): String = resource(s"/otel/$pr/$name/$file")

    test(s"otel-demo #$pr: the fixtures are in canonical form") {
      List("base", "head").foreach { name =>
        val modelText    = side(name, Wiremap.ModelFile)
        val evidenceText = side(name, Wiremap.EvidenceFile)
        assertEquals(Wiremap.formatModel(model(modelText)), modelText)
        assertEquals(Wiremap.formatEvidence(evidence(evidenceText)), evidenceText)
      }
    }

    test(s"otel-demo #$pr: the report matches the golden one, byte for byte, every time") {
      def rendered: String = Wiremap.report(
        model(side("base", Wiremap.ModelFile)),
        evidence(side("base", Wiremap.EvidenceFile)),
        model(side("head", Wiremap.ModelFile)),
        evidence(side("head", Wiremap.EvidenceFile))
      )
      assertEquals(rendered, resource(s"/otel/$pr/report.md"))
      assertEquals(rendered, rendered)
    }
  }

  test("otel-demo #3966 changes only the recommendation service's language, with two anchors moved") {
    def side(name: String, file: String): String = resource(s"/otel/3966/$name/$file")
    val rendered                                 =
      report(side("base", Wiremap.ModelFile), side("base", Wiremap.EvidenceFile), side("head", Wiremap.ModelFile), side("head", Wiremap.EvidenceFile))
    assert(rendered.startsWith("# Architecture change\n\n1 node changed; anchors moved on 2 edges.\n"), rendered)
  }
}
