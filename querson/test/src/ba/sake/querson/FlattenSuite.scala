package ba.sake.querson

class FlattenSuite extends munit.FunSuite {

  test("a @flatten field reads and writes its fields without a prefix") {
    val value = FlatSearch("scala", Paging(2, 50))
    assertEquals("q=scala&page=2&size=50".parseQueryString[FlatSearch](), value)
    assertEquals(value.toQueryString(), "q=scala&page=2&size=50")
  }

  test("several @flatten fields on the same level") {
    val value = FlatTwo("x", Paging(2, 20), Order("name", true))
    assertEquals("q=x&page=2&sort=name&desc=true".parseQueryString[FlatTwo](), value)
    assertEquals(value.toQueryString(), "q=x&page=2&size=20&sort=name&desc=true")
    assertEquals("q=x".parseQueryString[FlatTwo](), FlatTwo("x", Paging(), Order()))
    val ex = intercept[ParsingException]("q=x&page=a&desc=b".parseQueryString[FlatTwo]())
    assertEquals(
      ex.errors,
      Seq(
        ParseError("page", "expected Int, got \"a\"", Some("a")),
        ParseError("desc", "expected Boolean like 'true', got \"b\"", Some("b"))
      )
    )
  }

  test("@flatten nests, also inside an object") {
    val nested = FlatNested(Sorting("name", Paging(3, 10)), Seq("a"))
    assertEquals("sort=name&page=3&size=10&tags=a".parseQueryString[FlatNested](), nested)
    assertEquals(nested.toQueryString(), "sort=name&page=3&size=10&tags%5B0%5D=a")

    val inObject = FlatInObject(FlatSearch("scala", Paging(2, 20)))
    assertEquals("search.q=scala&search.page=2".parseQueryString[FlatInObject](), inObject)
    assertEquals(inObject.toQueryString(), "search.q=scala&search.page=2&search.size=20")
    for config <- Seq(WriteOptions.default, WriteOptions.default.withObjWriteMode(ObjWriteMode.Brackets).withSeqWriteMode(SeqWriteMode.NoBrackets)) do {
      assertEquals(nested.toQueryString(config).parseQueryString[FlatNested](), nested)
      assertEquals(inObject.toQueryString(config).parseQueryString[FlatInObject](), inObject)
    }
  }

  test("the flattened class's defaults are used for its missing fields") {
    assertEquals("q=x".parseQueryString[FlatSearch](), FlatSearch("x", Paging(1, 20)))
    assertEquals("q=x&size=".parseQueryString[FlatSearch](), FlatSearch("x", Paging(1, 20)))
  }

  test("a default of the @flatten field is used only when none of its fields are present") {
    assertEquals("q=x".parseQueryString[FlatDefault](), FlatDefault("x", Paging(7, 70)))
    assertEquals("q=x&size=5".parseQueryString[FlatDefault](), FlatDefault("x", Paging(1, 5)))
  }

  test("errors are reported at the keys as they are in the query") {
    val ex = intercept[ParsingException]("min=x".parseQueryString[FlatRequired]())
    assertEquals(
      ex.errors,
      Seq(
        ParseError("q", "missing"),
        ParseError("min", "expected Int, got \"x\"", Some("x")),
        ParseError("max", "missing")
      )
    )
    val nested = intercept[ParsingException]("search.q=x&search.page=y".parseQueryString[FlatInObject]())
    assertEquals(nested.errors, Seq(ParseError("search.page", "expected Int, got \"y\"", Some("y"))))
  }

  test("a class with only flattened fields matches, as a union member, on their keys") {
    case class OnlyRange(@flatten range: Range) derives QueryStringRW
    val rw = summon[QueryStringRW[OnlyRange]]
    assert(rw.matches(QueryNode.root(Map("min" -> Seq("1")))))
    assert(!rw.matches(QueryNode.root(Map("range" -> Seq("1")))))
  }

  test("@flatten is checked at compile time") {
    val clash = compileErrors("""
      case class Clash(page: Int, @flatten paging: Paging) derives QueryStringRW
    """)
    assert(clash.contains("Key 'page' is read by more than one field: Clash.page, Clash.paging.page"), clash)

    val siblings = compileErrors("""
      case class Other(size: Int) derives QueryStringRW
      case class Siblings(@flatten paging: Paging, @flatten other: Other) derives QueryStringRW
    """)
    assert(
      siblings.contains("Key 'size' is read by more than one field: Siblings.paging.size, Siblings.other.size"),
      siblings
    )

    val deep = compileErrors("""
      case class Deep(@flatten sorting: Sorting, @flatten paging: Paging) derives QueryStringRW
    """)
    assert(deep.contains("Key 'page' is read by more than one field: Deep.sorting.paging.page, Deep.paging.page"), deep)
    assert(deep.contains("Key 'size' is read by more than one field: Deep.sorting.paging.size, Deep.paging.size"), deep)

    val notCaseClass = compileErrors("""
      case class NotCaseClass(@flatten q: String) derives QueryStringRW
    """)
    assert(notCaseClass.contains("@flatten requires a case class: NotCaseClass.q"), notCaseClass)

    val recursive = compileErrors("""
      case class Rec(a: Int, @flatten rec: Option[Rec]) derives QueryStringRW
      case class Loop(a: Int, @flatten loop: Loop) derives QueryStringRW
    """)
    assert(recursive.contains("@flatten requires a case class: Rec.rec"), recursive)
    assert(recursive.contains("Recursive @flatten at Loop.loop"), recursive)
  }
}
