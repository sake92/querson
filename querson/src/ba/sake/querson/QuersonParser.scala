package ba.sake.querson

import scala.collection.mutable
import KeyScanner.NotAnIndex

/* Builds a QueryNode tree from keys with nested segments (`a.b`, `a[0]`, `a[]`).
 * Every key is walked segment by segment straight into one mutable tree. Merging rules:
 * - a named segment holds an object (followed by a name) or a sequence (followed by an index, or last in the key)
 * - every index of a sequence holds its simple values, then at most one nested object and one nested sequence
 * - an object and a sequence under the same name are an error
 * - a blank index (`a[]`) is index 0, and so are values of a key ending with a name (`a`, `a.b`)
 */
private[querson] object QuersonParser {

  private final class ObjBuilder extends ObjNode {
    val fields = mutable.HashMap.empty[String, ObjBuilder | SeqBuilder]
    def get(name: String): QueryNode | Null = fields.getOrElse(name, null)
    def contains(name: String): Boolean = fields.contains(name)
    def names: Iterable[String] = fields.keys
  }

  private final class Slot(val index: Int) {
    val simples = mutable.ArrayBuffer.empty[String]
    var obj: ObjBuilder | Null = null
    var seq: SeqBuilder | Null = null
  }

  private final class SeqBuilder extends SeqNode {
    // usually one or a few indices, so a linear scan beats a sorted map
    val slots = mutable.ArrayBuffer.empty[Slot]
    private var items: Array[QueryNode] | Null = null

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

    def length: Int = sealedItems.length
    def apply(i: Int): QueryNode = sealedItems(i)
    def valueAt(i: Int): String | Null = sealedItems(i) match
      case v: ValueNode => v.value
      case _            => null

    // flattened by index on first read, after all keys are inserted
    private def sealedItems: Array[QueryNode] = {
      if items == null then {
        if slots.length > 1 then slots.sortInPlaceBy(_.index)
        val acc = mutable.ArrayBuffer.empty[QueryNode]
        slots.foreach { slot =>
          slot.simples.foreach(v => acc += ValueNode(v))
          if slot.obj != null then acc += slot.obj.nn
          if slot.seq != null then acc += slot.seq.nn
        }
        items = acc.toArray
      }
      items.nn
    }
  }

  def parse(queryStringMap: Map[String, Seq[String]]): ObjNode = {
    val root = ObjBuilder()
    queryStringMap.foreach { (key, values) => insert(root, key, values) }
    root
  }

  private def insert(root: ObjBuilder, key: String, values: Seq[String]): Unit = {
    val scanner = KeyScanner(key)
    val first = scanner.next()
    if KeyScanner.index(first) != NotAnIndex then throw QuersonException(s"Key '$key' can not start with an index")
    var obj: ObjBuilder = root
    var name: String = first
    var seq: SeqBuilder | Null = null
    var index = 0
    // invariant: the current position is either (obj, name) or, when seq is set, (seq, index)
    while scanner.hasNext do {
      val segment = scanner.next()
      val segIndex = KeyScanner.index(segment)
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
          if slot.seq == null then slot.seq = SeqBuilder()
          seq = slot.seq
          index = segIndex.toInt
        } else {
          if slot.obj == null then slot.obj = ObjBuilder()
          obj = slot.obj.nn
          name = segment
          seq = null
        }
      }
    }
    val leafSlot = if seq == null then seqField(key, obj, name).slot(0) else seq.nn.slot(index)
    leafSlot.simples ++= values
  }

  private def objField(key: String, obj: ObjBuilder, name: String): ObjBuilder =
    obj.fields.getOrElseUpdate(name, ObjBuilder()) match
      case o: ObjBuilder => o
      case _: SeqBuilder => throw QuersonException(s"Unmergeable objects in key '$key': sequence and object")

  private def seqField(key: String, obj: ObjBuilder, name: String): SeqBuilder =
    obj.fields.getOrElseUpdate(name, SeqBuilder()) match
      case s: SeqBuilder => s
      case _: ObjBuilder => throw QuersonException(s"Unmergeable objects in key '$key': object and sequence")
}
