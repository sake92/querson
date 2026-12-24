package ba.sake.querson

import scala.quoted.*

/** Reads `@aliases` at derivation time */
private[querson] object AliasNames {

  /** The names in the `@aliases` of the first of `symbols` that has it, empty without one. `owner` names the annotated
    * definition in errors. They must be distinct string literals, at least one, and none equal to `name`.
    */
  def of(using Quotes)(symbols: List[quotes.reflect.Symbol], name: String, owner: String): List[String] = {
    import quotes.reflect.*
    val annotation = TypeRepr.of[aliases].typeSymbol
    symbols.iterator.filter(!_.isNoSymbol).flatMap(_.getAnnotation(annotation)).nextOption() match
      case None => Nil
      case Some(tree) =>
        def notLiterals = report.errorAndAbort(s"@aliases of $owner must be string literals", tree.pos)
        val names = tree match
          case Apply(_, List(args)) =>
            args.asExprOf[Seq[String]] match
              case Varargs(values) => values.toList.map(_.value.getOrElse(notLiterals))
              case _               => notLiterals
          case _ => notLiterals
        if names.isEmpty then report.errorAndAbort(s"@aliases of $owner needs at least one alias", tree.pos)
        val all = name :: names
        all.diff(all.distinct).headOption.foreach { repeated =>
          report.errorAndAbort(s"@aliases of $owner repeats the name '$repeated'", tree.pos)
        }
        names
  }

  /** The aliases of field `param`, checked to be readable as keys */
  def ofField(using Quotes)(param: quotes.reflect.Symbol, owner: String): List[String] = {
    import quotes.reflect.*
    val names = of(List(param), param.name, owner)
    names.find(!KeyScanner.isFieldName(_)).foreach { invalid =>
      report.errorAndAbort(
        s"@aliases name ${QueryStringRW.quoted(invalid)} of $owner must be a name, without '.', '[', ']'"
      )
    }
    names
  }
}

/** The simple enum `inner`, also reading its cases by their aliases. `labels` has the case name of each alias. */
private[querson] final class AliasedEnumRW[T](inner: QueryStringRW[T], labels: Map[String, String])
    extends QueryStringRW[T] {

  def parse(path: String, node: QueryNode): T | ParseFailure = {
    val value = node match
      case v: ValueNode                => v.value
      case s: SeqNode if s.length == 1 => s.valueAt(0)
      case _                           => null
    val label = if value == null then null else labels.getOrElse(value, null)
    inner.parse(path, if label == null then node else ValueNode(label))
  }

  def write(key: String, value: T, out: QueryStringWriter): Unit = inner.write(key, value, out)
  def typeName: String = inner.typeName
}

private[querson] object AliasedEnumRW {
  def of[T](inner: QueryStringRW[T], labels: Map[String, String]): QueryStringRW[T] =
    if labels.isEmpty then inner else new AliasedEnumRW(inner, labels)
}
