package ba.sake.querson

extension (queryStringMap: Map[String, Seq[String]]) {

  /** Parses `T` from decoded query params, where each key maps to its raw values.
    */
  def parseQueryString[T]()(using rw: QueryStringRW[T]): T =
    parsedOrThrow(rw.parse("", QueryNode.root(queryStringMap)))

  /** Like [[parseQueryString]], but returns the errors instead of throwing a `ParsingException`. Exceptions are slow on
    * Scala.js and Scala Native, so this is the faster way to reject invalid params there.
    */
  def parseQueryStringEither[T]()(using rw: QueryStringRW[T]): Either[Seq[ParseError], T] =
    parsedOrLeft(rw.parse("", QueryNode.root(queryStringMap)))
}

/** The value, or the errors thrown once, as a `ParsingException` */
private def parsedOrThrow[T](parsed: T | ParseFailure): T = parsed match
  case failure: ParseFailure => throw ParsingException(failure.errors)
  case value                 => value.asInstanceOf[T]

private def parsedOrLeft[T](parsed: T | ParseFailure): Either[Seq[ParseError], T] = parsed match
  case failure: ParseFailure => Left(failure.errors)
  case value                 => Right(value.asInstanceOf[T])

extension (rawQueryString: String) {

  /** Decodes a raw query string, without the leading `?`, into params: `a=1&b=x+y&b=%C4%87` gives `Map("a" -> Seq("1"),
    * "b" -> Seq("x y", "ć"))`. Pairs are split on `&` and then on the first `=` before names and values are URL
    * decoded; a pair without `=` has the empty value, and empty pairs are skipped. Malformed UTF-8 is replaced by
    * U+FFFD.
    *
    * @param maxParams
    *   The most pairs accepted, repeated names included. Each pair costs a map update, so this bounds the work an
    *   untrusted query can cause.
    * @throws InvalidQueryStringException
    *   on a malformed percent escape (`%`, `%4`, `%ZZ`) or more than `maxParams` pairs
    */
  def parseQueryStringMap(maxParams: Int = 1000): Map[String, Seq[String]] =
    require(maxParams >= 0, s"maxParams must not be negative, but was $maxParams")
    QueryStringDecoder.decode(rawQueryString, maxParams)

  /** Decodes a raw query string, without the leading `?`, and parses `T` from it, like
    * `"p.number=2&tags[]=a".parseQueryString[Search]()`. See `parseQueryStringMap` for how it is decoded.
    *
    * @param maxParams
    *   The most pairs accepted, repeated names included
    * @throws InvalidQueryStringException
    *   on a malformed percent escape or more than `maxParams` pairs
    * @throws ParsingException
    *   when the params don't fit `T`
    */
  def parseQueryString[T](maxParams: Int = 1000)(using rw: QueryStringRW[T]): T =
    parsedOrThrow(rw.parse("", QueryNode.root(rawQueryString.parseQueryStringMap(maxParams))))

  /** Like [[parseQueryString]], but returns the errors instead of throwing a `ParsingException`. Exceptions are slow on
    * Scala.js and Scala Native, so this is the faster way to reject invalid params there.
    *
    * @param maxParams
    *   The most pairs accepted, repeated names included
    * @throws InvalidQueryStringException
    *   on a malformed percent escape or more than `maxParams` pairs: the query string can't be decoded at all
    */
  def parseQueryStringEither[T](maxParams: Int = 1000)(using rw: QueryStringRW[T]): Either[Seq[ParseError], T] =
    parsedOrLeft(rw.parse("", QueryNode.root(rawQueryString.parseQueryStringMap(maxParams))))
}

extension [T](value: T)(using rw: QueryStringRW[T]) {

  /** Serializes `T` to query params, in field declaration order. Keys and values are **not** URL encoded.
    *
    * @param config
    *   Configures how to serialize sequences and nested objects
    */
  def toQueryStringMap(config: Config = Config.default): Map[String, Seq[String]] =
    val out = QueryStringWriter(config)
    rw.write("", value, out)
    out.result()

  /** Serializes `T` to a query string, with keys and values URL encoded as `application/x-www-form-urlencoded`: UTF-8,
    * a space as `+`, and only ASCII letters, digits and `*-._` unescaped. A lone surrogate is written as U+FFFD.
    *
    * @param config
    *   Configures how to serialize sequences and nested objects
    */
  def toQueryString(config: Config = Config.default): String =
    QueryStringEncoder.encode(toQueryStringMap(config))
}

/** How to write sequences and nested objects */
case class Config(seqWriteMode: SeqWriteMode = SeqWriteMode.Brackets, objWriteMode: ObjWriteMode = ObjWriteMode.Dots) {
  def withSeqBrackets: Config = copy(seqWriteMode = SeqWriteMode.Brackets)
  def withSeqNoBrackets: Config = copy(seqWriteMode = SeqWriteMode.NoBrackets)
  def withSeqEmptyBrackets: Config = copy(seqWriteMode = SeqWriteMode.EmptyBrackets)

  def withObjBrackets: Config = copy(objWriteMode = ObjWriteMode.Brackets)
  def withObjDots: Config = copy(objWriteMode = ObjWriteMode.Dots)
}

object Config {

  /** Brackets for sequences (`tags[0]`), dots for nested objects (`p.number`) */
  val default: Config = Config()
}

enum SeqWriteMode:
  case Brackets, NoBrackets, EmptyBrackets

enum ObjWriteMode:
  case Brackets, Dots

/** Reads and writes the fields of a nested case class as if they were declared in the enclosing one, without a prefix:
  * `case class Search(q: String, @flatten paging: Paging)` reads `q=scala&page=2&size=20`.
  */
final class flatten extends scala.annotation.StaticAnnotation

/** Reads and writes a `Seq`, `List`, `Vector` or `Set` field as one value, its items joined with `separator`:
  * `@delimited(",") tags: Seq[String]` reads `tags=a,b,c`. Repeated keys are read too, and empty items are skipped.
  */
final class delimited(separator: String) extends scala.annotation.StaticAnnotation

/** Collects the params no other field reads, in a `Map[String, Seq[String]]`, and writes them back: keep the rest of a
  * URL, like `utm_source`, without modelling it. Keys are relative to the object, like `utm_source` or `f.x`.
  */
final class other extends scala.annotation.StaticAnnotation

/** The key holding the case name of a sum type with fields, instead of `@type`: `@discriminator("kind") enum Filter` */
final class discriminator(name: String) extends scala.annotation.StaticAnnotation

/* exceptions */

/** Querson's exceptions have no stack trace: it would point into Querson, not at the cause, which the message names.
  * Recording it is also slow, especially on Scala Native, where a failed parse would cost hundreds of microseconds.
  */
sealed class QuersonException(msg: String) extends Exception(msg, null, true, false)

/** A raw query string that can't be decoded: a malformed percent escape, or too many params */
final class InvalidQueryStringException private[querson] (msg: String) extends QuersonException(msg)

/** The query params don't fit the expected type. Reports up to 10 errors. */
final class ParsingException private[querson] (val errors: Seq[ParseError])
    extends QuersonException(errors.map(_.text).mkString("; "))

private[querson] object ParsingException {
  def apply(errors: Seq[ParseError]): ParsingException = new ParsingException(errors)
  def apply(error: ParseError): ParsingException = new ParsingException(Seq(error))
}

/** One problem in the query params: where (`path`, like `p.number` or `tags[1]`, empty for the whole query), what
  * (`msg`, like `expected Int, got "x"`), and the value found there, if any.
  */
case class ParseError(path: String, msg: String, value: Option[Any] = None) {

  /** "p.number: expected Int, got "x"" */
  def text: String = if path.isEmpty then msg else s"$path: $msg"
}
