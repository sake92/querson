package ba.sake.querson

class DelimitedSuite extends munit.FunSuite {

  test("a @delimited field splits its values") {
    assertEquals("tags=a,b,c".parseQueryString[Tagged](), Tagged(Seq("a", "b", "c")))
    assertEquals("tags=a,b&tags=c&ids=1|2".parseQueryString[Tagged](), Tagged(Seq("a", "b", "c"), Set(1, 2)))
    assertEquals("tags[]=a,b&tags[]=c".parseQueryString[Tagged](), Tagged(Seq("a", "b", "c")))
    assertEquals("names=Ada, Alan".parseQueryString[Tagged](), Tagged(Seq.empty, names = List("Ada", "Alan")))
    // other fields are not split
    assertEquals("tags=a&q=hello, world".parseQueryString[Tagged](), Tagged(Seq("a"), q = "hello, world"))
  }

  test("empty items are skipped, and no items is empty") {
    assertEquals("tags=,a,,b,".parseQueryString[Tagged](), Tagged(Seq("a", "b")))
    assertEquals("tags=".parseQueryString[Tagged](), Tagged(Seq.empty))
    assertEquals("tags=,,".parseQueryString[Tagged](), Tagged(Seq.empty))
    assertEquals("".parseQueryString[Tagged](), Tagged(Seq.empty))
  }

  test("errors are reported at the item's index after splitting") {
    val ex = intercept[ParsingException]("ids=1|x|3|y".parseQueryString[Tagged]())
    assertEquals(
      ex.errors,
      Seq(
        ParseError("ids[1]", "expected Int, got \"x\"", Some("x")),
        ParseError("ids[3]", "expected Int, got \"y\"", Some("y"))
      )
    )
    val nested = intercept[ParsingException]("filter.ids=1|x".parseQueryString[TaggedInObject]())
    assertEquals(nested.errors, Seq(ParseError("filter.ids[1]", "expected Int, got \"x\"", Some("x"))))
  }

  test("a @delimited field is written as one value") {
    val value = Tagged(Seq("a", "b"), Set(1, 2), List("Ada", "Alan"), "x,y")
    assertEquals(
      value.toQueryStringMap(),
      Map("tags" -> Seq("a,b"), "ids" -> Seq("1|2"), "names" -> Seq("Ada, Alan"), "q" -> Seq("x,y"))
    )
    assertEquals(value.toQueryString(), "tags=a%2Cb&ids=1%7C2&names=Ada%2C+Alan&q=x%2Cy")
    assertEquals(Tagged(Seq.empty).toQueryStringMap(), Map("q" -> Seq("")))
    for config <- Seq(WriteOptions.default, WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets), WriteOptions.default.withObjWriteMode(ObjWriteMode.Brackets)) do {
      assertEquals(value.toQueryString(config).parseQueryString[Tagged](), value)
      assertEquals(
        TaggedInObject(value).toQueryString(config).parseQueryString[TaggedInObject](),
        TaggedInObject(value)
      )
    }
  }

  test("an item that can't be read back is not written") {
    for tags <- Seq(Seq("a,b"), Seq("a", "")) do intercept[QuersonException](Tagged(tags).toQueryString())
    // a separator of more characters must be there whole
    assertEquals(
      Tagged(Seq.empty, names = List("A,B")).toQueryString().parseQueryString[Tagged](),
      Tagged(Seq.empty, names = List("A,B"))
    )
  }

  test("@delimited is checked at compile time") {
    val notCollection = compileErrors("""
      case class NotCollection(@delimited(",") q: String) derives QueryStringRW
    """)
    assert(notCollection.contains("@delimited requires a Seq, List, Vector or Set: NotCollection.q"), notCollection)

    val mapField = compileErrors("""
      case class MapField(@delimited(",") m: Map[String, String]) derives QueryStringRW
    """)
    assert(mapField.contains("@delimited requires a Seq, List, Vector or Set: MapField.m"), mapField)

    val empty = compileErrors("""
      case class Empty(@delimited("") tags: Seq[String]) derives QueryStringRW
    """)
    assert(empty.contains("@delimited needs a non-empty separator: Empty.tags"), empty)

    val notConstant = compileErrors("""
      val sep = ","
      case class NotConstant(@delimited(sep) tags: Seq[String]) derives QueryStringRW
    """)
    assert(notConstant.contains("@delimited needs a constant separator: NotConstant.tags"), notConstant)

    val withFlatten = compileErrors("""
      case class WithFlatten(@flatten @delimited(",") paging: Paging) derives QueryStringRW
    """)
    assert(withFlatten.contains("Cannot combine @flatten and @delimited on WithFlatten.paging"), withFlatten)
  }
}
