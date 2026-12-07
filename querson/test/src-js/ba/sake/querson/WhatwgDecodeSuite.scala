package ba.sake.querson

import scala.scalajs.js

/** Compares the decoder with Node's `URLSearchParams`, the WHATWG URL standard's `application/x-www-form-urlencoded`
  * parser, which browsers check with web-platform-tests. They differ on purpose in one way: a `%` without two hex digits
  * after it is kept as text by the standard, but rejected here.
  */
class WhatwgDecodeSuite extends munit.FunSuite {

  private def whatwg(raw: String): Map[String, Seq[String]] = {
    // the constructor drops a leading `?`, the parser doesn't; a leading `&` adds no pair and keeps the `?`
    val params = js.Dynamic.newInstance(js.Dynamic.global.URLSearchParams)("&" + raw)
    val pairs = js.Array.from(params.asInstanceOf[js.Iterable[js.Array[String]]])
    pairs.toSeq.groupMap(_(0))(_(1))
  }

  /** The standard parses the UTF-8 bytes of the input, so escaping non-ASCII chars as their UTF-8 bytes doesn't change
    * the result. Node needs it: in a part with an escaped byte that isn't valid UTF-8, it keeps only the low byte of
    * each non-ASCII char (`"†%87"` gives `" �"`, not `"†�"`).
    */
  private def utf8Escaped(raw: String): String = {
    val out = new StringBuilder
    var i = 0
    while i < raw.length do {
      val cp = raw.codePointAt(i)
      val char = new String(Character.toChars(cp))
      if cp < 0x80 then out.append(char)
      else char.getBytes("UTF-8").foreach(b => out.append(f"%%${b & 0xff}%02X"))
      i += char.length
    }
    out.toString
  }

  private def hasMalformedEscape(raw: String): Boolean =
    raw.indices.exists { i =>
      raw(i) == '%' && !(i + 2 < raw.length && isHex(raw(i + 1)) && isHex(raw(i + 2)))
    }

  private def isHex(c: Char): Boolean = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')

  private def assertSameAsWhatwg(raw: String): Unit =
    if hasMalformedEscape(raw) then intercept[InvalidQueryStringException](raw.parseQueryStringMap(maxParams = 10000))
    else assertEquals(raw.parseQueryStringMap(maxParams = 10000), whatwg(utf8Escaped(raw)), raw)

  // the inputs of web-platform-tests url/urlencoded-parser.any.js
  private val wptInputs = Seq(
    "test", "﻿test=﻿", "%EF%BB%BFtest=%EF%BB%BF", "%EF%BF%BF=%EF%BF%BF", "%FE%FF", "%FF%FE", "†&†=x", "%C2",
    "%C2x", "_charset_=windows-1252&test=%C2x", "", "a", "a=b", "a=", "=b", "&", "&a", "a&", "a&a", "a&b&c", "a=b&c=d",
    "a=b&c=d&", "&&&a=b&&&&c=d&", "a=a&a=b&a=c", "a==a", "a=a+b+c+d", "%=a", "%a=a", "%a_=a", "%61=a", "%61+%4d%4D=",
    "id=0&value=%", "b=%2sf%2a", "b=%2%2af%2a", "b=%%2a"
  )

  test("web-platform-tests inputs decode like the WHATWG parser") {
    wptInputs.foreach(assertSameAsWhatwg)
    wptInputs.filterNot(hasMalformedEscape).foreach(raw => assertEquals(raw.parseQueryStringMap(), whatwg(raw), raw))
  }

  test("web-platform-tests inputs with malformed escapes are rejected") {
    val rejected = wptInputs.filter(hasMalformedEscape)
    assertEquals(rejected, Seq("%=a", "%a=a", "%a_=a", "id=0&value=%", "b=%2sf%2a", "b=%2%2af%2a", "b=%%2a"))
  }

  test("random query strings decode like the WHATWG parser") {
    // no lone surrogates: the standard replaces them in the input before parsing, while they are kept here
    val pieces = Seq("a", "b", "é", "†", "😀", "﻿", " ", "+", "=", "&", "%", "%2", "%G1", "%20", "%2B", "%2b", "%3D",
      "%26", "%25", "%41", "%c4%87", "%C4", "%87", "%E0", "%A0", "%ED", "%F0", "%9F", "%98", "%80", "%FF", "%C0", "%BF",
      "%EF", "%BD", "%F4", "%90", "%00", "?", ";", "#")
    val random = new scala.util.Random(42)
    for _ <- 1 to 20000 do assertSameAsWhatwg(Seq.fill(random.nextInt(12))(pieces(random.nextInt(pieces.size))).mkString)
  }
}
