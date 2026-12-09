package wiremap.cli

import java.io.{ByteArrayOutputStream, PrintStream}
import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}

import scala.jdk.CollectionConverters.*

final case class Result(code: Int, out: String, err: String)

class SkillSuite extends munit.FunSuite with TemporaryFiles {

  private def run(cwd: Path, args: String*): Result = {
    val out  = new ByteArrayOutputStream
    val err  = new ByteArrayOutputStream
    val code =
      Main.run(args.toList, new PrintStream(out, true, UTF_8), new PrintStream(err, true, UTF_8), Map("CI" -> "true"), cwd, _ => ())
    new Result(code, out.toString(UTF_8), err.toString(UTF_8))
  }

  // The checkout's `skills/`, which the build embeds: the nearest directory above this one that holds one.
  private def checkout(): Path =
    Iterator
      .iterate(Paths.get("").toAbsolutePath)(_.getParent)
      .takeWhile(_ != null)
      .find(dir => Files.isDirectory(dir.resolve("skills")))
      .getOrElse(throw new AssertionError("no skills/ above the working directory"))

  // The paths of the files under `dir`, each relative to it.
  private def files(dir: Path): List[String] = {
    val walked = Files.walk(dir)
    try walked.iterator.asScala.filter(Files.isRegularFile(_)).map(dir.relativize(_)).map(_.toString.replace('\\', '/')).toList.sorted
    finally walked.close(): Unit
  }

  // The names of the entries of `dir`.
  private def entries(dir: Path): List[String] = {
    val listed = Files.list(dir)
    try listed.iterator.asScala.map(_.getFileName.toString).toList.sorted
    finally listed.close(): Unit
  }

  private def bytes(file: Path): Array[Byte] = Files.readAllBytes(file)

  test("skill install writes every skill of the checkout byte for byte into .claude/skills, then is quiet") {
    val root   = temporaryDirectory()
    val source = checkout().resolve("skills")
    val first  = run(root, "skill", "install")
    assertEquals(first.code, 0, first.err)
    assertEquals(entries(root.resolve(".claude/skills")), List("wiremap", "wiremap-setup"))
    assertEquals(files(root.resolve(".claude/skills")), files(source))
    files(source).foreach { path =>
      assert(java.util.Arrays.equals(bytes(root.resolve(".claude/skills").resolve(path)), bytes(source.resolve(path))), path)
    }
    assert(first.out.startsWith(".claude/skills/wiremap-setup/SKILL.md\n.claude/skills/wiremap/SKILL.md\n"), first.out)
    assert(
      first.out.endsWith(
        "updates `wiremap/`: use the wiremap skill, then run `wiremap check`.\n"
      ),
      first.out
    )
    val again  = run(root, "skill", "install")
    assertEquals(again.code, 0, again.err)
    assert(again.out.startsWith("Suggested line for AGENTS.md"), again.out)
    assertEquals(run(root, "skill", "check"), new Result(0, "", ""))
  }

  test("each skill's name is its directory") {
    val root = temporaryDirectory()
    assertEquals(run(root, "skill", "install").code, 0)
    List("wiremap", "wiremap-setup").foreach { name =>
      val text = new String(bytes(root.resolve(s".claude/skills/$name/SKILL.md")), UTF_8)
      assert(text.startsWith(s"---\nname: $name\ndescription: "), text.take(80))
    }
  }

  test("--target codex writes into .agents/skills, and a path is a directory") {
    val codex  = temporaryDirectory()
    val result = run(codex, "skill", "install", "--target", "codex")
    assertEquals(result.code, 0, result.err)
    assert(result.out.startsWith(".agents/skills/wiremap-setup/SKILL.md\n.agents/skills/wiremap/SKILL.md\n"), result.out)
    assert(Files.isRegularFile(codex.resolve(".agents/skills/wiremap/format.md")))

    val own = temporaryDirectory()
    assertEquals(run(own, "skill", "install", "--target", "tools/skills").code, 0)
    assert(Files.isRegularFile(own.resolve("tools/skills/wiremap/cli.md")))
  }

  test("--root names the repository, whose paths are printed as given") {
    val outer  = temporaryDirectory()
    val inner  = Files.createDirectories(outer.resolve("repo"))
    val result = run(outer, "skill", "install", "--root", "repo")
    assertEquals(result.code, 0, result.err)
    assert(result.out.startsWith("repo/.claude/skills/wiremap-setup/SKILL.md\nrepo/.claude/skills/wiremap/SKILL.md\n"), result.out)
    assert(result.out.contains("Suggested line for repo/AGENTS.md"), result.out)
    assertEquals(run(outer, "skill", "check", "--root", "repo").code, 0)
    assertEquals(run(outer, "skill", "install", "--root", "nowhere").code, 1)
  }

  test("skill check prints each file that differs or is missing and exits 1") {
    val root    = temporaryDirectory()
    assertEquals(run(root, "skill", "install").code, 0)
    val changed = root.resolve(".claude/skills/wiremap/cli.md")
    Files.write(changed, "changed\n".getBytes(UTF_8)): Unit
    Files.delete(root.resolve(".claude/skills/wiremap/SKILL.md")): Unit
    val result  = run(root, "skill", "check")
    assertEquals(result.code, 1)
    assertEquals(
      result.out.split("\n").toList.sorted,
      List(
        s".claude/skills/wiremap/SKILL.md: not as in wiremap ${Main.version}",
        "2 problems",
        s".claude/skills/wiremap/cli.md: not as in wiremap ${Main.version}"
      ).sorted,
      result.out
    )
    assertEquals(run(root, "skill", "install").out.split("\n").count(_.endsWith(".md")), 2)
    assertEquals(run(root, "skill", "check").code, 0)
    val empty   = temporaryDirectory()
    val fresh   = run(empty, "skill", "check")
    assertEquals(fresh.code, 1)
    assert(fresh.out.contains(" problems\n"), fresh.out)
  }

  test("a wrong skill command line exits 2") {
    val root = temporaryDirectory()
    assertEquals(run(root, "skill", "update").code, 2)
    assertEquals(run(root, "skill").code, 2)
    assertEquals(run(root, "skill", "install", "--target").code, 2)
    assert(Files.notExists(root.resolve(".claude")))
    val help = run(root, "--help")
    assert(List("skill install", "skill check", "--target <t>").forall(help.out.contains), help.out)
  }
}
