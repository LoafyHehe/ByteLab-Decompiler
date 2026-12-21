package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.TextButton
import androidx.compose.ui.window.DialogProperties
import com.example.core.diagnostics.CrashReporter
import com.example.core.engine.AnalysisProgress
import com.example.ui.screens.CodeInspectorScreen
import com.example.ui.screens.CorpusMemoryScreen
import com.example.ui.screens.ExplorerScreen
import com.example.ui.screens.SearchScreen
import com.example.ui.screens.WorkbenchScreen
import com.example.ui.theme.AlertRose
import com.example.ui.theme.ByteLabTheme
import com.example.ui.theme.ElectricCyan
import com.example.ui.viewmodel.ByteLabViewModel
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable data object RouteWorkbench
@Serializable data object RouteExplorer
@Serializable data object RouteSearch
@Serializable data object RouteCorpus
@Serializable data object RouteInspector

private data class TopNavItem(
    val route: Any,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val topNavItems = listOf(
    TopNavItem(RouteWorkbench, R.string.nav_workbench, Icons.Rounded.Terminal, Icons.Outlined.Terminal, "nav_workbench"),
    TopNavItem(RouteExplorer, R.string.nav_explorer, Icons.Rounded.FolderOpen, Icons.Outlined.FolderOpen, "nav_explorer"),
    TopNavItem(RouteSearch, R.string.nav_search, Icons.Rounded.Search, Icons.Outlined.Search, "nav_search"),
    TopNavItem(RouteCorpus, R.string.nav_corpus, Icons.Rounded.Memory, Icons.Outlined.Memory, "nav_corpus")
)

class MainActivity : ComponentActivity() {
    private val viewModel: ByteLabViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ByteLabTheme(darkTheme = true) {
                ByteLabRoot(viewModel = viewModel)
            }
        }
    }
}

@Composable
private fun ByteLabRoot(viewModel: ByteLabViewModel) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDest = backStackEntry?.destination
    val isInspector = currentDest?.hasRoute(RouteInspector::class) == true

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

    val context = LocalContext.current
    var pendingCrashReport by remember { mutableStateOf(CrashReporter.readLastCrash(context)) }
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    LaunchedEffect(statusMessage) {
        statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    // Zero-permission SAF Document Picker for APKs, AABs, ZIPs, DEX, SO, PCK
    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.analyzeDocumentUri(uri)
        }
    }

    // Zero-permission SAF CreateDocument for bounded streaming project ZIP export
    val createZipLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) {
            viewModel.exportActiveProjectToUri(uri)
        }
    }

    // Automatically jump into Explorer once a newly imported archive finishes,
    // or reset back to Workbench when self-decompilation sentinel triggers.
    LaunchedEffect(progress) {
        when (progress) {
            is AnalysisProgress.Completed -> {
                navController.navigate(RouteExplorer) {
                    launchSingleTop = true
                }
            }
            is AnalysisProgress.SentinelBlocked -> {
                navController.popBackStack(RouteWorkbench, inclusive = false)
            }
            else -> Unit
        }
    }

    // Non-dismissible self-decompilation sentinel refusal dialog
    if (sentinelBlockedMessage != null) {
        AlertDialog(
            onDismissRequest = { /* Intentionally non-dismissible */ },
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            ),
            icon = {
                Icon(Icons.Rounded.Shield, contentDescription = null, tint = AlertRose)
            },
            title = {
                Text("Self-Inspection Blocked")
            },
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
            icon = {
                Icon(Icons.Rounded.BugReport, contentDescription = null, tint = AlertRose)
            },
            title = {
                Text("Previous Crash Log")
            },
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

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp && !isInspector

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail && !isInspector) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                        tonalElevation = 0.dp
                    ) {
                        topNavItems.forEach { item ->
                            val selected = currentDest?.hasRoute(item.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    viewModel.refreshMemory()
                                    navController.navigate(item.route) {
                                        popUpTo(RouteWorkbench) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = ElectricCyan,
                                    selectedTextColor = ElectricCyan,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(item.testTag)
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(containerColor = MaterialTheme.colorScheme.surface) {
                        topNavItems.forEach { item ->
                            val selected = currentDest?.hasRoute(item.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    viewModel.refreshMemory()
                                    navController.navigate(item.route) {
                                        popUpTo(RouteWorkbench) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) item.selectedIcon else item.unselectedIcon,
                                        contentDescription = stringResource(item.labelRes)
                                    )
                                },
                                label = { Text(stringResource(item.labelRes)) },
                                modifier = Modifier.testTag("${item.testTag}_rail")
                            )
                        }
                    }
                }

                Box(modifier = Modifier.weight(1f)) {
                    NavHost(
                        navController = navController,
                        startDestination = RouteWorkbench
                    ) {
                        composable<RouteWorkbench> {
                            WorkbenchScreen(
                                projects = projects,
                                activeProjectId = activeProjectId,
                                memorySnapshot = memorySnapshot,
                                progress = progress,
                                securityReport = securityReport,
                                shizukuStatus = shizukuStatus,
                                onOpenDocumentClick = {
                                    openDocLauncher.launch(arrayOf("*/*"))
                                },
                                onInspectSelfClick = { viewModel.inspectSelfApk() },
                                onSelectProject = { pid ->
                                    viewModel.selectProject(pid)
                                    navController.navigate(RouteExplorer) { launchSingleTop = true }
                                },
                                onDeleteProject = { viewModel.deleteProject(it) },
                                onDismissProgress = { viewModel.dismissProgress() },
                                onRefreshSecurity = { viewModel.refreshSecurity() },
                                onRequestShizuku = { viewModel.requestShizukuPermission() }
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
                                onFilterSelected = { viewModel.setExplorerFilter(it) },
                                onFolderClick = { viewModel.navigateToFolder(it) },
                                onNavigateUp = { viewModel.navigateFolderUp() },
                                onFileClick = { node ->
                                    viewModel.openNodeInInspector(node)
                                    navController.navigate(RouteInspector) { launchSingleTop = true }
                                },
                                onExportZipClick = {
                                    val safe = activeProject?.displayName
                                        ?.replace(Regex("[^A-Za-z0-9._-]"), "_") ?: "bytelab"
                                    createZipLauncher.launch("${safe}_reconstructed.zip")
                                }
                            )
                        }

                        composable<RouteSearch> {
                            SearchScreen(
                                activeProject = activeProject,
                                query = searchQuery,
                                activeKind = searchKind,
                                results = searchResults,
                                latencyMs = searchLatencyMs,
                                onQueryChanged = { viewModel.onSearchQueryChanged(it) },
                                onKindChanged = { viewModel.onSearchKindChanged(it) },
                                onSymbolClick = { sym ->
                                    if (sym.virtualPath.isNotBlank()) {
                                        viewModel.openSymbolByVirtualPath(sym.virtualPath, sym.name)
                                        navController.navigate(RouteInspector) { launchSingleTop = true }
                                    } else {
                                        navController.navigate(RouteExplorer) { launchSingleTop = true }
                                    }
                                }
                            )
                        }

                        composable<RouteCorpus> {
                            CorpusMemoryScreen(
                                activeProject = activeProject,
                                memorySnapshot = memorySnapshot,
                                corpusIndex = corpusIndex,
                                validationReport = validationReport,
                                benchmarkResult = benchmarkResult,
                                onValidateClick = { viewModel.validateActiveProjectAgainstCorpus() },
                                onRunBenchmarkClick = { viewModel.runMemoryBenchmark() },
                                onClearCachesClick = { viewModel.clearCaches() },
                                onSimulateTrimClick = { viewModel.simulateTrimMemory() }
                            )
                        }

                        composable<RouteInspector> {
                            CodeInspectorScreen(
                                state = inspectorState,
                                onSelectBackend = { viewModel.switchInspectorBackend(it) },
                                onBack = { navController.popBackStack() },
                                onCopiedMessage = { msg ->
                                    scope.launch { snackbarHostState.showSnackbar(msg) }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
