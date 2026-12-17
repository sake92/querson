package ba.sake.querson

class WriteOptionsSuite extends munit.FunSuite {

  case class Inner(n: Int) derives QueryStringRW
  case class Outer(tags: Seq[String], inner: Inner) derives QueryStringRW

  val value: Outer = Outer(Seq("a", "b"), Inner(1))

  test("toQueryString() writes as WriteOptions.default says") {
    assertEquals(value.toQueryString(), value.toQueryString(WriteOptions.default))
    assertEquals(value.toQueryStringMap(), Map("tags[0]" -> Seq("a"), "tags[1]" -> Seq("b"), "inner.n" -> Seq("1")))
  }

  test("withX changes one option and keeps the rest") {
    val options =
      WriteOptions.default.withSeqWriteMode(SeqWriteMode.EmptyBrackets).withObjWriteMode(ObjWriteMode.Brackets)
    assertEquals(value.toQueryStringMap(options), Map("tags[]" -> Seq("a", "b"), "inner[n]" -> Seq("1")))
    assertEquals(options.withSeqWriteMode(SeqWriteMode.NoBrackets).objWriteMode, ObjWriteMode.Brackets)
    assertEquals(WriteOptions.default, WriteOptions.default.withObjWriteMode(ObjWriteMode.Dots))
  }
}
