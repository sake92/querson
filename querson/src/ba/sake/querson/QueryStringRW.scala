package ba.sake.querson

import java.net.URI
import java.time.*
import java.util.UUID

import scala.collection.mutable
import scala.compiletime.{constValue, constValueTuple, erasedValue, error, summonAll, summonFrom, summonInline}
import scala.deriving.Mirror
import scala.quoted.*
import scala.util.Try
import scala.util.control.NonFatal
import NamedTuple.{AnyNamedTuple, DropNames, Names}

/** Maps a `T` to and from query params. Derive it, or map an existing instance with [[bimap]] or [[emap]].
  */
trait QueryStringRW[T] {

  /** The value, or the errors: they are returned, not thrown, as exceptions are slow on Scala.js and Scala Native */
  private[querson] def parse(path: String, node: QueryNode): T | ParseFailure

  private[querson] def write(key: String, value: T, out: QueryStringWriter): Unit

  /** Value used when the key is missing */
  private[querson] def default: Option[T] = None

  /** Whether `node` may hold a `T`, to choose a member of a union: an object needs at least one of its fields */
  private[querson] def matches(node: QueryNode): Boolean = true

  /** The type named in errors: "expected <typeName>, got ..." */
  private[querson] def typeName: String

  /** An example value shown in errors, like "expected LocalDate like '2024-01-31'", or null */
  private[querson] def example: String | Null = null

  /** Converts in both directions. An exception thrown by `read`, like a constructor's `require`, is reported as an
    * error at the value's path, with the exception's message; use [[emap]] to choose the message. The result has no
    * default, see [[withDefault]].
    */
  final def bimap[U](read: T => U)(write: U => T): QueryStringRW[U] =
    mapped(
      (path, value) =>
        try read(value)
        catch {
          case e: ParsingException => ParseFailure(e.errors)
          case e: QuersonException => throw e
          case NonFatal(e) =>
            QueryStringRW.failed(path, Option(e.getMessage).getOrElse(e.getClass.getSimpleName), value)
        },
      write
    )

  /** Converts in both directions; a `Left(message)` from `read` is reported as an error at the value's path, as
    * `message, got "value"`. An exception thrown by `read` is not caught: it is a bug, not invalid input, and its
    * message is not shown to the client; use [[bimap]] to report exceptions as errors. The result has no default, see
    * [[withDefault]].
    */
  final def emap[U](read: T => Either[String, U])(write: U => T): QueryStringRW[U] =
    mapped(
      (path, value) =>
        read(value) match {
          case Right(result) => result
          case Left(message) => QueryStringRW.failed(path, message, value)
        },
      write
    )

  /** This instance, using `value` when the key is missing */
  final def withDefault(value: T): QueryStringRW[T] = {
    val self = this
    new QueryStringRW[T] {
      def parse(path: String, node: QueryNode): T | ParseFailure = self.parse(path, node)
      def write(key: String, v: T, out: QueryStringWriter): Unit = self.write(key, v, out)
      override def default: Option[T] = Some(value)
      override def matches(node: QueryNode): Boolean = self.matches(node)
      def typeName: String = self.typeName
      override def example: String | Null = self.example
    }
  }

  /** This instance, naming `name` as the expected type in its errors: "expected UserId" instead of the type it was
    * mapped from, "expected Int".
    */
  final def withName(name: String): QueryStringRW[T] = this match
    case described: DescribedRW[T @unchecked] => DescribedRW(described.inner, name, described.exampleText)
    case _                                    => DescribedRW(this, name, null)

  /** This instance, showing `example` in its errors: "expected LocalDate like '2024-01-31'" */
  final def withExample(example: String): QueryStringRW[T] = this match
    case described: DescribedRW[T @unchecked] => DescribedRW(described.inner, described.name, example)
    case _                                    => DescribedRW(this, null, example)

  private[querson] final def mapped[U](read: (String, T) => U | ParseFailure, write: U => T): QueryStringRW[U] = {
    val self = this
    val writeU = write
    new QueryStringRW[U] {
      def parse(path: String, node: QueryNode): U | ParseFailure =
        ParseFailure.flatMap(self.parse(path, node))(read(path, _))
      def write(key: String, value: U, out: QueryStringWriter): Unit = self.write(key, writeU(value), out)
      override def matches(node: QueryNode): Boolean = self.matches(node)
      def typeName: String = self.typeName
      override def example: String | Null = self.example
    }
  }
}

object QueryStringRW extends LowPriorityQueryStringRWInstances {

  def apply[T](using instance: QueryStringRW[T]): QueryStringRW[T] = instance

  given QueryStringRW[String] = FromStringRW[String]("String", null, Some(_))

  given [T <: Singleton](using v: ValueOf[T]): QueryStringRW[T] = {
    val expected = v.value.toString
    QueryStringRW[String].emap(str => Either.cond(str == expected, v.value, s"expected ${quoted(expected)}"))(
      _.toString
    )
  }

  given QueryStringRW[Boolean] = FromStringRW("Boolean", "true", _.toBooleanOption)
  given QueryStringRW[Int] = FromStringRW("Int", null, _.toIntOption)
  given QueryStringRW[Long] = FromStringRW("Long", null, _.toLongOption)
  given QueryStringRW[Double] = FromStringRW("Double", null, _.toDoubleOption)
  given QueryStringRW[Float] = FromStringRW("Float", null, _.toFloatOption)
  given QueryStringRW[Short] = FromStringRW("Short", null, _.toShortOption)
  given QueryStringRW[Byte] = FromStringRW("Byte", null, _.toByteOption)

  /** Parsing a long digit string takes superlinear time, so longer values are rejected as invalid */
  private val MaxBigNumberLength = 1000
  given QueryStringRW[BigInt] = FromStringRW("BigInt", null, bigNumber(BigInt(_)))
  given QueryStringRW[BigDecimal] = FromStringRW("BigDecimal", null, bigNumber(BigDecimal(_)))
  private def bigNumber[T](parse: String => T)(str: String): Option[T] =
    if str.length > MaxBigNumberLength then None else Try(parse(str)).toOption
  given QueryStringRW[UUID] =
    FromStringRW("UUID", "123e4567-e89b-12d3-a456-426614174000", str => Try(UUID.fromString(str)).toOption)
  given QueryStringRW[URI] = FromStringRW("URI", null, str => Try(URI(str)).toOption)
  given QueryStringRW[Instant] =
    FromStringRW("Instant", "2024-01-31T10:15:30Z", str => Try(Instant.parse(str)).toOption)
  given QueryStringRW[LocalDate] = FromStringRW("LocalDate", "2024-01-31", str => Try(LocalDate.parse(str)).toOption)
  given QueryStringRW[LocalDateTime] =
    FromStringRW("LocalDateTime", "2024-01-31T10:15:30", str => Try(LocalDateTime.parse(str)).toOption)
  given QueryStringRW[Duration] = FromStringRW("Duration", "PT1H30M", str => Try(Duration.parse(str)).toOption)
  given QueryStringRW[Period] = FromStringRW("Period", "P1Y2M3D", str => Try(Period.parse(str)).toOption)
  given QueryStringRW[LocalTime] = FromStringRW("LocalTime", "10:15:30", str => Try(LocalTime.parse(str)).toOption)
  given QueryStringRW[OffsetDateTime] = FromStringRW(
    "OffsetDateTime",
    "2024-01-31T10:15:30+01:00",
    str => Try(OffsetDateTime.parse(str)).toOption
  )
  given QueryStringRW[ZoneOffset] = FromStringRW("ZoneOffset", "+01:00", str => Try(ZoneOffset.of(str)).toOption)
  given QueryStringRW[OffsetTime] =
    FromStringRW("OffsetTime", "10:15:30+01:00", str => Try(OffsetTime.parse(str)).toOption)
  given QueryStringRW[ZonedDateTime] = FromStringRW(
    "ZonedDateTime",
    "2024-01-31T10:15:30+01:00[Europe/Paris]",
    str => Try(ZonedDateTime.parse(str)).toOption
  )
  given QueryStringRW[ZoneId] = FromStringRW("ZoneId", "Europe/Paris", str => Try(ZoneId.of(str)).toOption)
  given QueryStringRW[MonthDay] = FromStringRW("MonthDay", "--01-31", str => Try(MonthDay.parse(str)).toOption)
  given QueryStringRW[YearMonth] = FromStringRW("YearMonth", "2024-01", str => Try(YearMonth.parse(str)).toOption)
  given QueryStringRW[Year] = FromStringRW("Year", "2024", str => Try(Year.parse(str)).toOption)
  given QueryStringRW[DayOfWeek] =
    enumRW("DayOfWeek", DayOfWeek.values.map(_.name), DayOfWeek.values.toList, _.ordinal)
  given QueryStringRW[Month] = enumRW("Month", Month.values.map(_.name), Month.values.toList, _.ordinal)

  /* collections */

  /** `None` when there is no value or one empty one (`?opt=`), else reads what `T` reads */
  given [T](using rw: QueryStringRW[T]): QueryStringRW[Option[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Option[T] | ParseFailure = node match
      case _ if QueryNode.isEmpty(node) => None
      case s: SeqNode if s.length == 1  => ParseFailure.map(rw.parse(s"$path[0]", s(0)))(Some(_))
      case other                        => ParseFailure.map(rw.parse(path, other))(Some(_))

    private[querson] def write(key: String, value: Option[T], out: QueryStringWriter): Unit =
      value.foreach(v => rw.write(out.itemKey(key, 0), v, out))

    override private[querson] def default: Option[Option[T]] = Some(None)
    private[querson] def typeName: String = rw.typeName
    override private[querson] def example: String | Null = rw.example
  }

  given [T](using rw: QueryStringRW[T]): QueryStringRW[Seq[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Seq[T] | ParseFailure =
      parseItems(path, node, "Seq")

    private[querson] def write(key: String, values: Seq[T], out: QueryStringWriter): Unit =
      writeItems(key, values, out)

    override private[querson] def default: Option[Seq[T]] = Some(Seq.empty)
    private[querson] def typeName: String = "Seq"
  }

  given [T](using rw: QueryStringRW[T]): QueryStringRW[List[T]] with {
    private[querson] def parse(path: String, node: QueryNode): List[T] | ParseFailure =
      ParseFailure.map(parseItems(path, node, "List"))(_.toList)

    private[querson] def write(key: String, values: List[T], out: QueryStringWriter): Unit =
      writeItems(key, values, out)

    override private[querson] def default: Option[List[T]] = Some(Nil)
    private[querson] def typeName: String = "List"
  }

  given [T](using rw: QueryStringRW[T]): QueryStringRW[Vector[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Vector[T] | ParseFailure =
      parseItems(path, node, "Vector")

    private[querson] def write(key: String, values: Vector[T], out: QueryStringWriter): Unit =
      writeItems(key, values, out)

    override private[querson] def default: Option[Vector[T]] = Some(Vector.empty)
    private[querson] def typeName: String = "Vector"
  }

  given [T](using rw: QueryStringRW[T]): QueryStringRW[Set[T]] with {
    private[querson] def parse(path: String, node: QueryNode): Set[T] | ParseFailure =
      ParseFailure.map(parseItems(path, node, "Set"))(_.toSet)

    private[querson] def write(key: String, values: Set[T], out: QueryStringWriter): Unit =
      writeItems(key, values, out)

    override private[querson] def default: Option[Set[T]] = Some(Set.empty)
    private[querson] def typeName: String = "Set"
  }

  /** An object with any keys, `filter.status=open` or `filter[status]=open` */
  given [V](using vrw: QueryStringRW[V]): QueryStringRW[Map[String, V]] with {
    private[querson] def parse(path: String, node: QueryNode): Map[String, V] | ParseFailure = node match
      case obj: ObjNode =>
        val acc = Map.newBuilder[String, V]
        var errors: ParseErrors | Null = null
        val names = obj.names.iterator
        while names.hasNext && (errors == null || !errors.full) do {
          val name = names.next()
          vrw.parse(if path.isEmpty then name else s"$path.$name", obj.get(name).nn) match
            case failure: ParseFailure => errors = ParseErrors.add(errors, failure)
            case value                 => acc += name -> value.asInstanceOf[V]
        }
        if errors != null then errors.failure else acc.result()
      case other => wrongShape(path, "Map", null, other)

    private[querson] def write(key: String, values: Map[String, V], out: QueryStringWriter): Unit =
      values.foreach((k, v) => vrw.write(out.fieldKey(key, mapKey(k)), v, out))

    override private[querson] def default: Option[Map[String, V]] = Some(Map.empty)
    override private[querson] def matches(node: QueryNode): Boolean = node.isInstanceOf[ObjNode]
    private[querson] def typeName: String = "Map"

    /** `k`, checked to read back as the same name, not as an index or more segments */
    private def mapKey(k: String): String =
      if !KeyScanner.isFieldName(k) then
        throw QuersonException(
          s"Map key ${quoted(k)} can't be read back: " +
            "it must not be empty, a number, or contain '.', '[', ']' or whitespace"
        )
      k
  }

  private def parseItems[T](path: String, node: QueryNode, expected: String)(using
      rw: QueryStringRW[T]
  ): Vector[T] | ParseFailure =
    node match
      case s: SeqNode =>
        val acc = Vector.newBuilder[T]
        var errors: ParseErrors | Null = null
        var i = 0
        while i < s.length && (errors == null || !errors.full) do {
          rw.parse(s"$path[$i]", s(i)) match
            case failure: ParseFailure => errors = ParseErrors.add(errors, failure)
            case value                 => acc += value.asInstanceOf[T]
          i += 1
        }
        if errors != null then errors.failure else acc.result()
      case other => wrongShape(path, expected, null, other)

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

  /** Derives an instance for a case class, or for an enum or sealed trait: with singleton cases only it is written as
    * the case name, else as an object with a discriminator, `@type` unless renamed with `@discriminator`.
    */
  inline def derived[T](using m: Mirror.Of[T]): QueryStringRW[T] =
    inline m match
      case p: Mirror.ProductOf[T] =>
        ProductRW[T](
          constValue[p.MirroredLabel],
          labels[p.MirroredElemLabels],
          instances[p.MirroredElemTypes],
          defaultValues[T],
          flattenedFields[T],
          delimiters[T],
          otherField[T],
          fieldAliases[T],
          args => p.fromProduct(Tuple.fromArray(args))
        )
      case s: Mirror.SumOf[T] =>
        inline if allSingletons[s.MirroredElemTypes] then
          CaseNamesRW.of(
            enumRW[T](
              constValue[s.MirroredLabel],
              labels[s.MirroredElemLabels],
              singletons[s.MirroredElemTypes, T],
              s.ordinal
            ),
            caseAliases[T],
            fallbackCase[T]
          )
        else
          SumRW[T](
            constValue[s.MirroredLabel],
            discriminatorKey[T],
            labels[s.MirroredElemLabels],
            caseInstances[s.MirroredElemTypes],
            caseAliases[T],
            fallbackCase[T],
            s.ordinal
          )

  private[querson] def enumRW[T](
      name: String,
      labels: Array[String],
      values: List[T],
      ordinal: T => Int
  ): QueryStringRW[T] = {
    val byLabel = labels.zip(values).toMap
    val possible = oneOf(labels)
    QueryStringRW[String]
      .mapped(
        (path, label) => {
          byLabel.get(label) match
            case Some(value) => value
            case None =>
              val suggested = Suggestions.didYouMean(label, labels)
              val note = if suggested == null then "" else s" ($suggested)"
              ParseFailure(path, s"$possible, got ${quoted(label)}$note", Some(label))
        },
        value => labels(ordinal(value))
      )
      .withName(name)
  }

  private transparent inline def allSingletons[Elems <: Tuple]: Boolean =
    inline erasedValue[Elems] match
      case _: EmptyTuple => true
      case _: (elem *: rest) =>
        summonFrom {
          case _: ValueOf[`elem`] => allSingletons[rest]
          case _                  => false
        }

  private inline def caseInstances[Elems <: Tuple]: Array[QueryStringRW[Any]] =
    inline erasedValue[Elems] match
      case _: EmptyTuple     => Array.empty
      case _: (elem *: rest) => caseInstance[elem] +: caseInstances[rest]

  private inline def caseInstance[E]: QueryStringRW[Any] =
    summonFrom {
      case v: ValueOf[E] => SingletonCaseRW(v.value)
      case m: Mirror.ProductOf[E] =>
        ProductRW[E](
          constValue[m.MirroredLabel],
          labels[m.MirroredElemLabels],
          instances[m.MirroredElemTypes],
          defaultValues[E],
          flattenedFields[E],
          delimiters[E],
          otherField[E],
          fieldAliases[E],
          args => m.fromProduct(Tuple.fromArray(args))
        ).asInstanceOf[QueryStringRW[Any]]
      case _ => error("Cannot derive QueryStringRW for a nested sealed type, only for case classes and singletons")
    }

  /** The discriminator key of a sum type: `@type`, like in Tupson, or the one of its `@discriminator`. Checks at compile time that it
    * is a valid key, and that no case reads it as a field, its flattened fields' included.
    */
  private inline def discriminatorKey[T]: String = ${ discriminatorKeyExpr[T] }

  private def discriminatorKeyExpr[T: Type](using Quotes): Expr[String] = {
    import quotes.reflect.*
    val sum = TypeRepr.of[T].dealias.typeSymbol
    val key = sum.getAnnotation(TypeRepr.of[discriminator].typeSymbol) match
      case None => "@type"
      case Some(annotation) =>
        annotation match
          case Apply(_, List(Literal(StringConstant(key))))              => key
          case Apply(_, List(NamedArg(_, Literal(StringConstant(key))))) => key
          case _ => report.errorAndAbort(s"@discriminator needs a constant key: ${sum.name}")
    if !KeyScanner.isFieldName(key) then
      report.errorAndAbort(s"@discriminator key ${quoted(key)} of ${sum.name} must be a name, without '.', '[', ']'")

    def check(tpe: TypeRepr, location: String): Unit = {
      val cls = tpe.typeSymbol
      cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm).foreach { param =>
        val fieldLocation = s"$location.${param.name}"
        if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then {
          val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
          check(tpe.memberType(field).widenTermRefByName.dealias, fieldLocation)
        } else if (param.name :: AliasNames.ofField(param, fieldLocation)).contains(key) &&
          !param.hasAnnotation(TypeRepr.of[other].typeSymbol)
        then
          report.errorAndAbort(s"Discriminator '$key' of ${sum.name} clashes with the field $fieldLocation")
      }
    }
    sum.children.filter(_.isClassDef).foreach(child => check(child.typeRef, s"${sum.name}.${child.name}"))
    Expr(key)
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
    checkNamedTuples[T]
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
                    // named tuples erase to plain tuples: checkNamedTuples rejects those this can't tell apart
                    (value: T) => value.isInstanceOf[l @unchecked]
                  )
                }
      case _ => report.errorAndAbort(s"Cannot derive QueryStringRW for non-union type ${Type.show[T]}")
  }

  /** Named tuples are plain tuples at runtime, so writing a union can't tell apart those with as many fields, and could
    * use the wrong names. Reading could, by the keys, but an instance does both: rejects such unions.
    */
  private def checkNamedTuples[T: Type](using Quotes): Unit = {
    import quotes.reflect.*

    def members(tpe: TypeRepr): List[TypeRepr] = tpe.dealias match
      case OrType(left, right) => members(left) ++ members(right)
      case other               => List(other)

    /* The types in a tuple type, written as `(A, B)` or `A *: B *: EmptyTuple` */
    def elements(tuple: TypeRepr): List[TypeRepr] = tuple.dealias match
      case AppliedType(cons, List(head, tail)) if cons.typeSymbol == TypeRepr.of[*:].typeSymbol =>
        head :: elements(tail)
      case AppliedType(_, args) => args
      case _                    => Nil

    /* Each named tuple, shown like "(a: Int, b: String)", with its number of fields */
    val tuples = members(TypeRepr.of[T]).collect {
      case tpe @ AppliedType(_, List(names, values)) if tpe <:< TypeRepr.of[AnyNamedTuple] =>
        val fields = elements(names).zip(elements(values)).map { (name, value) =>
          val label = name match
            case ConstantType(StringConstant(label)) => label
            case other                               => other.show
          s"$label: ${value.show(using Printer.TypeReprShortCode)}"
        }
        fields.mkString("(", ", ", ")") -> fields.length
    }
    for {
      ((left, leftSize), i) <- tuples.zipWithIndex
      (right, rightSize) <- tuples.drop(i + 1)
      // above 22 fields they all have the same runtime class
      if leftSize == rightSize || (leftSize > 22 && rightSize > 22)
    } report.errorAndAbort(
      s"Cannot derive QueryStringRW for the union of $left and $right: named tuples with the same number of fields " +
        "can't be told apart at runtime. Use case classes, or an enum or sealed trait."
    )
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

  /** Which fields are `@flatten`ed. Checks at compile time that each is a case class, not flattened into itself, and
    * that no two fields, flattened ones' included, read the same key.
    */
  private inline def flattenedFields[T]: Array[Boolean] = ${ flattenedFieldsExpr[T] }

  private def flattenedFieldsExpr[T: Type](using Quotes): Expr[Array[Boolean]] = {
    import quotes.reflect.*
    val flattenAnnotation = TypeRepr.of[flatten].typeSymbol
    def params(cls: Symbol): List[Symbol] = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm)

    /* The keys a case class reads, each with the field it comes from, like `Search.paging.page` */
    def keys(tpe: TypeRepr, location: String, ancestors: Set[Symbol]): List[(String, String)] = {
      val cls = tpe.typeSymbol
      params(cls).flatMap { param =>
        val fieldLocation = s"$location.${param.name}"
        if param.hasAnnotation(TypeRepr.of[other].typeSymbol) then {
          if ancestors.size > 1 then
            report.errorAndAbort(s"@other is not supported in a @flatten class: $fieldLocation")
          Nil
        } else if param.hasAnnotation(flattenAnnotation) then {
          val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
          val fieldTpe = tpe.memberType(field).widenTermRefByName.dealias
          val fieldCls = fieldTpe.typeSymbol
          if !fieldCls.flags.is(Flags.Case) || fieldCls.flags.is(Flags.Module) || fieldCls.isNoSymbol then
            report.errorAndAbort(s"@flatten requires a case class: $fieldLocation")
          if ancestors.contains(fieldCls) then report.errorAndAbort(s"Recursive @flatten at $fieldLocation")
          keys(fieldTpe, fieldLocation, ancestors + fieldCls)
        } else (param.name :: AliasNames.ofField(param, fieldLocation)).map(_ -> fieldLocation)
      }
    }

    val tpe = TypeRepr.of[T].dealias
    val cls = tpe.typeSymbol
    keys(tpe, cls.name, Set(cls)).groupBy(_._1).toList.sortBy(_._1).foreach { (key, fields) =>
      if fields.length > 1 then
        report.error(s"Key '$key' is read by more than one field: ${fields.map(_._2).mkString(", ")}")
    }
    val flags = params(cls).map(param => Expr(param.hasAnnotation(flattenAnnotation)))
    '{ Array(${ Varargs(flags) }*) }
  }

  /** The aliases of each field, or null. Checks at compile time that a `@flatten` or `@other` field has none; that they
    * don't clash with other keys is checked in [[flattenedFields]].
    */
  private inline def fieldAliases[T]: Array[Array[String] | Null] = ${ fieldAliasesExpr[T] }

  private def fieldAliasesExpr[T: Type](using Quotes): Expr[Array[Array[String] | Null]] = {
    import quotes.reflect.*
    val cls = TypeRepr.of[T].dealias.typeSymbol
    val names = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm).map { param =>
      val location = s"${cls.name}.${param.name}"
      if param.hasAnnotation(TypeRepr.of[fallback].typeSymbol) then
        report.errorAndAbort(s"@fallback goes on a case of an enum or sum type, not on a field: $location")
      AliasNames.ofField(param, location) match
        case Nil => '{ null }
        case found =>
          if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then
            report.errorAndAbort(s"Cannot combine @flatten and @aliases on $location")
          if param.hasAnnotation(TypeRepr.of[other].typeSymbol) then
            report.errorAndAbort(s"Cannot combine @other and @aliases on $location")
          '{ Array[String](${ Varargs(found.map(Expr(_))) }*) }
    }
    '{ Array[Array[String] | Null](${ Varargs(names) }*) }
  }

  /** The case name of each alias of an enum's or sum type's cases. Checks at compile time that no two cases share one.
    */
  private inline def caseAliases[T]: Map[String, String] = ${ caseAliasesExpr[T] }

  private def caseAliasesExpr[T: Type](using Quotes): Expr[Map[String, String]] = {
    import quotes.reflect.*
    val sum = TypeRepr.of[T].dealias.typeSymbol
    val cases = sum.children.map { child =>
      val name = child.name.stripSuffix("$")
      name -> AliasNames.of(List(child, child.moduleClass, child.companionModule), name, s"${sum.name}.$name")
    }
    cases.flatMap((name, aliases) => (name :: aliases).map(_ -> name)).groupBy(_._1).toList.sortBy(_._1).foreach {
      (read, names) =>
        if names.length > 1 then
          report.errorAndAbort(
            s"Name '$read' is read by more than one case of ${sum.name}: ${names.map(_._2).mkString(", ")}"
          )
    }
    val pairs = cases.flatMap((name, aliases) => aliases.map(alias => Expr(alias -> name)))
    '{ Map[String, String](${ Varargs(pairs) }*) }
  }

  /** The name of the `@fallback` case of an enum or sum type, or null. Checks at compile time that there is at most one.
    */
  private inline def fallbackCase[T]: String | Null = ${ fallbackCaseExpr[T] }

  private def fallbackCaseExpr[T: Type](using Quotes): Expr[String | Null] = {
    import quotes.reflect.*
    val annotation = TypeRepr.of[fallback].typeSymbol
    val sum = TypeRepr.of[T].dealias.typeSymbol
    val names = sum.children
      .filter(c => List(c, c.moduleClass, c.companionModule).exists(s => !s.isNoSymbol && s.hasAnnotation(annotation)))
      .map(_.name.stripSuffix("$"))
    names match
      case Nil        => '{ null }
      case List(name) => Expr(name)
      case _ => report.errorAndAbort(s"Only one @fallback case is allowed in ${sum.name}: ${names.mkString(", ")}")
  }

  /** The separator of each `@delimited` field, or null. Checks at compile time that it is a non-empty constant, on a
    * `Seq`, `List`, `Vector` or `Set` field that is not `@flatten`ed.
    */
  private inline def delimiters[T]: Array[String | Null] = ${ delimitersExpr[T] }

  private def delimitersExpr[T: Type](using Quotes): Expr[Array[String | Null]] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val cls = tpe.typeSymbol
    val separators = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm).map { param =>
      val location = s"${cls.name}.${param.name}"
      param.getAnnotation(TypeRepr.of[delimited].typeSymbol) match
        case None => '{ null }
        case Some(annotation) =>
          val separator = annotation match
            case Apply(_, List(Literal(StringConstant(sep))))              => sep
            case Apply(_, List(NamedArg(_, Literal(StringConstant(sep))))) => sep
            case _ => report.errorAndAbort(s"@delimited needs a constant separator: $location")
          if separator.isEmpty then report.errorAndAbort(s"@delimited needs a non-empty separator: $location")
          if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then
            report.errorAndAbort(s"Cannot combine @flatten and @delimited on $location")
          val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
          val fieldTpe = tpe.memberType(field).widenTermRefByName.dealias
          val isCollection = Seq(TypeRepr.of[Seq[?]], TypeRepr.of[List[?]], TypeRepr.of[Vector[?]], TypeRepr.of[Set[?]])
            .exists(fieldTpe <:< _)
          if !isCollection then report.errorAndAbort(s"@delimited requires a Seq, List, Vector or Set: $location")
          Expr(separator)
    }
    '{ Array[String | Null](${ Varargs(separators) }*) }
  }

  /** The index of the `@other` field, or -1. Checks at compile time that there is at most one, of type `Map[String,
    * Seq[String]]`, and not also `@flatten` or `@delimited`.
    */
  private inline def otherField[T]: Int = ${ otherFieldExpr[T] }

  private def otherFieldExpr[T: Type](using Quotes): Expr[Int] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[T].dealias
    val cls = tpe.typeSymbol
    val params = cls.primaryConstructor.paramSymss.flatten.filter(_.isTerm)
    val others = params.zipWithIndex.filter((param, _) => param.hasAnnotation(TypeRepr.of[other].typeSymbol))
    if others.length > 1 then
      report.errorAndAbort(
        s"Only one @other field is allowed: ${others.map(o => s"${cls.name}.${o._1.name}").mkString(", ")}"
      )
    others.headOption match
      case None => Expr(-1)
      case Some((param, index)) =>
        val location = s"${cls.name}.${param.name}"
        if param.hasAnnotation(TypeRepr.of[flatten].typeSymbol) then
          report.errorAndAbort(s"Cannot combine @flatten and @other on $location")
        if param.hasAnnotation(TypeRepr.of[delimited].typeSymbol) then
          report.errorAndAbort(s"Cannot combine @delimited and @other on $location")
        val field = cls.caseFields.find(_.name == param.name).getOrElse(param)
        if !(tpe.memberType(field).widenTermRefByName.dealias =:= TypeRepr.of[Map[String, Seq[String]]]) then
          report.errorAndAbort(s"@other requires Map[String, Seq[String]]: $location")
        Expr(index)
  }

  /** Reports a node that is not what `expected` reads: "expected Page, got "5"", "expected Int, got an object" */
  private[querson] def wrongShape(
      path: String,
      expected: String,
      example: String | Null,
      node: QueryNode
  ): ParseFailure = {
    val value: String | Null = node match
      case v: ValueNode                => v.value
      case s: SeqNode if s.length == 1 => s.valueAt(0)
      case _                           => null
    if value != null then failed(path, expectation(expected, example), value)
    else
      val actual = node match
        case _: ObjNode => "an object"
        case _          => "a list"
      ParseFailure(path, s"${expectation(expected, example)}, got $actual")
  }

  /** Reports `value` at `path`: "problem, got "value"" */
  private[querson] def failed(path: String, problem: String, value: Any): ParseFailure =
    ParseFailure(path, s"$problem, got ${quoted(value.toString)}", Some(value))

  /** "expected LocalDate like '2024-01-31'", or "expected Int" without an example */
  private[querson] def expectation(name: String, example: String | Null): String =
    if example == null then s"expected $name" else s"expected $name like '$example'"

  /** "expected one of "Red", "Blue"", naming up to five */
  private def oneOf(names: Array[String]): String = {
    val shown = names.iterator.take(5).map(quoted).mkString(", ")
    if names.length <= 5 then s"expected one of $shown" else s"expected one of $shown, … (${names.length - 5} more)"
  }

  /** `text` in double quotes, with `"` and `\` escaped, cut to 100 characters */
  private[querson] def quoted(text: String): String = {
    val shown = if text.length > 100 then text.take(100) + "…" else text
    "\"" + shown.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
  }
}

private[querson] trait LowPriorityQueryStringRWInstances {

  inline given autoderiveNamedTuple[T <: AnyNamedTuple]: QueryStringRW[T] = {
    val fieldLabels = labels[Names[T]]
    ProductRW[T](
      "Object",
      fieldLabels,
      instances[DropNames[T]],
      Array.fill(fieldLabels.length)(None),
      Array.fill(fieldLabels.length)(false),
      Array.fill[String | Null](fieldLabels.length)(null),
      -1,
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
    val typeName: String,
    labels: Array[String],
    instances: Array[QueryStringRW[Any]],
    defaults: Array[Option[() => Any]],
    flattened: Array[Boolean],
    delimiters: Array[String | Null],
    other: Int,
    aliases: Array[Array[String] | Null],
    construct: Array[Any] => T
) extends QueryStringRW[T] {

  /** Without aliases. Also called by instances derived with Querson 0.26: keep the signature. */
  def this(
      typeName: String,
      labels: Array[String],
      instances: Array[QueryStringRW[Any]],
      defaults: Array[Option[() => Any]],
      flattened: Array[Boolean],
      delimiters: Array[String | Null],
      other: Int,
      construct: Array[Any] => T
  ) = this(
    typeName,
    labels,
    instances,
    defaults,
    flattened,
    delimiters,
    other,
    Array.fill[Array[String] | Null](labels.length)(null),
    construct
  )

  /** The names this class reads from its object, its flattened fields' included */
  private[querson] lazy val knownNames: Set[String] =
    labels.indices.iterator.flatMap { i =>
      if flattened(i) then instances(i).asInstanceOf[ProductRW[?]].knownNames
      else if i == other then Nil
      else {
        val others = aliases(i)
        if others == null then List(labels(i)) else labels(i) :: others.toList
      }
    }.toSet

  /** The name field `i` has in `obj`: its own, else the first alias there; its own when missing */
  private def presentName(obj: ObjNode, i: Int): String = {
    val label = labels(i)
    val others = aliases(i)
    if others == null || obj.contains(label) then label else others.find(obj.contains).getOrElse(label)
  }

  /** Another name of field `i` in `obj` than `name`, or null */
  private def repeatedName(obj: ObjNode, i: Int, name: String): String | Null = {
    val others = aliases(i)
    if others == null then null else others.find(alias => alias != name && obj.contains(alias)).orNull
  }

  flattened.indices.foreach { i =>
    if flattened(i) && !instances(i).isInstanceOf[ProductRW[?]] then
      throw QuersonException(s"@flatten ${labels(i)} of $typeName needs a derived QueryStringRW of a case class")
  }

  def parse(path: String, node: QueryNode): T | ParseFailure = node match
    case obj: ObjNode =>
      val args = new Array[Any](labels.length)
      var errors: ParseErrors | Null = null
      var i = 0
      while i < labels.length && (errors == null || !errors.full) do {
        val label = presentName(obj, i)
        val repeated = repeatedName(obj, i, label)
        def pathOf(name: String) = if path.isEmpty then name else s"$path.$name"
        def keyPath = pathOf(label)
        val field =
          if flattened(i) || i == other then null
          else {
            val values = obj.get(label)
            val separator = delimiters(i)
            if values == null || separator == null then values else DelimitedValues.split(values, separator)
          }
        val value: Any | ParseFailure =
          if repeated != null then
            ParseFailure(pathOf(repeated), s"same param as ${QueryStringRW.quoted(label)}, expected only one of them")
          else if i == other then OtherKeys.read(obj, knownNames)
          else if flattened(i) then
            // reads its fields from this object; its own default only when none of them are here
            defaults(i) match
              case Some(default) if !instances(i).matches(obj) => default()
              case _                                           => instances(i).parse(path, obj)
          else if field != null && !QueryNode.isEmpty(field) then instances(i).parse(keyPath, field)
          else
            // missing or empty (`page=`): use a default, else report it; an empty value as the instance reads it
            defaults(i) match
              case Some(default) => default()
              case None =>
                instances(i).default match
                  case Some(value) => value
                  case None =>
                    if field == null then ParseFailure(keyPath, "missing")
                    else instances(i).parse(keyPath, field)
        value match
          case failure: ParseFailure => errors = ParseErrors.add(errors, failure)
          case _                     => args(i) = value
        i += 1
      }
      if errors != null then errors.failure else construct(args)
    case other => QueryStringRW.wrongShape(path, typeName, null, other)

  def write(key: String, value: T, out: QueryStringWriter): Unit = {
    val product = value.asInstanceOf[Product]
    var i = 0
    while i < labels.length do {
      val fieldKey = if flattened(i) then key else out.fieldKey(key, labels(i))
      val separator = delimiters(i)
      if i == other then
        OtherKeys.write(key, product.productElement(i).asInstanceOf[Map[String, Seq[String]]], knownNames, out)
      else if separator == null then instances(i).write(fieldKey, product.productElement(i), out)
      else DelimitedValues.write(fieldKey, product.productElement(i), instances(i), separator, out)
      i += 1
    }
  }

  override def matches(node: QueryNode): Boolean = node match
    case obj: ObjNode =>
      labels.indices.exists { i =>
        if flattened(i) then instances(i).matches(obj) else i != other && obj.contains(presentName(obj, i))
      }
    case _ => false
}

/** A `@delimited` field: one value per key, its items joined with a separator, like `tags=a,b,c` */
private[querson] object DelimitedValues {

  /** All the values, each split on `separator`, without empty items: `tags=a,b&tags=c,` is `a`, `b`, `c` */
  def split(node: QueryNode, separator: String): QueryNode = node match
    case s: SeqNode =>
      val items = Vector.newBuilder[String]
      var simple = true
      var i = 0
      while simple && i < s.length do {
        val value = s.valueAt(i)
        if value == null then simple = false
        else {
          var start = 0
          while start <= value.length do {
            val end = value.indexOf(separator, start) match
              case -1    => value.length
              case found => found
            if end > start then items += value.substring(start, end)
            start = end + separator.length
          }
        }
        i += 1
      }
      if simple then ValuesNode(items.result()) else node // objects are read, and reported, as they are
    case other => other

  def write(key: String, value: Any, rw: QueryStringRW[Any], separator: String, out: QueryStringWriter): Unit = {
    val items = QueryStringWriter(WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets))
    rw.write("", value, items)
    val written = items.result()
    if written.nonEmpty then {
      val values = written.get("") match
        case Some(values) if written.size == 1 => values
        case _ => throw QuersonException(s"@delimited $key must hold simple values, but was written as $written")
      values.foreach { item =>
        if item.isEmpty || item.contains(separator) then
          throw QuersonException(
            s"@delimited $key item ${QueryStringRW.quoted(item)} can't be read back: " +
              s"it must not be empty or contain the separator ${QueryStringRW.quoted(separator)}"
          )
      }
      out.add(key, values.mkString(separator))
    }
  }
}

/** An `@other` field: the params no other field reads, keyed relative to their object, like `utm_source` or `f.x` */
private[querson] object OtherKeys {

  def read(obj: ObjNode, known: Set[String]): Map[String, Seq[String]] = {
    val acc = mutable.LinkedHashMap.empty[String, mutable.ArrayBuffer[String]]
    def add(key: String, value: String): Unit = acc.getOrElseUpdate(key, mutable.ArrayBuffer.empty) += value
    // objects with dots; a sequence of simple values under its key, else each item with its index, so it reads back
    def render(key: String, node: QueryNode): Unit = node match
      case v: ValueNode => add(key, v.value)
      case s: SeqNode =>
        val items = (0 until s.length).map(s(_))
        if items.forall(_.isInstanceOf[ValueNode]) then {
          val values = acc.getOrElseUpdate(key, mutable.ArrayBuffer.empty)
          items.foreach(item => values += item.asInstanceOf[ValueNode].value)
        } else items.zipWithIndex.foreach((item, i) => render(s"$key[$i]", item))
      case o: ObjNode => o.names.foreach(name => render(s"$key.$name", o.get(name).nn))
    obj.names.foreach(name => if !known.contains(name) then render(name, obj.get(name).nn))
    acc.iterator.map((key, values) => key -> values.toList).toMap
  }

  /** Each key in the configured style, after `key`; a key that a field reads is an error, as it would be read twice */
  def write(key: String, values: Map[String, Seq[String]], known: Set[String], out: QueryStringWriter): Unit =
    values.foreach { (otherKey, otherValues) =>
      val segments = KeyScanner.segments(otherKey)
      if known.contains(segments.head) then
        throw QuersonException(s"@other key ${QueryStringRW.quoted(otherKey)} is also read by a field")
      if KeyScanner.index(segments.head) != KeyScanner.NotAnIndex then
        throw QuersonException(s"@other key ${QueryStringRW.quoted(otherKey)} can't start with an index")
      val fullKey = segments.foldLeft(key) { (acc, segment) =>
        if KeyScanner.index(segment) == KeyScanner.NotAnIndex then out.fieldKey(acc, segment) else s"$acc[$segment]"
      }
      otherValues.foreach(out.add(fullKey, _))
    }
}

/** A sum type with a case that has fields: an object with the case name under `key`, and the case's fields */
private[querson] final class SumRW[T](
    val typeName: String,
    key: String,
    labels: Array[String],
    cases: Array[QueryStringRW[Any]],
    caseAliases: Map[String, String],
    fallback: String | Null,
    ordinal: T => Int
) extends QueryStringRW[T] {

  /** Without aliases and fallback. Called by instances derived with Querson 0.26: keep the signature. */
  def this(
      typeName: String,
      key: String,
      labels: Array[String],
      cases: Array[QueryStringRW[Any]],
      ordinal: T => Int
  ) = this(typeName, key, labels, cases, Map.empty, null, ordinal)

  private val caseRW =
    CaseNamesRW.of(QueryStringRW.enumRW[Int](typeName, labels, labels.indices.toList, identity), caseAliases, fallback)

  def parse(path: String, node: QueryNode): T | ParseFailure = node match
    case obj: ObjNode =>
      val keyPath = if path.isEmpty then key else s"$path.$key"
      val caseNode = obj.get(key)
      if caseNode == null then ParseFailure(keyPath, "missing")
      else
        caseRW.parse(keyPath, caseNode) match
          case failure: ParseFailure => failure
          case i => cases(i.asInstanceOf[Int]).parse(path, ObjWithout(obj, key)).asInstanceOf[T | ParseFailure]
    case other => QueryStringRW.wrongShape(path, typeName, null, other)

  def write(k: String, value: T, out: QueryStringWriter): Unit = {
    val i = ordinal(value)
    out.add(out.fieldKey(k, key), labels(i))
    cases(i).write(k, value, out)
  }

  override def matches(node: QueryNode): Boolean = node match
    case obj: ObjNode => obj.contains(key)
    case _            => false
}

/** A case without fields of a sum type, read from and written as only its discriminator */
private[querson] final class SingletonCaseRW(value: Any) extends QueryStringRW[Any] {
  def parse(path: String, node: QueryNode): Any | ParseFailure = value
  def write(key: String, value: Any, out: QueryStringWriter): Unit = ()
  def typeName: String = value.toString
}

/** `left | right`: reads `right` when only it matches, else tries `left` first */
private[querson] final class UnionRW[T](left: QueryStringRW[Any], right: QueryStringRW[Any], isLeft: T => Boolean)
    extends QueryStringRW[T] {

  def parse(path: String, node: QueryNode): T | ParseFailure = {
    val leftMatches = left.matches(node)
    val rightMatches = right.matches(node)
    if !leftMatches && rightMatches then right.parse(path, node).asInstanceOf[T | ParseFailure]
    else
      left.parse(path, node) match
        case leftFailure: ParseFailure =>
          right.parse(path, node) match
            case rightFailure: ParseFailure =>
              if leftMatches && !rightMatches then leftFailure else UnionRW.merge(leftFailure, rightFailure)
            case value => value.asInstanceOf[T]
        case value => value.asInstanceOf[T]
  }

  def write(key: String, value: T, out: QueryStringWriter): Unit =
    if isLeft(value) then left.write(key, value, out) else right.write(key, value, out)

  override def matches(node: QueryNode): Boolean = left.matches(node) || right.matches(node)

  /** Of the leftmost member that has one, as members are tried in order */
  override def default: Option[T] = left.default.orElse(right.default).asInstanceOf[Option[T]]

  def typeName: String = s"${left.typeName} | ${right.typeName}"
}

private[querson] object UnionRW {

  /** One error when both members rejected the value at the same path, else the errors of both */
  private def merge(left: ParseFailure, right: ParseFailure): ParseFailure =
    (left.errors, right.errors) match
      case (Seq(l), Seq(r)) if l.path == r.path => ParseFailure(Seq(l.copy(msg = mergeMessages(l.msg, r.msg))))
      case (ls, rs) => ParseFailure((ls ++ rs.filterNot(ls.contains)).take(ParseErrors.MaxErrors))

  /** `expected Int, got "x"` and `expected Boolean, got "x"` are `expected Int or Boolean, got "x"` */
  private def mergeMessages(left: String, right: String): String = {
    val Expected = "expected "
    val (leftExpected, leftGot) = splitGot(left)
    val (rightExpected, rightGot) = splitGot(right)
    if left == right then left
    else if leftGot == rightGot && leftExpected.startsWith(Expected) && rightExpected.startsWith(Expected) then
      s"$leftExpected or ${rightExpected.stripPrefix(Expected)}$leftGot"
    else s"$left, or $right"
  }

  /** The message before and from its first `, got ` */
  private def splitGot(msg: String): (String, String) =
    msg.indexOf(", got ") match
      case -1 => (msg, "")
      case i  => msg.splitAt(i)
}

/** A type written with `toString` and read from one value with `read`; `None` is reported as "expected <name>" */
private[querson] final class FromStringRW[T](
    val typeName: String,
    override val example: String | Null,
    read: String => Option[T]
) extends QueryStringRW[T] {

  def parse(path: String, node: QueryNode): T | ParseFailure = node match
    case v: ValueNode => readValue(path, v.value)
    case s: SeqNode =>
      val length = s.length
      if length == 0 then ParseFailure(path, "missing")
      else if length > 1 then ParseFailure(path, s"expected one value, got $length values")
      else
        val value = s.valueAt(0)
        if value == null then QueryStringRW.wrongShape(path, typeName, example, s(0)) else readValue(path, value)
    case o: ObjNode => QueryStringRW.wrongShape(path, typeName, example, o)

  private def readValue(path: String, str: String): T | ParseFailure =
    read(str) match
      case Some(value) => value
      case None        => QueryStringRW.failed(path, QueryStringRW.expectation(typeName, example), str)

  def write(key: String, value: T, out: QueryStringWriter): Unit = out.add(key, value.toString)
}

/** `inner`, with its own name and example in the type errors `inner` reports for its own key */
private[querson] final class DescribedRW[T](
    val inner: QueryStringRW[T],
    val name: String | Null,
    val exampleText: String | Null
) extends QueryStringRW[T] {

  def typeName: String = if name != null then name else inner.typeName
  override def example: String | Null = if exampleText != null then exampleText else inner.example
  override def default: Option[T] = inner.default
  override def matches(node: QueryNode): Boolean = inner.matches(node)

  def parse(path: String, node: QueryNode): T | ParseFailure =
    inner.parse(path, node) match
      case failure: ParseFailure => ParseFailure(failure.errors.map(e => if e.path == path then described(e) else e))
      case value                 => value

  def write(key: String, value: T, out: QueryStringWriter): Unit = inner.write(key, value, out)

  /** "expected Int, got ..." from `inner` becomes "expected UserId, got ..." */
  private def described(error: ParseError): ParseError = {
    val innerPrefix = QueryStringRW.expectation(inner.typeName, inner.example) + ", got "
    if error.msg.startsWith(innerPrefix) then
      error.copy(msg =
        QueryStringRW.expectation(typeName, example) + ", got " + error.msg.substring(innerPrefix.length)
      )
    else error
  }
}

/** The errors of a failed parse, returned instead of thrown. Never a value of a parsed type. */
private[querson] final class ParseFailure(val errors: Seq[ParseError])

private[querson] object ParseFailure {
  def apply(errors: Seq[ParseError]): ParseFailure = new ParseFailure(errors)
  def apply(path: String, msg: String, value: Option[Any] = None): ParseFailure =
    new ParseFailure(Seq(ParseError(path, msg, value)))

  /** `f` of the value, or the failure */
  inline def map[A, B](parsed: A | ParseFailure)(inline f: A => B): B | ParseFailure =
    parsed match
      case failure: ParseFailure => failure
      case value                 => f(value.asInstanceOf[A])

  /** `f` of the value, which may fail too, or the failure */
  inline def flatMap[A, B](parsed: A | ParseFailure)(inline f: A => B | ParseFailure): B | ParseFailure =
    parsed match
      case failure: ParseFailure => failure
      case value                 => f(value.asInstanceOf[A])
}

/** Collects the errors of several values, to report them all at once. Created at the first failure, so a successful
  * parse allocates nothing. Holds at most `MaxErrors`, and callers stop when it is [[full]], so a malicious query with
  * many invalid values costs no more than a few.
  */
private final class ParseErrors {
  private val errors = mutable.ArrayBuffer.empty[ParseError]

  def full: Boolean = errors.length >= ParseErrors.MaxErrors

  def failure: ParseFailure = ParseFailure(errors.toSeq)
}

private object ParseErrors {
  val MaxErrors = 10

  /** `errors`, or new ones when null, with the errors of `failure` added */
  def add(errors: ParseErrors | Null, failure: ParseFailure): ParseErrors = {
    val acc = if errors == null then ParseErrors() else errors
    acc.errors ++= failure.errors.take(MaxErrors - acc.errors.length)
    acc
  }
}
