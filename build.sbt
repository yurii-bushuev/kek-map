import java.nio.file.Files

import scala.scalanative.build.Mode

import org.scalajs.sbtplugin.ScalaJSPlugin.autoImport.scalaJSUseMainModuleInitializer
import sbtcrossproject.{CrossType, Platform}

val scala3Version    = "3.9.0"
val fastparseVersion = "3.1.1"
val mainargsVersion  = "0.7.8"
val munitVersion     = "1.3.6"

inThisBuild(
  List(
    scalaVersion := scala3Version,
    organization := "com.github.ghostdogpr"
  )
)

addCommandAlias("fmt", "all scalafmtSbt scalafmt Test/scalafmt")
addCommandAlias("check", "all scalafmtSbtCheck scalafmtCheck Test/scalafmtCheck")

lazy val root = project
  .in(file("."))
  .settings(name := "wiremap", publish / skip := true)
  .aggregate(modelJVM, viewerJVM, cli)

// The sources and resources a module shares between the JVM, Scala.js and Scala Native stay in `<module>/src`; each platform keeps its own in
// `<module>/<platform>`, and the JVM's are compiled for Scala Native too.
lazy val sharedSources = new CrossType {
  def projectDir(crossBase: File, projectType: String): File                     = crossBase / projectType
  def projectDir(crossBase: File, platform: Platform): File                      = projectDir(crossBase, platform.identifier)
  override def sharedSrcDir(projectBase: File, conf: String): Option[File]       =
    Some(projectBase.getParentFile / "src" / conf / "scala")
  override def sharedResourcesDir(projectBase: File, conf: String): Option[File] =
    Some(projectBase.getParentFile / "src" / conf / "resources")
}

// Shared code is tested on the JVM only.
lazy val untested = Def.settings(
  Test / unmanagedSourceDirectories   := Nil,
  Test / unmanagedResourceDirectories := Nil
)

// The JVM's own sources and resources, which Scala Native compiles as they are.
lazy val jvmSources = Def.settings(
  Compile / unmanagedSourceDirectories += baseDirectory.value.getParentFile / "jvm" / "src" / "main" / "scala",
  Compile / unmanagedResourceDirectories += baseDirectory.value.getParentFile / "jvm" / "src" / "main" / "resources"
)

lazy val model = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .crossType(sharedSources)
  .in(file("model"))
  .settings(name := "wiremap-model")
  .settings(commonSettings)
  .settings(libraryDependencies += "com.lihaoyi" %% "fastparse" % fastparseVersion)

lazy val modelJVM    = model.jvm.settings(libraryDependencies += "org.scalameta" %% "munit" % munitVersion % Test)
lazy val modelJS     = model.js.settings(untested)
lazy val modelNative = model.native.settings(jvmSources, untested)

lazy val viewer = crossProject(JVMPlatform, JSPlatform, NativePlatform)
  .crossType(sharedSources)
  .in(file("viewer"))
  .settings(name := "wiremap-viewer")
  .settings(commonSettings)
  .dependsOn(model)

lazy val viewerJVM    = viewer.jvm.settings(libraryDependencies += "org.scalameta" %% "munit" % munitVersion % Test)
lazy val viewerJS     = viewer.js.settings(untested, scalaJSUseMainModuleInitializer := true)
lazy val viewerNative = viewer.native.settings(jvmSources, untested)

// The command linked with Scala Native, from the sources of `cli`, for the systems that the skill in `.agents/skills/wiremap-native-build` sets
// up. A release still ships the GraalVM image that `cli/nativeImage` builds, so the Native projects are not aggregated into `root`.
lazy val cliNative = project
  .in(file("cli/native"))
  .settings(name := "wiremap-cli-native")
  .settings(commonSettings)
  .settings(
    untested,
    Compile / mainClass                  := Some("wiremap.cli.Main"),
    libraryDependencies += "com.lihaoyi" %% "mainargs" % mainargsVersion,
    Compile / unmanagedSourceDirectories += baseDirectory.value.getParentFile / "src" / "main" / "scala",
    // Resources are embedded only on request, and the version, the page and its fonts are read through the classpath.
    nativeConfig ~= { _.withMode(Mode.releaseSize).withEmbedResources(true) },
    Compile / resourceGenerators += versionResource,
    embeddedSkills
  )
  .enablePlugins(ScalaNativePlugin)
  .dependsOn(modelNative, viewerNative)

lazy val cli = project
  .in(file("cli"))
  .settings(name := "wiremap-cli")
  .settings(commonSettings)
  .settings(
    libraryDependencies ++= Seq(
      "com.lihaoyi"   %% "mainargs" % mainargsVersion,
      "org.scalameta" %% "munit"    % munitVersion % Test
    )
  )
  .enablePlugins(JavaAppPackaging, NativeImagePlugin)
  .settings(
    Compile / mainClass  := Some("wiremap.cli.Main"),
    Test / exportJars    := false,
    executableScriptName := "wiremap",
    nativeImageOutput    := fileConverter.value.toVirtualFile((target.value / "native-image" / executableScriptName.value).toPath),
    nativeImageVersion   := "25.0.1",
    nativeImageJvm       := "graalvm-community",
    nativeImageJvmIndex  := "cs",
    // In CI, GRAALVM_HOME is set by graalvm/setup-graalvm and points to an arch-correct install.
    // Prefer it to avoid Coursier cross-arch cache issues (notably on macos-15-intel).
    nativeImageGraalHome := sys.env.get("GRAALVM_HOME").map(java.nio.file.Paths.get(_)).getOrElse(nativeImageGraalHome.value),
    Global / excludeLintKeys ++= Set(nativeImageVersion, nativeImageJvm, nativeImageJvmIndex),
    nativeImageOptions ++= Seq(
      "--no-fallback",
      "--initialize-at-build-time",
      "-Os"
    ),
    Compile / resourceGenerators += versionResource,
    embeddedSkills
  )
  .dependsOn(modelJVM, viewerJVM)

// The version the command prints, where its image reads it.
lazy val versionResource = Def.task {
  val file = (Compile / resourceManaged).value / "wiremap-version.txt"
  IO.write(file, version.value)
  Seq(file)
}

// The agent skills of `skills/` as resources of the command: each file under `skills/<name>/`, and `skills/index.txt`, which lists their
// paths with `/` between their segments. `wiremap skill install` writes them into a repository.
lazy val embeddedSkills = Def.settings(
  Compile / resourceGenerators += Def.task {
    val base   = (ThisBuild / baseDirectory).value / "skills"
    val target = (Compile / resourceManaged).value / "skills"
    val paths  =
      (base ** "*").get().filter(_.isFile).map(f => base.toPath.relativize(f.toPath).toString.replace('\\', '/')).sorted[String]
    val files  = paths.map { path =>
      val file = target / path
      if (!file.exists() || !java.util.Arrays.equals(Files.readAllBytes(file.toPath), Files.readAllBytes(base.toPath / path)))
        IO.copyFile(base / path, file)
      file
    }
    val index  = target / "index.txt"
    IO.write(index, paths.map(_ + "\n").mkString)
    files :+ index
  }
)

lazy val commonSettings = Def.settings(
  scalacOptions ++= Seq(
    "-deprecation",
    "-Werror",
    "-no-indent",
    "-Wunused:imports,params,privates,implicits,explicits",
    "-Wvalue-discard",
    "-release",
    "25"
  ),
  Test / fork := true
)
