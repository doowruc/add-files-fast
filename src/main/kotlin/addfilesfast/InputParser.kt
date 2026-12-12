package addfilesfast

/**
 * Turns the text typed into the dialog into the list of relative paths to create.
 *
 * Supports the same syntax as the Visual Studio extension:
 * - `file1.txt, file2.txt` creates several files
 * - `widget.(html,js,css)` expands to `widget.html`, `widget.js` and `widget.css`
 * - `folder/` (trailing slash) creates a folder
 * - `scripts/app/test.js` creates the folders as needed
 *
 * Paths are returned with `/` as the separator. Folder entries keep their trailing `/`.
 */
object InputParser {
    // Ported verbatim from AddAnyFilePackage.GetParsedInput.
    private val pattern = Regex("""[,]?([^(,]*)([\./\\]?)[(]?((?<=[^(])[^,]*|[^)]+)[)]?""")

    fun parse(rawInput: String): List<String> {
        val input = rawInput.trim().trimStart('/', '\\').replace('\\', '/')
        if (input.isEmpty()) return emptyList()

        val results = mutableListOf<String>()
        for (match in pattern.findAll(input)) {
            // Group 3 is the extension, extension list, folder terminator or empty string.
            val path = match.groupValues[1].trim() + match.groupValues[2]
            for (ext in match.groupValues[3].split(',')) {
                val value = path + ext.trim()
                // "file.(txt,,txt)" or "file.txt,,file.txt,File.TXT" gives just ["file.txt"].
                if (value.isNotEmpty() && !value.endsWith('.') && results.none { it.equals(value, ignoreCase = true) }) {
                    results += value
                }
            }
        }
        return results
    }
}
