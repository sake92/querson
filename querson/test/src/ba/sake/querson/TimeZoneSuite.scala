package ba.sake.querson

import java.time.*

class TimeZoneSuite extends munit.FunSuite {

  private def roundtrip[T: QueryStringRW](value: T, text: String)(using munit.Location): Unit = {
    assertEquals(Map("v" -> Seq(text)).parseQueryString[(v: T)](), (v = value))
    assertEquals((v = value).toQueryStringMap(), Map("v" -> Seq(text)))
    assertEquals((v = value).toQueryString().parseQueryString[(v: T)](), (v = value))
  }

  test("ZoneId, ZonedDateTime, OffsetTime and MonthDay are read and written") {
    val sarajevo = ZoneId.of("Europe/Sarajevo")
    roundtrip[ZoneId](sarajevo, "Europe/Sarajevo")
    roundtrip[ZoneId](ZoneOffset.ofHours(1), "+01:00")
    roundtrip(ZonedDateTime.of(2024, 1, 31, 10, 15, 30, 0, sarajevo), "2024-01-31T10:15:30+01:00[Europe/Sarajevo]")
    roundtrip(OffsetTime.of(10, 15, 30, 0, ZoneOffset.ofHours(1)), "10:15:30+01:00")
    roundtrip(MonthDay.of(1, 31), "--01-31")
  }

  test("invalid values show an example") {
    def message[T: QueryStringRW] =
      intercept[ParsingException](Map("v" -> Seq("x y")).parseQueryString[(v: T)]()).getMessage
    assertEquals(message[ZoneId], """v: expected ZoneId like 'Europe/Paris', got "x y"""")
    assertEquals(
      message[ZonedDateTime],
      """v: expected ZonedDateTime like '2024-01-31T10:15:30+01:00[Europe/Paris]', got "x y""""
    )
    assertEquals(message[OffsetTime], """v: expected OffsetTime like '10:15:30+01:00', got "x y"""")
    assertEquals(message[MonthDay], """v: expected MonthDay like '--01-31', got "x y"""")
  }
}
