package addfilesfast

/**
 * Rejects names that are not valid on Windows, so files created on a Mac still
 * work for teammates on Windows (the original extension only ran there).
 */
object NameValidator {
    private val reservedName = Regex("""(?i)^(PRN|AUX|NUL|CON|COM\d|LPT\d)(\.|$)""")
    private val invalidChars: Set<Char> = buildSet {
        addAll(listOf('<', '>', ':', '"', '|', '?', '*', '\\'))
        for (c in 0..31) add(c.toChar())
    }

    /** Throws [IllegalArgumentException] describing the first invalid segment of [path]. */
    fun validate(path: String) {
        for (segment in path.split('/').filter { it.isNotEmpty() }) {
            require(!reservedName.containsMatchIn(segment)) { "The name '$segment' is a system reserved name." }
            require(segment != "." && segment != "..") { "The name '$segment' is not allowed." }
            require(segment.none { it in invalidChars }) { "The name '$segment' contains invalid characters." }
        }
    }
}
