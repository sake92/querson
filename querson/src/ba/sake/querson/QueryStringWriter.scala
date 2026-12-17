package ba.sake.querson

import scala.collection.immutable.SeqMap
import scala.collection.mutable

/** Collects the keys and values QueryStringRW instances write, in the order they are written. */
private[querson] final class QueryStringWriter(options: WriteOptions) {
  private val entries = mutable.LinkedHashMap.empty[String, mutable.ArrayBuffer[String]]

  def add(key: String, value: String): Unit =
    entries.getOrElseUpdate(key, mutable.ArrayBuffer.empty) += value

  /** Key of field `name` of the object at `key` */
  def fieldKey(key: String, name: String): String =
    if key.isEmpty then name
    else
      options.objWriteMode match
        case ObjWriteMode.Brackets => s"$key[$name]"
        case ObjWriteMode.Dots     => s"$key.$name"

  /** Key of item `i` of the sequence at `key` */
  def itemKey(key: String, i: Int): String =
    options.seqWriteMode match
      case SeqWriteMode.NoBrackets    => key
      case SeqWriteMode.EmptyBrackets => s"$key[]"
      case SeqWriteMode.Brackets      => s"$key[$i]"

  def result(): Map[String, Seq[String]] =
    SeqMap.from(entries.iterator.map((key, values) => key -> values.toList))
}
