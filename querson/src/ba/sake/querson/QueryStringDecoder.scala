package ba.sake.querson

import java.nio.charset.StandardCharsets.UTF_8

/** Decodes a raw query string as `application/x-www-form-urlencoded`, like the WHATWG URL standard: pairs are split on
  * `&`, then on the first `=`, and only then are names and values decoded. `+` is a space, `%XX` (exactly two ASCII hex
  * digits) is a byte, and each run of escaped bytes is read as UTF-8 with malformed sequences replaced by U+FFFD.
  *
  * Work is linear in the input: every char is scanned a bounded number of times, and at most `maxParams` pairs are
  * kept, which also bounds the cost of crafted colliding keys in the result map. It is the same on every platform: it
  * doesn't use `URLDecoder`, which accepts `%+1` on the JVM and throws on malformed UTF-8 on Scala Native.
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
        if count > maxParams then
          throw InvalidQueryStringException(s"Query string has more than $maxParams params")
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
      // Non-ASCII escaped bytes wait here until their run ends. An ASCII byte is never part of a multi-byte UTF-8
      // sequence, so writing it straight away decodes the same as decoding the whole run at once.
      var bytes = Array.emptyByteArray
      var pending = 0
      while i < end do {
        val c = raw.charAt(i)
        if c == '%' then {
          if end - i < 3 then malformed(i)
          val hi = hexDigit(raw.charAt(i + 1))
          val lo = hexDigit(raw.charAt(i + 2))
          if hi < 0 || lo < 0 then malformed(i)
          val byte = (hi << 4) | lo
          if byte < 0x80 then {
            if pending > 0 then {
              out.append(new String(bytes, 0, pending, UTF_8))
              pending = 0
            }
            out.append(byte.toChar)
          } else {
            // every escape takes 3 chars, so no run from here on can hold more bytes than this
            if bytes.length == 0 then bytes = new Array[Byte]((end - i) / 3)
            bytes(pending) = byte.toByte
            pending += 1
          }
          i += 3
        } else {
          if pending > 0 then {
            out.append(new String(bytes, 0, pending, UTF_8))
            pending = 0
          }
          out.append(if c == '+' then ' ' else c)
          i += 1
        }
      }
      if pending > 0 then out.append(new String(bytes, 0, pending, UTF_8))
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
