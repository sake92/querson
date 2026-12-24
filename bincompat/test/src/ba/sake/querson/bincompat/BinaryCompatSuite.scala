package ba.sake.querson.bincompat

/** Runs code compiled against the last Querson release (bincompat-fixtures) with the current Querson. Derived instances
  * call Querson's package-private internals, which MiMa doesn't check; a change there fails here with a
  * NoSuchMethodError or similar LinkageError.
  */
class BinaryCompatSuite extends munit.FunSuite {

  test("runs with the current Querson, not the release the fixtures were compiled against") {
    val location = classOf[ba.sake.querson.QueryStringRW[?]].getProtectionDomain.getCodeSource.getLocation.toString
    assert(!location.endsWith(".jar"), s"Querson was loaded from $location")
  }

  Checks.all.foreach { check =>
    test(check.name) {
      val actual =
        try check.run()
        catch {
          // munit treats LinkageError as fatal and would abort the run; report it as this check's failure
          case e: LinkageError => fail(s"code compiled against the last release no longer links: $e", e)
        }
      assertEquals(actual, check.expected)
    }
  }
}
