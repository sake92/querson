# Querson

Typed query-string parsing and writing for Scala 3.

Querson is small, dependency-light, and cross-built for JVM, Scala Native, and Scala.js. It parses raw query parameters into
case classes, named tuples, enums, options, sequences, nested objects, and unions, and can serialize them back to a URL-encoded
query string.

```scala
//> using scala 3.9.0
//> using dep ba.sake::querson:<version>

import ba.sake.querson.*

case class SearchParams(
    q: String,
    page: Int = 1,
    tags: Seq[String] = Seq.empty
) derives QueryStringRW

val params = Map(
  "q" -> Seq("scala"),
  "page" -> Seq("2"),
  "tags" -> Seq("web", "native")
).parseQueryStringMap[SearchParams]

// SearchParams("scala", 2, Seq("web", "native"))

val query = params.toQueryString(DefaultQuersonConfig.withSeqNoBrackets)
// q=scala&page=2&tags=web&tags=native
```

Querson is used by [Sharaf](https://github.com/sake92/sharaf) and is extracted from its query-parameter implementation.

## Installation

For sbt or Deder:

```scala
"ba.sake::querson:<version>"
```

For Scala CLI:

```scala
//> using dep ba.sake::querson:<version>
```

## Deriving `QueryStringRW`

Add `derives QueryStringRW` to a case class or enum:

```scala
import ba.sake.querson.*

case class PageParams(page: Int, size: Int = 20) derives QueryStringRW

enum Status derives QueryStringRW:
  case Pending
  case Done

case class SearchParams(q: String, status: Option[Status]) derives QueryStringRW
```

Case-class constructor defaults are supported.

## Parsing

Parsing starts with a decoded `Map[String, Seq[String]]`, where each key maps to one or more raw values:

```scala
import ba.sake.querson.*

val raw = Map(
  "q" -> Seq("scala"),
  "page" -> Seq("2")
)

val params = raw.parseQueryStringMap[(q: String, page: Int)]
```

The same extension method works with derived case classes:

```scala
case class SearchParams(q: String, page: Int) derives QueryStringRW

val params = raw.parseQueryStringMap[SearchParams]
```

An empty or missing value is used by `Option` as `None`. Missing required fields and invalid primitive values throw
`ParsingException`, which contains the collected `ParseError` values:

```scala
try
  raw.parseQueryStringMap[SearchParams]
catch
  case ex: ParsingException =>
    ex.errors.foreach: error =>
      println(error.text)
```

`ParsingException` may contain multiple errors, including nested-field and sequence errors.

## Writing

Use `toQueryString` to produce a URL-encoded query string:

```scala
val query = SearchParams("Scala web", 2).toQueryString()
// q=Scala+web&page=2
```

Use `toQueryStringMap` when you want raw, unencoded keys and values. Keys follow field declaration order:

```scala
val values = SearchParams("Scala web", 2).toQueryStringMap()
// Map("q" -> Seq("Scala web"), "page" -> Seq("2"))
```

## Nested objects

Nested fields support both dot and bracket notation.

```scala
case class Page(number: Int, size: Int) derives QueryStringRW
case class SearchParams(q: String, p: Page) derives QueryStringRW

Map(
  "q" -> Seq("scala"),
  "p.number" -> Seq("3"),
  "p.size" -> Seq("50")
).parseQueryStringMap[SearchParams]

Map(
  "q" -> Seq("scala"),
  "p[number]" -> Seq("3"),
  "p[size]" -> Seq("50")
).parseQueryStringMap[SearchParams]
```

Writing defaults to dots for nested objects and brackets for sequences:

```scala
val config = DefaultQuersonConfig
  .withObjDots
  .withSeqBrackets

SearchParams("scala", Page(3, 50)).toQueryString(config)
// q=scala&p.number=3&p.size=50
```

## Sequences

Repeated keys and bracketed keys are supported:

```scala
case class Filters(tags: Seq[String]) derives QueryStringRW

Map("tags" -> Seq("scala", "web")).parseQueryStringMap[Filters]
Map("tags[]" -> Seq("scala", "web")).parseQueryStringMap[Filters]
Map("tags[0]" -> Seq("scala"), "tags[1]" -> Seq("web")).parseQueryStringMap[Filters]
```

Choose the sequence and object key style with `Config`:

```scala
val config = Config(
  seqWriteMode = SeqWriteMode.NoBrackets,
  objWriteMode = ObjWriteMode.Dots
)
```

Available sequence modes:

| Mode | Example |
| --- | --- |
| `SeqWriteMode.Brackets` | `tags[0]=scala&tags[1]=web` |
| `SeqWriteMode.NoBrackets` | `tags=scala&tags=web` |
| `SeqWriteMode.EmptyBrackets` | `tags[]=scala&tags[]=web` |

Available object modes:

| Mode | Example |
| --- | --- |
| `ObjWriteMode.Brackets` | `p[number]=3&p[size]=50` |
| `ObjWriteMode.Dots` | `p.number=3&p.size=50` |

## Named tuples

Named tuples derive and use without a wrapper case class:

```scala
val params = Map(
  "q" -> Seq("scala"),
  "page" -> Seq("2")
).parseQueryStringMap[(q: String, page: Int)]

params.toQueryString()
// q=scala&page=2
```

## Union types

Scalar unions and unions of named tuples can be parsed:

```scala
val id = Map("id" -> Seq("123"))
  .parseQueryStringMap[(id: Int | String)]
// (id = 123)

val filter = Map("lastname" -> Seq("Hrnjica"))
  .parseQueryStringMap[(firstname: String) | (lastname: String)]
// (lastname = "Hrnjica")
```

Union candidates are tried in declaration order. A case class or named tuple candidate is skipped when none of its
fields are present but a later candidate's are; ambiguous inputs use the first candidate that parses.

## Supported types

Querson includes read/write instances for:

- `String`
- `Boolean`
- `Int`
- `Long`
- `Double`
- `UUID`
- `URI`
- `Instant`
- `LocalDate`
- `LocalDateTime`
- `Duration`
- `Period`
- `Option[T]`
- `Seq[T]`
- `Set[T]`
- Scala enums and singleton literal types
- JVM `URL`

Add custom types by mapping an existing instance. `bimap(read)(write)` reports an exception thrown by `read` as a
`ParseError` at the value's key; `emap` lets `read` return `Left(message)` instead:

```scala
case class Email(value: String)

given QueryStringRW[Email] =
  QueryStringRW[String].emap { text =>
    Either.cond(text.contains("@"), Email(text), "is not an email")
  }(_.value)

given QueryStringRW[java.util.Currency] =
  QueryStringRW[String].bimap(java.util.Currency.getInstance)(_.getCurrencyCode)
```

A mapped instance has no default value; add one with `.withDefault(value)`.

## Benchmarks

JMH-style benchmarks run on JVM and Scala Native. See [benchmarks/README.md](benchmarks/README.md).
