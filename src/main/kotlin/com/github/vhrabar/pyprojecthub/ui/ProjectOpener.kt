package com.github.vhrabar.pyprojecthub.ui

import com.github.vhrabar.pyprojecthub.python.MemberInterpreterConfigurator
import com.intellij.ide.impl.ProjectUtil
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.project.Project
import com.intellij.openapi.project.ProjectManager
import java.nio.file.InvalidPathException
import java.nio.file.Path

object ProjectOpener {
    /** The folders of the projects open in the IDE, in the same normalized form the scanner uses. */
    fun openProjectDirs(): Set<Path> =
        ProjectManager.getInstance().openProjects.mapNotNullTo(mutableSetOf()) { project ->
            project.basePath?.let { base ->
                try {
                    Path.of(base).toAbsolutePath().normalize()
                } catch (_: InvalidPathException) {
                    null
                }
            }
        }

    /**
     * Opens [dir] as a project, or focuses it if it's already open (see [openProjectDirs]). Runs after the browser dialog has
     * closed, so the IDE's own "this window / new window" prompt isn't stacked on a modal dialog.
     * With a [workspaceInterpreter], the opened project uses it unless it already has an interpreter.
     */
    fun open(
        dir: Path,
        current: Project?,
        workspaceInterpreter: Path? = null,
    ) {
        ApplicationManager.getApplication().invokeLater(
            {
                val project = ProjectUtil.openOrImport(dir, current, false)
                if (project != null && workspaceInterpreter != null) {
                    MemberInterpreterConfigurator.configureAndNotify(project, workspaceInterpreter)
                }
            },
            ModalityState.nonModal(),
        )
    }
}
