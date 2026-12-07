# Querson benchmarks

JMH-style benchmarks of Querson with [SMH](https://github.com/WojciechMazur/scala-microbench-harness), through Deder's
`microbench` plugin. The same sources run on three platforms:

- `jvm`: the JVM;
- `js`: Scala.js, fully linked, on Node.js;
- `native`: Scala Native, a full LTO release build, multithreaded.

Inputs are in memory, so the benchmarks measure CPU cost only. Every benchmark reports average time in ns/op.

## Running

From the repository root, with `<platform>` one of `jvm`, `js` or `native`:

```sh
deder exec -m benchmarks-<platform>-3.9.0 -t microbenchList
deder exec -m benchmarks-<platform>-3.9.0 -t microbenchRun -- -f 1 -wi 4 -i 4 -w 1s -r 1s
```

The results below use these settings. Arguments after `--` are JMH options on every platform:
a regex to select benchmarks (`QuersonBenchmark`), `-p shape=flat,nested_dot` to select cases, and
`-rf json -rff results.json` to save the results.

## Benchmarks

| Benchmark | Measures | Cases |
| --- | --- | --- |
| `QuersonBenchmark` | Reading decoded params into a case class (`parse`), and writing it back (`write`). | `flat` and `flat_large` (two numbers), `nested_dot` and `nested_bracket` (`p.size`, `p[size]`), `indexed` (`a[1]`, `a[0]`), `repeated` (`a[]` twice) |
| `QuersonFeaturesBenchmark` | The same, for the derivation features. | `sum_type` (picked by `@type`), `map` (`Map[String, String]`), `flatten`, `delimited` (`tags=a,b,c`), `other` (unknown keys collected), `empty_default` (`page=` uses the default) |
| `QuersonErrorBenchmark` | Failed parses (`parse`), up to the `ParsingException`. | `invalid` (two bad numbers), `missing` (no keys), `repeated` (two values for a single value) |
| `QueryStringDecodeBenchmark` | Decoding a raw query string into params (`decode`). | The query string |
| `QueryStringEncodeBenchmark` | Encoding a named tuple to a query string (`encode`). | The text value |

## Results

Apple M1 Pro, JDK 21.0.13, Node.js 22.23, Scala Native 0.5.13, the settings above, ns/op:

| Benchmark | Case | JVM | JS | Native |
| --- | --- | ---: | ---: | ---: |
| `QuersonBenchmark.parse` | `flat` | 50 | 214 | 142 |
|  | `flat_large` | 71 | 289 | 175 |
|  | `nested_dot` | 475 | 1,870 | 927 |
|  | `nested_bracket` | 453 | 1,857 | 937 |
|  | `indexed` | 298 | 1,058 | 647 |
|  | `repeated` | 142 | 703 | 462 |
| `QuersonBenchmark.write` | `flat` | 66 | 508 | 231 |
|  | `flat_large` | 77 | 508 | 240 |
|  | `nested_dot` | 282 | 744 | 397 |
|  | `nested_bracket` | 275 | 698 | 395 |
|  | `indexed` | 82 | 516 | 285 |
|  | `repeated` | 81 | 578 | 285 |
| `QuersonFeaturesBenchmark.parse` | `sum_type` | 95 | 322 | 231 |
|  | `map` | 537 | 2,044 | 1,230 |
|  | `flatten` | 136 | 383 | 244 |
|  | `delimited` | 182 | 457 | 481 |
|  | `other` | 246 | 1,204 | 636 |
|  | `empty_default` | 58 | 185 | 131 |
| `QuersonFeaturesBenchmark.write` | `sum_type` | 143 | 865 | 297 |
|  | `map` | 202 | 815 | 555 |
|  | `flatten` | 152 | 655 | 304 |
|  | `delimited` | 192 | 813 | 367 |
|  | `other` | 202 | 958 | 463 |
|  | `empty_default` | 79 | 458 | 217 |
| `QuersonErrorBenchmark.parse` | `invalid` | 3,101 | 15,584 | 466,084 |
|  | `missing` | 2,696 | 15,470 | 323,071 |
|  | `repeated` | 2,700 | 15,289 | 419,523 |
| `QueryStringDecodeBenchmark.decode` | `a=13&b=42` | 88 | 173 | 111 |
|  | `a=hello%20world&b=x%2By` | 212 | 257 | 186 |
|  | `a=caf%C3%A9&b=two+words` | 211 | 250 | 199 |
|  | `a=1&a=2&b=3` | 155 | 216 | 170 |
|  | `a=&b=` | 65 | 166 | 104 |
| `QueryStringEncodeBenchmark.encode` | `scala` | 186 | 767 | 417 |
|  | `hello world` | 200 | 841 | 454 |
|  | `café au lait` | 223 | 902 | 470 |
|  | `a&b=c/d?e` | 216 | 917 | 477 |
|  | `😀😀` | 240 | 956 | 507 |

## Comparing commits

`compare` benchmarks a base commit (in a temporary git worktree) and then the working tree, one after the other on this
machine, and prints the difference. The platform defaults to `jvm`; the base commit must have a benchmark module for
it. Arguments after the platform are passed to `microbenchRun`; without any, every benchmark runs with SMH's own
defaults, which take longer.

```sh
scala-cli scripts/bench.scala -- compare main
scala-cli scripts/bench.scala -- compare main --platform native 'QuersonBenchmark'
scala-cli scripts/bench.scala -- diff BASE.json HEAD.json
scala-cli scripts/bench.scala -- strip RAW.json OUT.json
```

A row is flagged with `!` when its time changes by more than 5% and the error intervals don't overlap. Raw JSON results
contain local paths, so `strip` them before committing one.

## Writing benchmarks

- Every source in `src/` must compile on all three platforms.
- Benchmark methods return a concrete type (`AnyRef`, not `Any`), and benchmark classes are top-level and not
  `private`.
- SMH has no profilers (`-prof`).
