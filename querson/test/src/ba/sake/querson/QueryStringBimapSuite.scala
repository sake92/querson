package ba.sake.querson

class QueryStringBimapSuite extends munit.FunSuite {

  enum Bar:
    case A, B

  given QueryStringRW[Bar] = QueryStringRW[String].bimap(Bar.valueOf)(_.toString)

  case class Foo(bar: Bar)

  test("bimap QueryStringRW read") {
    given QueryStringRW[Foo] = QueryStringRW.derived
    assertEquals(Map("bar" -> Seq("A")).parseQueryStringMap[Foo], Foo(Bar.A))
  }

  test("bimap QueryStringRW write") {
    given QueryStringRW[Foo] = QueryStringRW.derived
    assertEquals(Foo(Bar.B).toQueryStringMap(), Map("bar" -> Seq("B")))
  }

  test("bimap reports an exception thrown by read at the value's path") {
    given QueryStringRW[Foo] = QueryStringRW.derived
    val ex = intercept[ParsingException](Map("bar" -> Seq("C")).parseQueryStringMap[Foo])
    assertEquals(ex.errors.map(e => (e.path, e.value)), Seq(("bar", Some("C"))))
  }

  test("withDefault QueryStringRW") {
    given QueryStringRW[Bar] = QueryStringRW[String].bimap(Bar.valueOf)(_.toString).withDefault(Bar.A)
    given QueryStringRW[Foo] = QueryStringRW.derived
    assertEquals(Map.empty[String, Seq[String]].parseQueryStringMap[Foo], Foo(Bar.A))
  }

  case class Email(value: String)
  given QueryStringRW[Email] =
    QueryStringRW[String].emap(s => Either.cond(s.contains("@"), Email(s), "is not an email"))(_.value)

  case class Contact(email: Email, cc: Seq[Email] = Seq.empty) derives QueryStringRW

  test("emap QueryStringRW") {
    assertEquals(
      Map("email" -> Seq("a@b.ba"), "cc[0]" -> Seq("c@d.ba")).parseQueryStringMap[Contact],
      Contact(Email("a@b.ba"), Seq(Email("c@d.ba")))
    )
    assertEquals(Contact(Email("a@b.ba")).toQueryStringMap(), Map("email" -> Seq("a@b.ba")))

    val ex = intercept[ParsingException] {
      Map("email" -> Seq("nope"), "cc[0]" -> Seq("c@d.ba"), "cc[1]" -> Seq("bad")).parseQueryStringMap[Contact]
    }
    assertEquals(
      ex.errors,
      Seq(ParseError("email", "is not an email", Some("nope")), ParseError("cc[1]", "is not an email", Some("bad")))
    )
  }
}
