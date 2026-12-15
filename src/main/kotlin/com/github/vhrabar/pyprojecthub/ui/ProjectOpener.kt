package com.github.vhrabar.pyprojecthub.ui

import com.github.vhrabar.pyprojecthub.python.MemberInterpreterConfigurator
import com.intellij.ide.impl.OpenProjectTask
import com.intellij.ide.impl.ProjectUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import com.intellij.openapi.wm.impl.welcomeScreen.WelcomeFrame
import java.nio.file.InvalidPathException
import java.nio.file.Path

/** Which window an opened project goes to. */
enum class WindowTarget {
    ASK,
    NEW_WINDOW,
    THIS_WINDOW,
}

object ProjectOpener {
    /** The folders of the projects open in the IDE, in the same normalized form the scanner uses. */
    fun openProjectDirs(): Set<Path> = ProjectManager.getInstance().openProjects.mapNotNullTo(mutableSetOf(), ::dirOf)

    /** [project]'s folder in the same normalized form the scanner uses, or null if it has none. */
    fun dirOf(project: Project): Path? =
        project.basePath?.let { base ->
            try {
                Path.of(base).toAbsolutePath().normalize()
            } catch (_: InvalidPathException) {
                null
            }
        }

    /**
     * Opens [dir] as a project in the window [target] names, or focuses it if it's already open (see
     * [openProjectDirs]). Runs after the browser dialog has closed, so the IDE's own "this window / new
     * window" prompt isn't stacked on a modal dialog. [WindowTarget.THIS_WINDOW] closes [current] first, and
     * opens it again if [dir] couldn't be opened; nothing happens if the user keeps [current] open. With a
     * [workspaceInterpreter], the opened project uses it unless it already has an interpreter.
     */
    fun open(
        dir: Path,
        current: Project?,
        target: WindowTarget = WindowTarget.ASK,
        workspaceInterpreter: Path? = null,
    ) {
        ApplicationManager.getApplication().invokeLater(
            {
                val replaced = projectToClose(target, dir, current)
                val replacedDir = replaced?.let(::dirOf)
                if (replaced != null && !ProjectManager.getInstance().closeAndDispose(replaced)) return@invokeLater

                val task = taskFor(target)
                val project = if (task == null) ProjectUtil.openOrImport(dir, current, false) else ProjectUtil.openOrImport(dir, task)
                if (project == null && replaced != null) {
                    replacedDir?.let { ProjectUtil.openOrImport(it, newWindowTask()) }
                    WelcomeFrame.showIfNoProjectOpened()
                }
                if (project != null && workspaceInterpreter != null) {
                    MemberInterpreterConfigurator.configureAndNotify(project, workspaceInterpreter)
                }
            },
            ModalityState.nonModal(),
        )
    }

    /**
     * The project to close before opening [dir], or null to close nothing. The IDE has no public API to force a
     * project into an existing window, so [WindowTarget.THIS_WINDOW] closes [current] and opens a new window.
     * Nothing is closed when [dir] is already open, as it only gets focused then.
     */
    internal fun projectToClose(
        target: WindowTarget,
        dir: Path,
        current: Project?,
    ): Project? = current?.takeIf { target == WindowTarget.THIS_WINDOW && !it.isDisposed && dir !in openProjectDirs() }

    /** How the IDE is told to open a project for [target]; null for [WindowTarget.ASK], which keeps the IDE's own choice. */
    internal fun taskFor(target: WindowTarget): OpenProjectTask? =
        when (target) {
            WindowTarget.ASK -> null
            WindowTarget.NEW_WINDOW, WindowTarget.THIS_WINDOW -> newWindowTask()
        }

    private fun newWindowTask(): OpenProjectTask = OpenProjectTask.build().withForceOpenInNewFrame(true)
}
