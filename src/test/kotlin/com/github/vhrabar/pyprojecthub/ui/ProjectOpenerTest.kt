package com.github.vhrabar.pyprojecthub.ui

import com.intellij.testFramework.fixtures.BasePlatformTestCase
import java.nio.file.Path

class ProjectOpenerTest : BasePlatformTestCase() {
    private val otherDir: Path = Path.of("/elsewhere/other").toAbsolutePath().normalize()

    fun testAskLeavesTheChoiceToTheIde() {
        assertNull(ProjectOpener.taskFor(WindowTarget.ASK))
        assertNull(ProjectOpener.projectToClose(WindowTarget.ASK, otherDir, project))
    }

    fun testNewWindowForcesANewFrameAndClosesNothing() {
        val task = requireNotNull(ProjectOpener.taskFor(WindowTarget.NEW_WINDOW))

        assertTrue(task.forceOpenInNewFrame)
        assertNull(ProjectOpener.projectToClose(WindowTarget.NEW_WINDOW, otherDir, project))
    }

    fun testThisWindowReplacesTheCurrentProject() {
        val task = requireNotNull(ProjectOpener.taskFor(WindowTarget.THIS_WINDOW))

        assertTrue(task.forceOpenInNewFrame)
        assertSame(project, ProjectOpener.projectToClose(WindowTarget.THIS_WINDOW, otherDir, project))
    }

    fun testThisWindowWithoutACurrentProjectClosesNothing() {
        assertNull(ProjectOpener.projectToClose(WindowTarget.THIS_WINDOW, otherDir, null))
    }

    fun testThisWindowClosesNothingWhenTheFolderIsAlreadyOpen() {
        val openDir = requireNotNull(ProjectOpener.dirOf(project))

        assertNull(ProjectOpener.projectToClose(WindowTarget.THIS_WINDOW, openDir, project))
    }
}
