package ba.sake.querson

/** Decodes a raw query string as `application/x-www-form-urlencoded`, like the WHATWG URL standard: pairs are split on
  * `&`, then on the first `=`, and only then are names and values decoded. `+` is a space, `%XX` (exactly two ASCII hex
  * digits) is a byte, and escaped bytes are read as UTF-8 by the WHATWG Encoding standard's decoder, which writes one
  * U+FFFD for each maximal ill-formed subsequence and never yields an overlong form or a surrogate.
  *
  * Work is linear in the input: every char is scanned a bounded number of times, and at most `maxParams` pairs are
  * kept, which also bounds the cost of crafted colliding keys in the result map. It is the same on every platform: it
  * uses neither `URLDecoder`, which accepts `%+1` on the JVM and throws on malformed UTF-8 on Scala Native, nor the
  * platform's UTF-8 charset, which writes a different number of U+FFFD on the JVM and Scala.js.
  */
private[querson] object QueryStringDecoder {

  def decode(raw: String, maxParams: Int): Map[String, Seq[String]] = {
    var result = Map.empty[String, Seq[String]]
    var count = 0
    var start = 0
    val length = raw.length
    while start < length do {
      var end = raw.indexOf('&', start)
      if end < 0 then end = length
      if end > start then {
        count += 1
        if count > maxParams then throw InvalidQueryStringException(s"Query string has more than $maxParams params")
        // bounded by `end`: an unbounded indexOf('=') would rescan the rest of the input for every pair without `=`
        var split = start
        while split < end && raw.charAt(split) != '=' do split += 1
        val name = component(raw, start, split)
        val value = if split == end then "" else component(raw, split + 1, end)
        result = result.get(name) match {
          case Some(values) => result.updated(name, values.appended(value))
          case None         => result.updated(name, Vector(value))
        }
      }
      start = end + 1
    }
    result
  }

  /** Decodes `raw` from `start` until `end`; a part without `%` or `+` is returned without copying chars twice */
  private def component(raw: String, start: Int, end: Int): String = {
    var i = start
    while i < end && { val c = raw.charAt(i); c != '%' && c != '+' } do i += 1
    if i == end then raw.substring(start, end)
    else {
      val out = new java.lang.StringBuilder(end - start)
      out.append(raw, start, i)
      // The WHATWG UTF-8 decoder: `needed` continuation bytes are still expected, `seen` of them have been read, and
      // the next one must be within [lower, upper]. Anything else ends the sequence with U+FFFD and is read again.
      var codePoint = 0
      var needed = 0
      var seen = 0
      var lower = 0x80
      var upper = 0xbf
      while i < end do {
        val c = raw.charAt(i)
        if c == '%' then {
          if end - i < 3 then malformed(i)
          val hi = hexDigit(raw.charAt(i + 1))
          val lo = hexDigit(raw.charAt(i + 2))
          if hi < 0 || lo < 0 then malformed(i)
          val byte = (hi << 4) | lo
          if needed == 0 then {
            i += 3
            if byte < 0x80 then out.append(byte.toChar)
            else if byte >= 0xc2 && byte <= 0xdf then {
              needed = 1
              codePoint = byte & 0x1f
            } else if byte >= 0xe0 && byte <= 0xef then {
              if byte == 0xe0 then lower = 0xa0 // no overlong forms
              else if byte == 0xed then upper = 0x9f // no surrogates
              needed = 2
              codePoint = byte & 0xf
            } else if byte >= 0xf0 && byte <= 0xf4 then {
              if byte == 0xf0 then lower = 0x90 // no overlong forms
              else if byte == 0xf4 then upper = 0x8f // nothing above U+10FFFF
              needed = 3
              codePoint = byte & 0x7
            } else out.append('\uFFFD')
          } else if byte >= lower && byte <= upper then {
            i += 3
            lower = 0x80
            upper = 0xbf
            codePoint = (codePoint << 6) | (byte & 0x3f)
            seen += 1
            if seen == needed then {
              out.appendCodePoint(codePoint)
              needed = 0
              seen = 0
            }
          } else {
            out.append('\uFFFD')
            needed = 0
            seen = 0
            lower = 0x80
            upper = 0xbf
          }
        } else if needed > 0 then {
          out.append('\uFFFD')
          needed = 0
          seen = 0
          lower = 0x80
          upper = 0xbf
        } else {
          out.append(if c == '+' then ' ' else c)
          i += 1
        }
      }
      if needed > 0 then out.append('\uFFFD')
      out.toString
    }
  }

  private def hexDigit(c: Char): Int =
    if c >= '0' && c <= '9' then c - '0'
    else if c >= 'a' && c <= 'f' then c - 'a' + 10
    else if c >= 'A' && c <= 'F' then c - 'A' + 10
    else -1

  // the input is not echoed: it can be long, and it is attacker controlled
  private def malformed(index: Int): Nothing =
    throw InvalidQueryStringException(s"Invalid percent escape at index $index of query string")
}
