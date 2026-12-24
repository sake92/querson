package ba.sake.querson

class FallbackSuite extends munit.FunSuite {
  import FallbackSuite.*

  test("an unknown enum case is read as the @fallback case") {
    assertEquals("sort=bogus".parseQueryString[(sort: Sort)](), (sort = Sort.Newest))
    assertEquals("sort=".parseQueryString[(sort: Sort)](), (sort = Sort.Newest))
    assertEquals("sort=Price".parseQueryString[(sort: Sort)](), (sort = Sort.Price))
    assertEquals("sort=cost".parseQueryString[(sort: Sort)](), (sort = Sort.Price))
    assertEquals("s=x&s=Price".parseQueryString[(s: Seq[Sort])](), (s = Seq(Sort.Newest, Sort.Price)))
    assertEquals((sort = Sort.Newest).toQueryString(), "sort=Newest")
  }

  test("a missing, repeated or nested value is still an error, and a default is still used") {
    def errors(query: String) = query.parseQueryStringEither[(sort: Sort)]().left.map(_.map(_.text))
    assertEquals(errors(""), Left(Seq("sort: missing")))
    assertEquals(errors("sort=a&sort=b"), Left(Seq("sort: expected one value, got 2 values")))
    assert(errors("sort.x=a").isLeft)
    assertEquals("".parseQueryString[WithDefault](), WithDefault(Sort.Price))
    assertEquals("sort=bogus".parseQueryString[WithDefault](), WithDefault(Sort.Newest))
  }

  test("an unknown sum type case is read as the @fallback case, with its fields") {
    assertEquals("@type=x&note=n&a=1".parseQueryString[Hook](), Hook.Unknown("n", Map("a" -> Seq("1"))))
    assertEquals("@type=Push&branch=b".parseQueryString[Hook](), Hook.Push("b"))
    assertEquals("kind=x".parseQueryString[Shape](), NoShape)
    assertEquals("a=1".parseQueryStringEither[Hook](), Left(Seq(ParseError("@type", "missing"))))
    assertEquals("@type=Push".parseQueryStringEither[Hook](), Left(Seq(ParseError("branch", "missing"))))
  }

  test("@fallback is checked at compile time") {
    val two = compileErrors("""
      enum E derives QueryStringRW:
        @fallback case A
        @fallback case B
    """)
    assert(two.contains("Only one @fallback case is allowed in E: A, B"), two)
    val field = compileErrors("""case class A(@fallback x: Int = 1) derives QueryStringRW""")
    assert(field.contains("@fallback goes on a case of an enum or sum type, not on a field: A.x"), field)
  }
}

object FallbackSuite {
  enum Sort derives QueryStringRW:
    @fallback case Newest
    @aliases("cost") case Price

  case class WithDefault(sort: Sort = Sort.Price) derives QueryStringRW

  enum Hook derives QueryStringRW:
    case Push(branch: String)
    @fallback case Unknown(note: String = "", @other rest: Map[String, Seq[String]])

  @discriminator("kind") sealed trait Shape derives QueryStringRW
  case class Circle(r: Int) extends Shape
  @fallback case object NoShape extends Shape
}
