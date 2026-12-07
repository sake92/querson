package ba.sake.querson

import java.net.URI
import java.time.*
import java.util.UUID

import scala.collection.mutable
import scala.compiletime.{constValueTuple, erasedValue, error, summonAll, summonFrom, summonInline}
import scala.deriving.Mirror
import scala.quoted.*
import scala.util.Try
import scala.util.control.NonFatal
import NamedTuple.{AnyNamedTuple, DropNames, Names}

/** Maps a `T` to and from query params. Derive it, or map an existing instance with [[bimap]] or [[emap]].
  */
trait QueryStringRW[T] {

  private[querson] def parse(path: String, node: QueryNode): T

  private[querson] def write(key: String, value: T, out: QueryStringWriter): Unit

  /** Value used when the key is missing */
  private[querson] def default: Option[T] = None

  /** Whether `node` may hold a `T`, to choose a member of a union: an object needs at least one of its fields */
  private[querson] def matches(node: QueryNode): Boolean = true

  /** Converts in both directions. An exception thrown by `read`, like a constructor's `require`, is reported as an
    * error at the value's path, with the exception's message; use [[emap]] to choose the message. The result has no
    * default, see [[withDefault]].
    */
  final def bimap[U](read: T => U)(write: U => T): QueryStringRW[U] =
    mapped(
      (path, value) =>
        try read(value)
        catch {
          case e: QuersonException => throw e
          case NonFatal(e) =>
            val reason = Option(e.getMessage).getOrElse(e.getClass.getSimpleName)
            throw ParsingException(ParseError(path, reason, Some(value)))
        },
      write
    )

  /** Converts in both directions; a `Left(message)` from `read` is reported as an error at the value's path. The result
    * has no default, see [[withDefault]].
    */
  final def emap[U](read: T => Either[String, U])(write: U => T): QueryStringRW[U] =
    mapped(
      (path, value) =>
        read(value) match {
          case Right(result) => result
          case Left(message) => throw ParsingException(ParseError(path, message, Some(value)))
        },
      write
    )

  /** This instance, using `value` when the key is missing */
  final def withDefault(value: T): QueryStringRW[T] = {
    val self = this
    new QueryStringRW[T] {
      def parse(path: String, node: QueryNode): T = self.parse(path, node)
      def write(key: String, v: T, out: QueryStringWriter): Unit = self.write(key, v, out)
      override def default: Option[T] = Some(value)
      override def matches(node: QueryNode): Boolean = self.matches(node)
    }
  }

  private[querson] final def mapped[U](read: (String, T) => U, write: U => T): QueryStringRW[U] = {
    val self = this
    val writeU = write
    new QueryStringRW[U] {
      def parse(path: String, node: QueryNode): U = read(path, self.parse(path, node))
      def write(key: String, value: U, out: QueryStringWriter): Unit = self.write(key, writeU(value), out)
      override def matches(node: QueryNode): Boolean = self.matches(node)
    }
  }
}

object QueryStringRW extends LowPriorityQueryStringRWInstances {

  def apply[T](using instance: QueryStringRW[T]): QueryStringRW[T] = instance

  given QueryStringRW[String] with {
    private[querson] def parse(path: String, node: QueryNode): String = node match
      case v: ValueNode => v.value
      case s: SeqNode =>
        if s.length == 0 then throw ParsingException(ParseError(path, "is missing"))
        val value = s.valueAt(0)
        if value == null then invalidType(path, s) else value
      case o: ObjNode => invalidType(path, o)

    private[querson] def write(key: String, value: String, out: QueryStringWriter): Unit =
      out.add(key, value)

    private def invalidType(path: String, node: QueryNode): Nothing =
      throw ParsingException(ParseError(path, s"has invalid type: ${node.tpe}"))
  }

  given [T <: Singleton](using v: ValueOf[T]): QueryStringRW[T] = {
    val expected = v.value.toString
    QueryStringRW[String].emap(str => Either.cond(str == expected, v.value, s"expected literal '$expected'"))(
      _.toString
    )
  }

  given QueryStringRW[Boolean] = fromString("Boolean")(_.toBooleanOption)
  given QueryStringRW[Int] = fromString("Int")(_.toIntOption)
  given QueryStringRW[Long] = fromString("Long")(_.toLongOption)
  given QueryStringRW[Double] = fromString("Double")(_.toDoubleOption)
  given QueryStringRW[UUID] = fromString("UUID")(str => Try(UUID.fromString(str)).toOption)
  given QueryStringRW[URI] = fromString("URI")(str => Try(URI(str)).toOption)
  given QueryStringRW[Instant] = fromString("Instant")(str => Try(Instant.parse(str)).toOption)
  given QueryStringRW[LocalDate] = fromString("LocalDate")(str => Try(LocalDate.parse(str)).toOption)
  given QueryStringRW[LocalDateTime] = fromString("LocalDateTime")(str => Try(LocalDateTime.parse(str)).toOption)
  given QueryStringRW[Duration] = fromString("Duration")(str => Try(Duration.parse(str)).toOption)
  given QueryStringRW[Period] = fromString("Period")(str => Try(Period.parse(str)).toOption)

  /** A type written with `toString`, and read with `parse`; `None` is reported as "invalid <name>" */
  private[querson] def fromString[T](name: String)(parse: String => Option[T]): QueryStringRW[T] =
    QueryStringRW[String].mapped(
      (path, str) => parse(str).getOrElse(throw ParsingException(ParseError(path, s"invalid $name", Some(str)))),
      _.toString
    )

  /* collections */

  /** Reads the first value that is not an empty string, so `?opt=` is `None` */
  given [T](using rw: QueryStringRW[T]): QueryStringRW[Option[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Option[T] = node match
      case v: ValueNode => Option.when(v.value.nonEmpty)(rw.parse(path, v))
      case s: SeqNode =>
        var i = 0
        while i < s.length && s.valueAt(i) == "" do i += 1
        Option.when(i < s.length)(rw.parse(s"$path[$i]", s(i)))
      case o: ObjNode => Some(rw.parse(path, o))

    private[querson] def write(key: String, value: Option[T], out: QueryStringWriter): Unit =
      value.foreach(v => rw.write(out.itemKey(key, 0), v, out))

    override private[querson] def default: Option[Option[T]] = Some(None)
  }

  given [T](using rw: QueryStringRW[T]): QueryStringRW[Seq[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Seq[T] = parseItems(path, node, "Seq")

    private[querson] def write(key: String, values: Seq[T], out: QueryStringWriter): Unit =
      writeItems(key, values, out)

    override private[querson] def default: Option[Seq[T]] = Some(Seq.empty)
  }

  given [T](using rw: QueryStringRW[T]): QueryStringRW[Set[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Set[T] = parseItems(path, node, "Set").toSet

    private[querson] def write(key: String, values: Set[T], out: QueryStringWriter): Unit =
      writeItems(key, values, out)

    override private[querson] def default: Option[Set[T]] = Some(Set.empty)
  }

  private def parseItems[T](path: String, node: QueryNode, expected: String)(using rw: QueryStringRW[T]): Vector[T] =
    node match
      case s: SeqNode =>
        val acc = Vector.newBuilder[T]
        val errors = ParseErrors()
        var i = 0
        while i < s.length do {
          errors.collect(acc += rw.parse(s"$path[$i]", s(i)))
          i += 1
        }
        errors.throwIfAny()
        acc.result()
      case other => typeMismatch(path, expected, other)

  private def writeItems[T](key: String, values: Iterable[T], out: QueryStringWriter)(using
      rw: QueryStringRW[T]
  ): Unit = {
    var i = 0
    values.foreach { v =>
      rw.write(out.itemKey(key, i), v, out)
      i += 1
    }
  }

  /* derived instances */

  /** Derives an instance for a case class, or for an enum with singleton cases only (written as the case name) */
  inline def derived[T](using m: Mirror.Of[T]): QueryStringRW[T] =
    inline m match
      case p: Mirror.ProductOf[T] =>
        ProductRW[T](
          labels[p.MirroredElemLabels],
          instances[p.MirroredElemTypes],
          defaultValues[T],
          args => p.fromProduct(Tuple.fromArray(args))
        )
      case s: Mirror.SumOf[T] =>
        enumRW[T](labels[s.MirroredElemLabels], singletons[s.MirroredElemTypes, T], s.ordinal)

  private[querson] def enumRW[T](labels: Array[String], values: List[T], ordinal: T => Int): QueryStringRW[T] = {
    val byLabel = labels.zip(values).toMap
    val possible = labels.map(l => s"'$l'").mkString(", ")
    QueryStringRW[String].emap { label =>
      byLabel.get(label).toRight(s"Enum value not found: '$label'. Possible values: $possible")
    }(value => labels(ordinal(value)))
  }

  private inline def singletons[Elems <: Tuple, T]: List[T] =
    inline erasedValue[Elems] match
      case _: EmptyTuple     => Nil
      case _: (elem *: rest) => singleton[elem, T] :: singletons[rest, T]

  private inline def singleton[E, T]: T =
    summonFrom {
      case v: ValueOf[E] => v.value.asInstanceOf[T]
      case _ =>
        error("Cannot derive QueryStringRW for a sum type with non-singleton cases, only for an enum of singletons")
    }

  inline given autoderiveUnion[T: IsUnion]: QueryStringRW[T] = ${ deriveUnion[T] }

  private def deriveUnion[T: Type](using Quotes): Expr[QueryStringRW[T]] = {
    import quotes.reflect.*
    TypeRepr.of[T].dealias match
      case OrType(left, right) =>
        left.asType match
          case '[l] =>
            right.asType match
              case '[r] =>
                '{
                  UnionRW[T](
                    summonInline[QueryStringRW[l]].asInstanceOf[QueryStringRW[Any]],
                    summonInline[QueryStringRW[r]].asInstanceOf[QueryStringRW[Any]],
                    // named tuples erase to plain tuples, so `(a: X) | (b: X)` always writes the left one
                    (value: T) => value.isInstanceOf[l @unchecked]
                  )
                }
      case _ => report.errorAndAbort(s"Cannot derive QueryStringRW for non-union type ${Type.show[T]}")
  }

  // Calls the compiler-generated `Companion.<init>$default$N` method for each field with a default.
  // Unlike reading the default expression's tree, this works without -Yretain-trees.
  private inline def defaultValues[T]: Array[Option[() => Any]] = ${ defaultValuesExpr[T] }

  private def defaultValuesExpr[T: Type](using Quotes): Expr[Array[Option[() => Any]]] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val sym = tpe.typeSymbol
    val companion = sym.companionModule
    val terms = sym.primaryConstructor.paramSymss.flatten
      .filter(_.isTerm)
      .zipWithIndex
      .map { case (param, i) =>
        val defaultValue = Option
          .when(param.flags.is(Flags.HasDefault)) {
            companion.declaredMethod(s"$$lessinit$$greater$$default$$${i + 1}").headOption
          }
          .flatten
          .map { defaultMethod =>
            val select = Ref(companion).select(defaultMethod)
            val takesTypeParams = defaultMethod.paramSymss.headOption.exists(_.exists(_.isType))
            val call = if takesTypeParams then select.appliedToTypes(tpe.typeArgs) else select
            call.asExprOf[Any]
          }
        defaultValue match
          case None        => '{ None }
          case Some(value) => '{ Some(() => $value) }
      }
    '{ Array(${ Varargs(terms) }*) }
  }

  private[querson] def typeMismatch(path: String, expected: String, node: QueryNode): Nothing =
    throw ParsingException(ParseError(path, s"should be $expected but it is ${node.tpe}"))
}

private[querson] trait LowPriorityQueryStringRWInstances {

  inline given autoderiveNamedTuple[T <: AnyNamedTuple]: QueryStringRW[T] = {
    val fieldLabels = labels[Names[T]]
    ProductRW[T](
      fieldLabels,
      instances[DropNames[T]],
      Array.fill(fieldLabels.length)(None),
      args => Tuple.fromArray(args).asInstanceOf[T]
    )
  }

  protected inline def labels[Labels <: Tuple]: Array[String] =
    constValueTuple[Labels].toArray.map(_.toString)

  protected inline def instances[Elems <: Tuple]: Array[QueryStringRW[Any]] =
    summonAll[Tuple.Map[Elems, QueryStringRW]].toArray.map(_.asInstanceOf[QueryStringRW[Any]])
}

/** A case class or named tuple, read from an object and written field by field. Errors of all fields are reported. */
private[querson] final class ProductRW[T](
    labels: Array[String],
    instances: Array[QueryStringRW[Any]],
    defaults: Array[Option[() => Any]],
    construct: Array[Any] => T
) extends QueryStringRW[T] {

  def parse(path: String, node: QueryNode): T = node match
    case obj: ObjNode =>
      val args = new Array[Any](labels.length)
      val errors = ParseErrors()
      var i = 0
      while i < labels.length do {
        val label = labels(i)
        def keyPath = if path.isEmpty then label else s"$path.$label"
        val field = obj.get(label)
        errors.collect {
          args(i) =
            if field != null then instances(i).parse(keyPath, field)
            else
              defaults(i) match
                case Some(default) => default()
                case None => instances(i).default.getOrElse(throw ParsingException(ParseError(keyPath, "is missing")))
        }
        i += 1
      }
      errors.throwIfAny()
      construct(args)
    case other => QueryStringRW.typeMismatch(path, "Object", other)

  def write(key: String, value: T, out: QueryStringWriter): Unit = {
    val product = value.asInstanceOf[Product]
    var i = 0
    while i < labels.length do {
      instances(i).write(out.fieldKey(key, labels(i)), product.productElement(i), out)
      i += 1
    }
  }

  override def matches(node: QueryNode): Boolean = node match
    case obj: ObjNode => labels.exists(obj.contains)
    case _            => false
}

/** `left | right`: reads `right` when only it matches, else tries `left` first */
private[querson] final class UnionRW[T](left: QueryStringRW[Any], right: QueryStringRW[Any], isLeft: T => Boolean)
    extends QueryStringRW[T] {

  def parse(path: String, node: QueryNode): T =
    if !left.matches(node) && right.matches(node) then right.parse(path, node).asInstanceOf[T]
    else
      try left.parse(path, node).asInstanceOf[T]
      catch case _: QuersonException => right.parse(path, node).asInstanceOf[T]

  def write(key: String, value: T, out: QueryStringWriter): Unit =
    if isLeft(value) then left.write(key, value, out) else right.write(key, value, out)

  override def matches(node: QueryNode): Boolean = left.matches(node) || right.matches(node)
}

/** Collects the errors of several values, to report them all at once */
private final class ParseErrors {
  private var errors: mutable.ArrayBuffer[ParseError] | Null = null

  inline def collect(inline body: Unit): Unit =
    try body
    catch {
      case pe: ParsingException =>
        if errors == null then errors = mutable.ArrayBuffer.empty
        errors.nn ++= pe.errors
    }

  def throwIfAny(): Unit =
    if errors != null then throw ParsingException(errors.nn.toSeq)
}
