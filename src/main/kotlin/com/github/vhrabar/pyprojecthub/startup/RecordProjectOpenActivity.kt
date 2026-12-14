package com.github.vhrabar.pyprojecthub.startup

import com.github.vhrabar.pyprojecthub.settings.PyProjectHubSettings
import com.github.vhrabar.pyprojecthub.ui.ProjectOpener
import com.intellij.openapi.application.EDT
import com.intellij.openapi.project.Project
import com.intellij.openapi.startup.ProjectActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Records every project the IDE opens,so the browser's "Recently opened" sort counts it. The IDE's own recent
 * projects list can't be read instead: its API is internal.
 */
internal class RecordProjectOpenActivity : ProjectActivity {
    override suspend fun execute(project: Project) {
        val dir = ProjectOpener.dirOf(project) ?: return
        // The browser reads these timestamps on the EDT, so they are only ever written there too
        withContext(Dispatchers.EDT) { PyProjectHubSettings.getInstance().recordOpened(dir) }
    }
}
