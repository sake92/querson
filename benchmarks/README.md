# Querson benchmarks

JMH-style benchmarks of Querson on the JVM and Scala Native, with
[SMH](https://github.com/WojciechMazur/scala-microbench-harness) through Deder's `microbench` plugin. Inputs are in
memory, so they measure CPU cost only. Run them from the repository root.

| Module | Platform |
|---|---|
| `benchmarks-jvm` | JVM |
| `benchmarks-native` | Scala Native, full LTO release build, multithreaded |

```sh
deder exec -m benchmarks-jvm -t microbenchList
deder exec -m benchmarks-jvm -t microbenchRun -- -f 2 -wi 5 -i 5 -w 1s -r 1s 'QuersonBenchmark'
deder exec -m benchmarks-native -t microbenchRun -- -f 2 -wi 5 -i 5 -w 1s -r 1s 'QuersonBenchmark'
```

Arguments after `--` are JMH options on both platforms, including `-p shape=flat,nested_dot` and
`-rf json -rff results.json`. Every benchmark reports average time in ns/op.

| Benchmark | Measures |
| --- | --- |
| `QuersonBenchmark` | Case-class parsing (`parse`) and writing (`write`) for flat, nested, indexed and repeated keys. |
| `QueryStringDecodeBenchmark` | Decoding a raw query string into params (`decode`): plain, escaped, repeated and empty values. |

Every source in `src/` must compile on both platforms. SMH needs benchmark methods to return a concrete type
(`AnyRef`, not `Any`) and benchmark classes to be top-level and not `private`. SMH has no profilers (`-prof`).

These benchmarks moved here from Sharaf; its results up to `6f4d0bf` include them as `ba.sake.sharaf.QuersonBenchmark`
and `ba.sake.sharaf.QueryParseBenchmark.parseSumQuery`. On an Apple M1 Pro, `parse` for `nested_dot` measured
1.53 µs on the JVM and 2.92 µs on Native.

`QueryStringDecodeBenchmark` replaces Sharaf's `UrlQueryBenchmark` (`UrlEncoded.query`, built on `URLDecoder`). On an
Apple M1 Pro the old decoder took 114–333 ns on the JVM and 242–840 ns on Native, while this one took 65–270 ns and
108–266 ns.

## Regressions

Benchmark a change against a base commit on the same machine (the platform defaults to `jvm`; the base commit must
already contain these benchmark modules):

```sh
scala-cli scripts/bench.scala -- compare main
scala-cli scripts/bench.scala -- compare main --platform native
scala-cli scripts/bench.scala -- diff BASE.json HEAD.json
```
