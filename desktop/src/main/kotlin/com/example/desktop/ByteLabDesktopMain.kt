package com.example.desktop

import android.content.Context
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.ApkRepackSigner
import com.example.core.engine.BackendType
import com.example.core.engine.BatchJobStatus
import com.example.core.engine.BatchQueueItem
import com.example.core.engine.CacheManager
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.CrossRefAndCallGraphAnalyzer
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.GameAssetInspector
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MemoryTier
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.NodeKind
import com.example.core.engine.PackageDiffEngine
import com.example.core.engine.ProjectToolsEngine
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.ThemePresetCodec
import com.example.core.engine.WorkspacePaths
import com.example.core.nativecore.NativeBridge
import com.example.core.sandbox.DynamicSandboxTraceResult
import com.example.core.sandbox.SandboxInspectionResult
import com.example.core.security.AndroidAssetThreatModuleSource
import com.example.core.security.MalwareAnalysisEngine
import com.example.core.security.MalwareScanReport
import com.example.core.security.ThreatDatabaseEntryDetail
import com.example.core.security.ThreatDatabaseEntrySummary
import com.example.core.security.ThreatDatabaseModuleStats
import com.example.core.security.ThreatDatabaseRepository
import com.example.desktop.ui.ByteLabDesktopAccent
import com.example.desktop.ui.ByteLabDesktopTheme
import com.example.desktop.ui.DesktopBatchAndGameScreen
import com.example.desktop.ui.DesktopCallGraphXrefScreen
import com.example.desktop.ui.DesktopChristmasConfig
import com.example.desktop.ui.DesktopChristmasSnowOverlay
import com.example.desktop.ui.DesktopNewYearConfettiOverlay
import com.example.desktop.ui.observeDesktopSnowInteractions
import com.example.desktop.ui.rememberDesktopSnowInteractionState
import com.example.desktop.ui.DesktopCodeConsoleScreen
import com.example.desktop.ui.DesktopCommandPaletteAction
import com.example.desktop.ui.DesktopCommandPaletteDialog
import com.example.desktop.ui.DesktopDecompilerScreen
import com.example.desktop.ui.DesktopDevToolsScreen
import com.example.desktop.ui.DesktopDeviceCategory
import com.example.desktop.ui.DesktopDeviceExplorerScreen
import com.example.desktop.ui.DesktopDiffScreen
import com.example.desktop.ui.DesktopExperimentalWorkbenchScreen
import com.example.desktop.ui.DesktopInspectorState
import com.example.desktop.ui.DesktopMalwareAnalysisScreen
import com.example.desktop.ui.DesktopPreferences
import com.example.desktop.ui.DesktopProjectToolsAndRepackScreen
import com.example.desktop.ui.DesktopPromptCompactorScreen
import com.example.desktop.ui.DesktopSandboxScreen
import com.example.desktop.ui.DesktopScreen
import com.example.desktop.ui.DesktopSearchScreen
import com.example.desktop.ui.DesktopSettingsScreen
import com.example.desktop.ui.DesktopThemeMode
import com.example.desktop.ui.DesktopThemeStudioScreen
import com.example.desktop.ui.DesktopUiMode
import com.example.desktop.ui.DesktopVmManagerScreen
import com.example.desktop.ui.ExplorerFilter
import com.example.desktop.ui.ProvenanceEmerald
import com.example.desktop.ui.RecentDesktopProject
import com.example.desktop.ui.formatBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.awt.Desktop
import java.awt.FileDialog
import java.awt.Frame
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.system.exitProcess
import androidx.compose.runtime.collectAsState

private fun resolveAppDataDir(): File {
    val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
    return if (appData != null) {
        File(appData, "ByteLab")
    } else {
        File(System.getProperty("user.home", "."), ".bytelab")
    }.apply { mkdirs() }
}

private fun resolveInitialBrowseDir(): File {
    val home = File(System.getProperty("user.home", "."))
    val downloads = File(home, "Downloads")
    return when {
        downloads.exists() && downloads.isDirectory -> downloads
        home.exists() && home.isDirectory -> home
        else -> File(".").absoluteFile
    }
}

private fun loadWindowIconPainter(): BitmapPainter? {
    return runCatching {
        val loader = object {}.javaClass.classLoader
        val stream = loader?.getResourceAsStream("icons/bytelab_logo_v2.png")
            ?: loader?.getResourceAsStream("icons/bytelab.png")
        stream?.use { inp ->
            ImageIO.read(inp)?.toComposeImageBitmap()?.let { BitmapPainter(it) }
        }
    }.getOrNull()
}

private fun detectOsDarkMode(): Boolean {
    val os = System.getProperty("os.name", "").lowercase(Locale.ROOT)
    return runCatching {
        when {
            os.contains("win") -> {
                val proc = ProcessBuilder(
                    "reg", "query",
                    "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Themes\\Personalize",
                    "/v", "AppsUseLightTheme"
                ).redirectErrorStream(true).start()
                val finished = proc.waitFor(2, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    StartupDiagnostics.logWarn("theme", "OS dark-mode registry query timed out; defaulting to dark.")
                    return@runCatching true
                }
                val out = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                !out.contains("0x1")
            }
            os.contains("mac") -> {
                val proc = ProcessBuilder("defaults", "read", "-g", "AppleInterfaceStyle")
                    .redirectErrorStream(true).start()
                val finished = proc.waitFor(2, TimeUnit.SECONDS)
                if (!finished) {
                    proc.destroyForcibly()
                    return@runCatching true
                }
                val out = proc.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                out.contains("Dark", ignoreCase = true)
            }
            else -> true
        }
    }.onFailure { err ->
        StartupDiagnostics.logWarn("theme", "OS dark-mode detection failed; defaulting to dark.", err)
    }.getOrDefault(true)
}

private fun openUrlInDesktopBrowser(url: String): Boolean {
    return runCatching {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(URI(url))
            true
        } else {
            false
        }
    }.getOrDefault(false)
}

private fun revealFileInDesktopExplorer(path: String): Boolean {
    val target = File(path)
    val folder = if (target.isDirectory) target else target.parentFile ?: return false
    return runCatching {
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            Desktop.getDesktop().open(folder)
            true
        } else {
            false
        }
    }.getOrDefault(false)
}

fun main(args: Array<String>) {
    // Essential for Winlator / Wine and older Windows GPUs:
    // default Skiko to software rendering unless the user explicitly opts into "--gpu".
    if (!args.contains("--gpu") && System.getProperty("skiko.renderApi").isNullOrBlank()) {
        System.setProperty("skiko.renderApi", "SOFTWARE")
    }
    System.setProperty("sun.java2d.d3d", "false")
    System.setProperty("sun.java2d.noddraw", "true")

    StartupDiagnostics.install(args)
    val smokeTestMode = args.contains("--smoke-test")

    try {
        val mainDispatcherDesc = StartupDiagnostics.logMainDispatcherStatus()
        if (smokeTestMode && mainDispatcherDesc.contains("missing", ignoreCase = true)) {
            error("Main dispatcher unavailable: $mainDispatcherDesc")
        }

        val initialFile = args.firstOrNull { !it.startsWith("--") }
            ?.let { File(it) }
            ?.takeIf { it.exists() && it.isFile }

        StartupDiagnostics.logInfo("init", "Initializing app data directories and engine components.")
        val appDataDir = resolveAppDataDir()
        val androidContext = Context(appDataDir)
        val workspacesDir = WorkspacePaths.workspacesDir(androidContext.filesDir)
        val spillDir = WorkspacePaths.spillCacheDir(androidContext.cacheDir)
        val cacheManager = CacheManager(spillDir)
        val resourceManager = ResourceManager(androidContext, cacheManager)
        val corpusManager = ReferenceCorpusManager(androidContext)
        val engine = SourceReconstructionEngine(
            context = androidContext,
            cacheManager = cacheManager,
            resourceManager = resourceManager,
            corpusManager = corpusManager
        )

        val json = Json { prettyPrint = true; ignoreUnknownKeys = true }
        val recentStoreFile = File(appDataDir, "recent_projects.json")
        val prefsFile = File(appDataDir, "desktop_prefs.json")

        val initialPrefs = runCatching {
            if (prefsFile.exists()) json.decodeFromString<DesktopPreferences>(prefsFile.readText(Charsets.UTF_8))
            else DesktopPreferences()
        }.onFailure { err ->
            StartupDiagnostics.logWarn("prefs", "Failed to load desktop_prefs.json; using defaults.", err)
        }.getOrDefault(DesktopPreferences()).copy(uiMode = DesktopUiMode.EXPERIMENTAL)

        val initialRecent = runCatching {
            if (recentStoreFile.exists()) {
                json.decodeFromString<List<RecentDesktopProject>>(recentStoreFile.readText(Charsets.UTF_8))
                    .filter { File(it.archivePath).exists() }
            } else emptyList()
        }.onFailure { err ->
            StartupDiagnostics.logWarn("recent", "Failed to load recent_projects.json; starting empty.", err)
        }.getOrDefault(emptyList())

        val threatDbRepo = ThreatDatabaseRepository(AndroidAssetThreatModuleSource(androidContext))
        val malwareEngine = MalwareAnalysisEngine(threatDbRepo)
        val malwareHistoryStore = DesktopMalwareHistoryStore(appDataDir)
        val sandboxManager = DesktopSandboxManager(appDataDir)
        val gitHubUpdater = DesktopGitHubUpdater(appDataDir)
        val initialScanHistory = malwareHistoryStore.loadAll()

        val iconPainter = loadWindowIconPainter()
        if (iconPainter == null) {
            StartupDiagnostics.logWarn("ui", "Window icon resource could not be decoded; continuing without custom icon.")
        }

        val nativeAvailable = NativeBridge.isAvailable
        StartupDiagnostics.logNativeBridgeStatus(nativeAvailable, NativeBridge.lastNativeError)

        StartupDiagnostics.logInfo("ui", "Starting Compose Desktop application loop (smokeTest=$smokeTestMode).")

        application {
            val windowState = rememberWindowState(
                width = 1280.dp,
                height = 840.dp,
                position = WindowPosition(Alignment.Center)
            )

            var activeScreen by remember { mutableStateOf(DesktopScreen.WORKBENCH) }
            var prefs by remember { mutableStateOf(initialPrefs) }
            var systemDarkDefault by remember { mutableStateOf(true) }
            val isDarkResolved = when (prefs.themeMode) {
                DesktopThemeMode.DARK -> true
                DesktopThemeMode.LIGHT -> false
                DesktopThemeMode.SYSTEM -> systemDarkDefault
            }
        var recentProjects by remember { mutableStateOf(initialRecent) }
        var activeBundle by remember { mutableStateOf<SourceReconstructionEngine.AnalysisBundle?>(null) }
        var activeArchiveFile by remember { mutableStateOf<File?>(null) }
        var entryTimestampsMs by remember { mutableStateOf<Map<String, Long>>(emptyMap()) }
        var progress by remember { mutableStateOf<AnalysisProgress>(AnalysisProgress.Idle) }
        var decompilerFilter by remember { mutableStateOf(ExplorerFilter.ALL) }
        var deviceExplorerDir by remember { mutableStateOf(resolveInitialBrowseDir()) }
        var deviceExplorerCategory by remember { mutableStateOf(DesktopDeviceCategory.ALL) }
        var searchInitialQuery by remember { mutableStateOf("") }
        var inspectorState by remember { mutableStateOf(DesktopInspectorState()) }
        var openInspectorTabs by remember { mutableStateOf<List<DesktopInspectorState>>(emptyList()) }
        var inspectorZenMode by remember { mutableStateOf(false) }
        var memorySnapshot by remember { mutableStateOf(resourceManager.refreshMemoryState()) }
        var runtimeModalOpen by remember { mutableStateOf(false) }
        var statusMessage by remember { mutableStateOf<String?>(null) }

        var scanHistory by remember { mutableStateOf(initialScanHistory) }
        var activeScanReport by remember { mutableStateOf<MalwareScanReport?>(initialScanHistory.firstOrNull()) }
        var isMalwareScanning by remember { mutableStateOf(false) }
        var malwareInitialTab by remember { mutableStateOf(0) }
        var threatDbModules by remember { mutableStateOf<List<ThreatDatabaseModuleStats>>(emptyList()) }
        var threatDbSummaries by remember { mutableStateOf<List<ThreatDatabaseEntrySummary>>(emptyList()) }
        var selectedThreatDetail by remember { mutableStateOf<ThreatDatabaseEntryDetail?>(null) }

        val sandboxConfig by sandboxManager.config.collectAsState()
        val sandboxAuditLog by sandboxManager.auditLog.collectAsState()
        var lastSandboxInspection by remember { mutableStateOf<SandboxInspectionResult?>(null) }
        var lastDynamicTrace by remember { mutableStateOf<DynamicSandboxTraceResult?>(null) }

        val updateSettings by gitHubUpdater.settings.collectAsState()
        val updateState by gitHubUpdater.state.collectAsState()
        val updateHistory by gitHubUpdater.history.collectAsState()

        var commandPaletteOpen by remember { mutableStateOf(false) }
        var projectToolsInitialTab by remember { mutableIntStateOf(0) }
        var diffLeftTitle by remember { mutableStateOf("Left Snippet") }
        var diffRightTitle by remember { mutableStateOf("Right Snippet") }
        var diffLeftText by remember { mutableStateOf("") }
        var diffRightText by remember { mutableStateOf("") }
        var sideBySideDiffResult by remember { mutableStateOf<PackageDiffEngine.SideBySideDiffResult?>(null) }
        var packageDiffReport by remember { mutableStateOf<PackageDiffEngine.PackageDiffReport?>(null) }
        var isDiffRunning by remember { mutableStateOf(false) }
        var lastLeftDiffFile by remember { mutableStateOf<File?>(null) }
        var lastRightDiffFile by remember { mutableStateOf<File?>(null) }
        var callGraphResult by remember { mutableStateOf<CrossRefAndCallGraphAnalyzer.CallGraphResult?>(null) }
        var nativeXrefReport by remember { mutableStateOf<CrossRefAndCallGraphAnalyzer.NativeXrefReport?>(null) }
        var isAnalyzingCallGraph by remember { mutableStateOf(false) }
        var gameAssetCatalog by remember { mutableStateOf<GameAssetInspector.GameAssetCatalog?>(null) }
        var isInspectingAssets by remember { mutableStateOf(false) }
        var batchQueue by remember { mutableStateOf<List<BatchQueueItem>>(emptyList()) }
        var isBatchRunning by remember { mutableStateOf(false) }
        var regexReport by remember { mutableStateOf<ProjectToolsEngine.RegexSearchReport?>(null) }
        var dependencyGroups by remember { mutableStateOf<List<ProjectToolsEngine.DependencyGroup>>(emptyList()) }
        var extractedIndicators by remember { mutableStateOf<List<ProjectToolsEngine.ExtractedIndicator>>(emptyList()) }
        var isRunningProjectTool by remember { mutableStateOf(false) }
        var repackResult by remember { mutableStateOf<ApkRepackSigner.RepackResult?>(null) }
        var isRepacking by remember { mutableStateOf(false) }

        val scope = rememberCoroutineScope()
        var activeAnalysisJob by remember { mutableStateOf<Job?>(null) }
        var activeNodeJob by remember { mutableStateOf<Job?>(null) }
        var activeScanJob by remember { mutableStateOf<Job?>(null) }

        fun persistPrefs(updated: DesktopPreferences) {
            val locked = updated.copy(uiMode = DesktopUiMode.EXPERIMENTAL)
            prefs = locked
            runCatching {
                prefsFile.parentFile?.mkdirs()
                prefsFile.writeText(json.encodeToString(locked), Charsets.UTF_8)
            }
        }

        fun reloadThreatDatabase(force: Boolean = false) {
            scope.launch(Dispatchers.IO) {
                val loadResult = runCatching {
                    threatDbRepo.ensureIndexed(forceRebuild = force)
                    val mods = threatDbRepo.getModuleStats()
                    val sums = threatDbRepo.getIndexedSummaries()
                    mods to sums
                }
                loadResult.onSuccess { (mods, sums) ->
                    StartupDiagnostics.logInfo("threat_db", "Indexed ${mods.size} modules, ${sums.size} rules.")
                    runCatching {
                        withContext(Dispatchers.Main) {
                            threatDbModules = mods
                            threatDbSummaries = sums
                            if (force) statusMessage = "Threat DB re-indexed (${mods.size} modules, ${sums.size} rules)."
                        }
                    }.onFailure { err ->
                        StartupDiagnostics.logError("threat_db", "Failed updating UI state on Dispatchers.Main.", err)
                    }
                }.onFailure { err ->
                    if (err is CancellationException) throw err
                    StartupDiagnostics.logError("threat_db", "Threat database indexing failed.", err)
                    runCatching {
                        withContext(Dispatchers.Main) {
                            statusMessage = "Threat DB unavailable: ${err.message ?: err::class.simpleName}"
                        }
                    }
                }
            }
        }

        fun runMalwareScan(bundle: SourceReconstructionEngine.AnalysisBundle, announceToast: Boolean = true) {
            activeScanJob?.cancel()
            isMalwareScanning = true
            activeScanJob = scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    malwareEngine.scanWorkspaceBundle(
                        bundle = bundle,
                        sensitivity = prefs.scanSensitivity,
                        scannedInSandbox = true,
                        sandboxProcessIsolated = false
                    )
                }
                withContext(Dispatchers.Main) {
                    isMalwareScanning = false
                    res.onSuccess { report ->
                        activeScanReport = report
                        val updated = (listOf(report) + scanHistory.filterNot { it.scanId == report.scanId }).take(50)
                        scanHistory = updated
                        malwareHistoryStore.saveAll(updated)
                        if (announceToast) {
                            statusMessage = "Security Scan: ${report.overallRiskLevel.label} (${report.findings.size} indicator(s))"
                        }
                    }.onFailure { err ->
                        if (err !is CancellationException) {
                            statusMessage = "Malware scan error: ${err.message}"
                        }
                    }
                }
            }
        }

        fun saveRecentList(updated: List<RecentDesktopProject>) {
            recentProjects = updated
            runCatching {
                recentStoreFile.parentFile?.mkdirs()
                recentStoreFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
            }
        }

        fun upsertDesktopTab(tabState: DesktopInspectorState) {
            val path = tabState.node?.virtualPath ?: return
            val next = openInspectorTabs.toMutableList()
            val idx = next.indexOfFirst { it.node?.virtualPath == path }
            if (idx >= 0) {
                next[idx] = tabState
            } else {
                if (next.size >= 10) {
                    val activePath = inspectorState.node?.virtualPath
                    val evictIdx = next.indexOfFirst { it.node?.virtualPath != activePath }.takeIf { it >= 0 } ?: 0
                    next.removeAt(evictIdx)
                }
                next.add(tabState)
            }
            openInspectorTabs = next
        }

        fun selectNode(node: ReconstructedNode, requestedBackend: BackendType? = null) {
            val bundle = activeBundle ?: return
            if (node.kind == NodeKind.FOLDER) return
            val archiveFile = File(bundle.workspacePath)
            val tempDexDir = WorkspacePaths.tempDexDir(androidContext.filesDir, bundle.projectId)

            val effectiveRequested = requestedBackend ?: when {
                node.kind in setOf(NodeKind.DEX_CLASS, NodeKind.JVM_CLASS) &&
                    prefs.preferredDecompiler in setOf(BackendType.JAVA, BackendType.KOTLIN, BackendType.SMALI) ->
                    prefs.preferredDecompiler
                else -> null
            }

            activeNodeJob?.cancel()
            val isImage = ExplorerOrganizer.isImageNode(node)
            val loadingState = DesktopInspectorState(
                node = node,
                output = null,
                activeBackend = effectiveRequested ?: node.recommendedBackend,
                isLoading = true,
                error = null,
                extractedMediaFile = null,
                isImagePreview = isImage
            )
            inspectorState = loadingState
            upsertDesktopTab(loadingState)

            activeNodeJob = scope.launch(Dispatchers.IO) {
                val summary = bundle.dexClasses.firstOrNull {
                    val fileName = "${it.binaryName}.java"
                    val fqName = "${it.binaryName.replace('/', '.')}.java"
                    node.virtualPath.endsWith(fileName) || node.displayName == it.simpleName || node.virtualPath.contains(fqName)
                }

                val extractedFile = if (isImage || ExplorerOrganizer.isMediaNode(node)) {
                    node.rawArchivePath?.let { rawPath ->
                        ExplorerOrganizer.extractArchiveEntryToCache(
                            cacheDir = androidContext.cacheDir,
                            projectId = bundle.projectId,
                            archiveFile = archiveFile,
                            rawArchivePath = rawPath,
                            displayName = node.displayName
                        )
                    }
                } else null

                var imgW = 0
                var imgH = 0
                if (isImage && extractedFile != null && extractedFile.exists()) {
                    runCatching {
                        ImageIO.read(extractedFile)?.let { bi ->
                            imgW = bi.width
                            imgH = bi.height
                        }
                    }
                }

                val outputResult = runCatching {
                    engine.backendManager.reconstructNode(
                        workspaceArchive = archiveFile,
                        tempDexDir = tempDexDir,
                        node = node,
                        classSummary = summary,
                        requestedBackend = effectiveRequested,
                        projectMetaJson = bundle.metadataJson
                    )
                }

                withContext(Dispatchers.Main) {
                    outputResult.onSuccess { out ->
                        val readyState = DesktopInspectorState(
                            node = node,
                            output = out,
                            activeBackend = out.backend,
                            isLoading = false,
                            error = null,
                            extractedMediaFile = extractedFile,
                            isImagePreview = isImage && extractedFile != null,
                            imageWidthPx = imgW,
                            imageHeightPx = imgH
                        )
                        inspectorState = readyState
                        upsertDesktopTab(readyState)
                        val recLabel = "${node.displayName} (${node.virtualPath})"
                        val nextRecents = (listOf(recLabel) + prefs.recentFilePaths.filterNot { it == recLabel }).take(15)
                        persistPrefs(prefs.copy(recentFilePaths = nextRecents))
                        memorySnapshot = resourceManager.refreshMemoryState()
                    }.onFailure { err ->
                        if (err !is CancellationException) {
                            val errState = DesktopInspectorState(
                                node = node,
                                output = null,
                                activeBackend = requestedBackend ?: node.recommendedBackend,
                                isLoading = false,
                                error = err.message ?: err::class.simpleName ?: "Decompilation failed",
                                extractedMediaFile = extractedFile,
                                isImagePreview = isImage && extractedFile != null,
                                imageWidthPx = imgW,
                                imageHeightPx = imgH
                            )
                            inspectorState = errState
                            upsertDesktopTab(errState)
                        }
                    }
                }
            }
        }

        fun selectInspectorTab(virtualPath: String) {
            val tab = openInspectorTabs.firstOrNull { it.node?.virtualPath == virtualPath } ?: return
            if (inspectorState.node?.virtualPath == virtualPath && inspectorState.output != null) return
            if (tab.output != null || tab.error != null) {
                inspectorState = tab.copy(isLoading = false)
            } else {
                tab.node?.let { selectNode(it, tab.activeBackend) }
            }
        }

        fun closeInspectorTab(virtualPath: String) {
            val remaining = openInspectorTabs.filterNot { it.node?.virtualPath == virtualPath }
            openInspectorTabs = remaining
            if (inspectorState.node?.virtualPath == virtualPath) {
                val next = remaining.lastOrNull()
                if (next != null) {
                    selectInspectorTab(next.node?.virtualPath.orEmpty())
                } else {
                    inspectorState = DesktopInspectorState()
                    inspectorZenMode = false
                }
            }
        }

        fun pickInitialInspectorNode(bundle: SourceReconstructionEngine.AnalysisBundle): ReconstructedNode? {
            return bundle.nodes.firstOrNull {
                it.kind in setOf(
                    NodeKind.CPP_UNIT, NodeKind.PE_NATIVE, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE,
                    NodeKind.DOTNET_CLASS, NodeKind.DOTNET_ASSEMBLY,
                    NodeKind.DEX_CLASS, NodeKind.JVM_CLASS,
                    NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT, NodeKind.IOS_SYMBOL, NodeKind.IOS_BINARY,
                    NodeKind.MANIFEST, NodeKind.PLIST
                )
            } ?: bundle.nodes.firstOrNull { it.kind != NodeKind.FOLDER }
        }

        fun analyzeFile(file: File, initialFilter: ExplorerFilter = ExplorerFilter.ALL) {
            if (!file.exists() || !file.isFile) {
                statusMessage = "Cannot read file: ${file.absolutePath}"
                return
            }
            activeAnalysisJob?.cancel()
            activeNodeJob?.cancel()
            inspectorState = DesktopInspectorState()
            openInspectorTabs = emptyList()
            inspectorZenMode = false
            progress = AnalysisProgress.Working("Sandbox Pre-Flight", "Inspecting container & bounds for ${file.name}…", 0.04f)

            activeAnalysisJob = scope.launch(Dispatchers.IO) {
                val sbResult = sandboxManager.inspectFileBounded(file)
                withContext(Dispatchers.Main) {
                    lastSandboxInspection = sbResult
                }
                if (sandboxConfig.strictResourceLimits && sbResult.blockedOperations.isNotEmpty()) {
                    val reason = sbResult.blockedOperations.joinToString("; ")
                    withContext(Dispatchers.Main) {
                        progress = AnalysisProgress.Error("Sandbox blocked ${file.name}: $reason")
                        statusMessage = "Blocked by sandbox policy: $reason"
                    }
                    return@launch
                }

                val projectId = UUID.randomUUID().toString().take(12)
                val projectDir = File(workspacesDir, projectId).apply { mkdirs() }
                val timestamps = ExplorerOrganizer.readZipEntryTimestamps(file)

                val result = runCatching {
                    engine.analyzeLocalFile(
                        projectId = projectId,
                        displayName = file.name,
                        localFile = file,
                        projectDir = projectDir,
                        deleteDirOnFailure = false,
                        onProgress = { work ->
                            progress = work
                        }
                    )
                }

                withContext(Dispatchers.Main) {
                    result.onSuccess { bundle ->
                        activeBundle = bundle
                        activeArchiveFile = file
                        entryTimestampsMs = timestamps
                        decompilerFilter = initialFilter
                        progress = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
                        val newRecent = RecentDesktopProject(
                            projectId = bundle.projectId,
                            displayName = bundle.displayName,
                            archivePath = file.absolutePath,
                            projectDir = projectDir.absolutePath,
                            primaryLanguage = bundle.primaryLanguage,
                            primaryFramework = bundle.primaryFramework,
                            fileSizeBytes = bundle.fileSizeBytes,
                            classCount = bundle.dexClasses.size.takeIf { it > 0 } ?: bundle.nodes.count { it.kind != NodeKind.FOLDER },
                            overallConfidence = bundle.confidence.overallScore,
                            timestampMs = System.currentTimeMillis()
                        )
                        val filtered = recentProjects.filterNot { it.archivePath == newRecent.archivePath }
                        saveRecentList((listOf(newRecent) + filtered).take(20))

                        activeScreen = DesktopScreen.DECOMPILER
                        memorySnapshot = resourceManager.refreshMemoryState()
                        statusMessage = "Decompiled ${bundle.displayName} (${bundle.nodes.size} entries in ${bundle.benchmark.durationMs} ms)"

                        pickInitialInspectorNode(bundle)?.let { initialNode ->
                            selectNode(initialNode)
                        }
                        if (prefs.autoMalwareScan) {
                            runMalwareScan(bundle, announceToast = true)
                        }
                    }.onFailure { err ->
                        if (err is CancellationException) {
                            progress = AnalysisProgress.Idle
                            statusMessage = "Analysis cancelled."
                        } else {
                            val msg = err.message ?: err::class.simpleName ?: "Unknown error"
                            progress = AnalysisProgress.Error("Failed analyzing ${file.name}: $msg")
                            statusMessage = "Analysis failed: $msg"
                        }
                    }
                }
            }
        }

        fun chooseAndAnalyzeFile(owner: Frame? = null) {
            scope.launch(Dispatchers.Main) {
                val chosen = withContext(Dispatchers.IO) {
                    runCatching {
                        val chooser = JFileChooser(deviceExplorerDir).apply {
                            dialogTitle = "Open Binary or Archive to Decompile"
                            fileFilter = FileNameExtensionFilter(
                                "Binaries & Archives (*.apk, *.dex, *.jar, *.exe, *.dll, *.ipa, *.pyc, *.lua, *.swf, *.asar, *.so, *.zip)",
                                "apk", "apks", "xapk", "aab", "dex", "jar", "class", "exe", "dll",
                                "ipa", "py", "pyc", "pyo", "lua", "luac", "swf", "asar", "so", "dylib", "zip"
                            )
                            isAcceptAllFileFilterUsed = true
                        }
                        if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                    }.getOrElse {
                        val fd = FileDialog(owner, "Open File to Decompile", FileDialog.LOAD)
                        fd.isVisible = true
                        if (fd.directory != null && fd.file != null) File(fd.directory, fd.file) else null
                    }
                }
                if (chosen != null && chosen.exists() && chosen.isFile) {
                    analyzeFile(chosen)
                }
            }
        }

        fun saveOutputAs(output: ReconstructionOutput, owner: Frame? = null) {
            val baseName = output.title.substringAfterLast('/').substringBeforeLast('.').ifBlank { "decompiled" }
            val suggested = "${baseName}.${output.backend.fileExtension}"
            scope.launch(Dispatchers.IO) {
                val targetFile = withContext(Dispatchers.Main) {
                    runCatching {
                        val chooser = JFileChooser(deviceExplorerDir).apply {
                            dialogTitle = "Save Reconstructed Source"
                            selectedFile = File(deviceExplorerDir, suggested)
                        }
                        if (chooser.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                    }.getOrElse {
                        val fd = FileDialog(owner, "Save Source", FileDialog.SAVE)
                        fd.file = suggested
                        fd.isVisible = true
                        if (fd.directory != null && fd.file != null) File(fd.directory, fd.file) else null
                    }
                } ?: return@launch

                runCatching {
                    targetFile.parentFile?.mkdirs()
                    targetFile.writeText(output.content, Charsets.UTF_8)
                    withContext(Dispatchers.Main) {
                        statusMessage = "Saved to ${targetFile.absolutePath}"
                    }
                }.onFailure { err ->
                    withContext(Dispatchers.Main) {
                        statusMessage = "Save failed: ${err.message}"
                    }
                }
            }
        }

        fun exportActiveWorkspaceZip(owner: Frame? = null) {
            val bundle = activeBundle
            if (bundle == null) {
                statusMessage = "Open and decompile a file first before exporting a ZIP."
                return
            }
            val suggested = "${bundle.displayName.substringBeforeLast('.')}_reconstructed.zip"
            scope.launch(Dispatchers.IO) {
                val targetFile = withContext(Dispatchers.Main) {
                    runCatching {
                        val chooser = JFileChooser(deviceExplorerDir).apply {
                            dialogTitle = "Export Reconstructed Project ZIP"
                            selectedFile = File(deviceExplorerDir, suggested)
                        }
                        if (chooser.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                    }.getOrElse {
                        val fd = FileDialog(owner, "Export Workspace ZIP", FileDialog.SAVE)
                        fd.file = suggested
                        fd.isVisible = true
                        if (fd.directory != null && fd.file != null) File(fd.directory, fd.file) else null
                    }
                } ?: return@launch

                val archiveFile = File(bundle.workspacePath)
                val tempDexDir = WorkspacePaths.tempDexDir(androidContext.filesDir, bundle.projectId)
                withContext(Dispatchers.Main) {
                    progress = AnalysisProgress.Working("Exporting ZIP", "Writing ${targetFile.name}…", 0.1f)
                }

                val res = runCatching {
                    val dexLookup = com.example.core.engine.StreamingProjectExporter.buildDexClassLookup(bundle.dexClasses)
                    targetFile.parentFile?.mkdirs()
                    targetFile.outputStream().use { out ->
                        engine.exporter.exportProjectZip(
                            sourceFile = archiveFile,
                            projectName = bundle.displayName,
                            nodes = bundle.nodes,
                            metadataJson = bundle.metadataJson,
                            outputStream = out,
                            renderNodeContent = { n ->
                                val summary = dexLookup.findForNode(n)
                                engine.backendManager.reconstructNode(
                                    workspaceArchive = archiveFile,
                                    tempDexDir = tempDexDir,
                                    node = n,
                                    classSummary = summary,
                                    requestedBackend = n.recommendedBackend,
                                    projectMetaJson = bundle.metadataJson,
                                    bypassCache = true
                                )
                            },
                            onProgress = { idx, total, item ->
                                val frac = (idx.toFloat() / total.coerceAtLeast(1)).coerceIn(0f, 1f)
                                progress = AnalysisProgress.Working("Exporting ZIP ($idx/$total)", item, frac)
                            }
                        )
                    }
                }

                withContext(Dispatchers.Main) {
                    res.onSuccess { summary ->
                        progress = AnalysisProgress.Idle
                        val capNote = if (summary.wasTruncated) " (prioritized subset of ${summary.totalCandidates})" else ""
                        statusMessage = "Exported ${summary.exportedFiles} files$capNote (${formatBytes(summary.approxBytesWritten)}) to ${targetFile.name}"
                    }.onFailure { err ->
                        progress = AnalysisProgress.Idle
                        statusMessage = "Export failed: ${err.message}"
                    }
                }
            }
        }

        fun updateSideBySideDiffInputs(lt: String, lx: String, rt: String, rx: String) {
            diffLeftTitle = lt
            diffLeftText = lx
            diffRightTitle = rt
            diffRightText = rx
            scope.launch(Dispatchers.Default) {
                val res = PackageDiffEngine.computeSideBySideDiff(lx, rx)
                withContext(Dispatchers.Main) { sideBySideDiffResult = res }
            }
        }

        fun pickPackageForDiff(isLeft: Boolean, owner: Frame? = null) {
            scope.launch(Dispatchers.Main) {
                val chosen = withContext(Dispatchers.IO) {
                    runCatching {
                        val chooser = JFileChooser(deviceExplorerDir).apply {
                            dialogTitle = if (isLeft) "Pick Baseline Package (v1)" else "Pick Target Package (v2)"
                            isAcceptAllFileFilterUsed = true
                        }
                        if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                    }.getOrNull()
                } ?: return@launch
                if (isLeft) lastLeftDiffFile = chosen else lastRightDiffFile = chosen
                val leftF = lastLeftDiffFile ?: activeArchiveFile ?: return@launch
                val rightF = lastRightDiffFile ?: return@launch
                isDiffRunning = true
                val repRes = withContext(Dispatchers.IO) {
                    runCatching { PackageDiffEngine.diffArchives(leftF, rightF, engine.archiveReader) }
                }
                isDiffRunning = false
                repRes.onSuccess { rep ->
                    packageDiffReport = rep
                    lastLeftDiffFile = leftF
                    lastRightDiffFile = rightF
                    statusMessage = "Package diff: +${rep.addedEntries.size} added, -${rep.removedEntries.size} removed, ${rep.modifiedEntries.size} modified."
                }.onFailure { err ->
                    statusMessage = "Package diff error: ${err.message}"
                }
            }
        }

        fun loadCallGraphForActiveBundle() {
            val bundle = activeBundle ?: run { statusMessage = "Open a project first."; return }
            isAnalyzingCallGraph = true
            scope.launch(Dispatchers.IO) {
                val res = runCatching { CrossRefAndCallGraphAnalyzer.buildCallGraphFromArchive(File(bundle.workspacePath)) }
                withContext(Dispatchers.Main) {
                    isAnalyzingCallGraph = false
                    res.onSuccess { callGraphResult = it }.onFailure { statusMessage = "Call graph error: ${it.message}" }
                }
            }
        }

        fun scanNativeXrefsForActiveBundle() {
            val bundle = activeBundle ?: run { statusMessage = "Open a project first."; return }
            isAnalyzingCallGraph = true
            scope.launch(Dispatchers.IO) {
                val res = runCatching {
                    val archive = File(bundle.workspacePath)
                    val target = bundle.nodes.firstOrNull { it.kind in setOf(NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY) }
                    val bytes: ByteArray
                    val name: String
                    if (target?.rawArchivePath != null && engine.archiveReader.isZipArchive(archive)) {
                        bytes = engine.archiveReader.readEntryBounded(archive, target.rawArchivePath, 2 * 1024 * 1024).bytes
                        name = target.displayName
                    } else {
                        bytes = archive.inputStream().use { it.readNBytes(2 * 1024 * 1024) }
                        name = archive.name
                    }
                    val elf = NativeCppBackend(engine.archiveReader).inspectElf(bytes)
                    CrossRefAndCallGraphAnalyzer.analyzeNativeCrossReferences(bytes, name, elf)
                }
                withContext(Dispatchers.Main) {
                    isAnalyzingCallGraph = false
                    res.onSuccess { nativeXrefReport = it }.onFailure { statusMessage = "Native xref error: ${it.message}" }
                }
            }
        }

        fun scanGameAssetsForActiveBundle() {
            val bundle = activeBundle ?: run { statusMessage = "Open a project first."; return }
            isInspectingAssets = true
            scope.launch(Dispatchers.IO) {
                val res = runCatching { GameAssetInspector.inspectArchive(File(bundle.workspacePath)) }
                withContext(Dispatchers.Main) {
                    isInspectingAssets = false
                    res.onSuccess { gameAssetCatalog = it }.onFailure { statusMessage = "Asset scan error: ${it.message}" }
                }
            }
        }

        fun runBatchQueueWorker() {
            if (isBatchRunning) return
            scope.launch {
                isBatchRunning = true
                while (true) {
                    val next = batchQueue.firstOrNull { it.status == BatchJobStatus.QUEUED } ?: break
                    batchQueue = batchQueue.map { if (it.id == next.id) it.copy(status = BatchJobStatus.RUNNING, progress = 0.08f, stageNote = "Analyzing…") else it }
                    val file = File(next.uriString ?: "")
                    val pid = UUID.randomUUID().toString().take(12)
                    val pDir = File(workspacesDir, pid).apply { mkdirs() }
                    val res = withContext(Dispatchers.IO) {
                        runCatching {
                            engine.analyzeLocalFile(pid, file.name, file, pDir, deleteDirOnFailure = false) { work ->
                                if (work is AnalysisProgress.Working) {
                                    batchQueue = batchQueue.map {
                                        if (it.id == next.id) it.copy(progress = work.fraction, stageNote = "${work.stage}: ${work.detail}") else it
                                    }
                                }
                            }
                        }
                    }
                    res.onSuccess { b ->
                        val rec = RecentDesktopProject(b.projectId, b.displayName, file.absolutePath, pDir.absolutePath, b.primaryLanguage, b.primaryFramework, b.fileSizeBytes, b.dexClasses.size, b.confidence.overallScore, System.currentTimeMillis())
                        saveRecentList((listOf(rec) + recentProjects.filterNot { it.archivePath == rec.archivePath }).take(20))
                        batchQueue = batchQueue.map {
                            if (it.id == next.id) it.copy(status = BatchJobStatus.COMPLETED, progress = 1f, stageNote = "Done (${b.nodes.size} nodes)", resultProjectId = b.projectId) else it
                        }
                    }.onFailure { err ->
                        batchQueue = batchQueue.map {
                            if (it.id == next.id) it.copy(status = BatchJobStatus.FAILED, progress = 1f, stageNote = "Failed", errorMessage = err.message ?: "Error") else it
                        }
                    }
                }
                isBatchRunning = false
                memorySnapshot = resourceManager.refreshMemoryState()
            }
        }

        fun enqueueBatchFiles(owner: Frame? = null) {
            scope.launch(Dispatchers.Main) {
                val chosen = withContext(Dispatchers.IO) {
                    runCatching {
                        val chooser = JFileChooser(deviceExplorerDir).apply {
                            dialogTitle = "Queue Multiple Files for Batch Decompilation"
                            isMultiSelectionEnabled = true
                            isAcceptAllFileFilterUsed = true
                        }
                        if (chooser.showOpenDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFiles.toList() else emptyList()
                    }.getOrDefault(emptyList())
                }
                if (chosen.isNotEmpty()) {
                    val items = chosen.map { f ->
                        BatchQueueItem(
                            id = UUID.randomUUID().toString().take(8),
                            displayName = f.name,
                            filePath = f.absolutePath,
                            uriString = f.absolutePath,
                            status = BatchJobStatus.QUEUED,
                            progress = 0f,
                            stageNote = "Queued"
                        )
                    }
                    batchQueue = batchQueue + items
                    runBatchQueueWorker()
                }
            }
        }

        fun runProjectRegexSearch(pattern: String, replacement: String, ignoreCase: Boolean) {
            val bundle = activeBundle ?: run { statusMessage = "Open a project first."; return }
            isRunningProjectTool = true
            scope.launch(Dispatchers.IO) {
                val rep = runCatching { ProjectToolsEngine.searchProjectRegex(File(bundle.workspacePath), pattern, replacement, ignoreCase) }.getOrNull()
                withContext(Dispatchers.Main) {
                    isRunningProjectTool = false
                    regexReport = rep
                }
            }
        }

        fun loadProjectDependencies() {
            val bundle = activeBundle ?: return
            isRunningProjectTool = true
            scope.launch(Dispatchers.IO) {
                val libs = bundle.nodes.filter { it.kind in setOf(NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE) }.map { it.displayName }
                val groups = ProjectToolsEngine.extractDependencyTree(File(bundle.workspacePath), bundle.dexClasses, libs)
                withContext(Dispatchers.Main) {
                    isRunningProjectTool = false
                    dependencyGroups = groups
                }
            }
        }

        fun extractActiveEndpointsAndSecrets() {
            val bundle = activeBundle ?: return
            isRunningProjectTool = true
            scope.launch(Dispatchers.IO) {
                val strHints = bundle.memberHints.filter { it.kind == "STRING" }.map { it.name }
                val list = ProjectToolsEngine.extractEndpointsAndSecrets(File(bundle.workspacePath), strHints)
                withContext(Dispatchers.Main) {
                    isRunningProjectTool = false
                    extractedIndicators = list
                }
            }
        }

        fun runDesktopRepackAndSign(patchPath: String?, patchBody: String?) {
            val bundle = activeBundle ?: run { statusMessage = "Open an APK/ZIP first."; return }
            isRepacking = true
            scope.launch(Dispatchers.IO) {
                val outDir = File(androidContext.cacheDir, "repack_out").apply { mkdirs() }
                val baseName = bundle.displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outApk = File(outDir, "${baseName}_debug_signed.apk")
                val overrides = if (!patchPath.isNullOrBlank() && patchBody != null) mapOf(patchPath.trim() to patchBody.toByteArray(Charsets.UTF_8)) else emptyMap()
                val res = runCatching { ApkRepackSigner.repackAndDebugSign(File(bundle.workspacePath), outApk, overrides) }
                withContext(Dispatchers.Main) {
                    isRepacking = false
                    res.onSuccess {
                        repackResult = it
                        statusMessage = "Repacked & signed ${it.outputFile.name}"
                    }.onFailure { err ->
                        statusMessage = "Repack error: ${err.message}"
                    }
                }
            }
        }

        fun saveRepackedApkAs(owner: Frame? = null) {
            val staged = repackResult?.outputFile ?: return
            if (!staged.exists()) return
            scope.launch(Dispatchers.Main) {
                val dst = withContext(Dispatchers.IO) {
                    runCatching {
                        val chooser = JFileChooser(deviceExplorerDir).apply {
                            dialogTitle = "Save Debug-Signed APK"
                            selectedFile = File(deviceExplorerDir, staged.name)
                        }
                        if (chooser.showSaveDialog(owner) == JFileChooser.APPROVE_OPTION) chooser.selectedFile else null
                    }.getOrNull()
                } ?: return@launch
                withContext(Dispatchers.IO) { staged.copyTo(dst, overwrite = true) }
                statusMessage = "Saved signed APK to ${dst.absolutePath}"
            }
        }

        fun applyThemePreset(preset: CustomThemePreset) {
            val modeMatch = if (preset.isDark) DesktopThemeMode.DARK else DesktopThemeMode.LIGHT
            persistPrefs(
                prefs.copy(
                    darkTheme = preset.isDark,
                    themeMode = modeMatch,
                    customPrimaryHex = preset.primaryHex,
                    customHeroStartHex = preset.heroStartHex,
                    customHeroEndHex = preset.heroEndHex,
                    editorSettings = prefs.editorSettings.copy(fontChoice = preset.codeFont),
                    christmasThemeEnabled = if (preset.christmasEffectsEnabled) true else prefs.christmasThemeEnabled
                )
            )
        }

        // Resolve OS dark mode asynchronously with timeout, index Threat DB, & check GitHub updates at startup
        LaunchedEffect(Unit) {
            StartupDiagnostics.ensureExceptionHandlerAttached()
            scope.launch(Dispatchers.IO) {
                val isOsDark = detectOsDarkMode()
                runCatching {
                    withContext(Dispatchers.Main) {
                        systemDarkDefault = isOsDark
                    }
                }.onFailure { err ->
                    StartupDiagnostics.logError("theme", "Failed dispatching OS theme result to Dispatchers.Main.", err)
                }
            }
            if (smokeTestMode) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        threatDbRepo.ensureIndexed(forceRebuild = false)
                        val mods = threatDbRepo.getModuleStats()
                        val sums = threatDbRepo.getIndexedSummaries()
                        StartupDiagnostics.logInfo("smoke_test", "Threat DB verified: ${mods.size} modules, ${sums.size} rules.")
                    }
                    withContext(Dispatchers.Main) {
                        StartupDiagnostics.logInfo("smoke_test", "Dispatchers.Main dispatch verified.")
                    }
                    delay(1200L)
                    StartupDiagnostics.logInfo("smoke_test", "SMOKE_TEST_PASSED")
                    StartupDiagnostics.markCleanShutdown()
                    exitApplication()
                }.onFailure { err ->
                    StartupDiagnostics.logError("smoke_test", "SMOKE_TEST_FAILED", err)
                    exitProcess(2)
                }
                return@LaunchedEffect
            }
            reloadThreatDatabase(force = false)
            if (updateSettings.autoCheckOnLaunch) {
                runCatching {
                    gitHubUpdater.checkForUpdates(manual = false)
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        StartupDiagnostics.logWarn("updater", "Startup update check failed.", err)
                    }
                }
            }
        }

        // Launch CLI file arg if provided
        LaunchedEffect(initialFile) {
            if (initialFile != null) {
                analyzeFile(initialFile)
            }
        }

        // Periodic telemetry poll
        LaunchedEffect(Unit) {
            while (isActive) {
                runCatching {
                    memorySnapshot = resourceManager.refreshMemoryState()
                }.onFailure { err ->
                    StartupDiagnostics.logWarn("telemetry", "Memory telemetry refresh failed.", err)
                }
                delay(3000L)
            }
        }

        // Auto-clear transient status banner after 5s
        LaunchedEffect(statusMessage) {
            if (statusMessage != null) {
                delay(5000L)
                statusMessage = null
            }
        }

        Window(
            onCloseRequest = {
                StartupDiagnostics.markCleanShutdown()
                exitApplication()
            },
            state = windowState,
            title = "ByteLab — Reverse Engineering & Malware Workbench",
            icon = iconPainter,
            onPreviewKeyEvent = { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && (keyEvent.isCtrlPressed || keyEvent.isMetaPressed) && (keyEvent.key == Key.K || keyEvent.key == Key.P)) {
                    commandPaletteOpen = !commandPaletteOpen
                    true
                } else if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                    if (commandPaletteOpen) {
                        commandPaletteOpen = false
                        true
                    } else if (activeScreen == DesktopScreen.DECOMPILER && inspectorZenMode) {
                        inspectorZenMode = false
                        true
                    } else {
                        when (activeScreen) {
                            DesktopScreen.SEARCH -> {
                                activeScreen = DesktopScreen.DECOMPILER
                                true
                            }
                            DesktopScreen.DECOMPILER,
                            DesktopScreen.DEVICE_EXPLORER,
                            DesktopScreen.MALWARE_ANALYSIS,
                            DesktopScreen.SANDBOX_SECURITY,
                            DesktopScreen.PROMPT_COMPACTOR,
                            DesktopScreen.CODE_CONSOLE,
                            DesktopScreen.DEVTOOLS_INSPECTOR,
                            DesktopScreen.VM_MANAGER,
                            DesktopScreen.DIFF_VIEWER,
                            DesktopScreen.CALL_GRAPH,
                            DesktopScreen.GAME_ASSETS,
                            DesktopScreen.BATCH_QUEUE,
                            DesktopScreen.PROJECT_TOOLS,
                            DesktopScreen.APK_REPACK,
                            DesktopScreen.THEME_PRESETS,
                            DesktopScreen.SETTINGS -> {
                                activeScreen = DesktopScreen.WORKBENCH
                                true
                            }
                            DesktopScreen.WORKBENCH -> false
                        }
                    }
                } else {
                    false
                }
            }
        ) {
            LaunchedEffect(window) {
                StartupDiagnostics.logWindowVisible()
            }
            // Drag & Drop support anywhere in the desktop window
            DisposableEffect(window) {
                val previousTarget = window.dropTarget
                window.dropTarget = object : DropTarget() {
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
                                        deviceExplorerDir = target
                                        deviceExplorerCategory = DesktopDeviceCategory.ALL
                                        activeScreen = DesktopScreen.DEVICE_EXPLORER
                                    } else {
                                        analyzeFile(target)
                                    }
                                }
                            }
                            evt.dropComplete(true)
                        }.onFailure { err ->
                            StartupDiagnostics.logWarn("dnd", "File drop handling failed.", err)
                        }
                    }
                }
                onDispose {
                    window.dropTarget = previousTarget
                }
            }

            ByteLabDesktopTheme(
                darkTheme = isDarkResolved,
                accentColor = prefs.accentColor,
                customPrimaryHex = prefs.customPrimaryHex,
                customHeroStartHex = prefs.customHeroStartHex,
                customHeroEndHex = prefs.customHeroEndHex,
                christmasConfig = DesktopChristmasConfig(
                    active = prefs.isChristmasActive(),
                    snowEnabled = prefs.christmasSnowEnabled,
                    lightsEnabled = prefs.christmasLightsEnabled
                ),
                codeFontChoice = prefs.editorSettings.fontChoice,
                compactDensity = prefs.compactDensity,
                glassmorphismEnabled = prefs.glassmorphismEnabled
            ) {
                val snowEnabled = prefs.isChristmasActive() && prefs.christmasSnowEnabled
                val snowState = rememberDesktopSnowInteractionState()
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .observeDesktopSnowInteractions(
                            state = snowState,
                            enabled = snowEnabled
                        )
                ) {
                    val onOpenReleaseUrlAction: (com.example.core.updater.GitHubReleaseInfo) -> Unit = { rel ->
                        val url = rel.htmlUrl.ifBlank { DesktopGitHubUpdater.REPO_URL + "/releases" }
                        if (!openUrlInDesktopBrowser(url)) {
                            statusMessage = "Release page: $url"
                        }
                    }
                    val onClearAllCachesAction: () -> Unit = {
                        cacheManager.clearAll()
                        threatDbRepo.releaseCache()
                        androidContext.cacheDir.listFiles()?.forEach { child ->
                            if (child.name == "decompiled_media") child.deleteRecursively()
                        }
                        memorySnapshot = resourceManager.refreshMemoryState()
                        statusMessage = "LRU, extracted media, and Threat DB caches cleared."
                    }

                    AnimatedContent(
                        targetState = activeScreen,
                        transitionSpec = {
                            (slideInHorizontally(tween(210, easing = FastOutSlowInEasing)) { it / 16 } + fadeIn(tween(180))) togetherWith
                                (slideOutHorizontally(tween(160, easing = FastOutSlowInEasing)) { -it / 20 } + fadeOut(tween(140)))
                        },
                        label = "desktop_screen_transition",
                        modifier = Modifier.fillMaxSize()
                    ) { currentScreen ->
                    when (currentScreen) {
                        DesktopScreen.WORKBENCH -> {
                            DesktopExperimentalWorkbenchScreen(
                                recentProjects = recentProjects,
                                activeBundle = activeBundle,
                                memorySnapshot = memorySnapshot,
                                progress = progress,
                                nativeCoreAvailable = NativeBridge.isAvailable,
                                activeScanReport = activeScanReport,
                                updateState = updateState,
                                fileSizeUnit = prefs.fileSizeUnit,
                                pinnedProjectIds = prefs.pinnedProjectIds,
                                recentFiles = prefs.recentFilePaths,
                                onOpenFileDialog = { chooseAndAnalyzeFile(window) },
                                onOpenDeviceExplorer = { category ->
                                    deviceExplorerCategory = category ?: DesktopDeviceCategory.ALL
                                    activeScreen = DesktopScreen.DEVICE_EXPLORER
                                },
                                onOpenDownloads = {
                                    val home = File(System.getProperty("user.home", "."))
                                    val dl = File(home, "Downloads")
                                    deviceExplorerDir = if (dl.exists() && dl.isDirectory) dl else home
                                    deviceExplorerCategory = DesktopDeviceCategory.ALL
                                    activeScreen = DesktopScreen.DEVICE_EXPLORER
                                },
                                onOpenDecompiler = { filter ->
                                    if (activeBundle == null) {
                                        statusMessage = "Open or drop a file first to inspect it in the Decompiler."
                                        chooseAndAnalyzeFile(window)
                                    } else {
                                        decompilerFilter = filter
                                        activeScreen = DesktopScreen.DECOMPILER
                                    }
                                },
                                onOpenSearch = {
                                    if (activeBundle == null) {
                                        statusMessage = "Open a file first to search its symbols."
                                    } else {
                                        searchInitialQuery = ""
                                        activeScreen = DesktopScreen.SEARCH
                                    }
                                },
                                onOpenMalwareAnalysis = {
                                    malwareInitialTab = 0
                                    activeScreen = DesktopScreen.MALWARE_ANALYSIS
                                },
                                onOpenSandboxSecurity = {
                                    activeScreen = DesktopScreen.SANDBOX_SECURITY
                                },
                                onOpenSettings = {
                                    activeScreen = DesktopScreen.SETTINGS
                                },
                                onOpenCommandPalette = { commandPaletteOpen = true },
                                onTogglePinProject = { pid ->
                                    val next = prefs.pinnedProjectIds.toMutableSet()
                                    if (!next.add(pid)) next.remove(pid)
                                    persistPrefs(prefs.copy(pinnedProjectIds = next))
                                },
                                onSelectRecentProject = { recent ->
                                    val f = File(recent.archivePath)
                                    if (f.exists() && f.isFile) {
                                        analyzeFile(f)
                                    } else {
                                        statusMessage = "File missing: ${recent.archivePath}"
                                    }
                                },
                                onDeleteRecentProject = { recent ->
                                    saveRecentList(recentProjects.filterNot { it.projectId == recent.projectId })
                                    statusMessage = "Removed ${recent.displayName} from recent workspaces."
                                },
                                onClearCaches = onClearAllCachesAction,
                                onRefreshTelemetry = {
                                    memorySnapshot = resourceManager.refreshMemoryState()
                                    statusMessage = "Memory telemetry refreshed."
                                },
                                onOpenRuntimeModal = {
                                    memorySnapshot = resourceManager.refreshMemoryState()
                                    runtimeModalOpen = true
                                },
                                onCancelAnalysis = {
                                    activeAnalysisJob?.cancel()
                                    activeAnalysisJob = null
                                    progress = AnalysisProgress.Idle
                                },
                                onDismissProgress = {
                                    progress = AnalysisProgress.Idle
                                },
                                onCheckUpdates = {
                                    scope.launch { gitHubUpdater.checkForUpdates(manual = true) }
                                },
                                onDownloadUpdate = { rel ->
                                    scope.launch { gitHubUpdater.downloadAndVerifyRelease(rel) }
                                },
                                onCancelDownload = { gitHubUpdater.cancelDownload() },
                                onDismissUpdateBanner = { tag -> gitHubUpdater.dismissBanner(tag) },
                                onOpenVerifiedFolder = { path ->
                                    if (!revealFileInDesktopExplorer(path)) {
                                        statusMessage = "Verified package saved at: $path"
                                    }
                                },
                                onOpenReleasePage = onOpenReleaseUrlAction,
                                onOpenPromptCompactor = { activeScreen = DesktopScreen.PROMPT_COMPACTOR },
                                onOpenCodeConsole = { activeScreen = DesktopScreen.CODE_CONSOLE },
                                onOpenDevToolsInspector = { activeScreen = DesktopScreen.DEVTOOLS_INSPECTOR },
                                onOpenVmManager = { activeScreen = DesktopScreen.VM_MANAGER },
                                onOpenDiffViewer = { activeScreen = DesktopScreen.DIFF_VIEWER },
                                onOpenCallGraph = { activeScreen = DesktopScreen.CALL_GRAPH },
                                onOpenGameAssets = { activeScreen = DesktopScreen.GAME_ASSETS },
                                onOpenBatchQueue = { activeScreen = DesktopScreen.BATCH_QUEUE },
                                onOpenProjectTools = { tab ->
                                    projectToolsInitialTab = tab
                                    activeScreen = if (tab == 3) DesktopScreen.APK_REPACK else DesktopScreen.PROJECT_TOOLS
                                },
                                onOpenThemeStudio = { activeScreen = DesktopScreen.THEME_PRESETS },
                                onOpenRecentFile = { label ->
                                    if (activeBundle == null) {
                                        statusMessage = "Open a workspace first to jump to ${label.substringBefore(" (")}."
                                    } else {
                                        searchInitialQuery = label.substringBefore(" (").substringBefore('.')
                                        activeScreen = DesktopScreen.SEARCH
                                    }
                                },
                                onToggleCompactDensity = {
                                    persistPrefs(prefs.copy(compactDensity = !prefs.compactDensity))
                                }
                            )
                        }

                        DesktopScreen.DEVICE_EXPLORER -> {
                            DesktopDeviceExplorerScreen(
                                currentDir = deviceExplorerDir,
                                workspacesDir = workspacesDir,
                                initialCategory = deviceExplorerCategory,
                                onDirChanged = { deviceExplorerDir = it },
                                onBackHome = { activeScreen = DesktopScreen.WORKBENCH },
                                onDecompileFile = { file -> analyzeFile(file) },
                                onStatusMessage = { msg -> statusMessage = msg }
                            )
                        }

                        DesktopScreen.DECOMPILER -> {
                            DesktopDecompilerScreen(
                                bundle = activeBundle,
                                initialFilter = decompilerFilter,
                                inspectorState = inspectorState,
                                entryTimestampsMs = entryTimestampsMs,
                                editorSettings = prefs.editorSettings,
                                openTabs = openInspectorTabs,
                                onSelectTab = { selectInspectorTab(it) },
                                onCloseTab = { closeInspectorTab(it) },
                                inspectorZenMode = inspectorZenMode,
                                onInspectorZenModeChange = { inspectorZenMode = it },
                                onBackHome = { activeScreen = DesktopScreen.WORKBENCH },
                                onOpenSearch = { q ->
                                    searchInitialQuery = q
                                    activeScreen = DesktopScreen.SEARCH
                                },
                                onOpenMalwareAnalysis = {
                                    malwareInitialTab = 0
                                    activeScreen = DesktopScreen.MALWARE_ANALYSIS
                                },
                                onOpenSettings = {
                                    activeScreen = DesktopScreen.SETTINGS
                                },
                                onExportZip = { exportActiveWorkspaceZip(window) },
                                onSelectNode = { node -> selectNode(node) },
                                onSelectBackend = { backend ->
                                    inspectorState.node?.let { current ->
                                        selectNode(current, backend)
                                    }
                                },
                                onSaveOutputAs = { out -> saveOutputAs(out, window) },
                                onStatusMessage = { msg -> statusMessage = msg },
                                onCompareInDiff = { title, code ->
                                    if (diffLeftText.isBlank()) {
                                        updateSideBySideDiffInputs(title, code, diffRightTitle, diffRightText)
                                    } else {
                                        updateSideBySideDiffInputs(diffLeftTitle, diffLeftText, title, code)
                                    }
                                    activeScreen = DesktopScreen.DIFF_VIEWER
                                }
                            )
                        }

                        DesktopScreen.SEARCH -> {
                            DesktopSearchScreen(
                                bundle = activeBundle,
                                initialQuery = searchInitialQuery,
                                onBack = {
                                    activeScreen = if (activeBundle != null) DesktopScreen.DECOMPILER else DesktopScreen.WORKBENCH
                                },
                                onOpenNode = { node ->
                                    activeScreen = DesktopScreen.DECOMPILER
                                    selectNode(node)
                                }
                            )
                        }

                        DesktopScreen.MALWARE_ANALYSIS -> {
                            DesktopMalwareAnalysisScreen(
                                activeReport = activeScanReport,
                                scanHistory = scanHistory,
                                isScanning = isMalwareScanning,
                                hasActiveProject = activeBundle != null,
                                threatDbModules = threatDbModules,
                                threatDbSummaries = threatDbSummaries,
                                selectedThreatDetail = selectedThreatDetail,
                                initialTab = malwareInitialTab,
                                onBack = { activeScreen = DesktopScreen.WORKBENCH },
                                onRescanActiveProject = {
                                    val b = activeBundle
                                    if (b == null) statusMessage = "Open a file first to scan."
                                    else runMalwareScan(b, announceToast = true)
                                },
                                onSelectHistoryReport = { r -> activeScanReport = r },
                                onDeleteHistoryReport = { id ->
                                    val next = scanHistory.filterNot { it.scanId == id }
                                    scanHistory = next
                                    malwareHistoryStore.saveAll(next)
                                    if (activeScanReport?.scanId == id) {
                                        activeScanReport = next.firstOrNull()
                                    }
                                },
                                onClearHistory = {
                                    scanHistory = emptyList()
                                    malwareHistoryStore.saveAll(emptyList())
                                    activeScanReport = null
                                },
                                onInspectRuleDetail = { summary ->
                                    scope.launch(Dispatchers.IO) {
                                        val detail = threatDbRepo.loadEntryDetail(summary)
                                        withContext(Dispatchers.Main) {
                                            selectedThreatDetail = detail
                                        }
                                    }
                                },
                                onDismissRuleDetail = { selectedThreatDetail = null },
                                onReloadDatabase = { reloadThreatDatabase(force = true) },
                                onOpenSandbox = { activeScreen = DesktopScreen.SANDBOX_SECURITY }
                            )
                        }

                        DesktopScreen.SANDBOX_SECURITY -> {
                            DesktopSandboxScreen(
                                config = sandboxConfig,
                                auditLog = sandboxAuditLog,
                                lastInspection = lastSandboxInspection,
                                lastDynamicTrace = lastDynamicTrace,
                                onBack = { activeScreen = DesktopScreen.WORKBENCH },
                                onUpdateConfig = { cfg -> sandboxManager.updateConfig(cfg) },
                                onInspectActiveSample = {
                                    val target = activeArchiveFile
                                    if (target == null || !target.exists()) {
                                        statusMessage = "Open a binary or archive first to re-inspect."
                                    } else {
                                        scope.launch {
                                            lastSandboxInspection = sandboxManager.inspectFileBounded(target)
                                            statusMessage = "Bounded sandbox inspection completed for ${target.name}."
                                        }
                                    }
                                },
                                onRunDisposableTrace = {
                                    val target = activeArchiveFile
                                    if (target == null || !target.exists()) {
                                        statusMessage = "Open a binary or archive first to run a dry-trace."
                                    } else {
                                        scope.launch {
                                            val res = sandboxManager.runDisposableTraceIfAuthorized(target)
                                            res.onSuccess { tr ->
                                                lastDynamicTrace = tr
                                                statusMessage = "Dry-trace complete (${tr.observedBehaviorEvents.size} observation(s))."
                                            }.onFailure { ex ->
                                                statusMessage = ex.message ?: "Dry-trace blocked by policy."
                                            }
                                        }
                                    }
                                },
                                onClearAuditLog = {
                                    sandboxManager.clearAuditLog()
                                    statusMessage = "Sandbox audit log cleared."
                                }
                            )
                        }

                        DesktopScreen.SETTINGS -> {
                            DesktopSettingsScreen(
                                prefs = prefs,
                                isDarkResolved = isDarkResolved,
                                sandboxConfig = sandboxConfig,
                                sandboxAuditCount = sandboxAuditLog.size,
                                threatDbModules = threatDbModules,
                                threatDbRuleCount = threatDbSummaries.size,
                                updateSettings = updateSettings,
                                updateState = updateState,
                                updateHistory = updateHistory,
                                onBack = { activeScreen = DesktopScreen.WORKBENCH },
                                onUpdatePrefs = { updated -> persistPrefs(updated) },
                                onUpdateSandboxConfig = { cfg -> sandboxManager.updateConfig(cfg) },
                                onOpenMalwareAnalysis = { tab ->
                                    malwareInitialTab = tab
                                    activeScreen = DesktopScreen.MALWARE_ANALYSIS
                                },
                                onOpenSandboxSecurity = { activeScreen = DesktopScreen.SANDBOX_SECURITY },
                                onOpenRuntimeModal = {
                                    memorySnapshot = resourceManager.refreshMemoryState()
                                    runtimeModalOpen = true
                                },
                                onClearCaches = onClearAllCachesAction,
                                onReloadThreatDb = { reloadThreatDatabase(force = true) },
                                onUpdateUpdateSettings = { s -> gitHubUpdater.updateSettings(s) },
                                onCheckUpdates = {
                                    scope.launch { gitHubUpdater.checkForUpdates(manual = true) }
                                },
                                onDownloadUpdate = { rel ->
                                    scope.launch { gitHubUpdater.downloadAndVerifyRelease(rel) }
                                },
                                onCancelUpdateDownload = { gitHubUpdater.cancelDownload() },
                                onDismissUpdateBanner = { tag -> gitHubUpdater.dismissBanner(tag) },
                                onOpenVerifiedFolder = { path ->
                                    if (!revealFileInDesktopExplorer(path)) {
                                        statusMessage = "Verified package saved at: $path"
                                    }
                                },
                                onOpenReleasePage = onOpenReleaseUrlAction,
                                onOpenRepositoryUrl = {
                                    if (!openUrlInDesktopBrowser(DesktopGitHubUpdater.REPO_URL)) {
                                        statusMessage = "GitHub: ${DesktopGitHubUpdater.REPO_URL}"
                                    }
                                },
                                onOpenThemeStudio = { activeScreen = DesktopScreen.THEME_PRESETS }
                            )
                        }

                        DesktopScreen.PROMPT_COMPACTOR -> {
                            DesktopPromptCompactorScreen(
                                onBack = { activeScreen = DesktopScreen.WORKBENCH },
                                onToast = { msg -> statusMessage = msg }
                            )
                        }

                        DesktopScreen.CODE_CONSOLE -> {
                            DesktopCodeConsoleScreen(
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }

                        DesktopScreen.DEVTOOLS_INSPECTOR -> {
                            DesktopDevToolsScreen(
                                activeProjectPath = activeBundle?.workspacePath,
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }

                        DesktopScreen.VM_MANAGER -> {
                            DesktopVmManagerScreen(
                                onBack = { activeScreen = DesktopScreen.WORKBENCH },
                                onToast = { msg -> statusMessage = msg }
                            )
                        }

                        DesktopScreen.DIFF_VIEWER -> {
                            DesktopDiffScreen(
                                leftTitle = diffLeftTitle,
                                rightTitle = diffRightTitle,
                                leftText = diffLeftText,
                                rightText = diffRightText,
                                sideBySideResult = sideBySideDiffResult,
                                packageReport = packageDiffReport,
                                isDiffRunning = isDiffRunning,
                                hasActiveBundle = activeBundle != null,
                                onUpdateInputs = { lt, lx, rt, rx -> updateSideBySideDiffInputs(lt, lx, rt, rx) },
                                onPickLeftArchive = { pickPackageForDiff(isLeft = true, owner = window) },
                                onPickRightArchive = { pickPackageForDiff(isLeft = false, owner = window) },
                                onInspectEntryDiff = { entryPath ->
                                    val lf = lastLeftDiffFile ?: return@DesktopDiffScreen
                                    val rf = lastRightDiffFile ?: return@DesktopDiffScreen
                                    scope.launch(Dispatchers.IO) {
                                        val lt = PackageDiffEngine.readEntryTextForDiff(lf, entryPath)
                                        val rt = PackageDiffEngine.readEntryTextForDiff(rf, entryPath)
                                        withContext(Dispatchers.Main) {
                                            updateSideBySideDiffInputs("${lf.name}:$entryPath", lt, "${rf.name}:$entryPath", rt)
                                        }
                                    }
                                },
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }

                        DesktopScreen.CALL_GRAPH -> {
                            DesktopCallGraphXrefScreen(
                                activeProjectName = activeBundle?.displayName,
                                callGraph = callGraphResult,
                                nativeXref = nativeXrefReport,
                                isLoading = isAnalyzingCallGraph,
                                onLoadCallGraph = { loadCallGraphForActiveBundle() },
                                onLoadNativeXref = { scanNativeXrefsForActiveBundle() },
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }

                        DesktopScreen.GAME_ASSETS,
                        DesktopScreen.BATCH_QUEUE -> {
                            DesktopBatchAndGameScreen(
                                initialTab = if (activeScreen == DesktopScreen.BATCH_QUEUE) 1 else 0,
                                activeProjectName = activeBundle?.displayName,
                                assetCatalog = gameAssetCatalog,
                                isInspectingAssets = isInspectingAssets,
                                batchQueue = batchQueue,
                                isBatchRunning = isBatchRunning,
                                onScanAssets = { scanGameAssetsForActiveBundle() },
                                onEnqueueFiles = { enqueueBatchFiles(window) },
                                onClearCompletedBatch = {
                                    batchQueue = batchQueue.filter { it.status == BatchJobStatus.QUEUED || it.status == BatchJobStatus.RUNNING }
                                },
                                onOpenBatchResult = { pid ->
                                    val recent = recentProjects.firstOrNull { it.projectId == pid }
                                    if (recent != null) analyzeFile(File(recent.archivePath))
                                },
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }

                        DesktopScreen.PROJECT_TOOLS,
                        DesktopScreen.APK_REPACK -> {
                            DesktopProjectToolsAndRepackScreen(
                                initialTab = if (activeScreen == DesktopScreen.APK_REPACK) 3 else projectToolsInitialTab,
                                activeProjectName = activeBundle?.displayName,
                                isRunningTool = isRunningProjectTool,
                                regexReport = regexReport,
                                dependencyGroups = dependencyGroups,
                                extractedIndicators = extractedIndicators,
                                repackResult = repackResult,
                                isRepacking = isRepacking,
                                onRunRegexSearch = { pat, rep, ic -> runProjectRegexSearch(pat, rep, ic) },
                                onLoadDependencies = { loadProjectDependencies() },
                                onExtractEndpoints = { extractActiveEndpointsAndSecrets() },
                                onRunRepackSign = { path, body -> runDesktopRepackAndSign(path, body) },
                                onExportSignedApk = { saveRepackedApkAs(window) },
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }

                        DesktopScreen.THEME_PRESETS -> {
                            DesktopThemeStudioScreen(
                                prefs = prefs,
                                onApplyPreset = { applyThemePreset(it) },
                                onSavePreset = { preset ->
                                    val next = listOf(preset) + prefs.savedThemePresets.filterNot { it.id == preset.id }
                                    persistPrefs(prefs.copy(savedThemePresets = next))
                                    applyThemePreset(preset)
                                },
                                onDeletePreset = { id ->
                                    persistPrefs(prefs.copy(savedThemePresets = prefs.savedThemePresets.filterNot { it.id == id }))
                                },
                                onImportPresetJson = { raw ->
                                    val decoded = ThemePresetCodec.importPresetJson(raw).getOrNull()
                                    if (decoded != null) {
                                        val next = listOf(decoded) + prefs.savedThemePresets.filterNot { it.id == decoded.id }
                                        persistPrefs(prefs.copy(savedThemePresets = next))
                                        applyThemePreset(decoded)
                                        true
                                    } else false
                                },
                                onToast = { msg -> statusMessage = msg },
                                onBack = { activeScreen = DesktopScreen.WORKBENCH }
                            )
                        }
                    }
                    }

                    if (commandPaletteOpen) {
                        val paletteActions = remember(activeBundle?.projectId) {
                            listOf(
                                DesktopCommandPaletteAction("tool_diff", "Split & Package Diff", "Compare code side-by-side or diff APK/ZIP builds", "Tool", Icons.Rounded.CompareArrows) { activeScreen = DesktopScreen.DIFF_VIEWER },
                                DesktopCommandPaletteAction("tool_cg", "Call Graph & Native Xrefs", "Explore caller/callee edges & binary xrefs", "Tool", Icons.Rounded.AccountTree) { activeScreen = DesktopScreen.CALL_GRAPH },
                                DesktopCommandPaletteAction("tool_game", "Game Asset Browser", "Inspect UnityFS, IL2CPP metadata & Godot .pck", "Tool", Icons.Rounded.SportsEsports) { activeScreen = DesktopScreen.GAME_ASSETS },
                                DesktopCommandPaletteAction("tool_batch", "Batch Decompile Queue", "Queue multiple files sequentially", "Tool", Icons.Rounded.Archive) { activeScreen = DesktopScreen.BATCH_QUEUE },
                                DesktopCommandPaletteAction("tool_regex", "Regex Find & Replace", "Search & preview regex replacements", "Tool", Icons.Rounded.FindReplace) { projectToolsInitialTab = 0; activeScreen = DesktopScreen.PROJECT_TOOLS },
                                DesktopCommandPaletteAction("tool_secrets", "Endpoints & Secret Extractor", "Extract URLs, WebSockets, IPv4 & API keys", "Tool", Icons.Rounded.VpnKey) { projectToolsInitialTab = 2; activeScreen = DesktopScreen.PROJECT_TOOLS },
                                DesktopCommandPaletteAction("tool_repack", "APK Repack & Debug Signer", "Patch entries, repack & debug-sign", "Tool", Icons.Rounded.Build) { activeScreen = DesktopScreen.APK_REPACK },
                                DesktopCommandPaletteAction("tool_theme", "Theme & Preset Studio", "Custom accent hex, code fonts & JSON presets", "Tool", Icons.Rounded.Palette) { activeScreen = DesktopScreen.THEME_PRESETS },
                                DesktopCommandPaletteAction("tool_console", "Code Console", "Execute supported languages & view output", "Tool", Icons.Rounded.Terminal) { activeScreen = DesktopScreen.CODE_CONSOLE },
                                DesktopCommandPaletteAction("tool_vm", "VM Lab", "Manage virtual machines & ISOs", "Tool", Icons.Rounded.Computer) { activeScreen = DesktopScreen.VM_MANAGER },
                                DesktopCommandPaletteAction("tool_settings", "Settings", "Theme, Holiday decor, security & updates", "Tool", Icons.Rounded.Settings) { activeScreen = DesktopScreen.SETTINGS }
                            )
                        }
                        DesktopCommandPaletteDialog(
                            recentProjects = recentProjects,
                            pinnedProjectIds = prefs.pinnedProjectIds,
                            recentFiles = prefs.recentFilePaths,
                            toolActions = paletteActions,
                            onSelectProject = { proj ->
                                val f = File(proj.archivePath)
                                if (f.exists()) analyzeFile(f) else statusMessage = "File missing: ${proj.archivePath}"
                            },
                            onOpenSymbolSearch = { q ->
                                if (activeBundle == null) statusMessage = "Open a workspace first to search symbols."
                                else {
                                    searchInitialQuery = q
                                    activeScreen = DesktopScreen.SEARCH
                                }
                            },
                            onDismiss = { commandPaletteOpen = false }
                        )
                    }

                    DesktopChristmasSnowOverlay(
                        enabled = snowEnabled,
                        darkTheme = isDarkResolved,
                        interactionState = snowState
                    )

                    DesktopNewYearConfettiOverlay(
                        enabled = prefs.isNewYearActive() && prefs.newYearConfettiEnabled,
                        darkTheme = isDarkResolved
                    )

                    // Floating Toast / Status Pill
                    AnimatedVisibility(
                        visible = statusMessage != null,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 18.dp, start = 20.dp, end = 20.dp)
                    ) {
                        statusMessage?.let { msg ->
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = MaterialTheme.colorScheme.inverseSurface,
                                shadowElevation = 6.dp
                            ) {
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = 680.dp)
                                        .padding(horizontal = 16.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Text(
                                        text = msg,
                                        color = MaterialTheme.colorScheme.inverseOnSurface,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Dismiss",
                                        tint = MaterialTheme.colorScheme.inverseOnSurface.copy(alpha = 0.7f),
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clickable { statusMessage = null }
                                    )
                                }
                            }
                        }
                    }

                    // Runtime & Native Core Telemetry Modal
                    if (runtimeModalOpen) {
                        DesktopRuntimeTelemetryDialog(
                            snapshot = memorySnapshot,
                            nativeCoreAvailable = NativeBridge.isAvailable,
                            workspacesDir = workspacesDir,
                            onDismiss = { runtimeModalOpen = false },
                            onRefresh = { memorySnapshot = resourceManager.refreshMemoryState() },
                            onTrimCaches = {
                                resourceManager.onTrimMemory(80)
                                memorySnapshot = resourceManager.refreshMemoryState()
                                statusMessage = "Memory caches trimmed."
                            },
                            onClearCaches = {
                                cacheManager.clearAll()
                                memorySnapshot = resourceManager.refreshMemoryState()
                                statusMessage = "All engine caches cleared."
                            }
                        )
                    }
                }
            }
        }
    }
    } catch (t: Throwable) {
        StartupDiagnostics.logError("main", "Fatal error during ByteLab desktop startup/runtime.", t)
        if (!smokeTestMode) {
            StartupDiagnostics.showFatalErrorDialog("main", t)
        }
        exitProcess(1)
    }
}

@Composable
private fun DesktopRuntimeTelemetryDialog(
    snapshot: MemorySnapshot,
    nativeCoreAvailable: Boolean,
    workspacesDir: File,
    onDismiss: () -> Unit,
    onRefresh: () -> Unit,
    onTrimCaches: () -> Unit,
    onClearCaches: () -> Unit
) {
    val heapFraction = if (snapshot.jvmMaxMb > 0L) {
        (snapshot.jvmUsedMb.toFloat() / snapshot.jvmMaxMb.toFloat()).coerceIn(0f, 1f)
    } else 0f
    val tierColor = when (snapshot.tier) {
        MemoryTier.NORMAL -> ProvenanceEmerald
        MemoryTier.CONSTRAINED -> MaterialTheme.colorScheme.secondary
        MemoryTier.CRITICAL -> MaterialTheme.colorScheme.error
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Speed,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text("Runtime & Native Core", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            }
        },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("JVM Heap Footprint", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                "${snapshot.jvmUsedMb} / ${snapshot.jvmMaxMb} MB",
                                style = MaterialTheme.typography.labelMedium,
                                color = tierColor,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        LinearProgressIndicator(
                            progress = { heapFraction },
                            modifier = Modifier.fillMaxWidth().height(8.dp),
                            color = tierColor,
                            trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Tier: ${snapshot.tier.label}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("Concurrency: ${snapshot.maxConcurrency}x", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(Icons.Rounded.Memory, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                                Text("Bounded LRU Cache", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            }
                            Text(
                                "${snapshot.cacheUsedKb} / ${snapshot.cacheLimitKb} KB",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Text(
                            "Cache hits: ${snapshot.cacheHits} • Misses: ${snapshot.cacheMisses}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(
                                Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                                tint = if (nativeCoreAvailable) ProvenanceEmerald else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = if (nativeCoreAvailable) "Native C++/Rust Core: Active" else "Pure Kotlin Decompiler Engine (C++/PE Deobf + DEX + IL + IPA)",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            text = "Skiko Render API: ${System.getProperty("skiko.renderApi", "AUTO")}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "Workspaces: ${workspacesDir.absolutePath}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(onClick = onRefresh, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(6.dp))
                        Text("Refresh")
                    }
                    OutlinedButton(onClick = onTrimCaches, modifier = Modifier.weight(1f)) {
                        Text("Trim RAM")
                    }
                    OutlinedButton(onClick = onClearCaches, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.size(4.dp))
                        Text("Clear")
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}
