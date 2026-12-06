package wiremap.cli

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}
import java.nio.file.attribute.{PosixFileAttributeView, PosixFilePermissions}

import scala.collection.mutable.ListBuffer

class MainSuite extends munit.FunSuite with TemporaryFiles {

  /**
    * What a command line printed and returned, and the pages it asked the browser to open.
    */
  final case class Result(code: Int, out: String, err: String, opened: List[Path])

  // Tests never open a browser: `CI` is set unless a test says otherwise, and `open` only records the page.
  private def run(cwd: Path, args: String*): Result = runWith(Map("CI" -> "true"), cwd, args*)

  private def runWith(env: Map[String, String], cwd: Path, args: String*): Result = {
    val out    = new ByteArrayOutputStream
    val err    = new ByteArrayOutputStream
    val opened = ListBuffer.empty[Path]
    val code   = Main.run(args.toList, new PrintStream(out, true, UTF_8), new PrintStream(err, true, UTF_8), env, cwd, opened += _)
    Result(code, out.toString(UTF_8), err.toString(UTF_8), opened.toList)
  }

  private def write(root: Path, path: String, content: String): Unit = {
    val file = root.resolve(path)
    Files.createDirectories(file.getParent): Unit
    Files.write(file, content.getBytes(UTF_8)): Unit
  }

  private def read(root: Path, path: String): String = new String(Files.readAllBytes(root.resolve(path)), UTF_8)

  private val model =
    """service checkout on go {
      |  write orders-db
      |}
      |store orders-db on postgres
      |
      |rule no write to orders-db except from checkout
      |""".stripMargin

  private val evidence =
    """service checkout {
      |  at deploy.yaml | checkout:
      |  on go at go.mod | go 1.22
      |  write orders-db at main.go | db.Open()
      |}
      |store orders-db {
      |  at deploy.yaml | orders-db:
      |  on postgres at deploy.yaml | image: postgres:16
      |}
      |""".stripMargin

  private def repository(model: String = model, evidence: String = evidence, files: Map[String, String] = Map.empty): Path = {
    val root  = temporaryDirectory()
    val known = Map("deploy.yaml" -> "checkout:\norders-db:\n  image: postgres:16\n", "go.mod" -> "go 1.22\n", "main.go" -> "db.Open()\n")
    (known ++ files ++ Map("wiremap/model.txt" -> model, "wiremap/evidence.txt" -> evidence)).foreach((path, content) => write(root, path, content))
    root
  }

  test("the version text reads the version written by the build") {
    assert(Main.versionText.startsWith("wiremap "), Main.versionText)
    assertNotEquals(Main.versionText, "wiremap dev")
  }

  test("no arguments or --help print the usage and exit 0, --version prints the version") {
    val cwd = temporaryDirectory()
    List(Nil, List("--help"), List("view", "-h")).foreach { args =>
      val result = run(cwd, args*)
      assertEquals(result.code, 0)
      assert(result.out.startsWith("Usage: wiremap <command> [options]\n"), result.out)
      assert(List("check", "fmt", "report --base <dir>", "view", "--no-open").forall(result.out.contains), result.out)
    }
    assertEquals(run(cwd, "--version"), Result(0, s"${Main.versionText}\n", "", Nil))
  }

  test("-v and -h are an option's value after --root, --base or --out") {
    val cwd = temporaryDirectory()
    assertEquals(run(cwd, "view", "--root", repository().toString, "--out", "-v"), Result(0, s"${cwd.resolve("-v")}\n", "", Nil))
    assertEquals(run(repository(), "report", "--base", "-h"), Result(1, "", "wiremap: `-h` is not a directory\n", Nil))
  }

  test("a wrong command line exits 2 with the reason on stderr") {
    val root = repository()
    List(
      List("nope")                                -> "unknown command `nope`",
      List("check", "--nope", "x")                -> "Unknown argument",
      List("report", "--root", root.toString)     -> "Missing argument: --base",
      List("check", "--root", root.toString, "x") -> "Unknown argument"
    ).foreach { (args, reason) =>
      val result = run(root, args*)
      assertEquals(result.code, 2, args)
      assertEquals(result.out, "")
      assert(result.err.startsWith("wiremap: ") && result.err.contains(reason), result.err)
    }
  }

  test("check prints nothing and exits 0 on a sound model, from the current directory by default") {
    val root = repository()
    assertEquals(run(root, "check"), Result(0, "", "", Nil))
    assertEquals(run(temporaryDirectory(), "check", "--root", root.toString), Result(0, "", "", Nil))
  }

  test("check prints each problem with its location, rule violations and stale anchors followed by their evidence, then a count") {
    val root = repository(model = model.replace(" except from checkout", ""), files = Map("main.go" -> "db.Dial()\n"))
    assertEquals(
      run(root, "check"),
      Result(
        1,
        """wiremap/model.txt:2: checkout write orders-db breaks `rule no write to orders-db` (line 6)
          |  at main.go | db.Open() (wiremap/evidence.txt:4)
          |wiremap/evidence.txt:4: the snippet does not appear in `main.go`
          |  at main.go | db.Open()
          |2 problems
          |""".stripMargin,
        "",
        Nil
      )
    )
  }

  test("check under --root prefixes each problem with the root as given, and exits 1 when the root isn't a directory") {
    val root    = repository(model = model.replace(" except from checkout", ""), files = Map("main.go" -> "db.Dial()\n"))
    val cwd     = temporaryDirectory()
    val problem = s"$root/wiremap/evidence.txt:4: the snippet does not appear in `main.go`\n  at main.go | db.Open()\n"
    val result  = run(cwd, "check", "--root", s"$root/")
    assertEquals(result.code, 1)
    assert(result.out.contains(problem) && result.out.startsWith(s"$root/wiremap/model.txt:2: "), result.out)
    assertEquals(run(cwd, "check", "--root", "nope"), Result(1, "", "wiremap: `nope` is not a directory\n", Nil))
    assertEquals(run(cwd, "fmt", "--root", "nope"), Result(1, "", "wiremap: `nope` is not a directory\n", Nil))
  }

  test("check fails on a file that isn't canonical and on a root with no model") {
    val root  = repository(model = model.replace("store orders-db on postgres\n", "store orders-db   on postgres\n"))
    assertEquals(
      run(root, "check"),
      Result(1, "wiremap/model.txt:4: not in canonical form (wiremap fmt fixes it): expected `store orders-db on postgres`\n1 problem\n", "", Nil)
    )
    val empty = temporaryDirectory()
    assertEquals(
      run(empty, "check").out,
      "wiremap/model.txt: the file does not exist\nwiremap/evidence.txt: the file does not exist\n2 problems\n"
    )
  }

  test("fmt rewrites the files that aren't canonical, prints them, and changes nothing the second time") {
    val messy =
      "store orders-db   on postgres\r\n# the service\nservice checkout on go {\n    write orders-db\n}\n\n\nrule no write to orders-db except from checkout"
    val root  = repository(model = messy)
    assertEquals(run(root, "fmt"), Result(0, "wiremap/model.txt\n", "", Nil))
    assertEquals(read(root, "wiremap/model.txt"), s"# the service\n$model")
    assertEquals(read(root, "wiremap/evidence.txt"), evidence)
    assertEquals(run(root, "fmt"), Result(0, "", "", Nil))
    assertEquals(read(root, "wiremap/model.txt"), s"# the service\n$model")
    assertEquals(run(root, "check").code, 0)
  }

  test("fmt refuses files that don't parse: it prints their syntax problems and changes nothing") {
    val broken = "service checkout {\n  write orders-db\n"
    val messy  = evidence.replace("  at deploy.yaml | checkout:", "    at deploy.yaml | checkout:")
    val root   = repository(model = broken, evidence = messy)
    val result = run(root, "fmt", "--root", root.toString)
    assertEquals(result.code, 1)
    assert(result.out.startsWith(s"$root/wiremap/model.txt:"), result.out)
    assert(result.out.endsWith("1 problem\n"), result.out)
    assertEquals(read(root, "wiremap/model.txt"), broken)
    assertEquals(read(root, "wiremap/evidence.txt"), messy)
  }

  test("fmt --root link/.. rewrites the parent of the link's target, not the current directory") {
    val messy  = model.replace("store orders-db on postgres\n", "store orders-db   on postgres\n")
    val target = repository(model = messy)
    val cwd    = repository(model = messy)
    Files.createDirectories(target.resolve("sub")): Unit
    Files.createSymbolicLink(cwd.resolve("link"), target.resolve("sub")): Unit
    assertEquals(run(cwd, "fmt", "--root", "link/.."), Result(0, "link/../wiremap/model.txt\n", "", Nil))
    assertEquals(read(target, "wiremap/model.txt"), model)
    assertEquals(read(cwd, "wiremap/model.txt"), messy)
  }

  private val headModel = model.replace("  write orders-db\n", "  write orders-db via pgbouncer\n")

  private val headReport =
    """# Architecture change
      |
      |1 edge changed.
      |
      |## Edges
      |
      |### Changed
      |
      |- `checkout write orders-db via pgbouncer`
      |  - via: none → `pgbouncer`
      |  - `at main.go | db.Open()`
      |""".stripMargin

  test("report prints the change from the base to the head in Markdown, the same bytes every time") {
    val base = repository()
    val head = repository(model = headModel)
    assertEquals(run(head, "report", "--base", base.toString), Result(0, headReport, "", Nil))
    assertEquals(run(base, "report", "--base", base.toString, "--root", head.toString), Result(0, headReport, "", Nil))
  }

  test("report from a base without wiremap/ reports everything as added") {
    val base   = temporaryDirectory()
    val result = run(repository(), "report", "--base", base.toString)
    assertEquals(result.code, 0)
    assert(result.out.startsWith("# Architecture change\n\n2 nodes added; 1 edge added; 1 rule added.\n"), result.out)
  }

  test("report exits 1 with the problems on stderr when a model doesn't parse, or the base isn't a directory") {
    val base    = repository(model = "service checkout {\n")
    val result  = run(repository(), "report", "--base", base.toString)
    assertEquals(result.code, 1)
    assertEquals(result.out, "")
    assert(result.err.startsWith(s"$base/wiremap/model.txt:"), result.err)
    val missing = base.resolve("missing").toString
    assertEquals(run(repository(), "report", "--base", missing), Result(1, "", s"wiremap: `$missing` is not a directory\n", Nil))
  }

  test("report exits 1 when the report can't be written to stdout") {
    val full = new java.io.OutputStream { def write(b: Int): Unit = throw new java.io.IOException("no space left on device") }
    val err  = new ByteArrayOutputStream
    val base = repository()
    val code = Main.run(
      List("report", "--base", base.toString),
      new PrintStream(full, true, UTF_8),
      new PrintStream(err, true, UTF_8),
      Map("CI" -> "true"),
      repository(),
      _ => ()
    )
    assertEquals((code, err.toString(UTF_8)), (1, "wiremap: the report can't be written\n"))
  }

  test("report doesn't take a base whose wiremap/ can't be looked up for an empty one") {
    val base = repository()
    assume(Files.getFileStore(base).supportsFileAttributeView(classOf[PosixFileAttributeView]), "the file system has no POSIX permissions")
    Files.setPosixFilePermissions(base, PosixFilePermissions.fromString("rw-------")): Unit
    try {
      assume(!Files.isReadable(base.resolve("wiremap/model.txt")), "the permissions don't apply, as for root")
      val result = run(repository(), "report", "--base", base.toString)
      assertEquals(result.code, 1)
      assertEquals(result.out, "")
    } finally Files.setPosixFilePermissions(base, PosixFilePermissions.fromString("rwx------")): Unit
  }

  test("view writes the page to wiremap.html in the current directory, prints its path, and doesn't open it under CI") {
    val root   = repository()
    val cwd    = temporaryDirectory()
    val result = run(cwd, "view", "--root", root.toString)
    val page   = cwd.resolve("wiremap.html")
    assertEquals(result, Result(0, s"$page\n", "", Nil))
    assert(read(cwd, "wiremap.html").startsWith("<!doctype html>"), read(cwd, "wiremap.html").take(100))
    assert(read(cwd, "wiremap.html").contains("orders-db"))
  }

  test("view names the boundary around a model's own nodes after the repository's folder") {
    val root = repository(model = model + "external pay outside\n")
    val cwd  = temporaryDirectory()
    assertEquals(run(cwd, "view", "--root", root.toString, "--no-open").code, 0)
    assert(read(cwd, "wiremap.html").contains(s""""boundary":{"name":"${root.getFileName}""""))
  }

  test("view with a base writes the change page to --out, the same bytes every time, and --no-open keeps it closed") {
    val base  = repository()
    val head  = repository(model = headModel)
    val out   = temporaryDirectory()
    val first = runWith(Map.empty, head, "view", "--base", base.toString, "--out", out.resolve("a.html").toString, "--no-open")
    assertEquals(first, Result(0, s"${out.resolve("a.html")}\n", "", Nil))
    assertEquals(run(head, "view", "--base", base.toString, "--out", out.resolve("b.html").toString).code, 0)
    assertEquals(read(out, "a.html"), read(out, "b.html"))
    assertNotEquals(
      read(out, "a.html"), {
        run(head, "view", "--out", out.resolve("c.html").toString): Unit
        read(out, "c.html")
      }
    )
  }

  test("view exits 1 when the head has no model") {
    val cwd    = temporaryDirectory()
    val result = run(cwd, "view", "--no-open")
    assertEquals(result.code, 1)
    assertEquals(result.err, "wiremap/model.txt: the file does not exist\nwiremap/evidence.txt: the file does not exist\n")
    assert(!Files.exists(cwd.resolve("wiremap.html")))
  }

  test("report --link ends with a link that opens the change in the hosted viewer, which WIREMAP_VIEWER_URL can point elsewhere") {
    val base   = repository()
    val head   = repository(model = headModel)
    val result = run(head, "report", "--base", base.toString, "--link")
    assertEquals(result.code, 0)
    assert(result.out.startsWith(headReport + "\n[Open in the viewer](https://ghostdogpr.github.io/wiremap/view/#"), result.out)
    assert(result.out.endsWith("~change)\n"), result.out)
    val local  = runWith(Map("CI" -> "true", "WIREMAP_VIEWER_URL" -> "http://localhost:5179/view/"), head, "report", "--base", base.toString, "--link")
    assert(local.out.contains("](http://localhost:5179/view/#"), local.out)
  }

  test("view --link prints the link instead of writing a page, on the Map without a base, never opens it, and doesn't take --out") {
    val root  = repository()
    // Without CI or --no-open, which keep a page closed: printing a link opens nothing.
    val plain = runWith(Map.empty, root, "view", "--link")
    assertEquals(plain.code, 0)
    assertEquals(plain.opened, Nil)
    assert(plain.out.startsWith("https://ghostdogpr.github.io/wiremap/view/#") && plain.out.endsWith("~map\n"), plain.out)
    assert(run(root, "view", "--link", "--base", repository().toString).out.endsWith("~change\n"))
    assert(!Files.exists(root.resolve("wiremap.html")))
    assertEquals(
      run(root, "view", "--link", "--out", "x.html"),
      Result(2, "", "wiremap: --link prints a link and writes no page, so it doesn't take --out\n", Nil)
    )
  }

  // ---------- the contexts ----------

  private val orderFile    = "wiremap/context/order.txt"
  private val captureFile  = "wiremap/job/capture-payment.txt"
  private val providerFile = "wiremap/external/payment-provider.txt"

  // A sound shop beside the model: an order emits events that move it from one state to another, reserve the stock and create a job,
  // which calls an external system.
  private val order    =
    """# What a buyer asks for.
      |context order as Order {
      |  aggregate order {
      |    state created as Created
      |    state paid as Paid
      |  }
      |  command pay-order as PayOrder {
      |    in created
      |    emit order-paid
      |  }
      |  # Books what the buyer asked for.
      |  command place-order as PlaceOrder {
      |    emit order-placed
      |  }
      |  event order-paid as OrderPaid {
      |    from created
      |    to paid
      |    create capture-payment
      |  }
      |  event order-placed as OrderPlaced {
      |    from none
      |    to created
      |    trigger reserve-stock
      |  }
      |}
      |""".stripMargin
  private val stock    = "context stock {\n  aggregate stock\n  command reserve-stock as ReserveStock\n}\n"
  private val capture  = "job capture-payment as CapturePayment in payment-service after 5m {\n  call capture-on-provider\n}\n"
  private val provider = "external payment-provider as PaymentProvider {\n  command capture-on-provider as CaptureOnProvider\n}\n"
  private val contexts =
    Map(orderFile -> order, "wiremap/context/stock.txt" -> stock, captureFile -> capture, providerFile -> provider)

  // The shop's files with no model, which `check` finds sound.
  private def shop(): Path = {
    val root = temporaryDirectory()
    contexts.foreach((path, content) => write(root, path, content))
    root
  }

  test("check passes on a repository with contexts beside its model, and on one with only contexts") {
    assertEquals(run(repository(files = contexts), "check"), Result(0, "", "", Nil))
    assertEquals(run(shop(), "check"), Result(0, "", "", Nil))
  }

  test("check reports each problem of the contexts with its file and line, after the model's") {
    val cart = "context cart {\n  aggregate cart\n  command add-item as addItem {\n    emit cart-updated\n  }\n}\n"
    val root = repository(
      model = model.replace(" except from checkout", ""),
      files = (Map("main.go" -> "db.Dial()\n") ++ contexts) + ("wiremap/context/cart.txt" -> cart)
    )
    assertEquals(
      run(root, "check"),
      Result(
        1,
        """wiremap/model.txt:2: checkout write orders-db breaks `rule no write to orders-db` (line 6)
          |  at main.go | db.Open() (wiremap/evidence.txt:4)
          |wiremap/evidence.txt:4: the snippet does not appear in `main.go`
          |  at main.go | db.Open()
          |wiremap/context/cart.txt:3: the name `addItem` is not UpperCamelCase: an uppercase letter, then letters and digits
          |wiremap/context/cart.txt:4: undeclared event `cart-updated`
          |4 problems
          |""".stripMargin,
        "",
        Nil
      )
    )
  }

  test("check fails on a file of the contexts that is named after something else than its id, and under --root names the root") {
    val root  = temporaryDirectory()
    val files = contexts - orderFile + ("wiremap/context/orders.txt" -> order)
    files.foreach((path, content) => write(root, path, content))
    val line  = s"wiremap/context/orders.txt:2: the file must be `$orderFile`: it is named after the id it declares"
    assertEquals(run(root, "check"), Result(1, s"$line\n1 problem\n", "", Nil))
    assertEquals(run(temporaryDirectory(), "check", "--root", root.toString).out, s"$root/$line\n1 problem\n")
  }

  test("fmt rewrites the files of the contexts that aren't canonical, prints them after the model's, and changes nothing the second time") {
    // The events before the commands, the states out of order, what a command emits before the states it applies in and where an event
    // moves the order before where it applies from, four spaces of indentation and CRLF line ends.
    val messyOrder =
      "context order as Order {\r\n    aggregate order {\r\n        state paid as Paid\r\n        state created as Created\r\n    }\r\n" +
        "    event order-paid as OrderPaid {\r\n        create capture-payment\r\n        to paid\r\n        from created\r\n    }\r\n" +
        "    event order-placed as OrderPlaced {\r\n        trigger reserve-stock\r\n        to created\r\n        from none\r\n    }\r\n" +
        "    # Books what the buyer asked for.\r\n    command place-order as PlaceOrder {\r\n        emit order-placed\r\n    }\r\n" +
        "    command pay-order as PayOrder {\r\n        emit order-paid\r\n        in created\r\n    }\r\n}\r\n"
    val messyModel = model.replace("store orders-db on postgres\n", "store orders-db   on postgres\n")
    val root       = repository(model = messyModel, files = contexts + (orderFile -> messyOrder))
    assertEquals(run(root, "fmt"), Result(0, s"wiremap/model.txt\n$orderFile\n", "", Nil))
    assertEquals(read(root, orderFile), order.substring(order.indexOf("context order")))
    assertEquals(run(root, "fmt"), Result(0, "", "", Nil))
    assertEquals(run(root, "check"), Result(0, "", "", Nil))
  }

  test("check names a line that names no state of the aggregate of its context") {
    val root = repository(files = contexts + (orderFile -> order.replace("    in created\n", "    in created\n    in nowhere\n")))
    assertEquals(run(root, "check"), Result(1, s"$orderFile:9: undeclared state `nowhere`\n1 problem\n", "", Nil))
  }

  test("fmt refuses a file of the contexts that doesn't parse: it prints its syntax problems and changes nothing") {
    val broken = "context order as Order {\n  command place-order as PlaceOrder {\n    emit\n  }\n}\n"
    val messy  = model.replace("store orders-db on postgres\n", "store orders-db   on postgres\n")
    val crlf   = stock.replace("\n", "\r\n")
    val root   = repository(model = messy, files = contexts + (orderFile -> broken) + ("wiremap/context/stock.txt" -> crlf))
    val result = run(root, "fmt")
    assertEquals(result.code, 1)
    assertEquals(result.out, s"$orderFile:3: column 9: expected a space, found the end of the line\n1 problem\n")
    assertEquals(read(root, orderFile), broken)
    assertEquals(read(root, "wiremap/context/stock.txt"), crlf)
    assertEquals(read(root, "wiremap/model.txt"), messy)
  }

  test("view writes a page with the Processes tab beside the Map, and with the Processes tab alone when there is no model") {
    val cwd  = temporaryDirectory()
    assertEquals(run(cwd, "view", "--root", repository(files = contexts).toString).code, 0)
    val page = read(cwd, "wiremap.html")
    assert(page.contains(""""processes":{"nodes":[""") && page.contains(""""hp":["""))
    assertEquals(run(cwd, "view", "--root", shop().toString, "--out", "only.html").code, 0)
    assert(read(cwd, "only.html").contains(""""nodes":[],"edges":[],"groups":[],"processes":{"""))
  }

  test("view --link opens on the Processes tab when the repository has contexts and no model") {
    assert(run(shop(), "view", "--link").out.endsWith("~processes\n"))
    assert(run(repository(files = contexts), "view", "--link").out.endsWith("~map\n"))
  }

  test("report needs the model's two files in the head and in the base, however many contexts they have") {
    val only = shop()
    val need = (dir: String) => Result(1, "", s"wiremap: `$dir` has no wiremap/model.txt, which report needs\n", Nil)
    // The root is named as it was given.
    assertEquals(run(only, "report", "--base", repository().toString), need("."))
    assertEquals(run(repository(), "report", "--base", only.toString), need(only.toString))
    // A base with no wiremap/ at all is the empty model, as before.
    assertEquals(run(repository(files = contexts), "report", "--base", temporaryDirectory().toString).code, 0)
  }
}
