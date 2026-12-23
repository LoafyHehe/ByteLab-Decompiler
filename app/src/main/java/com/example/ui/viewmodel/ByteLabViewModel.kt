package com.example.ui.viewmodel

import android.app.Application
import android.content.ComponentCallbacks2
import android.graphics.BitmapFactory
import android.graphics.drawable.Drawable
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ByteLabApp
import com.example.core.editor.CodeEditorPreferences
import com.example.core.editor.CodeEditorSettings
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.BackendType
import com.example.core.engine.BenchmarkResult
import com.example.core.engine.ClipboardOp
import com.example.core.engine.CorpusValidationReport
import com.example.core.engine.DeviceCategoryFilter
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
import com.example.data.ProjectEntity
import com.example.data.SymbolEntity
import com.example.ui.screens.InstalledAppFilter
import com.example.ui.screens.InstalledAppSort
import com.example.ui.screens.InstalledAppsUiState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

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

class ByteLabViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ByteLabApp
    private val engine = app.engine
    private val repo = app.repository
    private val resourceManager = app.resourceManager
    private val cacheManager = app.cacheManager
    private val corpusManager = app.corpusManager
    private val shizukuManager = app.shizukuManager
    private val deviceBrowser = DeviceFileBrowser(application)
    private val installedAppProvider = AndroidInstalledAppProvider(application)
    private val workspacesRoot = WorkspacePaths.workspacesDir(application.filesDir)

    val projects: StateFlow<List<ProjectEntity>> = repo.projects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val memoryState: StateFlow<MemorySnapshot> = resourceManager.memoryState
    private val _runtimeState = MutableStateFlow(RuntimeStatus.snapshot(application))
    val runtimeState: StateFlow<RuntimeStatusReport> = _runtimeState.asStateFlow()
    val shizukuStatus: StateFlow<ShizukuAccessManager.Status> = shizukuManager.status

    private val _progress = MutableStateFlow<AnalysisProgress>(AnalysisProgress.Idle)
    val progress: StateFlow<AnalysisProgress> = _progress.asStateFlow()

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

    fun updateCodeEditorSettings(updated: CodeEditorSettings) {
        _codeEditorSettings.value = updated
        CodeEditorPreferences.save(app, updated)
    }

    init {
        resourceManager.refreshMemoryState()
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
                _progress.value = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
                _statusMessage.value = "Analyzed ${bundle.displayName} (${bundle.nodes.size} nodes)"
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
                _progress.value = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
                _statusMessage.value = "Analyzed ${entry.appName} (${bundle.nodes.size} nodes)"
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
     * Inspects ByteLab's own installed APK (open-source MIT build allows self-inspection).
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
                _progress.value = AnalysisProgress.Completed(bundle.projectId, bundle.displayName)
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
                        NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE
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

    fun openNodeInInspector(node: ReconstructedNode, backendOverride: BackendType? = null) {
        val pid = node.projectId
        val targetBackend = backendOverride ?: node.recommendedBackend
        val isImage = ExplorerOrganizer.isImageNode(node)
        _inspectorState.value = InspectorState(
            isLoading = true,
            node = node,
            activeBackend = targetBackend,
            isImagePreview = isImage && backendOverride == null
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
                _inspectorState.value = InspectorState(
                    isLoading = false,
                    node = node,
                    output = output,
                    activeBackend = output.backend,
                    extractedMediaFile = extractedImage,
                    isImagePreview = extractedImage != null && backendOverride == null,
                    imageWidthPx = imgW,
                    imageHeightPx = imgH
                )
            }.onFailure { ex ->
                _inspectorState.value = InspectorState(
                    isLoading = false,
                    node = node,
                    activeBackend = targetBackend,
                    error = ex.message ?: "Failed to reconstruct node."
                )
            }
            resourceManager.refreshMemoryState()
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

                val summary = withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        engine.exporter.exportProjectZip(
                            sourceFile = sourceFile,
                            projectName = project.displayName,
                            nodes = nodes,
                            metadataJson = project.metadataJson,
                            outputStream = out,
                            renderNodeContent = { node ->
                                val cls = dexLookup.findForNode(node)
                                    ?: if (mayHaveUnindexedDex) repo.findDexClassForNode(pid, node) else null
                                engine.backendManager.reconstructNode(
                                    workspaceArchive = sourceFile,
                                    tempDexDir = tempDexDir,
                                    node = node,
                                    classSummary = cls,
                                    requestedBackend = node.recommendedBackend,
                                    projectMetaJson = project.metadataJson,
                                    bypassCache = true
                                )
                            },
                            onProgress = { cur, total, name ->
                                _exportProgressText.value = "Exporting $cur/$total: $name"
                            }
                        )
                    } ?: throw IllegalStateException("Unable to open destination ZIP stream.")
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
        resourceManager.clearPressureFlag()
        _statusMessage.value = "All LRU caches, disk spill files, and idle JADX handles released."
    }

    fun simulateTrimMemory() {
        @Suppress("DEPRECATION")
        resourceManager.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        _statusMessage.value = "Trimmed caches & closed idle handles (TRIM_MEMORY_RUNNING_LOW)."
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repo.deleteProjectAndFiles(projectId, workspacesRoot)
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
}
