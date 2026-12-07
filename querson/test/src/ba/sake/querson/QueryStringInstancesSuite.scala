package ba.sake.querson

import java.time.*

case class QueryNumbers(f: Float, s: Short, b: Byte, bi: BigInt, bd: BigDecimal) derives QueryStringRW

case class QueryTimes(
    time: LocalTime,
    odt: OffsetDateTime,
    offset: ZoneOffset,
    ym: YearMonth,
    year: Year,
    day: DayOfWeek,
    month: Month
) derives QueryStringRW

case class QueryCollections(list: List[Int], vector: Vector[String]) derives QueryStringRW

class QueryStringInstancesSuite extends munit.FunSuite {

  private def roundTrip[T: QueryStringRW](value: T, expected: String)(using munit.Location): Unit = {
    val written = value.toQueryString()
    assertEquals(written, expected)
    assertEquals(written.parseQueryString[T](), value)
  }

  test("numbers round-trip") {
    roundTrip(
      QueryNumbers(1.5f, -3, 127, BigInt("123456789012345678901234567890"), BigDecimal("-0.000123456789012345678901")),
      "f=1.5&s=-3&b=127&bi=123456789012345678901234567890&bd=-0.000123456789012345678901"
    )
  }

  test("numbers out of range are invalid") {
    val ex = intercept[ParsingException] {
      "f=x&s=40000&b=128&bi=1.5&bd=1e".parseQueryString[QueryNumbers]()
    }
    assertEquals(
      ex.errors,
      Seq(
        ParseError("f", "expected Float, got \"x\"", Some("x")),
        ParseError("s", "expected Short, got \"40000\"", Some("40000")),
        ParseError("b", "expected Byte, got \"128\"", Some("128")),
        ParseError("bi", "expected BigInt, got \"1.5\"", Some("1.5")),
        ParseError("bd", "expected BigDecimal, got \"1e\"", Some("1e"))
      )
    )
  }

  test("big numbers longer than 1000 characters are invalid") {
    val ok = "1" * 1000
    assertEquals(Map("bi" -> Seq(ok)).parseQueryString[(bi: BigInt)]().bi, BigInt(ok))
    val tooLong = "1" * 1001
    val ex = intercept[ParsingException] {
      Map("f" -> Seq("1"), "s" -> Seq("1"), "b" -> Seq("1"), "bi" -> Seq(tooLong), "bd" -> Seq(tooLong))
        .parseQueryString[QueryNumbers]()
    }
    assertEquals(ex.errors.map(_.path), Seq("bi", "bd"))
  }

  test("java.time types round-trip") {
    roundTrip(
      QueryTimes(
        LocalTime.of(10, 15, 30),
        OffsetDateTime.of(2024, 1, 31, 10, 15, 30, 0, ZoneOffset.ofHours(1)),
        ZoneOffset.ofHoursMinutes(-5, -30),
        YearMonth.of(2024, 2),
        Year.of(2024),
        DayOfWeek.MONDAY,
        Month.DECEMBER
      ),
      "time=10%3A15%3A30&odt=2024-01-31T10%3A15%3A30%2B01%3A00&offset=-05%3A30&ym=2024-02&year=2024&day=MONDAY&month=DECEMBER"
    )
  }

  test("invalid java.time values report the expected format") {
    val ex = intercept[ParsingException] {
      "time=25:00&odt=2024-01-31T10:15:30&offset=CET&ym=2024-13&year=24x&day=monday&month=Dec"
        .parseQueryString[QueryTimes]()
    }
    assertEquals(
      ex.errors,
      Seq(
        ParseError("time", "expected LocalTime like '10:15:30', got \"25:00\"", Some("25:00")),
        ParseError(
          "odt",
          "expected OffsetDateTime like '2024-01-31T10:15:30+01:00', got \"2024-01-31T10:15:30\"",
          Some("2024-01-31T10:15:30")
        ),
        ParseError("offset", "expected ZoneOffset like '+01:00', got \"CET\"", Some("CET")),
        ParseError("ym", "expected YearMonth like '2024-01', got \"2024-13\"", Some("2024-13")),
        ParseError("year", "expected Year like '2024', got \"24x\"", Some("24x")),
        ParseError(
          "day",
          """expected one of "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", … (2 more), got "monday" """ +
            """(did you mean "MONDAY"?)""",
          Some("monday")
        ),
        ParseError(
          "month",
          """expected one of "JANUARY", "FEBRUARY", "MARCH", "APRIL", "MAY", … (7 more), got "Dec" """ +
            """(did you mean "DECEMBER"?)""",
          Some("Dec")
        )
      )
    )
  }

  test("List and Vector round-trip, and default to empty") {
    roundTrip(
      QueryCollections(List(1, 2, 3), Vector("a", "b")),
      "list%5B0%5D=1&list%5B1%5D=2&list%5B2%5D=3&vector%5B0%5D=a&vector%5B1%5D=b"
    )
    assertEquals("".parseQueryString[QueryCollections](), QueryCollections(Nil, Vector.empty))
  }

  test("List reports errors at item paths") {
    val ex = intercept[ParsingException] {
      "list=1&list=x&vector=a".parseQueryString[QueryCollections]()
    }
    assertEquals(ex.errors, Seq(ParseError("list[1]", "expected Int, got \"x\"", Some("x"))))
  }
}
