package com.example.desktop

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ExplorerSortMode
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceReconstructionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.awt.BorderLayout
import java.awt.Component
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridLayout
import java.awt.Image
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListCellRenderer
import javax.swing.DefaultListModel
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JComboBox
import javax.swing.JFileChooser
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JPanel
import javax.swing.JScrollPane
import javax.swing.JSplitPane
import javax.swing.JTextArea
import javax.swing.JTextField
import javax.swing.JToggleButton
import javax.swing.ListSelectionModel
import javax.swing.SwingUtilities
import javax.swing.event.DocumentEvent
import javax.swing.event.DocumentListener
import javax.swing.filechooser.FileNameExtensionFilter

class DesktopProjectWorkspacePanel(
    private val engine: SourceReconstructionEngine,
    private val desktopCacheDir: File,
    private val scope: CoroutineScope,
    private val onStatusMessage: (String) -> Unit
) : JPanel(BorderLayout(10, 10)) {

    enum class NodeCategoryFilter(val label: String) {
        ALL("All"),
        CODE("Code"),
        DECOMPILED("Decompiled"),
        ORIGINAL("Original"),
        NATIVE("Native / PE"),
        IMAGES("Images"),
        ASSETS("Assets / Meta")
    }

    private var palette: ThemePalette = DesktopTheme.Light
    private var currentBundle: SourceReconstructionEngine.AnalysisBundle? = null
    private var sourceArchiveFile: File? = null
    private var dexByDescriptor: Map<String, DexClassSummary> = emptyMap()
    private var zipTimestamps: Map<String, Long> = emptyMap()

    private var currentFolderPath: String = ""
    private var viewingObfuscatedGroup: Boolean = false
    private var visibleNodes: List<ReconstructedNode> = emptyList()
    private var selectedNode: ReconstructedNode? = null
    private var currentOutput: ReconstructionOutput? = null
    private var codeFontSize: Int = 13
    private var reconstructJob: Job? = null
    private var lastSearchOffset: Int = 0

    // Header summary
    private val titleLabel = JLabel("No project loaded")
    private val metaSummaryLabel = JLabel("Open an APK, JAR, DEX, EXE, DLL, IPA, PYC, LUA, SWF, or ASAR file to begin.")
    private val exportZipButton = JButton("Export Project ZIP…")
    private val copyShaButton = JButton("Copy SHA-256")

    // Explorer controls
    private val upFolderButton = JButton("Up")
    private val breadcrumbLabel = JLabel("Root")
    private val flatFilesToggle = JToggleButton("Flat Files", false)
    private val groupObfToggle = JToggleButton("Group Obfuscated", true)
    private val hideObfToggle = JToggleButton("Hide Obfuscated", false)
    private val categoryCombo = JComboBox(NodeCategoryFilter.entries.toTypedArray())
    private val sizeCombo = JComboBox(FileSizeFilter.entries.toTypedArray())
    private val dateCombo = JComboBox(FileDateFilter.entries.toTypedArray())
    private val sortCombo = JComboBox(ExplorerSortMode.entries.toTypedArray())
    private val treeSearchField = JTextField()
    private val nodeListModel = DefaultListModel<ReconstructedNode>()
    private val nodeList = JList(nodeListModel)
    private val treeCountLabel = JLabel("0 items")

    // Code & image inspector
    private val viewerTitleLabel = JLabel("Select a node from the tree")
    private val provenanceBadge = JLabel("")
    private val confidenceLabel = JLabel("")
    private val backendBar = JPanel(FlowLayout(FlowLayout.LEFT, 6, 4))
    private val findField = JTextField(16)
    private val findNextButton = JButton("Find Next")
    private val findCountLabel = JLabel("")
    private val wordWrapToggle = JToggleButton("Wrap", false)
    private val zoomOutButton = JButton("A-")
    private val zoomInButton = JButton("A+")
    private val copyCodeButton = JButton("Copy")
    private val saveNodeButton = JButton("Save As…")

    private val codeArea = JTextArea()
    private val lineNumberArea = JTextArea("1")
    private val codeScroll = JScrollPane(codeArea)
    private val imagePreviewLabel = JLabel("", JLabel.CENTER)
    private val imageScroll = JScrollPane(imagePreviewLabel)
    private val contentCardHolder = JPanel(BorderLayout())
    private val notesLabel = JLabel(" ")

    private val topBanner = JPanel(BorderLayout(10, 6))
    private val leftPane = JPanel(BorderLayout(8, 8))
    private val rightPane = JPanel(BorderLayout(8, 8))
    private val splitPane = JSplitPane(JSplitPane.HORIZONTAL_SPLIT, leftPane, rightPane)

    init {
        border = BorderFactory.createEmptyBorder(10, 10, 10, 10)
        buildUi()
        wireListeners()
        applyTheme(DesktopTheme.Light)
    }

    private fun buildUi() {
        // Top Project Banner
        val infoStack = JPanel()
        infoStack.layout = BoxLayout(infoStack, BoxLayout.Y_AXIS)
        infoStack.isOpaque = false
        titleLabel.font = DesktopTheme.uiFont(16, Font.BOLD)
        metaSummaryLabel.font = DesktopTheme.uiFont(12)
        infoStack.add(titleLabel)
        infoStack.add(Box.createVerticalStrut(3))
        infoStack.add(metaSummaryLabel)

        val bannerActions = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 2))
        bannerActions.isOpaque = false
        bannerActions.add(copyShaButton)
        bannerActions.add(exportZipButton)
        exportZipButton.isEnabled = false
        copyShaButton.isEnabled = false

        topBanner.add(infoStack, BorderLayout.CENTER)
        topBanner.add(bannerActions, BorderLayout.EAST)

        // Left Pane (Explorer Tree + Filters)
        val navRow = JPanel(BorderLayout(6, 4))
        navRow.isOpaque = false
        navRow.add(upFolderButton, BorderLayout.WEST)
        breadcrumbLabel.font = DesktopTheme.uiFont(12, Font.BOLD)
        navRow.add(breadcrumbLabel, BorderLayout.CENTER)
        navRow.add(treeCountLabel, BorderLayout.EAST)

        val toggleRow = JPanel(FlowLayout(FlowLayout.LEFT, 5, 2))
        toggleRow.isOpaque = false
        toggleRow.add(flatFilesToggle)
        toggleRow.add(groupObfToggle)
        toggleRow.add(hideObfToggle)

        val filterGrid = JPanel(GridLayout(2, 2, 6, 6))
        filterGrid.isOpaque = false
        filterGrid.add(categoryCombo)
        filterGrid.add(sortCombo)
        filterGrid.add(sizeCombo)
        filterGrid.add(dateCombo)

        val leftTop = JPanel()
        leftTop.layout = BoxLayout(leftTop, BoxLayout.Y_AXIS)
        leftTop.isOpaque = false
        leftTop.add(navRow)
        leftTop.add(Box.createVerticalStrut(4))
        leftTop.add(treeSearchField)
        leftTop.add(Box.createVerticalStrut(4))
        leftTop.add(toggleRow)
        leftTop.add(Box.createVerticalStrut(4))
        leftTop.add(filterGrid)

        nodeList.selectionMode = ListSelectionModel.SINGLE_SELECTION
        nodeList.fixedCellHeight = 42
        DesktopTheme.makeClickable(nodeList)

        leftPane.preferredSize = Dimension(380, 500)
        leftPane.add(leftTop, BorderLayout.NORTH)
        leftPane.add(JScrollPane(nodeList), BorderLayout.CENTER)

        // Right Pane (Inspector)
        val titleRow = JPanel(BorderLayout(8, 4))
        titleRow.isOpaque = false
        viewerTitleLabel.font = DesktopTheme.uiFont(15, Font.BOLD)
        val badges = JPanel(FlowLayout(FlowLayout.RIGHT, 6, 0))
        badges.isOpaque = false
        badges.add(confidenceLabel)
        badges.add(provenanceBadge)
        titleRow.add(viewerTitleLabel, BorderLayout.CENTER)
        titleRow.add(badges, BorderLayout.EAST)

        val editorTools = JPanel(FlowLayout(FlowLayout.LEFT, 6, 2))
        editorTools.isOpaque = false
        editorTools.add(JLabel("Find:"))
        editorTools.add(findField)
        editorTools.add(findNextButton)
        editorTools.add(findCountLabel)
        editorTools.add(wordWrapToggle)
        editorTools.add(zoomOutButton)
        editorTools.add(zoomInButton)
        editorTools.add(copyCodeButton)
        editorTools.add(saveNodeButton)

        val rightTop = JPanel()
        rightTop.layout = BoxLayout(rightTop, BoxLayout.Y_AXIS)
        rightTop.isOpaque = false
        rightTop.add(titleRow)
        rightTop.add(backendBar)
        rightTop.add(editorTools)

        codeArea.isEditable = false
        codeArea.tabSize = 4
        codeArea.font = DesktopTheme.monoFont(codeFontSize)
        lineNumberArea.isEditable = false
        lineNumberArea.font = DesktopTheme.monoFont(codeFontSize)
        lineNumberArea.border = BorderFactory.createEmptyBorder(4, 8, 4, 8)
        codeArea.border = BorderFactory.createEmptyBorder(4, 8, 4, 8)
        codeScroll.setRowHeaderView(lineNumberArea)

        contentCardHolder.add(codeScroll, BorderLayout.CENTER)
        notesLabel.font = DesktopTheme.uiFont(11)

        rightPane.add(rightTop, BorderLayout.NORTH)
        rightPane.add(contentCardHolder, BorderLayout.CENTER)
        rightPane.add(notesLabel, BorderLayout.SOUTH)

        splitPane.resizeWeight = 0.34
        splitPane.dividerLocation = 390
        splitPane.isContinuousLayout = true

        add(topBanner, BorderLayout.NORTH)
        add(splitPane, BorderLayout.CENTER)
    }

    private fun wireListeners() {
        upFolderButton.addActionListener { navigateUp() }
        flatFilesToggle.addActionListener {
            DesktopTheme.styleTogglePill(flatFilesToggle, palette)
            refreshExplorerNodes()
        }
        groupObfToggle.addActionListener {
            DesktopTheme.styleTogglePill(groupObfToggle, palette)
            refreshExplorerNodes()
        }
        hideObfToggle.addActionListener {
            DesktopTheme.styleTogglePill(hideObfToggle, palette)
            refreshExplorerNodes()
        }
        categoryCombo.addActionListener { refreshExplorerNodes() }
        sizeCombo.addActionListener { refreshExplorerNodes() }
        dateCombo.addActionListener { refreshExplorerNodes() }
        sortCombo.addActionListener { refreshExplorerNodes() }

        treeSearchField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) = refreshExplorerNodes()
            override fun removeUpdate(e: DocumentEvent?) = refreshExplorerNodes()
            override fun changedUpdate(e: DocumentEvent?) = refreshExplorerNodes()
        })

        nodeList.addListSelectionListener { e ->
            if (!e.valueIsAdjusting) {
                val node = nodeList.selectedValue ?: return@addListSelectionListener
                if (node.kind == NodeKind.FOLDER) return@addListSelectionListener
                if (node != selectedNode) {
                    inspectNode(node, requestedBackend = null)
                }
            }
        }

        nodeList.addMouseListener(object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                val node = nodeList.selectedValue ?: return
                if (node.kind == NodeKind.FOLDER && (e.clickCount == 1 || e.clickCount == 2)) {
                    openFolderNode(node)
                }
            }
        })

        wordWrapToggle.addActionListener {
            val wrap = wordWrapToggle.isSelected
            codeArea.lineWrap = wrap
            codeArea.wrapStyleWord = wrap
            DesktopTheme.styleTogglePill(wordWrapToggle, palette)
        }
        zoomOutButton.addActionListener { adjustFontSize(-1) }
        zoomInButton.addActionListener { adjustFontSize(1) }

        findNextButton.addActionListener { findNextInCode() }
        findField.addActionListener { findNextInCode() }
        findField.document.addDocumentListener(object : DocumentListener {
            override fun insertUpdate(e: DocumentEvent?) { lastSearchOffset = 0; updateFindCount() }
            override fun removeUpdate(e: DocumentEvent?) { lastSearchOffset = 0; updateFindCount() }
            override fun changedUpdate(e: DocumentEvent?) { lastSearchOffset = 0; updateFindCount() }
        })

        copyCodeButton.addActionListener {
            val text = codeArea.text.orEmpty()
            if (text.isNotEmpty()) {
                Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null)
                onStatusMessage("Copied ${text.length} characters to clipboard.")
            }
        }

        copyShaButton.addActionListener {
            val sha = currentBundle?.sha256 ?: return@addActionListener
            Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(sha), null)
            onStatusMessage("Copied SHA-256: $sha")
        }

        saveNodeButton.addActionListener { saveCurrentOutputToFile() }
        exportZipButton.addActionListener { exportFullProjectZip() }
    }

    fun loadAnalysis(bundle: SourceReconstructionEngine.AnalysisBundle, archiveFile: File) {
        currentBundle = bundle
        sourceArchiveFile = archiveFile
        dexByDescriptor = bundle.dexClasses.associateBy { it.binaryName }
        zipTimestamps = if (engine.archiveReader.isZipArchive(archiveFile)) {
            ExplorerOrganizer.readZipEntryTimestamps(archiveFile)
        } else emptyMap()

        currentFolderPath = ""
        viewingObfuscatedGroup = false
        selectedNode = null
        currentOutput = null

        titleLabel.text = "${bundle.displayName}  (${bundle.packageName} • v${bundle.versionName})"
        metaSummaryLabel.text = "${bundle.primaryLanguage} • ${bundle.primaryFramework} • " +
            "Confidence ${(bundle.confidence.overallScore * 100).toInt()}% • " +
            "${bundle.entryCount} entries • ${bundle.nativeLibCount} native libs • ${DesktopTheme.formatBytes(bundle.fileSizeBytes)}"

        exportZipButton.isEnabled = true
        copyShaButton.isEnabled = true
        refreshExplorerNodes()

        // Automatically open first interesting code or metadata node
        val firstInteresting = visibleNodes.firstOrNull { it.kind != NodeKind.FOLDER }
            ?: bundle.nodes.firstOrNull { it.kind != NodeKind.FOLDER }
        if (firstInteresting != null) {
            inspectNode(firstInteresting, null)
        } else {
            viewerTitleLabel.text = bundle.displayName
            setCodeText(bundle.metadataJson)
        }
    }

    private fun openFolderNode(folder: ReconstructedNode) {
        if (ExplorerOrganizer.isObfuscatedGroupVirtualPath(folder.virtualPath)) {
            viewingObfuscatedGroup = true
        } else {
            viewingObfuscatedGroup = false
            currentFolderPath = folder.virtualPath
        }
        refreshExplorerNodes()
    }

    private fun navigateUp() {
        if (viewingObfuscatedGroup) {
            viewingObfuscatedGroup = false
            refreshExplorerNodes()
            return
        }
        if (currentFolderPath.isBlank()) return
        currentFolderPath = currentFolderPath.substringBeforeLast('/', "")
        refreshExplorerNodes()
    }

    private fun refreshExplorerNodes() {
        val bundle = currentBundle ?: return
        val catFilter = (categoryCombo.selectedItem as? NodeCategoryFilter) ?: NodeCategoryFilter.ALL
        val sizeFilter = (sizeCombo.selectedItem as? FileSizeFilter) ?: FileSizeFilter.ANY
        val dateFilter = (dateCombo.selectedItem as? FileDateFilter) ?: FileDateFilter.ANY
        val sortMode = (sortCombo.selectedItem as? ExplorerSortMode) ?: ExplorerSortMode.NAME_ASC
        val query = treeSearchField.text.trim()
        val flat = flatFilesToggle.isSelected || query.isNotEmpty() || catFilter != NodeCategoryFilter.ALL

        val rawScope = if (flat) {
            bundle.nodes.filter { it.kind != NodeKind.FOLDER }
        } else {
            bundle.nodes.filter { it.parentPath == currentFolderPath }
        }

        val catScoped = rawScope.filter { node ->
            if (node.kind == NodeKind.FOLDER) return@filter true
            when (catFilter) {
                NodeCategoryFilter.ALL -> true
                NodeCategoryFilter.CODE -> ExplorerOrganizer.isCodeNode(node)
                NodeCategoryFilter.DECOMPILED -> node.provenance == com.example.core.engine.SourceProvenance.DECOMPILED_REPRESENTATION
                NodeCategoryFilter.ORIGINAL -> node.provenance == com.example.core.engine.SourceProvenance.ORIGINAL_SOURCE
                NodeCategoryFilter.NATIVE -> node.kind in setOf(
                    NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER,
                    NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE, NodeKind.DOTNET_ASSEMBLY, NodeKind.IOS_BINARY
                )
                NodeCategoryFilter.IMAGES -> ExplorerOrganizer.isImageNode(node)
                NodeCategoryFilter.ASSETS -> node.kind in setOf(
                    NodeKind.ASSET, NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.RESOURCE_TABLE, NodeKind.PLIST
                )
            }
        }

        val organized = ExplorerOrganizer.organizeNodes(
            nodes = catScoped,
            projectId = bundle.projectId,
            currentFolderPath = currentFolderPath,
            sortMode = sortMode,
            sizeFilter = sizeFilter,
            dateFilter = dateFilter,
            inlineQuery = query,
            groupObfuscated = groupObfToggle.isSelected,
            hideObfuscated = hideObfToggle.isSelected,
            viewingObfuscatedGroup = viewingObfuscatedGroup,
            flatFilesMode = flat,
            entryTimestampsMs = zipTimestamps
        )

        visibleNodes = organized.visibleNodes
        nodeListModel.clear()
        visibleNodes.forEach { nodeListModel.addElement(it) }
        upFolderButton.isEnabled = currentFolderPath.isNotBlank() || viewingObfuscatedGroup
        breadcrumbLabel.text = when {
            flat && query.isNotEmpty() -> "Search results"
            flat -> "Flat files (${catFilter.label})"
            viewingObfuscatedGroup -> "${currentFolderPath.ifBlank { "Root" }} / Obfuscated Packages"
            currentFolderPath.isBlank() -> "Root"
            else -> currentFolderPath
        }
        treeCountLabel.text = "${visibleNodes.size} items"
    }

    private fun inspectNode(node: ReconstructedNode, requestedBackend: BackendType?) {
        val bundle = currentBundle ?: return
        val archive = sourceArchiveFile ?: return
        selectedNode = node
        viewerTitleLabel.text = node.virtualPath
        notesLabel.text = "Reconstructing ${node.displayName}…"

        reconstructJob?.cancel()
        reconstructJob = scope.launch(Dispatchers.IO) {
            // Check image node when using default RAW_INFO/asset preview
            if (requestedBackend == null && ExplorerOrganizer.isImageNode(node)) {
                val imgFile = resolveImageFile(archive, bundle.projectId, node)
                if (imgFile != null) {
                    val buffered = runCatching { ImageIO.read(imgFile) }.getOrNull()
                    if (buffered != null) {
                        SwingUtilities.invokeLater {
                            showImagePreview(node, buffered, imgFile)
                        }
                        return@launch
                    }
                }
            }

            val dexSummary = dexByDescriptor[node.virtualPath.substringAfter('/').removeSuffix(".java").removeSuffix(".kt").replace('/', '.')]
                ?: bundle.dexClasses.firstOrNull { node.displayName.startsWith(it.simpleName) }
            val tempDexDir = File(archive.parentFile ?: desktopCacheDir, "dex_cache").apply { mkdirs() }
            val output = engine.backendManager.reconstructNode(
                workspaceArchive = archive,
                tempDexDir = tempDexDir,
                node = node,
                classSummary = dexSummary,
                requestedBackend = requestedBackend,
                projectMetaJson = bundle.metadataJson
            )
            SwingUtilities.invokeLater {
                renderOutput(node, output)
            }
        }
    }

    private fun resolveImageFile(archive: File, projectId: String, node: ReconstructedNode): File? {
        val raw = node.rawArchivePath
        if (raw != null && engine.archiveReader.isZipArchive(archive)) {
            return ExplorerOrganizer.extractArchiveEntryToCache(
                cacheDir = desktopCacheDir,
                projectId = projectId,
                archiveFile = archive,
                rawArchivePath = raw,
                displayName = node.displayName
            )
        }
        return if (!engine.archiveReader.isZipArchive(archive) && archive.exists()) archive else null
    }

    private fun showImagePreview(node: ReconstructedNode, img: java.awt.image.BufferedImage, file: File) {
        val maxW = (contentCardHolder.width - 40).coerceIn(320, 900)
        val maxH = (contentCardHolder.height - 40).coerceIn(240, 680)
        val scale = minOf(maxW.toDouble() / img.width.coerceAtLeast(1), maxH.toDouble() / img.height.coerceAtLeast(1), 1.0)
        val scaled = if (scale < 1.0) {
            img.getScaledInstance((img.width * scale).toInt().coerceAtLeast(1), (img.height * scale).toInt().coerceAtLeast(1), Image.SCALE_SMOOTH)
        } else img

        imagePreviewLabel.icon = ImageIcon(scaled)
        imagePreviewLabel.text = ""
        contentCardHolder.removeAll()
        contentCardHolder.add(imageScroll, BorderLayout.CENTER)
        contentCardHolder.revalidate()
        contentCardHolder.repaint()

        val (bg, fg) = DesktopTheme.provenanceColors(node.provenance, palette)
        DesktopTheme.stylePillLabel(provenanceBadge, bg, fg)
        provenanceBadge.text = node.provenance.shortLabel
        confidenceLabel.text = "Image ${img.width}×${img.height} px"
        notesLabel.text = "Rendered image asset (${DesktopTheme.formatBytes(file.length())}). Switch backend to Inspector / Hex to view raw bytes."
        rebuildBackendButtons(node, listOf(BackendType.RAW_INFO), BackendType.RAW_INFO, showingImage = true)
    }

    private fun renderOutput(node: ReconstructedNode, output: ReconstructionOutput) {
        currentOutput = output
        contentCardHolder.removeAll()
        contentCardHolder.add(codeScroll, BorderLayout.CENTER)
        contentCardHolder.revalidate()
        contentCardHolder.repaint()

        val (bg, fg) = DesktopTheme.provenanceColors(output.provenance, palette)
        DesktopTheme.stylePillLabel(provenanceBadge, bg, fg)
        provenanceBadge.text = output.provenance.shortLabel
        confidenceLabel.text = "${(output.confidence * 100).toInt()}% confidence • ${output.durationMs} ms"

        val backends = output.availableBackends.ifEmpty { listOf(output.backend, BackendType.RAW_INFO).distinct() }
        rebuildBackendButtons(node, backends, output.backend, showingImage = false)
        setCodeText(output.content)

        val note = buildString {
            append(output.metadataNotes.joinToString(" | ").ifBlank { output.provenance.description })
            if (output.isTruncated && !output.truncationNote.isNullOrBlank()) {
                append(" • ").append(output.truncationNote)
            }
        }
        notesLabel.text = note
    }

    private fun rebuildBackendButtons(
        node: ReconstructedNode,
        backends: List<BackendType>,
        active: BackendType,
        showingImage: Boolean
    ) {
        backendBar.removeAll()
        for (b in backends) {
            val btn = JButton(b.displayName)
            DesktopTheme.styleSecondaryButton(btn, palette, selected = !showingImage && b == active)
            btn.addActionListener { inspectNode(node, b) }
            backendBar.add(btn)
        }
        if (ExplorerOrganizer.isImageNode(node)) {
            val imgBtn = JButton("Image View")
            DesktopTheme.styleSecondaryButton(imgBtn, palette, selected = showingImage)
            imgBtn.addActionListener { inspectNode(node, null) }
            backendBar.add(imgBtn)
        }
        backendBar.revalidate()
        backendBar.repaint()
    }

    private fun setCodeText(text: String) {
        codeArea.text = text
        codeArea.caretPosition = 0
        val lineCount = maxOf(1, text.count { it == '\n' } + 1)
        val nums = StringBuilder(lineCount * 6)
        for (i in 1..lineCount) {
            nums.append(i).append('\n')
        }
        lineNumberArea.text = nums.toString()
        lastSearchOffset = 0
        updateFindCount()
    }

    private fun adjustFontSize(delta: Int) {
        codeFontSize = (codeFontSize + delta).coerceIn(9, 26)
        val f = DesktopTheme.monoFont(codeFontSize)
        codeArea.font = f
        lineNumberArea.font = f
    }

    private fun updateFindCount() {
        val q = findField.text
        if (q.isNullOrEmpty()) {
            findCountLabel.text = ""
            return
        }
        val content = codeArea.text.orEmpty()
        var count = 0
        var idx = content.indexOf(q, ignoreCase = true)
        while (idx >= 0) {
            count++
            idx = content.indexOf(q, idx + q.length, ignoreCase = true)
        }
        findCountLabel.text = "$count matches"
    }

    private fun findNextInCode() {
        val q = findField.text
        val content = codeArea.text.orEmpty()
        if (q.isNullOrEmpty() || content.isEmpty()) return
        var idx = content.indexOf(q, startIndex = lastSearchOffset.coerceIn(0, content.length), ignoreCase = true)
        if (idx < 0 && lastSearchOffset > 0) {
            idx = content.indexOf(q, startIndex = 0, ignoreCase = true)
        }
        if (idx >= 0) {
            codeArea.requestFocusInWindow()
            codeArea.select(idx, idx + q.length)
            lastSearchOffset = idx + q.length
        }
    }

    private fun saveCurrentOutputToFile() {
        val node = selectedNode ?: return
        val chooser = JFileChooser().apply {
            selectedFile = File(node.displayName)
            dialogTitle = "Save Reconstructed File"
        }
        if (chooser.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            val out = chooser.selectedFile ?: return
            runCatching {
                out.writeText(codeArea.text.orEmpty(), Charsets.UTF_8)
                onStatusMessage("Saved ${out.name} (${DesktopTheme.formatBytes(out.length())})")
            }.onFailure {
                onStatusMessage("Failed to save ${out.name}: ${it.message}")
            }
        }
    }

    private fun exportFullProjectZip() {
        val bundle = currentBundle ?: return
        val archive = sourceArchiveFile ?: return
        val defaultName = "${bundle.displayName.substringBeforeLast('.')}_reconstructed.zip"
        val chooser = JFileChooser().apply {
            selectedFile = File(defaultName)
            fileFilter = FileNameExtensionFilter("ZIP Archive (*.zip)", "zip")
            dialogTitle = "Export Reconstructed Project Archive"
        }
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return
        val outFile = chooser.selectedFile ?: return

        exportZipButton.isEnabled = false
        onStatusMessage("Exporting reconstructed project to ${outFile.name}…")

        scope.launch(Dispatchers.IO) {
            val tempDexDir = File(archive.parentFile ?: desktopCacheDir, "dex_cache").apply { mkdirs() }
            val result = runCatching {
                outFile.outputStream().use { fos ->
                    engine.exporter.exportProjectZip(
                        sourceFile = archive,
                        projectName = bundle.displayName,
                        nodes = bundle.nodes,
                        metadataJson = bundle.metadataJson,
                        outputStream = fos,
                        renderNodeContent = { n ->
                            engine.backendManager.reconstructNode(
                                workspaceArchive = archive,
                                tempDexDir = tempDexDir,
                                node = n,
                                classSummary = dexByDescriptor[n.virtualPath.substringAfter('/').removeSuffix(".java").replace('/', '.')],
                                requestedBackend = null,
                                projectMetaJson = bundle.metadataJson
                            )
                        },
                        onProgress = { cur, tot, name ->
                            if (cur == 1 || cur % 15 == 0 || cur == tot) {
                                SwingUtilities.invokeLater {
                                    onStatusMessage("Exporting ($cur/$tot): $name")
                                }
                            }
                        }
                    )
                }
            }
            SwingUtilities.invokeLater {
                exportZipButton.isEnabled = true
                result.onSuccess { summary ->
                    onStatusMessage("Exported ${summary.exportedFiles} files (${DesktopTheme.formatBytes(summary.approxBytesWritten)}) -> ${outFile.name}")
                }.onFailure { err ->
                    onStatusMessage("Export failed: ${err.message}")
                }
            }
        }
    }

    fun applyTheme(newPalette: ThemePalette) {
        palette = newPalette
        background = palette.windowBg
        DesktopTheme.applyBorderAndBg(topBanner, palette.surfaceBg, DesktopTheme.cardBorder(palette, 12))
        DesktopTheme.applyBorderAndBg(leftPane, palette.sidebarBg, DesktopTheme.cardBorder(palette, 10))
        DesktopTheme.applyBorderAndBg(rightPane, palette.surfaceBg, DesktopTheme.cardBorder(palette, 10))
        backendBar.isOpaque = false
        contentCardHolder.background = palette.codeBg
        imageScroll.viewport.background = palette.codeBg

        titleLabel.foreground = palette.textPrimary
        metaSummaryLabel.foreground = palette.textSecondary
        viewerTitleLabel.foreground = palette.textPrimary
        confidenceLabel.foreground = palette.textMuted
        breadcrumbLabel.foreground = palette.textPrimary
        treeCountLabel.foreground = palette.textMuted
        findCountLabel.foreground = palette.textMuted
        notesLabel.foreground = palette.textSecondary

        treeSearchField.background = palette.surfaceBg
        treeSearchField.foreground = palette.textPrimary
        treeSearchField.caretColor = palette.textPrimary
        treeSearchField.border = DesktopTheme.cardBorder(palette, 5)

        findField.background = palette.surfaceBg
        findField.foreground = palette.textPrimary
        findField.caretColor = palette.textPrimary
        findField.border = DesktopTheme.cardBorder(palette, 5)

        codeArea.background = palette.codeBg
        codeArea.foreground = palette.textPrimary
        codeArea.caretColor = palette.accent
        codeArea.selectionColor = palette.selectionBg
        codeArea.selectedTextColor = palette.textPrimary

        lineNumberArea.background = palette.gutterBg
        lineNumberArea.foreground = palette.textMuted

        nodeList.background = palette.sidebarBg
        nodeList.foreground = palette.textPrimary
        nodeList.selectionBackground = palette.selectionBg
        nodeList.selectionForeground = palette.textPrimary
        nodeList.cellRenderer = object : DefaultListCellRenderer() {
            override fun getListCellRendererComponent(
                list: JList<*>,
                value: Any?,
                index: Int,
                isSelected: Boolean,
                cellHasFocus: Boolean
            ): Component {
                val panel = JPanel(BorderLayout(8, 2))
                panel.isOpaque = true
                panel.background = if (isSelected) palette.selectionBg else palette.sidebarBg
                panel.border = BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, palette.borderColor),
                    BorderFactory.createEmptyBorder(5, 8, 5, 8)
                )
                val node = value as? ReconstructedNode ?: return panel
                val badgeText = if (node.kind == NodeKind.FOLDER) "DIR" else node.kind.label.uppercase().take(7)
                val badge = JLabel(badgeText)
                DesktopTheme.stylePillLabel(
                    badge,
                    if (node.kind == NodeKind.FOLDER) palette.accentSoft else palette.elevatedBg,
                    if (node.kind == NodeKind.FOLDER) palette.accent else palette.textSecondary,
                    fontSize = 10
                )
                val name = JLabel(node.displayName)
                name.font = DesktopTheme.uiFont(12, if (node.kind == NodeKind.FOLDER) Font.BOLD else Font.PLAIN)
                name.foreground = palette.textPrimary
                val sub = JLabel(
                    if (node.kind == NodeKind.FOLDER) node.summary.ifBlank { "Folder" }
                    else "${node.provenance.shortLabel} • ${DesktopTheme.formatBytes(node.sizeBytes)}"
                )
                sub.font = DesktopTheme.uiFont(10)
                sub.foreground = palette.textMuted

                val textCol = JPanel(GridLayout(2, 1))
                textCol.isOpaque = false
                textCol.add(name)
                textCol.add(sub)

                panel.add(badge, BorderLayout.WEST)
                panel.add(textCol, BorderLayout.CENTER)
                return panel
            }
        }

        DesktopTheme.stylePrimaryButton(exportZipButton, palette)
        DesktopTheme.styleSecondaryButton(copyShaButton, palette)
        DesktopTheme.styleSecondaryButton(upFolderButton, palette)
        DesktopTheme.styleSecondaryButton(findNextButton, palette)
        DesktopTheme.styleSecondaryButton(zoomOutButton, palette)
        DesktopTheme.styleSecondaryButton(zoomInButton, palette)
        DesktopTheme.styleSecondaryButton(copyCodeButton, palette)
        DesktopTheme.styleSecondaryButton(saveNodeButton, palette)
        DesktopTheme.styleTogglePill(flatFilesToggle, palette)
        DesktopTheme.styleTogglePill(groupObfToggle, palette)
        DesktopTheme.styleTogglePill(hideObfToggle, palette)
        DesktopTheme.styleTogglePill(wordWrapToggle, palette)

        currentOutput?.let { out ->
            val node = selectedNode ?: return@let
            val (bg, fg) = DesktopTheme.provenanceColors(out.provenance, palette)
            DesktopTheme.stylePillLabel(provenanceBadge, bg, fg)
            val backends = out.availableBackends.ifEmpty { listOf(out.backend, BackendType.RAW_INFO).distinct() }
            rebuildBackendButtons(node, backends, out.backend, showingImage = false)
        }
        repaint()
    }
}
