package ba.sake.querson

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

extension (queryStringMap: Map[String, Seq[String]]) {

  /** Parses `T` from decoded query params, where each key maps to its raw values.
    */
  def parseQueryString[T]()(using rw: QueryStringRW[T]): T =
    rw.parse("", QueryNode.root(queryStringMap))
}

extension (rawQueryString: String) {

  /** Decodes a raw query string, without the leading `?`, into params: `a=1&b=x+y&b=%C4%87` gives
    * `Map("a" -> Seq("1"), "b" -> Seq("x y", "ć"))`. Pairs are split on `&` and then on the first `=` before names
    * and values are URL decoded; a pair without `=` has the empty value, and empty pairs are skipped. Malformed UTF-8
    * is replaced by U+FFFD.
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
    rw.parse("", QueryNode.root(rawQueryString.parseQueryStringMap(maxParams)))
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

  /** Serializes `T` to a query string, with keys and values URL encoded.
    *
    * @param config
    *   Configures how to serialize sequences and nested objects
    */
  def toQueryString(config: Config = Config.default): String =
    toQueryStringMap(config).iterator
      .flatMap { (key, values) =>
        val encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8.toString)
        values.iterator.map(v => s"$encodedKey=${URLEncoder.encode(v, StandardCharsets.UTF_8.toString)}")
      }
      .mkString("&")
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

/* exceptions */
sealed class QuersonException(msg: String) extends Exception(msg)

/** A raw query string that can't be decoded: a malformed percent escape, or too many params */
final class InvalidQueryStringException private[querson] (msg: String) extends QuersonException(msg)

/** The query params don't fit the expected type. Reports up to 10 errors. */
final class ParsingException private[querson] (val errors: Seq[ParseError])
    extends QuersonException("Query string parsing error: " + errors.map(_.text).mkString("; "))

private[querson] object ParsingException {
  def apply(errors: Seq[ParseError]): ParsingException = new ParsingException(errors)
  def apply(error: ParseError): ParsingException = new ParsingException(Seq(error))
}

/** An invalid or missing value at key `path`, like `p.number` or `tags[1]` */
case class ParseError(path: String, msg: String, value: Option[Any] = None) {

  /** A message for people; a long value is cut to 100 characters */
  def text: String = value match {
    case Some(v) => s"Key '$path' with value '${ParseError.shown(v.toString)}' $msg"
    case None    => s"Key '$path' $msg"
  }
}

object ParseError {
  private[querson] def shown(text: String): String = if text.length > 100 then text.take(100) + "..." else text
}
