package wiremap.cli.viewer

import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets.UTF_8
import java.util.Base64
import java.util.zip.{Deflater, DeflaterOutputStream}

import scala.util.Using

import wiremap.model.{ContextModel, Evidence, Model}

/**
  * Exports a model as a self-contained HTML page: the page template, the Geist fonts it uses and the model's data, with a layout for each
  * tab computed here. The page loads nothing else.
  */
object Viewer {

  // The version of the page's data, which a link carries.
  val Format: Int = Data.Format

  def page(
    model: Model,
    evidence: Evidence,
    base: Option[Model] = None,
    folder: Option[String] = None,
    contexts: ContextModel = ContextModel(Nil, Nil, Nil)
  ): String =
    hosted.replace("/*__DATA__*/null", Data.data(model, evidence, base, folder, Some(Processes.of(contexts))).render)

  // A link to the hosted viewer at `viewer` that carries the page's data, made by wiremap `version`, opening on the Change tab with a base,
  // on the Map without one, and on the Processes tab when the repository has contexts and no architecture.
  def link(
    viewer: String,
    version: String,
    model: Model,
    evidence: Evidence,
    base: Option[Model] = None,
    folder: Option[String] = None,
    contexts: ContextModel = ContextModel(Nil, Nil, Nil)
  ): String = {
    val payload = Json.obj(
      "wiremap" -> Json.str(version),
      "format"  -> Json.Num(Format),
      "page"    -> Data.data(model, evidence, base, folder, Some(Processes.of(contexts)))
    )
    val tab     = if (base.isDefined) "change" else if (contexts.files.nonEmpty && model.nodes.isEmpty && model.groups.isEmpty) "processes" else "map"
    s"$viewer#${deflated(payload.render)}~$tab"
  }

  // Raw deflate, which the browser's DecompressionStream reads as "deflate-raw", in base64url without padding.
  private def deflated(text: String): String = {
    val out = new ByteArrayOutputStream
    Using.resource(new Deflater(Deflater.BEST_COMPRESSION, true)) { deflater =>
      Using.resource(new DeflaterOutputStream(out, deflater))(_.write(text.getBytes(UTF_8)))
    }
    Base64.getUrlEncoder.withoutPadding.encodeToString(out.toByteArray)
  }

  private def resource(name: String): Array[Byte] =
    Option(getClass.getResourceAsStream(s"/wiremap/viewer/$name"))
      .map(in => Using.resource(in)(_.readAllBytes()))
      .getOrElse(throw new IllegalStateException(s"the viewer's resource $name is missing from the build"))

  // Read once; a native image built with --initialize-at-build-time keeps them in its heap.
  private val template: String = new String(resource("page.html"), UTF_8)

  // The Latin subsets of Geist and Geist Mono, under the SIL Open Font License (OFL.txt next to them).
  private val fonts: String = List("Geist" -> "geist-latin.woff2", "Geist Mono" -> "geist-mono-latin.woff2")
    .map { (family, file) =>
      val data = Base64.getEncoder.encodeToString(resource(file))
      s"""@font-face { font-family: "$family"; src: url(data:font/woff2;base64,$data) format("woff2"); font-weight: 100 900; font-display: block; }"""
    }
    .mkString("\n")

  // The viewer the docs site hosts, which reads its data from a link's fragment: the template with its fonts and data format, before its
  // data.
  private[viewer] val hosted: String = template.replace("/*__FONTS__*/", fonts).replace("/*__FORMAT__*/0", Format.toString)
}
