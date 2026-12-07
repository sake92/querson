package ba.sake.querson

/** Decoding raw query strings, as they come from a request URL */
class QueryStringDecodeSuite extends munit.FunSuite {

  private def decode(raw: String): Map[String, Seq[String]] = raw.parseQueryStringMap()

  test("pairs preserve repetition, empty names and values") {
    assertEquals(
      decode("&b=first&a=&b=second&missing&=empty-name&&equals=a=b&"),
      Map(
        "b" -> Seq("first", "second"),
        "a" -> Seq(""),
        "missing" -> Seq(""),
        "" -> Seq("empty-name"),
        "equals" -> Seq("a=b")
      )
    )
  }

  test("pairs are split before names and values are decoded, exactly once") {
    assertEquals(
      decode("a%26b=x%3Dy%26z&plus=one+two&plus=%2B&unicode=%C4%87&once=%252F&%253D=%2526"),
      Map(
        "a&b" -> Seq("x=y&z"),
        "plus" -> Seq("one two", "+"),
        "unicode" -> Seq("ć"),
        "once" -> Seq("%2F"),
        "%3D" -> Seq("%26")
      )
    )
  }

  test("empty input and separators have no params") {
    for raw <- Seq("", "&", "&&&") do assertEquals(decode(raw), Map.empty[String, Seq[String]])
    assertEquals(decode("="), Map("" -> Seq("")))
  }

  test("only & separates pairs, and a leading ? is part of the first name") {
    assertEquals(decode("a=1;b=2"), Map("a" -> Seq("1;b=2")))
    assertEquals(decode("?a=1"), Map("?a" -> Seq("1")))
  }

  test("names that decode the same are one param") {
    val bare = (1 to 900).map(i => s"k$i").mkString("&")
    val parsed = decode(s"$bare&a=1&%61=2")
    assertEquals(parsed.size, 901)
    assertEquals(parsed("k900"), Seq(""))
    assertEquals(parsed("a"), Seq("1", "2"))
  }

  test("text without escapes and non-ASCII chars are kept as they are") {
    assertEquals(decode("q=héllo wörld&e=%F0%9F%98%80"), Map("q" -> Seq("héllo wörld"), "e" -> Seq("😀")))
    assertEquals(decode("x=%00%0A"), Map("x" -> Seq("\u0000\n")))
    assertEquals(decode("x=%c4%87%C4%87"), Map("x" -> Seq("ćć")))
  }

  test("malformed percent escapes are rejected, without echoing the input") {
    val malformed = Seq("x=%", "x=%0", "x=%ZZ", "%GG=x", "x=%C4%", "x=%+1", "x=%-1", "x=% 1", "x=%٣٣", "x=%１１")
    for raw <- malformed do {
      val ex = intercept[InvalidQueryStringException](decode(raw))
      assert(ex.isInstanceOf[QuersonException])
      assert(ex.getMessage.startsWith("Invalid percent escape at index"), ex.getMessage)
    }
    val long = "x=" + "y" * 10000 + "%Z"
    val ex = intercept[InvalidQueryStringException](decode(long))
    assertEquals(ex.getMessage, "Invalid percent escape at index 10002 of query string")
  }

  test("ill-formed UTF-8 gets one U+FFFD per maximal ill-formed subsequence, as in the WHATWG Encoding standard") {
    val cases = Seq(
      "%FF" -> "�",
      "%C0" -> "�",
      "%C4" -> "�",
      "%80" -> "�",
      "%C0%AF" -> "��", // overlong `/`
      "%E0%80%AF" -> "���", // overlong `/`
      "%E0%98" -> "��",
      "%F0%80%80%AF" -> "����", // overlong `/`
      "%ED%A0%80" -> "���", // surrogate U+D800
      "%F4%90%80%80" -> "����", // above U+10FFFF
      "%F5%80" -> "��",
      "%E2%82" -> "�", // a valid but truncated prefix
      "%F0%9F%98" -> "�",
      "%F0%9F%98A" -> "�A",
      "%F0%9F%98%41" -> "�A",
      "%F0%9F%98é" -> "�é",
      "%C4a%87" -> "�a�",
      "%E2%82%E2%82%AC" -> "�€",
      "%EF%BF%BD" -> "�",
      "%EF%BF%BF" -> "\uFFFF",
      "%F0%9F%98%80" -> "😀",
      "%F4%8F%BF%BF" -> "\uDBFF\uDFFF",
      "é+%FF%2B%C4%87+%C4" -> "é �+ć �"
    )
    for (encoded, expected) <- cases do assertEquals(decode(s"x=$encoded")("x"), Seq(expected), encoded)
  }

  test("random text survives URLEncoder and full percent-encoding") {
    // valid Unicode only: URLEncoder writes a lone surrogate as `?`, or drops it on Scala.js
    val alphabet =
      "aZ09 +-._~*!'()%&=?#;/\u0000\u007F\u0080éß†€\uFEFF\uFFFD\uFFFF".map(_.toString) ++ Seq("😀", "\uDBFF\uDFFF")
    val random = new scala.util.Random(42)
    for _ <- 1 to 5000 do {
      val text = Seq.fill(random.nextInt(12))(alphabet(random.nextInt(alphabet.size))).mkString
      val urlEncoded = java.net.URLEncoder.encode(text, "UTF-8")
      val fullyEncoded = text.getBytes("UTF-8").map(b => f"%%${b & 0xff}%02x").mkString
      assertEquals(decode(s"$urlEncoded=$fullyEncoded"), Map(text -> Seq(text)), text)
    }
  }

  test("at most maxParams pairs are accepted, repeated names included and empty pairs not") {
    val thousand = Seq.fill(1000)("a=1").mkString("&")
    assertEquals(decode(thousand + "&&")("a").size, 1000)
    val ex = intercept[InvalidQueryStringException](decode(thousand + "&a=1"))
    assertEquals(ex.getMessage, "Query string has more than 1000 params")
    intercept[InvalidQueryStringException]((1 to 1001).map(i => s"k$i").mkString("&").parseQueryString[QuerySeq]())
    assertEquals("a=1&b=2".parseQueryStringMap(maxParams = 2).size, 2)
    assertEquals("a=x&a=y".parseQueryString[QuerySeq](maxParams = 2), QuerySeq(Seq("x", "y")))
    intercept[InvalidQueryStringException]("a=x&a=y".parseQueryString[QuerySeq](maxParams = 1))
    intercept[InvalidQueryStringException]("a=1&b=2".parseQueryStringMap(maxParams = 1))
    assertEquals("".parseQueryStringMap(maxParams = 0), Map.empty[String, Seq[String]])
    intercept[IllegalArgumentException]("".parseQueryStringMap(maxParams = -1))
  }

  test("a large query is decoded in one pass") {
    // with a `=`-search that isn't bounded by the pair, this would scan ~10^10 chars
    val manyBare = Seq.fill(100000)("k").mkString("&") + "&last=1"
    val parsed = manyBare.parseQueryStringMap(maxParams = 200000)
    assertEquals(parsed("k").size, 100000)
    assertEquals(parsed("last"), Seq("1"))
    val longValue = "x=" + "%41" * 100000
    assertEquals(decode(longValue)("x").head, "A" * 100000)
  }

  test("a raw query string parses into a type") {
    assertEquals(
      "search=caf%C3%A9+au+lait&p.number=2&p%5Bsize%5D=50".parseQueryString[QueryNested](),
      QueryNested("café au lait", Page(2, 50))
    )
    assertEquals("a[]=x&a[]=y+z".parseQueryString[QuerySeq](), QuerySeq(Seq("x", "y z")))
    intercept[ParsingException]("p.number=x".parseQueryString[QueryNested]())
    intercept[InvalidQueryStringException]("search=%".parseQueryString[QueryNested]())
  }
}
