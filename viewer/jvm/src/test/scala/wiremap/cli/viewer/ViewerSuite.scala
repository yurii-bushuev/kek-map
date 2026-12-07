package wiremap.cli.viewer

import java.util.regex.Pattern

import wiremap.model.{ContextModel, Evidence, Model, NodeKind}

class ViewerSuite extends munit.FunSuite {

  private val specPage = Viewer.page(Models.model(Models.specModel), Models.evidence(Models.specEvidence))

  // The page's data: the one JSON value the template's script starts from.
  private def data(page: String): String = {
    val start = page.indexOf("const EMBEDDED = ") + "const EMBEDDED = ".length
    page.slice(start, page.indexOf(";\nconst LINK", start))
  }

  private def str(s: String): String = Json.str(s).render

  test("the page holds every node, edge and group of the model, with both layouts") {
    val model = Models.model(Models.tangled)
    val json  = data(Viewer.page(model, Models.evidence("")))
    model.nodes.foreach(n => assert(json.contains(s""""id":${str(n.id.value)},"kind":"${n.kind.keyword}""""), n.id.value))
    for {
      n <- model.nodes
      e <- n.edges
    } {
      val id = s"${n.id.value} ${e.kind.keyword} ${e.target.value}"
      assert(json.contains(s""""id":${str(id)},"src":${str(n.id.value)},"kind":"${e.kind.keyword}","tgt":${str(e.target.value)}"""), id)
    }
    model.groups.foreach(g => assert(json.contains(s""""id":${str(g.id.value)},"members""""), g.id.value))
    assertEquals("\"h\":\\{\"d\":\"M".r.findAllIn(json).size, model.nodes.map(_.edges.size).sum)
    assertEquals("\"v\":\\{\"d\":\"M".r.findAllIn(json).size, model.nodes.map(_.edges.size).sum)
    // A group that overlaps another without holding it is listed but has no region.
    assert(
      json.contains(
        """"id":"overlapping","members":["notifier","search"],"groups":[],"nodes":["notifier","search"],"anchors":[],"memberAnchors":[],"h":null,"v":null}"""
      )
    )
  }

  test("the page loads nothing from outside: two inline scripts, no links, and the fonts embedded") {
    // One in the head that applies the saved theme before the first paint, and the page's own, a module so that it can wait for a link's
    // data.
    assertEquals("<script>".r.findAllIn(specPage).size, 1)
    assertEquals("<script type=\"module\">".r.findAllIn(specPage).size, 1)
    assertEquals("<script".r.findAllIn(specPage).size, 2)
    assert(!specPage.contains("<script src"))
    assert(!specPage.contains("<link"))
    assert(!"(?i)(src|href)=\"(https?:)?//".r.findFirstIn(specPage).isDefined)
    assertEquals("url\\(data:font/woff2;base64,".r.findAllIn(specPage).size, 2)
    assert(!specPage.contains("/*__"), "a template marker was left")
  }

  test("the theme set before the first paint is the one ?theme= asks for, else the saved one") {
    val head = specPage.slice(specPage.indexOf("<script>"), specPage.indexOf("</script>"))
    assert(head.contains("""const q = params.get("theme");"""), head)
    assert(head.contains("""q === "light" || q === "dark" ? q : localStorage.getItem("wiremap-theme")"""), head)
  }

  test("with ?embed, the page shows only the map card, opens the full page on a click, and tells its host its height") {
    val head = specPage.slice(specPage.indexOf("<script>"), specPage.indexOf("</script>"))
    assert(head.contains("""if (params.has("embed")) document.documentElement.classList.add("embed");"""), head)
    assert(specPage.contains(":root.embed .top, :root.embed .q, :root.embed .panel, :root.embed .zoom { display: none; }"))
    assert(specPage.contains("""u.searchParams.delete("embed");"""))
    assert(specPage.contains("""window.parent.postMessage({ wiremap: "height","""))
  }

  test("the page carries the anchors of nodes, edges and groups") {
    val json = data(specPage)
    assert(
      json.contains(
        """"id":"checkout","kind":"service","name":null,"tech":"go","presence":"built","anchors":[{"file":"deploy/compose.yaml","snippet":"checkout:"}],""" +
          """"techAnchors":[{"file":"services/checkout/go.mod","snippet":"go 1.22"}]"""
      )
    )
    assert(json.contains("""{"known":"subscription billing-orders on order-placed is created by the platform team in the cloud console"}"""))
    assert(json.contains(""""memberAnchors":[["checkout",[{"file":"docs/teams.md","snippet":"- checkout: run by the orders team"}]]"""))
    assert(json.contains(""""via":"ingress-nginx""""))
  }

  test("no text in the model can close the page's script") {
    val model    = Models.model("service a {\n  call b\n}\nservice b\n")
    val evidence = Models.evidence("service a {\n  at x.html | </script><script>alert(1)</script>\n  call b at x.html | <!-- -->\n}\n")
    val page     = Viewer.page(model, evidence)
    assertEquals("<script".r.findAllIn(page).size, 2)
    assertEquals("</script>".r.findAllIn(page).size, 2)
    assert(data(page).contains("\\u003c/script\\u003e\\u003cscript\\u003ealert(1)\\u003c/script\\u003e"))
  }

  test("model ids are never keys of the page's objects, since ids such as constructor or __proto__ are not safe ones in JavaScript") {
    val model    = Models.model("service __proto__\nservice constructor\n\ngroup g {\n  member __proto__\n  member constructor\n}\n")
    val evidence = Models.evidence("group g {\n  member __proto__ at x.md | proto\n}\n")
    val json     = data(Viewer.page(model, evidence, Some(model)))
    assert(!json.contains("\"__proto__\":"), json)
    assert(!json.contains("\"constructor\":"), json)
    assert(json.contains(""""memberAnchors":[["__proto__",[{"file":"x.md","snippet":"proto"}]]]"""), json)
  }

  test("the same model gives the same page") {
    assertEquals(Viewer.page(Models.model(Models.specModel), Models.evidence(Models.specEvidence)), specPage)
  }

  test("a model that references undeclared nodes and groups still exports") {
    val model = Models.model("service a {\n  call ghost\n}\ngroup g {\n  member a\n  member ghost\n  group nowhere\n}\n")
    val json  = data(Viewer.page(model, Models.evidence("")))
    assert(json.contains(""""edges":[]"""), json)
    assert(json.contains(""""id":"g","members":["a"],"groups":["nowhere"],"nodes":["a"]"""), json)
  }

  private val base = Models.model(
    """service checkout {
      |  call payments
      |  read orders-db
      |}
      |service legacy {
      |  write orders-db
      |}
      |service payments
      |store orders-db
      |actor user {
      |  call checkout
      |}
      |
      |group shop {
      |  member checkout
      |  member legacy
      |}
      |""".stripMargin
  )

  private val head = Models.model(
    """service checkout {
      |  call payments via gateway
      |  write orders-db
      |}
      |service fraud {
      |  call payments
      |}
      |service payments
      |store orders-db
      |actor user {
      |  call checkout
      |}
      |
      |group shop {
      |  member checkout
      |  member fraud
      |}
      |
      |rule no edge from user to any store
      |""".stripMargin
  )

  test("with a base whose group names an undeclared node, what the group had leaves that node out") {
    val before = Models.model("service a\n\ngroup g {\n  member a\n  member ghost\n}\n")
    val after  = Models.model("service a\nservice b\n\ngroup g {\n  member a\n  member b\n}\n")
    val json   = data(Viewer.page(after, Models.evidence(""), Some(before)))
    assert(json.contains(""""ch":"mod","was":{"members":["a"],"groups":[]}"""), json)
  }

  test("on the Change tab, a read that became a write does not share its line on narrow screens") {
    val before                     = Models.model("service api {\n  read db\n}\nstore db\n")
    val after                      = Models.model("service api {\n  write db\n}\nstore db\n")
    val json                       = data(Viewer.page(after, Models.evidence(""), Some(before)))
    def path(kind: String): String =
      s"\"id\":\"api $kind db\",.*?\"vc\":\\{\"d\":\"([^\"]+)\"".r.findFirstMatchIn(json).fold("")(_.group(1))
    assert(path("read").nonEmpty && path("write").nonEmpty, json)
    assertNotEquals(path("read"), path("write"))
  }

  test("a publish and a consume between one node and channel are drawn on one line, and on two on the Change tab when only one changed") {
    val before                                    = Models.model("service a {\n  publish t\n}\nchannel t\n")
    val after                                     = Models.model("service a {\n  publish t\n  consume t\n}\nchannel t\n")
    val json                                      = data(Viewer.page(after, Models.evidence(""), Some(before)))
    def geometry(id: String, key: String): String =
      s"\"id\":\"$id\",.*?\"$key\":(\\{[^}]*\\})".r.findFirstMatchIn(json).fold("")(_.group(1))
    // On the Map one of the two names the other, whose line it runs on; the page draws that line with both heads.
    List("h", "v").foreach { key =>
      val withs = List("a publish t", "a consume t").map(id => geometry(id, key)).filter(_.contains("\"with\""))
      assertEquals(withs.size, 1, json)
      assert(withs.exists(w => w.contains("\"with\":\"a publish t\"") || w.contains("\"with\":\"a consume t\"")), json)
    }
    List("hc", "vc").foreach(key => List("a publish t", "a consume t").foreach(id => assert(!geometry(id, key).contains("\"with\""), json)))
    // The page lets either edge stand for the line it shares.
    assert(specPage.contains("if (geo.with && EM.has(geo.with) && EM.get(geo.with)[K]) { twins.push(e); continue; }"))
    assert(specPage.contains("R.edges.set(e.id, r);"))
  }

  // The positions of nodes, the paths of edges and the regions of groups, in both layouts.
  private def drawn(json: String): List[String] = "\"[hv]\":\\{[^}]*\\}".r.findAllIn(json).toList

  // The change marked on the item with this id.
  private def change(json: String, id: String): Option[String] =
    s"\"id\":\"$id\",.*?\"ch\":\"(\\w+)\"".r.findFirstMatchIn(json).map(_.group(1))

  test("a node's name is in the page, and a renamed node is marked changed, with the name the base had") {
    val before = Models.model("service ordersapi as OrdersApi {\n  call paymentsapi\n}\nservice paymentsapi\n")
    val after  = Models.model("service ordersapi as OrdersAPI {\n  call paymentsapi\n}\nservice paymentsapi as PaymentsApi\n")
    val json   = data(Viewer.page(after, Models.evidence(""), Some(before)))
    assert(json.contains(""""id":"ordersapi","kind":"service","name":"OrdersAPI","tech":null,"presence":"built""""), json)
    assert(json.contains(""""ch":"mod","was":{"kind":"service","name":"OrdersApi","tech":null,"presence":"built"}"""), json)
    assert(json.contains(""""ch":"mod","was":{"kind":"service","name":null,"tech":null,"presence":"built"}"""), json)
    assertEquals(change(json, "ordersapi call paymentsapi"), None)
  }

  test("a node's tech is in the page with its anchors, and a node whose tech changes is marked changed, with the tech the base had") {
    val before   = Models.model("service orders on scala {\n  write orders-db\n}\nstore orders-db on postgres\nchannel events on kafka outside\n")
    val after    = Models.model("service orders on scala {\n  write orders-db\n}\nstore orders-db on mysql\nchannel events outside\n")
    val evidence = Models.evidence("store orders-db {\n  at compose.yaml | db:\n  on mysql at compose.yaml | image: mysql:8\n}\n")
    val json     = data(Viewer.page(after, evidence, Some(before)))
    assert(
      json.contains(
        """"id":"orders-db","kind":"store","name":null,"tech":"mysql","presence":"built","anchors":[{"file":"compose.yaml","snippet":"db:"}],""" +
          """"techAnchors":[{"file":"compose.yaml","snippet":"image: mysql:8"}]"""
      ),
      json
    )
    assert(json.contains(""""id":"orders","kind":"service","name":null,"tech":"scala","presence":"built","anchors":[],"techAnchors":[]"""), json)
    assertEquals(""""id":"orders",.*?"ch":(null|"\w+")""".r.findFirstMatchIn(json).map(_.group(1)), Some("null"))
    assertEquals(change(json, "orders-db"), Some("mod"))
    assert(json.contains(""""ch":"mod","was":{"kind":"store","name":null,"tech":"postgres","presence":"built"}"""), json)
    assert(json.contains(""""ch":"mod","was":{"kind":"channel","name":null,"tech":"kafka","presence":"outside"}"""), json)
  }

  test("without a base, the page has no change data") {
    val json = data(Viewer.page(head, Models.evidence("")))
    assert(!json.contains("\"ch\":"))
    assert(!json.contains("\"change\":"))
  }

  test("with a base, nodes, edges and groups are marked added, removed or changed, with what the base had, and the page has no data") {
    val json = data(Viewer.page(head, Models.evidence(""), Some(base)))
    assert(json.contains(""""id":"fraud","kind":"service","name":null,"tech":null,"presence":"built","anchors":[],"techAnchors":[]"""), json)
    assertEquals(change(json, "fraud"), Some("add"))
    assertEquals(change(json, "legacy"), Some("del"))
    assert(
      json.contains(""""id":"checkout call payments","src":"checkout","kind":"call","tgt":"payments","planned":false,"via":"gateway","anchors""""),
      json
    )
    assert(json.contains(""""ch":"mod","was":{"planned":false,"via":null}"""), json)
    assertEquals(change(json, "checkout read orders-db"), Some("del"))
    assert(!json.contains("\"data\":") && !json.contains("\"sensitive\":") && !json.contains("\"schema\":"), json)
    assert(json.contains(""""ch":"mod","was":{"members":["checkout","legacy"],"groups":[]}"""), json)
    assert(json.contains(""""change":{"rules":{"added":["rule no edge from user to any store"],"removed":[]}}"""), json)
  }

  test("with a base, the Map keeps the head's layout, as without a base") {
    val alone = drawn(data(Viewer.page(head, Models.evidence(""))))
    assertEquals(alone.size, 2 * (5 + 4 + 1)) // nodes, edges and the group's region
    assertEquals(drawn(data(Viewer.page(head, Models.evidence(""), Some(base)))), alone)
  }

  test("with a base, the Change tab's layout holds the head and what it removed, with the removed nodes in the groups they were in") {
    val json = data(Viewer.page(head, Models.evidence(""), Some(base)))
    assert(
      """"id":"legacy","kind":"service","name":null,"tech":null,"presence":"built","anchors":\[\],"techAnchors":\[\],"h":null,"v":null,"hc":\{"x"""".r
        .findFirstIn(json)
        .isDefined,
      json
    )
    assert(json.contains(""""id":"shop","members":["checkout","fraud","legacy"]"""), json)
    assertEquals("\"h\":\\{\"d\":\"M".r.findAllIn(json).size, 4)
    assertEquals("\"hc\":\\{\"d\":\"M".r.findAllIn(json).size, 6)
  }

  test("on the Change tab, edges of one kind changed in different ways leave a node on lines of their own") {
    val before                            = Models.model("actor user {\n  call a\n  call b\n}\nservice a\nservice b\nservice c\n")
    val after                             = Models.model("actor user {\n  call a\n  call b via proxy\n  call c\n}\nservice a\nservice b\nservice c\n")
    val json                              = data(Viewer.page(after, Models.evidence(""), Some(before)))
    def starts(key: String): List[String] = List("a", "b", "c").flatMap { t =>
      s"\"id\":\"user call $t\",.*?\"$key\":\\{\"d\":\"M([^ ]+) ".r.findFirstMatchIn(json).map(_.group(1))
    }
    assertEquals(starts("h").size, 3, json)
    assertEquals(starts("h").distinct.size, 1, json)
    assertEquals(starts("hc").distinct.size, 3, json)
  }

  test("on the Change tab, a call a service adds to itself is marked added and drawn as its loop, and no node moves") {
    val before                                        = Models.model("service a {\n  call b\n}\nservice b\n")
    val after                                         = Models.model("service a {\n  call a\n  call b\n}\nservice b\n")
    val json                                          = data(Viewer.page(after, Models.evidence(""), Some(before)))
    def route(key: String): Option[String]            = s"\"id\":\"a call a\",.*?\"$key\":\\{\"d\":\"([^\"]+)\"".r.findFirstMatchIn(json).map(_.group(1))
    def node(id: String, key: String): Option[String] = s"\"id\":\"$id\",\"kind\".*?\"$key\":(\\{[^}]*\\})".r.findFirstMatchIn(json).map(_.group(1))
    assertEquals(change(json, "a call a"), Some("add"))
    assertEquals(change(json, "a call b"), None)
    // The loop sits on the node, as on the Map, since a call to itself plays no part in placing nodes.
    List("h", "v").foreach { k =>
      assert(route(k).nonEmpty, json)
      assertEquals(route(s"${k}c"), route(k))
      List("a", "b").foreach { id =>
        assert(node(id, k).nonEmpty, json)
        assertEquals(node(id, s"${k}c"), node(id, k))
      }
    }
  }

  test("on the Change tab, a call to itself that a service removed while becoming another kind is still drawn as its loop") {
    val before = Models.model("service a planned {\n  call a planned\n}\n")
    List("external a outside", "store a planned", "channel a planned", "actor a").foreach { head =>
      val json = data(Viewer.page(Models.model(head + "\n"), Models.evidence(""), Some(before)))
      assertEquals(change(json, "a call a"), Some("del"), head)
      // A removed edge is drawn only on the Change tab's layouts.
      List("hc", "vc").foreach(k => assert(s"\"id\":\"a call a\",.*?\"$k\":\\{\"d\":\"M".r.findFirstIn(json).nonEmpty, s"$head: $json"))
    }
  }

  // The rules the edge with this id breaks, as the page has them.
  private def breaks(json: String, id: String): Option[String] =
    s"\"id\":\"$id\",.*?\"breaks\":(\\[[^\\]]*\\])".r.findFirstMatchIn(json).map(_.group(1))

  test("each edge carries the rules of the head it breaks, found from the model alone, and none without rules") {
    val model = Models.model(
      """service orders {
        |  call carrier
        |  call payments
        |  write orders-db
        |}
        |service shipping {
        |  call carrier
        |}
        |store orders-db
        |external carrier outside
        |external payments outside
        |
        |rule no call to any external except from shipping to carrier except to payments
        |rule no edge from orders except to orders-db, payments
        |""".stripMargin
    )
    // No evidence and no repository: the rules are evaluated on the model.
    val json  = data(Viewer.page(model, Models.evidence("")))
    assertEquals(
      breaks(json, "orders call carrier"),
      Some(
        """["rule no call to any external except from shipping to carrier except to payments","rule no edge from orders except to orders-db, payments"]"""
      )
    )
    assertEquals(breaks(json, "orders call payments"), Some("[]"))
    assertEquals(breaks(json, "orders write orders-db"), Some("[]"))
    assertEquals(breaks(json, "shipping call carrier"), Some("[]"))
    val plain = data(Viewer.page(base, Models.evidence("")))
    assert(!plain.contains("\"breaks\":[\""), plain)
    assertEquals("\"breaks\":\\[\\]".r.findAllIn(plain).size, 4)
  }

  test("with a base, the head's edges carry the rules they break, and what the head removed breaks none") {
    val json = data(Viewer.page(head.copy(rules = head.rules ++ Models.model("rule no write\n").rules), Models.evidence(""), Some(base)))
    assertEquals(breaks(json, "checkout write orders-db"), Some("""["rule no write"]"""))
    assertEquals(change(json, "checkout write orders-db"), Some("add"))
    assertEquals(breaks(json, "legacy write orders-db"), Some("[]"))
    assertEquals(change(json, "legacy write orders-db"), Some("del"))
  }

  // The payload of a link's fragment: base64url, then raw deflate, then UTF-8.
  // A stream cut short fails with an EOFException.
  private def payload(fragment: String): String = {
    val bytes    = new java.io.ByteArrayInputStream(java.util.Base64.getUrlDecoder.decode(fragment))
    val inflater = new java.util.zip.Inflater(true)
    try new String(new java.util.zip.InflaterInputStream(bytes, inflater).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8)
    finally inflater.end()
  }

  test("a link carries the page's data, deflated in base64url, with the wiremap that made it and the data's format") {
    val viewer   = "https://example.com/view/"
    val change   = Viewer.link(viewer, "1.2.3", head, Models.evidence(""), Some(base))
    assert(change.startsWith(viewer + "#"), change)
    assert(change.endsWith("~change"), change)
    val fragment = change.stripPrefix(viewer + "#").stripSuffix("~change")
    assert(fragment.forall(c => c.isLetterOrDigit || c == '-' || c == '_'), fragment)
    assertEquals(
      payload(fragment),
      s"""{"wiremap":"1.2.3","format":${Viewer.Format},"page":${data(Viewer.page(head, Models.evidence(""), Some(base)))}}"""
    )
    val map      = Viewer.link(viewer, "1.2.3", head, Models.evidence(""))
    assert(map.endsWith("~map"), map)
    assert(payload(map.stripPrefix(viewer + "#").stripSuffix("~map")).endsWith(s""""page":${data(Viewer.page(head, Models.evidence("")))}}"""))
  }

  test("the hosted viewer holds no data, knows its data's format, and loads nothing from outside") {
    val page = Viewer.hosted
    assert(page.contains("const EMBEDDED = /*__DATA__*/null;\nconst LINK"), page.take(200))
    assert(page.contains(s"const FORMAT = ${Viewer.Format};"))
    assert(specPage.contains(s"const FORMAT = ${Viewer.Format};"))
    assert(!page.contains("<script src") && !page.contains("<link"))
    assert(!"(?i)(src|href)=\"(https?:)?//".r.findFirstIn(page).isDefined)
  }

  test("the docs site hosts the viewer of this build: scripts/docs-demo.sh writes it") {
    val root   = Iterator
      .iterate(java.nio.file.Paths.get("").toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(p => java.nio.file.Files.exists(p.resolve("build.sbt")))
    val hosted = root.map(_.resolve("docs/public/view/index.html")).filter(java.nio.file.Files.exists(_)).map(java.nio.file.Files.readString)
    assert(hosted.contains(Viewer.hosted), "docs/public/view/index.html is missing or stale: run scripts/docs-demo.sh")
  }

  test("a job is drawn with a shape of its own, notched where nothing arrives, and its tech is a language") {
    val page  = Viewer.page(Models.model("job nightly-report on sql {\n  read orders-db\n}\nstore orders-db\n"), Models.evidence(""))
    assert(data(page).contains(""""id":"nightly-report","kind":"job","name":null,"tech":"sql""""))
    assert(page.contains("--k-job:"))
    assert(page.contains("""const KINDS = ["actor", "service", "job", "store", "channel", "external"];"""))
    assert(page.contains("""job: '<g class="ico">"""))
    assert(page.contains("""n.kind === "service" || n.kind === "job" ? "language" : "engine""""))
    val shape = Shapes.of(wiremap.model.NodeKind.Job, "nightly-report", Mode.Wide)
    assertEquals((shape.in, shape.out), (Point(-shape.halfWidth + 8, 0), Point(shape.halfWidth, 0)))
  }

  // The centre of a node in a layout of a page's data.
  private def at(json: String, id: String, key: String): (Double, Double) = {
    val m = s""""id":${Pattern.quote(str(id))},.*?"$key":\\{"x":([-\\d.]+),"y":([-\\d.]+)""".r.findFirstMatchIn(json)
    m.fold(fail(s"$id has no $key position"))(m => (m.group(1).toDouble, m.group(2).toDouble))
  }

  // The box of the boundary's region in a layout of a page's data.
  private def frame(json: String, key: String): List[Double] =
    s""""boundary":\\{.*?"$key":\\{"box":\\[([^\\]]*)\\]""".r
      .findFirstMatchIn(json)
      .fold(fail(s"no boundary in $key"))(_.group(1).split(",").toList.map(_.toDouble))

  test("with no group and an outside node, the Map frames the repository's own nodes, actors aside, in a boundary named after its folder") {
    val text    = "service api {\n  call auth\n  write db\n}\nservice auth outside\nstore db\nactor user {\n  call api\n}\n"
    val model   = Models.model(text)
    val json    = data(Viewer.page(model, Models.evidence(""), folder = Some("shop")))
    assert(json.contains(""""boundary":{"name":"shop","h":{"box":"""), json)
    List("h", "v").foreach { key =>
      frame(json, key) match {
        case List(left, top, width, height) =>
          def inside(id: String): Boolean = { val (x, y) = at(json, id, key); x > left && x < left + width && y > top && y < top + height }
          assert(inside("api") && inside("db"), key)
          assert(!inside("auth") && !inside("user"), key)
        case box                            => fail(s"the boundary's box in $key is $box")
      }
    }
    // It is in no list of groups, and nothing else names it.
    assert(json.contains(""""groups":[]"""), json)
    assertEquals("shop".r.findAllIn(json).size, 1)
    // A change carries it in the Change tab's layouts too.
    assert(data(Viewer.page(model, Models.evidence(""), Some(model), Some("shop"))).contains(""""hc":{"box":"""))
    // Without a folder, with a group or with no outside node, there is none, and the data is what it was.
    val grouped = Models.model(text + "group core {\n  member api\n}\n")
    val own     = Models.model(text.replace(" outside", ""))
    assert(!data(Viewer.page(grouped, Models.evidence(""), folder = Some("shop"))).contains("boundary"))
    assert(!data(Viewer.page(own, Models.evidence(""), folder = Some("shop"))).contains("boundary"))
    assertEquals(data(Viewer.page(own, Models.evidence(""), folder = Some("shop"))), data(Viewer.page(own, Models.evidence(""))))
    assert(!data(Viewer.page(model, Models.evidence(""))).contains("boundary"))
  }

  test("the boundary needs two of the repository's own nodes, actors aside, and fits them however many outside nodes share their layers") {
    val outside = (1 to 20).map(i => if (i % 3 == 0) s"store s$i outside\n" else s"external e$i outside\n").mkString
    val acts    = (1 to 20).map(i => if (i % 3 == 0) s"  read s$i\n" else s"  call e$i\n").mkString
    // One own service: no boundary, and the data is what it is without a folder.
    val one     = Models.model(s"service plausible {\n$acts}\nactor user {\n  call plausible\n}\n$outside")
    assert(!data(Viewer.page(one, Models.evidence(""), folder = Some("shop"))).contains("boundary"))
    assertEquals(data(Viewer.page(one, Models.evidence(""), folder = Some("shop"))), data(Viewer.page(one, Models.evidence(""))))
    // A service and its store, called by an actor with every outside node, so that they share a tall layer with them.
    val two     = Models.model(s"actor user {\n$acts  call api\n}\nservice api {\n  write db\n}\nstore db\n$outside")
    val json    = data(Viewer.page(two, Models.evidence(""), folder = Some("shop")))
    List("h", "v").foreach { key =>
      frame(json, key) match {
        case List(left, top, width, height) =>
          val own            = List("api", "db").map(at(json, _, key))
          own.foreach((x, y) => assert(x > left && x < left + width && y > top && y < top + height, s"$key: $x, $y"))
          // Across the layers, the box is no larger than its nodes, its name and the padding around them.
          val (spread, size) =
            if (key == "h") (own.map(_._2).max - own.map(_._2).min, height) else (own.map(_._1).max - own.map(_._1).min, width)
          assert(size - spread <= 160, s"$key: the box is $size across for nodes $spread apart")
        case box                            => fail(s"the boundary's box in $key is $box")
      }
    }
  }

  test("a node's tech anchors are those that repeat its tech") {
    val model    = Models.model("store db on mysql\n")
    val evidence = Models.evidence("store db {\n  at deploy.yaml | db:\n  on mysql known | the console\n  on postgres known | the old console\n}\n")
    assert(data(Viewer.page(model, evidence)).contains(""""techAnchors":[{"known":"the console"}]"""))
  }

  // Whether the layout under `key` draws the node or the edge with this id, which the page then finds in its own fields.
  private def drawnAt(json: String, id: String, key: String): Boolean =
    s""""id":${Pattern.quote(str(id))},"(?:kind|src)":(?:[^{}]|\\{[^{}]*\\})*?"$key":(null|\\{)""".r
      .findFirstMatchIn(json)
      .fold(fail(s"no $id in $json"))(_.group(1) != "null")

  // Whether the layout under `key` draws the bundle with this id, whose fields follow its edges.
  private def bundleAt(json: String, id: String, key: String): Boolean =
    s""""id":${Pattern.quote(str(id))},"name":[^{}]*?"edges":\\[.*?\\}\\],(?:"\\w+":(?:null|\\{[^{}]*\\}),)*?"$key":(null|\\{)""".r
      .findFirstMatchIn(json)
      .fold(fail(s"no $id in $json"))(_.group(1) != "null")

  private val outside = "external a outside\nexternal b outside\nexternal c outside\nexternal d outside\n"

  test("three or more outside externals that the same nodes reach in the same ways, and nothing else touches, are drawn as one node") {
    val model = Models.model(
      "service api {\n  call a\n  call b\n  call c\n  call d\n}\nservice web {\n  call d\n}\n" + outside
    )
    val json  = data(Viewer.page(model, Models.evidence("")))
    assert(
      json.contains(
        """"bundles":[{"id":"+3 a","name":"3 outside systems","members":["a","b","c"],"edges":[{"id":"api call +3 a","src":"api","kind":"call",""" +
          """"tgt":"+3 a","members":["api call a","api call b","api call c"],"planned":false,"h":{"d":"M"""
      ),
      json
    )
    List("h", "v").foreach { key =>
      assert(!drawnAt(json, "a", key) && !drawnAt(json, "api call a", key), key)
      // d is also reached by web, so it stays a node of its own.
      assert(drawnAt(json, "d", key) && drawnAt(json, "api call d", key) && drawnAt(json, "web call d", key), key)
      assert(json.contains(s""""edges":[{"id":"api call +3 a"""), json)
    }
    // Each external is still in the page with its own edges, for the bundle's panel.
    assert(json.contains(""""id":"api call b","src":"api","kind":"call","tgt":"b","planned":false,"via":null,"anchors":[]"""), json)
  }

  test("two alike externals, or externals reached by different nodes, with edges of their own or in a group, are not bundled") {
    val two     = Models.model("service api {\n  call a\n  call b\n}\nexternal a outside\nexternal b outside\n")
    val apart   = Models.model("service api {\n  call a\n  call b\n}\nservice web {\n  call c\n  call d\n}\n" + outside)
    val acting  = Models.model(
      "service api {\n  call a\n  call b\n  call c\n}\n" + outside.replace("external c outside\n", "external c outside {\n  call d\n}\n")
    )
    val grouped = Models.model("service api {\n  call a\n  call b\n  call c\n}\n" + outside + "group vendors {\n  member c\n}\n")
    val kinds   = Models.model("service api {\n  call a\n  call b\n  call c\n}\nservice web {\n  call a\n  call b\n}\n" + outside)
    List(two, apart, acting, grouped, kinds).foreach(m => assert(!data(Viewer.page(m, Models.evidence(""))).contains("bundles"), m))
  }

  test("the Change tab bundles only the externals that the change leaves as they were, with all their edges") {
    val base = Models.model("service api {\n  call a\n  call b\n  call c\n  call d\n  call e\n}\n" + outside + "external e outside\n")
    // d's call goes through a proxy, e goes and f arrives.
    val head =
      Models.model("service api {\n  call a\n  call b\n  call c\n  call d via proxy\n  call f\n}\n" + outside + "external f outside\n")
    val json = data(Viewer.page(head, Models.evidence(""), Some(base)))
    assert(json.contains(""""bundles":[{"id":"+5 a","name":"5 outside systems","members":["a","b","c","d","f"],"""), json)
    assert(json.contains("""{"id":"+3 a","name":"3 outside systems","members":["a","b","c"],"""), json)
    // The Map draws the head's bundle, and the Change tab its own, beside what the change touched.
    assert(bundleAt(json, "+5 a", "h") && bundleAt(json, "+5 a", "v") && !bundleAt(json, "+5 a", "hc") && !bundleAt(json, "+5 a", "vc"))
    assert(!bundleAt(json, "+3 a", "h") && !bundleAt(json, "+3 a", "v") && bundleAt(json, "+3 a", "hc") && bundleAt(json, "+3 a", "vc"))
    List("d", "e", "f", "api call d", "api call e", "api call f").foreach(id => assert(drawnAt(json, id, "hc") && drawnAt(json, id, "vc"), id))
    List("a", "api call a").foreach(id => assert(!drawnAt(json, id, "hc") && !drawnAt(json, id, "h"), id))
  }

  // The label the Map draws for the node with this id, when it isn't its name or id.
  private def label(json: String, id: String): Option[String] =
    s""""id":${Pattern.quote(str(id))},"kind":[^{}]*?("label":"([^"]*)"|"h":)""".r.findFirstMatchIn(json).flatMap(m => Option(m.group(2)))

  test("a service, job, store or channel with no name and a dotted id is drawn as its last segment, and the layout makes room for that") {
    val model = Models.model(
      "service net.example.orders.domain.Order {\n  publish net.example.orders.sagas.CreateOrderSaga-reply\n}\nchannel net.example.orders.sagas.CreateOrderSaga-reply\n" +
        "service plain\nservice net.example.Named as Billing\njob batch.nightly\nstore db.main\n"
    )
    val json  = data(Viewer.page(model, Models.evidence("")))
    assertEquals(label(json, "net.example.orders.domain.Order"), Some("Order"))
    assertEquals(label(json, "net.example.orders.sagas.CreateOrderSaga-reply"), Some("CreateOrderSaga-reply"))
    assertEquals(label(json, "batch.nightly"), Some("nightly"))
    assertEquals(label(json, "db.main"), Some("main"))
    assertEquals(label(json, "plain"), None)
    assertEquals(label(json, "net.example.Named"), None)
    // The id stays the node's id, with no name, and the glyph is as wide as the label needs.
    assert(json.contains(""""id":"net.example.orders.domain.Order","kind":"service","name":null,"""), json)
    val hw    = s""""id":"net.example.orders.domain.Order",.*?"h":\\{"x":[-\\d.]+,"y":[-\\d.]+,"hw":([\\d.]+)""".r
      .findFirstMatchIn(json)
      .map(_.group(1).toDouble)
    assertEquals(hw, Some(Shapes.of(wiremap.model.NodeKind.Service, "Order", Mode.Wide).halfWidth))
    // Without dots, a node is as it was.
    val flat  = Models.model("service plain {\n  call other\n}\nservice other\n")
    assert(!data(Viewer.page(flat, Models.evidence(""))).contains("\"label\""))
  }

  test("nodes whose last segments are alike take more of them until their labels differ, from each other and from other nodes' labels") {
    val model = Models.model(
      "service net.a.b.Order\nstore net.c.b.Order\nservice org.x.Payment\nservice Payment\njob org.y.Shipping\nservice z.Ship as Shipping\n" +
        "channel p.q.Event\nchannel q.Event\nexternal Refund outside\nservice org.Refund\n"
    )
    val json  = data(Viewer.page(model, Models.evidence("")))
    assertEquals(label(json, "net.a.b.Order"), Some("a.b.Order"))
    assertEquals(label(json, "net.c.b.Order"), Some("c.b.Order"))
    // A label also keeps apart from the id of a node with no dots and from a name.
    assertEquals(label(json, "org.x.Payment"), Some("x.Payment"))
    assertEquals(label(json, "org.y.Shipping"), Some("y.Shipping"))
    assertEquals(label(json, "org.Refund"), None)
    // Both would be Event, then q.Event, so each keeps its whole id.
    assertEquals(label(json, "p.q.Event"), None)
    assertEquals(label(json, "q.Event"), None)
  }

  test("externals keep their dotted ids, which are hosts") {
    val model = Models.model(
      "service api {\n  call api.example.com\n  call accounts.google.com\n}\nexternal api.example.com outside\nexternal accounts.google.com outside\n"
    )
    val json  = data(Viewer.page(model, Models.evidence("")))
    assert(!json.contains("\"label\""), json)
  }

  // ---------- the Processes tab ----------

  private val nothing = (Model(Nil, Nil, Nil, Nil), Evidence(Nil, Nil, Nil))

  test("the Processes tab carries the contexts' nodes, edges and groups under layout keys of their own, with what the page says of each") {
    val json     = data(Viewer.page(nothing._1, nothing._2, contexts = Models.processes))
    // A box for each of the tab's layouts, beside the Map's, and nothing for the Map to draw.
    assert(json.startsWith("""{"box":{"h":["""), json.take(100))
    List("hp", "vp").foreach(key => assert(s""""$key":\\[[\\d.]+,""".r.findFirstIn(json).isDefined, s"no box for $key"))
    assert(json.contains(""""groups":[],"processes":{"nodes":["""), json.take(100))
    // A comment before a declaration is its description; an aggregate without one of its own takes its context's.
    assert(
      json.contains(
        "\"id\":\"order\",\"kind\":\"aggregate\",\"name\":\"Order\",\"tech\":null,\"presence\":\"built\"," +
          "\"doc\":\"What a buyer asks for.\",\"hp\":{\""
      ),
      json
    )
    // A state is a node of its own, under the id of its aggregate's node and its own.
    assert(json.contains(""""id":"order.created","kind":"state","name":"Created","tech":null,"presence":"built","hp":{"x":"""), json)
    assert(json.contains(""""id":"order.paid","kind":"state","name":"Paid","tech":null,"presence":"built","hp":{"x":"""), json)
    // An `in none` line names no state, so the command that creates the aggregate has only what it emits: its data ends with where each
    // layout puts it.
    assert(
      json.contains(
        "\"id\":\"place-order\",\"kind\":\"command\",\"name\":\"PlaceOrder\",\"tech\":null,\"presence\":\"built\"," +
          "\"doc\":\"Books what the buyer asked for.\",\"hp\":{\""
      ),
      json
    )
    assert(
      json.contains(
        "\"id\":\"capture-payment\",\"kind\":\"job\",\"name\":\"CapturePayment\",\"tech\":null,\"presence\":\"built\"," +
          "\"doc\":\"Takes the money at the provider.\",\"service\":\"payment-service\",\"after\":\"5m\",\"hp\":{\""
      ),
      json
    )
    assert(
      json.contains(
        "\"id\":\"place-order emit order-placed\",\"src\":\"place-order\",\"kind\":\"emit\",\"tgt\":\"order-placed\",\"planned\":false," +
          "\"via\":null,\"anchors\":[],\"breaks\":[],\"hp\":{\"d\":\"M"
      ),
      json
    )
    // An edge that names a state reaches the node of that state, whichever of the three kinds wrote it.
    val toStates = List(
      ("pay-order", "in", "order.created"),
      ("order-paid", "from", "order.created"),
      ("order-paid", "to", "order.paid"),
      ("order-placed", "to", "order.created")
    )
    toStates.foreach { (source, kind, target) =>
      assert(
        json.contains(
          s""""id":"$source $kind $target","src":"$source","kind":"$kind","tgt":"$target","planned":false,""" + s""""via":null,"anchors":[],"breaks":[],"hp":{"d":"M"""
        ),
        s"$source $kind $target"
      )
    }
    assert(!json.contains(""""tgt":"none""""), json)
    // A group for each context, holding its aggregate, its commands and its events, and inside it one for the states of its aggregate,
    // which holds the aggregate too; and a group for each external, which says which it is.
    assert(
      json.contains(
        "\"id\":\"order\",\"kind\":\"context\",\"members\":[\"order\",\"pay-order\",\"place-order\",\"order-paid\",\"order-placed\"]," +
          "\"groups\":[\"order.states\"],\"nodes\":[\"order\",\"order-paid\",\"order-placed\",\"order.created\",\"order.paid\",\"pay-order\",\"place-order\"]," +
          "\"anchors\":[],\"memberAnchors\":[],\"doc\":\"What a buyer asks for.\",\"hp\":{\"box\":["
      ),
      json
    )
    assert(
      json.contains(
        "\"id\":\"order.states\",\"kind\":\"aggregate\",\"members\":[\"order\",\"order.created\",\"order.paid\"]," +
          "\"groups\":[],\"nodes\":[\"order\",\"order.created\",\"order.paid\"],\"anchors\":[],\"memberAnchors\":[],\"hp\":{\"box\":["
      ),
      json
    )
    assert(
      json.contains(
        "\"id\":\"payment-provider\",\"kind\":\"external\",\"members\":[\"capture-on-provider\"],\"groups\":[],\"nodes\":[\"capture-on-provider\"]," +
          "\"anchors\":[],\"memberAnchors\":[],\"hp\":{\"box\":["
      ),
      json
    )
  }

  test("a repository without contexts leaves the page's data as it was") {
    val json = data(specPage)
    assert(!json.contains("\"hp\"") && !json.contains("\"processes\""), json.take(200))
    assertEquals(data(Viewer.page(nothing._1, nothing._2, contexts = ContextModel(Nil, Nil, Nil))), data(Viewer.page(nothing._1, nothing._2)))
  }

  test(
    "on the Processes tab, a context's nodes lie inside its region, its states inside that of their aggregate too, and a job outside every region"
  ) {
    val json                                                    = data(Viewer.page(nothing._1, nothing._2, contexts = Models.processes))
    val members                                                 = Map(
      "order"            -> List("order", "pay-order", "place-order", "order-paid", "order-placed", "order.created", "order.paid"),
      "order.states"     -> List("order", "order.created", "order.paid"),
      "stock"            -> List("stock", "reserve-stock"),
      "payment"          -> List("payment", "record-capture"),
      "payment-provider" -> List("capture-on-provider")
    )
    // The region of the context, of the states of its aggregate or of the external `id` in the layout `key`: its left, top, width and height.
    // A group follows its kind by its members, which tells it from an aggregate's node.
    def region(id: String, key: String): List[Double]           =
      s""""id":${Pattern.quote(str(id))},"kind":"(?:context|external|aggregate)","members":.*?"$key":\\{"box":\\[([^\\]]*)\\]""".r
        .findFirstMatchIn(json)
        .fold(fail(s"no region of $id in $key"))(_.group(1).split(",").toList.map(_.toDouble))
    def within(p: (Double, Double), box: List[Double]): Boolean = box match {
      case List(left, top, width, height) => p._1 > left && p._1 < left + width && p._2 > top && p._2 < top + height
      case other                          => fail(s"the region is $other")
    }
    List("hp", "vp").foreach { key =>
      val regions = members.map((id, _) => id -> region(id, key))
      members.foreach((id, nodes) => nodes.foreach(n => assert(within(at(json, n, key), regions(id)), s"$n lies outside $id in $key")))
      val job     = at(json, "capture-payment", key)
      assert(regions.values.forall(box => !within(job, box)), s"$key: the job lies in a context")
    }
  }

  test(
    "on the Processes tab, the states of an aggregate run along the top of its context on wide screens and below its commands and events on narrow ones"
  ) {
    val json = data(Viewer.page(nothing._1, nothing._2, contexts = Models.processes))
    val rest = List("pay-order", "place-order", "order-paid", "order-placed")
    List("order.created", "order.paid").foreach { state =>
      rest.foreach(n => assert(at(json, state, "hp")._2 < at(json, n, "hp")._2, s"$state lies below $n on a wide screen"))
      rest.foreach(n => assert(at(json, state, "vp")._2 > at(json, n, "vp")._2, s"$state lies above $n on a narrow screen"))
    }
  }

  // The start and the end of the path of the edge with this id, in the layout `key`.
  private def ends(json: String, id: String, key: String): ((Double, Double), (Double, Double)) = {
    val path                                                       =
      s""""id":${Pattern.quote(str(id))},.*?"$key":\\{"d":"([^"]+)"""".r.findFirstMatchIn(json).fold(fail(s"no path of $id in $key"))(_.group(1))
    val points                                                     = """(-?[\d.]+),(-?[\d.]+)""".r.findAllMatchIn(path).toList
    def pair(m: scala.util.matching.Regex.Match): (Double, Double) = (m.group(1).toDouble, m.group(2).toDouble)
    (points.headOption, points.lastOption) match {
      case (Some(first), Some(last)) => (pair(first), pair(last))
      case _                         => fail(s"the path of $id in $key is $path")
    }
  }

  test("an edge that names a state ends there, where its head is, in both layouts") {
    val json = data(Viewer.page(nothing._1, nothing._2, contexts = Models.processes))
    List("hp", "vp").foreach { key =>
      // The node, of the two, whose centre a point lies nearer to.
      def nearer(p: (Double, Double), a: String, b: String): String = {
        val (pa, pb) = (at(json, a, key), at(json, b, key))
        if (math.hypot(p._1 - pa._1, p._2 - pa._2) < math.hypot(p._1 - pb._1, p._2 - pb._2)) a else b
      }
      val edges                                                     = List(
        ("pay-order", "in", "order.created"),
        ("order-paid", "from", "order.created"),
        ("order-paid", "to", "order.paid"),
        ("order-placed", "to", "order.created")
      )
      edges.foreach { (source, kind, target) =>
        val (start, end) = ends(json, s"$source $kind $target", key)
        assertEquals((nearer(start, source, target), nearer(end, source, target)), (source, target), s"$source $kind $target in $key")
      }
    }
  }

  test("on wide screens, a state sits after the event that moves to it and before the commands and events that apply in it or from it") {
    val json = data(Viewer.page(nothing._1, nothing._2, contexts = Models.processes))
    // A `to` edge runs forward to the state; an `in` or a `from` edge is drawn back to it, from the command or the event to its right.
    List(("order-placed", "order.created"), ("order-paid", "order.paid")).foreach((event, state) =>
      assert(at(json, state, "hp")._1 > at(json, event, "hp")._1, s"$state doesn't follow $event")
    )
    List(("pay-order", "order.created"), ("order-paid", "order.created")).foreach((item, state) =>
      assert(at(json, state, "hp")._1 < at(json, item, "hp")._1, s"$state doesn't come before $item")
    )
  }

  test("an event with several `to` lines has a solid edge to each of those states, and each sits after the event") {
    val json = data(Viewer.page(nothing._1, nothing._2, contexts = Models.branching))
    List("order.cancelled", "order.refunded").foreach { state =>
      assert(json.contains(s""""id":${str(s"order-cancelled to $state")}"""), s"no edge from order-cancelled to $state")
      assert(at(json, state, "hp")._1 > at(json, "order-cancelled", "hp")._1, s"$state doesn't follow order-cancelled")
    }
  }

  test("a state is a pill as wide as its name, with ports at its ends, and on a phone a round node with its name below") {
    val created = Shapes.of(NodeKind.State, "Created", Mode.Wide)
    val longer  = Shapes.of(NodeKind.State, "AwaitingConfirmation", Mode.Wide)
    // The pill grows with its name, from a smallest one.
    assertEquals(created.halfWidth, 41.0)
    assertEquals(Shapes.of(NodeKind.State, "Paid", Mode.Wide).halfWidth, 34.0)
    assert(longer.halfWidth > created.halfWidth)
    assertEquals(created.glyph.height, 38.0)
    assertEquals(created.labels, Nil)
    assertEquals((created.in, created.out), (Point(-created.halfWidth, 0), Point(created.halfWidth, 0)))
    // Its sides are semicircles, so an edge that meets one away from its middle arrives a little inside its box.
    val side    = Shapes.port(NodeKind.State, created, Mode.Wide, leaving = false, offset = 10.0)
    assert(side.x > -created.halfWidth && side.x < -created.halfWidth + 4, side.toString)
    assertEquals(Shapes.port(NodeKind.State, created, Mode.Wide, leaving = false, offset = 0.0), Point(-created.halfWidth, 0))
    val narrow  = Shapes.of(NodeKind.State, "AwaitingConfirmation", Mode.Narrow)
    assertEquals((narrow.glyph, narrow.halfWidth), (Shapes.of(NodeKind.State, "Created", Mode.Narrow).glyph, 16.0))
    assertEquals((narrow.in, narrow.out.y > narrow.glyph.bottom), (Point(0, -16), true))
    assertEquals(narrow.labels.map(_.bottom > narrow.glyph.bottom), List(true))
  }

  test("an aggregate, a command and an event are shaped as a service is, with its ports") {
    List(NodeKind.Aggregate -> "Order", NodeKind.Command -> "PlaceOrder", NodeKind.Event -> "OrderPlaced").foreach { (kind, name) =>
      val service = Shapes.of(NodeKind.Service, name, Mode.Wide)
      val shape   = Shapes.of(kind, name, Mode.Wide)
      assertEquals((shape.glyph, shape.halfWidth, shape.in, shape.out), (service.glyph, service.halfWidth, service.in, service.out), kind.keyword)
      val narrow  = Shapes.of(NodeKind.Service, name, Mode.Narrow)
      val small   = Shapes.of(kind, name, Mode.Narrow)
      assertEquals((small.halfWidth, small.in, small.out), (narrow.halfWidth, narrow.in, narrow.out), kind.keyword)
    }
  }

  test("the page has a Processes tab of the contexts' kinds, edges and regions, which is the only tab without an architecture") {
    val page = Viewer.page(nothing._1, nothing._2, contexts = Models.processes)
    List(
      """views.processes = {""",
      """const PROCESS_KINDS = ["aggregate", "command", "event", "state", "job"];""",
      """aggregate: '<g class="ico">""",
      """command: '<g class="ico">""",
      """event: '<g class="ico">""",
      """state: '<g class="ico">""",
      """emit: "emits", trigger: "triggers", create: "creates", in: "applies in", from: "applies to", to: "moves to" """,
      """.group.external .gbox { stroke-dasharray: 4 3; }""",
      """.edge.k-in .line, .edge.k-from .line { stroke: var(--edge-2); stroke-width: 1.2; stroke-dasharray: 4 3; }""",
      """const BACK_EDGES = new Set(["in", "from"]);""",
      """[["map", "Map"], ["processes", "Processes"], ["change", "Change"]]""",
      """if (PROC && !D.nodes.length && !D.groups.length) delete views.map;""",
      """const k = O + (name === "change" ? "c" : name === "processes" ? "p" : "");"""
    ).foreach(s => assert(page.contains(s), s))
    List("--k-aggregate:", "--k-command:", "--k-event:", "--k-state:").foreach(s => assert(page.contains(s), s))
  }

  test("a link opens on the Processes tab when the repository has contexts and no architecture") {
    val viewer = "https://example.com/view/"
    val link   = Viewer.link(viewer, "1.2.3", nothing._1, nothing._2, contexts = Models.processes)
    assert(link.startsWith(viewer + "#") && link.endsWith("~processes"), link)
    assertEquals(
      payload(link.stripPrefix(viewer + "#").stripSuffix("~processes")),
      s"""{"wiremap":"1.2.3","format":${Viewer.Format},"page":${data(Viewer.page(nothing._1, nothing._2, contexts = Models.processes))}}"""
    )
    assert(Viewer.link(viewer, "1.2.3", head, Models.evidence(""), contexts = Models.processes).endsWith("~map"))
    assert(Viewer.link(viewer, "1.2.3", head, Models.evidence(""), Some(base), contexts = Models.processes).endsWith("~change"))
  }
}
