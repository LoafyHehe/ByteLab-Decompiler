package com.example.desktop

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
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
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VerifiedUser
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
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MemoryTier
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.engine.WorkspacePaths
import com.example.core.nativecore.NativeBridge
import com.example.desktop.ui.ByteLabDesktopTheme
import com.example.desktop.ui.DesktopDecompilerScreen
import com.example.desktop.ui.DesktopDeviceCategory
import com.example.desktop.ui.DesktopDeviceExplorerScreen
import com.example.desktop.ui.DesktopInspectorState
import com.example.desktop.ui.DesktopPreferences
import com.example.desktop.ui.DesktopScreen
import com.example.desktop.ui.DesktopSearchScreen
import com.example.desktop.ui.DesktopWorkbenchScreen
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
import java.awt.FileDialog
import java.awt.Frame
import java.awt.datatransfer.DataFlavor
import java.awt.dnd.DnDConstants
import java.awt.dnd.DropTarget
import java.awt.dnd.DropTargetDropEvent
import java.io.File
import java.util.UUID
import javax.imageio.ImageIO
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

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
        object {}.javaClass.classLoader?.getResourceAsStream("icons/bytelab.png")?.use { inp ->
            ImageIO.read(inp)?.toComposeImageBitmap()?.let { BitmapPainter(it) }
        }
    }.getOrNull()
}

fun main(args: Array<String>) {
    // Essential for Winlator / Wine and older Windows GPUs:
    // default Skiko to software rendering unless the user explicitly opts into "--gpu".
    if (!args.contains("--gpu") && System.getProperty("skiko.renderApi").isNullOrBlank()) {
        System.setProperty("skiko.renderApi", "SOFTWARE")
    }
    System.setProperty("sun.java2d.d3d", "false")
    System.setProperty("sun.java2d.noddraw", "true")

    val initialFile = args.firstOrNull { !it.startsWith("--") }
        ?.let { File(it) }
        ?.takeIf { it.exists() && it.isFile }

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
    }.getOrDefault(DesktopPreferences())

    val initialRecent = runCatching {
        if (recentStoreFile.exists()) {
            json.decodeFromString<List<RecentDesktopProject>>(recentStoreFile.readText(Charsets.UTF_8))
                .filter { File(it.archivePath).exists() }
        } else emptyList()
    }.getOrDefault(emptyList())

    val iconPainter = loadWindowIconPainter()

    application {
        val windowState = rememberWindowState(
            width = 1280.dp,
            height = 840.dp,
            position = WindowPosition(Alignment.Center)
        )

        var activeScreen by remember { mutableStateOf(DesktopScreen.WORKBENCH) }
        var darkTheme by remember { mutableStateOf(initialPrefs.darkTheme) }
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
        var memorySnapshot by remember { mutableStateOf(resourceManager.refreshMemoryState()) }
        var runtimeModalOpen by remember { mutableStateOf(false) }
        var statusMessage by remember { mutableStateOf<String?>(null) }

        val scope = rememberCoroutineScope()
        var activeAnalysisJob by remember { mutableStateOf<Job?>(null) }
        var activeNodeJob by remember { mutableStateOf<Job?>(null) }

        fun persistPrefs(dark: Boolean) {
            runCatching {
                prefsFile.parentFile?.mkdirs()
                prefsFile.writeText(json.encodeToString(DesktopPreferences(darkTheme = dark)), Charsets.UTF_8)
            }
        }

        fun saveRecentList(updated: List<RecentDesktopProject>) {
            recentProjects = updated
            runCatching {
                recentStoreFile.parentFile?.mkdirs()
                recentStoreFile.writeText(json.encodeToString(updated), Charsets.UTF_8)
            }
        }

        fun selectNode(node: ReconstructedNode, requestedBackend: BackendType? = null) {
            val bundle = activeBundle ?: return
            if (node.kind == NodeKind.FOLDER) return
            val archiveFile = File(bundle.workspacePath)
            val tempDexDir = WorkspacePaths.tempDexDir(androidContext.filesDir, bundle.projectId)

            activeNodeJob?.cancel()
            val isImage = ExplorerOrganizer.isImageNode(node)
            inspectorState = DesktopInspectorState(
                node = node,
                output = null,
                activeBackend = requestedBackend ?: node.recommendedBackend,
                isLoading = true,
                error = null,
                extractedMediaFile = null,
                isImagePreview = isImage
            )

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
                        requestedBackend = requestedBackend,
                        projectMetaJson = bundle.metadataJson
                    )
                }

                withContext(Dispatchers.Main) {
                    outputResult.onSuccess { out ->
                        inspectorState = DesktopInspectorState(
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
                        memorySnapshot = resourceManager.refreshMemoryState()
                    }.onFailure { err ->
                        if (err !is CancellationException) {
                            inspectorState = DesktopInspectorState(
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
                        }
                    }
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
            progress = AnalysisProgress.Working("Preparing", "Streaming ${file.name}…", 0.05f)

            activeAnalysisJob = scope.launch(Dispatchers.IO) {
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

        // Launch CLI file arg if provided
        LaunchedEffect(initialFile) {
            if (initialFile != null) {
                analyzeFile(initialFile)
            }
        }

        // Periodic telemetry poll
        LaunchedEffect(Unit) {
            while (isActive) {
                memorySnapshot = resourceManager.refreshMemoryState()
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
            onCloseRequest = ::exitApplication,
            state = windowState,
            title = "ByteLab — File Explorer & Reverse Engineering Suite",
            icon = iconPainter,
            onPreviewKeyEvent = { keyEvent ->
                if (keyEvent.type == KeyEventType.KeyDown && keyEvent.key == Key.Escape) {
                    when (activeScreen) {
                        DesktopScreen.SEARCH -> {
                            activeScreen = DesktopScreen.DECOMPILER
                            true
                        }
                        DesktopScreen.DECOMPILER, DesktopScreen.DEVICE_EXPLORER -> {
                            activeScreen = DesktopScreen.WORKBENCH
                            true
                        }
                        DesktopScreen.WORKBENCH -> false
                    }
                } else {
                    false
                }
            }
        ) {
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
                        }
                    }
                }
                onDispose {
                    window.dropTarget = previousTarget
                }
            }

            ByteLabDesktopTheme(darkTheme = darkTheme) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    when (activeScreen) {
                        DesktopScreen.WORKBENCH -> {
                            DesktopWorkbenchScreen(
                                recentProjects = recentProjects,
                                activeBundle = activeBundle,
                                memorySnapshot = memorySnapshot,
                                progress = progress,
                                nativeCoreAvailable = NativeBridge.isAvailable,
                                darkTheme = darkTheme,
                                onToggleTheme = {
                                    val next = !darkTheme
                                    darkTheme = next
                                    persistPrefs(next)
                                },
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
                                onExportActiveZip = { exportActiveWorkspaceZip(window) },
                                onClearCaches = {
                                    cacheManager.clearAll()
                                    androidContext.cacheDir.listFiles()?.forEach { child ->
                                        if (child.name == "decompiled_media") child.deleteRecursively()
                                    }
                                    memorySnapshot = resourceManager.refreshMemoryState()
                                    statusMessage = "LRU & extracted media caches cleared."
                                },
                                onSimulateTrim = {
                                    resourceManager.onTrimMemory(80)
                                    memorySnapshot = resourceManager.refreshMemoryState()
                                    statusMessage = "Trimmed caches to low-memory profile."
                                },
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
                                onBackHome = { activeScreen = DesktopScreen.WORKBENCH },
                                onOpenSearch = { q ->
                                    searchInitialQuery = q
                                    activeScreen = DesktopScreen.SEARCH
                                },
                                onExportZip = { exportActiveWorkspaceZip(window) },
                                onSelectNode = { node -> selectNode(node) },
                                onSelectBackend = { backend ->
                                    inspectorState.node?.let { current ->
                                        selectNode(current, backend)
                                    }
                                },
                                onSaveOutputAs = { out -> saveOutputAs(out, window) },
                                onStatusMessage = { msg -> statusMessage = msg }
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
                    }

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
