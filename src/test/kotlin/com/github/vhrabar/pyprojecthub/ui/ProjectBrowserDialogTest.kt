package com.github.vhrabar.pyprojecthub.ui

import com.github.vhrabar.pyprojecthub.discovery.ScanCache
import com.github.vhrabar.pyprojecthub.filter.BrowserNode
import com.github.vhrabar.pyprojecthub.settings.PyProjectHubSettings
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.testFramework.PlatformTestUtil
import com.intellij.testFramework.fixtures.BasePlatformTestCase
import com.intellij.ui.ColoredTreeCellRenderer
import com.intellij.ui.SearchTextField
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.ui.tree.TreeUtil
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import javax.swing.tree.DefaultMutableTreeNode

/** Drives the real dialog (not shown) against a temp folder tree inside the headless test IDE. */
class ProjectBrowserDialogTest : BasePlatformTestCase() {
    private lateinit var workDir: Path
    private lateinit var savedState: PyProjectHubSettings.State
    private lateinit var dialog: ProjectBrowserDialog

    override fun setUp() {
        super.setUp()
        workDir = Files.createTempDirectory("pyprojecthub-ui")
        write("mono", "[project]\nname = \"mono\"\n[tool.uv.workspace]\nmembers = [\"packages/*\"]\n")
        write("mono/packages/core", "[project]\nname = \"core\"\nversion = \"0.3.1\"\nrequires-python = \">=3.12\"\n")
        write("mono/packages/cli", "[project]\nname = \"cli\"\ndependencies = [\"typer\"]\n")
        write("scraper", "[tool.poetry]\nname = \"scraper\"\n[build-system]\nbuild-backend = \"poetry.core.masonry.api\"\n")

        val settings = PyProjectHubSettings.getInstance()
        savedState = settings.state
        settings.loadState(PyProjectHubSettings.State().apply { roots = mutableListOf(workDir.toString()) })
        ScanCache.getInstance().clear()
        dialog = ProjectBrowserDialog(null)
    }

    override fun tearDown() {
        try {
            dialog.close(DialogWrapper.CANCEL_EXIT_CODE)
            PyProjectHubSettings.getInstance().loadState(savedState)
            ScanCache.getInstance().clear()
            workDir.toFile().deleteRecursively()
        } finally {
            super.tearDown()
        }
    }

    private fun write(
        relative: String,
        toml: String,
    ) {
        val dir = workDir.resolve(relative)
        Files.createDirectories(dir)
        Files.writeString(dir.resolve("pyproject.toml"), toml)
    }

    private val tree: Tree get() = dialog.treeForTests

    private val search: SearchTextField get() = dialog.searchForTests

    private fun awaitScan() {
        dialog.awaitScanForTests()
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
    }

    private fun shownRows(of: Tree = tree): List<String> =
        TreeUtil
            .treeNodeTraverser(of.model.root as DefaultMutableTreeNode)
            .filter(DefaultMutableTreeNode::class.java)
            .mapNotNull { node ->
                when (val value = node.userObject) {
                    is BrowserNode.Workspace -> value.project.displayName
                    is BrowserNode.Project -> (if (value.workspace != null) "  " else "") + value.project.displayName
                    else -> null
                }
            }.toList()

    private fun nodeNamed(
        name: String,
        of: Tree = tree,
    ): DefaultMutableTreeNode =
        TreeUtil
            .treeNodeTraverser(of.model.root as DefaultMutableTreeNode)
            .filter(DefaultMutableTreeNode::class.java)
            .first { (it.userObject as? BrowserNode)?.project?.displayName == name }

    private fun select(
        name: String,
        of: Tree = tree,
    ) {
        TreeUtil.selectNode(of, nodeNamed(name, of))
    }

    /** The text the tree's renderer draws for the row of [name]. */
    private fun renderedRow(
        name: String,
        of: Tree,
    ): String {
        val node = nodeNamed(name, of)
        val row = of.getRowForPath(TreeUtil.getPathFromRoot(node))
        val renderer = of.cellRenderer.getTreeCellRendererComponent(of, node, false, true, true, row, false)
        return (renderer as ColoredTreeCellRenderer).getCharSequence(false).toString()
    }

    fun testScanFillsTheTreeWithWorkspacesAndProjects() {
        awaitScan()

        assertEquals(listOf("mono", "  cli", "  core", "scraper"), shownRows())
    }

    fun testSelectingAMemberOffersOpenWorkspaceAndOpenMemberAlone() {
        awaitScan()

        select("core")
        assertEquals("Open Workspace", dialog.okButtonTextForTests)
        assertTrue(dialog.isOpenMemberEnabledForTests)
        assertTrue(dialog.isOKActionEnabled)

        select("scraper")
        assertEquals("Open", dialog.okButtonTextForTests)
        assertFalse(dialog.isOpenMemberEnabledForTests)
    }

    private fun workspaceVenv(): Path {
        val bin = Files.createDirectories(workDir.resolve("mono/.venv/bin"))
        Files.writeString(workDir.resolve("mono/.venv/pyvenv.cfg"), "")
        return Files.writeString(bin.resolve("python"), "")
    }

    fun testOpenMemberAloneHandsOverTheWorkspaceInterpreter() {
        val python = workspaceVenv()
        awaitScan()

        select("core")
        assertEquals(python, dialog.memberAloneInterpreterForTests)

        select("scraper")
        assertNull(dialog.memberAloneInterpreterForTests)
    }

    fun testWorkspaceInterpreterCanBeTurnedOff() {
        workspaceVenv()
        PyProjectHubSettings.getInstance().state.useWorkspaceInterpreter = false
        awaitScan()

        select("core")
        assertNull(dialog.memberAloneInterpreterForTests)
    }

    fun testPythonFilterOffersDeclaredVersionsAfterScan() {
        awaitScan()

        // Only member core declares requires-python (>=3.12)
        assertEquals(listOf(null, "3.12"), dialog.pythonVersionsForTests)
    }

    fun testFirstUseOffersExistingCommonFoldersAndAddingOneScansIt() {
        val home = workDir.resolve("home")
        write("home/src/tool", "[project]\nname = \"tool\"\n")
        Files.createDirectories(home.resolve("code"))
        val savedHome = System.getProperty("user.home")
        System.setProperty("user.home", home.toString())
        val settings = PyProjectHubSettings.getInstance()
        settings.loadState(PyProjectHubSettings.State())
        val firstUse = ProjectBrowserDialog(null)
        try {
            assertEquals(listOf(home.resolve("src"), home.resolve("code")), firstUse.offeredRootsForTests)

            firstUse.addOfferedRootForTests(home.resolve("src"))
            firstUse.awaitScanForTests()
            PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()

            assertEquals(listOf(home.resolve("src").toString()), settings.state.roots)
            assertEquals(listOf("tool"), shownRows(firstUse.treeForTests))
        } finally {
            System.setProperty("user.home", savedHome)
            firstUse.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }

    /** Opens a second browser, as reopening it would, and closes it after [block]. */
    private fun reopen(block: (ProjectBrowserDialog) -> Unit) {
        val again = ProjectBrowserDialog(null)
        try {
            block(again)
        } finally {
            again.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }

    private fun awaitScan(of: ProjectBrowserDialog) {
        of.awaitScanForTests()
        PlatformTestUtil.dispatchAllInvocationEventsInIdeEventQueue()
    }

    fun testReopeningShowsTheLastScanBeforeTheRescanFinishes() {
        awaitScan()

        reopen { again ->
            // No events were dispatched yet, so the rescan's result can't have arrived
            assertEquals(listOf("mono", "  cli", "  core", "scraper"), shownRows(again.treeForTests))
            assertTrue(again.statusForTests.endsWith("Refreshing…"))

            awaitScan(again)
            assertFalse(again.statusForTests.endsWith("Refreshing…"))
        }
    }

    fun testTheRefreshPicksUpAChangedPyproject() {
        awaitScan()
        write("scraper", "[project]\nname = \"harvester\"\n")
        val file = workDir.resolve("scraper/pyproject.toml")
        Files.setLastModifiedTime(file, FileTime.fromMillis(Files.getLastModifiedTime(file).toMillis() + 10_000))

        reopen { again ->
            assertTrue("scraper" in shownRows(again.treeForTests))

            awaitScan(again)
            assertEquals(listOf("harvester", "mono", "  cli", "  core"), shownRows(again.treeForTests))
        }
    }

    fun testChangedScanSettingsDontShowTheLastScan() {
        awaitScan()
        PyProjectHubSettings.getInstance().state.maxDepth = 0

        reopen { again ->
            assertEquals(emptyList<String>(), shownRows(again.treeForTests))
            assertEquals("Scanning…", again.statusForTests)
        }
    }

    // region Already-open projects

    /** Opens a browser that sees the projects in [openDirs] (relative to the work folder) as open in the IDE. */
    private fun withOpen(
        vararg openDirs: String,
        block: (ProjectBrowserDialog) -> Unit,
    ) {
        val browser = ProjectBrowserDialog(null, openDirs.mapTo(mutableSetOf()) { workDir.resolve(it) })
        try {
            awaitScan(browser)
            block(browser)
        } finally {
            browser.close(DialogWrapper.CANCEL_EXIT_CODE)
        }
    }

    fun testAnOpenStandaloneProjectIsMarkedAndFocused() {
        withOpen("scraper") { browser ->
            assertTrue(renderedRow("scraper", browser.treeForTests).contains("open"))
            assertFalse(renderedRow("mono", browser.treeForTests).contains("open"))

            select("scraper", browser.treeForTests)
            assertEquals("Focus", browser.okButtonTextForTests)
        }
    }

    fun testAnOpenWorkspaceIsFocusedFromItsMembers() {
        withOpen("mono") { browser ->
            assertTrue(renderedRow("mono", browser.treeForTests).contains("open"))
            assertFalse(renderedRow("core", browser.treeForTests).contains("open"))

            select("core", browser.treeForTests)
            // OK opens the workspace root, which is open; the member alone isn't
            assertEquals("Focus", browser.okButtonTextForTests)
            assertEquals("Open Member Alone", browser.openMemberTextForTests)
        }
    }

    fun testAMemberOpenOnItsOwnIsFocusedByOpenMemberAlone() {
        withOpen("mono/packages/core") { browser ->
            assertTrue(renderedRow("core", browser.treeForTests).contains("open"))

            select("core", browser.treeForTests)
            assertEquals("Open Workspace", browser.okButtonTextForTests)
            assertEquals("Focus Member", browser.openMemberTextForTests)
        }
    }

    fun testNothingIsMarkedWhenNoScannedProjectIsOpen() {
        withOpen("elsewhere") { browser ->
            assertTrue(listOf("mono", "core", "cli", "scraper").none { renderedRow(it, browser.treeForTests).contains("open") })

            select("scraper", browser.treeForTests)
            assertEquals("Open", browser.okButtonTextForTests)
        }
    }

    fun testOpenProjectDirsIncludesTheProjectsOpenInTheIde() {
        val basePath = requireNotNull(project.basePath)

        assertTrue(Path.of(basePath).toAbsolutePath().normalize() in ProjectOpener.openProjectDirs())
    }

    // endregion

    fun testSearchFiltersTheTree() {
        awaitScan()

        search.text = "typer"
        // The search is debounced on the Swing thread
        PlatformTestUtil.waitWithEventsDispatching("search did not apply", { shownRows() == listOf("mono", "  cli") }, 5)

        search.text = ""
        PlatformTestUtil.waitWithEventsDispatching("search was not cleared", { shownRows().size == 4 }, 5)
    }
}
