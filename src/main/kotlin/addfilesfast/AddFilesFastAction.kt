package addfilesfast

import com.intellij.application.options.CodeStyle
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.command.WriteCommandAction
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.fileEditor.OpenFileDescriptor
import com.intellij.openapi.project.DumbAware
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.InputValidatorEx
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.text.StringUtil
import com.intellij.openapi.vfs.LocalFileSystem
import com.intellij.openapi.vfs.VfsUtil
import com.intellij.openapi.vfs.VirtualFile
import java.nio.file.Path

private const val TITLE = "Add Any File"

/**
 * Asks for one or more file or folder names and creates them in the selected folder,
 * or next to the selected or open file, filling new files from templates.
 */
class AddFilesFastAction : AnAction(), DumbAware {

    override fun getActionUpdateThread() = ActionUpdateThread.BGT

    override fun update(e: AnActionEvent) {
        e.presentation.isEnabledAndVisible = e.project != null && targetDirectory(e) != null
    }

    override fun actionPerformed(e: AnActionEvent) {
        val project = e.project ?: return
        val selectedNode = RiderProjectModel.selectedNode(e.dataContext)
        val targetDir = targetDirectory(e) ?: run {
            Messages.showErrorDialog(project, "Could not work out where to create the new file. Select a file or folder and try again.", TITLE)
            return
        }

        val input = Messages.showInputDialog(
            project,
            "Add to '${targetDir.name}'. Use / for folders, commas or name.(a,b) for several files.",
            TITLE,
            null,
            "",
            NamesValidator,
        ) ?: return

        val entries = InputParser.parse(input)
        if (entries.isEmpty()) return

        val solutionDir = ProjectLocator.findSolutionDir(targetDir.toNioPath())
            ?: project.basePath?.let { Path.of(it) }
        val plans = entries.map { plan(it, targetDir.toNioPath(), solutionDir) }
        val created = createAll(project, targetDir, plans)

        // Add the files to the solution before opening them, so they open as part of their project.
        RiderProjectModel.register(project, created.map { it.file to it.registerAt }, selectedNode) { notRegistered ->
            if (project.isDisposed) return@register
            // Open every new file, as the original does, leaving the last one focused. navigate() rather than
            // FileEditorManager.openTextEditor, which 2026.3 deprecates; its replacement doesn't exist in 2026.2.
            created.forEachIndexed { index, item ->
                OpenFileDescriptor(project, item.file, item.caret.coerceAtLeast(0)).navigate(index == created.lastIndex)
            }
            if (notRegistered.isNotEmpty()) {
                Messages.showWarningDialog(
                    project,
                    "Created on disk, but could not add to the solution:\n" +
                        notRegistered.joinToString("\n") { relativeTo(targetDir, it.toNioPath()) },
                    TITLE,
                )
            }
        }
    }

    private data class Created(val file: VirtualFile, val caret: Int, val registerAt: RegisterAt)

    /**
     * The folder the user means: the selected folder, or the folder of the selected or
     * open file. Nodes with no file of their own, like solution folders, use the folder
     * Rider gives them; failing that, the solution's folder.
     */
    private fun targetDirectory(e: AnActionEvent): VirtualFile? {
        val selected = e.getData(CommonDataKeys.VIRTUAL_FILE)
        val dir = when {
            selected == null -> RiderProjectModel.selectedNode(e.dataContext)?.let { RiderProjectModel.directoryOf(it) }
                ?: e.project?.basePath?.let { LocalFileSystem.getInstance().findFileByPath(it) }
            selected.isDirectory -> selected
            else -> selected.parent
        }
        return dir?.takeIf { it.isInLocalFileSystem }
    }

    /** What to create for one parsed entry, worked out before any write happens. */
    private sealed interface Plan {
        val path: Path

        data class Folder(override val path: Path) : Plan
        data class File(override val path: Path, val template: RenderedTemplate?, val registerAt: RegisterAt) : Plan
    }

    private fun plan(entry: String, targetDir: Path, solutionDir: Path?): Plan {
        if (entry.endsWith('/')) return Plan.Folder(targetDir.resolve(entry.trimEnd('/')).normalize())

        val project = ProjectLocator.locate(targetDir, solutionDir)
        // "sln/name" and "prj/name" put the file at the solution or project root, as in the original.
        val (path, registerAt) = when {
            entry.startsWith("sln/") && solutionDir != null -> solutionDir.resolve(entry.substringAfterLast('/')) to RegisterAt.Solution
            entry.startsWith("prj/") && project.projectDir != null -> project.projectDir.resolve(entry.substringAfterLast('/')) to RegisterAt.Project
            else -> targetDir.resolve(entry) to RegisterAt.Selected
        }.let { (p, at) -> p.normalize() to at }

        val sources = TemplateEngine.sourcesFor(path.parent, userTemplateSources())
        val template = runCatching { TemplateEngine.render(path, project, sources) }
            .onFailure { thisLogger().warn("Could not render a template for $path", it) }
            .getOrNull()
        return Plan.File(path, template, registerAt)
    }

    /** `~/.vs/.templates`, kept from the Visual Studio extension so existing templates carry over. */
    private fun userTemplateSources(): List<TemplateSource> =
        DirectoryTemplateSource.allUnder(Path.of(System.getProperty("user.home"), ".vs", TEMPLATE_DIR))

    private fun createAll(project: Project, targetDir: VirtualFile, plans: List<Plan>): List<Created> {
        val created = mutableListOf<Created>()
        val existing = mutableListOf<String>()
        val failures = mutableListOf<String>()
        val lineSeparator = CodeStyle.getProjectOrDefaultSettings(project).lineSeparator

        WriteCommandAction.runWriteCommandAction(project, TITLE, null, {
            for (plan in plans) {
                try {
                    when (plan) {
                        is Plan.Folder -> VfsUtil.createDirectoryIfMissing(plan.path.toString())
                        is Plan.File -> {
                            val parent = VfsUtil.createDirectoryIfMissing(plan.path.parent.toString())
                                ?: error("Could not create folder ${plan.path.parent}")
                            val name = plan.path.fileName.toString()
                            if (parent.findChild(name) != null) {
                                existing += relativeTo(targetDir, plan.path)
                                continue
                            }
                            val file = parent.createChildData(this, name)
                            val template = plan.template
                            if (template != null) {
                                VfsUtil.saveText(file, StringUtil.convertLineSeparators(template.text, lineSeparator))
                            }
                            created += Created(file, template?.caretOffset ?: 0, plan.registerAt)
                        }
                    }
                } catch (ex: Exception) {
                    thisLogger().warn("Could not create ${plan.path}", ex)
                    failures += "${relativeTo(targetDir, plan.path)}: ${ex.message}"
                }
            }
        })

        if (existing.isNotEmpty()) {
            Messages.showInfoMessage(project, "Already exists:\n" + existing.joinToString("\n"), TITLE)
        }
        if (failures.isNotEmpty()) {
            Messages.showErrorDialog(project, failures.joinToString("\n"), TITLE)
        }
        return created
    }

    private fun relativeTo(base: VirtualFile, path: Path): String =
        runCatching { base.toNioPath().relativize(path).toString() }.getOrDefault(path.toString())
}

/** Shows parse and naming errors in the dialog before it closes. */
private object NamesValidator : InputValidatorEx {
    override fun getErrorText(inputString: String): String? {
        val entries = InputParser.parse(inputString)
        if (entries.isEmpty()) return if (inputString.isBlank()) null else "Nothing to create"
        for (entry in entries) {
            try {
                NameValidator.validate(entry.removePrefix("sln/").removePrefix("prj/"))
            } catch (ex: IllegalArgumentException) {
                return ex.message
            }
        }
        return null
    }

    override fun checkInput(inputString: String) = inputString.isNotBlank() && getErrorText(inputString) == null

    override fun canClose(inputString: String) = checkInput(inputString)
}
