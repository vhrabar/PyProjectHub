package com.github.vhrabar.pyprojecthub.ui

import com.github.vhrabar.pyprojecthub.PyProjectHubBundle
import com.github.vhrabar.pyprojecthub.discovery.ProjectScanner
import com.github.vhrabar.pyprojecthub.discovery.ScanCache
import com.github.vhrabar.pyprojecthub.filter.BrowserNode
import com.github.vhrabar.pyprojecthub.filter.FilterCriteria
import com.github.vhrabar.pyprojecthub.filter.ProjectFilter
import com.github.vhrabar.pyprojecthub.filter.SortOrder
import com.github.vhrabar.pyprojecthub.model.PythonTool
import com.github.vhrabar.pyprojecthub.model.ScanResult
import com.github.vhrabar.pyprojecthub.python.WorkspaceInterpreter
import com.github.vhrabar.pyprojecthub.settings.PyProjectHubConfigurable
import com.github.vhrabar.pyprojecthub.settings.PyProjectHubSettings
import com.intellij.ide.actions.RevealFileAction
import com.intellij.openapi.actionSystem.ActionPlaces
import com.intellij.openapi.actionSystem.ActionUpdateThread
import com.intellij.openapi.actionSystem.AnActionEvent
import com.intellij.openapi.actionSystem.DefaultActionGroup
import com.intellij.openapi.actionSystem.Separator
import com.intellij.openapi.application.ApplicationManager
import com.intellij.openapi.application.ModalityState
import com.intellij.openapi.diagnostic.thisLogger
import com.intellij.openapi.ide.CopyPasteManager
import com.intellij.openapi.options.ShowSettingsUtil
import com.intellij.openapi.project.DumbAwareAction
import com.intellij.openapi.project.Project
import com.intellij.openapi.ui.ComboBox
import com.intellij.openapi.ui.DialogWrapper
import com.intellij.openapi.ui.Messages
import com.intellij.openapi.util.io.FileUtil
import com.intellij.ui.DocumentAdapter
import com.intellij.ui.DoubleClickListener
import com.intellij.ui.OnePixelSplitter
import com.intellij.ui.PopupHandler
import com.intellij.ui.ScrollPaneFactory
import com.intellij.ui.SearchTextField
import com.intellij.ui.SimpleListCellRenderer
import com.intellij.ui.SimpleTextAttributes
import com.intellij.ui.components.JBCheckBox
import com.intellij.ui.components.JBLabel
import com.intellij.ui.dsl.builder.AlignX
import com.intellij.ui.dsl.builder.panel
import com.intellij.ui.treeStructure.Tree
import com.intellij.util.Alarm
import com.intellij.util.ui.HTMLEditorKitBuilder
import com.intellij.util.ui.JBUI
import com.intellij.util.ui.UIUtil
import com.intellij.util.ui.tree.TreeUtil
import org.jetbrains.annotations.TestOnly
import java.awt.BorderLayout
import java.awt.Dimension
import java.awt.datatransfer.StringSelection
import java.awt.event.ActionEvent
import java.awt.event.MouseEvent
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Future
import java.util.concurrent.atomic.AtomicBoolean
import javax.swing.Action
import javax.swing.DefaultComboBoxModel
import javax.swing.JComponent
import javax.swing.JEditorPane
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.event.DocumentEvent
import javax.swing.tree.DefaultMutableTreeNode
import javax.swing.tree.DefaultTreeModel
import javax.swing.tree.TreeSelectionModel

/**
 * The PyProjectHub browser: shows the last scan of the configured folders at once, rescans them in
 * the background, and lets the user search, filter and sort the projects and open one. uv workspaces
 * are shown as groups.
 */
class ProjectBrowserDialog(
    private val currentProject: Project?,
    /** Folders of the projects open in the IDE; they are marked, and opening one focuses it instead. */
    private val openProjectDirs: Set<Path> = ProjectOpener.openProjectDirs(),
) : DialogWrapper(currentProject, true) {
    private val settings = PyProjectHubSettings.getInstance()

    private val search = SearchTextField(false)
    private val toolCombo = ComboBox(arrayOf<PythonTool?>(null) + PythonTool.entries)
    private val pythonCombo = ComboBox(arrayOf<String?>(null) + ProjectFilter.pythonVersions(emptyList(), settings.criteria.python))
    private val sortCombo = ComboBox(SortOrder.entries.toTypedArray())
    private val groupCheck = JBCheckBox(PyProjectHubBundle["browser.filter.group"])

    private val treeModel = DefaultTreeModel(DefaultMutableTreeNode())
    private val tree = Tree(treeModel)
    private val details = JEditorPane()
    private val status = JBLabel()

    private val searchAlarm = Alarm(Alarm.ThreadToUse.SWING_THREAD, disposable)
    private var scanResult: ScanResult? = null
    private var scanFuture: Future<*>? = null
    private var scanCancelled = AtomicBoolean(false)
    private var restoringState = false

    /** Folders offered as links while no folders are configured. */
    private var offeredRoots: List<Path> = emptyList()

    private val openMemberAction =
        object : DialogWrapperAction(PyProjectHubBundle["browser.open.member"]) {
            override fun doAction(e: ActionEvent) = openSelected(memberAlone = true)
        }

    init {
        title = PyProjectHubBundle["browser.title"]
        setOKButtonText(PyProjectHubBundle["browser.open"])
        init()
        restoreCriteria()
        installListeners()
        updateSelectionDependentState()
        startScan()
    }

    override fun getDimensionServiceKey(): String = "PyProjectHub.ProjectBrowser"

    override fun getPreferredFocusedComponent(): JComponent = search.textEditor

    override fun createActions(): Array<Action> = arrayOf(okAction, openMemberAction, cancelAction)

    override fun createCenterPanel(): JComponent {
        search.textEditor.emptyText.text = PyProjectHubBundle["browser.search.empty"]
        toolCombo.renderer = textRenderer { it?.displayName ?: PyProjectHubBundle["browser.filter.tool.all"] }
        pythonCombo.renderer = textRenderer { it ?: PyProjectHubBundle["browser.filter.python.any"] }
        sortCombo.renderer = textRenderer { it?.let { sort -> PyProjectHubBundle["sort.${sort.name}"] }.orEmpty() }

        tree.isRootVisible = false
        tree.showsRootHandles = true
        tree.selectionModel.selectionMode = TreeSelectionModel.SINGLE_TREE_SELECTION
        tree.cellRenderer =
            ProjectTreeCellRenderer(query = { search.text }, grouped = { groupCheck.isSelected }, isOpen = openProjectDirs::contains)

        details.isEditable = false
        details.editorKit = HTMLEditorKitBuilder.simple()
        details.border = JBUI.Borders.empty(8)

        val filters =
            panel {
                row {
                    cell(search).resizableColumn().align(AlignX.FILL)
                    button(PyProjectHubBundle["browser.refresh"]) { startScan() }
                    button(PyProjectHubBundle["browser.settings"]) { openSettings() }
                }
                row {
                    label(PyProjectHubBundle["browser.filter.tool"])
                    cell(toolCombo)
                    label(PyProjectHubBundle["browser.filter.python"])
                    cell(pythonCombo)
                    label(PyProjectHubBundle["browser.filter.sort"])
                    cell(sortCombo)
                    cell(groupCheck)
                    link(PyProjectHubBundle["browser.filter.reset"]) { resetFilters() }
                }
            }

        val splitter = OnePixelSplitter(false, "PyProjectHub.ProjectBrowser.splitter", 0.5f)
        splitter.firstComponent = ScrollPaneFactory.createScrollPane(tree, true)
        splitter.secondComponent = ScrollPaneFactory.createScrollPane(details, true)

        status.foreground = UIUtil.getContextHelpForeground()
        status.border = JBUI.Borders.emptyTop(4)

        return JPanel(BorderLayout(0, JBUI.scale(6))).apply {
            add(filters, BorderLayout.NORTH)
            add(splitter, BorderLayout.CENTER)
            add(status, BorderLayout.SOUTH)
            preferredSize = JBUI.size(Dimension(960, 600))
        }
    }

    private fun installListeners() {
        search.addDocumentListener(
            object : DocumentAdapter() {
                override fun textChanged(e: DocumentEvent) {
                    searchAlarm.cancelAllRequests()
                    searchAlarm.addRequest({ rebuildTree() }, SEARCH_DELAY_MS)
                }
            },
        )
        listOf(toolCombo, pythonCombo, sortCombo).forEach { combo -> combo.addActionListener { rebuildTree() } }
        groupCheck.addActionListener { rebuildTree() }
        tree.addTreeSelectionListener { updateSelectionDependentState() }
        object : DoubleClickListener() {
            override fun onDoubleClick(event: MouseEvent): Boolean {
                if (selectedNode() == null) return false
                openSelected(memberAlone = false)
                return true
            }
        }.installOn(tree)
        contextMenu = buildContextMenu()
        PopupHandler.installPopupMenu(tree, contextMenu, ActionPlaces.POPUP)
    }

    // region Context menu

    // Assigned in installListeners, which init calls before the properties declared down here are initialized
    private lateinit var contextMenu: DefaultActionGroup

    /** Right-click actions on a row; the open actions open what the buttons would, in an explicit window. */
    private fun buildContextMenu(): DefaultActionGroup {
        fun isMember(node: BrowserNode) = node is BrowserNode.Project && node.workspace != null
        val hasCurrentProject = currentProject != null
        return DefaultActionGroup(
            RowAction(
                text = { PyProjectHubBundle[if (isMember(it)) "browser.menu.workspace.newWindow" else "browser.menu.newWindow"] },
            ) { openSelected(memberAlone = false, WindowTarget.NEW_WINDOW) },
            RowAction(
                text = { PyProjectHubBundle[if (isMember(it)) "browser.menu.workspace.thisWindow" else "browser.menu.thisWindow"] },
                visible = { hasCurrentProject },
            ) { openSelected(memberAlone = false, WindowTarget.THIS_WINDOW) },
            RowAction(
                text = { PyProjectHubBundle["browser.menu.member.newWindow"] },
                visible = ::isMember,
            ) { openSelected(memberAlone = true, WindowTarget.NEW_WINDOW) },
            RowAction(
                text = { PyProjectHubBundle["browser.menu.member.thisWindow"] },
                visible = { isMember(it) && hasCurrentProject },
            ) { openSelected(memberAlone = true, WindowTarget.THIS_WINDOW) },
            Separator.getInstance(),
            RowAction(text = { PyProjectHubBundle["browser.menu.copyPath"] }) { node ->
                CopyPasteManager.getInstance().setContents(StringSelection(node.project.dir.toString()))
            },
            RowAction(
                text = { RevealFileAction.getActionName() },
                visible = { RevealFileAction.isSupported() },
            ) { node -> RevealFileAction.openDirectory(node.project.dir) },
            RowAction(
                text = { PyProjectHubBundle["browser.menu.terminal"] },
                visible = { hasCurrentProject && TerminalOpener.isAvailable() },
            ) { node -> openInTerminal(node.project.dir) },
        )
    }

    /** Closes the browser and opens [dir] in a new tab of the current project's terminal. */
    private fun openInTerminal(dir: Path) {
        val project = currentProject ?: return
        if (!Files.isDirectory(dir)) {
            Messages.showErrorDialog(contentPanel, PyProjectHubBundle.message("browser.open.missing", dir), title)
            startScan()
            return
        }
        close(OK_EXIT_CODE)
        ApplicationManager.getApplication().invokeLater(
            { TerminalOpener.open(dir, project) },
            ModalityState.nonModal(),
            project.disposed,
        )
    }

    /** An action on the selected row, hidden while nothing is selected or [visible] says no. */
    private inner class RowAction(
        private val text: (BrowserNode) -> String,
        private val visible: (BrowserNode) -> Boolean = { true },
        private val perform: (BrowserNode) -> Unit,
    ) : DumbAwareAction() {
        override fun getActionUpdateThread() = ActionUpdateThread.EDT

        override fun update(e: AnActionEvent) {
            val node = selectedNode()
            e.presentation.isEnabledAndVisible = node != null && visible(node)
            if (node != null) e.presentation.text = text(node)
        }

        override fun actionPerformed(e: AnActionEvent) {
            selectedNode()?.let(perform)
        }
    }

    // endregion

    private fun criteria() =
        FilterCriteria(
            query = search.text,
            tool = toolCombo.item,
            python = pythonCombo.item,
            sort = sortCombo.item ?: SortOrder.NAME,
            grouped = groupCheck.isSelected,
        )

    private fun restoreCriteria() {
        restoringState = true
        val (query, tool, python, sort, grouped) = settings.criteria
        search.text = query
        toolCombo.item = tool
        pythonCombo.item = python
        sortCombo.item = sort
        groupCheck.isSelected = grouped
        restoringState = false
    }

    private fun resetFilters() {
        restoringState = true
        search.text = ""
        toolCombo.item = null
        pythonCombo.item = null
        sortCombo.item = SortOrder.NAME
        groupCheck.isSelected = true
        restoringState = false
        rebuildTree()
    }

    // region Scanning

    private fun startScan() {
        cancelScan()
        val roots = settings.scanRoots()
        if (roots.isEmpty()) {
            scanResult = null
            showNoRoots()
            return
        }
        val cancelled = AtomicBoolean(false)
        scanCancelled = cancelled
        val options = settings.scanOptions()
        val cache = ScanCache.getInstance()
        val cached = cache.lastResult(roots, options)
        if (cached != null) {
            // Shown right away; the rescan below replaces it, re-parsing only the pyproject.toml files that changed
            onScanFinished(Result.success(cached))
            status.text += "  ·  " + PyProjectHubBundle["browser.status.refreshing"]
        } else {
            status.text = PyProjectHubBundle["browser.status.scanning"]
            tree.emptyText.text = PyProjectHubBundle["browser.empty.scanning"]
        }

        scanFuture =
            ApplicationManager.getApplication().executeOnPooledThread {
                val outcome =
                    runCatching {
                        ProjectScanner(options, cache = cache)
                            .scan(roots) { cancelled.get() }
                            .also { cache.storeResult(roots, options, it) }
                    }
                // Only Swing state is touched, so any modality is fine (the dialog itself is modal)
                ApplicationManager.getApplication().invokeLater(
                    { if (!cancelled.get() && !isDisposed) onScanFinished(outcome) },
                    ModalityState.any(),
                )
            }
    }

    private fun cancelScan() {
        scanCancelled.set(true)
        scanFuture?.cancel(false)
        scanFuture = null
    }

    private fun onScanFinished(outcome: Result<ScanResult>) {
        outcome
            .onSuccess { result ->
                scanResult = result
                refreshPythonVersions(result)
                rebuildTree()
            }.onFailure { error ->
                thisLogger().warn("PyProjectHub scan failed", error)
                scanResult = null
                treeModel.setRoot(DefaultMutableTreeNode())
                status.text = PyProjectHubBundle.message("browser.status.failed", error.message ?: error.javaClass.simpleName)
            }
    }

    /** Offers the Python versions the scanned projects declare, keeping the current choice selected. */
    private fun refreshPythonVersions(result: ScanResult) {
        val selected = pythonCombo.item
        restoringState = true
        pythonCombo.model = DefaultComboBoxModel(arrayOf<String?>(null) + ProjectFilter.pythonVersions(result.entries, selected))
        pythonCombo.item = selected
        restoringState = false
    }

    // endregion

    private fun rebuildTree() {
        if (restoringState) return
        val result = scanResult ?: return
        val previous = selectedNode()?.let { selectionKey(it) }
        val nodes = ProjectFilter.apply(result.entries, criteria(), settings.state.openedAt)

        val root = DefaultMutableTreeNode()
        for (node in nodes) {
            val treeNode = DefaultMutableTreeNode(node)
            if (node is BrowserNode.Workspace) node.members.forEach { treeNode.add(DefaultMutableTreeNode(it)) }
            root.add(treeNode)
        }
        treeModel.setRoot(root)
        TreeUtil.expandAll(tree)

        tree.emptyText.clear()
        tree.emptyText.text =
            PyProjectHubBundle[if (result.projectCount == 0) "browser.empty.noProjects" else "browser.empty.noMatches"]
        if (result.projectCount == 0) {
            tree.emptyText.appendSecondaryText(PyProjectHubBundle["browser.empty.configure"], SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) {
                openSettings()
            }
        }

        val treeNodes = TreeUtil.treeNodeTraverser(root).filter(DefaultMutableTreeNode::class.java).toList()
        val toSelect =
            treeNodes.firstOrNull { previous != null && (it.userObject as? BrowserNode)?.let(::selectionKey) == previous }
                ?: treeNodes.firstOrNull { it.userObject is BrowserNode }
        if (toSelect != null) TreeUtil.selectNode(tree, toSelect) else updateSelectionDependentState()

        val shown = nodes.sumOf { if (it is BrowserNode.Workspace) it.members.size + (if (it.project.hasProjectTable) 1 else 0) else 1 }
        status.text =
            buildString {
                append(
                    PyProjectHubBundle.message(
                        "browser.status.result",
                        shown,
                        result.projectCount,
                        result.scannedRoots.size,
                        result.durationMillis,
                    ),
                )
                if (result.missingRoots.isNotEmpty()) {
                    append("  ·  ")
                    append(
                        PyProjectHubBundle.message(
                            "browser.status.missing",
                            result.missingRoots.joinToString(", ") {
                                FileUtil.getLocationRelativeToUserHome(it.toString())
                            },
                        ),
                    )
                }
            }
    }

    private fun showNoRoots() {
        treeModel.setRoot(DefaultMutableTreeNode())
        status.text = ""
        tree.emptyText.clear()
        tree.emptyText.text = PyProjectHubBundle["browser.empty.noRoots"]
        offeredRoots = PyProjectHubSettings.suggestedRoots()
        for (suggested in offeredRoots) {
            tree.emptyText.appendLine(
                PyProjectHubBundle.message("browser.empty.addDefault", FileUtil.getLocationRelativeToUserHome(suggested.toString())),
                SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES,
            ) { addRoot(suggested) }
        }
        tree.emptyText.appendLine(PyProjectHubBundle["browser.empty.configure"], SimpleTextAttributes.LINK_PLAIN_ATTRIBUTES) {
            openSettings()
        }
        updateSelectionDependentState()
    }

    private fun addRoot(root: Path) {
        settings.state.roots.add(root.toString())
        startScan()
    }

    private fun openSettings() {
        if (ShowSettingsUtil.getInstance().editConfigurable(contentPanel, PyProjectHubConfigurable())) startScan()
    }

    private fun selectedNode(): BrowserNode? = (tree.lastSelectedPathComponent as? DefaultMutableTreeNode)?.userObject as? BrowserNode

    /** Identifies a node across rebuilds: the same folder, as a member or not. */
    private fun selectionKey(node: BrowserNode): String = "${node.javaClass.simpleName}:${node.project.dir}"

    private fun updateSelectionDependentState() {
        val node = selectedNode()
        val isMember = node is BrowserNode.Project && node.workspace != null
        okAction.isEnabled = node != null
        setOKButtonText(
            PyProjectHubBundle[
                when {
                    node != null && targetOf(node, memberAlone = false) in openProjectDirs -> "browser.focus"
                    isMember || node is BrowserNode.Workspace -> "browser.open.workspace"
                    else -> "browser.open"
                },
            ],
        )
        openMemberAction.isEnabled = isMember
        openMemberAction.putValue(
            Action.NAME,
            PyProjectHubBundle[if (isMember && node.project.dir in openProjectDirs) "browser.focus.member" else "browser.open.member"],
        )
        details.text = node?.let(ProjectDetailsHtml::render).orEmpty()
        details.caretPosition = 0
    }

    override fun doOKAction() = openSelected(memberAlone = false)

    /** The folder opening [node] opens. */
    private fun targetOf(
        node: BrowserNode,
        memberAlone: Boolean,
    ): Path =
        when (node) {
            is BrowserNode.Workspace -> {
                node.workspace.project.dir
            }

            // A member opens its workspace root unless asked otherwise: uv.lock and the shared .venv live there
            is BrowserNode.Project -> {
                node.workspace
                    ?.takeUnless { memberAlone }
                    ?.project
                    ?.dir ?: node.project.dir
            }
        }

    private fun openSelected(
        memberAlone: Boolean,
        windowTarget: WindowTarget = WindowTarget.ASK,
    ) {
        val node = selectedNode() ?: return
        val target = targetOf(node, memberAlone)
        if (!Files.isDirectory(target)) {
            Messages.showErrorDialog(contentPanel, PyProjectHubBundle.message("browser.open.missing", target), title)
            startScan()
            return
        }
        val workspaceInterpreter = workspaceInterpreterFor(node, memberAlone)
        settings.recordOpened(target)
        close(OK_EXIT_CODE)
        ProjectOpener.open(target, currentProject, windowTarget, workspaceInterpreter)
    }

    /** A member opened alone doesn't see the workspace root's .venv, so it is handed over explicitly unless turned off. */
    private fun workspaceInterpreterFor(
        node: BrowserNode,
        memberAlone: Boolean,
    ): Path? {
        if (!memberAlone || !settings.state.useWorkspaceInterpreter) return null
        val (project, workspace) = node as? BrowserNode.Project ?: return null
        val root = workspace ?: return null
        return WorkspaceInterpreter.locate(project.dir, root.project.dir)
    }

    /** The interpreter Open Member Alone would hand to the opened project for the current selection. */
    @get:TestOnly
    internal val memberAloneInterpreterForTests: Path? get() = selectedNode()?.let { workspaceInterpreterFor(it, memberAlone = true) }

    @TestOnly
    internal fun awaitScanForTests() {
        scanFuture?.get()
    }

    @get:TestOnly
    internal val okButtonTextForTests: String? get() = okAction.getValue(Action.NAME) as? String

    @get:TestOnly
    internal val isOpenMemberEnabledForTests: Boolean get() = openMemberAction.isEnabled

    @get:TestOnly
    internal val openMemberTextForTests: String? get() = openMemberAction.getValue(Action.NAME) as? String

    @get:TestOnly
    internal val treeForTests: Tree get() = tree

    @get:TestOnly
    internal val searchForTests: SearchTextField get() = search

    @get:TestOnly
    internal val contextMenuForTests: DefaultActionGroup get() = contextMenu

    @get:TestOnly
    internal val statusForTests: String get() = status.text

    @get:TestOnly
    internal val offeredRootsForTests: List<Path> get() = offeredRoots

    /** Does what clicking an offered folder's link does. */
    @TestOnly
    internal fun addOfferedRootForTests(root: Path) = addRoot(root)

    @get:TestOnly
    internal val pythonVersionsForTests: List<String?> get() = (0 until pythonCombo.itemCount).map(pythonCombo::getItemAt)

    override fun dispose() {
        cancelScan()
        if (scanResult != null || settings.scanRoots().isEmpty()) settings.criteria = criteria()
        super.dispose()
    }

    private companion object {
        const val SEARCH_DELAY_MS = 150

        // SimpleListCellRenderer.create(String, Function) is scheduled for removal in 2026.2+
        fun <T> textRenderer(text: (T?) -> String): SimpleListCellRenderer<T> =
            object : SimpleListCellRenderer<T>() {
                override fun customize(
                    list: JList<out T>,
                    value: T?,
                    index: Int,
                    selected: Boolean,
                    hasFocus: Boolean,
                ) {
                    this.text = text(value)
                }
            }
    }
}
