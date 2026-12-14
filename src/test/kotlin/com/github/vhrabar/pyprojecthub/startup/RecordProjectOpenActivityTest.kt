package com.github.vhrabar.pyprojecthub.startup

import com.github.vhrabar.pyprojecthub.filter.FilterCriteria
import com.github.vhrabar.pyprojecthub.filter.ProjectFilter
import com.github.vhrabar.pyprojecthub.filter.SortOrder
import com.github.vhrabar.pyprojecthub.model.PyProject
import com.github.vhrabar.pyprojecthub.model.StandaloneProject
import com.github.vhrabar.pyprojecthub.settings.PyProjectHubSettings
import com.github.vhrabar.pyprojecthub.ui.ProjectOpener
import com.intellij.openapi.extensions.ExtensionPointName
import com.intellij.openapi.startup.ProjectActivity
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path

class RecordProjectOpenActivityTest : BasePlatformTestCase() {
    private lateinit var savedState: PyProjectHubSettings.State

    private val settings: PyProjectHubSettings get() = PyProjectHubSettings.getInstance()

    private val projectDir: Path get() = requireNotNull(ProjectOpener.dirOf(project))

    override fun setUp() {
        super.setUp()
        savedState = settings.state
        settings.loadState(PyProjectHubSettings.State())
    }

    override fun tearDown() {
        try {
            settings.loadState(savedState)
        } finally {
            super.tearDown()
        }
    }

    fun testIsRegisteredToRunForEveryOpenedProject() {
        // Looks up only this class: listing them all would also create other plugins' activities
        val activities = ExtensionPointName.create<ProjectActivity>("com.intellij.postStartupActivity")

        assertNotNull(activities.findExtension(RecordProjectOpenActivity::class.java))
    }

    fun testRecordsTheProjectsFolderAtTheCurrentTime() {
        val before = System.currentTimeMillis()
        RecordProjectOpenActivity().record(project)
        val after = System.currentTimeMillis()

        val recorded = requireNotNull(settings.state.openedAt[projectDir.toString()])
        assertTrue(recorded in before..after)
    }

    fun testOpeningAgainUpdatesTheTime() {
        settings.state.openedAt[projectDir.toString()] = 1L

        RecordProjectOpenActivity().record(project)

        assertTrue(requireNotNull(settings.state.openedAt[projectDir.toString()]) > 1L)
    }

    fun testARecordedOpenSortsThatProjectFirst() {
        // The scanner's form of the folder, so this also checks that recorded keys match scanned projects
        val opened = PyProject(projectDir.toAbsolutePath().normalize(), name = "opened")
        val other = PyProject(Path.of("/elsewhere/aaa").toAbsolutePath().normalize(), name = "aaa")

        RecordProjectOpenActivity().record(project)
        val nodes =
            ProjectFilter.apply(
                listOf(StandaloneProject(other), StandaloneProject(opened)),
                FilterCriteria(grouped = false, sort = SortOrder.RECENTLY_OPENED),
                settings.state.openedAt,
            )

        assertEquals(listOf("opened", "aaa"), nodes.map { it.project.displayName })
    }
}
