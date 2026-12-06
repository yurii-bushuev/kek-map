package wiremap.model

/**
  * The code points of a string and their order, which Scala.js lacks in `String` and `java.util.Arrays`.
  */
object CodePoints {

  def of(text: String): Array[Int] = {
    val points = new Array[Int](Character.codePointCount(text, 0, text.length))
    var index  = 0
    var count  = 0
    while (index < text.length) {
      val c = text.charAt(index)
      if (Character.isHighSurrogate(c) && index + 1 < text.length && Character.isLowSurrogate(text.charAt(index + 1))) {
        points(count) = Character.toCodePoint(c, text.charAt(index + 1))
        index += 2
      } else {
        points(count) = c
        index += 1
      }
      count += 1
    }
    points
  }

  // Element by element as signed ints, then by length, as `java.util.Arrays.compare` orders them.
  def compare(a: Array[Int], b: Array[Int]): Int = {
    val shared = math.min(a.length, b.length)
    var index  = 0
    var result = 0
    while (result == 0 && index < shared) {
      result = Integer.compare(a(index), b(index))
      index += 1
    }
    if (result != 0) result else Integer.compare(a.length, b.length)
  }
}
