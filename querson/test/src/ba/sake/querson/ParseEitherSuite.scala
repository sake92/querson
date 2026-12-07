package ba.sake.querson

class ParseEitherSuite extends munit.FunSuite {

  test("parseQueryStringEither returns the value") {
    assertEquals("number=1&size=2".parseQueryStringEither[Page](), Right(Page(1, 2)))
    assertEquals(Map("number" -> Seq("1"), "size" -> Seq("2")).parseQueryStringEither[Page](), Right(Page(1, 2)))
  }

  test("parseQueryStringEither returns the errors parseQueryString throws") {
    for query <- Seq("", "number=x&size=10", "number=1&number=2&size=y", "size.x=1") do {
      val thrown = intercept[ParsingException](query.parseQueryString[Page]()).errors
      assertEquals(query.parseQueryStringEither[Page](), Left(thrown))
      assertEquals(query.parseQueryStringMap().parseQueryStringEither[Page](), Left(thrown))
    }
  }

  test("parseQueryStringEither still throws when the query string can't be decoded") {
    intercept[InvalidQueryStringException]("number=%ZZ".parseQueryStringEither[Page]())
  }
}
