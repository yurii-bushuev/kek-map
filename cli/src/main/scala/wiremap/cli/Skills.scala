package wiremap.cli

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.{Files, Path}

/**
  * A file of an agent skill the command carries.
  */
final case class SkillFile(path: String, bytes: Array[Byte])

/**
  * The agent skills the command carries, read from its classpath: the files that `skills/index.txt` lists under `skills/`.
  */
final case class Skills(files: List[SkillFile]) {

  // The paths of the files that aren't at `dir` as this command carries them, or aren't there at all.
  def problems(dir: Path): List[String] =
    files
      .filterNot(f => Files.isRegularFile(dir.resolve(f.path)) && java.util.Arrays.equals(Files.readAllBytes(dir.resolve(f.path)), f.bytes))
      .map(_.path)

  // Writes each file that isn't at `dir` as it is, and returns the paths it wrote.
  def install(dir: Path): List[String] =
    problems(dir).map { path =>
      val file = dir.resolve(path)
      Files.createDirectories(file.getParent): Unit
      Files.write(file, files.find(_.path == path).fold(Array.emptyByteArray)(_.bytes)): Unit
      path
    }
}

object Skills {

  // The skills the command carries, or what is missing from its classpath.
  def load(): Either[String, Skills] =
    for {
      index <- resource("skills/index.txt").toRight("skills/index.txt is missing from the build")
      paths  = new String(index, UTF_8).split("\n").filter(_.nonEmpty).toList
      files <- paths.foldLeft[Either[String, List[SkillFile]]](Right(Nil)) { (done, path) =>
                 for {
                   list  <- done
                   bytes <- resource(s"skills/$path").toRight(s"skills/$path is missing from the build")
                 } yield SkillFile(path, bytes) :: list
               }
    } yield Skills(files.reverse)

  private def resource(name: String): Option[Array[Byte]] =
    Option(getClass.getResourceAsStream(s"/$name")).map(_.readAllBytes())
}
