package wiremap.model
package validator

import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets.{ISO_8859_1, UTF_8}
import java.nio.file.{Files, LinkOption, Path}

import scala.collection.mutable
import scala.jdk.CollectionConverters.*
import scala.util.{Try, Using}

import wiremap.model.formatter.Formatter

/**
  * The model files of a repository, read and checked against the files they point to.
  */
object Repository {

  private given Ordering[String] = Formatter.byCodePoint

  import Wiremap.{EvidenceFile, ModelFile}

  // Reads and parses what the repository at `root` holds under `wiremap/`: its two files of the architecture, and the files of its
  // contexts.
  def load(root: Path): Either[List[Problem], Loaded] = {
    val (any, found) = contexts(root)
    val files        = architecture(root, any)
    val texts        = files.toOption.flatten
    val model        = texts.map(_._1).fold[Either[List[Problem], Model]](Right(Model(Nil, Nil, Nil, Nil)))(Wiremap.parseModel)
    val evidence     = texts.map(_._2).fold[Either[List[Problem], Evidence]](Right(Evidence(Nil, Nil, Nil)))(Wiremap.parseEvidence)
    val problems     = files.left.getOrElse(Nil) ++ model.left.getOrElse(Nil) ++ evidence.left.getOrElse(Nil) ++ found.left.getOrElse(Nil)
    if (problems.nonEmpty) Left(problems)
    else
      for {
        m <- model
        e <- evidence
        c <- found
      } yield Loaded(texts.map(_ => (m, e)), c)
  }

  // When a file doesn't parse, only its syntax problems are listed, plus whether the others are in canonical form.
  def validate(root: Path): List[Problem] = {
    val (any, found) = contexts(root)
    val files        = architecture(root, any)
    val texts        = files.toOption.flatten
    val model        = texts.map(_._1).fold[Either[List[Problem], Model]](Right(Model(Nil, Nil, Nil, Nil)))(Wiremap.parseModel)
    val evidence     = texts.map(_._2).fold[Either[List[Problem], Evidence]](Right(Evidence(Nil, Nil, Nil)))(Wiremap.parseEvidence)
    val syntax       = files.left.getOrElse(Nil) ++ model.left.getOrElse(Nil) ++ evidence.left.getOrElse(Nil) ++ found.left.getOrElse(Nil)
    val layout       = texts.zip(model.toOption).toList.flatMap((t, m) => canonical(ModelFile, t._1, Wiremap.formatModel(m))) ++
      texts.zip(evidence.toOption).toList.flatMap((t, e) => canonical(EvidenceFile, t._2, Wiremap.formatEvidence(e))) ++
      found.toOption.toList
        .flatMap(_.files)
        .flatMap(f => text(root.resolve(f.file), f.file).toOption.toList.flatMap(canonical(f.file, _, Contexts.format(f))))
    val semantics    = model.toOption.zip(evidence.toOption).toList.flatMap((m, e) => Validator(m, e, Repository(root).contains).problems) ++
      found.toOption.toList.flatMap(Contexts.validate)
    (syntax ++ layout ++ semantics).sortBy(p => (rank(p.file), p.file, p.line.getOrElse(0)))
  }

  // Where a problem's file comes in the list: the model, the evidence, then the contexts by path.
  private def rank(file: String): Int =
    if (file == ModelFile) 0
    else if (file == EvidenceFile) 1
    else 2

  // The repository's two files of the architecture, or none when it has contexts and neither file. One file without the other is a
  // problem, and so are both when the repository has no context.
  private def architecture(root: Path, any: Boolean): Either[List[Problem], Option[(String, String)]] = {
    val missing = (file: String) => List(Problem(file, None, "the file does not exist"))
    (read(root, ModelFile), read(root, EvidenceFile)) match {
      case (Right(None), Right(None))       => if (any) Right(None) else Left(missing(ModelFile) ++ missing(EvidenceFile))
      case (Right(Some(m)), Right(Some(e))) => Right(Some((m, e)))
      case (Right(None), Right(Some(_)))    => Left(missing(ModelFile))
      case (Right(Some(_)), Right(None))    => Left(missing(EvidenceFile))
      case (model, evidence)                => Left(model.left.getOrElse(Nil) ++ evidence.left.getOrElse(Nil))
    }
  }

  // The text of one of the model's two files, or none when the repository has no such file.
  private def read(root: Path, file: String): Either[List[Problem], Option[String]] = {
    val path = root.resolve(file)
    if (Files.isSymbolicLink(path.getParent)) Left(List(Problem(file, None, "`wiremap/` is a symbolic link")))
    else if (Files.isSymbolicLink(path)) Left(List(Problem(file, None, "the file is a symbolic link")))
    else if (!Files.isRegularFile(path) || !exactCase(root, file)) Right(None)
    else text(path, file).map(Some(_))
  }

  // The text of a file of the model, as UTF-8.
  private def text(path: Path, file: String): Either[List[Problem], String] =
    Try(Files.readAllBytes(path)).toEither.left.map(_ => List(Problem(file, None, "the file can't be read"))).flatMap { bytes =>
      val decoder = UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
      val in      = ByteBuffer.wrap(bytes)
      val out     = CharBuffer.allocate(bytes.length)
      if (decoder.decode(in, out, true).isError) {
        val line = bytes.take(in.position()).count(_ == '\n') + 1
        Left(List(Problem(file, Some(line), "the line is not valid UTF-8")))
      } else {
        decoder.flush(out): Unit
        Right(out.flip().toString)
      }
    }

  // Whether the repository has a file in the three directories of the contexts, and the contexts those files declare, or every problem
  // that keeps them from being read.
  private def contexts(root: Path): (Boolean, Either[List[Problem], ContextModel]) = {
    val cs     = directory(root, Contexts.ContextDirectory)
    val js     = directory(root, Contexts.JobDirectory)
    val es     = directory(root, Contexts.ExternalDirectory)
    val parsed = contexts(cs, js, es)
    (cs.exists(_.nonEmpty) || js.exists(_.nonEmpty) || es.exists(_.nonEmpty), parsed)
  }

  // The contexts that the files of the three directories declare, each read by its kind: the model, or every problem of every file.
  private def contexts(
    contexts: Either[List[Problem], List[(String, Path)]],
    jobs: Either[List[Problem], List[(String, Path)]],
    externals: Either[List[Problem], List[(String, Path)]]
  ): Either[List[Problem], ContextModel] = {
    val cs       = read(contexts, Contexts.parseContext)
    val js       = read(jobs, Contexts.parseJob)
    val es       = read(externals, Contexts.parseExternal)
    val problems = List(cs, js, es).flatMap(_.left.getOrElse(Nil))
    if (problems.nonEmpty) Left(problems) else Right(ContextModel(cs.getOrElse(Nil), js.getOrElse(Nil), es.getOrElse(Nil)))
  }

  // The files of one directory, read and parsed by the kind of what they declare: what they declare, or every problem that keeps them
  // from being read.
  private def read[D <: Declaration](
    files: Either[List[Problem], List[(String, Path)]],
    parse: (String, String) => Either[List[Problem], ContextFile[D]]
  ): Either[List[Problem], List[ContextFile[D]]] =
    files match {
      case Left(problems) => Left(problems)
      case Right(Nil)     => Right(Nil)
      case Right(found)   =>
        val parsed   = found.map((file, path) => text(path, file).flatMap(parse(file, _)))
        val problems = parsed.flatMap(_.left.getOrElse(Nil))
        if (problems.nonEmpty) Left(problems) else Right(parsed.flatMap(_.toOption.toList))
    }

  // The `.txt` files directly in the model's directory `directory`, each with its path relative to the repository root, sorted by name:
  // none when the repository has no such directory, or why it can't be read.
  private def directory(root: Path, directory: String): Either[List[Problem], List[(String, Path)]] = {
    val dir = root.resolve(directory)
    if (!Files.exists(dir, LinkOption.NOFOLLOW_LINKS) || !exactCase(root, directory)) Right(Nil)
    else if (Files.isSymbolicLink(dir.getParent)) Left(List(Problem(directory, None, "`wiremap/` is a symbolic link")))
    else if (Files.isSymbolicLink(dir)) Left(List(Problem(directory, None, "the directory is a symbolic link")))
    else if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) Left(List(Problem(directory, None, "it is not a directory")))
    else
      Using(Files.list(dir))(_.iterator().asScala.toList.sortBy(_.getFileName.toString)).toEither.left
        .map(_ => List(Problem(directory, None, "the directory can't be listed")))
        .flatMap { entries =>
          val texts = entries.filter(entry => entry.getFileName.toString.endsWith(".txt"))
          val wrong = texts.filterNot(entry => Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS))
          if (wrong.nonEmpty)
            Left(
              wrong.map(entry =>
                Problem(
                  s"$directory/${entry.getFileName}",
                  None,
                  if (Files.isSymbolicLink(entry)) "the file is a symbolic link" else "the file is not a regular file"
                )
              )
            )
          else Right(texts.map(entry => (s"$directory/${entry.getFileName}", entry)))
        }
  }

  // A case-insensitive file system would let `Wiremap/` stand in for `wiremap/`. A directory that can't be listed is given the benefit of
  // the doubt, since the file was found in it.
  private def exactCase(root: Path, file: String): Boolean =
    file
      .split("/")
      .foldLeft(Option(root)) { (dir, name) =>
        dir.filter(d => Using(Files.list(d))(_.iterator().asScala.exists(_.getFileName.toString == name)).getOrElse(true)).map(_.resolve(name))
      }
      .isDefined

  // The lines of `text`, each with its line break, which `split("(?<=\n)", -1)` would give: that needs a lookbehind, and the regex engine of
  // Scala Native has none.
  private def lines(text: String): List[String] =
    if (text.isEmpty) List("")
    else {
      val parts = text.split("\n", -1)
      parts.init.map(_ + "\n").toList :+ parts.last
    }

  private def canonical(file: String, text: String, formatted: String): List[Problem] =
    if (text == formatted) Nil
    else {
      val actual   = lines(text)
      val expected = lines(formatted)
      val index    = actual.zipAll(expected, "", "").indexWhere(_ != _)
      val message  = expected.lift(index).filter(_.nonEmpty) match {
        case None                                                                                                     => "expected the end of the file"
        case Some(line) if actual.lift(index).exists(_.stripSuffix("\n").stripSuffix("\r") == line.stripSuffix("\n")) =>
          "expected the line to end with LF"
        case Some(line)                                                                                               => s"expected `${line.stripSuffix("\n")}`"
      }
      List(Problem(file, Some(index + 1), s"not in canonical form (wiremap fmt fixes it): $message"))
    }
}

/**
  * What a repository's `wiremap/` holds, parsed: the architecture of its two files, when it has them, and its contexts.
  */
final case class Loaded(architecture: Option[(Model, Evidence)], contexts: ContextModel)

// Each file is read at most once, however many anchors point to it. A path that starts with `/` is relative to the git root.
final private[model] class Repository(start: Path) {

  // Only the segments below the root must not be symbolic links, so the root's own are resolved.
  private val root = scala.util.Try(start.toRealPath()).getOrElse(start)

  // The nearest directory at or above the root that holds `.git`: a directory, or the file of a worktree or a submodule.
  private val gitRoot: Option[Path] =
    Iterator.unfold(Option(root))(dir => dir.map(d => (d, Option(d.getParent)))).find { dir =>
      val git = dir.resolve(".git")
      Files.isDirectory(git, LinkOption.NOFOLLOW_LINKS) || Files.isRegularFile(git, LinkOption.NOFOLLOW_LINKS)
    }

  private val model = root.resolve("wiremap")

  private val listings = mutable.Map.empty[Path, Option[Set[String]]]
  private val contents = mutable.Map.empty[String, Either[String, String]]

  def contains(path: String, text: String): Either[String, Boolean] =
    content(path).map(_.contains(new String(text.getBytes(UTF_8), ISO_8859_1)))

  // One char per byte, so that a search for a snippet's UTF-8 bytes is a plain string search.
  private def content(path: String): Either[String, String] =
    contents.getOrElseUpdate(path, located(path).flatMap((base, segments) => read(path, base, segments)))

  // The directory the path starts from, and its segments.
  private def located(path: String): Either[String, (Path, List[String])] = {
    val fromGit  = path.startsWith("/")
    val segments = path.stripPrefix("/").split("/", -1).toList
    if (path.contains('\\')) Left(s"`$path` must use / as its separator")
    else if (segments.exists(s => s.isEmpty || s == "." || s == "..")) Left(s"`$path` has an empty, . or .. segment")
    else if (!fromGit) Either.cond(!segments.headOption.contains("wiremap"), (root, segments), s"`$path` is inside wiremap/")
    else
      gitRoot match {
        case None      => Left(s"`$path` starts with /, but no directory at or above the repository root holds .git")
        case Some(git) =>
          // Reading refuses a segment that is a symbolic link, so a path into the model's `wiremap/` that can be read starts with its path.
          Either.cond(!segments.foldLeft(git)(_.resolve(_)).startsWith(model), (git, segments), s"`$path` is inside the model's wiremap/")
      }
  }

  private def read(path: String, base: Path, segments: List[String]): Either[String, String] = {
    def walk(dir: Path, rest: List[String]): Either[String, Path] = rest match {
      case Nil          => Right(dir)
      case head :: tail =>
        if (!listing(dir).exists(_.contains(head))) Left(s"`$path` does not exist")
        else {
          val next = dir.resolve(head)
          if (Files.isSymbolicLink(next)) Left(s"`$path` goes through a symbolic link")
          else walk(next, tail)
        }
    }
    walk(base, segments).flatMap { file =>
      if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) Left(s"`$path` is not a regular file")
      else scala.util.Try(Files.readAllBytes(file)).toEither.left.map(_ => s"`$path` can't be read").map(new String(_, ISO_8859_1))
    }
  }

  private def listing(dir: Path): Option[Set[String]] =
    listings.getOrElseUpdate(
      dir,
      if (!Files.isDirectory(dir, LinkOption.NOFOLLOW_LINKS)) None
      else Using(Files.list(dir))(_.iterator().asScala.map(_.getFileName.toString).toSet).toOption
    )
}
