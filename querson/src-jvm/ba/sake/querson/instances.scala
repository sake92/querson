package ba.sake.querson

import java.net.*
import scala.util.Try

given QueryStringRW[URL] = FromStringRW("URL", "https://example.com", str => Try(URI(str).toURL).toOption)
