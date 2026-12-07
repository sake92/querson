package ba.sake.querson

/** A read-only view of query params, as QueryStringRW instances read them. Keys with nested segments (`a.b`, `a[0]`)
  * are parsed into a tree by QuersonParser; a map with only flat keys is read in place, without copying.
  */
private[querson] sealed abstract class QueryNode(val tpe: String)

private[querson] object QueryNode {

  def root(queryStringMap: Map[String, Seq[String]]): ObjNode =
    if queryStringMap.keysIterator.forall(isFlatKey) then FlatObjNode(queryStringMap)
    else QuersonParser.parse(queryStringMap)

  private def isFlatKey(key: String): Boolean =
    key.nonEmpty && key.forall(KeyScanner.isNameChar) && KeyScanner.index(key) == KeyScanner.NotAnIndex
}

private[querson] final class ValueNode(val value: String) extends QueryNode("simple value")

private[querson] abstract class SeqNode extends QueryNode("sequence") {
  def length: Int
  def apply(i: Int): QueryNode

  /** The simple value at `i`, or null when that item is an object or a sequence */
  def valueAt(i: Int): String | Null
}

private[querson] abstract class ObjNode extends QueryNode("object") {
  def get(name: String): QueryNode | Null
  def contains(name: String): Boolean
  def names: Iterable[String]
}

/** The values of one key, read in place */
private[querson] final class ValuesNode(values: Seq[String]) extends SeqNode {
  private var indexed: IndexedSeq[String] | Null = null

  def length: Int = values.length
  def apply(i: Int): QueryNode = ValueNode(valueAt(i).nn)
  def valueAt(i: Int): String | Null =
    if i == 0 then values.head
    else {
      if indexed == null then indexed = values.toIndexedSeq
      indexed.nn(i)
    }
}

/** A map with only flat keys, read in place */
private[querson] final class FlatObjNode(queryStringMap: Map[String, Seq[String]]) extends ObjNode {
  def get(name: String): QueryNode | Null =
    val values = queryStringMap.getOrElse(name, null)
    if values == null then null else ValuesNode(values)
  def contains(name: String): Boolean = queryStringMap.contains(name)
  def names: Iterable[String] = queryStringMap.keys
}
