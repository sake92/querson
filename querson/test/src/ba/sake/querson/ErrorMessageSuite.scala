package ba.sake.querson

// The exact messages users see: "<key>: <what was expected>, got <what was found>", like Tupson's.
class ErrorMessageSuite extends munit.FunSuite {
  import ErrorMessageSuite.*

  private def message[T: QueryStringRW](query: String)(using munit.Location): String =
    intercept[ParsingException](query.parseQueryString[T]()).getMessage

  test("errors name the key, the expected type and the value found, joined with ;") {
    assertEquals(message[Page]("number=x&size=10"), """number: expected Int, got "x"""")
    assertEquals(message[Page]("size=10"), "number: missing")
    assertEquals(message[Page](""), "number: missing; size: missing")
    assertEquals(message[QueryNested]("search=a&p.number=1&p.size=y"), """p.size: expected Int, got "y"""")
  }

  test("values that don't parse show an example of the expected form") {
    assertEquals(
      message[(day: java.time.LocalDate)]("day=02/01/2024"),
      """day: expected LocalDate like '2024-01-31', got "02/01/2024""""
    )
  }

  test("wrong shapes name what was found") {
    assertEquals(message[QueryNested]("search=a&p=5"), """p: expected Page, got "5"""")
    assertEquals(message[QueryNested]("search=a&p=5&p=6"), "p: expected Page, got a list")
    assertEquals(message[QueryEnum]("color.x=Red"), "color: expected Color, got an object")
  }

  test("errors about the whole query have no key") {
    assertEquals(message[Int]("a=1"), "expected Int, got an object")
    assertEquals(ParseError("", "expected Int, got an object").text, "expected Int, got an object")
  }

  test("enums list the valid names, and suggest a close one") {
    assertEquals(
      message[QueryEnum]("color=red"),
      """color: expected one of "Red", "Blue", got "red" (did you mean "Red"?)"""
    )
    assertEquals(
      message[QueryEnum]("color=Bl"),
      """color: expected one of "Red", "Blue", got "Bl" (did you mean "Blue"?)"""
    )
    assertEquals(message[QueryEnum]("color=Purple"), """color: expected one of "Red", "Blue", got "Purple"""")
    assertEquals(message[QueryEnum]("color="), """color: expected one of "Red", "Blue", got """"")
  }

  test("long lists of names show five, and equally close names are all suggested") {
    assertEquals(
      message[(planet: Planet)]("planet=Mars"),
      """planet: expected one of "Mercury", "Venus", "Earth", "Mars2", "Jupiter", … (3 more), got "Mars" """ +
        """(did you mean "Mars2"?)"""
    )
    assertEquals(
      message[(planet: Planet)]("planet=Uranos"),
      """planet: expected one of "Mercury", "Venus", "Earth", "Mars2", "Jupiter", … (3 more), got "Uranos" """ +
        """(did you mean "Uranus" or "Uranis"?)"""
    )
  }

  test("literal types name the expected literal") {
    assertEquals(message[(kind: "user")]("kind=admin"), """kind: expected "user", got "admin"""")
  }

  test("custom types: emap and bimap messages show the value") {
    given QueryStringRW[Port] = QueryStringRW[Int].bimap(Port(_))(_.value)
    assertEquals(message[(port: Port)]("port=0"), """port: requirement failed: port must be positive, got "0"""")
    assertEquals(message[(port: Port)]("port=x"), """port: expected Int, got "x"""")
  }

  test("values are quoted with escapes, and long ones are cut to 100 characters") {
    assertEquals(message[Page]("number=a%22b%5Cc&size=1"), """number: expected Int, got "a\"b\\c"""")
    assertEquals(message[Page](s"number=${"9" * 101}x&size=1"), s"""number: expected Int, got "${"9" * 100}…"""")
  }

  test("invalid keys are quoted") {
    val ex = intercept[QuersonException]("a[0=1".parseQueryString[Page]())
    assert(ex.getMessage.contains("\"a[0\""), ex.getMessage)
  }
}

object ErrorMessageSuite {
  enum Planet derives QueryStringRW:
    case Mercury, Venus, Earth, Mars2, Jupiter, Saturn, Uranus, Uranis

  case class Port(value: Int) { require(value > 0, "port must be positive") }
}
