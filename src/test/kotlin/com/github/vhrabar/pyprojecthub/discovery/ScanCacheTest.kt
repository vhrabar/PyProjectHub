package com.github.vhrabar.pyprojecthub.discovery

import com.github.vhrabar.pyprojecthub.discovery.ScanCache.Stamp
import com.github.vhrabar.pyprojecthub.model.PyProject
import com.github.vhrabar.pyprojecthub.model.ScanResult
import com.github.vhrabar.pyprojecthub.model.StandaloneProject
import com.github.vhrabar.pyprojecthub.model.UvWorkspace
import com.github.vhrabar.pyprojecthub.model.UvWorkspaceDecl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.nio.file.Path
import java.nio.file.attribute.FileTime

class ScanCacheTest {
    private val cache = ScanCache()
    private val roots = listOf(Path.of("/w"))
    private val options = ScanOptions()

    private val app = PyProject(Path.of("/w/app"), name = "app")
    private val stamp = Stamp(FileTime.fromMillis(1_000), setOf("uv.lock"))

    private fun result(
        vararg projects: PyProject,
        cancelled: Boolean = false,
    ) = ScanResult(projects.map(::StandaloneProject), roots, cancelled = cancelled)

    @Test
    fun aStoredProjectIsReturnedForTheSameStamp() {
        cache.storeProject(app.dir, stamp, app)
        assertSame(app, cache.project(app.dir, stamp))
    }

    @Test
    fun aChangedModificationTimeIsAMiss() {
        cache.storeProject(app.dir, stamp, app)
        assertNull(cache.project(app.dir, stamp.copy(modified = FileTime.fromMillis(2_000))))
    }

    @Test
    fun aChangedMarkerIsAMiss() {
        cache.storeProject(app.dir, stamp, app)
        // A .venv created later changes hasVenv without touching pyproject.toml
        assertNull(cache.project(app.dir, stamp.copy(markers = setOf("uv.lock", ".venv"))))
    }

    @Test
    fun anUnknownFolderIsAMiss() = assertNull(cache.project(Path.of("/w/other"), stamp))

    @Test
    fun folderPathsAreNormalized() {
        cache.storeProject(Path.of("/w/x/../app"), stamp, app)
        assertSame(app, cache.project(app.dir, stamp))
    }

    @Test
    fun theLastResultIsReturnedForTheSameRootsAndOptions() {
        val result = result(app)
        cache.storeResult(roots, options, result)
        assertSame(result, cache.lastResult(listOf(Path.of("/w/.")), options))
    }

    @Test
    fun changedScanSettingsMissTheLastResult() {
        cache.storeResult(roots, options, result(app))
        assertNull(cache.lastResult(roots, options.copy(maxDepth = options.maxDepth + 1)))
        assertNull(cache.lastResult(roots, options.copy(skipHidden = !options.skipHidden)))
        assertNull(cache.lastResult(listOf(Path.of("/w"), Path.of("/v")), options))
    }

    @Test
    fun aCancelledResultIsNotStored() {
        val complete = result(app)
        cache.storeResult(roots, options, complete)
        cache.storeResult(roots, options, result(cancelled = true))
        assertSame(complete, cache.lastResult(roots, options))
    }

    @Test
    fun storingAResultForgetsProjectsItNoLongerContains() {
        val gone = PyProject(Path.of("/w/gone"))
        cache.storeProject(app.dir, stamp, app)
        cache.storeProject(gone.dir, stamp, gone)

        cache.storeResult(roots, options, result(app))

        assertSame(app, cache.project(app.dir, stamp))
        assertNull(cache.project(gone.dir, stamp))
    }

    @Test
    fun workspaceRootsAndMembersAreKept() {
        val root = PyProject(Path.of("/w/mono"), uvWorkspace = UvWorkspaceDecl(listOf("packages/*"), emptyList()))
        val member = PyProject(Path.of("/w/mono/packages/core"))
        cache.storeProject(root.dir, stamp, root)
        cache.storeProject(member.dir, stamp, member)

        cache.storeResult(roots, options, ScanResult(listOf(UvWorkspace(root, listOf(member))), roots))

        assertEquals(root, cache.project(root.dir, stamp))
        assertEquals(member, cache.project(member.dir, stamp))
    }

    @Test
    fun clearForgetsEverything() {
        cache.storeProject(app.dir, stamp, app)
        cache.storeResult(roots, options, result(app))

        cache.clear()

        assertNull(cache.project(app.dir, stamp))
        assertNull(cache.lastResult(roots, options))
    }
}
