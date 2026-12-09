package wiremap.cli

import java.io.PrintStream
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, LinkOption, Path, Paths}

import scala.util.Try

import mainargs.{main, Flag, ParserForClass}

import wiremap.cli.viewer.Viewer
import wiremap.model.*
import wiremap.model.validator.{Loaded, Repository}

/**
  * The options of `wiremap check` and `wiremap fmt`.
  */
@main
final case class RootOptions(root: String = ".")

/**
  * The options of `wiremap report`.
  */
@main
final case class ReportOptions(base: String, link: Flag, root: String = ".")

/**
  * The options of `wiremap view`.
  */
@main
final case class ViewOptions(base: Option[String] = None, out: Option[String] = None, noOpen: Flag, link: Flag, root: String = ".")

/**
  * The options of `wiremap skill install` and `wiremap skill check`.
  */
@main
final case class SkillOptions(target: String = "claude", root: String = ".")

object Main {

  private val helpText: String =
    """Usage: wiremap <command> [options]
      |
      |Commands:
      |  check                check the model and the contexts against the repository
      |  fmt                  rewrite the model, evidence and context files in canonical form
      |  report --base <dir>  print the change from the model at <dir> to this one, in Markdown
      |  view                 write the viewer page and open it in the browser
      |  skill install        write the agent skills of this wiremap into the repository
      |  skill check          print the skill files that differ from this wiremap's
      |
      |Options:
      |  --root <dir>         the repository root, the current directory by default
      |  --target <t>         skill: claude for .claude/skills, codex for .agents/skills, or a directory
      |  --base <dir>         view: also show the change from the model at <dir>
      |  --link               report: end with a link that opens the change in the hosted viewer;
      |                       view: print that link instead of writing a page
      |  --out <file>         view: the page to write, wiremap.html in the current directory by default
      |  --no-open            view: don't open the page, as when CI is set
      |  -v, --version        print version and exit
      |  -h, --help           print this help
      |
      |Exit status: 0 on success, 1 on model problems or I/O errors, 2 on a wrong command line.""".stripMargin

  val version: String =
    Option(getClass.getResourceAsStream("/wiremap-version.txt"))
      .map(is => scala.util.Using.resource(is)(s => new String(s.readAllBytes()).trim))
      .getOrElse("dev")

  val versionText: String = s"wiremap $version"

  private val valued: Set[String] = Set("--root", "--base", "--out", "--target")

  def main(args: Array[String]): Unit = {
    val out  = new PrintStream(System.out, true, UTF_8)
    val err  = new PrintStream(System.err, true, UTF_8)
    val code = run(args.toList, out, err, sys.env, Paths.get("").toAbsolutePath, Browser.open)
    out.flush()
    err.flush()
    sys.exit(code)
  }

  // Runs the command line `args` from the directory `cwd` and returns its exit status. `open` shows a page in the browser.
  def run(args: List[String], out: PrintStream, err: PrintStream, env: Map[String, String], cwd: Path, open: Path => Unit): Int = {
    def usage(message: String): Int                                  = {
      err.print(s"wiremap: $message\nRun `wiremap --help` for usage.\n")
      2
    }
    def parsed[A](result: Either[String, A])(command: A => Int): Int = result.fold(message => usage(message.trim), command)

    // The tokens that aren't an option's value, so that `--out -v` names a file rather than asking for the version.
    val flags = (None :: args.map(Some(_))).zip(args).collect { case (before, arg) if !before.exists(valued) => arg }
    if (flags.contains("-v") || flags.contains("--version")) {
      out.print(s"$versionText\n")
      0
    } else if (flags.contains("-h") || flags.contains("--help") || args.isEmpty) {
      out.print(s"$helpText\n")
      0
    } else {
      val commands = new Commands(out, err, env, cwd, open)
      args match {
        case "check" :: rest              => parsed(ParserForClass[RootOptions].constructEither(rest, printHelpOnExit = false))(commands.check)
        case "fmt" :: rest                => parsed(ParserForClass[RootOptions].constructEither(rest, printHelpOnExit = false))(commands.fmt)
        case "report" :: rest             => parsed(ParserForClass[ReportOptions].constructEither(rest, printHelpOnExit = false))(commands.report)
        case "view" :: rest               => parsed(ParserForClass[ViewOptions].constructEither(rest, printHelpOnExit = false))(commands.view)
        case "skill" :: "install" :: rest =>
          parsed(ParserForClass[SkillOptions].constructEither(rest, printHelpOnExit = false))(commands.installSkills)
        case "skill" :: "check" :: rest   => parsed(ParserForClass[SkillOptions].constructEither(rest, printHelpOnExit = false))(commands.checkSkills)
        case "skill" :: sub :: _          => usage(s"unknown skill command `$sub`")
        case "skill" :: Nil               => usage("no skill command")
        case command :: _                 => usage(s"unknown command `$command`")
        case Nil                          => usage("no command")
      }
    }
  }
}

/**
  * The commands, which write to `out` and `err` and return their exit status.
  */
final private class Commands(out: PrintStream, err: PrintStream, env: Map[String, String], cwd: Path, open: Path => Unit) {

  private def line(stream: PrintStream, text: String): Unit = stream.print(s"$text\n")

  // A problem's location is relative to the repository at `dir`, so it is prefixed with `dir` unless that is the current directory.
  private def located(dir: String, text: String): String = if (dir == "." || dir.isEmpty) text else s"${dir.stripSuffix("/")}/$text"

  private def counted(dir: String, problems: List[Problem]): Int = {
    problems.foreach(p => line(out, located(dir, p.render)))
    line(out, if (problems.sizeIs == 1) "1 problem" else s"${problems.size} problems")
    1
  }

  // The repository at `dir`, or the exit status once `err` says it isn't a directory. The path isn't normalized, since `link/..` is the
  // parent of where the link points.
  private def directory(dir: String): Either[Int, Path] = {
    val path = cwd.resolve(dir)
    if (Files.isDirectory(path)) Right(path)
    else {
      line(err, s"wiremap: `$dir` is not a directory")
      Left(1)
    }
  }

  def check(options: RootOptions): Int =
    directory(options.root).fold(
      identity,
      Repository.validate(_) match {
        case Nil      => 0
        case problems => counted(options.root, problems)
      }
    )

  def fmt(options: RootOptions): Int =
    directory(options.root).fold(
      identity,
      root =>
        Repository.load(root) match {
          case Left(problems)                        => counted(options.root, problems)
          case Right(Loaded(architecture, contexts)) =>
            val files = architecture.toList.flatMap((m, e) =>
              List(Wiremap.ModelFile -> Wiremap.formatModel(m), Wiremap.EvidenceFile -> Wiremap.formatEvidence(e))
            ) ++
              contexts.files.map(f => f.file -> Contexts.format(f))
            files.foldLeft(0) { case (status, (file, text)) =>
              val path  = root.resolve(file)
              val bytes = text.getBytes(UTF_8)
              Try {
                val same = java.util.Arrays.equals(Files.readAllBytes(path), bytes)
                if (!same) Files.write(path, bytes): Unit
                same
              }.toEither.fold(
                e => { line(err, s"wiremap: ${located(options.root, file)}: can't be written: ${e.getMessage}"); 1 },
                same => { if (!same) line(out, located(options.root, file)); status }
              )
            }
        }
    )

  // Where `--link` points: the viewer the docs site hosts, or WIREMAP_VIEWER_URL, such as the docs' dev server, for testing.
  private def viewer: String = env.getOrElse("WIREMAP_VIEWER_URL", "https://ghostdogpr.github.io/wiremap/view/")

  def report(options: ReportOptions): Int = {
    val result = for {
      loaded               <- load(options.root)
      (head, evidence)     <- architectureOf(options.root, loaded)
      (base, baseEvidence) <- loadBase(options.base)
    } yield {
      out.print(Wiremap.report(base, baseEvidence, head, evidence))
      if (options.link.value)
        out.print(
          s"\n[Open in the viewer](${Viewer.link(viewer, Main.version, head, evidence, Some(base), folder(options.root), loaded.contexts)})\n"
        )
      // A PrintStream keeps its write errors, such as a full disk, to itself until asked.
      if (out.checkError()) {
        line(err, "wiremap: the report can't be written")
        1
      } else 0
    }
    result.merge
  }

  def view(options: ViewOptions): Int =
    if (options.link.value && options.out.isDefined) {
      line(err, "wiremap: --link prints a link and writes no page, so it doesn't take --out")
      2
    } else {
      val result = for {
        loaded <- load(options.root)
        base   <- options.base.fold(Right(None))(loadBase(_).map(b => Some(b._1)))
      } yield {
        // A repository with contexts and no architecture has an empty one, whose tabs the page leaves out.
        val (head, evidence) = loaded.architecture.getOrElse((Model(Nil, Nil, Nil, Nil), Evidence(Nil, Nil, Nil)))
        if (options.link.value) {
          line(out, Viewer.link(viewer, Main.version, head, evidence, base, folder(options.root), loaded.contexts))
          0
        } else page(options, head, evidence, base, loaded.contexts)
      }
      result.merge
    }

  private def page(options: ViewOptions, head: Model, evidence: Evidence, base: Option[Model], contexts: ContextModel): Int = {
    val page = cwd.resolve(options.out.getOrElse("wiremap.html"))
    Try(Files.write(page, Viewer.page(head, evidence, base, folder(options.root), contexts).getBytes(UTF_8))).toEither.fold(
      e => {
        line(err, s"wiremap: $page can't be written: ${e.getMessage}")
        1
      },
      _ => {
        line(out, page.toString)
        if (!options.noOpen.value && !env.contains("CI")) open(page)
        0
      }
    )
  }

  // Where `--target` puts the skills under the repository root: `claude` and `codex` name an agent's skills directory, anything else a
  // directory given by the user.
  private def skillsDirectory(target: String): String = target match {
    case "claude" => ".claude/skills"
    case "codex"  => ".agents/skills"
    case other    => other
  }

  // Writes the skills this command carries into the repository, or the exit status once `err` says why it can't. The files already there
  // as they are stay untouched, so they print nothing and a second run is quiet.
  def installSkills(options: SkillOptions): Int = {
    val dir    = skillsDirectory(options.target)
    val result = skills.flatMap(skills =>
      directory(options.root).flatMap(root =>
        Try(skills.install(root.resolve(dir))).toEither.left.map { e =>
          line(err, s"wiremap: ${located(options.root, dir)}: can't be written: ${e.getMessage}")
          1
        }
      )
    )
    result match {
      case Left(status) => status
      case Right(paths) =>
        paths.foreach(path => line(out, located(options.root, s"$dir/$path")))
        suggest(options.root)
        if (out.checkError()) 1 else 0
    }
  }

  // The files of the repository's skills that aren't as this command carries them, as `check` reports a model's problems.
  def checkSkills(options: SkillOptions): Int = {
    val dir    = skillsDirectory(options.target)
    val result = skills.flatMap(skills =>
      directory(options.root).flatMap(root =>
        Try(skills.problems(root.resolve(dir))).toEither.left.map { e =>
          line(err, s"wiremap: ${located(options.root, dir)}: can't be read: ${e.getMessage}")
          1
        }
      )
    )
    result match {
      case Left(status) => status
      case Right(Nil)   => 0
      case Right(paths) =>
        paths.foreach(path => line(out, located(options.root, s"$dir/$path: not as in wiremap ${Main.version}")))
        line(out, if (paths.sizeIs == 1) "1 problem" else s"${paths.size} problems")
        1
    }
  }

  private def suggest(root: String): Unit =
    line(
      out,
      s"Suggested line for ${located(root, "AGENTS.md")} (not written): A change to the architecture (a service, job, store, channel or " +
        "external system, a call or connection between them) or to what an aggregate does (a command, an event, a state, a job) also " +
        "updates `wiremap/`: use the wiremap skill, then run `wiremap check`."
    )

  // The skills this command carries, or the exit status once `err` says they aren't in its build.
  private lazy val skills: Either[Int, Skills] = Skills.load().left.map { missing =>
    line(err, s"wiremap: $missing")
    1
  }

  // The name of the directory that the repository at `dir` is, with links followed, or none for a file system's root.
  private def folder(dir: String): Option[String] = Try(cwd.resolve(dir).toRealPath()).toOption.flatMap(p => Option(p.getFileName)).map(_.toString)

  // What `wiremap/` holds in the repository at `dir`, or the exit status once its problems are on `err`.
  private def load(dir: String): Either[Int, Loaded] = directory(dir).flatMap(parse(dir, _))

  // The architecture of what a repository's `wiremap/` holds, or the exit status once `err` says it has none, which report needs.
  private def architectureOf(dir: String, loaded: Loaded): Either[Int, (Model, Evidence)] =
    loaded.architecture.fold[Either[Int, (Model, Evidence)]](Left(noArchitecture(dir)))(Right(_))

  private def noArchitecture(dir: String): Int = {
    line(err, s"wiremap: `$dir` has no ${Wiremap.ModelFile}, which report needs")
    1
  }

  // A base without `wiremap/` is an empty model, so that the change that adopts Wiremap adds everything. An entry that can't be looked up
  // isn't taken for a missing one.
  private def loadBase(dir: String): Either[Int, (Model, Evidence)] =
    directory(dir).flatMap { path =>
      if (Files.notExists(path.resolve("wiremap"), LinkOption.NOFOLLOW_LINKS)) Right((Model(Nil, Nil, Nil, Nil), Evidence(Nil, Nil, Nil)))
      else load(dir).flatMap(architectureOf(dir, _))
    }

  private def parse(dir: String, path: Path): Either[Int, Loaded] =
    Repository.load(path).left.map { problems =>
      problems.foreach(p => line(err, located(dir, p.render)))
      1
    }
}

/**
  * Opens a file in the default browser through the system's opener, never through java.awt.
  */
object Browser {

  // The system is read when the page is opened, since the native image initializes objects at build time. A failed open is ignored: the
  // path is already printed. The name is compared without regard to its case: lowering it would take a java.util.Locale, which the javalib of
  // Scala Native lacks.
  def open(file: Path): Unit = {
    val os      = System.getProperty("os.name", "")
    val command =
      if (os.regionMatches(true, 0, "windows", 0, "windows".length)) List("cmd", "/c", "start", "", file.toString)
      else if (os.regionMatches(true, 0, "mac", 0, "mac".length)) List("open", file.toString)
      else List("xdg-open", file.toString)
    Try(new ProcessBuilder(command*).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD).start()): Unit
  }
}
