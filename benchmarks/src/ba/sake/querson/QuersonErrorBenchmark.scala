package ba.sake.querson

import java.util.concurrent.TimeUnit

import microbench.*

/** Measures failed parses, which collect every error before throwing: invalid values, missing keys, and repeated values
  * for a single value.
  */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class QuersonErrorBenchmark {

  @Param(Array("invalid", "missing", "repeated"))
  var shape: String = ""

  private var query: Map[String, Seq[String]] = Map.empty

  @Setup def prepare(): Unit = query = shape match {
    case "invalid" => Map("a" -> Seq("x"), "b" -> Seq("y"))
    case "missing" => Map.empty
    case _         => Map("a" -> Seq("1", "2"), "b" -> Seq("3", "4"))
  }

  @Benchmark def parse(): AnyRef =
    try query.parseQueryString[SumQuery]()
    catch case e: ParsingException => e.errors
}
