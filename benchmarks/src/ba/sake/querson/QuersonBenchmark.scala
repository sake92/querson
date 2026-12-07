package ba.sake.querson

import java.util.concurrent.TimeUnit

import microbench.*

case class SumQuery(a: Long, b: Long) derives QueryStringRW
case class QuersonPage(number: Int, size: Int) derives QueryStringRW
case class NestedQuery(search: String, p: QuersonPage) derives QueryStringRW
case class RepeatedQuery(a: Seq[String]) derives QueryStringRW

/** Measures Querson on decoded query maps: `parse` reads them into a case class, `write` writes that value back.
  * Shapes are flat keys (small and large numbers), dotted and bracketed nesting, indexed (`a[1]`, `a[0]`) and
  * empty-bracket (`a[]`) sequences.
  */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class QuersonBenchmark {

  @Param(Array("flat", "flat_large", "nested_dot", "nested_bracket", "indexed", "repeated"))
  var shape: String = ""

  private var query: Map[String, Seq[String]] = Map.empty
  private var read: Map[String, Seq[String]] => AnyRef = compiletime.uninitialized
  private var writeValue: () => AnyRef = compiletime.uninitialized

  @Setup def prepare(): Unit = shape match {
    case "flat" =>
      query = Map("a" -> Seq("13"), "b" -> Seq("42"))
      read = _.parseQueryStringMap[SumQuery]
    case "flat_large" =>
      query = Map("a" -> Seq("13742"), "b" -> Seq("987654321"))
      read = _.parseQueryStringMap[SumQuery]
    case "nested_dot" =>
      query = Map("search" -> Seq("text"), "p.number" -> Seq("3"), "p.size" -> Seq("50"))
      read = _.parseQueryStringMap[NestedQuery]
    case "nested_bracket" =>
      query = Map("search" -> Seq("other"), "p[number]" -> Seq("4"), "p[size]" -> Seq("20"))
      read = _.parseQueryStringMap[NestedQuery]
    case "indexed" =>
      query = Map("a[1]" -> Seq("one"), "a[0]" -> Seq("zero"))
      read = _.parseQueryStringMap[RepeatedQuery]
    case _ =>
      query = Map("a[]" -> Seq("abc", "def"))
      read = _.parseQueryStringMap[RepeatedQuery]
  }

  @Setup def prepareWrite(): Unit = read(query) match {
    case v: SumQuery      => writeValue = () => v.toQueryStringMap()
    case v: NestedQuery   => writeValue = () => v.toQueryStringMap()
    case v: RepeatedQuery => writeValue = () => v.toQueryStringMap()
  }

  @Benchmark def parse(): AnyRef = read(query)

  @Benchmark def write(): AnyRef = writeValue()
}
