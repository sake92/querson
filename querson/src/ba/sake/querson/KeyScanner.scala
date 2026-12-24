package ba.sake.querson

/** Splits a key like `a[b].c[0][]` into segments `a`, `b`, `c`, `0`, ``. Grammar: `name ( "[" name? "]" | "." name )*`
  * where a name is one or more characters other than `[`, `]`, `.` and whitespace. A key has at most
  * `KeyScanner.MaxSegments` segments, so a deeply nested key can't exhaust the stack of a recursive type's parser.
  */
private[querson] final class KeyScanner(key: String) {
  private var pos = 0
  private var segments = 0

  def hasNext: Boolean = pos < key.length

  def next(): String = {
    segments += 1
    if segments > KeyScanner.MaxSegments then fail(s"more than ${KeyScanner.MaxSegments} segments")
    if pos == 0 then readName(required = true)
    else
      key.charAt(pos) match
        case '.' =>
          pos += 1
          readName(required = true)
        case '[' =>
          pos += 1
          val name = readName(required = false)
          if pos >= key.length || key.charAt(pos) != ']' then fail("expected ']'")
          pos += 1
          name
        case _ => fail("expected '[' or '.'")
  }

  private def readName(required: Boolean): String = {
    val start = pos
    while pos < key.length && KeyScanner.isNameChar(key.charAt(pos)) do pos += 1
    if required && pos == start then fail("expected a name")
    key.substring(start, pos)
  }

  private def fail(msg: String): Nothing =
    throw QuersonException(s"Invalid key ${QueryStringRW.quoted(key)} at position $pos: $msg")
}

private[querson] object KeyScanner {

  val MaxSegments = 32

  def isNameChar(c: Char): Boolean = c != '[' && c != ']' && c != '.' && !c.isWhitespace

  val NotAnIndex = Long.MinValue

  /** Index of a segment as `toIntOption` reads it, with a blank segment (`a[]`) meaning 0, or `NotAnIndex` for a name.
    * Checks the first character first, so names don't pay for a failed int parse.
    */
  def index(segment: String): Long =
    if segment.isEmpty then 0
    else {
      val c = segment.charAt(0)
      if (c >= '0' && c <= '9') || c == '+' || c == '-' then segment.toIntOption.fold(NotAnIndex)(_.toLong)
      else NotAnIndex
    }

  /** Whether `name` is one segment that reads back as the same name, not as an index */
  def isFieldName(name: String): Boolean =
    name.nonEmpty && name.forall(isNameChar) && index(name) == NotAnIndex

  /** All segments of a key at once */
  def segments(key: String): Seq[String] = {
    val scanner = KeyScanner(key)
    val parts = Seq.newBuilder[String]
    parts += scanner.next()
    while scanner.hasNext do parts += scanner.next()
    parts.result()
  }
}
