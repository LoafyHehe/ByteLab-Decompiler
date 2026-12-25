package com.example.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.BackendType
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ExplorerSortMode
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DesktopDecompilerScreen(
    bundle: SourceReconstructionEngine.AnalysisBundle?,
    initialFilter: ExplorerFilter,
    inspectorState: DesktopInspectorState,
    entryTimestampsMs: Map<String, Long>,
    editorSettings: DesktopCodeEditorSettings = DesktopCodeEditorSettings(),
    openTabs: List<DesktopInspectorState> = emptyList(),
    onSelectTab: (String) -> Unit = {},
    onCloseTab: (String) -> Unit = {},
    inspectorZenMode: Boolean = false,
    onInspectorZenModeChange: (Boolean) -> Unit = {},
    onBackHome: () -> Unit,
    onOpenSearch: (String) -> Unit,
    onOpenMalwareAnalysis: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onExportZip: () -> Unit,
    onSelectNode: (ReconstructedNode) -> Unit,
    onSelectBackend: (BackendType) -> Unit,
    onSaveOutputAs: (ReconstructionOutput) -> Unit,
    onStatusMessage: (String) -> Unit,
    onCompareInDiff: ((title: String, content: String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var activeFilter by remember(bundle?.projectId, initialFilter) { mutableStateOf(initialFilter) }
    var currentPath by remember(bundle?.projectId, activeFilter) { mutableStateOf("") }
    var inlineQuery by remember(bundle?.projectId) { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(ExplorerSortMode.NAME_ASC) }
    var sizeFilter by remember { mutableStateOf(FileSizeFilter.ANY) }
    var dateFilter by remember { mutableStateOf(FileDateFilter.ANY) }
    var groupObfuscated by remember { mutableStateOf(true) }
    var hideObfuscated by remember { mutableStateOf(false) }
    var flatFilesMode by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(false) }
    var showSortFilterDialog by remember { mutableStateOf(false) }
    var mobileShowInspector by remember(bundle?.projectId) { mutableStateOf(false) }

    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // CX Top Bar
        AnimatedVisibility(visible = !inspectorZenMode) {
            CxTopBar(
                title = bundle?.displayName ?: "Decompiler Workspace",
            onBack = {
                if (currentPath.isNotEmpty() && !flatFilesMode && inlineQuery.isBlank() && activeFilter == ExplorerFilter.ALL) {
                    currentPath = if (ExplorerOrganizer.isObfuscatedGroupVirtualPath(currentPath)) {
                        currentPath.removePrefix(ExplorerOrganizer.OBFUSCATED_GROUP_VIRTUAL_PREFIX)
                    } else if ('/' in currentPath) {
                        currentPath.substringBeforeLast('/')
                    } else {
                        ""
                    }
                } else {
                    onBackHome()
                }
            },
            titleContent = {
                Column {
                    Text(
                        text = bundle?.displayName ?: "Decompiler Workspace",
                        style = MaterialTheme.typography.titleLarge,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (bundle != null) {
                        Text(
                            text = "${bundle.primaryLanguage} • ${bundle.primaryFramework} • ${bundle.nodes.size} nodes • ${bundle.benchmark.durationMs} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            },
            actions = {
                if (bundle != null) {
                    IconButton(onClick = { onOpenSearch(inlineQuery) }) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Global Search",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = { showSortFilterDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.Sort,
                            contentDescription = "Sort & Filter",
                            tint = if (sizeFilter != FileSizeFilter.ANY || dateFilter != FileDateFilter.ANY || hideObfuscated || flatFilesMode) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    IconButton(onClick = { isGridView = !isGridView }) {
                        Icon(
                            imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                            contentDescription = if (isGridView) "List View" else "Grid View",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    IconButton(onClick = onExportZip) {
                        Icon(
                            imageVector = Icons.Rounded.Archive,
                            contentDescription = "Export Workspace ZIP",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (onOpenMalwareAnalysis != null) {
                        IconButton(onClick = onOpenMalwareAnalysis) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = "Malware Scan Report",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    if (onOpenSettings != null) {
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }
            )
        }

        if (bundle == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Code,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "No Active Decompilation",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Open an APK, EXE, DLL, JAR, IPA, .pyc, .luac, or drop any binary onto the window to inspect its decompiled tree.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 440.dp)
                    )
                    OutlinedButton(onClick = onBackHome) {
                        Text("Return to Workbench")
                    }
                }
            }
            return
        }

        // Responsive split-pane: wide desktop shows tree on left + inspector on right; narrow window stacks
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 880.dp

            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    if (!inspectorZenMode) {
                        ExplorerTreePane(
                            bundle = bundle,
                            activeFilter = activeFilter,
                            onFilterChange = { activeFilter = it },
                            currentPath = currentPath,
                            onPathChange = { currentPath = it },
                            inlineQuery = inlineQuery,
                            onQueryChange = { inlineQuery = it },
                            sortMode = sortMode,
                            sizeFilter = sizeFilter,
                            dateFilter = dateFilter,
                            groupObfuscated = groupObfuscated,
                            hideObfuscated = hideObfuscated,
                            flatFilesMode = flatFilesMode,
                            onResetFilters = {
                                sizeFilter = FileSizeFilter.ANY
                                dateFilter = FileDateFilter.ANY
                                hideObfuscated = false
                                flatFilesMode = false
                                inlineQuery = ""
                            },
                            isGridView = isGridView,
                            entryTimestampsMs = entryTimestampsMs,
                            dateFormatter = dateFormatter,
                            selectedVirtualPath = inspectorState.node?.virtualPath,
                            onOpenSearch = onOpenSearch,
                            onOpenFilterDialog = { showSortFilterDialog = true },
                            onSelectNode = { node ->
                                onSelectNode(node)
                            },
                            modifier = Modifier
                                .weight(0.42f)
                                .fillMaxHeight()
                        )

                        VerticalDivider(color = MaterialTheme.colorScheme.outline)
                    }

                    DesktopInspectorPane(
                        state = inspectorState,
                        onSelectBackend = onSelectBackend,
                        onSaveOutputAs = onSaveOutputAs,
                        onStatusMessage = onStatusMessage,
                        editorSettings = editorSettings,
                        openTabs = openTabs,
                        onSelectTab = onSelectTab,
                        onCloseTab = onCloseTab,
                        zenMode = inspectorZenMode,
                        onZenModeChanged = onInspectorZenModeChange,
                        onBackMobile = null,
                        onCompareInDiff = onCompareInDiff,
                        modifier = Modifier
                            .weight(if (inspectorZenMode) 1f else 0.58f)
                            .fillMaxHeight()
                    )
                }
            } else {
                if (mobileShowInspector && inspectorState.node != null) {
                    DesktopInspectorPane(
                        state = inspectorState,
                        onSelectBackend = onSelectBackend,
                        onSaveOutputAs = onSaveOutputAs,
                        onStatusMessage = onStatusMessage,
                        editorSettings = editorSettings,
                        openTabs = openTabs,
                        onSelectTab = onSelectTab,
                        onCloseTab = onCloseTab,
                        zenMode = inspectorZenMode,
                        onZenModeChanged = onInspectorZenModeChange,
                        onBackMobile = {
                            onInspectorZenModeChange(false)
                            mobileShowInspector = false
                        },
                        onCompareInDiff = onCompareInDiff,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    ExplorerTreePane(
                        bundle = bundle,
                        activeFilter = activeFilter,
                        onFilterChange = { activeFilter = it },
                        currentPath = currentPath,
                        onPathChange = { currentPath = it },
                        inlineQuery = inlineQuery,
                        onQueryChange = { inlineQuery = it },
                        sortMode = sortMode,
                        sizeFilter = sizeFilter,
                        dateFilter = dateFilter,
                        groupObfuscated = groupObfuscated,
                        hideObfuscated = hideObfuscated,
                        flatFilesMode = flatFilesMode,
                        onResetFilters = {
                            sizeFilter = FileSizeFilter.ANY
                            dateFilter = FileDateFilter.ANY
                            hideObfuscated = false
                            flatFilesMode = false
                            inlineQuery = ""
                        },
                        isGridView = isGridView,
                        entryTimestampsMs = entryTimestampsMs,
                        dateFormatter = dateFormatter,
                        selectedVirtualPath = inspectorState.node?.virtualPath,
                        onOpenSearch = onOpenSearch,
                        onOpenFilterDialog = { showSortFilterDialog = true },
                        onSelectNode = { node ->
                            onSelectNode(node)
                            mobileShowInspector = true
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    if (showSortFilterDialog) {
        AlertDialog(
            onDismissRequest = { showSortFilterDialog = false },
            title = {
                Text(
                    "Sort & Filter Project Files",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold
                )
            },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Sort Order", style = MaterialTheme.typography.labelLarge)
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        ExplorerSortMode.entries.forEach { mode ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { sortMode = mode }
                                    .padding(vertical = 2.dp, horizontal = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(selected = sortMode == mode, onClick = { sortMode = mode })
                                Text(mode.label, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Text("File Size", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FileSizeFilter.entries.forEach { sf ->
                            FilterChip(
                                selected = sizeFilter == sf,
                                onClick = { sizeFilter = sf },
                                label = { Text(sf.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    Text("Archive Date", style = MaterialTheme.typography.labelLarge)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FileDateFilter.entries.forEach { df ->
                            FilterChip(
                                selected = dateFilter == df,
                                onClick = { dateFilter = df },
                                label = { Text(df.label, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { groupObfuscated = !groupObfuscated }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = groupObfuscated, onCheckedChange = { groupObfuscated = it })
                        Text("Group R8 / ProGuard Folders (aD, nJ…)", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { hideObfuscated = !hideObfuscated }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = hideObfuscated, onCheckedChange = { hideObfuscated = it })
                        Text("Hide Obfuscated Short Names", style = MaterialTheme.typography.bodyMedium)
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { flatFilesMode = !flatFilesMode }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = flatFilesMode, onCheckedChange = { flatFilesMode = it })
                        Text("Flat Files Mode (Hide Folders)", style = MaterialTheme.typography.bodyMedium)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSortFilterDialog = false }) {
                    Text("Done")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    sortMode = ExplorerSortMode.NAME_ASC
                    sizeFilter = FileSizeFilter.ANY
                    dateFilter = FileDateFilter.ANY
                    groupObfuscated = true
                    hideObfuscated = false
                    flatFilesMode = false
                }) {
                    Text("Reset")
                }
            }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExplorerTreePane(
    bundle: SourceReconstructionEngine.AnalysisBundle,
    activeFilter: ExplorerFilter,
    onFilterChange: (ExplorerFilter) -> Unit,
    currentPath: String,
    onPathChange: (String) -> Unit,
    inlineQuery: String,
    onQueryChange: (String) -> Unit,
    sortMode: ExplorerSortMode,
    sizeFilter: FileSizeFilter,
    dateFilter: FileDateFilter,
    groupObfuscated: Boolean,
    hideObfuscated: Boolean,
    flatFilesMode: Boolean,
    onResetFilters: () -> Unit,
    isGridView: Boolean,
    entryTimestampsMs: Map<String, Long>,
    dateFormatter: SimpleDateFormat,
    selectedVirtualPath: String?,
    onOpenSearch: (String) -> Unit,
    onOpenFilterDialog: () -> Unit,
    onSelectNode: (ReconstructedNode) -> Unit,
    modifier: Modifier = Modifier
) {
    val viewingObfGroup = ExplorerOrganizer.isObfuscatedGroupVirtualPath(currentPath)
    val effectiveParentPath = if (viewingObfGroup) {
        currentPath.removePrefix(ExplorerOrganizer.OBFUSCATED_GROUP_VIRTUAL_PREFIX)
    } else {
        currentPath
    }

    val organized = remember(
        bundle.projectId,
        activeFilter,
        currentPath,
        inlineQuery,
        sortMode,
        sizeFilter,
        dateFilter,
        groupObfuscated,
        hideObfuscated,
        flatFilesMode,
        entryTimestampsMs
    ) {
        val hasActiveFilters = inlineQuery.isNotBlank() ||
            activeFilter != ExplorerFilter.ALL ||
            flatFilesMode ||
            sizeFilter != FileSizeFilter.ANY ||
            dateFilter != FileDateFilter.ANY

        val scopePool = if (hasActiveFilters) {
            bundle.nodes.filter { node ->
                when (activeFilter) {
                    ExplorerFilter.ALL -> true
                    ExplorerFilter.CODE -> ExplorerOrganizer.isCodeNode(node)
                    ExplorerFilter.ORIGINAL -> node.kind != NodeKind.FOLDER && node.provenance == SourceProvenance.ORIGINAL_SOURCE
                    ExplorerFilter.DECOMPILED -> node.kind != NodeKind.FOLDER && node.provenance == SourceProvenance.DECOMPILED_REPRESENTATION
                    ExplorerFilter.METADATA -> node.kind != NodeKind.FOLDER && node.provenance == SourceProvenance.RECONSTRUCTED_METADATA
                    ExplorerFilter.NATIVE -> node.kind in setOf(
                        NodeKind.NATIVE_LIB, NodeKind.FLUTTER_AOT, NodeKind.DOTNET_ASSEMBLY,
                        NodeKind.PE_NATIVE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER,
                        NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE, NodeKind.IOS_BINARY, NodeKind.IOS_SYMBOL
                    )
                    ExplorerFilter.ASSETS -> node.kind in setOf(
                        NodeKind.ASSET, NodeKind.RESOURCE_XML, NodeKind.RESOURCE_TABLE, NodeKind.MANIFEST, NodeKind.PLIST
                    )
                    ExplorerFilter.IMAGES -> ExplorerOrganizer.isImageNode(node)
                    ExplorerFilter.MEDIA -> ExplorerOrganizer.isMediaNode(node)
                }
            }
        } else {
            bundle.nodes.filter { it.parentPath == effectiveParentPath }
        }

        ExplorerOrganizer.organizeNodes(
            nodes = scopePool,
            projectId = bundle.projectId,
            currentFolderPath = effectiveParentPath,
            sortMode = sortMode,
            sizeFilter = sizeFilter,
            dateFilter = dateFilter,
            inlineQuery = inlineQuery,
            groupObfuscated = groupObfuscated,
            hideObfuscated = hideObfuscated,
            viewingObfuscatedGroup = viewingObfGroup,
            flatFilesMode = flatFilesMode || activeFilter != ExplorerFilter.ALL,
            entryTimestampsMs = entryTimestampsMs
        )
    }

    val visibleNodes = organized.visibleNodes
    val hasActiveFilterChips = sizeFilter != FileSizeFilter.ANY ||
        dateFilter != FileDateFilter.ANY ||
        hideObfuscated ||
        flatFilesMode ||
        inlineQuery.isNotBlank()

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Inline Search + Filter button
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inlineQuery,
                onValueChange = onQueryChange,
                modifier = Modifier.weight(1f),
                singleLine = true,
                placeholder = {
                    Text(
                        "Filter classes, functions, DLLs, PNGs…",
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                },
                trailingIcon = {
                    if (inlineQuery.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.clickable { onOpenSearch(inlineQuery) }
            ) {
                Text(
                    text = "Symbols",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp)
                )
            }
        }

        // Category Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ExplorerFilter.entries.forEach { f ->
                FilterChip(
                    selected = activeFilter == f,
                    onClick = { onFilterChange(f) },
                    label = { Text(f.label, style = MaterialTheme.typography.labelSmall) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                )
            }
        }

        // Active extra filters banner (size / date / obfuscated / sort)
        if (hasActiveFilterChips || sortMode != ExplorerSortMode.NAME_ASC) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (sortMode != ExplorerSortMode.NAME_ASC) {
                    FilterChip(
                        selected = true,
                        onClick = onOpenFilterDialog,
                        label = { Text(sortMode.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (sizeFilter != FileSizeFilter.ANY) {
                    FilterChip(
                        selected = true,
                        onClick = onOpenFilterDialog,
                        label = { Text(sizeFilter.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (dateFilter != FileDateFilter.ANY) {
                    FilterChip(
                        selected = true,
                        onClick = onOpenFilterDialog,
                        label = { Text(dateFilter.label, style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (hideObfuscated) {
                    FilterChip(
                        selected = true,
                        onClick = onOpenFilterDialog,
                        label = { Text("No Obfuscated", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (flatFilesMode) {
                    FilterChip(
                        selected = true,
                        onClick = onOpenFilterDialog,
                        label = { Text("Flat Files", style = MaterialTheme.typography.labelSmall) }
                    )
                }
                if (hasActiveFilterChips) {
                    TextButton(onClick = onResetFilters) {
                        Text("Clear Filters", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Breadcrumbs when browsing ALL folder tree
        if (activeFilter == ExplorerFilter.ALL && inlineQuery.isBlank() && !flatFilesMode &&
            sizeFilter == FileSizeFilter.ANY && dateFilter == FileDateFilter.ANY
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .background(MaterialTheme.colorScheme.surfaceContainerLow)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = if (currentPath.isEmpty()) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                    modifier = Modifier.clickable { onPathChange("") }
                ) {
                    Text(
                        text = bundle.displayName.substringBeforeLast('.').ifBlank { "root" },
                        style = MaterialTheme.typography.labelMedium,
                        color = if (currentPath.isEmpty()) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                    )
                }
                if (effectiveParentPath.isNotEmpty()) {
                    val segments = effectiveParentPath.split('/').filter { it.isNotEmpty() }
                    var acc = ""
                    segments.forEachIndexed { idx, seg ->
                        acc = if (acc.isEmpty()) seg else "$acc/$seg"
                        val target = acc
                        val isLast = idx == segments.lastIndex && !viewingObfGroup
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isLast) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                            modifier = Modifier.clickable { onPathChange(target) }
                        ) {
                            Text(
                                text = seg,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isLast) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                if (viewingObfGroup) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Surface(
                        shape = RoundedCornerShape(6.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Obfuscated Packages",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        }

        // Item count strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "${visibleNodes.size} item(s)",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (currentPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL && !flatFilesMode && inlineQuery.isBlank()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable {
                            val next = if (viewingObfGroup) {
                                effectiveParentPath
                            } else if ('/' in currentPath) {
                                currentPath.substringBeforeLast('/')
                            } else {
                                ""
                            }
                            onPathChange(next)
                        }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Up",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = "Up",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }

        if (visibleNodes.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(24.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LayersClear,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp)
                    )
                    Text(
                        text = "No matching items",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Adjust your category tab, search filter, or size/date constraints.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 132.dp),
                contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                gridItems(visibleNodes, key = { it.virtualPath }) { node ->
                    val isSelected = selectedVirtualPath == node.virtualPath
                    val isFolder = node.kind == NodeKind.FOLDER
                    val (icon, tint) = nodeIconAndTint(node)
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .bounceClick(pressedScale = 0.96f) {
                                if (isFolder) onPathChange(node.virtualPath) else onSelectNode(node)
                            }
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            if (isFolder) {
                                val isObfGroup = ExplorerOrganizer.isObfuscatedGroupVirtualPath(node.virtualPath)
                                CxFolderIcon(
                                    glyph = if (isObfGroup) Icons.Rounded.FolderZip else null,
                                    folderColor = if (isObfGroup) CxTilePurple else CxFolderYellow,
                                    iconSize = 42.dp
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(tint.copy(alpha = 0.14f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = node.displayName,
                                        tint = tint,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                            Text(
                                text = node.displayName,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (isFolder) "Folder" else formatBytes(node.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp)
            ) {
                items(visibleNodes, key = { it.virtualPath }) { node ->
                    val isSelected = selectedVirtualPath == node.virtualPath
                    val isFolder = node.kind == NodeKind.FOLDER
                    val (icon, tint) = nodeIconAndTint(node)
                    val ts = ExplorerOrganizer.timestampFor(node, entryTimestampsMs)

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                                else Color.Transparent
                            )
                            .clickable {
                                if (isFolder) onPathChange(node.virtualPath) else onSelectNode(node)
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (isFolder) {
                            val isObfGroup = ExplorerOrganizer.isObfuscatedGroupVirtualPath(node.virtualPath)
                            CxFolderIcon(
                                glyph = if (isObfGroup) Icons.Rounded.FolderZip else null,
                                folderColor = if (isObfGroup) CxTilePurple else CxFolderYellow,
                                iconSize = 36.dp
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(36.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(tint.copy(alpha = 0.14f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = node.displayName,
                                    tint = tint,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = node.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (isFolder || isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            val sub = buildString {
                                if (isFolder) {
                                    append(node.summary.ifBlank { "Folder" })
                                } else {
                                    append(node.kind.label)
                                    if (node.sizeBytes > 0L) {
                                        append(" • ")
                                        append(formatBytes(node.sizeBytes))
                                    }
                                    if (ts > 0L) {
                                        append(" • ")
                                        append(dateFormatter.format(Date(ts)))
                                    }
                                }
                            }
                            Text(
                                text = sub,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (!isFolder) {
                            ProvenanceBadge(provenance = node.provenance)
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outlineVariant,
                        modifier = Modifier.padding(start = 60.dp)
                    )
                }
            }
        }
    }
}

private fun nodeIconAndTint(node: ReconstructedNode): Pair<ImageVector, Color> {
    if (ExplorerOrganizer.isImageNode(node)) return Icons.Rounded.Image to CxTileLime
    if (ExplorerOrganizer.isAudioNode(node)) return Icons.Rounded.AudioFile to CxTileOrange
    if (ExplorerOrganizer.isVideoNode(node)) return Icons.Rounded.Videocam to CxTileCrimson
    return when (node.kind) {
        NodeKind.DEX_CLASS, NodeKind.JVM_CLASS -> Icons.Rounded.Code to CxTileSkyBlue
        NodeKind.DOTNET_ASSEMBLY, NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP,
        NodeKind.DOTNET_VB, NodeKind.DOTNET_PROJECT -> Icons.Rounded.DataObject to CxTilePurple
        NodeKind.PE_NATIVE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.NATIVE_LIB,
        NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE -> Icons.Rounded.Memory to CxTileTeal
        NodeKind.IOS_BINARY, NodeKind.IOS_SYMBOL, NodeKind.PLIST -> Icons.Rounded.PhoneIphone to CxTileIndigo
        NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT, NodeKind.ACTIONSCRIPT,
        NodeKind.SCRIPT_SOURCE, NodeKind.JS_BUNDLE, NodeKind.ELECTRON_FILE -> Icons.Rounded.Terminal to CxTileAmber
        NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.RESOURCE_TABLE, NodeKind.GRADLE_META -> Icons.Rounded.Settings to CxTileSlate
        NodeKind.FLUTTER_AOT, NodeKind.UNITY_META, NodeKind.GODOT_PCK, NodeKind.FLASH_SWF -> Icons.Rounded.Description to CxTileCobalt
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile to CxTileSlate
    }
}
