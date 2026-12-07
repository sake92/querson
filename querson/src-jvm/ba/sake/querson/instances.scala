package ba.sake.querson

import java.net.*
import scala.util.Try

given QueryStringRW[URL] = QueryStringRW.fromString("URL")(str => Try(URI(str).toURL).toOption)
