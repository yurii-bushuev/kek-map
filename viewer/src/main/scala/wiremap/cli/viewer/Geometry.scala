package wiremap.cli.viewer

/**
  * A point of the drawing, in the page's SVG units.
  */
final case class Point(x: Double, y: Double) {

  def +(other: Point): Point = Point(x + other.x, y + other.y)
}

/**
  * An axis-aligned rectangle of the drawing.
  */
final case class Box(left: Double, top: Double, right: Double, bottom: Double) {

  def width: Double = right - left

  def height: Double = bottom - top

  def shift(by: Point): Box = Box(left + by.x, top + by.y, right + by.x, bottom + by.y)

  def union(other: Box): Box = Box(left.min(other.left), top.min(other.top), right.max(other.right), bottom.max(other.bottom))

  def grow(by: Double): Box = Box(left - by, top - by, right + by, bottom + by)

  def contains(p: Point, pad: Double): Boolean = p.x > left - pad && p.x < right + pad && p.y > top - pad && p.y < bottom + pad

  def overlaps(other: Box, pad: Double): Boolean =
    left - pad < other.right && other.left - pad < right && top - pad < other.bottom && other.top - pad < bottom

  def inside(other: Box): Boolean = left >= other.left && right <= other.right && top >= other.top && bottom <= other.bottom
}

object Box {

  def around(p: Point): Box = Box(p.x, p.y, p.x, p.y)
}

/**
  * A piece of an edge's path: a straight line or a cubic Bézier curve.
  */
enum Segment {
  case Line(from: Point, to: Point)
  case Curve(from: Point, c1: Point, c2: Point, to: Point)

  def start: Point = this match {
    case Line(from, _)        => from
    case Curve(from, _, _, _) => from
  }

  def end: Point = this match {
    case Line(_, to)        => to
    case Curve(_, _, _, to) => to
  }

  def shift(by: Point): Segment = this match {
    case Line(from, to)          => Line(from + by, to + by)
    case Curve(from, c1, c2, to) => Curve(from + by, c1 + by, c2 + by, to + by)
  }

  def reverse: Segment = this match {
    case Line(from, to)          => Line(to, from)
    case Curve(from, c1, c2, to) => Curve(to, c2, c1, from)
  }

  // Points along the segment, both ends included, at most `step` apart for a line.
  def sample(step: Double): List[Point] = this match {
    case Line(a, b)          =>
      val n = (math.hypot(b.x - a.x, b.y - a.y) / step).ceil.toInt.max(1)
      (0 to n).toList.map(i => Point(a.x + (b.x - a.x) * i / n, a.y + (b.y - a.y) * i / n))
    case Curve(a, c1, c2, b) =>
      // The control polygon is at least as long as the curve.
      val hull = math.hypot(c1.x - a.x, c1.y - a.y) + math.hypot(c2.x - c1.x, c2.y - c1.y) + math.hypot(b.x - c2.x, b.y - c2.y)
      val n    = (hull / step).ceil.toInt.max(8)
      (0 to n).toList.map { i =>
        val t = i.toDouble / n
        val u = 1 - t
        Point(
          u * u * u * a.x + 3 * u * u * t * c1.x + 3 * u * t * t * c2.x + t * t * t * b.x,
          u * u * u * a.y + 3 * u * u * t * c1.y + 3 * u * t * t * c2.y + t * t * t * b.y
        )
      }
  }
}
