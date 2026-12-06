package wiremap.cli.viewer

/**
  * The JSON the page reads, written so that it can sit inside a `<script>` element.
  */
private[viewer] enum Json {
  case Str(value: String)
  case Num(value: Double)
  case Bool(value: Boolean)
  case Arr(items: List[Json])
  case Obj(fields: List[(String, Json)])
  case Null

  def render: String = {
    val out = new StringBuilder
    write(this, out)
    out.toString
  }

  private def write(json: Json, out: StringBuilder): Unit = json match {
    case Str(s)      => string(s, out)
    case Num(d)      => out.append(Json.number(d))
    case Bool(b)     => out.append(b)
    case Null        => out.append("null")
    case Arr(items)  =>
      out.append('[')
      items.zipWithIndex.foreach { (item, i) =>
        if (i > 0) out.append(',')
        write(item, out)
      }
      out.append(']')
    case Obj(fields) =>
      out.append('{')
      fields.zipWithIndex.foreach { case ((key, value), i) =>
        if (i > 0) out.append(',')
        string(key, out)
        out.append(':')
        write(value, out)
      }
      out.append('}')
  }

  // `<` is escaped so that no text, such as a snippet containing `</script>`, can close the page's script element. U+2028 and U+2029 are
  // escaped because older JavaScript engines don't accept them in string literals.
  private def string(s: String, out: StringBuilder): Unit = {
    out.append('"')
    s.foreach {
      case '"'                                              => out.append("\\\"")
      case '\\'                                             => out.append("\\\\")
      case '\n'                                             => out.append("\\n")
      case '\r'                                             => out.append("\\r")
      case '\t'                                             => out.append("\\t")
      case c if c < ' ' || c == '<' || c == '>' || c == '&' => out.append(f"\\u${c.toInt}%04x")
      case c if c.toInt == 0x2028 || c.toInt == 0x2029      => out.append(f"\\u${c.toInt}%04x")
      case c                                                => out.append(c)
    }
    out.append('"')
  }
}

private[viewer] object Json {

  def str(s: String): Json = Str(s)

  def arr(items: Iterable[Json]): Json = Arr(items.toList)

  def obj(fields: (String, Json)*): Json = Obj(fields.toList)

  // One decimal is finer than a pixel, and keeps the page small and the same on every platform.
  def number(d: Double): String =
    if (d.isNaN || d.isInfinite) "0"
    else {
      val text = BigDecimal(d).setScale(1, BigDecimal.RoundingMode.HALF_UP).bigDecimal.stripTrailingZeros.toPlainString
      if (text == "-0") "0" else text
    }
}
