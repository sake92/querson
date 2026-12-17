package ba.sake.querson

import java.net.URI
import java.util.UUID
import java.time.*

class QueryStringWriteSuite extends munit.FunSuite {

  val uuid: UUID = UUID.fromString("ef42f9e9-79b9-45eb-a938-95ac75aedf87")
  val instant: Instant = Instant.parse("2007-12-03T10:15:30.00Z")
  val ldt: LocalDateTime = LocalDateTime.parse("2007-12-03T10:15:30")
  val period: Period = Period.ofDays(1).plusMonths(4)
  val duration: Duration = Duration.ofHours(5).plusSeconds(2)

  val cfgSeqBrackets = WriteOptions.default.withSeqWriteMode(SeqWriteMode.Brackets).withObjWriteMode(ObjWriteMode.Brackets)
  val cfgSeqNoBrackets = WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets).withObjWriteMode(ObjWriteMode.Brackets)
  val cfgSeqEmptyBrackets = WriteOptions.default.withSeqWriteMode(SeqWriteMode.EmptyBrackets).withObjWriteMode(ObjWriteMode.Brackets)

  val cfgObjBrackets = WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets).withObjWriteMode(ObjWriteMode.Brackets)
  val cfgObjDots = WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets).withObjWriteMode(ObjWriteMode.Dots)

  test("toQueryString should write simple query parameters to string, in field order") {
    val res1 =
      QuerySimple(
        "some text",
        Some("optional"),
        42,
        uuid,
        URI.create("http://example.com"),
        instant,
        ldt,
        duration,
        period
      )
        .toQueryString()
    assertEquals(
      res1,
      s"str=some+text&strOpt%5B0%5D=optional&int=42&uuid=$uuid&url=http%3A%2F%2Fexample.com&instant=2007-12-03T10%3A15%3A30Z&ldt=2007-12-03T10%3A15%3A30&duration=PT5H2S&period=P4M1D"
    )
  }

  test("toQueryString should write encode query parameters properly") {
    val res1 = QuerySimpleReservedChars("wh!#at%t he&stu$f?@[]").toQueryString()
    assertEquals(res1, "what%25the%26stu%24f%3F%40%5B%5D=wh%21%23at%25t+he%26stu%24f%3F%40%5B%5D")
  }

  test("toQueryString should write enum query parameters to string") {
    val res1 = QueryEnum(Color.Red).toQueryString()
    assertEquals(res1, "color=Red")
  }

  test("toQueryString should write seq query parameters to string") {
    val queryData = QuerySeq(Seq("x", "y", "z"))
    assertEquals(queryData.toQueryString(cfgSeqNoBrackets), "a=x&a=y&a=z")
    assertEquals(queryData.toQueryString(cfgSeqEmptyBrackets), "a%5B%5D=x&a%5B%5D=y&a%5B%5D=z")
    assertEquals(queryData.toQueryString(cfgSeqBrackets), "a%5B0%5D=x&a%5B1%5D=y&a%5B2%5D=z")
  }

  test("toQueryString should write object query parameters to string") {
    val queryData = QueryNested("what?", Page(5, 42))
    assertEquals(queryData.toQueryString(cfgObjBrackets), "search=what%3F&p%5Bnumber%5D=5&p%5Bsize%5D=42")
    assertEquals(queryData.toQueryString(cfgObjDots), "search=what%3F&p.number=5&p.size=42")
  }

  test("toQueryString should write default query parameters to string") {
    val res1 = QueryDefaults(opt = None, seq = Seq.empty).toQueryString()
    assertEquals(res1, "q=default")
  }

  test("toQueryString should write named tuple to string") {
    val res1 = (q = "searchme", page = 42).toQueryString()
    assertEquals(res1, "q=searchme&page=42")
  }

  test("toQueryString should write optional named tuple fields") {
    val present: (opt: Option[String]) = (opt = Some("value"))
    val absent: (opt: Option[String]) = (opt = None)
    assertEquals(present.toQueryStringMap(), Map("opt[0]" -> Seq("value")))
    assertEquals(absent.toQueryStringMap(), Map.empty)
  }

}
