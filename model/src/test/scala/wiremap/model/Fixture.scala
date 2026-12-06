package wiremap.model

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, FileSystems, Path}

import wiremap.model.validator.Repository

/**
  * A suite that builds tiny repositories on disk, with a model, its evidence and the files they point to, deleted after each test.
  */
trait Fixture extends TemporaryFiles {

  def repository(model: String, evidence: String, files: (String, String)*): Path =
    repositoryIn(temporaryDirectory(), model, evidence, files*)

  def repositoryIn(root: Path, model: String, evidence: String, files: (String, String)*): Path = {
    write(root, Wiremap.ModelFile, model)
    write(root, Wiremap.EvidenceFile, evidence)
    files.foreach((path, content) => write(root, path, content))
    root
  }

  // A new directory in a zip file system of its own, the only one in its root: no directory above it holds `.git`, whatever is above the
  // temporary directory.
  def detachedDirectory(): Path = {
    val zip = temporaryDirectory().resolve("repository.zip")
    Files.createDirectory(FileSystems.newFileSystem(zip, java.util.Map.of("create", "true")).getPath("/repository"))
  }

  def write(root: Path, path: String, content: String): Unit = {
    val file = root.resolve(path)
    Files.createDirectories(file.getParent): Unit
    Files.write(file, content.getBytes(UTF_8)): Unit
  }

  /**
    * The problems `validate` reports for this repository, rendered as `file:line: message`.
    */
  def problems(model: String, evidence: String, files: (String, String)*): List[String] =
    Repository.validate(repository(model, evidence, files*)).map(_.render)

  /**
    * The files the spec's example points to, built from the snippets of its evidence.
    */
  def filesFor(evidence: String, extra: (String, String)*): List[(String, String)] = {
    val anchor   = """.* at (.+?) +\| +(.*)""".r
    val snippets = evidence.linesIterator.toList.collect { case anchor(path, snippet) => (path, snippet) }
    snippets.groupMap(_._1)(_._2).toList.map((path, lines) => (path, lines.mkString("", "\n", "\n"))) ++ extra
  }
}
