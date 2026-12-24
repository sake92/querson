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
deder exec -t mimaReportBinaryIssues        # check binary compatibility against the last release
```

## Layout

- Scala 3 only. Cross-built for JVM, Scala Native and Scala.js.
- `querson/src/` shared sources, `querson/src-jvm/` JVM-only, `querson/src-native/` Native-only; tests in `querson/test/`.
- Package `ba.sake.querson`.
- Tests use **munit** (`munit.FunSuite`).
- Scalafmt 3.7.15, max 120 chars per line.
- Derivation reads case class defaults from the generated `<init>$default$N` methods, so `-Yretain-trees` is not needed; don't reintroduce tree-based default lookups.
- Use `appended`/`prepended`, not `:+` / `+:`.
- Options for public API are classes with a private constructor and `withX` setters, like `WriteOptions`, not case classes: a new option then doesn't change any existing signature.
- Compiled with `-Yexplicit-nulls`: a nullable value is typed `T | Null`; prefer `Option` in public APIs and keep nulls to internal hot paths.

## Binary compatibility

- Keep binary and source compatibility with the last release. Don't change or remove public signatures: adding a parameter, even one with a default, removes the old method from the bytecode. Add an overload instead and keep the old one as a `@deprecated` forwarder. See the [binary compatibility guide](https://github.com/jatcwang/binary-compatibility-guide) for which changes are safe (e.g. case classes, traits, sealed hierarchies). `@unroll` would generate those forwarders automatically, but neither version is usable yet: the [com-lihaoyi/unroll](https://github.com/com-lihaoyi/unroll) compiler plugin has no build for Scala 3.9.0, and the built-in `scala.annotation.unroll` is still experimental in Scala 3.9 (SIP-61), so using it would make Querson's API experimental for its users.
- Check with MiMa after changing public API: `deder exec -t mimaReportBinaryIssues` (every platform). CI reports problems as warnings without failing. Bump `quersonPrevious` in `deder.pkl` after each release.
- MiMa skips `private[querson]` members, but derived instances in users' bytecode call them (`ProductRW`'s constructor, `enumRW`). `deder exec -m bincompat-test -t test` runs fixtures compiled against the last release with the current code: when a signature used by derivation changes, keep the old one as an overload.
- When a change can't stay compatible, say so to the user before making it: what breaks, why, and what MiMa reports. Never add a `ProblemFilter` to silence MiMa unless the user has approved that break; such breaks go under `## ⚠️ Breaking changes` in the release notes.

## Benchmarks

- SMH benchmarks in `benchmarks/src` (package `ba.sake.querson`), run with `deder exec -m benchmarks-jvm-3.9.0 -t microbenchRun -- ...` (or `benchmarks-js-3.9.0`, `benchmarks-native-3.9.0`); every source must compile on all three platforms.
- Compare against a base commit with `scala-cli scripts/bench.scala -- compare main [--platform jvm|js|native]`. See `benchmarks/README.md`.

## Release

- Tag-based: `./scripts/release.sh <version>` commits, tags and pushes; CI tests and publishes to Sonatype.
- Pushes to `main` publish snapshots.
- Never commit specs/plans.
