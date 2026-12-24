package ba.sake.querson

class AliasesSuite extends munit.FunSuite {
  import AliasesSuite.*

  test("a field is read from its name or an alias, and written with its name") {
    assertEquals("q=x&page=2".parseQueryString[Search](), Search("x", 2))
    assertEquals("query=x&p=2".parseQueryString[Search](), Search("x", 2))
    assertEquals("search=x&p=".parseQueryString[Search](), Search("x", 1))
    assertEquals("s.query=x&s[p]=2".parseQueryString[(s: Search)](), (s = Search("x", 2)))
    assertEquals(Search("x", 2).toQueryString(), "q=x&page=2")
  }

  test("aliases work with nested objects, @delimited, @flatten and @other") {
    val value = Listing(Seq("a", "b"), Search("x", 3), Inner(1), Map("utm" -> Seq("y")))
    assertEquals("labels=a,b&query=x&p=3&in.number=1&utm=y".parseQueryString[Listing](), value)
    assertEquals("tag[]=a&tag[]=b&q=x&page=3&inner[n]=1&utm=y".parseQueryString[Listing](), value)
    val clash = intercept[QuersonException](value.copy(rest = Map("p" -> Seq("1"))).toQueryString())
    assert(clash.getMessage.contains("also read by a field"), clash.getMessage)
  }

  test("aliases count when choosing a union member or a @flatten default") {
    assertEquals("number=1".parseQueryString[Search | Inner](), Inner(1))
    assertEquals("p=2".parseQueryString[FlatDefault](), FlatDefault(Paged(2)))
    assertEquals("".parseQueryString[FlatDefault](), FlatDefault(Paged(9)))
  }

  test("errors are reported at the key in the query, or the name when missing") {
    def errors(query: String) = query.parseQueryStringEither[Search]()
    assertEquals(
      errors("p=x"),
      Left(Seq(ParseError("q", "missing"), ParseError("p", "expected Int, got \"x\"", Some("x"))))
    )
    assertEquals(
      errors("q=x&page=1&p=2"),
      Left(Seq(ParseError("p", "same param as \"page\", expected only one of them")))
    )
    assertEquals(
      errors("query=x&search=y"),
      Left(Seq(ParseError("search", "same param as \"query\", expected only one of them")))
    )
  }

  test("cases are read by their aliases, and written with their names") {
    assertEquals(
      "l=warn&l=Warning&l=Error".parseQueryString[(l: Seq[Level])](),
      (l = Seq(Level.Warning, Level.Warning, Level.Error))
    )
    assertEquals((l = Level.Warning).toQueryString(), "l=Warning")
    assertEquals("@type=between&min=1".parseQueryString[Filter](), Filter.Range(1))
    assertEquals("@type=any".parseQueryString[Filter](), Filter.All)
    assertEquals((Filter.Range(1): Filter).toQueryString(), "%40type=Range&min=1")
    assertEquals("@type=Round&r=1".parseQueryString[Shape](), Circle(1))
    assertEquals("@type=point".parseQueryString[Shape](), Dot)
    assertEquals(
      "l=x".parseQueryStringEither[(l: Level)](),
      Left(Seq(ParseError("l", "expected one of \"Warning\", \"Error\", got \"x\"", Some("x"))))
    )
  }

  test("field @aliases are checked at compile time") {
    def check(errors: String, expected: String)(using munit.Location) = assert(errors.contains(expected), errors)
    check(
      compileErrors("""case class A(x: Int, @aliases("x") y: Int) derives QueryStringRW"""),
      "Key 'x' is read by more than one field: A.x, A.y"
    )
    check(
      compileErrors("""case class A(p: Int, @flatten s: AliasesSuite.Search) derives QueryStringRW"""),
      "Key 'p' is read by more than one field: A.p, A.s.page"
    )
    check(compileErrors("""case class A(@aliases() x: Int) derives QueryStringRW"""), "needs at least one alias")
    check(compileErrors("""case class A(@aliases("y", "y") x: Int) derives QueryStringRW"""), "repeats the name 'y'")
    check(compileErrors("""case class A(@aliases("a.b") x: Int) derives QueryStringRW"""), "must be a name")
    check(
      compileErrors("""def n = "y"; case class A(@aliases(n) x: Int) derives QueryStringRW"""),
      "must be string literals"
    )
    check(
      compileErrors("""case class A(@flatten @aliases("z") p: Paging) derives QueryStringRW"""),
      "Cannot combine @flatten and @aliases on A.p"
    )
    check(
      compileErrors("""case class A(@other @aliases("z") o: Map[String, Seq[String]]) derives QueryStringRW"""),
      "Cannot combine @other and @aliases on A.o"
    )
  }

  test("case @aliases are checked at compile time") {
    val clash = compileErrors("""
      enum E derives QueryStringRW:
        case A
        @aliases("A") case B
    """)
    assert(clash.contains("Name 'A' is read by more than one case of E: A, B"), clash)
    val discriminatorClash = compileErrors("""
      @discriminator("kind") enum E derives QueryStringRW:
        case A(@aliases("kind") x: Int)
        case B
    """)
    assert(discriminatorClash.contains("Discriminator 'kind' of E clashes with the field E.A.x"), discriminatorClash)
  }
}

object AliasesSuite {
  case class Search(@aliases("query", "search") q: String, @aliases("p") page: Int = 1) derives QueryStringRW
  case class Inner(@aliases("number") n: Int) derives QueryStringRW
  case class Listing(
      @aliases("tag", "labels") @delimited(",") tags: Seq[String],
      @flatten search: Search,
      @aliases("in") inner: Inner,
      @other rest: Map[String, Seq[String]]
  ) derives QueryStringRW
  case class Paged(@aliases("p") page: Int = 1) derives QueryStringRW
  case class FlatDefault(@flatten paged: Paged = Paged(9)) derives QueryStringRW

  enum Level derives QueryStringRW:
    @aliases("warn", "WARN") case Warning
    case Error

  enum Filter derives QueryStringRW:
    @aliases("between") case Range(@aliases("from") min: Int)
    @aliases("any") case All

  sealed trait Shape derives QueryStringRW
  @aliases("Round") case class Circle(r: Int) extends Shape
  @aliases("point") case object Dot extends Shape
}
