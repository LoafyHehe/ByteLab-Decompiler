package com.example.desktop

import android.content.Context
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.CacheManager
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.WorkspacePaths
import com.example.core.nativecore.NativeBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.awt.BorderLayout
import java.awt.CardLayout
import java.awt.Dimension
import java.awt.FlowLayout
import java.awt.Font
import java.awt.GridLayout
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import javax.imageio.ImageIO
import javax.swing.BorderFactory
import javax.swing.Box
import javax.swing.BoxLayout
import javax.swing.DefaultListModel
import javax.swing.ImageIcon
import javax.swing.JButton
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.JLabel
import javax.swing.JList
import javax.swing.JOptionPane
import javax.swing.JPanel
import javax.swing.JProgressBar
import javax.swing.JScrollPane
import javax.swing.SwingUtilities
import javax.swing.Timer
import javax.swing.UIManager
import javax.swing.WindowConstants
import javax.swing.filechooser.FileNameExtensionFilter

@Serializable
data class RecentDesktopProject(
    val projectId: String,
    val displayName: String,
    val archivePath: String,
    val projectDir: String,
    val primaryLanguage: String,
    val primaryFramework: String,
    val timestampMs: Long
) {
    override fun toString(): String = "$displayName — $primaryLanguage ($primaryFramework)"
}

class ByteLabDesktopApp(initialFile: File?) {
    private val appDataDir = resolveAppDataDir()
    private val androidContext = Context(appDataDir)
    private val workspacesDir = WorkspacePaths.workspacesDir(androidContext.filesDir)
    private val spillDir = WorkspacePaths.spillCacheDir(androidContext.cacheDir)
    private val recentStoreFile = File(appDataDir, "recent_projects.json")
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    private val cacheManager = CacheManager(spillDir)
    private val resourceManager = ResourceManager(androidContext, cacheManager)
    private val corpusManager = ReferenceCorpusManager(androidContext)
    val engine = SourceReconstructionEngine(
        context = androidContext,
        cacheManager = cacheManager,
        resourceManager = resourceManager,
        corpusManager = corpusManager
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var activeAnalysisJob: Job? = null
    private var palette: ThemePalette = DesktopTheme.Light

    private val frame = JFrame("ByteLab — Multi-Platform Decompiler & File Explorer")
    private val cardLayout = CardLayout()
    private val cardHolder = JPanel(cardLayout)

    private val headerBar = JPanel(BorderLayout(12, 8))
    private val logoLabel = JLabel("ByteLab")
    private val navHomeButton = JButton("Home")
    private val navExplorerButton = JButton("File Explorer")
    private val navWorkspaceButton = JButton("Decompiler")
    private val nativePill = JLabel()
    private val memoryPill = JLabel()
    private val themeToggleButton = JButton("Dark Mode")

    private val statusBar = JPanel(BorderLayout(10, 4))
    private val statusText = JLabel("Ready")
    private val progressBar = JProgressBar(0, 100)
    private val cancelButton = JButton("Cancel")

    private val homePanel = JPanel(BorderLayout(14, 14))
    private val heroCard = JPanel(BorderLayout(12, 12))
    private val dropZoneCard = JPanel(BorderLayout(8, 8))
    private val recentCard = JPanel(BorderLayout(8, 8))
    private val openFileHeroButton = JButton("Open & Decompile File…")
    private val browseFilesHeroButton = JButton("Open File Explorer")
    private val recentModel = DefaultListModel<RecentDesktopProject>()
    private val recentList = JList(recentModel)
    private val heroTitle = JLabel("Inspect, Decompile & Reconstruct Software")
    private val heroSubtitle = JLabel(
        "Supports Android APK / AAB / DEX / XAPK • JVM JAR / CLASS • .NET C# / F# / VB • " +
            "Windows PE C++ / Go / Rust • iOS IPA / Mach-O • Python .pyc • Lua .luac • Flash SWF • Electron ASAR"
    )

    private val explorerPanel = DesktopFileExplorerPanel(
        workspacesDir = workspacesDir,
        onDecompileFile = { file -> analyzeFile(file) },
        onStatusMessage = { msg -> setStatus(msg) }
    )
    private val workspacePanel = DesktopProjectWorkspacePanel(
        engine = engine,
        desktopCacheDir = androidContext.cacheDir,
        scope = scope,
        onStatusMessage = { msg -> setStatus(msg) }
    )

    private var activeTab = "HOME"

    init {
        configureWindowIcon()
        buildFrame()
        loadRecentProjects()
        applyTheme(DesktopTheme.Light)
        startMemoryMonitorTimer()
        if (initialFile != null && initialFile.exists() && initialFile.isFile) {
            SwingUtilities.invokeLater { analyzeFile(initialFile) }
        }
    }

    fun show() {
        frame.isVisible = true
    }

    private fun configureWindowIcon() {
        runCatching {
            javaClass.classLoader.getResourceAsStream("icons/bytelab.png")?.use { inp ->
                val img = ImageIO.read(inp)
                if (img != null) {
                    frame.iconImage = img
                    logoLabel.icon = ImageIcon(img.getScaledInstance(26, 26, java.awt.Image.SCALE_SMOOTH))
                    logoLabel.iconTextGap = 10
                }
            }
        }
    }

    private fun buildFrame() {
        frame.defaultCloseOperation = WindowConstants.EXIT_ON_CLOSE
        frame.minimumSize = Dimension(1020, 680)
        frame.setSize(1280, 820)
        frame.setLocationRelativeTo(null)
        frame.layout = BorderLayout(0, 0)

        // Header bar
        logoLabel.font = DesktopTheme.uiFont(17, Font.BOLD)
        val leftHeader = JPanel(FlowLayout(FlowLayout.LEFT, 10, 4))
        leftHeader.isOpaque = false
        leftHeader.add(logoLabel)
        leftHeader.add(navHomeButton)
        leftHeader.add(navExplorerButton)
        leftHeader.add(navWorkspaceButton)

        val rightHeader = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 4))
        rightHeader.isOpaque = false
        rightHeader.add(nativePill)
        rightHeader.add(memoryPill)
        rightHeader.add(themeToggleButton)

        headerBar.add(leftHeader, BorderLayout.WEST)
        headerBar.add(rightHeader, BorderLayout.EAST)

        // Home Dashboard
        buildHomeDashboard()

        cardHolder.add(homePanel, "HOME")
        cardHolder.add(explorerPanel, "EXPLORER")
        cardHolder.add(workspacePanel, "WORKSPACE")

        // Status bar
        progressBar.preferredSize = Dimension(220, 18)
        progressBar.isStringPainted = true
        progressBar.isVisible = false
        cancelButton.isVisible = false
        val rightStatus = JPanel(FlowLayout(FlowLayout.RIGHT, 8, 0))
        rightStatus.isOpaque = false
        rightStatus.add(progressBar)
        rightStatus.add(cancelButton)
        statusBar.add(statusText, BorderLayout.CENTER)
        statusBar.add(rightStatus, BorderLayout.EAST)

        frame.add(headerBar, BorderLayout.NORTH)
        frame.add(cardHolder, BorderLayout.CENTER)
        frame.add(statusBar, BorderLayout.SOUTH)

        // Drag & Drop support anywhere on window
        frame.dropTarget = object : DropTarget() {
            override fun drop(evt: DropTargetDropEvent) {
                runCatching {
                    evt.acceptDrop(DnDConstants.ACTION_COPY)
                    val transferable = evt.transferable
                    if (transferable.isDataFlavorSupported(DataFlavor.javaFileListFlavor)) {
                        @Suppress("UNCHECKED_CAST")
                        val files = transferable.getTransferData(DataFlavor.javaFileListFlavor) as? List<File>
                        val target = files?.firstOrNull()
                        if (target != null && target.exists()) {
                            if (target.isDirectory) {
                                explorerPanel.loadDirectory(target)
                                switchTab("EXPLORER")
                            } else {
                                analyzeFile(target)
                            }
                        }
                    }
                    evt.dropComplete(true)
                }
            }
        }

        // Actions
        navHomeButton.addActionListener { switchTab("HOME") }
        navExplorerButton.addActionListener { switchTab("EXPLORER") }
        navWorkspaceButton.addActionListener { switchTab("WORKSPACE") }
        themeToggleButton.addActionListener {
            applyTheme(if (palette.isDark) DesktopTheme.Light else DesktopTheme.Dark)
        }
        openFileHeroButton.addActionListener { chooseFileAndAnalyze() }
        browseFilesHeroButton.addActionListener { switchTab("EXPLORER") }
        cancelButton.addActionListener {
            activeAnalysisJob?.cancel()
            activeAnalysisJob = null
            setBusy(false, "Analysis cancelled.")
        }
    }

    private fun buildHomeDashboard() {
        homePanel.border = BorderFactory.createEmptyBorder(18, 22, 18, 22)

        val heroText = JPanel()
        heroText.layout = BoxLayout(heroText, BoxLayout.Y_AXIS)
        heroText.isOpaque = false
        heroTitle.font = DesktopTheme.uiFont(22, Font.BOLD)
        heroSubtitle.font = DesktopTheme.uiFont(13)
        heroText.add(heroTitle)
        heroText.add(Box.createVerticalStrut(6))
        heroText.add(heroSubtitle)

        val heroButtons = JPanel(FlowLayout(FlowLayout.LEFT, 10, 6))
        heroButtons.isOpaque = false
        heroButtons.add(openFileHeroButton)
        heroButtons.add(browseFilesHeroButton)

        heroCard.add(heroText, BorderLayout.CENTER)
        heroCard.add(heroButtons, BorderLayout.SOUTH)

        val dropTitle = JLabel("Drag & Drop Any Binary or Archive Here", JLabel.CENTER)
        dropTitle.font = DesktopTheme.uiFont(15, Font.BOLD)
        val dropHint = JLabel(
            "Supports .apk .aab .dex .jar .class .exe .dll .ipa .py .pyc .lua .luac .swf .asar .so .zip",
            JLabel.CENTER
        )
        dropHint.font = DesktopTheme.uiFont(12)
        dropZoneCard.add(dropTitle, BorderLayout.CENTER)
        dropZoneCard.add(dropHint, BorderLayout.SOUTH)
        dropZoneCard.preferredSize = Dimension(400, 96)

        val topStack = JPanel(BorderLayout(12, 12))
        topStack.isOpaque = false
        topStack.add(heroCard, BorderLayout.CENTER)
        topStack.add(dropZoneCard, BorderLayout.SOUTH)

        // Capabilities Grid + Recent Projects
        val capPanel = JPanel(GridLayout(2, 3, 10, 10))
        capPanel.isOpaque = false
        val capabilities = listOf(
            "Android & JVM" to "JADX + CFR Java + Smali + Kotlin @Metadata + AXML & ARSC decoding",
            "Windows .NET & PE" to "C#, F#, VB.NET dialect reconstruction + C++/Go/Rust PE/PDB/RTTI analysis",
            "Scripting & Web" to "Python (.py/.pyc), Lua (.lua/.luac), Flash SWF/ABC, Electron ASAR bundles",
            "Apple / iOS" to "IPA & Mach-O fat/thin binary headers, ObjC classes, Swift demangled hints",
            "CX File Explorer" to "Browse Windows drives, Winlator paths, filter by type/size/date & preview media",
            "Bounded Memory Core" to "Streaming 8 KB ZIP/DEX reader + optional native C/Rust core acceleration"
        )
        capabilities.forEach { (title, desc) ->
            val card = JPanel(BorderLayout(4, 4))
            card.name = "capability_card"
            val t = JLabel(title)
            t.font = DesktopTheme.uiFont(13, Font.BOLD)
            val d = JLabel("<html><body style='width:240px'>$desc</body></html>")
            d.font = DesktopTheme.uiFont(12)
            card.add(t, BorderLayout.NORTH)
            card.add(d, BorderLayout.CENTER)
            capPanel.add(card)
        }

        val recentTitle = JLabel("RECENT ANALYSES")
        recentTitle.font = DesktopTheme.uiFont(12, Font.BOLD)
        recentList.font = DesktopTheme.uiFont(13)
        recentList.fixedCellHeight = 32
        DesktopTheme.makeClickable(recentList)
        recentList.addMouseListener(object : java.awt.event.MouseAdapter() {
            override fun mouseClicked(e: java.awt.event.MouseEvent) {
                if (e.clickCount == 2) {
                    val item = recentList.selectedValue ?: return
                    val f = File(item.archivePath)
                    if (f.exists()) analyzeFile(f) else setStatus("File no longer exists: ${item.archivePath}")
                }
            }
        })
        recentCard.add(recentTitle, BorderLayout.NORTH)
        recentCard.add(JScrollPane(recentList), BorderLayout.CENTER)
        recentCard.preferredSize = Dimension(320, 220)

        val lowerSplit = JPanel(BorderLayout(12, 12))
        lowerSplit.isOpaque = false
        lowerSplit.add(capPanel, BorderLayout.CENTER)
        lowerSplit.add(recentCard, BorderLayout.EAST)

        homePanel.add(topStack, BorderLayout.NORTH)
        homePanel.add(lowerSplit, BorderLayout.CENTER)
    }

    private fun chooseFileAndAnalyze() {
        val chooser = JFileChooser().apply {
            dialogTitle = "Open File to Decompile with ByteLab"
            fileFilter = FileNameExtensionFilter(
                "Executables, Archives & Code (*.apk, *.dex, *.jar, *.exe, *.dll, *.ipa, *.pyc, *.lua, *.swf, *.asar, *.zip)",
                "apk", "apks", "xapk", "aab", "dex", "jar", "class", "exe", "dll",
                "ipa", "py", "pyc", "pyo", "lua", "luac", "swf", "asar", "so", "zip"
            )
            isAcceptAllFileFilterUsed = true
        }
        if (chooser.showOpenDialog(frame) == JFileChooser.APPROVE_OPTION) {
            chooser.selectedFile?.let { analyzeFile(it) }
        }
    }

    fun analyzeFile(file: File) {
        if (!file.exists() || !file.isFile) {
            setStatus("Cannot read file: ${file.absolutePath}")
            return
        }
        activeAnalysisJob?.cancel()
        setBusy(true, "Analyzing ${file.name}…")

        activeAnalysisJob = scope.launch(Dispatchers.IO) {
            val projectId = java.util.UUID.randomUUID().toString().take(12)
            val projectDir = File(workspacesDir, projectId).apply { mkdirs() }
            val result = runCatching {
                engine.analyzeLocalFile(
                    projectId = projectId,
                    displayName = file.name,
                    localFile = file,
                    projectDir = projectDir,
                    deleteDirOnFailure = false,
                    onProgress = { work: AnalysisProgress.Working ->
                        SwingUtilities.invokeLater {
                            progressBar.value = (work.fraction * 100).toInt().coerceIn(0, 100)
                            setStatus("${work.stage}: ${work.detail}")
                        }
                    }
                )
            }

            SwingUtilities.invokeLater {
                result.onSuccess { bundle ->
                    workspacePanel.loadAnalysis(bundle, file)
                    saveRecentProject(
                        RecentDesktopProject(
                            projectId = bundle.projectId,
                            displayName = bundle.displayName,
                            archivePath = file.absolutePath,
                            projectDir = projectDir.absolutePath,
                            primaryLanguage = bundle.primaryLanguage,
                            primaryFramework = bundle.primaryFramework,
                            timestampMs = System.currentTimeMillis()
                        )
                    )
                    switchTab("WORKSPACE")
                    setBusy(false, "Analyzed ${bundle.displayName} in ${bundle.benchmark.durationMs} ms (${bundle.nodes.size} tree nodes).")
                }.onFailure { err ->
                    if (err !is kotlinx.coroutines.CancellationException) {
                        setBusy(false, "Failed analyzing ${file.name}: ${err.message}")
                        JOptionPane.showMessageDialog(
                            frame,
                            "Unable to inspect ${file.name}:\n${err.message ?: err::class.simpleName}",
                            "ByteLab Analysis Error",
                            JOptionPane.ERROR_MESSAGE
                        )
                    } else {
                        setBusy(false, "Analysis cancelled.")
                    }
                }
            }
        }
    }

    private fun switchTab(tab: String) {
        activeTab = tab
        cardLayout.show(cardHolder, tab)
        DesktopTheme.styleSecondaryButton(navHomeButton, palette, selected = tab == "HOME")
        DesktopTheme.styleSecondaryButton(navExplorerButton, palette, selected = tab == "EXPLORER")
        DesktopTheme.styleSecondaryButton(navWorkspaceButton, palette, selected = tab == "WORKSPACE")
    }

    private fun setBusy(busy: Boolean, message: String) {
        progressBar.isVisible = busy
        cancelButton.isVisible = busy
        if (busy) progressBar.value = 10 else progressBar.value = 0
        setStatus(message)
    }

    private fun setStatus(message: String) {
        statusText.text = message
    }

    private fun startMemoryMonitorTimer() {
        updateTelemetryPills()
        Timer(3000) {
            updateTelemetryPills()
        }.start()
    }

    private fun updateTelemetryPills() {
        val snap = resourceManager.refreshMemoryState()
        memoryPill.text = "RAM ${snap.jvmUsedMb}/${snap.jvmMaxMb} MB • ${snap.tier.label}"
        val nativeOk = NativeBridge.isAvailable
        nativePill.text = if (nativeOk) "Native Core: ON" else "Native Core: JVM Mode"
        DesktopTheme.stylePillLabel(
            nativePill,
            if (nativeOk) (if (palette.isDark) java.awt.Color(0x06, 0x4E, 0x3B) else java.awt.Color(0xDC, 0xFC, 0xE7)) else palette.elevatedBg,
            if (nativeOk) palette.success else palette.textMuted
        )
        DesktopTheme.stylePillLabel(memoryPill, palette.elevatedBg, palette.textSecondary)
    }

    private fun loadRecentProjects() {
        val items = runCatching {
            if (recentStoreFile.exists()) {
                json.decodeFromString<List<RecentDesktopProject>>(recentStoreFile.readText(Charsets.UTF_8))
            } else emptyList()
        }.getOrDefault(emptyList())
        recentModel.clear()
        items.filter { File(it.archivePath).exists() }.forEach { recentModel.addElement(it) }
    }

    private fun saveRecentProject(item: RecentDesktopProject) {
        val current = (0 until recentModel.size()).map { recentModel.getElementAt(it) }
            .filterNot { it.archivePath == item.archivePath }
        val updated = listOf(item) + current.take(19)
        recentModel.clear()
        updated.forEach { recentModel.addElement(it) }
        runCatching {
            recentStoreFile.parentFile?.mkdirs()
            recentStoreFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
        }
    }

    private fun applyTheme(newPalette: ThemePalette) {
        palette = newPalette
        themeToggleButton.text = if (palette.isDark) "Light Mode" else "Dark Mode"

        frame.contentPane.background = palette.windowBg
        cardHolder.background = palette.windowBg
        homePanel.background = palette.windowBg
        DesktopTheme.applyBorderAndBg(
            headerBar,
            palette.headerBg,
            BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, palette.borderColor),
                BorderFactory.createEmptyBorder(8, 12, 8, 12)
            )
        )
        DesktopTheme.applyBorderAndBg(
            statusBar,
            palette.headerBg,
            BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, palette.borderColor),
                BorderFactory.createEmptyBorder(6, 12, 6, 12)
            )
        )

        logoLabel.foreground = palette.textPrimary
        statusText.foreground = palette.textSecondary
        heroTitle.foreground = palette.textPrimary
        heroSubtitle.foreground = palette.textSecondary

        DesktopTheme.applyBorderAndBg(heroCard, palette.surfaceBg, DesktopTheme.cardBorder(palette, 16))
        DesktopTheme.applyBorderAndBg(
            dropZoneCard,
            palette.accentSoft,
            BorderFactory.createCompoundBorder(
                BorderFactory.createDashedBorder(palette.accent, 4f, 4f),
                BorderFactory.createEmptyBorder(16, 16, 16, 16)
            )
        )
        for (c in dropZoneCard.components) {
            if (c is JLabel) c.foreground = palette.accent
        }
        DesktopTheme.applyBorderAndBg(recentCard, palette.surfaceBg, DesktopTheme.cardBorder(palette, 12))
        recentList.background = palette.surfaceBg
        recentList.foreground = palette.textPrimary
        recentList.selectionBackground = palette.selectionBg
        recentList.selectionForeground = palette.textPrimary

        restyleCapabilityCards(homePanel)

        DesktopTheme.stylePrimaryButton(openFileHeroButton, palette)
        DesktopTheme.styleSecondaryButton(browseFilesHeroButton, palette)
        DesktopTheme.styleSecondaryButton(themeToggleButton, palette)
        DesktopTheme.styleSecondaryButton(cancelButton, palette)
        switchTab(activeTab)
        updateTelemetryPills()

        explorerPanel.applyTheme(palette)
        workspacePanel.applyTheme(palette)
        frame.repaint()
    }

    private fun restyleCapabilityCards(container: java.awt.Container) {
        for (comp in container.components) {
            if (comp is JPanel && comp.name == "capability_card") {
                DesktopTheme.applyBorderAndBg(comp, palette.surfaceBg, DesktopTheme.cardBorder(palette, 12))
                comp.components.forEachIndexed { idx, child ->
                    if (child is JLabel) {
                        child.foreground = if (idx == 0) palette.textPrimary else palette.textSecondary
                    }
                }
            } else if (comp is java.awt.Container) {
                restyleCapabilityCards(comp)
            }
        }
    }

    companion object {
        private fun resolveAppDataDir(): File {
            val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
            return if (appData != null) {
                File(appData, "ByteLab")
            } else {
                File(System.getProperty("user.home", "."), ".bytelab")
            }.apply { mkdirs() }
        }
    }
}

fun main(args: Array<String>) {
    // Essential for reliable Swing/Java2D rendering inside Winlator / Wine / older GPUs
    System.setProperty("sun.java2d.d3d", "false")
    System.setProperty("sun.java2d.noddraw", "true")
    System.setProperty("awt.useSystemAAFontSettings", "on")
    System.setProperty("swing.aatext", "true")

    runCatching {
        UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName())
    }

    val initialFile = args.firstOrNull()?.let { File(it) }?.takeIf { it.exists() && it.isFile }
    SwingUtilities.invokeLater {
        ByteLabDesktopApp(initialFile).show()
    }
}
