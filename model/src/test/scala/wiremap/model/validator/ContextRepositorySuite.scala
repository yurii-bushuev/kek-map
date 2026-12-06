package wiremap.model
package validator

import java.nio.file.{Files, Path}

/**
  * The files of the contexts as a repository holds them, read and checked beside the two files of the architecture.
  */
class ContextRepositorySuite extends munit.FunSuite with Fixture {

  private val orderFile    = "wiremap/context/order.txt"
  private val captureFile  = "wiremap/job/capture-payment.txt"
  private val providerFile = "wiremap/external/payment-provider.txt"

  // A sound shop: an order emits an event that creates a job, which calls the command of an external system.
  private val order                        =
    """context order as Order {
      |  aggregate order
      |  command place-order as PlaceOrder {
      |    emit order-placed
      |  }
      |  event order-placed as OrderPlaced {
      |    create capture-payment
      |  }
      |}
      |""".stripMargin
  private val capture                      = "job capture-payment as CapturePayment in payment-service after 5m {\n  call capture-on-provider\n}\n"
  private val provider                     = "external payment-provider as PaymentProvider {\n  command capture-on-provider as CaptureOnProvider\n}\n"
  private val shop: List[(String, String)] = List((orderFile, order), (captureFile, capture), (providerFile, provider))

  private val model    = "service checkout\n"
  private val evidence = "service checkout {\n  known | the console\n}\n"

  // A repository holding the files given, and the architecture's two files when `both` is true.
  private def holding(both: Boolean, files: List[(String, String)]): Path = {
    val root = temporaryDirectory()
    if (both) {
      write(root, Wiremap.ModelFile, model)
      write(root, Wiremap.EvidenceFile, evidence)
    }
    files.foreach((path, content) => write(root, path, content))
    root
  }

  // What a failing `load` says, or nothing.
  private def rendered[A](result: Either[List[Problem], A]): List[String] = result.fold(_.map(_.render), _ => Nil)

  test("a repository with contexts is sound with or without the architecture's files, and load reads both") {
    val shopModel = ContextExamples.build(List((orderFile, order)), List((captureFile, capture)), List((providerFile, provider)))
    val only      = holding(both = false, shop)
    assertEquals(Repository.validate(only), Nil)
    assertEquals(Repository.load(only), Right(Loaded(None, shopModel)))
    val both      = holding(both = true, shop)
    assertEquals(Repository.validate(both), Nil)
    assertEquals(
      Repository.load(both),
      for {
        m <- Wiremap.parseModel(model)
        e <- Wiremap.parseEvidence(evidence)
      } yield Loaded(Some((m, e)), shopModel)
    )
  }

  test("with contexts, the architecture's files are both there or both missing, and one without a context needs the other") {
    val root = holding(both = false, shop)
    write(root, Wiremap.ModelFile, model): Unit
    assertEquals(Repository.validate(root).map(_.render), List(s"${Wiremap.EvidenceFile}: the file does not exist"))
    assertEquals(rendered(Repository.load(root)), List(s"${Wiremap.EvidenceFile}: the file does not exist"))
    // Without a context, a lone file of the architecture is reported the same way.
    val bare = holding(both = false, Nil)
    write(bare, Wiremap.ModelFile, model): Unit
    assertEquals(Repository.validate(bare).map(_.render), List(s"${Wiremap.EvidenceFile}: the file does not exist"))
  }

  test("a file of the contexts is named after the id it declares") {
    val renamed = List(
      ("wiremap/context/orders.txt", order),
      ("wiremap/job/captures.txt", capture),
      ("wiremap/external/provider.txt", provider)
    )
    val root    = holding(both = false, renamed)
    assertEquals(
      Repository.validate(root).map(_.render),
      List(
        s"${Contexts.ContextDirectory}/orders.txt:1: the file must be `$orderFile`: it is named after the id it declares",
        s"${Contexts.ExternalDirectory}/provider.txt:1: the file must be `$providerFile`: it is named after the id it declares",
        s"${Contexts.JobDirectory}/captures.txt:1: the file must be `$captureFile`: it is named after the id it declares"
      )
    )
    // Only a rule: `load` reads the files wherever they are named, the contexts first.
    assertEquals(
      Repository.load(root).map(_.contexts.files.map(_.file)),
      Right(List("wiremap/context/orders.txt", "wiremap/job/captures.txt", "wiremap/external/provider.txt"))
    )
  }

  test("only the .txt files directly in the three directories are the contexts'") {
    val ignored = List(
      ("wiremap/context/README.md", "A file of a context is named after its id.\n"),
      ("wiremap/context/archive/order.txt", order),
      ("wiremap/job/notes.yaml", "jobs: capture-payment\n")
    )
    val root    = holding(both = false, ignored ++ shop)
    assertEquals(Repository.validate(root), Nil)
    assertEquals(Repository.load(root).map(_.contexts.files.map(_.file).toSet), Right(shop.map(_._1).toSet))
  }

  test("a directory named like a file of the contexts is not a regular file") {
    val root = holding(both = false, shop)
    Files.createDirectories(root.resolve("wiremap/context/notes.txt")): Unit
    assertEquals(Repository.validate(root).map(_.render), List("wiremap/context/notes.txt: the file is not a regular file"))
  }

  test("a symbolic link from a file of the contexts, or to one of their directories or to wiremap/, is a problem") {
    val elsewhere  = temporaryDirectory()
    write(elsewhere, "order.txt", order): Unit
    val linkedFile = holding(both = false, shop)
    Files.delete(linkedFile.resolve(orderFile)): Unit
    Files.createSymbolicLink(linkedFile.resolve(orderFile), elsewhere.resolve("order.txt")): Unit
    assertEquals(Repository.validate(linkedFile).map(_.render), List(s"$orderFile: the file is a symbolic link"))

    val held      = temporaryDirectory()
    write(held, "contexts/order.txt", order): Unit
    val linkedDir = holding(both = false, shop.tail)
    Files.createSymbolicLink(linkedDir.resolve(Contexts.ContextDirectory), held.resolve("contexts")): Unit
    assertEquals(
      Repository.validate(linkedDir).map(_.render),
      List(s"${Contexts.ContextDirectory}: the directory is a symbolic link")
    )

    val real          = temporaryDirectory()
    shop.foreach((path, content) => write(real, s"model/$path", content))
    val linkedWiremap = holding(both = false, Nil)
    Files.createSymbolicLink(linkedWiremap.resolve("wiremap"), real.resolve("model/wiremap")): Unit
    assertEquals(
      Repository.validate(linkedWiremap).map(_.render),
      List(Wiremap.ModelFile, Wiremap.EvidenceFile, Contexts.ContextDirectory, Contexts.ExternalDirectory, Contexts.JobDirectory).map(f =>
        s"$f: `wiremap/` is a symbolic link"
      )
    )
  }

  test("a file of the contexts that is not UTF-8 names the line") {
    val root = holding(both = false, shop)
    Files.write(root.resolve(captureFile), "job capture-payment as CapturePayment in paiement\n\u00e9\n".getBytes("ISO-8859-1")): Unit
    assertEquals(Repository.validate(root).map(_.render), List(s"$captureFile:2: the line is not valid UTF-8"))
  }

  test("a file of the contexts that is not in canonical form names the first line that differs") {
    val event      =
      """  event order-placed as OrderPlaced {
        |    create capture-payment
        |  }
        |""".stripMargin
    val eventFirst = order.replace(event, "").replace("  command", s"$event  command")
    assertEquals(
      Repository.validate(holding(both = false, (orderFile, eventFirst) :: shop.tail)).map(_.render),
      List(s"$orderFile:3: not in canonical form (wiremap fmt fixes it): expected `  command place-order as PlaceOrder {`")
    )
    assertEquals(
      Repository.validate(holding(both = false, (orderFile, order.replace("\n", "\r\n")) :: shop.tail)).map(_.render),
      List(s"$orderFile:1: not in canonical form (wiremap fmt fixes it): expected the line to end with LF")
    )
    // The external and the job are checked for it too, the external first by its path.
    val indented   = List(
      (orderFile, order),
      (captureFile, capture.replace("\n  call", "\n    call")),
      (providerFile, provider.replace("\n  command", "\n    command"))
    )
    assertEquals(
      Repository.validate(holding(both = false, indented)).map(_.render),
      List(
        s"$providerFile:2: not in canonical form (wiremap fmt fixes it): expected `  command capture-on-provider as CaptureOnProvider`",
        s"$captureFile:2: not in canonical form (wiremap fmt fixes it): expected `  call capture-on-provider`"
      )
    )
  }

  test("the problems of the contexts are sorted by file, then by line") {
    val cart =
      """context cart {
        |  aggregate cart
        |  command add-item as AddItem {
        |    emit cart-updated
        |  }
        |  event cart-updated as CartUpdated
        |}
        |""".stripMargin
    // A name that is not UpperCamelCase on line 3, then an emit edge to an event of another context.
    val debt =
      """context debt {
        |  aggregate debt
        |  command charge as charge {
        |    emit cart-updated
        |  }
        |}
        |""".stripMargin
    val root = holding(both = false, (orderFile, order) :: ("wiremap/context/debt.txt", debt) :: ("wiremap/context/cart.txt", cart) :: shop.tail)
    assertEquals(
      Repository.validate(root).map(p => (p.file, p.line)),
      List(("wiremap/context/debt.txt", Some(3)), ("wiremap/context/debt.txt", Some(4)))
    )
  }

  test("a syntax problem in a file of the contexts stops the checks of the contexts, but not those of the architecture") {
    val broken   = "context order as Order {\n  command place-order as PlaceOrder {\n    emit\n  }\n}\n"
    val root     = holding(
      both = true,
      List((orderFile, broken), (captureFile, capture), (providerFile, provider.replace("\n  command", "\n    command")))
    )
    val problems = Repository.validate(root)
    assertEquals(problems.map(p => (p.file, p.line)).distinct, List((orderFile, Some(3))))
    assertEquals(rendered(Repository.load(root)).map(_.takeWhile(_ != ':')), List(orderFile))
    // With a file of the architecture broken too, its problems come first.
    write(root, Wiremap.ModelFile, "service checkout {\n"): Unit
    assertEquals(Repository.validate(root).map(_.file).distinct, List(Wiremap.ModelFile, orderFile))
  }
}
