# Querson

Typed query-string parsing and writing for Scala 3, cross-built for the JVM, Scala.js and Scala Native.

Querson reads query params into case classes and named tuples, with nested objects, sequences, maps, options, enums,
sum types and unions, and writes them back to a URL-encoded query string. It is used by
[Sharaf](https://github.com/sake92/sharaf), which it was extracted from.

```scala
//> using scala 3.9.0
//> using dep ba.sake::querson:0.25.0

import ba.sake.querson.*

case class SearchParams(q: String, page: Int = 1, tags: Seq[String] = Seq.empty) derives QueryStringRW

val params = "q=scala&tags=web&tags=native".parseQueryString[SearchParams]()
// SearchParams("scala", 1, Seq("web", "native"))

params.copy(page = 2).toQueryString(Config.default.withSeqNoBrackets)
// q=scala&page=2&tags=web&tags=native
```

With sbt, `"ba.sake" %%% "querson" % "0.25.0"`; with Mill, `mvn"ba.sake::querson::0.25.0"`.

## Parsing

A raw, URL-encoded query string (without the leading `?`) parses directly, or to a decoded map first:

```scala
val params = "q=scala+web&page=2".parseQueryString[SearchParams]()
// SearchParams("scala web", 2)

val values = "q=scala+web&tags=a&tags=%C4%87".parseQueryStringMap()
// Map("q" -> Seq("scala web"), "tags" -> Seq("a", "ć"))
```

An already decoded `Map[String, Seq[String]]`, where each key maps to one or more values, parses the same way:

```scala
val params = Map("q" -> Seq("scala"), "page" -> Seq("2")).parseQueryString[SearchParams]()
```

Named tuples need no `derives`, and are written back the same way:

```scala
val params = "q=scala&page=2".parseQueryString[(q: String, page: Int)]()

params.toQueryString()
// q=scala&page=2
```

Pairs are split on `&`, then on the first `=`, and only then decoded: `+` is a space and `%XX` a UTF-8 byte, with
malformed UTF-8 replaced by `�`. Decoding follows the WHATWG URL standard (browsers' `URLSearchParams`), and is tested
against it, except that malformed escapes are rejected instead of kept as text. Malformed escapes (`%`, `%4`, `%ZZ`)
and more than 1000 pairs throw `InvalidQueryStringException`; pass `maxParams = n` to either method to accept more.

A missing field uses its constructor default, else `None` for `Option` and an empty collection for `Seq`, `List`,
`Vector`, `Set` and `Map`. An empty value (`page=`, `tags[]=`), as an empty form input sends, is read the same way when
there is a default: `"page=".parseQueryString[(page: Option[Int])]()` is `(page = None)`. Without a default it is read
as it is: an empty `String`, or an error for `Int`.

A single value, like `page: Int` or `opt: Option[Int]`, must not be repeated: `page=1&page=2` is the error
`page: expected one value, got 2 values`. Keys that no field reads are ignored, or kept with [`@other`](#other-params).

## Errors

Missing required fields and invalid values throw `ParsingException`, which contains the collected `ParseError`s:

```scala
try "page=two".parseQueryString[SearchParams]()
catch
  case ex: ParsingException =>
    ex.errors.foreach(error => println(error.text))
// q: missing
// page: expected Int, got "two"
```

`ParsingException` reports up to 10 errors, including nested-field and sequence errors; its message joins them with
`; `. Each `ParseError` has the key as it appears in the query (`path`, like `p.number` or `tags[1]`), what was
expected and found (`msg`, like `expected Int, got "two"`), and the value found (`value`). Values in messages are
quoted, and cut to 100 characters. Enums list their cases, and suggest a close one:
`color: expected one of "Red", "Blue", got "red" (did you mean "Red"?)`.

Invalid keys, keys nested more than 32 levels deep, and keys that mix objects and sequences (`p=1&p.number=2`) throw
`QuersonException`.

`parseQueryStringEither` returns the errors of a `ParsingException` instead of throwing it. Exceptions are slow on
Scala.js and Scala Native, so it is the faster way to reject invalid params there. A query string or key that can't be
read at all still throws, as above:

```scala
"page=two".parseQueryStringEither[SearchParams]()
// Left(Seq(ParseError("q", "missing"), ParseError("page", "expected Int, got \"two\"", Some("two"))))
```

## Writing

`toQueryString` writes a URL-encoded query string, and `toQueryStringMap` the raw, unencoded keys and values. Keys
follow field declaration order:

```scala
SearchParams("Scala web", 2).toQueryString()
// q=Scala+web&page=2

SearchParams("Scala web", 2).toQueryStringMap()
// Map("q" -> Seq("Scala web"), "page" -> Seq("2"))
```

Keys and values are encoded like the WHATWG URL standard (browsers' `URLSearchParams`): as UTF-8, with ASCII letters,
digits and `*-._` kept, a space written as `+`, and everything else as `%XX`. The output is the same on every
platform; a lone surrogate, which has no UTF-8 form, is written as `�`. `parseQueryString` reads it back unchanged.

`WriteOptions` choose how sequences and nested objects are written. The default is `WriteOptions.default`: brackets
for sequences and dots for objects. Change it with `withSeqWriteMode` and `withObjWriteMode`:

```scala
val options = WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets).withObjWriteMode(ObjWriteMode.Brackets)
params.toQueryString(options)
```

`WriteOptions` replaced `Config` in 0.26.0.

| Mode | Example |
| --- | --- |
| `SeqWriteMode.Brackets` | `tags[0]=scala&tags[1]=web` |
| `SeqWriteMode.NoBrackets` | `tags=scala&tags=web` |
| `SeqWriteMode.EmptyBrackets` | `tags[]=scala&tags[]=web` |
| `ObjWriteMode.Dots` | `p.number=3&p.size=50` |
| `ObjWriteMode.Brackets` | `p[number]=3&p[size]=50` |

All of these styles are read, whatever the `WriteOptions`.

## Supported types

Querson reads and writes:

- `String`, `Boolean`, `Int`, `Long`, `Short`, `Byte`, `Double`, `Float`
- `BigInt`, `BigDecimal` (at most 1000 characters)
- `UUID`, `URI`
- `Instant`, `OffsetDateTime`, `ZonedDateTime`, `LocalDateTime`, `LocalDate`, `LocalTime`, `OffsetTime`
- `ZoneId`, `ZoneOffset`
- `Year`, `YearMonth`, `MonthDay`, `Month`, `DayOfWeek` (`Month` and `DayOfWeek` by name, like `JANUARY` and `MONDAY`)
- `Duration`, `Period`
- `Option[T]`, `Seq[T]`, `List[T]`, `Vector[T]`, `Set[T]`, `Map[String, V]`
- enums of singleton cases, by case name (`color=Red`), and singleton literal types
- case classes and named tuples, [sum types](#sum-types) (enums and sealed traits with fields), and
  [unions](#union-types)

On Scala.js and Scala Native, `ZoneId` and `ZonedDateTime` read region IDs like `Europe/Paris` only with the time zone
database, which Querson doesn't pull in because of its size. Add `io.github.cquiroz::scala-java-time-tzdb` to your app.

## Custom types

Add a type by mapping an existing instance. `bimap(read)(write)` reports an exception thrown by `read` as a
`ParseError` at the value's key; `emap` lets `read` return `Left(message)` instead:

```scala
case class Email(value: String)

given QueryStringRW[Email] =
  QueryStringRW[String].emap { text =>
    Either.cond(text.contains("@"), Email(text), "must contain @")
  }(_.value)
// email: must contain @, got "amira"

given QueryStringRW[java.util.Currency] =
  QueryStringRW[String].bimap(java.util.Currency.getInstance)(_.getCurrencyCode)
```

A mapped instance has no default value; add one with `.withDefault(value)`.

Type errors name the type an instance was mapped from ("expected Int"). Name your own type, and show an example of the
expected form, with `withName` and `withExample`:

```scala
case class UserId(value: Int)

given QueryStringRW[UserId] =
  QueryStringRW[Int].bimap(UserId(_))(_.value).withName("UserId").withExample("42")
// id: expected UserId like '42', got "abc"
```

Dates, times, durations, periods and UUIDs show an example of their format by default.

## Sequences

Repeated keys and bracketed keys are supported:

```scala
case class Filters(tags: Seq[String]) derives QueryStringRW

Map("tags" -> Seq("scala", "web")).parseQueryString[Filters]()
Map("tags[]" -> Seq("scala", "web")).parseQueryString[Filters]()
Map("tags[0]" -> Seq("scala"), "tags[1]" -> Seq("web")).parseQueryString[Filters]()
```

### Delimited sequences

`@delimited` reads and writes a `Seq`, `List`, `Vector` or `Set` field as one value, its items joined with a separator:

```scala
case class TagSearch(@delimited(",") tags: Seq[String], q: String = "") derives QueryStringRW

"tags=scala,web&q=hello, world".parseQueryString[TagSearch]()
// TagSearch(Seq("scala", "web"), "hello, world")

TagSearch(Seq("scala", "web")).toQueryString()
// tags=scala%2Cweb&q=
```

Only annotated fields are split. Repeated keys are read too (`tags=a,b&tags=c`), and empty items are skipped
(`tags=a,,b,`). Errors are reported at the item's index after splitting, like `tags[2]`. Writing an item that is empty
or contains the separator throws `QuersonException`, since it couldn't be read back.

## Nested objects

Nested fields support both dot and bracket notation.

```scala
case class Page(number: Int, size: Int) derives QueryStringRW
case class SearchParams(q: String, p: Page) derives QueryStringRW

Map(
  "q" -> Seq("scala"),
  "p.number" -> Seq("3"),
  "p.size" -> Seq("50")
).parseQueryString[SearchParams]()

Map(
  "q" -> Seq("scala"),
  "p[number]" -> Seq("3"),
  "p[size]" -> Seq("50")
).parseQueryString[SearchParams]()
```

They are written with dots by default:

```scala
SearchParams("scala", Page(3, 50)).toQueryString()
// q=scala&p.number=3&p.size=50
```

## Maps

A `Map[String, V]` reads an object with any keys, with dot or bracket notation, and is written like a nested object:

```scala
case class Search(filter: Map[String, String], counts: Map[String, Int]) derives QueryStringRW

"filter.status=open&filter[owner]=me&counts[red]=2".parseQueryString[Search]()
// Search(Map("status" -> "open", "owner" -> "me"), Map("red" -> 2))
```

Values can be of any type, including objects and sequences; their errors are reported at the key, like
`counts.red: expected Int, got "x"`. A missing or empty `Map` is empty.

A key must read back as the same name, so writing a key that is empty, a number (it would read as a sequence index), or
contains `.`, `[`, `]` or whitespace throws `QuersonException`.

## Flattening

`@flatten` reads and writes the fields of a nested case class as if they were declared in the enclosing one, without a
prefix. Use it to share fields, like paging, between many params classes:

```scala
case class Paging(page: Int = 1, size: Int = 20) derives QueryStringRW
case class SearchParams(q: String, @flatten paging: Paging) derives QueryStringRW

"q=scala&page=2".parseQueryString[SearchParams]()
// SearchParams("scala", Paging(2, 20))

SearchParams("scala", Paging(2, 20)).toQueryString()
// q=scala&page=2&size=20
```

Errors are reported at the keys as they are in the query (`page`, not `paging.page`). A default on the `@flatten` field
itself is used only when none of its fields are present. `@flatten` nests, and works inside nested objects too.

The flattened type must be a case class that derives `QueryStringRW`. Two fields reading the same key, and a class
flattened into itself, are compile errors. Named tuple fields can't be annotated, so `@flatten` is for case classes.

## Aliases

`@aliases` lists other names a field is read from, like the ones it had before a rename, so old links keep working.
Only the Scala name is written:

```scala
case class SearchParams(@aliases("query") q: String, @aliases("p") page: Int = 1) derives QueryStringRW

"query=scala&p=2".parseQueryString[SearchParams]()
// SearchParams("scala", 2)

SearchParams("scala", 2).toQueryString()
// q=scala&page=2
```

It works the same on the cases of enums and sum types:

```scala
enum Sort derives QueryStringRW:
  @aliases("date", "created") case Newest
  case Price

"sort=date".parseQueryString[(sort: Sort)]()
// (sort = Newest)
```

A query with more than one name of the same field is an error (`p: same param as "page", expected only one of them`).
Aliases must be string literals, and a name read by two fields or two cases is a compile error. `@flatten` and `@other`
fields have no key of their own, so they can't have aliases; the fields of a flattened class can.

## Fallback cases

An unknown case name is an error, unless one case is marked `@fallback`. Use it where a mistyped or outdated value
shouldn't fail the whole request:

```scala
enum Sort derives QueryStringRW:
  @fallback case Newest
  case Price

"sort=bogus".parseQueryString[(sort: Sort)]()
// (sort = Newest)
```

It works for sum types too: an unknown `@type` reads as the fallback case, whose fields are read as usual. The unknown
name is not kept. A missing param is not unknown: it still uses its default, or is reported as `missing`. Only one case
can be the fallback.

## Other params

An `@other` field of type `Map[String, Seq[String]]` collects the params that no other field reads, and writes them
back. Use it to keep the rest of a URL without modelling it, like tracking params in a "next page" link:

```scala
case class Listing(q: String, page: Int = 1, @other rest: Map[String, Seq[String]]) derives QueryStringRW

val listing = "q=scala&page=2&utm_source=mail".parseQueryString[Listing]()
// Listing("scala", 2, Map("utm_source" -> Seq("mail")))

listing.copy(page = 3).toQueryString()
// q=scala&page=3&utm_source=mail
```

Keys are relative to the object the field is in. Nested ones are keyed with dots, and objects in sequences with their
index (`f.a`, `s[0].x`), and are written back in the configured style. To be strict about unknown params, check that
`rest` holds only the keys you expect.

Only one `@other` field is allowed per class, and not in a `@flatten` class. Writing a key that a field reads, or that
can't be read back (like `a b`), throws `QuersonException`.

## Sum types

An enum or sealed trait whose cases have fields is read and written as an object, with the case name under the `@type`
key, like in Tupson. Cases without fields are written as only that key:

```scala
enum Filter derives QueryStringRW:
  case Range(min: Int, max: Int = 100)
  case Exact(value: String)
  case All

case class Search(q: String, filter: Filter) derives QueryStringRW

"q=scala&filter.@type=Range&filter.min=1".parseQueryString[Search]()
// Search("scala", Filter.Range(1, 100))

Search("scala", Filter.All).toQueryString()
// q=scala&filter.%40type=All
```

Rename the key with `@discriminator`:

```scala
@discriminator("kind")
sealed trait Shape derives QueryStringRW
case class Circle(r: Int) extends Shape
case class Rect(w: Int, h: Int) extends Shape
```

An unknown case lists the cases and suggests a close one:
`filter.@type: expected one of "Range", "Exact", "All", got "range" (did you mean "Range"?)`. A case field with the
same name as the key, also through `@flatten`, is a compile error, and so is a sealed type nested in another one. An
enum of singleton cases only, like `enum Color { case Red, Blue }`, is still written as the case name: `color=Red`.

## Union types

Unions of scalars, case classes and named tuples are supported. Use a [sum type](#sum-types) when the query says which case it
is, and a union when the case is told apart by which fields are present:

```scala
val id = Map("id" -> Seq("123"))
  .parseQueryString[(id: Int | String)]()
// (id = 123)

case class ByFirstname(firstname: String) derives QueryStringRW
case class ByLastname(lastname: String) derives QueryStringRW

val filter = Map("lastname" -> Seq("Smith"))
  .parseQueryString[ByFirstname | ByLastname]()
// ByLastname("Smith")
```

Union candidates are tried in declaration order. A case class or named tuple candidate is skipped when none of its
fields are present but a later candidate's are; ambiguous inputs use the first candidate that parses. When none does,
the error names them all: `id: expected Int or Boolean like 'true', got "x"`. A missing or empty union field uses the
default of its first candidate that has one, like `None` for `String | Option[Int]`.

Named tuples are plain tuples at runtime, so ones with the same number of fields can't be told apart when written. A
union of them, like `(firstname: String) | (lastname: String)`, is a compile error: use case classes or a sum type.

## Benchmarks

JMH-style benchmarks run on the JVM, Scala.js and Scala Native. See [benchmarks/README.md](benchmarks/README.md).
