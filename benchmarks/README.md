# Querson benchmarks

JMH-style benchmarks of Querson on the JVM, Scala.js and Scala Native, with
[SMH](https://github.com/WojciechMazur/scala-microbench-harness) through Deder's `microbench` plugin. Inputs are in
memory, so they measure CPU cost only. Run them from the repository root.

| Module | Platform |
|---|---|
| `benchmarks-jvm-3.9.0` | JVM |
| `benchmarks-js-3.9.0` | Scala.js, fully linked, on Node.js |
| `benchmarks-native-3.9.0` | Scala Native, full LTO release build, multithreaded |

```sh
deder exec -m benchmarks-jvm-3.9.0 -t microbenchList
deder exec -m benchmarks-jvm-3.9.0 -t microbenchRun -- -f 2 -wi 5 -i 5 -w 1s -r 1s 'QuersonBenchmark'
deder exec -m benchmarks-js-3.9.0 -t microbenchRun -- -f 2 -wi 5 -i 5 -w 1s -r 1s 'QuersonBenchmark'
deder exec -m benchmarks-native-3.9.0 -t microbenchRun -- -f 2 -wi 5 -i 5 -w 1s -r 1s 'QuersonBenchmark'
```

Arguments after `--` are JMH options on every platform, including `-p shape=flat,nested_dot` and
`-rf json -rff results.json`. Every benchmark reports average time in ns/op.

| Benchmark | Measures |
| --- | --- |
| `QuersonBenchmark` | Case-class parsing (`parse`) and writing (`write`) for flat, nested, indexed and repeated keys. |
| `QueryStringDecodeBenchmark` | Decoding a raw query string into params (`decode`): plain, escaped, repeated and empty values. |
| `QueryStringEncodeBenchmark` | Writing a named tuple to a URL-encoded query string (`encode`): plain, spaced, non-ASCII, reserved and emoji text. |

Every source in `src/` must compile on all three platforms. SMH needs benchmark methods to return a concrete type
(`AnyRef`, not `Any`) and benchmark classes to be top-level and not `private`. SMH has no profilers (`-prof`).

## Latest results

Apple M1 Pro, `-f 1 -wi 4 -i 4 -w 1s -r 1s`, ns/op:

| Benchmark | Case | JVM | Native |
| --- | --- | ---: | ---: |
| `QuersonBenchmark.parse` | `flat` | 50 | 127 |
| | `flat_large` | 69 | 159 |
| | `nested_dot` | 412 | 919 |
| | `nested_bracket` | 433 | 929 |
| | `indexed` | 273 | 648 |
| | `repeated` | 161 | 457 |
| `QuersonBenchmark.write` | `flat` | 64 | 210 |
| | `flat_large` | 72 | 231 |
| | `nested_dot` | 199 | 392 |
| | `nested_bracket` | 199 | 395 |
| | `indexed` | 87 | 287 |
| | `repeated` | 86 | 288 |
| `QueryStringDecodeBenchmark.decode` | `a=13&b=42` | 80 | 115 |
| | `a=hello%20world&b=x%2By` | 203 | 192 |
| | `a=caf%C3%A9&b=two+words` | 210 | 205 |
| | `a=1&a=2&b=3` | 157 | 176 |
| | `a=&b=` | 65 | 104 |
| `QueryStringEncodeBenchmark.encode` | `scala` | 159 | 384 |
| | `hello world` | 200 | 412 |
| | `café au lait` | 192 | 439 |
| | `a&b=c/d?e` | 195 | 441 |
| | `😀😀` | 206 | 474 |

## Regressions

Benchmark a change against a base commit on the same machine (the platform is `jvm`, `js` or `native`, `jvm` by
default; the base commit must already contain a benchmark module for that platform):

```sh
scala-cli scripts/bench.scala -- compare main
scala-cli scripts/bench.scala -- compare main --platform js
scala-cli scripts/bench.scala -- compare main --platform native
scala-cli scripts/bench.scala -- diff BASE.json HEAD.json
```
