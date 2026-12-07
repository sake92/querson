package ba.sake.querson

/** Close matches for a mistyped name, like an enum case. The same rules as Tupson's. */
private[querson] object Suggestions {

  /** "did you mean "Red"?", for an unknown name; null without a suggestion */
  def didYouMean(got: String, names: Array[String]): String | Null = {
    val close = suggestions(got, names)
    if close.isEmpty then null else s"did you mean ${close.map(QueryStringRW.quoted).mkString(" or ")}?"
  }

  /** The names `got` was most likely meant to be, at most three, comparing without case: the one equal to it, else
    * those starting with it, else the closest within two edits. Only close ones: errors already list the valid names.
    */
  def suggestions(got: String, names: Array[String]): Seq[String] = {
    val lower = got.toLowerCase
    val same = names.filter(_.equalsIgnoreCase(got))
    if same.nonEmpty then same.toSeq.take(3)
    else {
      val prefixed = if lower.isEmpty then Array.empty[String] else names.filter(_.toLowerCase.startsWith(lower))
      if prefixed.nonEmpty then prefixed.toSeq.sortBy(_.length).take(3)
      else if got.length > 64 then Nil
      else {
        // Two edits turn any three-letter word into most others: short words get one.
        val allowed = if got.length < 6 then 1 else 2
        val close = names.map(name => name -> editDistance(lower, name.toLowerCase)).filter(_._2 <= allowed)
        if close.isEmpty then Nil
        else {
          val best = close.minBy(_._2)._2
          close.filter(_._2 == best).map(_._1).toSeq.take(3)
        }
      }
    }
  }

  /** Levenshtein distance, or 3 when the lengths differ by more than two */
  private def editDistance(a: String, b: String): Int =
    if math.abs(a.length - b.length) > 2 then 3
    else {
      var previous = Array.tabulate(b.length + 1)(identity)
      for i <- 1 to a.length do {
        val current = new Array[Int](b.length + 1)
        current(0) = i
        for j <- 1 to b.length do
          current(j) =
            if a.charAt(i - 1) == b.charAt(j - 1) then previous(j - 1)
            else 1 + math.min(previous(j - 1), math.min(previous(j), current(j - 1)))
        previous = current
      }
      previous(b.length)
    }
}
