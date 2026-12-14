package com.github.vhrabar.pyprojecthub.discovery

import com.github.vhrabar.pyprojecthub.model.ProjectEntry
import com.github.vhrabar.pyprojecthub.model.PyProject
import com.github.vhrabar.pyprojecthub.model.ScanResult
import com.github.vhrabar.pyprojecthub.model.UvWorkspace
import com.intellij.openapi.components.Service
import com.intellij.openapi.components.service
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.util.concurrent.ConcurrentHashMap

/**
 * Remembers scan results for the IDE session, so the browser can show the last result at once and a
 * rescan only re-parses the `pyproject.toml` files that changed. Kept in memory only; thread-safe.
 */
@Service(Service.Level.APP)
class ScanCache {
    /** What a cached project was parsed from; a project is reused only while all of it is unchanged. */
    data class Stamp(
        val modified: FileTime,
        val markers: Set<String>,
    )

    private data class CachedProject(
        val stamp: Stamp,
        val project: PyProject,
    )

    private data class CachedResult(
        val roots: List<Path>,
        val options: ScanOptions,
        val result: ScanResult,
    )

    private val projects = ConcurrentHashMap<Path, CachedProject>()

    @Volatile
    private var last: CachedResult? = null

    /** The project parsed from [dir] when it last had [stamp], or null if it changed or was never parsed. */
    fun project(
        dir: Path,
        stamp: Stamp,
    ): PyProject? = projects[key(dir)]?.takeIf { it.stamp == stamp }?.project

    fun storeProject(
        dir: Path,
        stamp: Stamp,
        project: PyProject,
    ) {
        projects[key(dir)] = CachedProject(stamp, project)
    }

    /** The last complete result for exactly these [roots] and [options]; null after any settings change. */
    fun lastResult(
        roots: List<Path>,
        options: ScanOptions,
    ): ScanResult? = last?.takeIf { it.roots == keys(roots) && it.options == options }?.result

    /**
     * Remembers [result] as the latest for [roots] and [options], and forgets cached projects it no longer
     * contains so the cache stays as large as one scan. Cancelled scans are incomplete and are ignored.
     */
    fun storeResult(
        roots: List<Path>,
        options: ScanOptions,
        result: ScanResult,
    ) {
        if (result.cancelled) return
        last = CachedResult(keys(roots), options, result)
        val seen = result.entries.flatMapTo(mutableSetOf()) { entry -> projectsOf(entry).map { key(it.dir) } }
        projects.keys.retainAll(seen)
    }

    fun clear() {
        last = null
        projects.clear()
    }

    private fun projectsOf(entry: ProjectEntry): List<PyProject> =
        when (entry) {
            is UvWorkspace -> listOf(entry.project) + entry.members
            else -> listOf(entry.project)
        }

    private fun key(dir: Path): Path = dir.toAbsolutePath().normalize()

    private fun keys(roots: List<Path>): List<Path> = roots.map(::key).distinct()

    companion object {
        fun getInstance(): ScanCache = service()
    }
}
