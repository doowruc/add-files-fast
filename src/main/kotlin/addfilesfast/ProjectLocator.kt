package addfilesfast

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.isDirectory
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readText

/**
 * Finds the .NET project a folder belongs to by reading project files on disk.
 *
 * This stands in for the Visual Studio project model. It reads `<RootNamespace>`
 * from the project file only, so a value set in `Directory.Build.props` or computed
 * by MSBuild is missed; the project file's name is used instead.
 */
object ProjectLocator {
    private val projectExtensions = setOf("csproj", "vbproj", "fsproj")
    private val rootNamespaceTag = Regex("""<RootNamespace>\s*([^<]*?)\s*</RootNamespace>""")
    private val webSdk = Regex("""Sdk\s*=\s*"Microsoft\.NET\.Sdk\.Web"""")
    private val aspNetCoreMvc = Regex("""Include\s*=\s*"Microsoft\.AspNetCore\.(Mvc|App)"""")
    private val systemWebMvc = Regex("""Include\s*=\s*"System\.Web\.Mvc[",]""")

    /**
     * Looks in [dir] and its parents, but not above [stopAt] (usually the solution
     * folder), for the nearest project file.
     */
    fun locate(dir: Path, stopAt: Path?): ProjectInfo {
        val start = dir.toAbsolutePath().normalize()
        // A folder outside the solution folder (a project referenced from elsewhere)
        // still belongs to the nearest project above it, so only stop when inside.
        val limit = stopAt?.toAbsolutePath()?.normalize()?.takeIf { start.startsWith(it) }
        var current: Path? = start
        while (current != null) {
            findProjectFile(current)?.let { return read(it) }
            if (current == limit) break
            current = current.parent
        }
        return ProjectInfo(projectDir = stopAt, rootNamespace = null, mvcNamespace = null)
    }

    /** The folder of the nearest `.sln` or `.slnx` file at or above [dir], or null. */
    fun findSolutionDir(dir: Path): Path? =
        generateSequence(dir.toAbsolutePath().normalize()) { it.parent }
            .firstOrNull { folder -> findFile(folder) { it == "sln" || it == "slnx" } != null }

    fun read(projectFile: Path): ProjectInfo {
        val xml = runCatching { projectFile.readText() }.getOrDefault("")
        val declared = rootNamespaceTag.find(xml)?.groupValues?.get(1)?.takeIf { it.isNotEmpty() }
        val rootNamespace = TemplateEngine.cleanNamespace(declared ?: projectFile.nameWithoutExtension, stripPeriods = false)
        val mvcNamespace = when {
            webSdk.containsMatchIn(xml) || aspNetCoreMvc.containsMatchIn(xml) -> "Microsoft.AspNetCore.Mvc"
            systemWebMvc.containsMatchIn(xml) -> "System.Web.Mvc"
            else -> null
        }
        return ProjectInfo(projectFile.parent, rootNamespace, mvcNamespace)
    }

    private fun findProjectFile(dir: Path): Path? = findFile(dir) { it in projectExtensions }

    private fun findFile(dir: Path, extensionMatches: (String) -> Boolean): Path? {
        if (!dir.isDirectory()) return null
        return Files.list(dir).use { stream ->
            stream.filter { it.isRegularFile() && extensionMatches(it.name.substringAfterLast('.', "").lowercase()) }
                .sorted()
                .findFirst()
                .orElse(null)
        }
    }
}
