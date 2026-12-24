package ba.sake.querson

/** A read-only view of query params, as QueryStringRW instances read them. Keys with nested segments (`a.b`, `a[0]`)
  * are parsed into a tree by QuersonParser; a map with only flat keys is read in place, without copying.
  */
private[querson] sealed abstract class QueryNode

private[querson] object QueryNode {

  def root(queryStringMap: Map[String, Seq[String]]): ObjNode =
    if queryStringMap.keysIterator.forall(isFlatKey) then FlatObjNode(queryStringMap)
    else QuersonParser.parse(queryStringMap)

  /** Whether `node` has no value: no values at all, or only one empty one (`page=`, `tags[]=`), as an empty form input
    * sends. A field with a default reads it as missing.
    */
  def isEmpty(node: QueryNode): Boolean = node match
    case v: ValueNode => v.value.isEmpty
    case s: SeqNode =>
      s.length match
        case 0 => true
        case 1 =>
          val value = s.valueAt(0)
          value != null && value.isEmpty
        case _ => false
    case _: ObjNode => false

  /** The same as `KeyScanner.isFieldName`, but written out: every parse checks every key here, and calling it instead
    * made parsing `@flatten` classes about 25% slower on the JVM, and sum types 11%.
    */
  private def isFlatKey(key: String): Boolean =
    key.nonEmpty && key.forall(KeyScanner.isNameChar) && KeyScanner.index(key) == KeyScanner.NotAnIndex
}

private[querson] final class ValueNode(val value: String) extends QueryNode

private[querson] abstract class SeqNode extends QueryNode {
  def length: Int
  def apply(i: Int): QueryNode

  /** The simple value at `i`, or null when that item is an object or a sequence */
  def valueAt(i: Int): String | Null
}

private[querson] abstract class ObjNode extends QueryNode {
  def get(name: String): QueryNode | Null
  def contains(name: String): Boolean
  def names: Iterable[String]
}

/** `obj` without its `name`, like a sum type's case without the discriminator */
private[querson] final class ObjWithout(obj: ObjNode, name: String) extends ObjNode {
  def get(n: String): QueryNode | Null = if n == name then null else obj.get(n)
  def contains(n: String): Boolean = n != name && obj.contains(n)
  def names: Iterable[String] = obj.names.filter(_ != name)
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
