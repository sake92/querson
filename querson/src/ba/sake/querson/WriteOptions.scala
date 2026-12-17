package ba.sake.querson

/** How to write query params: start from [[WriteOptions.default]] and change what you need, e.g.
  * `WriteOptions.default.withSeqWriteMode(SeqWriteMode.NoBrackets)`.
  *
  *   - `seqWriteMode`: keys of sequence items, like `tags[0]`, `tags[]` or `tags`.
  *   - `objWriteMode`: keys of nested object fields, like `p.number` or `p[number]`.
  *
  * Every style is read, whatever the options.
  */
final class WriteOptions private (
    val seqWriteMode: SeqWriteMode,
    val objWriteMode: ObjWriteMode
) {
  // Not a case class, and the constructor is private, so new options can be added without breaking compatibility.

  def withSeqWriteMode(seqWriteMode: SeqWriteMode): WriteOptions = copy(seqWriteMode = seqWriteMode)
  def withObjWriteMode(objWriteMode: ObjWriteMode): WriteOptions = copy(objWriteMode = objWriteMode)

  private def copy(seqWriteMode: SeqWriteMode = seqWriteMode, objWriteMode: ObjWriteMode = objWriteMode): WriteOptions =
    new WriteOptions(seqWriteMode, objWriteMode)

  override def equals(other: Any): Boolean = other match {
    case o: WriteOptions => seqWriteMode == o.seqWriteMode && objWriteMode == o.objWriteMode
    case _               => false
  }

  override def hashCode: Int = (seqWriteMode, objWriteMode).##

  override def toString: String = s"WriteOptions(seqWriteMode = $seqWriteMode, objWriteMode = $objWriteMode)"
}

object WriteOptions {

  /** Brackets for sequences (`tags[0]`), dots for nested objects (`p.number`) */
  val default: WriteOptions = new WriteOptions(seqWriteMode = SeqWriteMode.Brackets, objWriteMode = ObjWriteMode.Dots)
}
