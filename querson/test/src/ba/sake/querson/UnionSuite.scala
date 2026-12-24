package ba.sake.querson

class UnionSuite extends munit.FunSuite {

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
    assertEquals(message[(a: Int) | (b: Int)]("a=x"), """a: expected Int, got "x"""")
    assertEquals(message[(a: Int) | (b: Int)]("b=x"), """b: expected Int, got "x"""")
    assertEquals(message[(a: Int) | (b: Int)](""), "a: missing; b: missing")
  }

  test("a missing union is the default of its leftmost member that has one") {
    assertEquals("".parseQueryString[(id: String | Option[Int])](), (id = None))
    assertEquals("".parseQueryString[(id: Seq[Int] | Option[Int])](), (id = Seq.empty))
    assertEquals(message[(id: Int | String)](""), "id: missing")
  }

  test("named tuples that can't be told apart are not written under wrong names") {
    type Name = (firstname: String) | (lastname: String)
    val name = "lastname=Smith".parseQueryString[Name]()
    val ex = intercept[QuersonException](name.toQueryString())
    assert(ex.getMessage.contains("named tuples (firstname) and (lastname)"), ex.getMessage)

    type Three = (a: Int, b: Int) | (c: Int) | (d: Int)
    assertEquals("a=1&b=2".parseQueryString[Three]().toQueryString(), "a=1&b=2")
    intercept[QuersonException]("d=1".parseQueryString[Three]().toQueryString())
  }

  test("unions of the same names, other classes and scalars are written") {
    assertEquals(((a = "x"): (a: Int) | (a: String)).toQueryString(), "a=x")
    assertEquals((Page(1, 2): Page | (a: Int, b: Int)).toQueryString(), "number=1&size=2")
    assertEquals(((a = 1, b = 2): Page | (a: Int, b: Int)).toQueryString(), "a=1&b=2")
    assertEquals((id = 5: Int | Boolean).toQueryString(), "id=5")
  }
}
