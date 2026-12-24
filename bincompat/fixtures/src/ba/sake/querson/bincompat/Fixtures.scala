package ba.sake.querson.bincompat

import java.time.LocalDate
import ba.sake.querson.*

/* Compiled against the last Querson release only (see deder.pkl), so every derived instance and every call below is
 * bytecode from that release. The bincompat-test module runs it with the current Querson. */

enum Color derives QueryStringRW:
  case Red, Blue

case class Paging(page: Int = 1, size: Int = 20) derives QueryStringRW

case class Search(
    q: String,
    color: Option[Color],
    since: Option[LocalDate],
    @delimited(",") tags: Seq[String],
    ids: Set[Int],
    counts: Map[String, Int],
    @flatten paging: Paging,
    @other rest: Map[String, Seq[String]]
) derives QueryStringRW

case class Box[A](value: A, label: String = "box")
object Box {
  given QueryStringRW[Box[Int]] = QueryStringRW.derived
}

enum Filter derives QueryStringRW:
  case Range(min: Int, max: Int = 100)
  case All

@discriminator("kind")
sealed trait Shape derives QueryStringRW
case class Circle(r: Int) extends Shape
case object Dot extends Shape

case class Email(value: String)
object Email {
  given QueryStringRW[Email] = QueryStringRW[String]
    .emap(s => Either.cond(s.contains("@"), Email(s), "must contain @"))(_.value)
    .withName("Email")
    .withExample("a@b.c")
}

final case class Check(name: String, expected: Any, run: () => Any)

object Checks {

  private def errors(parse: => Any): List[String] =
    try {
      parse
      Nil
    } catch { case e: ParsingException => e.errors.map(_.text).toList }

  private val query = "q=x&color=Red&since=2024-01-31&tags=a%2Cb&ids%5B0%5D=1&counts.a=2&page=3&size=20&utm=y"
  private val search = Search(
    "x",
    Some(Color.Red),
    Some(LocalDate.of(2024, 1, 31)),
    Seq("a", "b"),
    Set(1),
    Map("a" -> 2),
    Paging(3),
    Map("utm" -> Seq("y"))
  )

  val all: List[Check] = List(
    Check("product: read", search, () => query.parseQueryString[Search]()),
    Check(
      "product: write",
      query.replace("color=", "color%5B0%5D=").replace("since=", "since%5B0%5D="),
      () => search.toQueryString()
    ),
    Check(
      "product: errors",
      Left(Seq(ParseError("q", "missing"), ParseError("page", "expected Int, got \"x\"", Some("x")))),
      () => "page=x".parseQueryStringEither[Search]()
    ),
    Check("generic product", Box(1), () => "value=1".parseQueryString[Box[Int]]()),
    Check("simple enum", (c = Color.Blue), () => "c=Blue".parseQueryString[(c: Color)]()),
    Check(
      "simple enum: errors",
      List("""c: expected one of "Red", "Blue", got "red" (did you mean "Red"?)"""),
      () => errors("c=red".parseQueryString[(c: Color)]())
    ),
    Check("enum with fields: read", Filter.Range(1), () => "@type=Range&min=1".parseQueryString[Filter]()),
    Check("enum with fields: write", "%40type=All", () => (Filter.All: Filter).toQueryString()),
    Check("sealed trait: read", Circle(2), () => "kind=Circle&r=2".parseQueryString[Shape]()),
    Check("sealed trait: write", "kind=Dot", () => (Dot: Shape).toQueryString()),
    Check("named tuple", "a=1&b=x", () => (a = 1, b = "x").toQueryString()),
    Check("union: read", (id = true), () => "id=true".parseQueryString[(id: Int | Boolean)]()),
    Check("union: write", "id=5", () => (id = 5: Int | Boolean).toQueryString()),
    Check("literal", (v = "v1"), () => "v=v1".parseQueryString[(v: "v1" | "v2")]()),
    Check(
      "custom instance",
      List("""e: must contain @, got "x""""),
      () => errors("e=x".parseQueryString[(e: Email)]())
    ),
    Check(
      "write options",
      Map("p[page]" -> Seq("1"), "p[size]" -> Seq("20"), "s" -> Seq("a", "b")),
      () =>
        (p = Paging(), s = Seq("a", "b")).toQueryStringMap(
          WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets).withObjWriteMode(ObjWriteMode.Brackets)
        )
    ),
    Check("decode", Map("a" -> Seq("1", "2")), () => "a=1&a=2".parseQueryStringMap())
  )
}
