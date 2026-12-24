package ba.sake.querson

import java.net.URI
import java.time.*
import java.util.UUID

enum Color derives QueryStringRW:
  case Red
  case Blue

case class QuerySimple(
    str: String,
    strOpt: Option[String],
    int: Int,
    uuid: UUID,
    url: URI,
    instant: Instant,
    ldt: LocalDateTime,
    duration: Duration,
    period: Period
) derives QueryStringRW
case class QuerySimpleReservedChars(`what%the&stu$f?@[]`: String) derives QueryStringRW

case class QueryEnum(color: Color) derives QueryStringRW

case class QuerySeq(a: Seq[String]) derives QueryStringRW
case class QuerySeqSeq(a: Seq[Seq[String]]) derives QueryStringRW

case class QueryNested(search: String, p: Page) derives QueryStringRW
case class Page(number: Int, size: Int) derives QueryStringRW

// Option and Seq have global defaults (in typeclass instance)
case class QueryDefaults(q: String = "default", opt: Option[String], seq: Seq[String]) derives QueryStringRW
case class QueryNestedDefaults(search: String = "default", p: Page = Page(0, 10)) derives QueryStringRW

package other_package {
  case class PageReq(
      num: Int = 42
  )
}

// defaults are read from generated `<init>$default$N` methods, so these work without -Yretain-trees
case class QueryGenericDefaults[A](a: A, label: String = "generic", items: Seq[A] = Seq.empty[A])
object QueryGenericDefaults {
  given QueryStringRW[QueryGenericDefaults[Int]] = QueryStringRW.derived
}
case class QueryCompanionDefaults(size: Int = QueryCompanionDefaults.DefaultSize) derives QueryStringRW
object QueryCompanionDefaults {
  val DefaultSize = 25
}

case class QueryMap(filter: Map[String, String], counts: Map[String, Int]) derives QueryStringRW

case class Paging(page: Int = 1, size: Int = 20) derives QueryStringRW
case class Sorting(sort: String, @flatten paging: Paging) derives QueryStringRW
case class FlatSearch(q: String, @flatten paging: Paging) derives QueryStringRW
case class FlatNested(@flatten sorting: Sorting, tags: Seq[String]) derives QueryStringRW
case class FlatDefault(q: String, @flatten paging: Paging = Paging(7, 70)) derives QueryStringRW
case class Range(min: Int, max: Int) derives QueryStringRW
case class FlatRequired(q: String, @flatten range: Range) derives QueryStringRW
case class FlatInObject(search: FlatSearch) derives QueryStringRW
case class Order(sort: String = "id", desc: Boolean = false) derives QueryStringRW
case class FlatTwo(q: String, @flatten paging: Paging, @flatten order: Order) derives QueryStringRW
case class Tagged(
    @delimited(",") tags: Seq[String],
    @delimited(separator = "|") ids: Set[Int] = Set.empty,
    @delimited(", ") names: List[String] = Nil,
    q: String = ""
) derives QueryStringRW
case class TaggedInObject(filter: Tagged) derives QueryStringRW
case class Listing(q: String = "", @flatten paging: Paging, @other rest: Map[String, Seq[String]]) derives QueryStringRW
case class ListingInObject(listing: Listing) derives QueryStringRW

enum Filter derives QueryStringRW:
  case Range(min: Int, max: Int = 100)
  case Exact(value: String)
  case All

@discriminator("kind")
sealed trait Shape derives QueryStringRW
case class Circle(r: Int) extends Shape
case class Rect(w: Int, h: Int, @other rest: Map[String, Seq[String]]) extends Shape
case object Dot extends Shape

case class FilterQuery(q: String = "", filter: Option[Filter], filters: Seq[Filter], shape: Shape = Dot)
    derives QueryStringRW

case class ByFirstname(firstname: String) derives QueryStringRW
case class ByLastname(lastname: String) derives QueryStringRW
case class OptionalLeft(left: Option[String]) derives QueryStringRW
