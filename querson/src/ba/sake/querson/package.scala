package ba.sake.querson

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

val DefaultQuersonConfig = Config(SeqWriteMode.Brackets, ObjWriteMode.Dots)

extension (queryStringMap: Map[String, Seq[String]]) {

  /** Parses `T` from decoded query params, where each key maps to its raw values.
    */
  def parseQueryStringMap[T](using rw: QueryStringRW[T]): T =
    rw.parse("", QueryNode.root(queryStringMap))
}

extension [T](value: T)(using rw: QueryStringRW[T]) {

  /** Serializes `T` to query params, in field declaration order. Keys and values are **not** URL encoded.
    *
    * @param config
    *   Configures how to serialize sequences and nested objects
    */
  def toQueryStringMap(config: Config = DefaultQuersonConfig): Map[String, Seq[String]] =
    val out = QueryStringWriter(config)
    rw.write("", value, out)
    out.result()

  /** Serializes `T` to a query string, with keys and values URL encoded.
    *
    * @param config
    *   Configures how to serialize sequences and nested objects
    */
  def toQueryString(config: Config = DefaultQuersonConfig): String =
    toQueryStringMap(config).iterator
      .flatMap { (key, values) =>
        val encodedKey = URLEncoder.encode(key, StandardCharsets.UTF_8.toString)
        values.iterator.map(v => s"$encodedKey=${URLEncoder.encode(v, StandardCharsets.UTF_8.toString)}")
      }
      .mkString("&")
}

case class Config(seqWriteMode: SeqWriteMode, objWriteMode: ObjWriteMode) {
  def withSeqBrackets = copy(seqWriteMode = SeqWriteMode.Brackets)
  def withSeqNoBrackets = copy(seqWriteMode = SeqWriteMode.NoBrackets)
  def withSeqEmptyBrackets = copy(seqWriteMode = SeqWriteMode.EmptyBrackets)

  def withObjBrackets = copy(objWriteMode = ObjWriteMode.Brackets)
  def withObjDots = copy(objWriteMode = ObjWriteMode.Dots)
}

enum SeqWriteMode:
  case Brackets, NoBrackets, EmptyBrackets

enum ObjWriteMode:
  case Brackets, Dots

/* exceptions */
sealed class QuersonException(msg: String, cause: Throwable | Null = null) extends Exception(msg, cause)

final class ParsingException(val errors: Seq[ParseError])
    extends QuersonException(
      "Query string parsing error: " + errors.map(_.text).mkString("; ")
    )
object ParsingException {
  def apply(errors: Seq[ParseError]): ParsingException =
    new ParsingException(errors)
  def apply(pe: ParseError): ParsingException =
    new ParsingException(Seq(pe))
}

case class ParseError(
    path: String,
    msg: String,
    value: Option[Any] = None
) {
  def withPath(p: String) = copy(path = p)
  def withValue(v: Any) = copy(value = Some(v))

  def text: String = value match {
    case Some(v) => s"Key '$path' with value '$v' $msg"
    case None    => s"Key '$path' $msg"
  }
}
