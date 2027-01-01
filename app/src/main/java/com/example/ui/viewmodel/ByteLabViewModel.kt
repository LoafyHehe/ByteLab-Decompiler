package com.example.ui.viewmodel

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.ByteLabApp
import com.example.core.diagnostics.CrashReporter
import com.example.core.editor.CodeEditorPreferences
import com.example.core.editor.CodeEditorSettings
import com.example.core.editor.CodeSyntaxTheme
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.BackendType
import com.example.core.engine.BenchmarkResult
import com.example.core.engine.ClipboardOp
import com.example.core.engine.CorpusValidationReport
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.DiagnosticBundleExporter
import com.example.core.engine.DeviceDirectoryListing
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.DeviceSortMode
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ExplorerSortMode
import com.example.core.engine.FileClipboard
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import com.example.core.engine.FolderBookmark
import com.example.core.engine.LibrarySection
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.MountedTree
import com.example.core.engine.StorageAnalysisReport
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.diagnostics.RuntimeStatus
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.WorkspacePaths
import com.example.core.engine.apps.AndroidInstalledAppProvider
import com.example.core.engine.apps.InstalledAppEntry
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.integration.ShizukuAccessManager
import com.example.core.sandbox.DynamicSandboxTraceResult
import com.example.core.sandbox.SandboxAuditEvent
import com.example.core.sandbox.SandboxConfig
import com.example.core.sandbox.SandboxInspectionResult
import com.example.core.security.MalwareScanReport
import com.example.core.security.PermissionPrivacyXRay
import com.example.core.security.ScanSensitivity
import com.example.core.security.ThreatDatabaseEntryDetail
import com.example.core.security.ThreatDatabaseEntrySummary
import com.example.core.security.ThreatDatabaseModuleStats
import com.example.core.security.ThreatSeverity
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.core.updater.UpdateHistoryEntry
import com.example.core.updater.UpdateSettings
import com.example.data.ProjectEntity
import com.example.data.SymbolEntity
import com.example.ui.screens.InstalledAppFilter
import com.example.ui.screens.InstalledAppSort
import com.example.ui.screens.InstalledAppsUiState
import com.example.ui.theme.AppUiConfig
import com.example.ui.theme.AppUiPreferences
import com.example.ui.theme.ByteLabAccentColor
import com.example.ui.theme.ThemeDisplayMode
import com.example.ui.theme.UiInterfaceMode
import com.example.core.ai.ByteLabAiRepository
import com.example.core.engine.ApkRepackSigner
import com.example.core.engine.BatchJobStatus
import com.example.core.engine.BatchQueueItem
import com.example.core.engine.CrossRefAndCallGraphAnalyzer
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.GameAssetInspector
import com.example.core.engine.PackageDiffEngine
import com.example.core.engine.ProjectToolsEngine
import com.example.core.engine.ThemePresetCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

enum class ExplorerFilter(val label: String) {
    ALL("All"),
    ORIGINAL("Original"),
    DECOMPILED("Decompiled"),
    METADATA("Metadata"),
    NATIVE("Native"),
    ASSETS("Assets"),
    IMAGES("Images"),
    MEDIA("Audio & Video"),
    CODE("Code")
}

data class InspectorState(
    val isLoading: Boolean = false,
    val node: ReconstructedNode? = null,
    val output: ReconstructionOutput? = null,
    val activeBackend: BackendType? = null,
    val error: String? = null,
    val extractedMediaFile: File? = null,
    val isImagePreview: Boolean = false,
    val imageWidthPx: Int = 0,
    val imageHeightPx: Int = 0
)

data class InspectorTabItem(
    val projectId: String,
    val node: ReconstructedNode,
    val output: ReconstructionOutput? = null,
    val activeBackend: BackendType? = null,
    val extractedMediaFile: File? = null,
    val isImagePreview: Boolean = false,
    val imageWidthPx: Int = 0,
    val imageHeightPx: Int = 0,
    val error: String? = null
)

enum class DeviceBrowseMode {
    LOCAL_DIR,
    MOUNTED_TREE,
    QUICK_SCAN,
    ZIP_ARCHIVE,
    LIBRARY
}

data class DeviceBrowserUiState(
    val mode: DeviceBrowseMode = DeviceBrowseMode.LOCAL_DIR,
    val listing: DeviceDirectoryListing = DeviceDirectoryListing(
        title = "Internal Storage",
        pathLabel = "",
        breadcrumbs = emptyList(),
        entries = emptyList()
    ),
    val categoryFilter: DeviceCategoryFilter = DeviceCategoryFilter.ALL,
    val sortMode: DeviceSortMode = DeviceSortMode.NAME_ASC,
    val sizeFilter: FileSizeFilter = FileSizeFilter.ANY,
    val dateFilter: FileDateFilter = FileDateFilter.ANY,
    val searchQuery: String = "",
    val mountedTrees: List<MountedTree> = emptyList(),
    val bookmarks: List<FolderBookmark> = emptyList(),
    val isLoading: Boolean = false,
    val previewTitle: String? = null,
    val previewContent: String? = null,
    val previewEntry: DeviceFileEntry? = null,
    val previewIsEditable: Boolean = false,
    val showHiddenFiles: Boolean = false,
    val hasAllFilesAccess: Boolean = false,
    val selectedIds: Set<String> = emptySet(),
    val clipboard: FileClipboard? = null,
    val activeLibrarySection: LibrarySection? = null,
    val searchSubfolders: Boolean = false,
    val storageUsedTotal: Pair<Long, Long>? = null
)

data class PreloadStepStatus(
    val id: String,
    val label: String,
    val detail: String,
    val completed: Boolean = false,
    val active: Boolean = false
)

data class StartupPreloadState(
    val isReady: Boolean = false,
    val progress: Float = 0f,
    val currentStepTitle: String = "Initializing ByteLab v0.0.4…",
    val currentStepDetail: String = "Warming up polyglot engines and caches",
    val steps: List<PreloadStepStatus> = listOf(
        PreloadStepStatus("native", "Polyglot Native Cores", "Rust, C++20 NEON, Zig 0.14", active = true),
        PreloadStepStatus("threat_db", "Threat Indicator Index", "Modular signature catalog"),
        PreloadStepStatus("corpus", "Reference Corpus & Rules", "Framework & decompiler templates"),
        PreloadStepStatus("lifters", "C++ / ELF / Java Warmup", "Symbol demangler & syntax themes")
    ),
    val rustLoaded: Boolean = false,
    val cppLoaded: Boolean = false,
    val zigLoaded: Boolean = false,
    val threatRuleCount: Int = 0,
    val corpusTemplateCount: Int = 0,
    val elapsedMs: Long = 0L
)

class ByteLabViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ByteLabApp
    private val engine = app.engine
    private val repo = app.repository
    private val resourceManager = app.resourceManager
    private val cacheManager = app.cacheManager
    private val corpusManager = app.corpusManager
    private val shizukuManager = app.shizukuManager
    private val threatDb = app.threatDatabase
    private val malwareEngine = app.malwareEngine
    private val sandboxManager = app.sandboxManager
    private val updateManager = app.updateManager
    private val deviceBrowser = DeviceFileBrowser(application)
    private val installedAppProvider = AndroidInstalledAppProvider(application)
    private val workspacesRoot = WorkspacePaths.workspacesDir(application.filesDir)

    val projects: StateFlow<List<ProjectEntity>> = repo.projects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val malwareScans: StateFlow<List<MalwareScanReport>> = repo.malwareScans
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memoryState: StateFlow<MemorySnapshot> = resourceManager.memoryState
    private val _runtimeState = MutableStateFlow(RuntimeStatus.snapshot(application))
    val runtimeState: StateFlow<RuntimeStatusReport> = _runtimeState.asStateFlow()
    val shizukuStatus: StateFlow<ShizukuAccessManager.Status> = shizukuManager.status

    private val _progress = MutableStateFlow<AnalysisProgress>(AnalysisProgress.Idle)
    val progress: StateFlow<AnalysisProgress> = _progress.asStateFlow()

    private val _startupPreloadState = MutableStateFlow(StartupPreloadState())
    val startupPreloadState: StateFlow<StartupPreloadState> = _startupPreloadState.asStateFlow()
    private var preloadJob: Job? = null

    private val _activeProjectId = MutableStateFlow<String?>(null)
    val activeProjectId: StateFlow<String?> = _activeProjectId.asStateFlow()

    private val _currentFolderPath = MutableStateFlow("")
    val currentFolderPath: StateFlow<String> = _currentFolderPath.asStateFlow()

    private val _explorerFilter = MutableStateFlow(ExplorerFilter.ALL)
    val explorerFilter: StateFlow<ExplorerFilter> = _explorerFilter.asStateFlow()

    private val _explorerNodes = MutableStateFlow<List<ReconstructedNode>>(emptyList())
    val explorerNodes: StateFlow<List<ReconstructedNode>> = _explorerNodes.asStateFlow()

    private val _explorerSortMode = MutableStateFlow(ExplorerSortMode.NAME_ASC)
    val explorerSortMode: StateFlow<ExplorerSortMode> = _explorerSortMode.asStateFlow()

    private val _explorerSizeFilter = MutableStateFlow(FileSizeFilter.ANY)
    val explorerSizeFilter: StateFlow<FileSizeFilter> = _explorerSizeFilter.asStateFlow()

    private val _explorerDateFilter = MutableStateFlow(FileDateFilter.ANY)
    val explorerDateFilter: StateFlow<FileDateFilter> = _explorerDateFilter.asStateFlow()

    private val _explorerGroupObfuscated = MutableStateFlow(true)
    val explorerGroupObfuscated: StateFlow<Boolean> = _explorerGroupObfuscated.asStateFlow()

    private val _explorerHideObfuscated = MutableStateFlow(false)
    val explorerHideObfuscated: StateFlow<Boolean> = _explorerHideObfuscated.asStateFlow()

    private val _explorerFlatFiles = MutableStateFlow(false)
    val explorerFlatFiles: StateFlow<Boolean> = _explorerFlatFiles.asStateFlow()

    private val _explorerViewingObfuscatedGroup = MutableStateFlow(false)
    val explorerViewingObfuscatedGroup: StateFlow<Boolean> = _explorerViewingObfuscatedGroup.asStateFlow()

    private val _explorerEntryTimestamps = MutableStateFlow<Map<String, Long>>(emptyMap())
    val explorerEntryTimestamps: StateFlow<Map<String, Long>> = _explorerEntryTimestamps.asStateFlow()

    private val cachedTimestampsByProject = HashMap<String, Map<String, Long>>()

    private val _isExplorerLoading = MutableStateFlow(false)
    val isExplorerLoading: StateFlow<Boolean> = _isExplorerLoading.asStateFlow()

    private val _inspectorState = MutableStateFlow(InspectorState())
    val inspectorState: StateFlow<InspectorState> = _inspectorState.asStateFlow()

    private val _openInspectorTabs = MutableStateFlow<List<InspectorTabItem>>(emptyList())
    val openInspectorTabs: StateFlow<List<InspectorTabItem>> = _openInspectorTabs.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchKind = MutableStateFlow<String?>(null)
    val searchKind: StateFlow<String?> = _searchKind.asStateFlow()

    private val _searchResults = MutableStateFlow<List<SymbolEntity>>(emptyList())
    val searchResults: StateFlow<List<SymbolEntity>> = _searchResults.asStateFlow()

    private val _searchLatencyMs = MutableStateFlow(0L)
    val searchLatencyMs: StateFlow<Long> = _searchLatencyMs.asStateFlow()

    private val _corpusIndex = MutableStateFlow(corpusManager.loadCorpusIfNeeded())
    val corpusIndex: StateFlow<ReferenceCorpusManager.ReferenceCorpusIndex> = _corpusIndex.asStateFlow()

    private val _lastValidation = MutableStateFlow<CorpusValidationReport?>(null)
    val lastValidation: StateFlow<CorpusValidationReport?> = _lastValidation.asStateFlow()

    private val _lastBenchmark = MutableStateFlow<BenchmarkResult?>(null)
    val lastBenchmark: StateFlow<BenchmarkResult?> = _lastBenchmark.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _isExporting = MutableStateFlow(false)
    val isExporting: StateFlow<Boolean> = _isExporting.asStateFlow()

    private val _exportProgressText = MutableStateFlow("")
    val exportProgressText: StateFlow<String> = _exportProgressText.asStateFlow()

    private var currentLocalDir: File = deviceBrowser.downloadsFolder().takeIf { it.exists() }
        ?: deviceBrowser.internalStorageRoot()
    private var currentTreeUri: Uri? = null
    private var currentTreeDocId: String? = null
    private var currentTreeBreadcrumbs: List<Pair<String, String>> = emptyList()
    private var currentBrowseMode: DeviceBrowseMode = DeviceBrowseMode.LOCAL_DIR
    private var currentZipFile: File? = null
    private var currentZipVirtualPath: String = ""
    private var currentLibrarySection: LibrarySection = LibrarySection.RECENT

    private val _deviceBrowserState = MutableStateFlow(
        DeviceBrowserUiState(
            mountedTrees = deviceBrowser.loadMountedTrees(),
            bookmarks = deviceBrowser.loadBookmarks(),
            hasAllFilesAccess = DeviceFileTools.hasAllFilesAccess()
        )
    )
    val deviceBrowserState: StateFlow<DeviceBrowserUiState> = _deviceBrowserState.asStateFlow()

    private val _activeMediaState = MutableStateFlow<Pair<DeviceFileEntry, List<DeviceFileEntry>>?>(null)
    val activeMediaState: StateFlow<Pair<DeviceFileEntry, List<DeviceFileEntry>>?> = _activeMediaState.asStateFlow()

    private val _storageReport = MutableStateFlow(
        StorageAnalysisReport(hasAllFilesAccess = DeviceFileTools.hasAllFilesAccess())
    )
    val storageReport: StateFlow<StorageAnalysisReport> = _storageReport.asStateFlow()

    private val _isAnalyzingStorage = MutableStateFlow(false)
    val isAnalyzingStorage: StateFlow<Boolean> = _isAnalyzingStorage.asStateFlow()

    private val _installedAppsState = MutableStateFlow(InstalledAppsUiState())
    val installedAppsState: StateFlow<InstalledAppsUiState> = _installedAppsState.asStateFlow()

    private val _codeEditorSettings = MutableStateFlow(CodeEditorPreferences.load(application))
    val codeEditorSettings: StateFlow<CodeEditorSettings> = _codeEditorSettings.asStateFlow()

    private val _appUiConfig = MutableStateFlow(AppUiPreferences.load(application, BuildConfig.VERSION_NAME))
    val appUiConfig: StateFlow<AppUiConfig> = _appUiConfig.asStateFlow()

    private val _activeScanReport = MutableStateFlow<MalwareScanReport?>(null)
    val activeScanReport: StateFlow<MalwareScanReport?> = _activeScanReport.asStateFlow()

    private val _privacyXRayReport = MutableStateFlow<PermissionPrivacyXRay.PrivacyXRayReport?>(null)
    val privacyXRayReport: StateFlow<PermissionPrivacyXRay.PrivacyXRayReport?> = _privacyXRayReport.asStateFlow()

    private val _isScanningMalware = MutableStateFlow(false)
    val isScanningMalware: StateFlow<Boolean> = _isScanningMalware.asStateFlow()

    private val _threatDbModules = MutableStateFlow<List<ThreatDatabaseModuleStats>>(emptyList())
    val threatDbModules: StateFlow<List<ThreatDatabaseModuleStats>> = _threatDbModules.asStateFlow()

    private val _threatDbSummaries = MutableStateFlow<List<ThreatDatabaseEntrySummary>>(emptyList())
    val threatDbSummaries: StateFlow<List<ThreatDatabaseEntrySummary>> = _threatDbSummaries.asStateFlow()

    private val _selectedThreatDetail = MutableStateFlow<ThreatDatabaseEntryDetail?>(null)
    val selectedThreatDetail: StateFlow<ThreatDatabaseEntryDetail?> = _selectedThreatDetail.asStateFlow()

    val sandboxConfig: StateFlow<SandboxConfig> = sandboxManager.config
    val sandboxAuditLog: StateFlow<List<SandboxAuditEvent>> = sandboxManager.auditLog

    private val _lastSandboxInspection = MutableStateFlow<SandboxInspectionResult?>(null)
    val lastSandboxInspection: StateFlow<SandboxInspectionResult?> = _lastSandboxInspection.asStateFlow()

    private val _lastDynamicTrace = MutableStateFlow<DynamicSandboxTraceResult?>(null)
    val lastDynamicTrace: StateFlow<DynamicSandboxTraceResult?> = _lastDynamicTrace.asStateFlow()

    val updateSettings: StateFlow<UpdateSettings> = updateManager.settings
    val updateState: StateFlow<UpdateCheckState> = updateManager.state
    val updateHistory: StateFlow<List<UpdateHistoryEntry>> = updateManager.history

    // ---- v0.0.2 Feature States ----
    private val aiRepository by lazy { ByteLabAiRepository() }
    private var aiExplainJob: Job? = null

    private val _aiExplainText = MutableStateFlow<String?>(null)
    val aiExplainText: StateFlow<String?> = _aiExplainText.asStateFlow()

    private val _aiExplainLoading = MutableStateFlow(false)
    val aiExplainLoading: StateFlow<Boolean> = _aiExplainLoading.asStateFlow()

    private val _aiExplainError = MutableStateFlow<String?>(null)
    val aiExplainError: StateFlow<String?> = _aiExplainError.asStateFlow()

    private val _diffLeftTitle = MutableStateFlow("Left Input")
    val diffLeftTitle: StateFlow<String> = _diffLeftTitle.asStateFlow()

    private val _diffRightTitle = MutableStateFlow("Right Input")
    val diffRightTitle: StateFlow<String> = _diffRightTitle.asStateFlow()

    private val _diffLeftText = MutableStateFlow("")
    val diffLeftText: StateFlow<String> = _diffLeftText.asStateFlow()

    private val _diffRightText = MutableStateFlow("")
    val diffRightText: StateFlow<String> = _diffRightText.asStateFlow()

    private val _sideBySideDiffResult = MutableStateFlow<PackageDiffEngine.SideBySideDiffResult?>(null)
    val sideBySideDiffResult: StateFlow<PackageDiffEngine.SideBySideDiffResult?> = _sideBySideDiffResult.asStateFlow()

    private val _packageDiffReport = MutableStateFlow<PackageDiffEngine.PackageDiffReport?>(null)
    val packageDiffReport: StateFlow<PackageDiffEngine.PackageDiffReport?> = _packageDiffReport.asStateFlow()

    private val _isDiffRunning = MutableStateFlow(false)
    val isDiffRunning: StateFlow<Boolean> = _isDiffRunning.asStateFlow()

    private var lastLeftDiffArchive: File? = null
    private var lastRightDiffArchive: File? = null

    private val _callGraphResult = MutableStateFlow<CrossRefAndCallGraphAnalyzer.CallGraphResult?>(null)
    val callGraphResult: StateFlow<CrossRefAndCallGraphAnalyzer.CallGraphResult?> = _callGraphResult.asStateFlow()

    private val _nativeXrefReport = MutableStateFlow<CrossRefAndCallGraphAnalyzer.NativeXrefReport?>(null)
    val nativeXrefReport: StateFlow<CrossRefAndCallGraphAnalyzer.NativeXrefReport?> = _nativeXrefReport.asStateFlow()

    private val _isAnalyzingCallGraph = MutableStateFlow(false)
    val isAnalyzingCallGraph: StateFlow<Boolean> = _isAnalyzingCallGraph.asStateFlow()

    private val _gameAssetCatalog = MutableStateFlow<GameAssetInspector.GameAssetCatalog?>(null)
    val gameAssetCatalog: StateFlow<GameAssetInspector.GameAssetCatalog?> = _gameAssetCatalog.asStateFlow()

    private val _isInspectingAssets = MutableStateFlow(false)
    val isInspectingAssets: StateFlow<Boolean> = _isInspectingAssets.asStateFlow()

    private val _batchQueue = MutableStateFlow<List<BatchQueueItem>>(emptyList())
    val batchQueue: StateFlow<List<BatchQueueItem>> = _batchQueue.asStateFlow()

    private val _isBatchRunning = MutableStateFlow(false)
    val isBatchRunning: StateFlow<Boolean> = _isBatchRunning.asStateFlow()

    private val _regexReport = MutableStateFlow<ProjectToolsEngine.RegexSearchReport?>(null)
    val regexReport: StateFlow<ProjectToolsEngine.RegexSearchReport?> = _regexReport.asStateFlow()

    private val _dependencyGroups = MutableStateFlow<List<ProjectToolsEngine.DependencyGroup>>(emptyList())
    val dependencyGroups: StateFlow<List<ProjectToolsEngine.DependencyGroup>> = _dependencyGroups.asStateFlow()

    private val _extractedIndicators = MutableStateFlow<List<ProjectToolsEngine.ExtractedIndicator>>(emptyList())
    val extractedIndicators: StateFlow<List<ProjectToolsEngine.ExtractedIndicator>> = _extractedIndicators.asStateFlow()

    private val _isRunningProjectTool = MutableStateFlow(false)
    val isRunningProjectTool: StateFlow<Boolean> = _isRunningProjectTool.asStateFlow()

    private val _repackResult = MutableStateFlow<ApkRepackSigner.RepackResult?>(null)
    val repackResult: StateFlow<ApkRepackSigner.RepackResult?> = _repackResult.asStateFlow()

    private val _isRepacking = MutableStateFlow(false)
    val isRepacking: StateFlow<Boolean> = _isRepacking.asStateFlow()

    fun updateCodeEditorSettings(updated: CodeEditorSettings) {
        _codeEditorSettings.value = updated
        CodeEditorPreferences.save(app, updated)
    }

    fun updateSyntaxTheme(theme: CodeSyntaxTheme) {
        updateCodeEditorSettings(_codeEditorSettings.value.copy(syntaxTheme = theme))
    }

    fun updateAppUiConfig(updated: AppUiConfig) {
        _appUiConfig.value = updated
        AppUiPreferences.save(app, updated)
    }

    fun setAccentColor(accent: ByteLabAccentColor) {
        updateAppUiConfig(_appUiConfig.value.copy(accentColor = accent, customPrimaryHex = null, customHeroStartHex = null, customHeroEndHex = null))
    }

    fun setThemeMode(mode: ThemeDisplayMode) {
        updateAppUiConfig(_appUiConfig.value.copy(themeMode = mode))
    }

    @Suppress("UNUSED_PARAMETER")
    fun setInterfaceMode(mode: UiInterfaceMode) {
        updateAppUiConfig(_appUiConfig.value.copy(interfaceMode = UiInterfaceMode.EXPERIMENTAL, interfaceModeManuallyChosen = true))
    }

    fun togglePinProject(projectId: String) {
        val current = _appUiConfig.value.pinnedProjectIds
        val updated = if (projectId in current) current - projectId else current + projectId
        updateAppUiConfig(_appUiConfig.value.copy(pinnedProjectIds = updated))
    }

    fun toggleCompactDensity() {
        updateAppUiConfig(_appUiConfig.value.copy(compactDensity = !_appUiConfig.value.compactDensity))
    }

    fun recordRecentFile(entryLabel: String) {
        val clean = entryLabel.trim()
        if (clean.isBlank()) return
        val updated = (listOf(clean) + _appUiConfig.value.recentFilePaths.filterNot { it == clean }).take(12)
        updateAppUiConfig(_appUiConfig.value.copy(recentFilePaths = updated))
    }

    fun applyThemePreset(preset: CustomThemePreset) {
        val normalizedPrimary = ThemePresetCodec.normalizeHexColor(preset.primaryHex) ?: preset.primaryHex
        val normalizedStart = ThemePresetCodec.normalizeHexColor(preset.heroStartHex) ?: normalizedPrimary
        val normalizedEnd = ThemePresetCodec.normalizeHexColor(preset.heroEndHex) ?: normalizedPrimary
        updateAppUiConfig(
            _appUiConfig.value.copy(
                themeMode = if (preset.isDark) ThemeDisplayMode.DARK else ThemeDisplayMode.LIGHT,
                customPrimaryHex = normalizedPrimary,
                customHeroStartHex = normalizedStart,
                customHeroEndHex = normalizedEnd,
                christmasThemeEnabled = preset.christmasEffectsEnabled || _appUiConfig.value.christmasThemeEnabled
            )
        )
        updateCodeEditorSettings(
            _codeEditorSettings.value.copy(
                fontChoice = preset.codeFont,
                fontSizeSp = preset.fontSizeSp.coerceIn(10, 22),
                tabSize = preset.tabSize.coerceIn(2, 8)
            )
        )
        _statusMessage.value = "Applied theme preset '${preset.name}'."
    }

    fun saveCustomThemePreset(preset: CustomThemePreset) {
        val existing = _appUiConfig.value.savedThemePresets.filterNot { it.id == preset.id }
        updateAppUiConfig(_appUiConfig.value.copy(savedThemePresets = listOf(preset) + existing))
        _statusMessage.value = "Saved preset '${preset.name}'."
    }

    fun deleteCustomThemePreset(presetId: String) {
        val updated = _appUiConfig.value.savedThemePresets.filterNot { it.id == presetId }
        updateAppUiConfig(_appUiConfig.value.copy(savedThemePresets = updated))
    }

    fun importThemePresetJson(rawJson: String): Boolean {
        return ThemePresetCodec.importPresetJson(rawJson).fold(
            onSuccess = { imported ->
                saveCustomThemePreset(imported)
                applyThemePreset(imported)
                true
            },
            onFailure = { err ->
                _statusMessage.value = "Invalid preset JSON: ${err.message}"
                false
            }
        )
    }

    fun cycleFileSizeUnit() {
        val next = when (_appUiConfig.value.fileSizeUnit) {
            "AUTO" -> "KB"
            "KB" -> "MB"
            else -> "AUTO"
        }
        updateAppUiConfig(_appUiConfig.value.copy(fileSizeUnit = next))
    }

    init {
        runStartupPreload()
    }

    fun skipStartupPreload() {
        _startupPreloadState.value = _startupPreloadState.value.copy(
            isReady = true,
            progress = 1f,
            currentStepTitle = "Workbench Ready",
            currentStepDetail = "Preload bypassed or completed"
        )
    }

    fun runStartupPreload(forceReplay: Boolean = false) {
        if (!forceReplay && _startupPreloadState.value.isReady) return
        preloadJob?.cancel()
        preloadJob = viewModelScope.launch {
            val startedMs = System.currentTimeMillis()
            var steps = listOf(
                PreloadStepStatus("native", "Polyglot Native Cores", "Probing Rust, C++20 NEON & Zig JNI...", active = true),
                PreloadStepStatus("threat_db", "Threat Indicator Index", "Pending"),
                PreloadStepStatus("corpus", "Reference Corpus & Rules", "Pending"),
                PreloadStepStatus("lifters", "C++ / ELF / Java Warmup", "Pending")
            )
            _startupPreloadState.value = StartupPreloadState(
                isReady = false,
                progress = 0.08f,
                currentStepTitle = "Probing Polyglot Native Cores…",
                currentStepDetail = "Checking Rust Core, C++20 NEON SIMD, and Zig 0.14 ABI",
                steps = steps
            )

            // 1. Warm up native JNI bridges + Runtime diagnostics
            val (rustOk, cppOk, zigOk) = withContext(Dispatchers.IO) {
                resourceManager.refreshMemoryState()
                val snap = RuntimeStatus.snapshot(app)
                _runtimeState.value = snap
                val r = com.example.core.nativecore.NativeBridge.isAvailable
                if (r) runCatching { com.example.core.nativecore.NativeBridge.diagnosticsJson() }
                val c = com.example.core.nativecore.FastCppBridge.isAvailable
                if (c) runCatching { com.example.core.nativecore.FastCppBridge.abiVersion() }
                val z = com.example.core.nativecore.ZigBridge.isAvailable
                if (z) runCatching { com.example.core.nativecore.ZigBridge.abiVersion() }
                Triple(r, c, z)
            }
            steps = steps.map {
                when (it.id) {
                    "native" -> it.copy(
                        completed = true,
                        active = false,
                        detail = listOfNotNull(
                            if (rustOk) "Rust OK" else "Rust (JVM fallback)",
                            if (cppOk) "C++20 OK" else null,
                            if (zigOk) "Zig OK" else null
                        ).joinToString(" • ")
                    )
                    "threat_db" -> it.copy(active = true, detail = "Indexing modular threat database…")
                    else -> it
                }
            }
            _startupPreloadState.value = _startupPreloadState.value.copy(
                progress = 0.35f,
                currentStepTitle = "Indexing Threat Database…",
                currentStepDetail = "Scanning 11 modular indicator definitions",
                steps = steps,
                rustLoaded = rustOk,
                cppLoaded = cppOk,
                zigLoaded = zigOk,
                elapsedMs = System.currentTimeMillis() - startedMs
            )

            // 2. Index Threat Database
            val ruleCount = withContext(Dispatchers.IO) {
                threatDb.ensureIndexed()
                val modules = threatDb.getModuleStats()
                val summaries = threatDb.getIndexedSummaries()
                _threatDbModules.value = modules
                _threatDbSummaries.value = summaries
                summaries.size
            }
            steps = steps.map {
                when (it.id) {
                    "threat_db" -> it.copy(completed = true, active = false, detail = "$ruleCount indicator rules indexed")
                    "corpus" -> it.copy(active = true, detail = "Loading framework & library fingerprints…")
                    else -> it
                }
            }
            _startupPreloadState.value = _startupPreloadState.value.copy(
                progress = 0.62f,
                currentStepTitle = "Loading Reference Corpus…",
                currentStepDetail = "Warming framework detection templates",
                steps = steps,
                threatRuleCount = ruleCount,
                elapsedMs = System.currentTimeMillis() - startedMs
            )

            // 3. Load Reference Corpus
            val templateCount = withContext(Dispatchers.IO) {
                val corpus = corpusManager.loadCorpusIfNeeded()
                _corpusIndex.value = corpus
                corpus.templates.size
            }
            steps = steps.map {
                when (it.id) {
                    "corpus" -> it.copy(completed = true, active = false, detail = "$templateCount framework templates cached")
                    "lifters" -> it.copy(active = true, detail = "Warming syntax themes & C++ demangler…")
                    else -> it
                }
            }
            _startupPreloadState.value = _startupPreloadState.value.copy(
                progress = 0.85f,
                currentStepTitle = "Warming Decompilers & Palettes…",
                currentStepDetail = "Pre-initializing C++ Itanium/MSVC demangler and syntax palettes",
                steps = steps,
                corpusTemplateCount = templateCount,
                elapsedMs = System.currentTimeMillis() - startedMs
            )

            // 4. Warm up SyntaxHighlighter palettes & C++ symbol demangler
            withContext(Dispatchers.Default) {
                CodeSyntaxTheme.entries.forEach { theme ->
                    com.example.ui.components.SyntaxHighlighter.paletteFor(theme, darkTheme = true)
                    com.example.ui.components.SyntaxHighlighter.paletteFor(theme, darkTheme = false)
                }
                com.example.core.engine.pe.CppSymbolDemangler.demangle("_ZN7ByteLab4Core10DecompilerEv")
                com.example.core.engine.pe.CppSymbolDemangler.demangle("??0Engine@ByteLab@@QEAA@XZ")
            }

            val finalElapsed = (System.currentTimeMillis() - startedMs).coerceAtLeast(1L)
            steps = steps.map {
                if (it.id == "lifters") it.copy(completed = true, active = false, detail = "Palettes & C++/ELF lifters warmed")
                else it
            }
            _startupPreloadState.value = _startupPreloadState.value.copy(
                isReady = true,
                progress = 1f,
                currentStepTitle = "Workbench Ready",
                currentStepDetail = "All ByteLab v0.0.4 subsystems preloaded in $finalElapsed ms",
                steps = steps,
                elapsedMs = finalElapsed
            )

            if (updateManager.settings.value.autoCheckOnLaunch) {
                updateManager.checkForUpdates(manual = false)
            }
        }
    }

    fun analyzeDocumentUri(uri: Uri, overrideDisplayName: String? = null) {
        viewModelScope.launch {
            val name = overrideDisplayName ?: queryDisplayName(uri) ?: "selected_archive.apk"
            _progress.value = AnalysisProgress.Working("Opening Document", "Preparing streaming read for $name…", 0.05f)
            try {
                val bundle = engine.analyzeUri(
                    uri = uri,
                    displayName = name,
                    workspaceRoot = workspacesRoot,
                    onProgress = { _progress.value = it }
                )
                val extraSymbols = withContext(Dispatchers.IO) { buildExtraSymbols(bundle) }
                repo.persistAnalysis(bundle, extraSymbols)
                _lastBenchmark.value = bundle.benchmark
                selectProject(bundle.projectId)
                val report = runPostImportSecurityPass(bundle)
                _progress.value = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
                _statusMessage.value = buildAnalysisStatusSummary(bundle.displayName, bundle.nodes.size, report)
            } catch (ex: Exception) {
                _progress.value = AnalysisProgress.Error(ex.message ?: "Failed to analyze file.")
            }
            resourceManager.refreshMemoryState()
        }
    }

    fun inspectDeviceEntry(entry: DeviceFileEntry) {
        if (entry.isDirectory) {
            openDeviceEntry(entry)
            return
        }
        val uri = entry.documentUri ?: entry.localPath?.let { Uri.fromFile(File(it)) }
        if (uri == null) {
            _statusMessage.value = "Unable to open ${entry.name}: unreadable path."
            return
        }
        analyzeDocumentUri(uri, overrideDisplayName = entry.name)
    }

    fun openDeviceRoot() {
        currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
        currentLocalDir = deviceBrowser.internalStorageRoot()
        refreshDeviceListing()
    }

    fun openDownloadsFolder() {
        val dl = deviceBrowser.downloadsFolder()
        if (dl.exists() && dl.canRead()) {
            currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
            currentLocalDir = dl
        } else {
            currentBrowseMode = DeviceBrowseMode.QUICK_SCAN
            _deviceBrowserState.value = _deviceBrowserState.value.copy(categoryFilter = DeviceCategoryFilter.ALL)
        }
        refreshDeviceListing()
    }

    fun openDocumentsFolder() {
        currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
        currentLocalDir = deviceBrowser.documentsFolder()
        refreshDeviceListing()
    }

    fun openAppWorkspacesFolder() {
        currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
        currentLocalDir = workspacesRoot
        refreshDeviceListing()
    }

    fun openDeviceCategory(category: DeviceCategoryFilter) {
        currentBrowseMode = DeviceBrowseMode.QUICK_SCAN
        _deviceBrowserState.value = _deviceBrowserState.value.copy(categoryFilter = category, selectedIds = emptySet())
        refreshDeviceListing()
    }

    fun openLibrarySection(section: LibrarySection) {
        currentBrowseMode = DeviceBrowseMode.LIBRARY
        currentLibrarySection = section
        _deviceBrowserState.value = _deviceBrowserState.value.copy(
            activeLibrarySection = section,
            categoryFilter = DeviceCategoryFilter.ALL,
            selectedIds = emptySet(),
            searchQuery = ""
        )
        refreshDeviceListing()
    }

    fun refreshAllFilesAccessStatus() {
        val granted = DeviceFileTools.hasAllFilesAccess()
        val prev = _deviceBrowserState.value.hasAllFilesAccess
        _deviceBrowserState.value = _deviceBrowserState.value.copy(hasAllFilesAccess = granted)
        if (granted && !prev) {
            refreshDeviceListing()
            analyzeDeviceStorage()
        }
    }

    fun openMediaEntry(entry: DeviceFileEntry, onOpened: () -> Unit = {}) {
        val allEntries = _deviceBrowserState.value.listing.entries
        val playlist = when {
            DeviceFileTools.isImageFile(entry.name) -> allEntries.filter { !it.isDirectory && DeviceFileTools.isImageFile(it.name) }
            DeviceFileTools.isVideoFile(entry.name) -> allEntries.filter { !it.isDirectory && DeviceFileTools.isVideoFile(it.name) }
            DeviceFileTools.isAudioFile(entry.name) -> allEntries.filter { !it.isDirectory && DeviceFileTools.isAudioFile(it.name) }
            else -> listOf(entry)
        }.ifEmpty { listOf(entry) }
        _activeMediaState.value = entry to playlist
        onOpened()
    }

    fun selectActiveMediaItem(entry: DeviceFileEntry) {
        val current = _activeMediaState.value
        val playlist = current?.second ?: listOf(entry)
        _activeMediaState.value = entry to playlist
    }

    fun openStorageLargeFile(entry: DeviceFileEntry, onOpenMedia: () -> Unit) {
        when {
            DeviceFileTools.isMediaFile(entry.name) -> {
                _activeMediaState.value = entry to listOf(entry)
                onOpenMedia()
            }
            entry.isArchive && entry.localPath != null -> {
                openZipArchive(File(entry.localPath), "")
            }
            else -> inspectDeviceEntry(entry)
        }
    }

    fun analyzeDeviceStorage() {
        if (_isAnalyzingStorage.value) return
        viewModelScope.launch {
            _isAnalyzingStorage.value = true
            val report = withContext(Dispatchers.IO) {
                DeviceFileTools.analyzeStorage(app, deviceBrowser)
            }
            _storageReport.value = report
            _isAnalyzingStorage.value = false
        }
    }

    fun deleteStorageEntryAndRefresh(entry: DeviceFileEntry) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { deviceBrowser.deleteEntry(entry) }
            res.onSuccess {
                _statusMessage.value = "Deleted '${entry.name}'"
                analyzeDeviceStorage()
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Unable to delete '${entry.name}'."
            }
        }
    }

    fun cleanStorageTempFiles(entries: List<DeviceFileEntry>) {
        if (entries.isEmpty()) return
        viewModelScope.launch {
            var deleted = 0
            withContext(Dispatchers.IO) {
                entries.forEach { if (deviceBrowser.deleteEntry(it).isSuccess) deleted++ }
            }
            _statusMessage.value = "Cleaned $deleted temporary file(s)."
            analyzeDeviceStorage()
        }
    }

    fun toggleShowHiddenFiles() {
        val next = !_deviceBrowserState.value.showHiddenFiles
        _deviceBrowserState.value = _deviceBrowserState.value.copy(showHiddenFiles = next)
        refreshDeviceListing()
    }

    fun toggleEntrySelection(entry: DeviceFileEntry) {
        val cur = _deviceBrowserState.value.selectedIds
        val updated = if (entry.id in cur) cur - entry.id else cur + entry.id
        _deviceBrowserState.value = _deviceBrowserState.value.copy(selectedIds = updated)
    }

    fun selectAllVisible() {
        val ids = _deviceBrowserState.value.listing.entries.map { it.id }.toSet()
        _deviceBrowserState.value = _deviceBrowserState.value.copy(selectedIds = ids)
    }

    fun clearSelection() {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(selectedIds = emptySet())
    }

    fun stageClipboard(entries: List<DeviceFileEntry>, op: ClipboardOp) {
        if (entries.isEmpty()) return
        _deviceBrowserState.value = _deviceBrowserState.value.copy(
            clipboard = FileClipboard(entries = entries, operation = op),
            selectedIds = emptySet()
        )
        val verb = if (op == ClipboardOp.COPY) "copied" else "cut"
        _statusMessage.value = "${entries.size} item(s) $verb. Open target folder and tap Paste."
    }

    fun clearClipboard() {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(clipboard = null)
    }

    fun pasteClipboardHere() {
        val clip = _deviceBrowserState.value.clipboard ?: return
        if (currentBrowseMode != DeviceBrowseMode.LOCAL_DIR) {
            _statusMessage.value = "Switch to Internal Storage / a local folder to paste files."
            return
        }
        val destDir = currentLocalDir
        viewModelScope.launch {
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = true)
            var ok = 0
            var failMsg: String? = null
            withContext(Dispatchers.IO) {
                for (entry in clip.entries) {
                    val res = if (clip.operation == ClipboardOp.MOVE && entry.localPath != null && entry.archiveInternalPath == null) {
                        DeviceFileTools.moveLocalEntry(File(entry.localPath), destDir)
                    } else {
                        DeviceFileTools.copyEntryToLocalDir(app, entry, destDir)
                    }
                    if (res.isSuccess) ok++ else failMsg = res.exceptionOrNull()?.message
                }
            }
            _deviceBrowserState.value = _deviceBrowserState.value.copy(
                clipboard = if (clip.operation == ClipboardOp.MOVE && ok > 0) null else clip.clipboardOrNull(),
                isLoading = false
            )
            _statusMessage.value = if (ok > 0) {
                val verb = if (clip.operation == ClipboardOp.MOVE) "Moved" else "Copied"
                "$verb $ok item(s) to ${destDir.name}"
            } else {
                failMsg ?: "Paste failed."
            }
            refreshDeviceListing()
        }
    }

    private fun FileClipboard.clipboardOrNull(): FileClipboard = this

    fun deleteSelectedEntries() {
        val ids = _deviceBrowserState.value.selectedIds
        val targets = _deviceBrowserState.value.listing.entries.filter { it.id in ids }
        if (targets.isEmpty()) return
        viewModelScope.launch {
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = true)
            var deleted = 0
            withContext(Dispatchers.IO) {
                targets.forEach { if (deviceBrowser.deleteEntry(it).isSuccess) deleted++ }
            }
            _deviceBrowserState.value = _deviceBrowserState.value.copy(selectedIds = emptySet(), isLoading = false)
            _statusMessage.value = "Deleted $deleted item(s)."
            refreshDeviceListing()
        }
    }

    fun compressEntriesHere(entries: List<DeviceFileEntry>, zipName: String) {
        if (entries.isEmpty()) return
        val baseDir = if (currentBrowseMode == DeviceBrowseMode.LOCAL_DIR && currentLocalDir.canWrite()) {
            currentLocalDir
        } else {
            deviceBrowser.downloadsFolder().takeIf { it.exists() && it.canWrite() }
                ?: app.filesDir
        }
        val cleanName = zipName.trim().ifBlank { "archive" }
            .replace(Regex("""[/\\<>:"|?*\u0000]"""), "_")
            .let { if (it.endsWith(".zip", ignoreCase = true)) it else "$it.zip" }
        val outFile = DeviceFileTools.nonCollidingTarget(baseDir, cleanName)
        viewModelScope.launch {
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = true, selectedIds = emptySet())
            val res = withContext(Dispatchers.IO) {
                DeviceFileTools.compressEntriesToZip(app, entries, outFile)
            }
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = false)
            res.onSuccess { count ->
                _statusMessage.value = "Compressed $count file(s) to ${outFile.name}"
            }.onFailure { ex ->
                _statusMessage.value = "Compress failed: ${ex.message ?: "error"}"
            }
            refreshDeviceListing()
        }
    }

    fun toggleCurrentFolderBookmark() {
        if (currentBrowseMode != DeviceBrowseMode.LOCAL_DIR) return
        val path = currentLocalDir.absolutePath
        val label = currentLocalDir.name.ifBlank { "Internal" }
        val added = deviceBrowser.toggleBookmark(path, label)
        _deviceBrowserState.value = _deviceBrowserState.value.copy(bookmarks = deviceBrowser.loadBookmarks())
        _statusMessage.value = if (added) "Bookmarked $label" else "Removed $label bookmark"
    }

    fun openBookmark(bookmark: FolderBookmark) {
        val dir = File(bookmark.path)
        if (!dir.exists()) {
            _statusMessage.value = "Folder no longer exists."
            return
        }
        currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
        currentLocalDir = dir
        refreshDeviceListing()
    }

    fun mountFolderTree(uri: Uri) {
        viewModelScope.launch {
            val added = withContext(Dispatchers.IO) { deviceBrowser.saveMountedTree(uri) }
            openMountedTree(added)
            _statusMessage.value = "Mounted folder: ${added.label}"
        }
    }

    fun unmountFolderTree(uriString: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { deviceBrowser.unmountTree(uriString) }
            if (currentBrowseMode == DeviceBrowseMode.MOUNTED_TREE && currentTreeUri?.toString() == uriString) {
                currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
                currentLocalDir = deviceBrowser.internalStorageRoot()
            }
            refreshDeviceListing()
            _statusMessage.value = "Folder unmounted."
        }
    }

    fun openMountedTree(tree: MountedTree) {
        val parsed = runCatching { Uri.parse(tree.uriString) }.getOrNull() ?: return
        currentBrowseMode = DeviceBrowseMode.MOUNTED_TREE
        currentTreeUri = parsed
        currentTreeDocId = null
        currentTreeBreadcrumbs = emptyList()
        refreshDeviceListing()
    }

    fun openZipArchive(zipFile: File, virtualPath: String = "") {
        currentBrowseMode = DeviceBrowseMode.ZIP_ARCHIVE
        currentZipFile = zipFile
        currentZipVirtualPath = virtualPath
        refreshDeviceListing()
    }

    fun openDeviceEntry(entry: DeviceFileEntry) {
        if (currentBrowseMode == DeviceBrowseMode.ZIP_ARCHIVE) {
            val zip = currentZipFile ?: return
            if (entry.isDirectory) {
                currentZipVirtualPath = entry.archiveInternalPath.orEmpty()
                refreshDeviceListing()
            } else {
                inspectDeviceEntry(entry)
            }
            return
        }
        if (entry.isArchive && entry.localPath != null && !entry.isDirectory) {
            openZipArchive(File(entry.localPath), "")
            return
        }
        if (!entry.isDirectory) {
            inspectDeviceEntry(entry)
            return
        }
        when {
            entry.localPath != null -> {
                currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
                currentLocalDir = File(entry.localPath)
                refreshDeviceListing()
            }
            entry.treeRootUri != null && entry.documentId != null -> {
                currentBrowseMode = DeviceBrowseMode.MOUNTED_TREE
                currentTreeUri = entry.treeRootUri
                currentTreeDocId = entry.documentId
                val existing = _deviceBrowserState.value.listing.breadcrumbs
                currentTreeBreadcrumbs = existing + (entry.name to entry.documentId)
                refreshDeviceListing()
            }
        }
    }

    fun navigateToDeviceBreadcrumb(targetKey: String) {
        when (currentBrowseMode) {
            DeviceBrowseMode.LOCAL_DIR -> {
                currentLocalDir = File(targetKey)
                refreshDeviceListing()
            }
            DeviceBrowseMode.MOUNTED_TREE -> {
                val crumbs = _deviceBrowserState.value.listing.breadcrumbs
                val idx = crumbs.indexOfFirst { it.second == targetKey }
                if (idx >= 0) {
                    currentTreeDocId = targetKey
                    currentTreeBreadcrumbs = crumbs.take(idx + 1)
                    refreshDeviceListing()
                }
            }
            DeviceBrowseMode.ZIP_ARCHIVE -> {
                currentZipVirtualPath = targetKey
                refreshDeviceListing()
            }
            DeviceBrowseMode.LIBRARY,
            DeviceBrowseMode.QUICK_SCAN -> Unit
        }
    }

    fun navigateDeviceUp(): Boolean {
        return when (currentBrowseMode) {
            DeviceBrowseMode.LOCAL_DIR -> {
                val root = deviceBrowser.internalStorageRoot().absolutePath
                val cur = currentLocalDir
                if (cur.absolutePath == root || cur.parentFile == null) {
                    false
                } else {
                    currentLocalDir = cur.parentFile!!
                    refreshDeviceListing()
                    true
                }
            }
            DeviceBrowseMode.MOUNTED_TREE -> {
                val crumbs = _deviceBrowserState.value.listing.breadcrumbs
                if (crumbs.size <= 1) {
                    false
                } else {
                    val parent = crumbs[crumbs.size - 2]
                    currentTreeDocId = parent.second
                    currentTreeBreadcrumbs = crumbs.dropLast(1)
                    refreshDeviceListing()
                    true
                }
            }
            DeviceBrowseMode.ZIP_ARCHIVE -> {
                val cur = currentZipVirtualPath.trim('/')
                if (cur.isEmpty()) {
                    currentBrowseMode = DeviceBrowseMode.LOCAL_DIR
                    currentLocalDir = currentZipFile?.parentFile ?: deviceBrowser.internalStorageRoot()
                    currentZipFile = null
                    refreshDeviceListing()
                    true
                } else {
                    currentZipVirtualPath = if (cur.contains('/')) cur.substringBeforeLast('/') else ""
                    refreshDeviceListing()
                    true
                }
            }
            DeviceBrowseMode.LIBRARY,
            DeviceBrowseMode.QUICK_SCAN -> false
        }
    }

    fun extractDeviceArchive(entry: DeviceFileEntry, targetDir: File? = null) {
        val path = entry.localPath ?: return
        val zipFile = File(path)
        if (!zipFile.exists()) return
        val dest = targetDir ?: File(zipFile.parentFile ?: currentLocalDir, zipFile.nameWithoutExtension + "_extracted")
        viewModelScope.launch {
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = true)
            val count = withContext(Dispatchers.IO) {
                deviceBrowser.extractZipArchive(zipFile, dest)
            }
            _statusMessage.value = "Extracted $count items to ${dest.name}"
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = false)
            refreshDeviceListing()
        }
    }

    fun setDeviceCategoryFilter(category: DeviceCategoryFilter) {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(categoryFilter = category)
        refreshDeviceListing()
    }

    fun setDeviceSortMode(sortMode: DeviceSortMode) {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(sortMode = sortMode)
        refreshDeviceListing()
    }

    fun setDeviceSizeFilter(sizeFilter: FileSizeFilter) {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(sizeFilter = sizeFilter)
        refreshDeviceListing()
    }

    fun setDeviceDateFilter(dateFilter: FileDateFilter) {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(dateFilter = dateFilter)
        refreshDeviceListing()
    }

    fun setDeviceSearchQuery(query: String) {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(searchQuery = query)
        refreshDeviceListing()
    }

    fun toggleSearchSubfolders() {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(
            searchSubfolders = !_deviceBrowserState.value.searchSubfolders
        )
        refreshDeviceListing()
    }

    fun refreshDeviceListing() {
        val state = _deviceBrowserState.value
        _deviceBrowserState.value = state.copy(isLoading = true)
        viewModelScope.launch {
            val resultTuple = withContext(Dispatchers.IO) {
                val mounts = deviceBrowser.loadMountedTrees()
                val bookmarks = deviceBrowser.loadBookmarks()
                val storageStats = if (currentBrowseMode == DeviceBrowseMode.LOCAL_DIR) {
                    DeviceFileTools.internalStorageStats(deviceBrowser.internalStorageRoot())
                } else null
                val dirListing = when (currentBrowseMode) {
                    DeviceBrowseMode.LOCAL_DIR -> deviceBrowser.listLocalDirectory(
                        dir = currentLocalDir,
                        categoryFilter = state.categoryFilter,
                        sortMode = state.sortMode,
                        searchQuery = state.searchQuery,
                        showHiddenFiles = state.showHiddenFiles,
                        searchSubfolders = state.searchSubfolders
                    )
                    DeviceBrowseMode.MOUNTED_TREE -> {
                        val treeUri = currentTreeUri
                        if (treeUri != null) {
                            deviceBrowser.listMountedTree(
                                treeUri = treeUri,
                                documentId = currentTreeDocId,
                                breadcrumbs = currentTreeBreadcrumbs,
                                categoryFilter = state.categoryFilter,
                                sortMode = state.sortMode,
                                searchQuery = state.searchQuery
                            )
                        } else {
                            deviceBrowser.scanQuickCategory(state.categoryFilter, state.sortMode, state.searchQuery)
                        }
                    }
                    DeviceBrowseMode.ZIP_ARCHIVE -> {
                        val zip = currentZipFile
                        if (zip != null && zip.exists()) {
                            deviceBrowser.listZipArchive(
                                zipFile = zip,
                                virtualPath = currentZipVirtualPath,
                                searchQuery = state.searchQuery,
                                sortMode = state.sortMode
                            )
                        } else {
                            deviceBrowser.listLocalDirectory(
                                dir = currentLocalDir,
                                categoryFilter = state.categoryFilter,
                                sortMode = state.sortMode,
                                searchQuery = state.searchQuery,
                                showHiddenFiles = state.showHiddenFiles,
                                searchSubfolders = state.searchSubfolders
                            )
                        }
                    }
                    DeviceBrowseMode.LIBRARY -> DeviceFileTools.queryLibrary(
                        context = app,
                        browser = deviceBrowser,
                        section = currentLibrarySection,
                        sortMode = state.sortMode,
                        searchQuery = state.searchQuery
                    )
                    DeviceBrowseMode.QUICK_SCAN -> deviceBrowser.scanQuickCategory(
                        categoryFilter = state.categoryFilter,
                        sortMode = state.sortMode,
                        searchQuery = state.searchQuery
                    )
                }
                val filteredListing = if (state.sizeFilter != FileSizeFilter.ANY || state.dateFilter != FileDateFilter.ANY) {
                    val now = System.currentTimeMillis()
                    dirListing.copy(
                        entries = dirListing.entries.filter { entry ->
                            if (entry.isDirectory) return@filter false
                            ExplorerOrganizer.matchesSize(entry.sizeBytes, state.sizeFilter) &&
                                ExplorerOrganizer.matchesDate(entry.lastModifiedMs, state.dateFilter, now)
                        }
                    )
                } else {
                    dirListing
                }
                Triple(filteredListing, Pair(mounts, bookmarks), storageStats)
            }
            _deviceBrowserState.value = _deviceBrowserState.value.copy(
                mode = currentBrowseMode,
                listing = resultTuple.first,
                mountedTrees = resultTuple.second.first,
                bookmarks = resultTuple.second.second,
                storageUsedTotal = resultTuple.third,
                hasAllFilesAccess = DeviceFileTools.hasAllFilesAccess(),
                isLoading = false
            )
        }
    }

    fun createDeviceFolder(name: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                when (currentBrowseMode) {
                    DeviceBrowseMode.LOCAL_DIR -> deviceBrowser.createLocalFolder(currentLocalDir, name).map { }
                    DeviceBrowseMode.MOUNTED_TREE -> {
                        val tree = currentTreeUri ?: return@withContext Result.failure(IllegalStateException("No mounted folder active."))
                        val docId = currentTreeDocId ?: _deviceBrowserState.value.listing.breadcrumbs.lastOrNull()?.second
                            ?: return@withContext Result.failure(IllegalStateException("Missing parent folder ID."))
                        deviceBrowser.createMountedFolder(tree, docId, name).map { }
                    }
                    DeviceBrowseMode.ZIP_ARCHIVE -> Result.failure(IllegalStateException("Extract this archive first to create folders inside it."))
                    DeviceBrowseMode.LIBRARY,
                    DeviceBrowseMode.QUICK_SCAN -> Result.failure(IllegalStateException("Switch to Internal or a mounted folder to create folders."))
                }
            }
            res.onSuccess {
                _statusMessage.value = "Created folder '$name'"
                refreshDeviceListing()
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Unable to create folder."
            }
        }
    }

    fun renameDeviceEntry(entry: DeviceFileEntry, newName: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { deviceBrowser.renameEntry(entry, newName) }
            res.onSuccess {
                _statusMessage.value = "Renamed to '$newName'"
                refreshDeviceListing()
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Unable to rename '${entry.name}'."
            }
        }
    }

    fun batchRenameEntries(previews: List<com.example.core.engine.BatchRenamePreviewItem>) {
        if (previews.isEmpty()) return
        viewModelScope.launch {
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = true, selectedIds = emptySet())
            val (renamed, failed) = withContext(Dispatchers.IO) {
                DeviceFileTools.applyBatchRename(deviceBrowser, previews)
            }
            _deviceBrowserState.value = _deviceBrowserState.value.copy(isLoading = false)
            _statusMessage.value = if (failed == 0) {
                "Renamed $renamed item(s)."
            } else {
                "Renamed $renamed item(s), $failed skipped."
            }
            refreshDeviceListing()
        }
    }

    fun deleteDeviceEntry(entry: DeviceFileEntry) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { deviceBrowser.deleteEntry(entry) }
            res.onSuccess {
                _statusMessage.value = "Deleted '${entry.name}'"
                refreshDeviceListing()
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Unable to delete '${entry.name}'."
            }
        }
    }

    fun previewDeviceEntry(entry: DeviceFileEntry) {
        viewModelScope.launch {
            val editable = withContext(Dispatchers.IO) { deviceBrowser.isEditableTextFile(entry) }
            val cap = if (editable) 256 * 1024 else 64 * 1024
            val res = withContext(Dispatchers.IO) { deviceBrowser.readPreview(entry, maxBytes = cap) }
            res.onSuccess { text ->
                val safeText = if (text == "(empty file)" && editable) "" else text
                _deviceBrowserState.value = _deviceBrowserState.value.copy(
                    previewTitle = entry.name,
                    previewContent = safeText,
                    previewEntry = entry,
                    previewIsEditable = editable
                )
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Unable to preview '${entry.name}'."
            }
        }
    }

    fun saveDeviceTextFile(entry: DeviceFileEntry, content: String) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) { deviceBrowser.saveEditableText(entry, content) }
            res.onSuccess {
                _deviceBrowserState.value = _deviceBrowserState.value.copy(
                    previewContent = content
                )
                _statusMessage.value = "Saved '${entry.name}'"
                refreshDeviceListing()
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Unable to save '${entry.name}'."
            }
        }
    }

    fun dismissDevicePreview() {
        _deviceBrowserState.value = _deviceBrowserState.value.copy(
            previewTitle = null,
            previewContent = null,
            previewEntry = null,
            previewIsEditable = false
        )
    }

    // ---- Installed Apps Discovery, Extraction & Direct Decompilation ----

    fun loadInstalledApps(force: Boolean = false) {
        if (!force && _installedAppsState.value.apps.isNotEmpty()) return
        if (_installedAppsState.value.isLoading) return
        viewModelScope.launch {
            _installedAppsState.value = _installedAppsState.value.copy(isLoading = true, error = null)
            runCatching {
                withContext(Dispatchers.IO) {
                    installedAppProvider.listInstalledApps(includeSystemApps = true)
                }
            }.onSuccess { apps ->
                _installedAppsState.value = _installedAppsState.value.copy(
                    apps = apps,
                    isLoading = false,
                    error = null
                )
            }.onFailure { ex ->
                _installedAppsState.value = _installedAppsState.value.copy(
                    isLoading = false,
                    error = ex.message ?: "Unable to read installed apps."
                )
            }
        }
    }

    fun setInstalledAppSearch(query: String) {
        _installedAppsState.value = _installedAppsState.value.copy(searchQuery = query)
    }

    fun setInstalledAppFilter(filter: InstalledAppFilter) {
        _installedAppsState.value = _installedAppsState.value.copy(filter = filter)
    }

    fun setInstalledAppSort(sort: InstalledAppSort) {
        _installedAppsState.value = _installedAppsState.value.copy(sortMode = sort)
    }

    fun loadInstalledAppIcon(packageName: String): Drawable? =
        installedAppProvider.loadAppIcon(packageName)

    fun extractInstalledApp(entry: InstalledAppEntry, forceBaseOnly: Boolean = false) {
        if (_installedAppsState.value.extractingPackageId != null) {
            _statusMessage.value = "Another extraction is already in progress."
            return
        }
        viewModelScope.launch {
            _installedAppsState.value = _installedAppsState.value.copy(
                extractingPackageId = entry.packageId,
                extractionProgress = 0.02f
            )
            val result = withContext(Dispatchers.IO) {
                installedAppProvider.extractToDefaultDownloads(
                    entry = entry,
                    forceBaseOnly = forceBaseOnly,
                    onProgress = { pct ->
                        _installedAppsState.value = _installedAppsState.value.copy(extractionProgress = pct)
                    }
                )
            }
            _installedAppsState.value = _installedAppsState.value.copy(
                extractingPackageId = null,
                extractionProgress = 0f
            )
            result.onSuccess { res ->
                val kind = if (res.isSplitBundle) "bundle (${res.entryCount} APKs)" else "APK"
                val where = if (res.usedAppPrivateFallback) {
                    "app storage: ${res.outputPath}"
                } else {
                    "Downloads/ByteLab_APKs/${File(res.outputPath).name}"
                }
                _statusMessage.value = "Extracted ${res.appName} $kind to $where"
            }.onFailure { ex ->
                _statusMessage.value = "Extract failed: ${ex.message ?: "unknown error"}"
            }
        }
    }

    fun exportInstalledAppToUri(entry: InstalledAppEntry, uri: Uri, forceBaseOnly: Boolean = false) {
        if (_installedAppsState.value.extractingPackageId != null) {
            _statusMessage.value = "Another extraction is already in progress."
            return
        }
        viewModelScope.launch {
            _installedAppsState.value = _installedAppsState.value.copy(
                extractingPackageId = entry.packageId,
                extractionProgress = 0.02f
            )
            val result = withContext(Dispatchers.IO) {
                installedAppProvider.exportToUri(
                    entry = entry,
                    outputUri = uri,
                    forceBaseOnly = forceBaseOnly,
                    onProgress = { pct ->
                        _installedAppsState.value = _installedAppsState.value.copy(extractionProgress = pct)
                    }
                )
            }
            _installedAppsState.value = _installedAppsState.value.copy(
                extractingPackageId = null,
                extractionProgress = 0f
            )
            result.onSuccess {
                val label = if (entry.hasSplitPackages && !forceBaseOnly) "split bundle (.apks)" else "APK"
                _statusMessage.value = "Saved ${entry.appName} $label"
            }.onFailure { ex ->
                _statusMessage.value = "Save failed: ${ex.message ?: "unknown error"}"
            }
        }
    }

    fun decompileInstalledApp(entry: InstalledAppEntry, onReady: () -> Unit = {}) {
        viewModelScope.launch {
            val baseFile = File(entry.primaryPackagePath)
            if (!baseFile.exists() || !baseFile.canRead()) {
                _statusMessage.value = "Cannot read APK for ${entry.appName}."
                return@launch
            }

            val safeId = "app-${entry.packageId.replace(Regex("[^A-Za-z0-9._-]"), "_")}"
            val projectDir = File(workspacesRoot, safeId).apply { mkdirs() }
            try {
                val targetFile = if (entry.hasSplitPackages) {
                    _progress.value = AnalysisProgress.Working(
                        "Preparing Bundle",
                        "Bundling ${entry.appName} (${entry.splitPackagePaths.size + 1} APKs)…",
                        0.06f
                    )
                    _installedAppsState.value = _installedAppsState.value.copy(
                        extractingPackageId = entry.packageId,
                        extractionProgress = 0.02f
                    )
                    val bundled = withContext(Dispatchers.IO) {
                        installedAppProvider.extractAppPackage(
                            entry = entry,
                            destinationDir = projectDir,
                            forceBaseOnly = false,
                            onProgress = { pct ->
                                _installedAppsState.value = _installedAppsState.value.copy(extractionProgress = pct)
                            }
                        )
                    }
                    _installedAppsState.value = _installedAppsState.value.copy(
                        extractingPackageId = null,
                        extractionProgress = 0f
                    )
                    File(bundled.getOrThrow().outputPath)
                } else {
                    baseFile
                }

                _progress.value = AnalysisProgress.Working(
                    "Opening App",
                    "Analyzing ${entry.appName}…",
                    0.10f
                )
                val displayName = "${entry.appName} (${entry.versionName})"
                val bundle = engine.analyzeLocalFile(
                    projectId = safeId,
                    displayName = displayName,
                    localFile = targetFile,
                    projectDir = projectDir,
                    onProgress = { _progress.value = it }
                )
                val extraSymbols = withContext(Dispatchers.IO) { buildExtraSymbols(bundle) }
                repo.persistAnalysis(bundle, extraSymbols)
                _lastBenchmark.value = bundle.benchmark
                selectProject(bundle.projectId)
                val report = runPostImportSecurityPass(bundle)
                _progress.value = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
                _statusMessage.value = buildAnalysisStatusSummary(entry.appName, bundle.nodes.size, report)
                onReady()
            } catch (ex: Exception) {
                _installedAppsState.value = _installedAppsState.value.copy(
                    extractingPackageId = null,
                    extractionProgress = 0f
                )
                val msg = ex.message ?: "Failed to decompile ${entry.appName}."
                _progress.value = AnalysisProgress.Error(msg)
                _statusMessage.value = msg
            }
            resourceManager.refreshMemoryState()
        }
    }

    /**
     * Inspects ByteLab's own installed APK (open-source GNU GPL v3 build allows self-inspection).
     */
    fun inspectSelfApk() {
        viewModelScope.launch {
            val sourceDir = app.applicationInfo.sourceDir
            val apkFile = File(sourceDir)
            if (!apkFile.exists() || !apkFile.canRead()) {
                _progress.value = AnalysisProgress.Error("Unable to access installed APK path.")
                return@launch
            }
            val projectId = "self-bytelab"
            val projectDir = File(workspacesRoot, projectId).apply { mkdirs() }
            try {
                val bundle = engine.analyzeLocalFile(
                    projectId = projectId,
                    displayName = "ByteLab (Self APK)",
                    localFile = apkFile,
                    projectDir = projectDir,
                    onProgress = { _progress.value = it }
                )
                val extraSymbols = withContext(Dispatchers.IO) { buildExtraSymbols(bundle) }
                repo.persistAnalysis(bundle, extraSymbols)
                _lastBenchmark.value = bundle.benchmark
                selectProject(bundle.projectId)
                val report = runPostImportSecurityPass(bundle)
                _progress.value = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
                _statusMessage.value = buildAnalysisStatusSummary("ByteLab (Self APK)", bundle.nodes.size, report)
            } catch (ex: Exception) {
                _progress.value = AnalysisProgress.Error(ex.message ?: "Self-inspection failed.")
            }
            resourceManager.refreshMemoryState()
        }
    }

    fun refreshRuntimeStatus() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                _runtimeState.value = RuntimeStatus.snapshot(app)
                shizukuManager.refreshStatus()
            }
        }
    }

    fun requestShizukuPermission() {
        val requested = shizukuManager.requestPermission()
        if (!requested) {
            _statusMessage.value = shizukuManager.activeAccessSummary()
        }
    }

    private fun buildExtraSymbols(bundle: com.example.core.engine.SourceReconstructionEngine.AnalysisBundle): List<SymbolEntity> {
        val extras = ArrayList<SymbolEntity>(bundle.memberHints.size + 64)
        val nodeBySimple = HashMap<String, MutableList<ReconstructedNode>>(bundle.nodes.size)
        for (n in bundle.nodes) {
            if (n.kind == NodeKind.DEX_CLASS) {
                val key = n.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
                nodeBySimple.getOrPut(key) { ArrayList(1) }.add(n)
            }
        }

        // Convert single-pass DEX member & string hints directly without re-opening DEX files
        for (h in bundle.memberHints) {
            val ownerPkg = h.ownerBinaryName.substringBeforeLast('.', "")
            val vPath = nodeBySimple[h.ownerSimpleName]
                ?.firstOrNull { node ->
                    ownerPkg.isEmpty() ||
                        node.parentPath.endsWith(ownerPkg) ||
                        node.virtualPath.contains(ownerPkg.replace('.', '/')) ||
                        node.virtualPath.contains(ownerPkg)
                }?.virtualPath.orEmpty()
            extras.add(
                SymbolEntity(
                    projectId = bundle.projectId,
                    name = h.name,
                    qualifiedName = "${h.ownerBinaryName}.${h.name}",
                    symbolKind = h.kind,
                    virtualPath = vPath,
                    dexEntryName = h.dexEntryName,
                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION.name,
                    tags = "${h.kind.lowercase()} ${h.ownerSimpleName} ${h.ownerBinaryName}"
                )
            )
        }

        // Convert .NET C#, PE, and iOS Mach-O / Swift / ObjC symbol hints
        for (ps in bundle.platformSymbols) {
            extras.add(
                SymbolEntity(
                    projectId = bundle.projectId,
                    name = ps.name,
                    qualifiedName = ps.qualifiedName,
                    symbolKind = ps.kind,
                    virtualPath = ps.virtualPath,
                    dexEntryName = ps.sourcePath,
                    provenance = ps.provenance.name,
                    tags = ps.tags
                )
            )
        }

        // Index bounded native ELF exported symbols
        val archiveFile = File(bundle.workspacePath)
        if (archiveFile.exists() && engine.archiveReader.isZipArchive(archiveFile)) {
            val nativeNodes = bundle.nodes.filter { it.kind == NodeKind.NATIVE_LIB }.take(6)
            val elfInspector = NativeCppBackend(engine.archiveReader)
            for (n in nativeNodes) {
                val raw = n.rawArchivePath ?: continue
                runCatching {
                    val bytes = engine.archiveReader.readEntryBounded(archiveFile, raw, 512 * 1024).bytes
                    val info = elfInspector.inspectElf(bytes) ?: return@runCatching
                    info.exportedSymbols.take(40).forEach { sym ->
                        extras.add(
                            SymbolEntity(
                                projectId = bundle.projectId,
                                name = sym,
                                qualifiedName = "$raw::$sym",
                                symbolKind = "NATIVE_SYM",
                                virtualPath = n.virtualPath,
                                dexEntryName = raw,
                                provenance = SourceProvenance.GENERATED_APPROXIMATION.name,
                                tags = "native symbol elf ${info.abiName} $raw"
                            )
                        )
                    }
                }
            }
        }
        return extras
    }

    fun selectProject(projectId: String) {
        _activeProjectId.value = projectId
        _currentFolderPath.value = ""
        _explorerFilter.value = ExplorerFilter.ALL
        _explorerViewingObfuscatedGroup.value = false
        _explorerEntryTimestamps.value = cachedTimestampsByProject[projectId].orEmpty()
        _lastValidation.value = null
        loadExplorerNodes()
        loadEntryTimestampsIfNeeded(projectId)
        runSearch(_searchQuery.value, _searchKind.value)
        viewModelScope.launch {
            _activeScanReport.value = repo.getLatestScanForProject(projectId)
            refreshPrivacyXRayForActiveProject()
        }
    }

    private fun loadEntryTimestampsIfNeeded(projectId: String) {
        if (cachedTimestampsByProject.containsKey(projectId)) {
            _explorerEntryTimestamps.value = cachedTimestampsByProject[projectId].orEmpty()
            return
        }
        viewModelScope.launch {
            val map = withContext(Dispatchers.IO) {
                val project = repo.getProject(projectId) ?: return@withContext emptyMap()
                ExplorerOrganizer.readZipEntryTimestamps(File(project.workspacePath))
            }
            cachedTimestampsByProject[projectId] = map
            if (_activeProjectId.value == projectId) {
                _explorerEntryTimestamps.value = map
            }
        }
    }

    fun dismissProgress() {
        _progress.value = AnalysisProgress.Idle
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun setExplorerFilter(filter: ExplorerFilter) {
        _explorerFilter.value = filter
        _explorerViewingObfuscatedGroup.value = false
        if (filter == ExplorerFilter.ALL) {
            _currentFolderPath.value = ""
        }
        loadExplorerNodes()
    }

    fun setExplorerSortMode(mode: ExplorerSortMode) {
        _explorerSortMode.value = mode
    }

    fun setExplorerSizeFilter(filter: FileSizeFilter) {
        _explorerSizeFilter.value = filter
        loadExplorerNodes()
    }

    fun setExplorerDateFilter(filter: FileDateFilter) {
        _explorerDateFilter.value = filter
        loadExplorerNodes()
    }

    fun setExplorerGroupObfuscated(enabled: Boolean) {
        _explorerGroupObfuscated.value = enabled
        if (!enabled) {
            _explorerViewingObfuscatedGroup.value = false
        }
    }

    fun setExplorerHideObfuscated(enabled: Boolean) {
        _explorerHideObfuscated.value = enabled
        if (enabled) {
            _explorerViewingObfuscatedGroup.value = false
        }
    }

    fun setExplorerFlatFiles(enabled: Boolean) {
        _explorerFlatFiles.value = enabled
        if (enabled) {
            _explorerViewingObfuscatedGroup.value = false
        }
        loadExplorerNodes()
    }

    fun resetExplorerFilters() {
        _explorerSortMode.value = ExplorerSortMode.NAME_ASC
        _explorerSizeFilter.value = FileSizeFilter.ANY
        _explorerDateFilter.value = FileDateFilter.ANY
        _explorerHideObfuscated.value = false
        _explorerFlatFiles.value = false
        _explorerFilter.value = ExplorerFilter.ALL
        _explorerViewingObfuscatedGroup.value = false
        loadExplorerNodes()
    }

    fun navigateToFolder(path: String) {
        if (ExplorerOrganizer.isObfuscatedGroupVirtualPath(path)) {
            _explorerViewingObfuscatedGroup.value = true
            return
        }
        _explorerViewingObfuscatedGroup.value = false
        _explorerFilter.value = ExplorerFilter.ALL
        _currentFolderPath.value = path
        loadExplorerNodes()
    }

    fun navigateFolderUp(): Boolean {
        if (_explorerViewingObfuscatedGroup.value) {
            _explorerViewingObfuscatedGroup.value = false
            return true
        }
        val cur = _currentFolderPath.value
        if (cur.isEmpty()) return false
        _currentFolderPath.value = cur.substringBeforeLast('/', "")
        loadExplorerNodes()
        return true
    }

    private fun loadExplorerNodes() {
        val pid = _activeProjectId.value ?: return
        val needsFlatScan = _explorerFlatFiles.value ||
            _explorerSizeFilter.value != FileSizeFilter.ANY ||
            _explorerDateFilter.value != FileDateFilter.ANY
        viewModelScope.launch {
            _isExplorerLoading.value = true
            val result = when {
                _explorerFilter.value == ExplorerFilter.IMAGES -> {
                    repo.getAllNodesBounded(pid, limit = 2500).filter { ExplorerOrganizer.isImageNode(it) }
                }
                _explorerFilter.value == ExplorerFilter.MEDIA -> {
                    repo.getAllNodesBounded(pid, limit = 2500).filter { ExplorerOrganizer.isMediaNode(it) }
                }
                _explorerFilter.value == ExplorerFilter.CODE -> {
                    repo.getAllNodesBounded(pid, limit = 2500).filter { ExplorerOrganizer.isCodeNode(it) }
                }
                needsFlatScan && _explorerFilter.value == ExplorerFilter.ALL -> {
                    repo.getAllNodesBounded(pid, limit = 2500).filter { it.kind != NodeKind.FOLDER }
                }
                _explorerFilter.value == ExplorerFilter.ALL -> repo.getChildren(pid, _currentFolderPath.value)
                _explorerFilter.value == ExplorerFilter.ORIGINAL -> repo.getNodesByProvenance(pid, SourceProvenance.ORIGINAL_SOURCE)
                _explorerFilter.value == ExplorerFilter.DECOMPILED -> repo.getNodesByProvenance(pid, SourceProvenance.DECOMPILED_REPRESENTATION)
                _explorerFilter.value == ExplorerFilter.METADATA -> repo.getNodesByProvenance(pid, SourceProvenance.RECONSTRUCTED_METADATA)
                _explorerFilter.value == ExplorerFilter.NATIVE -> repo.getNodesByKinds(
                    pid,
                    listOf(
                        NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY,
                        NodeKind.DOTNET_ASSEMBLY, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER,
                        NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE, NodeKind.WASM_MODULE
                    )
                )
                else -> repo.getNodesByKinds(
                    pid,
                    listOf(
                        NodeKind.ASSET, NodeKind.FLUTTER_AOT, NodeKind.GODOT_PCK,
                        NodeKind.JS_BUNDLE, NodeKind.PLIST, NodeKind.FLASH_SWF, NodeKind.ELECTRON_FILE
                    )
                )
            }
            _explorerNodes.value = result
            _isExplorerLoading.value = false
        }
    }

    fun openDecompiledMediaNode(node: ReconstructedNode, onOpened: () -> Unit) {
        val pid = node.projectId
        val rawPath = node.rawArchivePath
        if (rawPath == null) {
            openNodeInInspector(node)
            return
        }
        viewModelScope.launch {
            val extracted = withContext(Dispatchers.IO) {
                val project = repo.getProject(pid) ?: return@withContext null
                ExplorerOrganizer.extractArchiveEntryToCache(
                    cacheDir = app.cacheDir,
                    projectId = pid,
                    archiveFile = File(project.workspacePath),
                    rawArchivePath = rawPath,
                    displayName = node.displayName
                )
            }
            if (extracted == null) {
                _statusMessage.value = "Could not extract ${node.displayName} for playback."
                return@launch
            }
            val ext = extracted.extension.lowercase()
            val entry = DeviceFileEntry(
                id = "decompiled:$pid:${node.virtualPath}",
                name = node.displayName,
                isDirectory = false,
                sizeBytes = extracted.length(),
                lastModifiedMs = extracted.lastModified(),
                extension = ext,
                localPath = extracted.absolutePath,
                category = DeviceFileBrowser.classifyCategory(node.displayName, ext),
                subtitleHint = node.virtualPath
            )
            _activeMediaState.value = entry to listOf(entry)
            onOpened()
        }
    }

    private fun upsertInspectorTab(item: InspectorTabItem) {
        val current = _openInspectorTabs.value.toMutableList()
        val existingIdx = current.indexOfFirst { it.node.virtualPath == item.node.virtualPath && it.projectId == item.projectId }
        if (existingIdx >= 0) {
            current[existingIdx] = item
        } else {
            if (current.size >= 10) {
                val activePath = _inspectorState.value.node?.virtualPath
                val evictIdx = current.indexOfFirst { it.node.virtualPath != activePath }.takeIf { it >= 0 } ?: 0
                current.removeAt(evictIdx)
            }
            current.add(item)
        }
        _openInspectorTabs.value = current
    }

    fun openNodeInInspector(node: ReconstructedNode, backendOverride: BackendType? = null) {
        val pid = node.projectId
        recordRecentFile("${node.displayName} (${node.virtualPath})")
        val targetBackend = backendOverride ?: node.recommendedBackend
        val isImage = ExplorerOrganizer.isImageNode(node)
        _inspectorState.value = InspectorState(
            isLoading = true,
            node = node,
            activeBackend = targetBackend,
            isImagePreview = isImage && backendOverride == null
        )
        upsertInspectorTab(
            InspectorTabItem(
                projectId = pid,
                node = node,
                activeBackend = targetBackend,
                isImagePreview = isImage && backendOverride == null
            )
        )
        viewModelScope.launch {
            val project = repo.getProject(pid)
            if (project == null) {
                _inspectorState.value = InspectorState(error = "Project record not found.")
                return@launch
            }
            val workspaceFile = File(project.workspacePath)
            val tempDexDir = WorkspacePaths.tempDexDir(app.filesDir, pid)
            val classSummary = repo.findDexClassForNode(pid, node)
            runCatching {
                val extractedImage: File? = if (isImage && node.rawArchivePath != null) {
                    withContext(Dispatchers.IO) {
                        ExplorerOrganizer.extractArchiveEntryToCache(
                            cacheDir = app.cacheDir,
                            projectId = pid,
                            archiveFile = workspaceFile,
                            rawArchivePath = node.rawArchivePath,
                            displayName = node.displayName
                        )
                    }
                } else null

                val (imgW, imgH) = if (extractedImage != null) {
                    withContext(Dispatchers.IO) {
                        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeFile(extractedImage.absolutePath, opts)
                        opts.outWidth.coerceAtLeast(0) to opts.outHeight.coerceAtLeast(0)
                    }
                } else 0 to 0

                val output = withContext(Dispatchers.IO) {
                    engine.backendManager.reconstructNode(
                        workspaceArchive = workspaceFile,
                        tempDexDir = tempDexDir,
                        node = node,
                        classSummary = classSummary,
                        requestedBackend = targetBackend,
                        projectMetaJson = project.metadataJson
                    )
                }
                val finalState = InspectorState(
                    isLoading = false,
                    node = node,
                    output = output,
                    activeBackend = output.backend,
                    extractedMediaFile = extractedImage,
                    isImagePreview = extractedImage != null && backendOverride == null,
                    imageWidthPx = imgW,
                    imageHeightPx = imgH
                )
                _inspectorState.value = finalState
                upsertInspectorTab(
                    InspectorTabItem(
                        projectId = pid,
                        node = node,
                        output = output,
                        activeBackend = output.backend,
                        extractedMediaFile = extractedImage,
                        isImagePreview = extractedImage != null && backendOverride == null,
                        imageWidthPx = imgW,
                        imageHeightPx = imgH
                    )
                )
            }.onFailure { ex ->
                val msg = ex.message ?: "Failed to reconstruct node."
                _inspectorState.value = InspectorState(
                    isLoading = false,
                    node = node,
                    activeBackend = targetBackend,
                    error = msg
                )
                upsertInspectorTab(
                    InspectorTabItem(
                        projectId = pid,
                        node = node,
                        activeBackend = targetBackend,
                        error = msg
                    )
                )
            }
            resourceManager.refreshMemoryState()
        }
    }

    fun switchInspectorTab(virtualPath: String) {
        val tab = _openInspectorTabs.value.firstOrNull { it.node.virtualPath == virtualPath } ?: return
        if (_inspectorState.value.node?.virtualPath == virtualPath && _inspectorState.value.output != null) return
        if (tab.output != null || tab.error != null) {
            _inspectorState.value = InspectorState(
                isLoading = false,
                node = tab.node,
                output = tab.output,
                activeBackend = tab.activeBackend,
                error = tab.error,
                extractedMediaFile = tab.extractedMediaFile,
                isImagePreview = tab.isImagePreview,
                imageWidthPx = tab.imageWidthPx,
                imageHeightPx = tab.imageHeightPx
            )
        } else {
            openNodeInInspector(tab.node, tab.activeBackend)
        }
    }

    fun closeInspectorTab(virtualPath: String) {
        val remaining = _openInspectorTabs.value.filterNot { it.node.virtualPath == virtualPath }
        _openInspectorTabs.value = remaining
        if (_inspectorState.value.node?.virtualPath == virtualPath) {
            val next = remaining.lastOrNull()
            if (next != null) {
                switchInspectorTab(next.node.virtualPath)
            } else {
                _inspectorState.value = InspectorState()
            }
        }
    }

    fun openSymbolByVirtualPath(virtualPath: String, fallbackName: String, onOpenedNode: () -> Unit = {}, onOpenedFolder: () -> Unit = {}) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            val node = repo.getNode(pid, virtualPath)
            if (node != null && node.kind == NodeKind.FOLDER) {
                navigateToFolder(node.virtualPath)
                onOpenedFolder()
            } else if (node != null) {
                openNodeInInspector(node)
                onOpenedNode()
            } else if (virtualPath.isNotBlank()) {
                navigateToFolder(virtualPath)
                onOpenedFolder()
            } else {
                _statusMessage.value = "$fallbackName is a package entry. Browse it in Explorer."
            }
        }
    }

    fun locateSymbolInExplorer(virtualPath: String, onReady: () -> Unit) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            val node = repo.getNode(pid, virtualPath)
            val targetFolder = when {
                node == null -> virtualPath.substringBeforeLast('/', "")
                node.kind == NodeKind.FOLDER -> node.virtualPath
                else -> node.parentPath
            }
            navigateToFolder(targetFolder)
            onReady()
        }
    }

    fun releaseInspectorDecompiler() {
        engine.backendManager.releaseIdleHandles()
        resourceManager.refreshMemoryState()
    }

    fun switchInspectorBackend(backend: BackendType) {
        val node = _inspectorState.value.node ?: return
        openNodeInInspector(node, backend)
    }

    fun onSearchQueryChanged(query: String) {
        _searchQuery.value = query
        runSearch(query, _searchKind.value)
    }

    fun onSearchKindChanged(kind: String?) {
        _searchKind.value = kind
        runSearch(_searchQuery.value, kind)
    }

    private fun runSearch(query: String, kind: String?) {
        val pid = _activeProjectId.value ?: run {
            _searchResults.value = emptyList()
            return
        }
        viewModelScope.launch {
            val (results, latency) = repo.searchSymbols(pid, query, kind)
            _searchResults.value = results
            _searchLatencyMs.value = latency
        }
    }

    fun exportActiveProjectToUri(uri: Uri) {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            _isExporting.value = true
            _exportProgressText.value = "Preparing streaming ZIP…"
            runCatching {
                val project = repo.getProject(pid) ?: throw IllegalStateException("No active project.")
                val nodes = repo.getNodesForExport(pid, limit = 12000)
                val dexClasses = repo.getDexClassesBounded(pid, limit = 20000)
                val dexLookup = com.example.core.engine.StreamingProjectExporter.buildDexClassLookup(dexClasses)
                val mayHaveUnindexedDex = dexClasses.size >= 20000
                val sourceFile = File(project.workspacePath)
                val tempDexDir = WorkspacePaths.tempDexDir(app.filesDir, pid)

                val renderFn: suspend (com.example.core.engine.ReconstructedNode) -> com.example.core.engine.ReconstructionOutput = { node ->
                    val cls = dexLookup.findForNode(node)
                        ?: if (mayHaveUnindexedDex) repo.findDexClassForNode(pid, node) else null
                    engine.backendManager.reconstructNode(
                        workspaceArchive = sourceFile,
                        tempDexDir = tempDexDir,
                        node = node,
                        classSummary = cls,
                        requestedBackend = node.recommendedBackend,
                        projectMetaJson = project.metadataJson,
                        bypassCache = false
                    )
                }

                val summary = withContext(Dispatchers.IO) {
                    if (com.example.core.nativecore.NativeBridge.isAvailable) {
                        val tempZip = File(app.cacheDir, "export_${System.nanoTime()}.zip")
                        try {
                            val res = engine.exporter.exportProjectZipFastToFile(
                                sourceFile = sourceFile,
                                targetZipFile = tempZip,
                                projectName = project.displayName,
                                nodes = nodes,
                                metadataJson = project.metadataJson,
                                renderNodeContent = renderFn,
                                onProgress = { cur, total, name ->
                                    _exportProgressText.value = "Exporting $cur/$total: $name"
                                }
                            )
                            app.contentResolver.openOutputStream(uri)?.use { out ->
                                tempZip.inputStream().buffered(256 * 1024).use { input ->
                                    input.copyTo(out, 256 * 1024)
                                }
                            } ?: throw IllegalStateException("Unable to open destination ZIP stream.")
                            res
                        } finally {
                            runCatching { tempZip.delete() }
                        }
                    } else {
                        app.contentResolver.openOutputStream(uri)?.use { out ->
                            engine.exporter.exportProjectZip(
                                sourceFile = sourceFile,
                                projectName = project.displayName,
                                nodes = nodes,
                                metadataJson = project.metadataJson,
                                outputStream = out,
                                renderNodeContent = renderFn,
                                onProgress = { cur, total, name ->
                                    _exportProgressText.value = "Exporting $cur/$total: $name"
                                }
                            )
                        } ?: throw IllegalStateException("Unable to open destination ZIP stream.")
                    }
                }
                val capNote = if (summary.wasTruncated) " (prioritized subset of ${summary.totalCandidates})" else ""
                _statusMessage.value = "Exported ${summary.exportedFiles} files$capNote (${summary.approxBytesWritten / 1024} KB)"
            }.onFailure { ex ->
                _statusMessage.value = "Export failed: ${ex.message}"
            }
            _isExporting.value = false
            _exportProgressText.value = ""
            resourceManager.refreshMemoryState()
        }
    }

    fun validateActiveProjectAgainstCorpus() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            val project = repo.getProject(pid) ?: return@launch
            val nodes = repo.getAllNodesBounded(pid, limit = 1200)
            val report = withContext(Dispatchers.Default) {
                corpusManager.validateProject(
                    projectId = pid,
                    detectedFramework = project.primaryFramework,
                    nodes = nodes,
                    dexClassCount = project.classCount
                )
            }
            _lastValidation.value = report
            _statusMessage.value = "Validation complete: ${(report.overallScore * 100).toInt()}% match vs ${report.matchedTemplateId}"
        }
    }

    fun runMemoryBenchmark() {
        viewModelScope.launch {
            val pid = _activeProjectId.value
            val project = pid?.let { repo.getProject(it) }
            val result = if (project != null) {
                val nodes = repo.getAllNodesBounded(project.projectId, 200)
                val sampleNode = nodes.firstOrNull { it.kind == NodeKind.DEX_CLASS }
                    ?: nodes.firstOrNull { it.kind != NodeKind.FOLDER }
                val sampleClass = sampleNode?.let { repo.findDexClassForNode(project.projectId, it) }
                engine.runSelfMemoryBenchmark(
                    workspaceFile = File(project.workspacePath),
                    tempDexDir = WorkspacePaths.tempDexDir(app.filesDir, project.projectId),
                    sampleNode = sampleNode,
                    sampleClass = sampleClass,
                    metadataJson = project.metadataJson
                )
            } else {
                val selfApk = File(app.applicationInfo.sourceDir)
                engine.runSelfMemoryBenchmark(
                    workspaceFile = selfApk,
                    tempDexDir = File(app.cacheDir, "bench_dex").apply { mkdirs() },
                    sampleNode = null,
                    sampleClass = null,
                    metadataJson = "{}"
                )
            }
            _lastBenchmark.value = result
            _statusMessage.value = "Benchmark completed in ${result.durationMs} ms"
            resourceManager.refreshMemoryState()
        }
    }

    fun clearCaches() {
        cacheManager.clearAll()
        engine.backendManager.releaseIdleHandles()
        threatDb.releaseCache()
        updateManager.clearStagedUpdates()
        resourceManager.clearPressureFlag()
        _statusMessage.value = "All LRU caches, disk spill files, staged updates, and idle JADX handles released."
    }

    // ---- Malware Scanner & Threat Database Actions ----

    private suspend fun runPostImportSecurityPass(
        bundle: com.example.core.engine.SourceReconstructionEngine.AnalysisBundle
    ): MalwareScanReport? {
        val workspaceFile = File(bundle.workspacePath)
        val sandboxRes = if (workspaceFile.exists()) {
            runCatching { sandboxManager.inspectFileInSandbox(workspaceFile) }.getOrNull()
        } else null
        if (sandboxRes != null) {
            _lastSandboxInspection.value = sandboxRes
        }

        val uiCfg = _appUiConfig.value
        if (!uiCfg.autoMalwareScan) return null

        _isScanningMalware.value = true
        return try {
            val report = withContext(Dispatchers.Default) {
                malwareEngine.scanWorkspaceBundle(
                    bundle = bundle,
                    sensitivity = uiCfg.scanSensitivity,
                    scannedInSandbox = true,
                    sandboxProcessIsolated = sandboxRes?.ranInIsolatedProcess ?: false
                )
            }
            val privacy = withContext(Dispatchers.IO) {
                PermissionPrivacyXRay.analyzeWorkspace(bundle)
            }
            _privacyXRayReport.value = privacy
            repo.saveMalwareScan(report)
            _activeScanReport.value = report
            report
        } finally {
            _isScanningMalware.value = false
        }
    }

    private fun buildAnalysisStatusSummary(
        name: String,
        nodeCount: Int,
        report: MalwareScanReport?
    ): String {
        val base = "Analyzed $name ($nodeCount nodes)"
        if (report == null || !sandboxManager.config.value.securityNotificationsEnabled) return base
        return when {
            report.confirmedMaliciousCount > 0 ->
                "$base • ALERT: ${report.confirmedMaliciousCount} confirmed threat(s) detected"
            report.suspiciousCount > 0 ->
                "$base • Notice: ${report.suspiciousCount} suspicious indicator(s)"
            else -> "$base • Security scan clean"
        }
    }

    fun scanActiveProjectForMalware() {
        val pid = _activeProjectId.value
        if (pid == null) {
            _statusMessage.value = "Open or import a workspace first to run a malware scan."
            return
        }
        viewModelScope.launch {
            val project = repo.getProject(pid)
            if (project == null) {
                _statusMessage.value = "Active project record was not found."
                return@launch
            }
            _isScanningMalware.value = true
            runCatching {
                val workspaceFile = File(project.workspacePath)
                val sandboxRes = if (workspaceFile.exists()) sandboxManager.inspectFileInSandbox(workspaceFile) else null
                if (sandboxRes != null) _lastSandboxInspection.value = sandboxRes
                val nodes = repo.getAllNodesBounded(pid, limit = 800)
                val report = withContext(Dispatchers.IO) {
                    val tempUnits = LinkedHashMap<String, String>()
                    val projectDir = workspaceFile.parentFile
                    val decompTxt = projectDir?.let { File(it, "decompiled_sources.txt") }
                    if (decompTxt != null && decompTxt.exists()) {
                        var currentClass = "decompiled_sources.txt"
                        val sb = StringBuilder()
                        decompTxt.bufferedReader().useLines { lines ->
                            lines.take(12000).forEach { line ->
                                if (line.startsWith("// CLASS: ")) {
                                    if (sb.isNotEmpty()) {
                                        tempUnits[currentClass] = sb.toString()
                                        sb.clear()
                                    }
                                    currentClass = line.removePrefix("// CLASS: ").trim().ifBlank { currentClass }
                                } else if (sb.length < 256 * 1024) {
                                    sb.append(line).append('\n')
                                }
                            }
                        }
                        if (sb.isNotEmpty()) tempUnits[currentClass] = sb.toString()
                    }
                    val sourcesDir = projectDir?.let { File(it, "sources") }
                    if (sourcesDir != null && sourcesDir.exists()) {
                        sourcesDir.walkTopDown().filter { it.isFile }.take(120).forEach { f ->
                            val rel = f.relativeToOrSelf(sourcesDir).invariantSeparatorsPath
                            runCatching {
                                tempUnits[rel] = f.readText().take(256 * 1024)
                            }
                        }
                    }
                    nodes.filter {
                        it.summary.contains("webhook", ignoreCase = true) ||
                            it.summary.contains("socket", ignoreCase = true) ||
                            it.summary.contains("unprotect", ignoreCase = true)
                    }.take(24).forEach { n ->
                        tempUnits[n.virtualPath] = "${n.displayName}\n${n.summary}"
                    }
                    val scanOut = malwareEngine.scanSourceUnits(
                        projectId = pid,
                        targetName = project.displayName,
                        targetSha256 = project.sha256,
                        units = tempUnits,
                        sensitivity = _appUiConfig.value.scanSensitivity,
                        scannedInSandbox = true,
                        sandboxProcessIsolated = sandboxRes?.ranInIsolatedProcess ?: false
                    )
                    val privacy = PermissionPrivacyXRay.analyzeFromCorpus(
                        targetName = project.displayName,
                        declaredPermissions = PermissionPrivacyXRay.extractPermissionsFromArchive(workspaceFile),
                        sourceUnits = tempUnits
                    )
                    scanOut to privacy
                }
                val (scanRep, privacyRep) = report
                _privacyXRayReport.value = privacyRep
                repo.saveMalwareScan(scanRep)
                _activeScanReport.value = scanRep
                _statusMessage.value = "Scan finished: ${scanRep.overallRiskLevel.label} (${scanRep.findings.size} findings)"
            }.onFailure { ex ->
                _statusMessage.value = "Malware scan failed: ${ex.message}"
            }
            _isScanningMalware.value = false
        }
    }

    fun refreshPrivacyXRayForActiveProject() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            val project = repo.getProject(pid) ?: return@launch
            val nodes = repo.getAllNodesBounded(pid, limit = 600)
            val privacy = withContext(Dispatchers.IO) {
                val workspaceFile = File(project.workspacePath)
                val units = LinkedHashMap<String, String>()
                val projectDir = workspaceFile.parentFile
                val decompTxt = projectDir?.let { File(it, "decompiled_sources.txt") }
                if (decompTxt != null && decompTxt.exists()) {
                    var curClass = "decompiled_sources.txt"
                    val sb = StringBuilder()
                    decompTxt.bufferedReader().useLines { lines ->
                        lines.take(8000).forEach { line ->
                            if (line.startsWith("// CLASS: ")) {
                                if (sb.isNotEmpty()) {
                                    units[curClass] = sb.toString()
                                    sb.clear()
                                }
                                curClass = line.removePrefix("// CLASS: ").trim().ifBlank { curClass }
                            } else if (sb.length < 128 * 1024) {
                                sb.append(line).append('\n')
                            }
                        }
                    }
                    if (sb.isNotEmpty()) units[curClass] = sb.toString()
                }
                nodes.forEach { n ->
                    if (units.size < 450) {
                        units.putIfAbsent(n.virtualPath, "${n.displayName}\n${n.virtualPath}\n${n.summary}")
                    }
                }
                PermissionPrivacyXRay.analyzeFromCorpus(
                    targetName = project.displayName,
                    declaredPermissions = PermissionPrivacyXRay.extractPermissionsFromArchive(workspaceFile),
                    sourceUnits = units
                )
            }
            _privacyXRayReport.value = privacy
        }
    }

    fun selectScanReport(report: MalwareScanReport) {
        _activeScanReport.value = report
    }

    fun deleteScanReport(scanId: String) {
        viewModelScope.launch {
            repo.deleteMalwareScan(scanId)
            if (_activeScanReport.value?.scanId == scanId) {
                _activeScanReport.value = null
            }
        }
    }

    fun clearAllScanHistory() {
        viewModelScope.launch {
            repo.clearMalwareScans()
            _activeScanReport.value = null
            _statusMessage.value = "Malware scan history cleared."
        }
    }

    fun loadThreatDetail(summary: ThreatDatabaseEntrySummary) {
        viewModelScope.launch {
            val detail = withContext(Dispatchers.IO) { threatDb.loadEntryDetail(summary) }
            _selectedThreatDetail.value = detail
        }
    }

    fun clearSelectedThreatDetail() {
        _selectedThreatDetail.value = null
    }

    fun reloadThreatDatabase() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                threatDb.releaseCache()
                threatDb.ensureIndexed(forceRebuild = true)
                _threatDbModules.value = threatDb.getModuleStats()
                _threatDbSummaries.value = threatDb.getIndexedSummaries()
            }
            _statusMessage.value = "Threat database reloaded (${_threatDbSummaries.value.size} rules across ${_threatDbModules.value.size} modules)."
        }
    }

    // ---- Security Sandbox Actions ----

    fun updateSandboxConfig(updated: SandboxConfig) {
        sandboxManager.updateConfig(updated)
    }

    fun clearSandboxAuditLog() {
        sandboxManager.clearAuditLog()
        _statusMessage.value = "Sandbox audit trail cleared."
    }

    fun inspectActiveWorkspaceInSandbox() {
        val pid = _activeProjectId.value
        viewModelScope.launch {
            val project = pid?.let { repo.getProject(it) }
            val file = project?.workspacePath?.let(::File)?.takeIf { it.exists() }
                ?: File(app.applicationInfo.sourceDir)
            val result = sandboxManager.inspectFileInSandbox(file)
            _lastSandboxInspection.value = result
            _statusMessage.value = if (result.isMalformed || result.blockedOperations.isNotEmpty()) {
                "Sandbox blocked suspicious structure in ${result.fileName}"
            } else {
                "Sandbox verified ${result.fileName} (${result.headerFormat})"
            }
        }
    }

    fun runDisposableDynamicTrace() {
        val pid = _activeProjectId.value
        viewModelScope.launch {
            val project = pid?.let { repo.getProject(it) }
            val file = project?.workspacePath?.let(::File)?.takeIf { it.exists() }
                ?: File(app.applicationInfo.sourceDir)
            val result = sandboxManager.runDisposableTraceIfAuthorized(file)
            result.onSuccess { trace ->
                _lastDynamicTrace.value = trace
                _statusMessage.value = "Dry-trace complete (${trace.observedBehaviorEvents.size} events)"
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Dynamic analysis not authorized."
            }
        }
    }

    // ---- GitHub Release Auto-Updater Actions ----

    fun checkForUpdates(manual: Boolean = true) {
        viewModelScope.launch {
            updateManager.checkForUpdates(manual = manual)
        }
    }

    fun downloadAndVerifyUpdate(release: GitHubReleaseInfo) {
        viewModelScope.launch {
            updateManager.downloadAndVerifyRelease(release)
        }
    }

    fun cancelUpdateDownload() {
        updateManager.cancelDownload()
    }

    fun dismissUpdateBanner(tagName: String) {
        updateManager.dismissReleaseBanner(tagName)
    }

    fun updateUpdateSettings(updated: UpdateSettings) {
        updateManager.updateSettings(updated)
    }

    fun buildOpenReleasePageIntent(release: GitHubReleaseInfo) =
        updateManager.buildOpenReleasePageIntent(release)

    fun exportVerifiedUpdateToUri(stagedPath: String, destUri: Uri) {
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                updateManager.exportVerifiedApkToUri(stagedPath, destUri)
            }
            res.onSuccess { bytes ->
                _statusMessage.value = "Saved verified APK (${bytes / 1024} KB)"
            }.onFailure { ex ->
                _statusMessage.value = ex.message ?: "Failed to export verified APK."
            }
        }
    }

    fun simulateTrimMemory() {
        @Suppress("DEPRECATION")
        resourceManager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        _statusMessage.value = "Trimmed caches & closed idle handles (TRIM_MEMORY_RUNNING_LOW)."
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repo.deleteProjectAndFiles(projectId, workspacesRoot)
            val remainingTabs = _openInspectorTabs.value.filterNot { it.projectId == projectId }
            _openInspectorTabs.value = remainingTabs
            if (_inspectorState.value.node?.projectId == projectId) {
                val fallback = remainingTabs.lastOrNull()
                if (fallback != null) switchInspectorTab(fallback.node.virtualPath)
                else _inspectorState.value = InspectorState()
            }
            if (_activeProjectId.value == projectId) {
                _activeProjectId.value = null
                _explorerNodes.value = emptyList()
                _searchResults.value = emptyList()
            }
            _statusMessage.value = "Workspace removed."
        }
    }

    fun refreshMemory() {
        resourceManager.refreshMemoryState()
    }

    private fun queryDisplayName(uri: Uri): String? {
        return runCatching {
            app.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    // ---- #15 AI Explain & Deobfuscate ----

    fun explainCodeWithAi(fileName: String, backendName: String, code: String) {
        aiExplainJob?.cancel()
        _aiExplainLoading.value = true
        _aiExplainError.value = null
        _aiExplainText.value = ""
        aiExplainJob = viewModelScope.launch {
            runCatching {
                aiRepository.explainAndDeobfuscateCode(
                    fileName = fileName,
                    backendName = backendName,
                    codeExcerpt = code,
                    onPartialOutput = { partial ->
                        _aiExplainText.value = partial
                    }
                )
            }.onSuccess { full ->
                _aiExplainText.value = full
                _aiExplainLoading.value = false
            }.onFailure { err ->
                _aiExplainLoading.value = false
                _aiExplainError.value = err.message ?: "Unable to analyze snippet with AI."
            }
        }
    }

    fun dismissAiExplain() {
        aiExplainJob?.cancel()
        aiExplainJob = null
        _aiExplainLoading.value = false
        _aiExplainError.value = null
        _aiExplainText.value = null
    }

    // ---- #2 & #6 Split-Screen Diff & Package Version Diff ----

    fun updateSideBySideDiffInputs(
        leftTitle: String = _diffLeftTitle.value,
        leftText: String = _diffLeftText.value,
        rightTitle: String = _diffRightTitle.value,
        rightText: String = _diffRightText.value
    ) {
        _diffLeftTitle.value = leftTitle
        _diffLeftText.value = leftText
        _diffRightTitle.value = rightTitle
        _diffRightText.value = rightText
        viewModelScope.launch {
            val res = withContext(Dispatchers.Default) {
                PackageDiffEngine.computeSideBySideDiff(leftText, rightText)
            }
            _sideBySideDiffResult.value = res
        }
    }

    fun stageInspectorIntoDiff(title: String, code: String) {
        if (_diffLeftText.value.isBlank()) {
            updateSideBySideDiffInputs(leftTitle = title, leftText = code)
            _statusMessage.value = "Loaded '$title' into Left Diff pane."
        } else {
            updateSideBySideDiffInputs(rightTitle = title, rightText = code)
            _statusMessage.value = "Loaded '$title' into Right Diff pane."
        }
    }

    fun compareTwoPackageUris(leftUri: Uri?, rightUri: Uri?) {
        viewModelScope.launch {
            _isDiffRunning.value = true
            runCatching {
                val activeProj = _activeProjectId.value?.let { repo.getProject(it) }
                val diffDir = File(app.cacheDir, "pkg_diff").apply { mkdirs() }
                val leftFile = when {
                    leftUri != null -> copyUriToTempFile(leftUri, diffDir, "left_pkg")
                    activeProj != null -> File(activeProj.workspacePath)
                    else -> throw IllegalStateException("Select a baseline APK/ZIP package.")
                }
                val rightFile = when {
                    rightUri != null -> copyUriToTempFile(rightUri, diffDir, "right_pkg")
                    else -> throw IllegalStateException("Select a target APK/ZIP package to compare.")
                }
                lastLeftDiffArchive = leftFile
                lastRightDiffArchive = rightFile
                val report = withContext(Dispatchers.IO) {
                    PackageDiffEngine.diffArchives(leftFile, rightFile, engine.archiveReader)
                }
                _packageDiffReport.value = report
                _statusMessage.value = "Diff complete: +${report.addedEntries.size} added, -${report.removedEntries.size} removed, ${report.modifiedEntries.size} modified."
            }.onFailure { err ->
                _statusMessage.value = "Package diff error: ${err.message}"
            }
            _isDiffRunning.value = false
        }
    }

    fun loadPackageEntryIntoSplitDiff(entryPath: String) {
        val lFile = lastLeftDiffArchive ?: return
        val rFile = lastRightDiffArchive ?: return
        viewModelScope.launch {
            val (lText, rText) = withContext(Dispatchers.IO) {
                PackageDiffEngine.readEntryTextForDiff(lFile, entryPath) to
                    PackageDiffEngine.readEntryTextForDiff(rFile, entryPath)
            }
            updateSideBySideDiffInputs(
                leftTitle = "${lFile.name}:$entryPath",
                leftText = lText,
                rightTitle = "${rFile.name}:$entryPath",
                rightText = rText
            )
        }
    }

    private suspend fun copyUriToTempFile(uri: Uri, dir: File, prefix: String): File = withContext(Dispatchers.IO) {
        val name = (queryDisplayName(uri) ?: "${prefix}.apk").replace(Regex("[^A-Za-z0-9._-]"), "_")
        val out = File(dir, "${prefix}_$name")
        app.contentResolver.openInputStream(uri)?.use { inp ->
            out.outputStream().use { dst -> inp.copyTo(dst) }
        } ?: throw IllegalStateException("Unable to open URI for $name")
        out
    }

    // ---- #8 & #12 Call Graph + Native Cross-Referencer ----

    fun loadCallGraphForActiveProject() {
        val pid = _activeProjectId.value ?: run {
            _statusMessage.value = "Open or select a project first."
            return
        }
        viewModelScope.launch {
            _isAnalyzingCallGraph.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                val archive = File(proj.workspacePath)
                withContext(Dispatchers.IO) {
                    CrossRefAndCallGraphAnalyzer.buildCallGraphFromArchive(archive)
                }
            }.onSuccess { result ->
                _callGraphResult.value = result
            }.onFailure { err ->
                _statusMessage.value = "Call graph error: ${err.message}"
            }
            _isAnalyzingCallGraph.value = false
        }
    }

    fun analyzeNativeXrefsForActiveProject(preferredEntryPath: String? = null) {
        val pid = _activeProjectId.value ?: run {
            _statusMessage.value = "Open or select a project first."
            return
        }
        viewModelScope.launch {
            _isAnalyzingCallGraph.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                val archive = File(proj.workspacePath)
                val nodes = repo.getNodesByKinds(pid, listOf(NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY))
                val targetNode = nodes.firstOrNull { preferredEntryPath == null || it.rawArchivePath == preferredEntryPath || it.virtualPath == preferredEntryPath }
                    ?: nodes.firstOrNull()
                withContext(Dispatchers.IO) {
                    val bytes: ByteArray
                    val targetName: String
                    if (targetNode?.rawArchivePath != null && engine.archiveReader.isZipArchive(archive)) {
                        bytes = engine.archiveReader.readEntryBounded(archive, targetNode.rawArchivePath, 2 * 1024 * 1024).bytes
                        targetName = targetNode.displayName
                    } else {
                        bytes = archive.inputStream().use { it.readNBytes(2 * 1024 * 1024) }
                        targetName = archive.name
                    }
                    val elfInfo = NativeCppBackend(engine.archiveReader).inspectElf(bytes)
                    CrossRefAndCallGraphAnalyzer.analyzeNativeCrossReferences(bytes, targetName, elfInfo)
                }
            }.onSuccess { report ->
                _nativeXrefReport.value = report
            }.onFailure { err ->
                _statusMessage.value = "Native cross-reference error: ${err.message}"
            }
            _isAnalyzingCallGraph.value = false
        }
    }

    // ---- #9 Game Asset Browser ----

    fun scanActiveProjectGameAssets() {
        val pid = _activeProjectId.value ?: run {
            _statusMessage.value = "Open or select a project first."
            return
        }
        viewModelScope.launch {
            _isInspectingAssets.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                withContext(Dispatchers.IO) {
                    GameAssetInspector.inspectArchive(File(proj.workspacePath))
                }
            }.onSuccess { catalog ->
                _gameAssetCatalog.value = catalog
            }.onFailure { err ->
                _statusMessage.value = "Asset scan failed: ${err.message}"
            }
            _isInspectingAssets.value = false
        }
    }

    // ---- #10 Batch Decompile Queue ----

    fun enqueueBatchUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val newItems = uris.map { uri ->
            BatchQueueItem(
                id = UUID.randomUUID().toString().take(8),
                displayName = queryDisplayName(uri) ?: uri.lastPathSegment ?: "archive.apk",
                uriString = uri.toString(),
                status = BatchJobStatus.QUEUED,
                progress = 0f,
                stageNote = "Queued for sequential decompilation"
            )
        }
        _batchQueue.value = _batchQueue.value + newItems
        if (!_isBatchRunning.value) {
            processNextBatchQueue()
        }
    }

    private fun processNextBatchQueue() {
        viewModelScope.launch {
            _isBatchRunning.value = true
            while (true) {
                val next = _batchQueue.value.firstOrNull { it.status == BatchJobStatus.QUEUED } ?: break
                updateBatchItem(next.id) { it.copy(status = BatchJobStatus.RUNNING, progress = 0.08f, stageNote = "Opening stream…") }
                runCatching {
                    val uri = Uri.parse(next.uriString ?: error("Missing URI"))
                    val bundle = engine.analyzeUri(
                        uri = uri,
                        displayName = next.displayName,
                        workspaceRoot = workspacesRoot,
                        onProgress = { work ->
                            if (work is AnalysisProgress.Working) {
                                updateBatchItem(next.id) {
                                    it.copy(progress = work.fraction, stageNote = "${work.stage}: ${work.detail}")
                                }
                            }
                        }
                    )
                    val extraSymbols = withContext(Dispatchers.IO) { buildExtraSymbols(bundle) }
                    repo.persistAnalysis(bundle, extraSymbols)
                    runPostImportSecurityPass(bundle)
                    bundle
                }.onSuccess { bundle ->
                    updateBatchItem(next.id) {
                        it.copy(
                            status = BatchJobStatus.COMPLETED,
                            progress = 1f,
                            stageNote = "Done (${bundle.nodes.size} nodes, ${bundle.primaryFramework})",
                            resultProjectId = bundle.projectId
                        )
                    }
                }.onFailure { err ->
                    updateBatchItem(next.id) {
                        it.copy(
                            status = BatchJobStatus.FAILED,
                            progress = 1f,
                            stageNote = "Failed",
                            errorMessage = err.message ?: "Decompile error"
                        )
                    }
                }
            }
            _isBatchRunning.value = false
            resourceManager.refreshMemoryState()
        }
    }

    private fun updateBatchItem(id: String, transform: (BatchQueueItem) -> BatchQueueItem) {
        _batchQueue.value = _batchQueue.value.map { if (it.id == id) transform(it) else it }
    }

    fun clearCompletedBatchItems() {
        _batchQueue.value = _batchQueue.value.filter { it.status == BatchJobStatus.QUEUED || it.status == BatchJobStatus.RUNNING }
    }

    // ---- #14 / #16 / #18 Project Tools ----

    fun runProjectRegexSearch(pattern: String, replacement: String, ignoreCase: Boolean) {
        val pid = _activeProjectId.value ?: run {
            _statusMessage.value = "Open or select a project first."
            return
        }
        viewModelScope.launch {
            _isRunningProjectTool.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                withContext(Dispatchers.IO) {
                    ProjectToolsEngine.searchProjectRegex(File(proj.workspacePath), pattern, replacement, ignoreCase)
                }
            }.onSuccess { report ->
                _regexReport.value = report
            }.onFailure { err ->
                _statusMessage.value = "Regex search error: ${err.message}"
            }
            _isRunningProjectTool.value = false
        }
    }

    fun loadProjectDependencies() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            _isRunningProjectTool.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                val dex = repo.getDexClassesBounded(pid, 10_000)
                val libs = repo.getNodesByKinds(pid, listOf(NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE)).map { it.displayName }
                withContext(Dispatchers.IO) {
                    ProjectToolsEngine.extractDependencyTree(File(proj.workspacePath), dex, libs)
                }
            }.onSuccess { groups ->
                _dependencyGroups.value = groups
            }.onFailure { err ->
                _statusMessage.value = "Dependency scan failed: ${err.message}"
            }
            _isRunningProjectTool.value = false
        }
    }

    fun extractActiveProjectEndpointsAndSecrets() {
        val pid = _activeProjectId.value ?: return
        viewModelScope.launch {
            _isRunningProjectTool.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                val strHits = repo.searchSymbols(pid, "", "STRING").first.map { it.name }
                withContext(Dispatchers.IO) {
                    ProjectToolsEngine.extractEndpointsAndSecrets(File(proj.workspacePath), strHits)
                }
            }.onSuccess { list ->
                _extractedIndicators.value = list
            }.onFailure { err ->
                _statusMessage.value = "Endpoint scan failed: ${err.message}"
            }
            _isRunningProjectTool.value = false
        }
    }

    // ---- #17 APK Repack & Debug Signer ----

    fun runRepackAndDebugSign(patchEntryPath: String?, patchText: String?) {
        val pid = _activeProjectId.value ?: run {
            _statusMessage.value = "Open an APK or ZIP project first to repack."
            return
        }
        viewModelScope.launch {
            _isRepacking.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                val sourceFile = File(proj.workspacePath)
                val outDir = File(app.cacheDir, "repack_out").apply { mkdirs() }
                val baseName = proj.displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outApk = File(outDir, "${baseName}_debug_signed.apk")
                val overrides = if (!patchEntryPath.isNullOrBlank() && patchText != null) {
                    mapOf(patchEntryPath.trim() to patchText.toByteArray(Charsets.UTF_8))
                } else emptyMap()
                withContext(Dispatchers.IO) {
                    ApkRepackSigner.repackAndDebugSign(sourceFile, outApk, overrides)
                }
            }.onSuccess { res ->
                _repackResult.value = res
                _statusMessage.value = "Repacked & debug-signed ${res.outputFile.name} (${res.entryCount} entries)"
            }.onFailure { err ->
                _statusMessage.value = "Repack failed: ${err.message}"
            }
            _isRepacking.value = false
        }
    }

    fun runSmaliDexPatchAndSign(
        classDescriptor: String,
        methodName: String,
        action: com.example.core.engine.SmaliDexPatcher.PatchAction,
        matchText: String,
        replacementText: String
    ) {
        val pid = _activeProjectId.value ?: run {
            _statusMessage.value = "Open an APK or ZIP project first to patch DEX bytecode."
            return
        }
        viewModelScope.launch {
            _isRepacking.value = true
            runCatching {
                val proj = repo.getProject(pid) ?: throw IllegalStateException("Project not found.")
                val sourceFile = File(proj.workspacePath)
                val outDir = File(app.cacheDir, "repack_out").apply { mkdirs() }
                val workDir = File(app.cacheDir, "dex_patch_work").apply { mkdirs() }
                val baseName = proj.displayName.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_")
                val outApk = File(outDir, "${baseName}_patched_signed.apk")
                val spec = com.example.core.engine.SmaliDexPatcher.SmaliPatchSpec(
                    classDescriptor = classDescriptor,
                    methodName = methodName,
                    action = action,
                    matchText = matchText,
                    replacementText = replacementText
                )
                withContext(Dispatchers.IO) {
                    com.example.core.engine.SmaliDexPatcher.patchApkAndDebugSign(
                        sourceArchive = sourceFile,
                        outputApk = outApk,
                        workDir = workDir,
                        spec = spec
                    ).getOrThrow()
                }
            }.onSuccess { (patchRes, repack) ->
                _repackResult.value = repack
                _statusMessage.value = "${patchRes.summary} -> signed ${repack.outputFile.name}"
            }.onFailure { err ->
                _statusMessage.value = "DEX patch failed: ${err.message}"
            }
            _isRepacking.value = false
        }
    }

    fun exportRepackedApkToUri(destUri: Uri) {
        val staged = _repackResult.value?.outputFile ?: return
        if (!staged.exists()) return
        viewModelScope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching {
                    app.contentResolver.openOutputStream(destUri)?.use { out ->
                        staged.inputStream().use { inp -> inp.copyTo(out) }
                    } ?: error("Cannot open output destination")
                    staged.length()
                }
            }
            res.onSuccess { bytes ->
                _statusMessage.value = "Exported signed APK (${bytes / 1024} KB)"
            }.onFailure { err ->
                _statusMessage.value = "Export failed: ${err.message}"
            }
        }
    }

    // ---- #20 Release Changelog & Diagnostic ZIP Bundle ----

    fun buildReleaseChangelogPreview(): GitHubReleaseInfo {
        val cached = when (val st = updateManager.state.value) {
            is UpdateCheckState.UpdateAvailable -> st.release
            is UpdateCheckState.Downloading -> st.release
            is UpdateCheckState.Verifying -> st.release
            is UpdateCheckState.VerifiedReady -> st.release
            is UpdateCheckState.VerificationRejected -> st.release
            else -> null
        }
        if (cached != null) return cached

        val lastVerified = updateManager.history.value.firstOrNull()
        val verificationNote = if (lastVerified != null) {
            "Last check: ${lastVerified.versionTag} • ${lastVerified.status} (${lastVerified.detail})"
        } else {
            "SHA-256 & APK signing identity verification ready"
        }

        return GitHubReleaseInfo(
            tagName = "v${BuildConfig.VERSION_NAME}",
            normalizedVersion = BuildConfig.VERSION_NAME,
            title = "ByteLab v${BuildConfig.VERSION_NAME} (Code ${BuildConfig.VERSION_CODE})",
            changelogBody = buildString {
                appendLine("What's New in ByteLab v${BuildConfig.VERSION_NAME}:")
                appendLine("• Upgraded .NET PE metadata + IL disassembler, ARM64/ARM32/x86_64 native ELF disassembler, and Python 3.8–3.14 .pyc control-flow decompiler.")
                appendLine("• Full Godot .gdc / RSRC / .sparsepck extractor + Unity IL2CPP global-metadata.dat restorer & .import media companion loader.")
                appendLine("• Built-in OGV/Theora container & frame decoder with automatic fallback playback.")
                appendLine("• Inline Smali DEX patcher + auto debug-signer, multi-layer deobfuscation & string decryptors, and Permission-to-Class Privacy X-Ray.")
                appendLine("• Multi-tab IDE workspace with syntax palettes (Dracula, Monokai, Tokyo Night, Nord), pinch-to-zoom, and 1-tap Diagnostic ZIP export.")
                appendLine()
                appendLine("Verification status: $verificationNote")
            }.trim(),
            publishedAt = "Installed Build",
            htmlUrl = com.example.core.updater.GitHubUpdateManager.REPO_URL + "/releases",
            isPrerelease = false,
            expectedSha256 = null
        )
    }

    fun createDiagnosticBundleZip(outDir: File): File {
        val activeId = _activeProjectId.value
        val activeProj = projects.value.firstOrNull { it.projectId == activeId }
        val runtime = _runtimeState.value
        val scan = _activeScanReport.value
        val privacy = _privacyXRayReport.value
        val updateSummary = when (val st = updateManager.state.value) {
            is UpdateCheckState.Idle -> "Idle (v${BuildConfig.VERSION_NAME})"
            is UpdateCheckState.Checking -> "Checking GitHub Releases..."
            is UpdateCheckState.UpToDate -> "Up-to-date (v${st.currentVersion})"
            is UpdateCheckState.UpdateAvailable -> "Update available: ${st.release.tagName} (SHA-256: ${st.release.expectedSha256?.take(12) ?: "none"})"
            is UpdateCheckState.Downloading -> "Downloading ${st.release.tagName} (${(st.fraction * 100).toInt()}%)"
            is UpdateCheckState.Verifying -> "Verifying SHA-256 & APK signature for ${st.release.tagName}"
            is UpdateCheckState.VerifiedReady -> "Verified Ready: ${st.release.tagName} (SHA-256 ${if (st.verification.sha256Matched) "matched" else "unverified"}, sig ${if (st.verification.signatureMatched) "matched" else "mismatch"})"
            is UpdateCheckState.VerificationRejected -> "Rejected ${st.release.tagName}: ${st.verification.failureReason ?: "failed"}"
            is UpdateCheckState.Error -> "Error: ${st.message}"
        }
        val historyLines = updateManager.history.value.map { item ->
            "${item.versionTag} | ${item.status} | verified=${item.verified} | ${item.detail}"
        }
        val outFile = File(outDir, "bytelab_diagnostics_${System.currentTimeMillis()}.zip")
        return DiagnosticBundleExporter.exportDiagnosticZip(
            outFile = outFile,
            input = DiagnosticBundleExporter.DiagnosticSnapshotInput(
                nativeCoreLoaded = runtime.nativeCoreLoaded,
                nativeAbiInfo = runtime.supportedAbis.joinToString(", "),
                activeProjectName = activeProj?.displayName,
                activeProjectPath = activeProj?.workspacePath,
                activeScanRisk = scan?.let { "${it.overallRiskLevel.name} (${it.findings.size} findings, score ${it.overallScore}/100)" },
                privacyGrade = privacy?.let { "Grade ${it.privacyGrade} (${it.privacyRiskScore}/100, ${it.declaredPermissionsCount} permissions)" },
                updateStatusSummary = updateSummary,
                updateHistoryLines = historyLines,
                crashLogText = CrashReporter.readLastCrash(app),
                extraNotes = listOf(
                    "Open Inspector Tabs: ${_openInspectorTabs.value.size}",
                    "Syntax Theme: ${_codeEditorSettings.value.syntaxTheme.displayName}",
                    "UI Theme: ${_appUiConfig.value.themeMode.label}"
                )
            ),
            context = app
        )
    }
}
