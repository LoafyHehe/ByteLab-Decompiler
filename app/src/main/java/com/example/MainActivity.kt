package com.example

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.core.diagnostics.CrashReporter
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.apps.InstalledAppEntry
import com.example.core.security.SecurityManager
import com.example.core.security.SignatureVerifier
import com.example.ui.screens.CodeInspectorScreen
import com.example.ui.screens.CorpusMemoryScreen
import com.example.ui.screens.DeviceFileExplorerScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.InstalledAppsScreen
import com.example.ui.screens.MediaViewerScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.StorageAnalyzerScreen
import com.example.ui.screens.WorkbenchScreen
import com.example.ui.theme.AlertRose
import com.example.ui.theme.ByteLabTheme
import com.example.ui.theme.CxIndigo
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.ByteLabViewModel
import com.example.ui.viewmodel.ExplorerFilter
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object RouteWorkbench
@Serializable data object RouteDeviceFiles
@Serializable data object RouteInstalledApps
@Serializable data object RouteMediaViewer
@Serializable data object RouteStorageAnalyzer
@Serializable data object RouteExplorer
@Serializable data object RouteSearch
@Serializable data object RouteCorpus
@Serializable data object RouteSettings
@Serializable data object RouteInspector

private const val PREFS_NAME = "bytelab_ui_prefs"
private const val KEY_DARK_THEME = "dark_theme"
private const val KEY_FILE_SIZE_UNIT = "file_size_unit"

class MainActivity : ComponentActivity() {
    private val viewModel: ByteLabViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = remember { getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }
            var isDarkTheme by remember { mutableStateOf(prefs.getBoolean(KEY_DARK_THEME, false)) }
            var fileSizeUnit by remember { mutableStateOf(prefs.getString(KEY_FILE_SIZE_UNIT, "AUTO") ?: "AUTO") }

            ByteLabTheme(darkTheme = isDarkTheme) {
                ByteLabRoot(
                    viewModel = viewModel,
                    isDarkTheme = isDarkTheme,
                    fileSizeUnit = fileSizeUnit,
                    onToggleDarkTheme = { enabled ->
                        isDarkTheme = enabled
                        prefs.edit().putBoolean(KEY_DARK_THEME, enabled).apply()
                    },
                    onCycleFileSizeUnit = {
                        val next = when (fileSizeUnit) {
                            "AUTO" -> "KB"
                            "KB" -> "MB"
                            else -> "AUTO"
                        }
                        fileSizeUnit = next
                        prefs.edit().putString(KEY_FILE_SIZE_UNIT, next).apply()
                    }
                )
            }
        }
    }
}

@Composable
private fun ByteLabRoot(
    viewModel: ByteLabViewModel,
    isDarkTheme: Boolean,
    fileSizeUnit: String,
    onToggleDarkTheme: (Boolean) -> Unit,
    onCycleFileSizeUnit: () -> Unit
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isHome = currentDest == null || currentDest.hasRoute(RouteWorkbench::class)

    // Keep system status bar icons crisp against cyan hero (Home) and light/dark top bars elsewhere
    val view = LocalView.current
    SideEffect {
        val window = (view.context as? Activity)?.window ?: return@SideEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = if (isHome) false else !isDarkTheme
        controller.isAppearanceLightNavigationBars = !isDarkTheme
    }

    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val activeProjectId by viewModel.activeProjectId.collectAsStateWithLifecycle()
    val activeProject = remember(projects, activeProjectId) {
        projects.firstOrNull { it.projectId == activeProjectId }
    }
    val memorySnapshot by viewModel.memoryState.collectAsStateWithLifecycle()
    val securityReport by viewModel.securityState.collectAsStateWithLifecycle()
    val shizukuStatus by viewModel.shizukuStatus.collectAsStateWithLifecycle()
    val sentinelBlockedMessage by viewModel.sentinelBlockedMessage.collectAsStateWithLifecycle()
    val progress by viewModel.progress.collectAsStateWithLifecycle()
    val currentFolderPath by viewModel.currentFolderPath.collectAsStateWithLifecycle()
    val explorerFilter by viewModel.explorerFilter.collectAsStateWithLifecycle()
    val explorerNodes by viewModel.explorerNodes.collectAsStateWithLifecycle()
    val explorerSortMode by viewModel.explorerSortMode.collectAsStateWithLifecycle()
    val explorerSizeFilter by viewModel.explorerSizeFilter.collectAsStateWithLifecycle()
    val explorerDateFilter by viewModel.explorerDateFilter.collectAsStateWithLifecycle()
    val explorerGroupObfuscated by viewModel.explorerGroupObfuscated.collectAsStateWithLifecycle()
    val explorerHideObfuscated by viewModel.explorerHideObfuscated.collectAsStateWithLifecycle()
    val explorerFlatFiles by viewModel.explorerFlatFiles.collectAsStateWithLifecycle()
    val explorerViewingObfuscatedGroup by viewModel.explorerViewingObfuscatedGroup.collectAsStateWithLifecycle()
    val explorerEntryTimestamps by viewModel.explorerEntryTimestamps.collectAsStateWithLifecycle()
    val isExplorerLoading by viewModel.isExplorerLoading.collectAsStateWithLifecycle()
    val inspectorState by viewModel.inspectorState.collectAsStateWithLifecycle()
    val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()
    val searchKind by viewModel.searchKind.collectAsStateWithLifecycle()
    val searchResults by viewModel.searchResults.collectAsStateWithLifecycle()
    val searchLatencyMs by viewModel.searchLatencyMs.collectAsStateWithLifecycle()
    val corpusIndex by viewModel.corpusIndex.collectAsStateWithLifecycle()
    val validationReport by viewModel.lastValidation.collectAsStateWithLifecycle()
    val benchmarkResult by viewModel.lastBenchmark.collectAsStateWithLifecycle()
    val isExporting by viewModel.isExporting.collectAsStateWithLifecycle()
    val exportProgressText by viewModel.exportProgressText.collectAsStateWithLifecycle()
    val statusMessage by viewModel.statusMessage.collectAsStateWithLifecycle()
    val deviceBrowserState by viewModel.deviceBrowserState.collectAsStateWithLifecycle()
    val installedAppsState by viewModel.installedAppsState.collectAsStateWithLifecycle()
    val activeMediaState by viewModel.activeMediaState.collectAsStateWithLifecycle()
    val storageReport by viewModel.storageReport.collectAsStateWithLifecycle()
    val isAnalyzingStorage by viewModel.isAnalyzingStorage.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.refreshAllFilesAccessStatus()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var pendingCrashReport by remember { mutableStateOf(CrashReporter.readLastCrash(context)) }
    var showSecurityDialog by remember { mutableStateOf(false) }
    var pendingSaveApp by remember { mutableStateOf<Pair<InstalledAppEntry, Boolean>?>(null) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeDocumentUri(uri)
        }
    }

    val mountTreeLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            viewModel.mountFolderTree(uri)
        }
    }

    val createZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportActiveProjectToUri(uri)
        }
    }

    val saveAppAsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val pending = pendingSaveApp
        pendingSaveApp = null
        if (uri != null && pending != null) {
            viewModel.exportInstalledAppToUri(pending.first, uri, forceBaseOnly = pending.second)
        }
    }

    LaunchedEffect(progress) {
        when (progress) {
            is AnalysisProgress.Completed -> {
                navController.navigate(RouteExplorer) { launchSingleTop = true }
            }
            is AnalysisProgress.SentinelBlocked -> {
                navController.popBackStack(RouteWorkbench, inclusive = false)
            }
            else -> Unit
        }
    }

    fun ensureProjectSelected() {
        if (activeProjectId == null && projects.isNotEmpty()) {
            viewModel.selectProject(projects.first().projectId)
        }
    }

    fun openExplorerWith(filter: ExplorerFilter?) {
        ensureProjectSelected()
        if (filter != null) {
            viewModel.setExplorerFilter(filter)
        }
        navController.navigate(RouteExplorer) { launchSingleTop = true }
    }

    // Shared Security Posture Dialog
    if (showSecurityDialog) {
        SecurityPostureDialog(
            report = securityReport,
            onDismiss = { showSecurityDialog = false },
            onRecheck = { viewModel.refreshSecurity() }
        )
    }

    // Non-dismissible self-decompilation sentinel refusal dialog
    if (sentinelBlockedMessage != null) {
        AlertDialog(
            onDismissRequest = { /* Intentionally non-dismissible */ },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            ),
            icon = { Icon(Icons.Rounded.Shield, contentDescription = null, tint = AlertRose) },
            title = { Text("Self-Inspection Blocked") },
            text = {
                Text(
                    text = sentinelBlockedMessage ?: "Sorry, ByteLab cannot decompile itself.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.acknowledgeSentinelAndReset()
                        navController.popBackStack(RouteWorkbench, inclusive = false)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRose),
                    modifier = Modifier.testTag("sentinel_return_button")
                ) {
                    Text("Return to Local")
                }
            }
        )
    }

    // On-device crash log dialog for users without ADB/USB debugging
    val crashText = pendingCrashReport
    if (crashText != null && sentinelBlockedMessage == null) {
        AlertDialog(
            onDismissRequest = {
                CrashReporter.clearLastCrash(context)
                pendingCrashReport = null
            },
            icon = { Icon(Icons.Rounded.BugReport, contentDescription = null, tint = AlertRose) },
            title = { Text("Previous Crash Log") },
            text = {
                Box(
                    modifier = Modifier
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = crashText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("ByteLab Crash Report", crashText))
                        scope.launch { snackbarHostState.showSnackbar("Crash report copied") }
                    },
                    modifier = Modifier.testTag("crash_copy_button")
                ) {
                    Text("Copy Report")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        CrashReporter.clearLastCrash(context)
                        pendingCrashReport = null
                    },
                    modifier = Modifier.testTag("crash_dismiss_button")
                ) {
                    Text("Dismiss")
                }
            }
        )
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars)
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .windowInsetsPadding(WindowInsets.navigationBars)
        ) {
            NavHost(
                navController = navController,
                startDestination = RouteWorkbench,
                enterTransition = {
                    slideInHorizontally(tween(240, easing = FastOutSlowInEasing)) { it / 6 } +
                        fadeIn(tween(220))
                },
                exitTransition = {
                    slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { -it / 10 } +
                        fadeOut(tween(180))
                },
                popEnterTransition = {
                    slideInHorizontally(tween(220, easing = FastOutSlowInEasing)) { -it / 6 } +
                        fadeIn(tween(200))
                },
                popExitTransition = {
                    slideOutHorizontally(tween(200, easing = FastOutSlowInEasing)) { it / 6 } +
                        fadeOut(tween(180))
                }
            ) {
                composable<RouteWorkbench> {
                    WorkbenchScreen(
                        projects = projects,
                        activeProjectId = activeProjectId,
                        memorySnapshot = memorySnapshot,
                        progress = progress,
                        securityReport = securityReport,
                        shizukuStatus = shizukuStatus,
                        fileSizeUnit = fileSizeUnit,
                        onOpenDocumentClick = { openDocLauncher.launch(arrayOf("*/*")) },
                        onInspectSelfClick = { viewModel.inspectSelfApk() },
                        onSelectProject = { pid ->
                            viewModel.selectProject(pid)
                            navController.navigate(RouteExplorer) { launchSingleTop = true }
                        },
                        onDeleteProject = { viewModel.deleteProject(it) },
                        onDismissProgress = { viewModel.dismissProgress() },
                        onRefreshAll = {
                            viewModel.refreshMemory()
                            viewModel.refreshSecurity()
                        },
                        onOpenSecurityDialog = { showSecurityDialog = true },
                        onRequestShizuku = { viewModel.requestShizukuPermission() },
                        onOpenExplorer = { filter -> openExplorerWith(filter) },
                        onOpenSearch = {
                            ensureProjectSelected()
                            navController.navigate(RouteSearch) { launchSingleTop = true }
                        },
                        onOpenCorpusMemory = {
                            viewModel.refreshMemory()
                            navController.navigate(RouteCorpus) { launchSingleTop = true }
                        },
                        onOpenSettings = {
                            navController.navigate(RouteSettings) { launchSingleTop = true }
                        },
                        onClearCaches = { viewModel.clearCaches() },
                        onSimulateTrim = { viewModel.simulateTrimMemory() },
                        onExportActiveZip = {
                            ensureProjectSelected()
                            val targetName = (activeProject ?: projects.firstOrNull())?.displayName
                                ?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "bytelab"
                            createZipLauncher.launch("${targetName}_reconstructed.zip")
                        },
                        onOpenDeviceExplorer = {
                            viewModel.openDeviceRoot()
                            navController.navigate(RouteDeviceFiles) { launchSingleTop = true }
                        },
                        onOpenDownloads = {
                            viewModel.openDownloadsFolder()
                            navController.navigate(RouteDeviceFiles) { launchSingleTop = true }
                        },
                        onOpenDeviceCategory = { category ->
                            viewModel.openDeviceCategory(category)
                            navController.navigate(RouteDeviceFiles) { launchSingleTop = true }
                        },
                        onOpenInstalledApps = {
                            viewModel.loadInstalledApps()
                            navController.navigate(RouteInstalledApps) { launchSingleTop = true }
                        },
                        onOpenLibrarySection = { section ->
                            viewModel.openLibrarySection(section)
                            navController.navigate(RouteDeviceFiles) { launchSingleTop = true }
                        },
                        onOpenStorageAnalyzer = {
                            viewModel.analyzeDeviceStorage()
                            navController.navigate(RouteStorageAnalyzer) { launchSingleTop = true }
                        }
                    )
                }

                composable<RouteDeviceFiles> {
                    DeviceFileExplorerScreen(
                        state = deviceBrowserState,
                        fileSizeUnit = fileSizeUnit,
                        onBackHome = { navController.popBackStack(RouteWorkbench, inclusive = false) },
                        onNavigateUp = { viewModel.navigateDeviceUp() },
                        onOpenInternalRoot = { viewModel.openDeviceRoot() },
                        onOpenDownloads = { viewModel.openDownloadsFolder() },
                        onOpenDocuments = { viewModel.openDocumentsFolder() },
                        onOpenWorkspaces = { viewModel.openAppWorkspacesFolder() },
                        onOpenMountedTree = { viewModel.openMountedTree(it) },
                        onUnmountTree = { viewModel.unmountFolderTree(it) },
                        onMountFolderRequest = { mountTreeLauncher.launch(null) },
                        onOpenSystemPicker = { openDocLauncher.launch(arrayOf("*/*")) },
                        onBreadcrumbClick = { viewModel.navigateToDeviceBreadcrumb(it) },
                        onEntryClick = { viewModel.openDeviceEntry(it) },
                        onInspectEntry = { viewModel.inspectDeviceEntry(it) },
                        onPreviewEntry = { viewModel.previewDeviceEntry(it) },
                        onDismissPreview = { viewModel.dismissDevicePreview() },
                        onCategorySelected = { viewModel.setDeviceCategoryFilter(it) },
                        onSortSelected = { viewModel.setDeviceSortMode(it) },
                        onSearchQueryChanged = { viewModel.setDeviceSearchQuery(it) },
                        onCreateFolder = { viewModel.createDeviceFolder(it) },
                        onRenameEntry = { entry, newName -> viewModel.renameDeviceEntry(entry, newName) },
                        onDeleteEntry = { viewModel.deleteDeviceEntry(it) },
                        onRefresh = { viewModel.refreshDeviceListing() },
                        onExtractEntry = { viewModel.extractDeviceArchive(it) },
                        onOpenInstalledApps = {
                            viewModel.loadInstalledApps()
                            navController.navigate(RouteInstalledApps) { launchSingleTop = true }
                        },
                        onOpenMediaEntry = { media ->
                            viewModel.openMediaEntry(media) {
                                navController.navigate(RouteMediaViewer) { launchSingleTop = true }
                            }
                        },
                        onOpenLibrarySection = { section -> viewModel.openLibrarySection(section) },
                        onOpenStorageAnalyzer = {
                            viewModel.analyzeDeviceStorage()
                            navController.navigate(RouteStorageAnalyzer) { launchSingleTop = true }
                        },
                        onGrantAllFilesAccess = {
                            runCatching { context.startActivity(DeviceFileTools.buildAllFilesAccessIntent(context)) }
                        },
                        onToggleShowHidden = { viewModel.toggleShowHiddenFiles() },
                        onToggleSelect = { viewModel.toggleEntrySelection(it) },
                        onSelectAll = { viewModel.selectAllVisible() },
                        onClearSelection = { viewModel.clearSelection() },
                        onStageClipboard = { entries, op -> viewModel.stageClipboard(entries, op) },
                        onClearClipboard = { viewModel.clearClipboard() },
                        onPasteHere = { viewModel.pasteClipboardHere() },
                        onDeleteSelected = { viewModel.deleteSelectedEntries() },
                        onCompressEntries = { entries, name -> viewModel.compressEntriesHere(entries, name) },
                        onShareEntries = { entries ->
                            val intent = DeviceFileTools.createShareIntent(context, entries)
                            if (intent != null) {
                                runCatching { context.startActivity(Intent.createChooser(intent, "Share")) }
                            }
                        },
                        onOpenExternal = { entry ->
                            val intent = DeviceFileTools.createOpenWithIntent(context, entry)
                            if (intent != null) {
                                runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
                            }
                        },
                        onToggleBookmark = { viewModel.toggleCurrentFolderBookmark() },
                        onOpenBookmark = { viewModel.openBookmark(it) },
                        onSizeFilterSelected = { viewModel.setDeviceSizeFilter(it) },
                        onDateFilterSelected = { viewModel.setDeviceDateFilter(it) },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteMediaViewer> {
                    val mediaPair = activeMediaState
                    if (mediaPair != null) {
                        MediaViewerScreen(
                            entry = mediaPair.first,
                            playlist = mediaPair.second,
                            fileSizeUnit = fileSizeUnit,
                            onBack = { navController.popBackStack() },
                            onSelectItem = { viewModel.selectActiveMediaItem(it) },
                            onShare = { entry ->
                                val intent = DeviceFileTools.createShareIntent(context, listOf(entry))
                                if (intent != null) {
                                    runCatching { context.startActivity(Intent.createChooser(intent, "Share")) }
                                }
                            },
                            onOpenExternal = { entry ->
                                val intent = DeviceFileTools.createOpenWithIntent(context, entry)
                                if (intent != null) {
                                    runCatching { context.startActivity(Intent.createChooser(intent, "Open with")) }
                                }
                            }
                        )
                    } else {
                        LaunchedEffect(Unit) { navController.popBackStack() }
                    }
                }

                composable<RouteStorageAnalyzer> {
                    StorageAnalyzerScreen(
                        report = storageReport,
                        isLoading = isAnalyzingStorage,
                        fileSizeUnit = fileSizeUnit,
                        onBack = { navController.popBackStack() },
                        onRefresh = { viewModel.analyzeDeviceStorage() },
                        onGrantAllFilesAccess = {
                            runCatching { context.startActivity(DeviceFileTools.buildAllFilesAccessIntent(context)) }
                        },
                        onOpenLibrary = { section ->
                            viewModel.openLibrarySection(section)
                            navController.navigate(RouteDeviceFiles) { launchSingleTop = true }
                        },
                        onOpenFile = { entry ->
                            viewModel.openStorageLargeFile(entry) {
                                navController.navigate(RouteMediaViewer) { launchSingleTop = true }
                            }
                        },
                        onCleanCache = {
                            viewModel.clearCaches()
                            viewModel.analyzeDeviceStorage()
                        },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteInstalledApps> {
                    InstalledAppsScreen(
                        state = installedAppsState,
                        fileSizeUnit = fileSizeUnit,
                        loadIcon = { pkg -> viewModel.loadInstalledAppIcon(pkg) },
                        onBack = { navController.popBackStack() },
                        onRefresh = { viewModel.loadInstalledApps(force = true) },
                        onSearchChanged = { viewModel.setInstalledAppSearch(it) },
                        onFilterSelected = { viewModel.setInstalledAppFilter(it) },
                        onSortSelected = { viewModel.setInstalledAppSort(it) },
                        onDecompileApp = { appEntry ->
                            viewModel.decompileInstalledApp(appEntry) {
                                navController.navigate(RouteExplorer) { launchSingleTop = true }
                            }
                        },
                        onExtractApp = { appEntry, baseOnly ->
                            viewModel.extractInstalledApp(appEntry, forceBaseOnly = baseOnly)
                        },
                        onSaveAppAs = { appEntry, baseOnly ->
                            pendingSaveApp = appEntry to baseOnly
                            saveAppAsLauncher.launch(appEntry.suggestedExportFileName(forceBaseOnly = baseOnly))
                        },
                        onImportIpaFallback = {
                            openDocLauncher.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteExplorer> {
                    ExplorerScreen(
                        activeProject = activeProject,
                        currentFolderPath = currentFolderPath,
                        activeFilter = explorerFilter,
                        nodes = explorerNodes,
                        isLoading = isExplorerLoading,
                        isExporting = isExporting,
                        exportProgressText = exportProgressText,
                        fileSizeUnit = fileSizeUnit,
                        onFilterSelected = { viewModel.setExplorerFilter(it) },
                        onFolderClick = { viewModel.navigateToFolder(it) },
                        onNavigateUp = { viewModel.navigateFolderUp() },
                        onBackHome = { navController.popBackStack(RouteWorkbench, inclusive = false) },
                        onFileClick = { node ->
                            if (ExplorerOrganizer.isMediaNode(node) && node.rawArchivePath != null) {
                                viewModel.openDecompiledMediaNode(node) {
                                    navController.navigate(RouteMediaViewer) { launchSingleTop = true }
                                }
                            } else {
                                viewModel.openNodeInInspector(node)
                                navController.navigate(RouteInspector) { launchSingleTop = true }
                            }
                        },
                        onExportZipClick = {
                            val safe = activeProject?.displayName
                                ?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "bytelab"
                            createZipLauncher.launch("${safe}_reconstructed.zip")
                        },
                        onOpenSearch = { navController.navigate(RouteSearch) { launchSingleTop = true } },
                        onOpenSettings = { navController.navigate(RouteSettings) { launchSingleTop = true } },
                        onOpenCorpusMemory = { navController.navigate(RouteCorpus) { launchSingleTop = true } },
                        onDeepSearch = { queryText ->
                            viewModel.onSearchQueryChanged(queryText)
                            navController.navigate(RouteSearch) { launchSingleTop = true }
                        },
                        sortMode = explorerSortMode,
                        sizeFilter = explorerSizeFilter,
                        dateFilter = explorerDateFilter,
                        groupObfuscated = explorerGroupObfuscated,
                        hideObfuscated = explorerHideObfuscated,
                        flatFilesMode = explorerFlatFiles,
                        viewingObfuscatedGroup = explorerViewingObfuscatedGroup,
                        entryTimestampsMs = explorerEntryTimestamps,
                        onSortModeSelected = { viewModel.setExplorerSortMode(it) },
                        onSizeFilterSelected = { viewModel.setExplorerSizeFilter(it) },
                        onDateFilterSelected = { viewModel.setExplorerDateFilter(it) },
                        onGroupObfuscatedChanged = { viewModel.setExplorerGroupObfuscated(it) },
                        onHideObfuscatedChanged = { viewModel.setExplorerHideObfuscated(it) },
                        onFlatFilesChanged = { viewModel.setExplorerFlatFiles(it) },
                        onResetFilters = { viewModel.resetExplorerFilters() },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteSearch> {
                    SearchScreen(
                        activeProject = activeProject,
                        query = searchQuery,
                        activeKind = searchKind,
                        results = searchResults,
                        latencyMs = searchLatencyMs,
                        onBack = { navController.popBackStack() },
                        onQueryChanged = { viewModel.onSearchQueryChanged(it) },
                        onKindChanged = { viewModel.onSearchKindChanged(it) },
                        onSymbolClick = { sym ->
                            if (sym.virtualPath.isNotBlank()) {
                                viewModel.openSymbolByVirtualPath(
                                    virtualPath = sym.virtualPath,
                                    fallbackName = sym.name,
                                    onOpenedNode = { navController.navigate(RouteInspector) { launchSingleTop = true } },
                                    onOpenedFolder = { navController.navigate(RouteExplorer) { launchSingleTop = true } }
                                )
                            } else {
                                navController.navigate(RouteExplorer) { launchSingleTop = true }
                            }
                        },
                        onLocateSymbol = { sym ->
                            viewModel.locateSymbolInExplorer(sym.virtualPath) {
                                navController.navigate(RouteExplorer) { launchSingleTop = true }
                            }
                        },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteCorpus> {
                    CorpusMemoryScreen(
                        activeProject = activeProject,
                        memorySnapshot = memorySnapshot,
                        corpusIndex = corpusIndex,
                        validationReport = validationReport,
                        benchmarkResult = benchmarkResult,
                        onBack = { navController.popBackStack() },
                        onValidateClick = { viewModel.validateActiveProjectAgainstCorpus() },
                        onRunBenchmarkClick = { viewModel.runMemoryBenchmark() },
                        onClearCachesClick = { viewModel.clearCaches() },
                        onSimulateTrimClick = { viewModel.simulateTrimMemory() },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteSettings> {
                    SettingsScreen(
                        isDarkTheme = isDarkTheme,
                        fileSizeUnit = fileSizeUnit,
                        securityReport = securityReport,
                        shizukuStatus = shizukuStatus,
                        hasLastCrashLog = CrashReporter.readLastCrash(context) != null,
                        onBack = { navController.popBackStack() },
                        onToggleDarkTheme = onToggleDarkTheme,
                        onCycleFileSizeUnit = onCycleFileSizeUnit,
                        onOpenSecurityDialog = { showSecurityDialog = true },
                        onRequestShizuku = { viewModel.requestShizukuPermission() },
                        onClearCaches = { viewModel.clearCaches() },
                        onViewCrashLog = {
                            val saved = CrashReporter.readLastCrash(context)
                            if (saved != null) {
                                pendingCrashReport = saved
                            } else {
                                scope.launch { snackbarHostState.showSnackbar("No crashes recorded") }
                            }
                        },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }

                composable<RouteInspector> {
                    CodeInspectorScreen(
                        state = inspectorState,
                        onSelectBackend = { viewModel.switchInspectorBackend(it) },
                        onBack = { navController.popBackStack() },
                        onCopiedMessage = { msg ->
                            scope.launch { snackbarHostState.showSnackbar(msg) }
                        },
                        onReleaseDecompiler = { viewModel.releaseInspectorDecompiler() },
                        modifier = Modifier.windowInsetsPadding(WindowInsets.statusBars)
                    )
                }
            }
        }
    }
}

@Composable
private fun SecurityPostureDialog(
    report: SecurityManager.SecurityReport,
    onDismiss: () -> Unit,
    onRecheck: () -> Unit
) {
    val secColor = when (report.level) {
        SecurityManager.SecurityLevel.NORMAL -> ProvenanceEmerald
        SecurityManager.SecurityLevel.WARNING -> SignalAmber
        SecurityManager.SecurityLevel.CRITICAL -> AlertRose
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = secColor)
                Text("Security Posture: ${report.level.label}")
            }
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Build: ${if (report.isDebugBuild) "Debug" else "Release"} • Native core: ${if (report.nativeCoreLoaded) "Loaded (Rust)" else "Kotlin fallback"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "1. Packaged Asset Hashes: ${report.assetHashSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "2. Release Signing Cert: ${report.releaseCertSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (report.pinStatus == SignatureVerifier.PinStatus.RELEASE_PIN_VERIFIED) ProvenanceEmerald else SignalAmber
                )
                Text(
                    text = "3. Native Library Presence: ${report.nativeLibSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "4. Runtime Indicators: ${report.runtimeIndicatorSummary}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Native ops executed: ${if (report.executedNativeOps.isEmpty()) "none (Kotlin path)" else report.executedNativeOps.sorted().joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (report.certDigests.isNotEmpty()) {
                    Text(
                        text = "Signer SHA-256: ${report.certDigests.first().take(20)}…",
                        style = MaterialTheme.typography.labelSmall,
                        color = CxIndigo
                    )
                }
                Spacer(modifier = Modifier.height(2.dp))
                Text("Evidence:", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurface)
                report.reasons.forEach { reason ->
                    Text(
                        text = "• $reason",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = report.disclaimer,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        dismissButton = {
            TextButton(onClick = onRecheck) { Text("Re-check") }
        }
    )
}
