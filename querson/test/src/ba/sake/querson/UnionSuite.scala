package ba.sake.querson

class UnionSuite extends munit.FunSuite {
  import UnionSuite.*

  private def message[T: QueryStringRW](query: String)(using munit.Location): String =
    intercept[ParsingException](query.parseQueryString[T]()).getMessage

  test("errors name every member that could be read") {
    assertEquals(message[(id: Int | Boolean)]("id=x"), """id: expected Int or Boolean like 'true', got "x"""")
    assertEquals(message[(v: 1 | 2 | 3)]("v=4"), """v: expected "1" or "2" or "3", got "4"""")
    assertEquals(
      message[(v: Int | Color)]("v=red"),
      """v: expected Int, got "red", or expected one of "Red", "Blue", got "red" (did you mean "Red"?)"""
    )
  }

  test("errors of an object member are reported only when its fields are there") {
    assertEquals(message[A | B]("a=x"), """a: expected Int, got "x"""")
    assertEquals(message[A | B]("b=x"), """b: expected Int, got "x"""")
    assertEquals(message[A | B](""), "a: missing; b: missing")
  }

  test("a missing union is the default of its leftmost member that has one") {
    assertEquals("".parseQueryString[(id: String | Option[Int])](), (id = None))
    assertEquals("".parseQueryString[(id: Seq[Int] | Option[Int])](), (id = Seq.empty))
    assertEquals(message[(id: Int | String)](""), "id: missing")
  }

  test("unions of named tuples with as many fields don't compile, as they can't be told apart when written") {
    def check(errors: String)(using munit.Location) =
      assert(errors.contains("named tuples with the same number of fields can't be told apart at runtime"), errors)
    check(compileErrors("summon[QueryStringRW[(firstname: String) | (lastname: String)]]"))
    val shown = compileErrors("summon[QueryStringRW[(a: Int) | (a: String)]]")
    assert(shown.contains("the union of (a: Int) and (a: String): "), shown)
    check(compileErrors("summon[QueryStringRW[(a: Int, b: Int) | (c: Int) | Page | (d: Int)]]"))
    // in a field, the compiler replaces the message with its own
    def checkField(errors: String)(using munit.Location) =
      assert(errors.contains("No given instance of type ba.sake.querson.QueryStringRW[(a : Int) | (b : Int)]"), errors)
    checkField(compileErrors("\"\".parseQueryString[(x: (a: Int) | (b: Int))]()"))
    checkField(compileErrors("case class C(x: (a: Int) | (b: Int)) derives QueryStringRW"))
  }

  test("other unions are read and written") {
    type Mixed = (a: Int, b: Int) | (c: Int) | Page | A
    for query <- Seq("a=1&b=2", "c=1", "number=1&size=2") do
      assertEquals(query.parseQueryString[Mixed]().toQueryString(), query)
    for query <- Seq("a=1", "b=1") do assertEquals(query.parseQueryString[A | B]().toQueryString(), query)
    assertEquals((id = 5: Int | Boolean).toQueryString(), "id=5")
  }
}

object UnionSuite {
  case class A(a: Int) derives QueryStringRW
  case class B(b: Int) derives QueryStringRW
}
