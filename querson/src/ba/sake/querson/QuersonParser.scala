package ba.sake.querson

import scala.collection.mutable

/* Builds QueryStringData from keys with nested segments (`a.b`, `a[0]`, `a[]`).
 * Every key is walked segment by segment straight into one mutable tree, which is converted to QueryStringData at
 * the end. Merging rules:
 * - a named segment holds an object (followed by a name) or a sequence (followed by an index, or last in the key)
 * - every index of a sequence holds its simple values, then at most one nested object and one nested sequence
 * - an object and a sequence under the same name are an error
 * - a blank index (`a[]`) is index 0, and so are values of a key ending with a name (`a`, `a.b`)
 */
private[querson] object QuersonParser {

  private final class ObjNode {
    val fields = mutable.HashMap.empty[String, ObjNode | SeqNode]
  }

  private final class Slot(val index: Int) {
    val simples = mutable.ArrayBuffer.empty[String]
    var obj: ObjNode | Null = null
    var seq: SeqNode | Null = null
  }

  private final class SeqNode {
    // usually one or a few indices, so a linear scan beats a sorted map
    val slots = mutable.ArrayBuffer.empty[Slot]
    def slot(index: Int): Slot = {
      var i = 0
      while i < slots.length do {
        val s = slots(i)
        if s.index == index then return s
        i += 1
      }
      val s = Slot(index)
      slots += s
      s
    }
  }

  def parse(qsMap: QueryStringMap): QueryStringData.Obj = {
    val root = ObjNode()
    qsMap.foreach { (key, values) => insert(root, key, values) }
    toData(root)
  }

  private def insert(root: ObjNode, key: String, values: Seq[String]): Unit = {
    val scanner = KeyScanner(key)
    val first = scanner.next()
    if indexOf(first) != NotAnIndex then throw QuersonException(s"Key '$key' can not start with an index")
    var obj: ObjNode = root
    var name: String = first
    var seq: SeqNode | Null = null
    var index = 0
    // invariant: exactly one of (obj, name) or (seq, index) is the current position
    while scanner.hasNext do {
      val segment = scanner.next()
      val segIndex = indexOf(segment)
      if seq == null then {
        if segIndex != NotAnIndex then {
          seq = seqField(key, obj, name)
          index = segIndex.toInt
        } else {
          obj = objField(key, obj, name)
          name = segment
        }
      } else {
        val slot = seq.nn.slot(index)
        if segIndex != NotAnIndex then {
          if slot.seq == null then slot.seq = SeqNode()
          seq = slot.seq
          index = segIndex.toInt
        } else {
          if slot.obj == null then slot.obj = ObjNode()
          obj = slot.obj.nn
          name = segment
          seq = null
        }
      }
    }
    val leafSlot = if seq == null then seqField(key, obj, name).slot(0) else seq.nn.slot(index)
    leafSlot.simples ++= values
  }

  private val NotAnIndex = Long.MinValue

  /** Index of a segment as `toIntOption` reads it, with a blank segment (`a[]`) meaning 0, or `NotAnIndex` for a name.
    * Checks the first character first, so names don't pay for a failed int parse.
    */
  private def indexOf(segment: String): Long =
    if segment.isEmpty then 0
    else {
      val c = segment.charAt(0)
      if (c >= '0' && c <= '9') || c == '+' || c == '-' then segment.toIntOption.fold(NotAnIndex)(_.toLong)
      else NotAnIndex
    }

  private def objField(key: String, obj: ObjNode, name: String): ObjNode =
    obj.fields.getOrElseUpdate(name, ObjNode()) match
      case o: ObjNode => o
      case _: SeqNode => throw QuersonException(s"Unmergeable objects in key '$key': sequence and object")

  private def seqField(key: String, obj: ObjNode, name: String): SeqNode =
    obj.fields.getOrElseUpdate(name, SeqNode()) match
      case s: SeqNode => s
      case _: ObjNode => throw QuersonException(s"Unmergeable objects in key '$key': object and sequence")

  private def toData(obj: ObjNode): QueryStringData.Obj = {
    val fields = Map.newBuilder[String, QueryStringData]
    obj.fields.foreach { (name, node) =>
      fields += name -> (node match
        case o: ObjNode => toData(o)
        case s: SeqNode => toData(s)
      )
    }
    QueryStringData.Obj(fields.result())
  }

  private def toData(seq: SeqNode): QueryStringData.Sequence = {
    // TODO doesnt work for List[List[T]]
    val slots = if seq.slots.length > 1 then seq.slots.sortInPlaceBy(_.index) else seq.slots
    val values = Vector.newBuilder[QueryStringData]
    slots.foreach { slot =>
      slot.simples.foreach(v => values += QueryStringData.Simple(v))
      if slot.obj != null then values += toData(slot.obj.nn)
      if slot.seq != null then values += toData(slot.seq.nn)
    }
    QueryStringData.Sequence(values.result())
  }
}
