package wiremap.cli.viewer

import wiremap.model.{CodePoints, NodeKind}

/**
  * The layout of the page: wide for desktops, where the map flows left to right, or narrow for phones, where it flows top to bottom.
  */
enum Mode(val key: String) {
  case Wide   extends Mode("h")
  case Narrow extends Mode("v")
}

/**
  * How a node is drawn, relative to its centre: its glyph, the plates behind the labels drawn outside the glyph, where edges leave
  * and arrive, and the half width of a glyph that grows with its label.
  */
final case class Shape(glyph: Box, labels: List[Box], in: Point, out: Point, halfWidth: Double, loop: List[Segment] = Nil) {

  // The room the loop takes, arrowhead included: the box of its control points holds the curve.
  def loopBox: Option[Box] = {
    val controls = loop.flatMap {
      case Segment.Line(a, b)          => List(a, b)
      case Segment.Curve(a, c1, c2, b) => List(a, c1, c2, b)
    }
    (controls ++ Layout.arrowhead(loop)).map(Box.around).reduceOption(_.union(_))
  }

  def box: Box = loopBox.foldLeft(labels.foldLeft(glyph)(_.union(_)).union(Box.around(in)).union(Box.around(out)))(_.union(_))
}

/**
  * The node shapes of the page template, which must draw them with the same sizes.
  */
object Shapes {

  // The offset of a group name's baseline from the top of its box, and the box's height.
  val NameAscent: Double = 10
  val NameHeight: Double = 13

  def nameWidth(name: String): Double = Text.mono(name, 10, 0.04) + 2

  // A node with a call to itself gets a small loop on a side of its glyph that no other edge uses: the top on wide screens, where edges
  // leave and arrive on the right and left, and the left on narrow ones, where they arrive at the top and leave below the label, and a
  // sink beside its host is reached from the left. Only a service may call itself, but the Change tab puts a removed call back on its
  // node, which may have become another kind, so every kind can draw one.
  //
  // A node with a caption shows it in a smaller line under its name: inside the glyph where the name is, the name moving up to make room,
  // and on the name's plate where the name is outside, the plate growing to hold both lines, so that edges keep off the caption as they
  // keep off the name.
  def of(kind: NodeKind, label: String, mode: Mode, caption: Option[String] = None, loop: Boolean = false): Shape = {
    val shape = mode match {
      case Mode.Wide   => wide(kind, label, caption)
      case Mode.Narrow => narrow(kind, label, caption)
    }
    if (loop) shape.copy(loop = selfLoop(kind, shape, mode)) else shape
  }

  // Wide: up from the top of the glyph, left of the change badge on a glyph wide enough to hold both, and back down to it, clockwise as the
  // map flows. Narrow: out of the left side above the centre and back in below it, the way the map flows down. Both ends are on the
  // outline the page draws, and the loop reaches it square, in a straight run, so that the arrowhead points into it.
  private def selfLoop(kind: NodeKind, shape: Shape, mode: Mode): List[Segment] = {
    val hw                                   = shape.halfWidth
    // The height of a circle of radius `r` at `d` from its centre.
    def circle(r: Double, d: Double): Double = math.sqrt(r * r - d * d)
    mode match {
      case Mode.Wide   =>
        val (a, b)                 = kind match {
          case NodeKind.Actor   => (-9.0, 9.0)
          // Left of the hub's top, clear of the change badge on its top right.
          case NodeKind.Channel => (-8.0, -2.0)
          case _                => (hw - 46, hw - 28)
        }
        def top(x: Double): Double = kind match {
          case NodeKind.Store   => -15 - 7 * circle(1, x / hw)
          case NodeKind.Actor   => -circle(22, x)
          case NodeKind.Channel => -circle(9, x)
          case _                => shape.glyph.top
        }
        val run                    = Point(b, top(b) - Layout.HeadRun)
        List(Segment.Curve(Point(a, top(a)), Point(a - 2, top(a) - 20), Point(b, top(b) - 20), run), Segment.Line(run, Point(b, top(b))))
      case Mode.Narrow =>
        val y    = if (kind == NodeKind.Channel) 4.0 else 7.0
        val side = kind match {
          case NodeKind.External => -16 + 6 * y / 16
          case NodeKind.Job      => -10 - 6 * y / 16
          case NodeKind.Actor    => -circle(16, y)
          case NodeKind.Channel  => -circle(7.5, y)
          case _                 => shape.glyph.left
        }
        val run  = Point(side - Layout.HeadRun, y)
        List(Segment.Curve(Point(side, -y), Point(side - 20, -y - 2), Point(side - 20, y), run), Segment.Line(run, Point(side, y)))
    }
  }

  // Wide: service, job and external labels sit inside the glyph, which grows to fit them; actor and channel labels sit below.
  private def wide(kind: NodeKind, label: String, caption: Option[String]): Shape = {
    // The font size of the caption under the name, which says what the node is built on, in Geist Mono.
    val size = 10.0
    val text = (width: Double) => caption.fold(width)(c => width.max(Text.mono(c, size, 0)))
    kind match {
      case NodeKind.Service                                       =>
        val hw = 68.0.max(((31 + text(Text.sans(label, 12.5)) + 12) / 2).ceil)
        Shape(Box(-hw, -19, hw, 19), Nil, Point(-hw, 0), Point(hw, 0), hw)
      // The kinds of the contexts, laid out as a service is: the page tells them apart by how it draws them.
      case NodeKind.Aggregate | NodeKind.Command | NodeKind.Event =>
        val hw = 68.0.max(((31 + text(Text.sans(label, 12.5)) + 12) / 2).ceil)
        Shape(Box(-hw, -19, hw, 19), Nil, Point(-hw, 0), Point(hw, 0), hw)
      // A state is a pill that holds its name alone, as wide as the name needs.
      case NodeKind.State                                         =>
        val hw = 34.0.max(((Text.sans(label, 12.5) + 32) / 2).ceil)
        Shape(Box(-hw, -19, hw, 19), Nil, Point(-hw, 0), Point(hw, 0), hw)
      case NodeKind.External                                      =>
        val hw = 68.0.max(((31 + text(Text.sans(label, 12.5)) + 16) / 2).ceil)
        Shape(Box(-hw, -19, hw, 19), Nil, Point(-hw, 0), Point(hw, 0), hw)
      // A job's left side is notched, and its right side points the way its edges leave.
      case NodeKind.Job                                           =>
        val hw = 68.0.max(((31 + text(Text.sans(label, 12.5)) + 16) / 2).ceil)
        Shape(Box(-hw, -19, hw, 19), Nil, Point(-hw + 8, 0), Point(hw, 0), hw)
      case NodeKind.Store                                         =>
        val hw = 60.0.max((text(Text.sans(label, 12.5)) / 2 + 16).ceil)
        Shape(Box(-hw, -22, hw, 22), Nil, Point(-hw, 0), Point(hw, 0), hw)
      case NodeKind.Actor                                         =>
        val name = plates(plate(Text.sans(label, 12.5), 0, 40, 12.5), caption, 0, 51.5, size, centred = true)
        Shape(Box(-22, -22, 22, 22), List(name), Point(-22, 0), Point(22, 0), 22)
      case NodeKind.Channel                                       =>
        val name = plates(plate(Text.mono(label, 12, 0), 0, 30, 12), caption, 0, 41.5, size, centred = true)
        Shape(Box(-9, -9, 9, 9), List(name), Point(-10.5, 0), Point(10.5, 0), 9)
    }
  }

  // Narrow: labels sit below the glyph, except a channel's, which sits to the right of its hub. Edges leave below the label.
  private def narrow(kind: NodeKind, label: String, caption: Option[String]): Shape = {
    val size = 9.5 // the caption's font size
    kind match {
      case NodeKind.Channel =>
        val width = Text.mono(label, 11, 0)
        // Far enough from the hub that two edges side by side at the hub stay clear of the label. A caption shares the hub's height with it.
        val name  = plates(plate(width, 16 + width / 2, if (caption.isDefined) -1 else 4, 11), caption, 16, 10, size, centred = false)
        Shape(Box(-7.5, -7.5, 7.5, 7.5), List(name), Point(0, -9), Point(0, 9), 7.5)
      case _                =>
        val glyph = kind match {
          case NodeKind.Store => Box(-17, -16, 17, 16)
          case _              => Box(-16, -16, 16, 16)
        }
        val name  = plates(plate(Text.sans(label, 11), 0, 30, 11), caption, 0, 41, size, centred = true)
        Shape(glyph, List(name), Point(0, -16), Point(0, name.bottom + 2), glyph.right)
    }
  }

  // How far from the middle of the side where edges leave or arrive their points may spread, so that an arrowhead there still meets the
  // outline square enough and keeps clear of the label beside a hub.
  def reach(kind: NodeKind, shape: Shape, mode: Mode, leaving: Boolean): Double = (mode, kind) match {
    case (Mode.Wide, NodeKind.Channel)                                    => 7.0
    case (Mode.Narrow, NodeKind.Channel)                                  => 5.5
    case (Mode.Wide, NodeKind.Store | NodeKind.Actor)                     => 14.0
    case (Mode.Wide, _)                                                   => 13.0
    // Narrow: edges leave below the label, across its plate.
    case (Mode.Narrow, _) if leaving                                      => shape.labels.headOption.fold(10.0)(l => (l.width / 2 - 4).min(12).max(4))
    case (Mode.Narrow, NodeKind.External | NodeKind.Job | NodeKind.Actor) => 10.0
    case (Mode.Narrow, _)                                                 => 12.0
  }

  // Where an edge leaves or arrives `offset` across from the middle of the side, relative to the node's centre: on the outline the page
  // draws, which a rounded corner, a cylinder's top, a hexagon's or a job's point and a circle bend away from the side's middle.
  def port(kind: NodeKind, shape: Shape, mode: Mode, leaving: Boolean, offset: Double): Point = {
    val middle                             = if (leaving) shape.out else shape.in
    val o                                  = offset.abs
    // How far in a circle of radius `r` is at `d` from its middle, and a side that runs straight for `flat` and then rounds with radius `r`.
    def bend(r: Double, d: Double): Double = r - math.sqrt((r * r - d * d).max(0))
    def circle(r: Double): Double          = bend(r, o)
    def corner(flat: Double, r: Double)    = bend(r, (o - flat).max(0))
    // How far the outline lies from the side's middle towards the centre, at this offset.
    val inset                              = (mode, kind) match {
      case (_, NodeKind.Channel)                                                                    => circle(math.hypot(middle.x, middle.y))
      case (Mode.Wide, NodeKind.Actor)                                                              => circle(22)
      case (Mode.Wide, NodeKind.Service | NodeKind.Aggregate | NodeKind.Command | NodeKind.Event)   => corner(9, 10)
      // A pill's sides are semicircles of radius 19.
      case (Mode.Wide, NodeKind.State)                                                              => corner(0, 19)
      case (Mode.Wide, NodeKind.External)                                                           => 10 * o / 19
      case (Mode.Wide, NodeKind.Job)                                                                => if (leaving) 10 * o / 19 else -8 * o / 19
      case (Mode.Wide, NodeKind.Store)                                                              => 0.0
      case (Mode.Narrow, _) if leaving                                                              => 0.0
      case (Mode.Narrow, NodeKind.Actor | NodeKind.State)                                           => circle(16)
      case (Mode.Narrow, NodeKind.Service | NodeKind.Aggregate | NodeKind.Command | NodeKind.Event) => corner(7, 9)
      case (Mode.Narrow, NodeKind.Store)                                                            => 5 - 5 * math.sqrt((1 - (o / 17) * (o / 17)).max(0))
      case (Mode.Narrow, NodeKind.External)                                                         => (o - 10).max(0) * 16 / 6
      case (Mode.Narrow, NodeKind.Job)                                                              => (offset - 10).max(0) * 16 / 6
    }
    val inward                             = if (leaving) -inset else inset
    mode match {
      case Mode.Wide   => Point(middle.x + inward, offset)
      case Mode.Narrow => Point(offset, middle.y + inward)
    }
  }

  // The plate behind a text centred on `x` with its baseline at `y`, as the page sizes it from the text's bounding box.
  private def plate(width: Double, x: Double, y: Double, size: Double): Box =
    Box(x - width / 2 - 4, y - size * Text.Ascent - 1, x + width / 2 + 4, y + size * Text.Descent + 1)

  // One plate behind a name and its caption, if it has one, at baseline `y`: centred on `x`, or starting there.
  private def plates(name: Box, caption: Option[String], x: Double, y: Double, size: Double, centred: Boolean): Box =
    caption.fold(name) { c =>
      val width = Text.mono(c, size, 0)
      name.union(plate(width, if (centred) x else x + width / 2, y, size))
    }
}

/**
  * Text widths in the embedded Geist fonts, measured in Chromium, so that the layout can size labels without a browser.
  */
object Text {

  // The height of the text's bounding box above and below its baseline, in ems, with a little room.
  val Ascent: Double  = 1.05
  val Descent: Double = 0.37

  // The width of a label in Geist, weight 500, in pixels at this font size.
  def sans(text: String, size: Double): Double = measure(text, size, 0)(c => SansAdvance.lift(c - 32).getOrElse(fallback(c)))

  // The width of a label in Geist Mono, in pixels at this font size, with this letter spacing in ems.
  def mono(text: String, size: Double, spacing: Double): Double = measure(text, size, spacing)(c => if (wide(c)) 1.0 else 0.6)

  // Summing advances ignores kerning, which only narrows Latin text, so the sum errs on the wide side.
  private def measure(text: String, size: Double, spacing: Double)(advance: Int => Double): Double =
    CodePoints.of(text).map(c => advance(c) + spacing).sum * size * 1.02 + 1

  private def fallback(c: Int): Double = if (wide(c)) 1.0 else 0.7

  // East Asian scripts and other characters that a fallback font draws about one em wide.
  private def wide(c: Int): Boolean = c >= 0x1100 && !(c >= 0x2000 && c < 0x2e80)

  // Advances of the printable ASCII characters, U+0020 to U+007E, in ems.
  private val SansAdvance: IndexedSeq[Double] = IndexedSeq(
    0.243, 0.228, 0.361, 0.515, 0.643, 0.810, 0.649, 0.186, 0.290, 0.290, 0.427, 0.562, 0.213, 0.418, 0.213, 0.494, 0.673, 0.406, 0.630, 0.625, 0.629,
    0.641, 0.604, 0.531, 0.624, 0.606, 0.302, 0.302, 0.546, 0.544, 0.546, 0.570, 0.925, 0.689, 0.688, 0.713, 0.701, 0.609, 0.595, 0.713, 0.716, 0.280,
    0.607, 0.656, 0.583, 0.890, 0.745, 0.751, 0.657, 0.745, 0.680, 0.654, 0.568, 0.694, 0.688, 0.968, 0.633, 0.594, 0.561, 0.361, 0.470, 0.361, 0.438,
    0.558, 0.258, 0.565, 0.608, 0.563, 0.608, 0.576, 0.412, 0.607, 0.591, 0.256, 0.284, 0.609, 0.282, 0.885, 0.591, 0.588, 0.608, 0.608, 0.394, 0.537,
    0.410, 0.586, 0.560, 0.829, 0.607, 0.553, 0.552, 0.395, 0.274, 0.395, 0.523
  )
}
