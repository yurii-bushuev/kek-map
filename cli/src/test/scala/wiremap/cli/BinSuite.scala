package wiremap.cli

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path, Paths}
import java.nio.file.attribute.PosixFilePermissions
import java.util.concurrent.TimeUnit

import scala.jdk.CollectionConverters.*

// The plugin's bin/wiremap, run by sh in a copy of the plugin with its own version file, a fake release served from a directory through
// install.sh's WIREMAP_BASE_URL, a temporary HOME and a PATH with no other wiremap: no network, and nothing outside the test is touched.
class BinSuite extends munit.FunSuite with TemporaryFiles {

  /**
    * What a run of bin/wiremap printed and returned.
    */
  final case class Result(code: Int, out: String, err: String)

  private val windows = System.getProperty("os.name", "").toLowerCase.contains("windows")

  private val checkout: Path = {
    def find(dir: Path): Option[Path] =
      Option(dir).flatMap(d => Some(d).filter(d => Files.isRegularFile(d.resolve("bin/wiremap"))).orElse(find(d.getParent)))
    find(Paths.get("").toAbsolutePath).getOrElse(Paths.get("").toAbsolutePath)
  }

  // The system's directories without any wiremap in them, for the tools bin/wiremap and install.sh use.
  private val systemPath: List[String] =
    sys.env.getOrElse("PATH", "").split(':').toList.filter(dir => dir.nonEmpty && !Files.exists(Paths.get(dir).resolve("wiremap")))

  private def write(file: Path, content: String, executable: Boolean = false): Path = {
    Files.createDirectories(file.getParent): Unit
    Files.write(file, content.getBytes(UTF_8)): Unit
    if (executable) Files.setPosixFilePermissions(file, PosixFilePermissions.fromString("rwxr-xr-x")): Unit
    file
  }

  // A stand-in for a wiremap binary of this version, which prints its name and arguments.
  private def stub(file: Path, version: String, name: String): Path =
    write(
      file,
      s"""#!/bin/sh
         |if [ "$${1:-}" = --version ]; then echo "wiremap $version"; else echo "$name $version: $$*"; fi
         |""".stripMargin,
      executable = true
    )

  // A copy of the plugin whose skill needs this version.
  private def plugin(version: String): Path = {
    val root = temporaryDirectory()
    Files.createDirectories(root.resolve("bin")): Unit
    Files.copy(checkout.resolve("bin/wiremap"), root.resolve("bin/wiremap")): Unit
    Files.copy(checkout.resolve("install.sh"), root.resolve("install.sh")): Unit
    write(root.resolve("skills/wiremap/wiremap-version.txt"), s"$version\n")
    root
  }

  // A release page for these versions, with an archive for every platform install.sh knows.
  private def releases(versions: String*): Path = {
    val base = temporaryDirectory()
    versions.foreach { version =>
      val build = temporaryDirectory()
      stub(build.resolve("wiremap"), version, "release")
      val dir   = Files.createDirectories(base.resolve(s"download/v$version"))
      for {
        os   <- List("linux", "macos")
        arch <- List("x86_64", "aarch64")
      } {
        val asset  = s"wiremap-$os-$arch.tar.gz"
        assertEquals(command(build, "tar", "-czf", dir.resolve(asset).toString, "wiremap").code, 0)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(dir.resolve(asset)))
        write(dir.resolve(s"$asset.sha256"), s"${digest.map(b => f"$b%02x").mkString}  $asset\n")
      }
    }
    base
  }

  private def command(cwd: Path, args: String*): Result = runIn(cwd, Map("PATH" -> systemPath.mkString(":")), args*)

  private def runIn(cwd: Path, env: Map[String, String], args: String*): Result = {
    val output  = temporaryDirectory()
    val out     = output.resolve("out")
    val err     = output.resolve("err")
    val builder = new ProcessBuilder(args*).directory(cwd.toFile).redirectOutput(out.toFile).redirectError(err.toFile)
    builder.environment().clear()
    builder.environment().putAll(env.asJava)
    val process = builder.start()
    if (!process.waitFor(20, TimeUnit.SECONDS)) {
      process.destroyForcibly(): Unit
      fail(s"${args.mkString(" ")} did not finish")
    }
    Result(process.exitValue(), Files.readString(out), Files.readString(err))
  }

  // Runs the plugin's bin/wiremap with these arguments, a HOME of its own, the directories given before the system's on the PATH, and
  // the variables given.
  private def wiremap(plugin: Path, home: Path, path: List[Path], env: Map[String, String], args: String*): Result =
    runIn(
      home,
      Map("HOME" -> home.toString, "PATH" -> (path.map(_.toString) ++ systemPath).mkString(":")) ++ env,
      ("sh" :: plugin.resolve("bin/wiremap").toString :: args.toList)*
    )

  override def beforeEach(context: BeforeEach): Unit = assume(!windows, "bin/wiremap is a POSIX shell script")

  test("the skill names the version of wiremap it needs, which bin/wiremap reads") {
    val version = Files.readString(checkout.resolve("skills/wiremap/wiremap-version.txt"))
    assert(version.matches("""[0-9]+\.[0-9]+\.[0-9]+\n"""), version)
  }

  test("the first run downloads the skill's release into ~/.cache/wiremap/<version>/, and later runs use it with no download") {
    val root    = plugin("0.10.0")
    val home    = temporaryDirectory()
    val base    = releases("0.9.0", "0.10.0", "0.11.0")
    val env     = Map("WIREMAP_BASE_URL" -> base.toUri.toString.stripSuffix("/"))
    val cache   = home.resolve(".cache/wiremap/0.10.0")
    val first   = wiremap(root, home, Nil, env, "check", "--root", "x")
    assertEquals(first, Result(0, "release 0.10.0: check --root x\n", s"wiremap: downloading release 0.10.0 into $cache\n"))
    assert(Files.isExecutable(cache.resolve("wiremap")))
    // No release to download from any more: the cached binary runs.
    assertEquals(wiremap(root, home, Nil, Map("WIREMAP_BASE_URL" -> "file:///nowhere"), "--version"), Result(0, "wiremap 0.10.0\n", ""))
    // A plugin update that needs another release downloads that one, next to the first.
    val updated = plugin("0.11.0")
    val next    = wiremap(updated, home, Nil, env, "--version")
    assertEquals(next, Result(0, "wiremap 0.11.0\n", s"wiremap: downloading release 0.11.0 into ${home.resolve(".cache/wiremap/0.11.0")}\n"))
    assertEquals(wiremap(root, home, Nil, env, "--version"), Result(0, "wiremap 0.10.0\n", ""))
  }

  test("the cache is under XDG_CACHE_HOME when it is set, and WIREMAP_CACHE_DIR when that is") {
    val root  = plugin("0.10.0")
    val home  = temporaryDirectory()
    val url   = releases("0.10.0").toUri.toString.stripSuffix("/")
    val xdg   = home.resolve("xdg")
    val other = home.resolve("other")
    assertEquals(wiremap(root, home, Nil, Map("WIREMAP_BASE_URL" -> url, "XDG_CACHE_HOME" -> xdg.toString), "--version").code, 0)
    assert(Files.isExecutable(xdg.resolve("wiremap/0.10.0/wiremap")))
    val env   = Map("WIREMAP_BASE_URL" -> url, "XDG_CACHE_HOME" -> xdg.toString, "WIREMAP_CACHE_DIR" -> other.toString)
    assertEquals(wiremap(root, home, Nil, env, "--version").code, 0)
    assert(Files.isExecutable(other.resolve("0.10.0/wiremap")))
    assert(!Files.exists(home.resolve(".cache")))
  }

  test("a wiremap installed on the PATH runs when its version is at least the skill's, comparing each number") {
    val root = plugin("0.10.0")
    val home = temporaryDirectory()
    val env  = Map("WIREMAP_BASE_URL" -> releases("0.10.0").toUri.toString.stripSuffix("/"))
    List("0.10.0", "0.10.1", "0.11.0", "1.0.0", "0.10.0+3-1a2b3c4d").foreach { version =>
      val bin = stub(temporaryDirectory().resolve("wiremap"), version, "installed").getParent
      assertEquals(wiremap(root, home, List(bin), env, "check"), Result(0, s"installed $version: check\n", ""), version)
    }
    List("0.9.0", "0.9.10", "0.2.5", "0.0.0+3-1a2b3c4d", "nonsense").foreach { version =>
      val bin = stub(temporaryDirectory().resolve("wiremap"), version, "installed").getParent
      assertEquals(wiremap(root, home, List(bin), env, "check").out, "release 0.10.0: check\n", version)
    }
  }

  test("another copy of the plugin on the PATH runs its own release, and the copies don't check each other forever") {
    val home  = temporaryDirectory()
    val env   = Map("WIREMAP_BASE_URL" -> releases("0.9.0", "0.10.0", "0.11.0").toUri.toString.stripSuffix("/"))
    val older = plugin("0.9.0")
    val newer = plugin("0.11.0")
    val root  = plugin("0.10.0")
    assertEquals(wiremap(root, home, List(older.resolve("bin")), env, "check").out, "release 0.10.0: check\n")
    assertEquals(wiremap(root, home, List(newer.resolve("bin")), env, "check").out, "release 0.11.0: check\n")
    assertEquals(wiremap(root, home, List(root.resolve("bin")), env, "check").out, "release 0.10.0: check\n")
    val twin  = plugin("0.10.0")
    assertEquals(wiremap(root, home, List(twin.resolve("bin"), root.resolve("bin")), env, "check").out, "release 0.10.0: check\n")
  }

  test("a missing release or version file fails with a message") {
    val home    = temporaryDirectory()
    val missing = wiremap(plugin("0.10.0"), home, Nil, Map("WIREMAP_BASE_URL" -> releases("0.9.0").toUri.toString.stripSuffix("/")), "check")
    assertEquals(missing.code, 1)
    assert(missing.err.contains("wiremap install: could not download"), missing.err)
    val root    = plugin("0.10.0")
    Files.delete(root.resolve("skills/wiremap/wiremap-version.txt"))
    assertEquals(
      wiremap(root, home, Nil, Map.empty, "check"),
      Result(1, "", s"wiremap: ${root.toRealPath()}/skills/wiremap/wiremap-version.txt holds no version\n")
    )
  }
}
