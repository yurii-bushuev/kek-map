package wiremap.model
package validator

/**
  * The rule a name MUST meet, as the problem it makes when it doesn't.
  */
private[model] object Names {

  // A name is one UpperCamelCase token that spells the id: only its capitals and the id's separators differ.
  def problem(id: NodeId, name: String): Option[String] = {
    val points = CodePoints.of(name)
    if (!points.headOption.exists(Character.isUpperCase) || !points.forall(Character.isLetterOrDigit))
      Some(s"the name `$name` is not UpperCamelCase: an uppercase letter, then letters and digits")
    else {
      // Compared code point by code point, so that a capital that only folds to the id's letter, such as `K` (the Kelvin sign) for `k`,
      // doesn't spell it.
      val spelled = CodePoints.of(id.value.filterNot(c => c == '-' || c == '_' || c == '.'))
      val same    = (n: Int, i: Int) => n == i || n == Character.toUpperCase(i) || n == Character.toLowerCase(i)
      if (points.length == spelled.length && points.zip(spelled).forall(same(_, _))) None
      else Some(s"the name `$name` does not spell `${id.value}`: with case ignored, it must equal the id without its `-`, `_` and `.`")
    }
  }
}
