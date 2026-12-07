package ba.sake.querson

/** Takes a raw map of query string and converts it into a JSON-like AST
  *
  * @param queryStringMap
  *   Raw map of query string
  * @return
  *   Query string AST
  */
def parseQSMap(queryStringMap: QueryStringMap): QueryStringData =
  if queryStringMap.keysIterator.forall(isFlatKey) then
    QueryStringData.Obj(queryStringMap.iterator.map { (key, values) =>
      key -> QueryStringData.Sequence(values.map(QueryStringData.Simple.apply))
    }.toMap)
  else QuersonParser.parse(queryStringMap)

private[querson] def isFlatKey(key: String): Boolean =
  key.nonEmpty && key.toIntOption.isEmpty && key.forall(KeyScanner.isNameChar)
