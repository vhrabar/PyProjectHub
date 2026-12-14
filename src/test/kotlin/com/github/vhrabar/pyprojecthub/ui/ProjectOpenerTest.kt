package com.github.vhrabar.pyprojecthub.ui

import com.intellij.testFramework.fixtures.BasePlatformTestCase

class ProjectOpenerTest : BasePlatformTestCase() {
    fun testAskLeavesTheChoiceToTheIde() {
        assertNull(ProjectOpener.taskFor(WindowTarget.ASK, project))
    }

    fun testNewWindowForcesANewFrameAndClosesNothing() {
        val task = requireNotNull(ProjectOpener.taskFor(WindowTarget.NEW_WINDOW, project))

        assertTrue(task.forceOpenInNewFrame)
        assertFalse(task.forceReuseFrame)
        assertNull(task.projectToClose)
    }

    fun testThisWindowReplacesTheCurrentProject() {
        val task = requireNotNull(ProjectOpener.taskFor(WindowTarget.THIS_WINDOW, project))

        assertFalse(task.forceOpenInNewFrame)
        assertTrue(task.forceReuseFrame)
        assertSame(project, task.projectToClose)
    }

    fun testThisWindowWithoutACurrentProjectOpensANewWindow() {
        val task = requireNotNull(ProjectOpener.taskFor(WindowTarget.THIS_WINDOW, null))

        assertTrue(task.forceOpenInNewFrame)
        assertFalse(task.forceReuseFrame)
        assertNull(task.projectToClose)
    }
}
