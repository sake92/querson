package ba.sake.querson

import java.net.URI
import java.util.UUID
import java.time.*

class QueryStringParseSuite extends munit.FunSuite {

  val uuid: UUID = UUID.fromString("ef42f9e9-79b9-45eb-a938-95ac75aedf87")
  val instant: Instant = Instant.parse("2007-12-03T10:15:30.00Z")
  val ldt: LocalDateTime = LocalDateTime.parse("2007-12-03T10:15:30")
  val period: Period = Period.ofDays(1).plusMonths(4)
  val duration: Duration = Duration.ofHours(5).plusSeconds(2)

  /** The parsed tree as plain values: a simple value as String, a sequence as Seq, an object as Map */
  private def tree(input: Map[String, Seq[String]]): Any = {
    def show(node: QueryNode): Any = node match
      case v: ValueNode => v.value
      case s: SeqNode   => (0 until s.length).map(i => show(s(i)))
      case o: ObjNode   => o.names.map(n => n -> show(o.get(n).nn)).toMap
    show(QueryNode.root(input))
  }

  test("flat keys preserve repeated and empty values in the query tree") {
    val input = Map("a" -> Seq("1", "2"), "é" -> Seq.empty[String], "b" -> Seq(""))
    assertEquals(tree(input), Map("a" -> Seq("1", "2"), "é" -> Seq(), "b" -> Seq("")))
  }

  test("nested keys merge into one query tree") {
    val input = Map(
      "a[2]" -> Seq("a2"),
      "a[0].x" -> Seq("x0"),
      "a[]" -> Seq("a0"),
      "a[0][]" -> Seq("n0"),
      "a[0].y" -> Seq("y0"),
      "b[k][-1]" -> Seq("minus"),
      "b[k][]" -> Seq("zero"),
      "c" -> Seq.empty[String]
    )
    val expected = Map(
      "a" -> Seq("a0", Map("x" -> Seq("x0"), "y" -> Seq("y0")), Seq("n0"), "a2"),
      "b" -> Map("k" -> Seq("minus", "zero")),
      "c" -> Seq()
    )
    assertEquals(tree(input), expected)
  }

  test("parsing should reject keys that mix objects and sequences, or start with an index") {
    Seq(
      Map("p" -> Seq("1"), "p.number" -> Seq("3")),
      Map("p[0]" -> Seq("1"), "p.number" -> Seq("3")),
      Map("0" -> Seq("1"), "a.b" -> Seq("3")),
      Map("a b.c" -> Seq("1"))
    ).foreach { input =>
      intercept[QuersonException](QueryNode.root(input))
    }
  }

  test("parseQueryString should parse simple key/values") {
    Seq[(Map[String, Seq[String]], QuerySimple)](
      (
        Map(
          "str" -> Seq("text"),
          "strOpt" -> Seq(""), // empty string is considered None !
          "int" -> Seq("42"),
          "uuid" -> Seq(uuid.toString),
          "url" -> Seq("http://example.com"),
          "instant" -> Seq("2007-12-03T10:15:30Z"),
          "ldt" -> Seq("2007-12-03T10:15:30"),
          "duration" -> Seq("PT5H2S"),
          "period" -> Seq("P4M1D")
        ),
        QuerySimple("text", None, 42, uuid, URI.create("http://example.com"), instant, ldt, duration, period)
      )
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QuerySimple]()
      assertEquals(res, expected)
    }
  }

  test("parseQueryString should parse singleton-cases enum") {
    Seq[(Map[String, Seq[String]], QueryEnum)](
      (Map("color" -> Seq("Red")), QueryEnum(Color.Red))
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QueryEnum]()
      assertEquals(res, expected)
    }
  }

  test("parseQueryString should parse sequence") {
    Seq[(Map[String, Seq[String]], QuerySeq)](
      (Map(), QuerySeq(Seq())),
      (Map("a" -> Seq()), QuerySeq(Seq())),
      (Map("a" -> Seq("")), QuerySeq(Seq())), // a single empty value is empty, like `Option`
      (Map("a" -> Seq("a1")), QuerySeq(Seq("a1"))),
      (Map("a" -> Seq("a1", "a2")), QuerySeq(Seq("a1", "a2"))),
      (Map("a[]" -> Seq("a1", "a2")), QuerySeq(Seq("a1", "a2"))),
      (
        Map(
          "a[3]" -> Seq("a3"),
          "a" -> Seq("a0", "a00"),
          "a[]" -> Seq("a0_1", "a0_11"),
          "a[1]" -> Seq("a1")
        ),
        QuerySeq(Seq("a0", "a00", "a0_1", "a0_11", "a1", "a3")) // sorted nicely
      )
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QuerySeq]()
      assertEquals(res, expected)
    }
  }

  test("parseQueryString should parse sequence of sequences") {
    Seq[(Map[String, Seq[String]], QuerySeqSeq)](
      (Map(), QuerySeqSeq(Seq())),
      (Map("a" -> Seq()), QuerySeqSeq(Seq())),
      (Map("a[][]" -> Seq("")), QuerySeqSeq(Seq(Seq("")))),
      (Map("a[][0]" -> Seq("a1")), QuerySeqSeq(Seq(Seq("a1")))),
      (
        Map(
          "a[1][3]" -> Seq("a13"),
          "a[2][3]" -> Seq("a23"),
          "a[][5]" -> Seq("a05"),
          "a[1][1]" -> Seq("a11"),
          "a[0][2]" -> Seq("a02")
        ),
        QuerySeqSeq(
          Seq(
            List("a02", "a05"),
            List("a11", "a13"),
            List("a23")
          )
        ) // sorted nicely
      )
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QuerySeqSeq]()
      assertEquals(res, expected)
    }
  }

  test("parseQueryString should parse nested fields") {
    Seq[(Map[String, Seq[String]], QueryNested)](
      (
        Map(
          "search" -> Seq("text"),
          "p.number" -> Seq("3"),
          "p.size" -> Seq("50")
        ),
        QueryNested("text", Page(3, 50))
      ),
      (
        Map(
          "search" -> Seq("text"),
          "p[number]" -> Seq("3"),
          "p[size]" -> Seq("50")
        ),
        QueryNested("text", Page(3, 50))
      )
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QueryNested]()
      assertEquals(res, expected)
    }
  }

  test("parseQueryString should parse falling back to defaults") {
    Seq[(Map[String, Seq[String]], QueryDefaults)](
      (
        Map(),
        QueryDefaults("default", None, Seq())
      ),
      (
        Map("q" -> Seq("q1"), "opt" -> Seq("optValue"), "seq" -> Seq("seq1", "seq2")),
        QueryDefaults("q1", Some("optValue"), Seq("seq1", "seq2"))
      )
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QueryDefaults]()
      assertEquals(res, expected)
    }

    Seq[(Map[String, Seq[String]], QueryNestedDefaults)](
      (
        Map(),
        QueryNestedDefaults("default", Page(0, 10))
      ),
      (
        Map("search" -> Seq("q1"), "p.number" -> Seq("3"), "p.size" -> Seq("50")),
        QueryNestedDefaults("q1", Page(3, 50))
      )
    ).foreach { case (qsMap, expected) =>
      val res = qsMap.parseQueryString[QueryNestedDefaults]()
      assertEquals(res, expected)
    }

  }

  test("parseQueryString should fall back to defaults of generic and companion-referencing fields") {
    assertEquals(
      Map("a" -> Seq("5")).parseQueryString[QueryGenericDefaults[Int]](),
      QueryGenericDefaults(5, "generic", Seq.empty)
    )
    assertEquals(Map().parseQueryString[QueryCompanionDefaults](), QueryCompanionDefaults(25))
  }

  test("an empty value uses the default, like a missing one") {
    assertEquals(
      "q=&opt=&seq=".parseQueryString[QueryDefaults](),
      QueryDefaults("default", None, Seq.empty)
    )
    assertEquals(
      Map("q" -> Seq(), "seq[]" -> Seq("")).parseQueryString[QueryDefaults](),
      QueryDefaults("default", None, Seq.empty)
    )
    assertEquals("search=&p=".parseQueryString[QueryNestedDefaults](), QueryNestedDefaults("default", Page(0, 10)))
    assertEquals("size=".parseQueryString[QueryCompanionDefaults](), QueryCompanionDefaults(25))
    assertEquals("page=".parseQueryString[(page: Option[Int])](), (page = None))
    assertEquals("tags=".parseQueryString[(tags: Seq[Int])](), (tags = Seq.empty))

    // a field default wins over the instance's
    case class OptDefault(page: Option[Int] = Some(1)) derives QueryStringRW
    assertEquals("page=".parseQueryString[OptDefault](), OptDefault(Some(1)))
  }

  test("an empty value without a default is read as it is") {
    assertEquals("q=".parseQueryString[(q: String)](), (q = ""))
    val ex = intercept[ParsingException]("page=".parseQueryString[(page: Int)]())
    assertEquals(ex.errors, Seq(ParseError("page", "expected Int, got \"\"", Some(""))))
    // several values, one of them empty, are not empty
    val items = intercept[ParsingException]("tags=1&tags=".parseQueryString[(tags: Seq[Int])]())
    assertEquals(items.errors, Seq(ParseError("tags[1]", "expected Int, got \"\"", Some(""))))
  }

  test("repeated values for a scalar are rejected") {
    val ex = intercept[ParsingException](
      "q=a&q=b&page=1&page=1&color=Red&color=Blue&opt=&opt=x&tags=1&tags=2".parseQueryString[
        (q: String, page: Int, color: Color, opt: Option[Int], tags: Seq[Int])
      ]()
    )
    assertEquals(
      ex.errors,
      Seq("q", "page", "color", "opt").map(ParseError(_, "expected one value, got 2 values"))
    )
    val nested = intercept[ParsingException]("p.number=1&p.number=2&p.size=3".parseQueryString[QueryNestedDefaults]())
    assertEquals(nested.errors, Seq(ParseError("p.number", "expected one value, got 2 values")))
  }

  test("parseQueryString should throw nice errors") {

    locally {
      val ex = intercept[ParsingException] { Map().parseQueryString[QuerySimple]() }
      assertEquals(
        ex.errors.toSet,
        Seq("str", "int", "uuid", "url", "instant", "ldt", "duration", "period")
          .map(ParseError(_, "missing", None))
          .toSet
      )
    }

    locally {
      val ex = intercept[ParsingException] {
        Map(
          "str" -> Seq(),
          "int" -> Seq("not_an_int"),
          "uuid" -> Seq("uuidddd_NOT"),
          "url" -> Seq(":://example.com"),
          "instant" -> Seq("2007-12-03T10:15:30"), // missing Z at end
          "ldt" -> Seq("2007-12-03Hmm10:15:30"),
          "duration" -> Seq("PT5H2S_"),
          "period" -> Seq("P4_M1D")
        )
          .parseQueryString[QuerySimple]()
      }
      assertEquals(
        ex.errors,
        Seq(
          ParseError("str", "missing", None),
          ParseError("int", "expected Int, got \"not_an_int\"", Some("not_an_int")),
          ParseError("uuid", "expected UUID like '123e4567-e89b-12d3-a456-426614174000', got \"uuidddd_NOT\"", Some("uuidddd_NOT")),
          ParseError("url", "expected URI, got \":://example.com\"", Some(":://example.com")),
          ParseError("instant", "expected Instant like '2024-01-31T10:15:30Z', got \"2007-12-03T10:15:30\"", Some("2007-12-03T10:15:30")),
          ParseError("ldt", "expected LocalDateTime like '2024-01-31T10:15:30', got \"2007-12-03Hmm10:15:30\"", Some("2007-12-03Hmm10:15:30")),
          ParseError("duration", "expected Duration like 'PT1H30M', got \"PT5H2S_\"", Some("PT5H2S_")),
          ParseError("period", "expected Period like 'P1Y2M3D', got \"P4_M1D\"", Some("P4_M1D"))
        )
      )
    }

    locally {
      val ex = intercept[ParsingException] {
        Map("color" -> Seq("Yellow")).parseQueryString[QueryEnum]()
      }
      assertEquals(
        ex.errors,
        Seq(ParseError("color", """expected one of "Red", "Blue", got "Yellow"""", Some("Yellow")))
      )
    }

    // nested
    locally {
      val ex = intercept[ParsingException] {
        Map().parseQueryString[QueryNested]()
      }
      assertEquals(ex.errors, Seq(ParseError("search", "missing", None), ParseError("p", "missing", None)))
    }

    locally {
      val ex = intercept[ParsingException] {
        Map("p" -> Seq()).parseQueryString[QueryNested]()
      }
      assertEquals(
        ex.errors,
        Seq(ParseError("search", "missing", None), ParseError("p", "expected Page, got a list", None))
      )
    }

    locally {
      val ex = intercept[ParsingException] {
        Map("search" -> Seq(""), "p.number" -> Seq("3a")).parseQueryString[QueryNested]()
      }
      assertEquals(
        ex.errors,
        Seq(ParseError("p.number", "expected Int, got \"3a\"", Some("3a")), ParseError("p.size", "missing", None))
      )
    }
  }

  test("derivation rejects sum types with non-singleton cases") {
    val errors = compileErrors("enum Shape derives QueryStringRW { case Circle(r: Int) }")
    assert(errors.contains("only for an enum of singletons"), errors)
  }

  test("parse data derived from another package") {
    import other_package_givens.given
    val res = Map().parseQueryString[other_package.PageReq]()
    assertEquals(res, other_package.PageReq(42))
  }

  test("parse named tuple") {
    val res = Map("q" -> Seq("searchme"), "page" -> Seq("42")).parseQueryString[(q: String, page: Int)]()
    assertEquals(res, (q = "searchme", page = 42))

    val present = Map("opt" -> Seq("value")).parseQueryString[(opt: Option[String])]()
    assertEquals(present, (opt = Some("value")))

    val empty = Map("opt" -> Seq("")).parseQueryString[(opt: Option[String])]()
    assertEquals(empty, (opt = None))

    val absent = Map.empty[String, Seq[String]].parseQueryString[(opt: Option[String])]()
    assertEquals(absent, (opt = None))

    val invalid = intercept[ParsingException] {
      Map("opt" -> Seq("not_an_int")).parseQueryString[(opt: Option[Int])]()
    }
    assertEquals(invalid.errors, Seq(ParseError("opt[0]", "expected Int, got \"not_an_int\"", Some("not_an_int"))))
  }

  test("parse and write Option wrapping a named tuple") {
    type Named = (name: String, age: Int)
    val value: (person: Option[Named]) = (person = Some((name = "Ada", age = 37)))
    val serialized = value.toQueryStringMap()
    assertEquals(serialized, Map("person[0].name" -> Seq("Ada"), "person[0].age" -> Seq("37")))

    assertEquals(serialized.parseQueryString[(person: Option[Named])](), value)

    val noBrackets = value.toQueryStringMap(Config(seqWriteMode = SeqWriteMode.NoBrackets))
    assertEquals(
      noBrackets,
      Map("person.name" -> Seq("Ada"), "person.age" -> Seq("37"))
    )
    assertEquals(noBrackets.parseQueryString[(person: Option[Named])](), value)

    val noBracketsInvalid = intercept[ParsingException] {
      Map("person.name" -> Seq("Ada"), "person.age" -> Seq("not_an_int"))
        .parseQueryString[(person: Option[Named])]()
    }
    assertEquals(noBracketsInvalid.errors, Seq(ParseError("person.age", "expected Int, got \"not_an_int\"", Some("not_an_int"))))

    val absent = Map.empty[String, Seq[String]].parseQueryString[(person: Option[Named])]()
    assertEquals(absent, (person = None))

    val empty = Map("person" -> Seq("")).parseQueryString[(person: Option[Named])]()
    assertEquals(empty, (person = None))

    val invalid = intercept[ParsingException] {
      Map("person[0].name" -> Seq("Ada"), "person[0].age" -> Seq("not_an_int"))
        .parseQueryString[(person: Option[Named])]()
    }
    assertEquals(invalid.errors, Seq(ParseError("person[0].age", "expected Int, got \"not_an_int\"", Some("not_an_int"))))

    val nested: (person: Option[Option[Named]]) = (person = Some(Some((name = "Ada", age = 37))))
    assertEquals(
      nested.toQueryStringMap().parseQueryString[(person: Option[Option[Named]])](),
      nested
    )
  }

  test("parse union type") {
    locally {
      val res = Map("id" -> Seq("myid1")).parseQueryString[(id: String | Int)]()
      assertEquals(res, (id = "myid1"))
    }
    locally {
      val res = Map("stuff" -> Seq("true")).parseQueryString[(stuff: Int | Boolean)]()
      assertEquals(res, (stuff = true))
    }
    locally {
      val res1 = Map("color" -> Seq("Red")).parseQueryString[QueryEnum | QuerySeq]()
      assertEquals(res1, QueryEnum(Color.Red))
      val res2 = Map("a" -> Seq("Red")).parseQueryString[QueryEnum | QuerySeq]()
      assertEquals(res2, QuerySeq(Seq("Red")))
    }
    locally { // combining named tuples with a union
       val res1 = Map("firstname" -> Seq("Mujo")).parseQueryString[(firstname: String) | (lastname: String)]()
       assertEquals(res1, (firstname = "Mujo"))
       val res2 = Map("lastname" -> Seq("Hrnjica")).parseQueryString[(firstname: String) | (lastname: String)]()
       assertEquals(res2, (lastname = "Hrnjica"))
    }
    locally {
      val res = Map("right" -> Seq("value")).parseQueryString[(left: Option[String]) | (right: String)]()
      assertEquals(res, (right = "value"))
      val absent = Map.empty[String, Seq[String]].parseQueryString[(left: Option[String]) | (right: String)]()
      assertEquals(absent, (left = None))
      val ambiguous = Map("left" -> Seq("left"), "right" -> Seq("right"))
        .parseQueryString[(left: Option[String]) | (right: String)]()
      assertEquals(ambiguous, (left = Some("left")))
    }
    locally {
      type First = (first: Option[String], marker: Option[Int])
      type Second = (second: Option[String])
      type Third = (third: String)

      val suppliedFirst = Map("first" -> Seq("one"), "marker" -> Seq("2"))
        .parseQueryString[First | Second | Third]()
      assertEquals(suppliedFirst, (first = Some("one"), marker = Some(2)))

      val suppliedThird = Map("third" -> Seq("three")).parseQueryString[First | Second | Third]()
      assertEquals(suppliedThird, (third = "three"))
    }
    locally {
      val res = Map("status" -> Seq("2")).parseQueryString[(status: 1 | 2 | 3)]()
      assertEquals(res, (status = 2))
    }
  }

}

package other_package_givens {
  given QueryStringRW[other_package.PageReq] = QueryStringRW.derived
}
