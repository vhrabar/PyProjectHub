package com.github.vhrabar.pyprojecthub.ui

import com.intellij.openapi.actionSystem.ActionManager
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUiKind
import com.intellij.openapi.actionSystem.AnAction
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.CommonDataKeys
import com.intellij.openapi.actionSystem.ex.ActionUtil
import com.intellij.openapi.actionSystem.impl.SimpleDataContext
import com.intellij.openapi.project.Project
import com.intellij.openapi.vfs.LocalFileSystem
import java.nio.file.Path

/**
 * Opens a folder in a project's terminal through the bundled Terminal plugin's own "Open in Terminal"
 * action.
 * TODO: replace with native solution once it hits stable, as alternative was deprecsted in 2026.2
 */
internal object TerminalOpener {
    const val ACTION_ID = "Terminal.OpenInTerminal"

    /** Whether the Terminal plugin is installed and enabled. */
    fun isAvailable(): Boolean = action() != null

    /** Opens a terminal tab in [project]'s Terminal tool window, started in [dir]. */
    fun open(
        dir: Path,
        project: Project,
    ) {
        val action = action() ?: return
        val folder = LocalFileSystem.getInstance().refreshAndFindFileByNioFile(dir) ?: return
        val context =
            SimpleDataContext
                .builder()
                .add(CommonDataKeys.PROJECT, project)
                .add(CommonDataKeys.VIRTUAL_FILE, folder)
                .build()
        val event =
            AnActionEvent.createEvent(action, context, action.templatePresentation.clone(), ActionPlaces.POPUP, ActionUiKind.POPUP, null)
        ActionUtil.performAction(action, event)
    }

    private fun action(): AnAction? = ActionManager.getInstance().getAction(ACTION_ID)
}
