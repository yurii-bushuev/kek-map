package wiremap.model

import java.nio.file.{Files, Path, Paths}

class SpecExampleSuite extends munit.FunSuite with Fixture {

  private def spec: String = {
    def find(dir: Path): Option[Path] =
      Option(dir).flatMap(d => Some(d.resolve("skills/wiremap/format.md")).filter(Files.isRegularFile(_)).orElse(find(d.getParent)))
    find(Paths.get("").toAbsolutePath) match {
      case Some(path) => Files.readString(path)
      case None       => fail("skills/wiremap/format.md not found")
    }
  }

  private def block(after: String): String = {
    val start = spec.indexOf(s"`$after`:\n\n```\n")
    assert(start >= 0, s"no example for $after")
    val body  = spec.drop(start).dropWhile(_ != '\n').drop(2).drop(4)
    body.take(body.indexOf("```\n"))
  }

  test("the spec's example is canonical") {
    assertEquals(Wiremap.parseModel(block("wiremap/model.txt")).map(Wiremap.formatModel), Right(block("wiremap/model.txt")))
    assertEquals(Wiremap.parseEvidence(block("wiremap/evidence.txt")).map(Wiremap.formatEvidence), Right(block("wiremap/evidence.txt")))
  }

  test("the spec's example is valid") {
    val evidence = block("wiremap/evidence.txt")
    assertEquals(problems(block("wiremap/model.txt"), evidence, filesFor(evidence)*), Nil)
  }

  // The spec's example of the contexts: each of its files, as the spec shows it.
  private def contextFiles: List[(String, String)] = ContextExamples.files.map((file, _) => file -> block(file))

  test("the spec's example of the contexts is canonical, and valid as a whole") {
    val files = contextFiles
    files.foreach((file, text) => assertEquals(Contexts.format(ContextExamples.parse(file, text)), text))
    val in    = (directory: String) => files.filter(_._1.startsWith(directory))
    assertEquals(
      Contexts.validate(ContextExamples.build(in(Contexts.ContextDirectory), in(Contexts.JobDirectory), in(Contexts.ExternalDirectory))),
      Nil
    )
  }

  test("the spec's example fails when checkout writes invoices-db") {
    val model    = block("wiremap/model.txt").replace(
      "  write orders-db\n",
      "  write invoices-db\n  write orders-db\n"
    )
    val evidence = block("wiremap/evidence.txt").replace(
      "  write orders-db at services/checkout/main.go",
      "  write invoices-db at services/checkout/main.go | invoices := store.Open(cfg.InvoicesDSN)\n  write orders-db at services/checkout/main.go"
    )
    val files    = filesFor(evidence)
    val anchor   = "\n  at services/checkout/main.go | invoices := store.Open(cfg.InvoicesDSN) (wiremap/evidence.txt:18)"
    assertEquals(
      problems(model, evidence, files*),
      List(
        s"wiremap/model.txt:10: checkout write invoices-db breaks `rule no read from group orders to invoices-db` (line 43)$anchor",
        s"wiremap/model.txt:10: checkout write invoices-db breaks `rule no write to invoices-db except from group payments` (line 45)$anchor"
      )
    )
  }
}
