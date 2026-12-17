package ba.sake.querson

class QueryStringMapSuite extends munit.FunSuite {

  test("a Map reads any keys, with dots or brackets") {
    assertEquals(
      "filter.status=open&filter[owner]=me&counts[Red]=2&counts.Blue=3".parseQueryString[QueryMap](),
      QueryMap(Map("status" -> "open", "owner" -> "me"), Map("Red" -> 2, "Blue" -> 3))
    )
  }

  test("a missing or empty Map is empty") {
    assertEquals("".parseQueryString[QueryMap](), QueryMap(Map.empty, Map.empty))
    assertEquals("filter=&counts[]=".parseQueryString[QueryMap](), QueryMap(Map.empty, Map.empty))
  }

  test("Map values can be objects, sequences and options") {
    type Values = (pages: Map[String, Page], tags: Map[String, Seq[Int]], opt: Map[String, Option[Int]])
    val query = "pages.a.number=1&pages.a.size=10&tags.x[]=1&tags.x[]=2&tags[y]=3&opt.n=&opt.m=4"
    assertEquals(
      query.parseQueryString[Values](),
      (
        pages = Map("a" -> Page(1, 10)),
        tags = Map("x" -> Seq(1, 2), "y" -> Seq(3)),
        opt = Map("n" -> None, "m" -> Some(4))
      )
    )
  }

  test("a top-level Map reads every param") {
    assertEquals("a=1&b=2".parseQueryString[Map[String, Int]](), Map("a" -> 1, "b" -> 2))
  }

  test("errors of values are all reported, at the key") {
    val ex = intercept[ParsingException](
      "counts.Red=x&counts.Green=1&counts.Blue=&filter.a=ok".parseQueryString[QueryMap]()
    )
    assertEquals(
      ex.errors.toSet,
      Set(
        ParseError("counts.Red", "expected Int, got \"x\"", Some("x")),
        ParseError("counts.Blue", "expected Int, got \"\"", Some(""))
      )
    )
  }

  test("only String keys") {
    assert(compileErrors("summon[QueryStringRW[Map[Color, Int]]]").nonEmpty)
  }

  test("a Map can't be read from a value or a list") {
    val ex = intercept[ParsingException]("filter=x".parseQueryString[QueryMap]())
    assertEquals(ex.errors, Seq(ParseError("filter", "expected Map, got \"x\"", Some("x"))))
    val list = intercept[ParsingException]("filter[0]=x&filter[1]=y".parseQueryString[QueryMap]())
    assertEquals(list.errors, Seq(ParseError("filter", "expected Map, got a list")))
  }

  test("a Map is written as an object, in the configured style") {
    val value = QueryMap(Map("status" -> "open"), Map("Blue" -> 3))
    assertEquals(value.toQueryString(), "filter.status=open&counts.Blue=3")
    assertEquals(value.toQueryString(WriteOptions.default.withObjWriteMode(ObjWriteMode.Brackets)), "filter%5Bstatus%5D=open&counts%5BBlue%5D=3")
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjWriteMode(ObjWriteMode.Brackets)) do
      assertEquals(value.toQueryString(config).parseQueryString[QueryMap](), value)
    assertEquals(QueryMap(Map.empty, Map.empty).toQueryString(), "")
  }

  test("a Map key that can't be read back is not written") {
    for key <- Seq("", "0", "-1", "a.b", "a[b]", "first name") do
      intercept[QuersonException](QueryMap(Map(key -> "x"), Map.empty).toQueryString())
    // only numbers that read as an index
    assertEquals(
      QueryMap(Map("12345678901" -> "x"), Map.empty).toQueryString().parseQueryString[QueryMap](),
      QueryMap(Map("12345678901" -> "x"), Map.empty)
    )
  }
}
