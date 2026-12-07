package ba.sake.querson

/** Malicious or broken queries: bounded errors, bounded work, bounded messages */
class QueryStringLimitsSuite extends munit.FunSuite {

  case class Numbers(n: Seq[Int]) derives QueryStringRW
  case class Pages(p: Seq[Page]) derives QueryStringRW

  test("at most 10 errors are reported") {
    val ex = intercept[ParsingException](Map("n" -> Seq.fill(1000)("x")).parseQueryString[Numbers]())
    assertEquals(ex.errors.map(_.path), (0 until 10).map(i => s"n[$i]"))

    val nested = (0 until 100).map(i => s"p[$i].number" -> Seq("x")).toMap
    val nestedEx = intercept[ParsingException](nested.parseQueryString[Pages]())
    assertEquals(nestedEx.errors.size, 10)
  }

  test("long values are cut in error messages") {
    val ex = intercept[ParsingException](Map("n" -> Seq("x" * 10000)).parseQueryString[Numbers]())
    assertEquals(ex.errors.head.value, Some("x" * 10000))
    assert(ex.getMessage.length < 200, ex.getMessage)
  }

  test("keys nested deeper than 32 segments are rejected") {
    val deep = "a" + "[0]" * 40
    val ex = intercept[QuersonException](Map(deep -> Seq("1")).parseQueryString[Numbers]())
    assert(ex.getMessage.contains("more than 32 segments"), ex.getMessage)
    assert(ex.getMessage.length < 200, ex.getMessage)
  }

  test("many indices, in any order, parse into a sorted sequence") {
    val count = 20000
    val input = (0 until count).reverse.map(i => s"n[$i]" -> Seq(i.toString)).toMap
    assertEquals(input.parseQueryString[Numbers]().n, 0 until count)
  }
}
