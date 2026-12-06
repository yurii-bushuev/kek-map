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

// The sources and resources a module shares between the JVM and Scala.js stay in `<module>/src`; each platform keeps its own in
// `<module>/<platform>`.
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

lazy val model = crossProject(JVMPlatform, JSPlatform)
  .crossType(sharedSources)
  .in(file("model"))
  .settings(name := "wiremap-model")
  .settings(commonSettings)
  .settings(libraryDependencies += "com.lihaoyi" %% "fastparse" % fastparseVersion)

lazy val modelJVM = model.jvm.settings(libraryDependencies += "org.scalameta" %% "munit" % munitVersion % Test)
lazy val modelJS  = model.js.settings(untested)

lazy val viewer = crossProject(JVMPlatform, JSPlatform)
  .crossType(sharedSources)
  .in(file("viewer"))
  .settings(name := "wiremap-viewer")
  .settings(commonSettings)
  .dependsOn(model)

lazy val viewerJVM = viewer.jvm.settings(libraryDependencies += "org.scalameta" %% "munit" % munitVersion % Test)
lazy val viewerJS  = viewer.js.settings(untested, scalaJSUseMainModuleInitializer := true)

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
    Compile / resourceGenerators += Def.task {
      val file = (Compile / resourceManaged).value / "wiremap-version.txt"
      IO.write(file, version.value)
      Seq(file)
    }
  )
  .dependsOn(modelJVM, viewerJVM)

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
