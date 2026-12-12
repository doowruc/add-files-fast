package addfilesfast

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.DataContext
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.diagnostic.logger
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.VirtualFile
import com.intellij.platform.backend.workspace.WorkspaceModel
import com.intellij.util.concurrency.AppExecutorUtil
import com.jetbrains.rider.projectView.actions.NewSolutionFolderAction
import com.jetbrains.rider.projectView.actions.addExisting.AddExistingFileSession
import com.jetbrains.rider.projectView.workspace.ProjectModelEntity
import com.jetbrains.rider.projectView.workspace.getProjectModelEntity
import com.jetbrains.rider.projectView.workspace.getSolutionEntity
import com.jetbrains.rider.projectView.workspace.getVirtualFileAsParent
import com.jetbrains.rider.projectView.workspace.isProject
import com.jetbrains.rider.projectView.workspace.isProjectFile
import com.jetbrains.rider.projectView.workspace.isSolution
import java.util.concurrent.TimeUnit

/** Where in the solution a new file is registered. */
enum class RegisterAt { Selected, Solution, Project }

/**
 * Adds new files to Rider's project model, the way Rider's own "New File" does,
 * so they show in the Solution Explorer. Files at the solution root go into a
 * "Solution Items" solution folder, which Rider itself doesn't offer.
 *
 * These Rider APIs aren't documented and may change, so every call is guarded:
 * if one fails, the file stays on disk and is reported back as not registered.
 */
internal object RiderProjectModel {
    private const val SOLUTION_ITEMS = "Solution Items"
    private const val NEW_SOLUTION_FOLDER_ACTION_ID = "NewRiderSolutionFolder"
    private const val WAIT_STEP_MS = 100L
    private const val WAIT_STEPS = 50
    private val log = logger<RiderProjectModel>()

    /** The Solution Explorer node the action was invoked on, or the open file's node. */
    fun selectedNode(dataContext: DataContext): ProjectModelEntity? =
        // Called from update() on every menu refresh, so failures are logged at debug level only.
        guarded("read the selected node", quiet = true) { dataContext.getProjectModelEntity(true) }

    /** The folder on disk for a node that has no file of its own, such as a solution folder. */
    fun directoryOf(node: ProjectModelEntity): VirtualFile? = guarded("find the node's folder") { node.getVirtualFileAsParent() }

    fun isSolution(node: ProjectModelEntity?): Boolean = node != null && guarded("check the node type") { node.isSolution() } == true

    /**
     * Registers each file, then calls [onDone] on the UI thread with the files that
     * could not be registered. Must be called on the UI thread, outside a write action.
     *
     * Rider records each change to the solution as its own undo step, separate from the
     * step that created the files, so undoing an add takes one undo per change.
     */
    fun register(
        project: Project,
        files: List<Pair<VirtualFile, RegisterAt>>,
        selected: ProjectModelEntity?,
        onDone: (notRegistered: List<VirtualFile>) -> Unit,
    ) {
        if (files.isEmpty()) return onDone(emptyList())

        val failed = mutableListOf<VirtualFile>()
        val forSolutionItems = mutableListOf<VirtualFile>()

        for ((file, at) in files) {
            val node = when (at) {
                RegisterAt.Selected -> selected?.let { nodeForNewFileNextTo(it) }
                RegisterAt.Project -> selected?.let { containingProject(it) }
                RegisterAt.Solution -> null
            }
            when {
                at == RegisterAt.Solution || isSolution(node) -> forSolutionItems += file
                node == null -> failed += file
                !add(project, node, file) -> failed += file
            }
        }

        if (forSolutionItems.isEmpty()) return onDone(failed)

        withSolutionItems(project, WAIT_STEPS, created = false) { folder ->
            for (file in forSolutionItems) {
                if (folder == null || !add(project, folder, file)) failed += file
            }
            onDone(failed)
        }
    }

    /** Mirrors Rider's New File: a selected file means its parent folder. */
    private fun nodeForNewFileNextTo(node: ProjectModelEntity): ProjectModelEntity? =
        guarded("find the parent node") { if (node.isProjectFile()) node.parentEntity else node }

    private fun containingProject(node: ProjectModelEntity): ProjectModelEntity? =
        guarded("find the containing project") { generateSequence(node) { it.parentEntity }.firstOrNull { it.isProject() } }

    private fun add(project: Project, node: ProjectModelEntity, file: VirtualFile): Boolean =
        guarded("add ${file.path} to ${node.name}") { AddExistingFileSession.run(node, project, file).success } == true

    /**
     * Finds the "Solution Items" folder, creating it if needed. The backend creates it
     * without returning it, so wait for it to appear in the workspace model.
     */
    private fun withSolutionItems(project: Project, stepsLeft: Int, created: Boolean, then: (ProjectModelEntity?) -> Unit) {
        val solution = guarded("read the solution") { WorkspaceModel.getInstance(project).getSolutionEntity() }
            ?: return then(null)
        val existing = guarded("list solution folders") {
            solution.childrenEntities.firstOrNull { it.name.equals(SOLUTION_ITEMS, ignoreCase = true) }
        }

        when {
            existing != null -> then(existing)
            !created -> {
                val action = ActionManager.getInstance().getAction(NEW_SOLUTION_FOLDER_ACTION_ID) as? NewSolutionFolderAction
                if (action == null || guarded("create $SOLUTION_ITEMS") { action.execute(solution, project, SOLUTION_ITEMS) } == null) {
                    return then(null)
                }
                withSolutionItems(project, stepsLeft, created = true, then)
            }
            stepsLeft <= 0 -> {
                log.warn("'$SOLUTION_ITEMS' did not appear in the workspace model")
                then(null)
            }
            else -> AppExecutorUtil.getAppScheduledExecutorService().schedule({
                ApplicationManager.getApplication().invokeLater({ withSolutionItems(project, stepsLeft - 1, true, then) }, project.disposed)
            }, WAIT_STEP_MS, TimeUnit.MILLISECONDS)
        }
    }

    /** Runs [block], logging and returning null if Rider's API throws or has changed shape. */
    private inline fun <T> guarded(what: String, quiet: Boolean = false, block: () -> T): T? =
        try {
            block()
        } catch (e: Exception) {
            if (quiet) log.debug("Could not $what", e) else log.warn("Could not $what", e)
            null
        } catch (e: LinkageError) {
            log.warn("Rider's API has changed; could not $what", e)
            null
        }
}
