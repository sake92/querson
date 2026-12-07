package ba.sake.querson

import java.util.concurrent.TimeUnit

import microbench.*

/** Measures decoding a raw query string into params: plain, percent-escaped, `+`-spaced, repeated and empty values. */
@BenchmarkMode(Array(Mode.AverageTime))
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
class QueryStringDecodeBenchmark {

  @Param(Array("a=13&b=42", "a=hello%20world&b=x%2By", "a=caf%C3%A9&b=two+words", "a=1&a=2&b=3", "a=&b="))
  var raw: String = ""

  @Benchmark def decode(): AnyRef = raw.parseQueryStringMap()
}
