package addfilesfast

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.readText

/** A folder of `*.txt` templates. Earlier sources in a list win over later ones. */
interface TemplateSource {
    /** File names of the templates in this source, e.g. `.cs.txt` or `bower.json.txt`. */
    val names: List<String>
    fun read(name: String): String?
}

/** One folder on disk (not recursive; see [DirectoryTemplateSource.allUnder]). */
class DirectoryTemplateSource(private val dir: Path) : TemplateSource {
    override val names: List<String> by lazy {
        Files.list(dir).use { stream ->
            stream.filter { it.isRegularFile() && it.name.endsWith(TEMPLATE_EXT, ignoreCase = true) }
                .map { it.name }
                .sorted()
                .toList()
        }
    }

    override fun read(name: String): String? = dir.resolve(name).takeIf { it.isRegularFile() }?.readText()

    companion object {
        /** A source for [root] and for each folder below it, like the original's recursive search. */
        fun allUnder(root: Path): List<TemplateSource> {
            if (!root.isDirectory()) return emptyList()
            return Files.walk(root).use { stream ->
                stream.filter { it.isDirectory() }.sorted().map { DirectoryTemplateSource(it) as TemplateSource }.toList()
            }
        }
    }
}

/** The templates bundled in the plugin jar, listed in `templates/index.txt`. */
object BuiltInTemplateSource : TemplateSource {
    private const val ROOT = "/templates/"

    override val names: List<String> by lazy {
        javaClass.getResourceAsStream(ROOT + "index.txt")?.bufferedReader()?.use { reader ->
            reader.readLines().map { it.trim() }.filter { it.isNotEmpty() }
        }.orEmpty()
    }

    override fun read(name: String): String? =
        javaClass.getResourceAsStream(ROOT + name)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
}

/** What the template tokens need to know about the project the new file belongs to. */
data class ProjectInfo(
    /** Folder holding the project file; the namespace grows with each folder below it. */
    val projectDir: Path?,
    /** The project's root namespace, or null when there is no .NET project. */
    val rootNamespace: String?,
    /** `Microsoft.AspNetCore.Mvc` or `System.Web.Mvc` for MVC projects, otherwise null. */
    val mvcNamespace: String?,
)

/** A template with its tokens replaced. [caretOffset] is where the `$` marker was, or -1. */
data class RenderedTemplate(val text: String, val caretOffset: Int)

const val TEMPLATE_EXT = ".txt"
const val TEMPLATE_DIR = ".templates"

object TemplateEngine {
    private val interfaceName = Regex("^I[A-Z].*")
    private val enumName = Regex(".+Enum$")
    private val controllerName = Regex(".+Controller$")

    /**
     * Picks a template for [file] from [sources] (highest priority first) and fills it in.
     * Returns null when no template matches, in which case the file is created empty.
     * The text always uses `\n` line endings.
     */
    fun render(file: Path, project: ProjectInfo, sources: List<TemplateSource>): RenderedTemplate? {
        val content = findTemplate(file.name, project, sources) ?: return null

        var text = replaceTokens(content, file, project)
        val caret = text.indexOf('$')
        if (caret >= 0) text = text.removeRange(caret, caret + 1)
        return RenderedTemplate(text, caret)
    }

    /** Template sources for a new file in [dir]: `.templates` folders from [dir] upwards, then [extra], then the built-ins. */
    fun sourcesFor(dir: Path, extra: List<TemplateSource> = emptyList()): List<TemplateSource> {
        val fromFolders = generateSequence(dir.toAbsolutePath().normalize()) { it.parent }
            .flatMap { DirectoryTemplateSource.allUnder(it.resolve(TEMPLATE_DIR)) }
            .toList()
        return fromFolders + extra + BuiltInTemplateSource
    }

    internal fun findTemplate(name: String, project: ProjectInfo, sources: List<TemplateSource>): String? {
        val extension = extensionOf(name).lowercase()
        val safeName = safeNameOf(name)

        // 1. Exact file name, e.g. "Dockerfile" uses "dockerfile.txt".
        firstMatch(sources) { it.equals(name + TEMPLATE_EXT, ignoreCase = true) }?.let { (source, tmpl) ->
            return source.read(tmpl)
        }

        // 2. Convention, e.g. "DataRepository.cs" uses "repository.txt".
        firstMatch(sources) { (safeName + TEMPLATE_EXT).endsWith(it, ignoreCase = true) }?.let { (source, tmpl) ->
            return source.read(tmpl)
        }

        // 3. Extension, e.g. "Test.cs" uses ".cs.txt", or ".cs-interface.txt" for "ITest.cs".
        if (extension.isEmpty()) return null
        firstMatch(sources) { it.equals(extension + TEMPLATE_EXT, ignoreCase = true) }?.let { (source, tmpl) ->
            val specific = specificVariant(safeName, extension, project) + TEMPLATE_EXT
            // The original assumed the variant sat next to the extension template;
            // fall back to the plain one when it does not.
            val specificName = source.names.firstOrNull { it.equals(specific, ignoreCase = true) }
            return source.read(specificName ?: tmpl)
        }

        return null
    }

    private fun firstMatch(sources: List<TemplateSource>, predicate: (String) -> Boolean): Pair<TemplateSource, String>? {
        for (source in sources) {
            source.names.firstOrNull(predicate)?.let { return source to it }
        }
        return null
    }

    private fun specificVariant(safeName: String, extension: String, project: ProjectInfo): String = when {
        interfaceName.containsMatchIn(safeName) -> "$extension-interface"
        enumName.containsMatchIn(safeName) -> "$extension-enum"
        controllerName.containsMatchIn(safeName) && project.mvcNamespace != null -> "$extension-controller"
        else -> extension
    }

    internal fun replaceTokens(template: String, file: Path, project: ProjectInfo): String {
        var ns = project.rootNamespace?.takeIf { it.isNotEmpty() } ?: "MyNamespace"
        val relative = relativeFolder(file.parent, project.projectDir)
        if (relative.isNotEmpty()) ns += "." + cleanNamespace(relative)

        return normaliseLineEndings(template.removePrefix("﻿"))
            .replace("{namespace}", ns)
            .replace("{itemname}", safeNameOf(file.name))
            .replace("{mvcprojectnamespace}", project.mvcNamespace.orEmpty())
    }

    private fun relativeFolder(dir: Path?, projectDir: Path?): String {
        if (dir == null || projectDir == null) return ""
        val d = dir.toAbsolutePath().normalize()
        val p = projectDir.toAbsolutePath().normalize()
        if (!d.startsWith(p)) return ""
        return p.relativize(d).joinToString("/") { it.toString() }
    }

    /** Folder path to namespace segments, as ProjectHelpers.CleanNameSpace does. */
    internal fun cleanNamespace(ns: String, stripPeriods: Boolean = true): String {
        var result = if (stripPeriods) ns.replace(".", "") else ns
        result = result.replace(" ", "").replace("-", "").replace('/', '.').replace('\\', '.')
        return result
    }

    private fun normaliseLineEndings(text: String) = text.replace(Regex("\r\n|\n\r|\r"), "\n")

    /** `Foo.cs` gives `Foo`; dot-files such as `.gitignore` keep their whole name. */
    internal fun safeNameOf(name: String): String =
        if (name.startsWith('.')) name else name.substringBeforeLast('.', name)

    /** Like .NET's Path.GetExtension: `.cs` for `Foo.cs`, `.gitignore` for `.gitignore`, empty for `Makefile`. */
    internal fun extensionOf(name: String): String {
        val dot = name.lastIndexOf('.')
        return if (dot < 0 || dot == name.length - 1) "" else name.substring(dot)
    }
}
