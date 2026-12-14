package com.github.vhrabar.pyprojecthub.ui

import com.github.vhrabar.pyprojecthub.python.MemberInterpreterConfigurator
import com.intellij.ide.impl.OpenProjectTask
import com.intellij.ide.impl.ProjectUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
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
     * window" prompt isn't stacked on a modal dialog. With a [workspaceInterpreter], the opened project
     * uses it unless it already has an interpreter.
     */
    fun open(
        dir: Path,
        current: Project?,
        target: WindowTarget = WindowTarget.ASK,
        workspaceInterpreter: Path? = null,
    ) {
        ApplicationManager.getApplication().invokeLater(
            {
                val task = taskFor(target, current)
                val project = if (task == null) ProjectUtil.openOrImport(dir, current, false) else ProjectUtil.openOrImport(dir, task)
                if (project != null && workspaceInterpreter != null) {
                    MemberInterpreterConfigurator.configureAndNotify(project, workspaceInterpreter)
                }
            },
            ModalityState.nonModal(),
        )
    }

    /** How the IDE is told to open a project for [target]; null for [WindowTarget.ASK], which keeps the IDE's own choice. */
    internal fun taskFor(
        target: WindowTarget,
        current: Project?,
    ): OpenProjectTask? =
        when (target) {
            WindowTarget.ASK -> {
                null
            }

            WindowTarget.NEW_WINDOW -> {
                OpenProjectTask { forceOpenInNewFrame = true }
            }

            WindowTarget.THIS_WINDOW -> {
                OpenProjectTask {
                    forceOpenInNewFrame = current == null
                    forceReuseFrame = current != null
                    projectToClose = current
                }
            }
        }
}
