package ba.sake.querson

/** Encoding to a raw query string, and back */
class QueryStringEncodeSuite extends munit.FunSuite {

  private def encode(text: String): String = QueryStringEncoder.encode(Map("x" -> Seq(text))).stripPrefix("x=")

  test("ASCII letters, digits and *-._ are kept, a space is +, and the rest is %XX with uppercase hex") {
    val ascii = (0 until 0x80).map(_.toChar).mkString
    val expected = (0 until 0x80).map { c =>
      if c.toChar.isLetterOrDigit || "*-._".contains(c.toChar) then c.toChar.toString
      else if c == ' ' then "+"
      else f"%%$c%02X"
    }.mkString
    assertEquals(encode(ascii), expected)
    assertEquals(encode("a b+c&d=e%f/g?h#i~j!k'l(m)n"), "a+b%2Bc%26d%3De%25f%2Fg%3Fh%23i%7Ej%21k%27l%28m%29n")
  }

  test("non-ASCII text is written as UTF-8, at every length boundary") {
    val cases = Seq(
      "\u0080" -> "%C2%80",
      "ć" -> "%C4%87",
      "߿" -> "%DF%BF",
      "ࠀ" -> "%E0%A0%80",
      "€" -> "%E2%82%AC",
      "￿" -> "%EF%BF%BF",
      "𐀀" -> "%F0%90%80%80",
      "😀" -> "%F0%9F%98%80",
      "􏿿" -> "%F4%8F%BF%BF"
    )
    for (text, expected) <- cases do assertEquals(encode(text), expected, text)
  }

  test("a lone surrogate is written as U+FFFD, the same on every platform") {
    val cases = Seq(
      "\uD800" -> "%EF%BF%BD",
      "\uDFFF" -> "%EF%BF%BD",
      "a\uDC00\uD800b" -> "a%EF%BF%BD%EF%BF%BDb",
      "\uD83D😀" -> "%EF%BF%BD%F0%9F%98%80",
      "😀\uDE00" -> "%F0%9F%98%80%EF%BF%BD"
    )
    for (text, expected) <- cases do assertEquals(encode(text), expected, text)
    assertEquals(s"x=${encode("a\uD800")}".parseQueryStringMap(), Map("x" -> Seq("a�")))
  }

  test("valid text is encoded like URLEncoder, which follows the same rules") {
    val random = new scala.util.Random(7)
    for _ <- 1 to 5000 do {
      val text = randomText(random)
      assertEquals(encode(text), java.net.URLEncoder.encode(text, "UTF-8"), text)
    }
  }

  test("random params survive encoding and decoding") {
    val random = new scala.util.Random(42)
    for _ <- 1 to 2000 do {
      val params = Seq
        .fill(random.nextInt(5))(randomText(random) -> Seq.fill(1 + random.nextInt(3))(randomText(random)))
        .toMap
      assertEquals(QueryStringEncoder.encode(params).parseQueryStringMap(), params, params)
    }
  }

  private type Values = (text: String, tags: Seq[String], page: Page, note: Option[String])

  test("random values survive toQueryString and parseQueryString, in every write mode") {
    val configs = for {
      seq <- Seq(WriteOptions.default.withSeqWriteMode(SeqWriteMode.Brackets), WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets), WriteOptions.default.withSeqWriteMode(SeqWriteMode.EmptyBrackets))
      config <- Seq(seq.withObjWriteMode(ObjWriteMode.Dots), seq.withObjWriteMode(ObjWriteMode.Brackets))
    } yield config
    val random = new scala.util.Random(1)
    for _ <- 1 to 1000; config <- configs do {
      val value: Values = (
        text = randomText(random),
        // a single empty value reads as an empty Seq, as `None` does for `Option`
        tags = Seq.fill(random.nextInt(4))(randomText(random)) match
          case Seq("") => Seq.empty
          case tags    => tags,
        page = Page(random.nextInt(), random.nextInt(100)),
        note = Option.when(random.nextBoolean())("note " + randomText(random))
      )
      assertEquals(value.toQueryString(config).parseQueryString[Values](), value, value)
    }
  }

  test("an empty map is an empty query string, and empty names and values are kept") {
    assertEquals(QueryStringEncoder.encode(Map.empty), "")
    assertEquals(QueryStringEncoder.encode(Map("" -> Seq("", "a"), "b" -> Seq(""))), "=&=a&b=")
  }

  // valid Unicode only, with every UTF-8 length and the chars the encoding treats specially
  private val alphabet =
    "aZ09 +*-._~!'()%&=?#;/[]\u0000\u007F\u0080éß߿ࠀ†€﻿�￿".map(_.toString) ++
      Seq("😀", "𐀀", "􏿿")

  private def randomText(random: scala.util.Random): String =
    Seq.fill(random.nextInt(10))(alphabet(random.nextInt(alphabet.size))).mkString
}
