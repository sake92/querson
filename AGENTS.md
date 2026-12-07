# AGENTS.md

Querson (Sharaf query params library) is used by [Sharaf](https://github.com/sake92/sharaf) but has no dependency on it.
It was extracted from the Sharaf monorepo, and keeps its git history and release tags (up to 0.24.0 it was released together with Sharaf).

## Build

This project uses **deder**, not sbt or mill. Config lives in `deder.pkl`.

```sh
brew install sake92/tap/deder               # once
deder exec -t compile                       # compile all modules
deder exec -t test                          # run all tests
deder exec -t test -m querson-jvm-test-3.9.0     # test one platform
deder exec -t runMvnApp fmt                 # format with scalafmt
deder exec -t publishLocal                  # publish locally for testing Sharaf against it
```

## Layout

- Scala 3 only. Cross-built for JVM, Scala Native and Scala.js.
- `querson/src/` shared sources, `querson/src-jvm/` JVM-only, `querson/src-native/` Native-only; tests in `querson/test/`.
- Package `ba.sake.querson`.
- Tests use **munit** (`munit.FunSuite`).
- Scalafmt 3.7.15, max 120 chars per line.
- Derivation reads case class defaults from the generated `<init>$default$N` methods, so `-Yretain-trees` is not needed; don't reintroduce tree-based default lookups.
- Use `appended`/`prepended`, not `:+` / `+:`.
- Compiled with `-Yexplicit-nulls`: a nullable value is typed `T | Null`; prefer `Option` in public APIs and keep nulls to internal hot paths.

## Benchmarks

- SMH benchmarks in `benchmarks/src` (package `ba.sake.querson`), run with `deder exec -m benchmarks-jvm-3.9.0 -t microbenchRun -- ...` (or `benchmarks-js-3.9.0`, `benchmarks-native-3.9.0`); every source must compile on all three platforms.
- Compare against a base commit with `scala-cli scripts/bench.scala -- compare main [--platform jvm|js|native]`. See `benchmarks/README.md`.

## Release

- Tag-based: `./scripts/release.sh <version>` commits, tags and pushes; CI tests and publishes to Sonatype.
- Pushes to `main` publish snapshots.
- Never commit specs/plans.
