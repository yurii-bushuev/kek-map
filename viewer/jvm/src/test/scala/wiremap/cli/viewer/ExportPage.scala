package wiremap.cli.viewer

import java.nio.file.{Files, Paths}

import wiremap.model.{ContextModel, Evidence, Model}
import wiremap.model.validator.Repository

/**
  * Writes the viewer's page for a model, for looking at it in a browser:
  * `sbt "viewerJVM/Test/runMain wiremap.cli.viewer.ExportPage <model.txt|-> <evidence.txt|-> <page.html> [--base <model.txt>]
  * [--contexts <repository>]"`, where `-` is a model with nothing in it, a base adds the Change tab, and a repository's contexts the
  * Processes tab.
  */
object ExportPage {

  def main(args: Array[String]): Unit = {
    val (files, options) = args.span(!_.startsWith("--"))
    val named            = options.grouped(2).collect { case Array(flag, value) => flag -> value }.toMap
    files.toList match {
      case List(model, evidence, out) =>
        val m                       = if (model == "-") Model(Nil, Nil, Nil, Nil) else Models.model(Files.readString(Paths.get(model)))
        val e                       = if (evidence == "-") Evidence(Nil, Nil, Nil) else Models.evidence(Files.readString(Paths.get(evidence)))
        val b                       = named.get("--base").map(f => Models.model(Files.readString(Paths.get(f))))
        // The contexts of the repository at the path, which must load.
        val c                       = named.get("--contexts").fold(ContextModel(Nil, Nil, Nil)) { root =>
          Repository.load(Paths.get(root)) match {
            case Right(loaded)  => loaded.contexts
            case Left(problems) => throw new IllegalStateException(problems.map(_.render).mkString("\n"))
          }
        }
        def timed(): (String, Long) = {
          val start = System.nanoTime()
          val page  = Viewer.page(m, e, b, contexts = c)
          (page, (System.nanoTime() - start) / 1000000)
        }
        val (page, cold)            = timed()
        val warm                    = (1 to 5).map(_ => timed()._2).min
        Files.writeString(Paths.get(out), page): Unit
        println(s"$out: ${page.length} characters, both layouts and the page in $cold ms cold, $warm ms warm")
      case _                          =>
        System.err.println("usage: ExportPage <model.txt|-> <evidence.txt|-> <page.html> [--base <model.txt>] [--contexts <repository>]")
    }
  }
}
