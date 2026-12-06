package wiremap.model

import java.io.IOException
import java.nio.file.{Files, FileVisitResult, Path, SimpleFileVisitor}
import java.nio.file.attribute.BasicFileAttributes

import scala.collection.mutable.ListBuffer

/**
  * A suite whose tests make temporary directories, deleted with everything in them after each test, whether it passes or fails.
  */
trait TemporaryFiles extends munit.FunSuite {

  private val created = ListBuffer.empty[Path]

  // A new directory under the system's temporary directory, named after the suite.
  def temporaryDirectory(): Path = {
    val directory = Files.createTempDirectory(s"wiremap-${getClass.getSimpleName}-")
    created.synchronized(created += directory): Unit
    directory
  }

  override def afterEach(context: AfterEach): Unit =
    try super.afterEach(context)
    finally {
      val directories = created.synchronized {
        val all = created.toList
        created.clear()
        all
      }
      directories.foreach(delete)
    }

  // Deletes this directory and what it holds, without following symbolic links: a link goes, never what it points to.
  private def delete(directory: Path): Unit =
    Files.walkFileTree(
      directory,
      new SimpleFileVisitor[Path] {
        override def visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult = {
          Files.delete(file)
          FileVisitResult.CONTINUE
        }

        override def postVisitDirectory(dir: Path, error: IOException): FileVisitResult = {
          if (error != null) throw error
          Files.delete(dir)
          FileVisitResult.CONTINUE
        }
      }
    ): Unit
}
