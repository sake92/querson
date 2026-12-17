package ba.sake.querson

class OtherSuite extends munit.FunSuite {

  test("an @other field collects the params no other field reads") {
    assertEquals(
      "q=x&page=2&utm_source=mail&utm_source=web&ref=".parseQueryString[Listing](),
      Listing("x", Paging(2, 20), Map("utm_source" -> Seq("mail", "web"), "ref" -> Seq("")))
    )
    assertEquals("q=x".parseQueryString[Listing](), Listing("x", Paging(), Map.empty))
  }

  test("nested unknown params are keyed with dots, and indices for objects in sequences") {
    assertEquals(
      "f[a]=1&f.b[]=2&f.b[]=3&s[0].x=4&s[1]=5".parseQueryString[Listing]().rest,
      Map("f.a" -> Seq("1"), "f.b" -> Seq("2", "3"), "s[0].x" -> Seq("4"), "s[1]" -> Seq("5"))
    )
  }

  test("@other keys are written back, in the configured style") {
    val value = Listing(
      "x",
      Paging(2, 20),
      Map("utm_source" -> Seq("mail"), "f.a" -> Seq("1"), "s[0].x" -> Seq("4"), "s[1]" -> Seq("5"))
    )
    assertEquals(
      value.toQueryStringMap(),
      Map("q" -> Seq("x"), "page" -> Seq("2"), "size" -> Seq("20")) ++ value.rest
    )
    assertEquals(value.toQueryStringMap(WriteOptions.default.withObjWriteMode(ObjWriteMode.Brackets))("f[a]"), Seq("1"))
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjWriteMode(ObjWriteMode.Brackets), WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets)) do {
      assertEquals(value.toQueryString(config).parseQueryString[Listing](), value)
      val inObject = ListingInObject(value)
      assertEquals(inObject.toQueryString(config).parseQueryString[ListingInObject](), inObject)
    }
  }

  test("in a nested object, @other keys are relative to it") {
    val value = "listing.q=x&listing.utm=1&top=2".parseQueryString[ListingInObject]()
    assertEquals(value, ListingInObject(Listing("x", Paging(), Map("utm" -> Seq("1")))))
    assertEquals(value.toQueryString(), "listing.q=x&listing.page=1&listing.size=20&listing.utm=1")
  }

  test("an @other key that can't be read back is not written") {
    for key <- Seq("q", "page", "page.x", "0", "a b", "") do
      intercept[QuersonException](Listing("x", Paging(), Map(key -> Seq("1"))).toQueryString())
  }

  test("@other doesn't make a union member match") {
    val rw = summon[QueryStringRW[Listing]]
    assert(!rw.matches(QueryNode.root(Map("rest" -> Seq("1")))))
    assert(rw.matches(QueryNode.root(Map("page" -> Seq("1")))))
  }

  test("@other is checked at compile time") {
    val wrongType = compileErrors("""
      case class WrongType(@other rest: Map[String, String]) derives QueryStringRW
    """)
    assert(wrongType.contains("@other requires Map[String, Seq[String]]: WrongType.rest"), wrongType)

    val two = compileErrors("""
      case class Two(@other a: Map[String, Seq[String]], @other b: Map[String, Seq[String]]) derives QueryStringRW
    """)
    assert(two.contains("Only one @other field is allowed: Two.a, Two.b"), two)

    val inFlatten = compileErrors("""
      case class Inner(x: Int, @other rest: Map[String, Seq[String]]) derives QueryStringRW
      case class Outer(@flatten inner: Inner) derives QueryStringRW
    """)
    assert(inFlatten.contains("@other is not supported in a @flatten class: Outer.inner.rest"), inFlatten)
  }
}
