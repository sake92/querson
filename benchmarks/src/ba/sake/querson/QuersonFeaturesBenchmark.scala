package ba.sake.querson

import java.util.concurrent.TimeUnit

import microbench.*

enum BenchFilter derives QueryStringRW:
  case Range(min: Int, max: Int)
  case Exact(value: String)
  case All

case class BenchPaging(page: Int = 1, size: Int = 20) derives QueryStringRW
case class MapQuery(filter: Map[String, String]) derives QueryStringRW
case class FlattenQuery(q: String, @flatten paging: BenchPaging) derives QueryStringRW
case class DelimitedQuery(@delimited(",") tags: Seq[String]) derives QueryStringRW
case class OtherQuery(q: String, @other rest: Map[String, Seq[String]]) derives QueryStringRW

/** Measures the derivation features on decoded query maps: `parse` reads them, `write` writes the value back. Shapes
  * are a sum type picked by `@type`, a `Map[String, V]` field, a `@flatten` field, a `@delimited` list, an `@other`
  * field collecting unknown keys, and empty values that fall back to the defaults.
  */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class QuersonFeaturesBenchmark {

  @Param(Array("sum_type", "map", "flatten", "delimited", "other", "empty_default"))
  var shape: String = ""

  private var query: Map[String, Seq[String]] = Map.empty
  private var read: Map[String, Seq[String]] => AnyRef = compiletime.uninitialized
  private var writeValue: () => AnyRef = compiletime.uninitialized

  private def use[T <: AnyRef: QueryStringRW](q: Map[String, Seq[String]]): Unit = {
    query = q
    read = _.parseQueryString[T]()
    val value = q.parseQueryString[T]()
    writeValue = () => value.toQueryStringMap()
  }

  @Setup def prepare(): Unit = shape match {
    case "sum_type" =>
      use[BenchFilter](Map("@type" -> Seq("Range"), "min" -> Seq("1"), "max" -> Seq("5")))
    case "map" =>
      use[MapQuery](Map("filter[status]" -> Seq("open"), "filter.owner" -> Seq("me"), "filter[label]" -> Seq("bug")))
    case "flatten" =>
      use[FlattenQuery](Map("q" -> Seq("scala"), "page" -> Seq("2"), "size" -> Seq("50")))
    case "delimited" =>
      use[DelimitedQuery](Map("tags" -> Seq("scala,http,query")))
    case "other" =>
      use[OtherQuery](Map("q" -> Seq("scala"), "utm_source" -> Seq("mail", "web"), "ref" -> Seq("")))
    case _ =>
      use[BenchPaging](Map("page" -> Seq(""), "size" -> Seq("")))
  }

  @Benchmark def parse(): AnyRef = read(query)

  @Benchmark def write(): AnyRef = writeValue()
}
