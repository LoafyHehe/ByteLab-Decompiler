package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowRight
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.ExplorerSortMode
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.data.ProjectEntity
import com.example.ui.components.CxFolderIcon
import com.example.ui.components.CxTopBar
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.components.provenanceAccent
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.CxTileEmerald
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.ExplorerFilter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * CX File Explorer-inspired folder browser for reconstructed apps:
 * - Smart grouping of R8/ProGuard obfuscated folders (`aD`, `aB`, `nJ`...) into one clean row
 * - Flat Files mode to browse/filter all files directly without nested folders
 * - Sort & Filter sheet (Name A-Z/Z-A, Size, Date from real archive headers, Type)
 * - Image, Audio, Video, and Code quick-filter chips with crisp media icons
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ExplorerScreen(
    activeProject: ProjectEntity?,
    currentFolderPath: String,
    activeFilter: ExplorerFilter,
    nodes: List<ReconstructedNode>,
    isLoading: Boolean,
    isExporting: Boolean,
    exportProgressText: String,
    fileSizeUnit: String,
    onFilterSelected: (ExplorerFilter) -> Unit,
    onFolderClick: (String) -> Unit,
    onNavigateUp: () -> Boolean,
    onBackHome: () -> Unit,
    onFileClick: (ReconstructedNode) -> Unit,
    onExportZipClick: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCorpusMemory: () -> Unit,
    onDeepSearch: (String) -> Unit = { onOpenSearch() },
    sortMode: ExplorerSortMode = ExplorerSortMode.NAME_ASC,
    sizeFilter: FileSizeFilter = FileSizeFilter.ANY,
    dateFilter: FileDateFilter = FileDateFilter.ANY,
    groupObfuscated: Boolean = true,
    hideObfuscated: Boolean = false,
    flatFilesMode: Boolean = false,
    viewingObfuscatedGroup: Boolean = false,
    entryTimestampsMs: Map<String, Long> = emptyMap(),
    onSortModeSelected: (ExplorerSortMode) -> Unit = {},
    onSizeFilterSelected: (FileSizeFilter) -> Unit = {},
    onDateFilterSelected: (FileDateFilter) -> Unit = {},
    onGroupObfuscatedChanged: (Boolean) -> Unit = {},
    onHideObfuscatedChanged: (Boolean) -> Unit = {},
    onFlatFilesChanged: (Boolean) -> Unit = {},
    onResetFilters: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler {
        if (viewingObfuscatedGroup || (currentFolderPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL)) {
            onNavigateUp()
        } else {
            onBackHome()
        }
    }

    var isGridView by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var showSortFilterSheet by remember { mutableStateOf(false) }
    var inlineFilter by remember(currentFolderPath, activeFilter, viewingObfuscatedGroup) { mutableStateOf("") }

    val organized = remember(
        nodes,
        activeProject?.projectId,
        currentFolderPath,
        sortMode,
        sizeFilter,
        dateFilter,
        inlineFilter,
        groupObfuscated,
        hideObfuscated,
        viewingObfuscatedGroup,
        flatFilesMode,
        entryTimestampsMs
    ) {
        ExplorerOrganizer.organizeNodes(
            nodes = nodes,
            projectId = activeProject?.projectId.orEmpty(),
            currentFolderPath = currentFolderPath,
            sortMode = sortMode,
            sizeFilter = sizeFilter,
            dateFilter = dateFilter,
            inlineQuery = inlineFilter,
            groupObfuscated = groupObfuscated,
            hideObfuscated = hideObfuscated,
            viewingObfuscatedGroup = viewingObfuscatedGroup,
            flatFilesMode = flatFilesMode,
            entryTimestampsMs = entryTimestampsMs
        )
    }
    val visibleNodes = organized.visibleNodes
    val hasActiveExtraFilters = sortMode != ExplorerSortMode.NAME_ASC ||
        sizeFilter != FileSizeFilter.ANY ||
        dateFilter != FileDateFilter.ANY ||
        hideObfuscated ||
        flatFilesMode

    val hasAnyTimestamps = remember(entryTimestampsMs) {
        entryTimestampsMs.values.any { it > 0L }
    }

    val topTitle = when {
        activeProject == null -> "Explorer"
        viewingObfuscatedGroup -> "Obfuscated Packages"
        activeFilter != ExplorerFilter.ALL -> activeFilter.label
        flatFilesMode -> "All Files"
        currentFolderPath.isEmpty() -> activeProject.displayName
        else -> currentFolderPath.substringAfterLast('/')
    }

    if (showSortFilterSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSortFilterSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
                    .testTag("explorer_filter_sheet"),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Sort & Filter",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    TextButton(
                        onClick = { onResetFilters() },
                        modifier = Modifier.testTag("explorer_reset_filters_button")
                    ) {
                        Text("Reset")
                    }
                }

                // Sort Mode
                Text(
                    text = "Sort by",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    ExplorerSortMode.entries.forEach { mode ->
                        FilterChip(
                            selected = sortMode == mode,
                            onClick = { onSortModeSelected(mode) },
                            label = { Text(mode.label, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("explorer_sort_${mode.name.lowercase()}")
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // File Size Filter
                Text(
                    text = "File size",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FileSizeFilter.entries.forEach { f ->
                        FilterChip(
                            selected = sizeFilter == f,
                            onClick = { onSizeFilterSelected(f) },
                            label = { Text(f.label, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("explorer_size_${f.name.lowercase()}")
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Date Modified Filter
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = "Entry date",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!hasAnyTimestamps) {
                        Text(
                            text = "This archive doesn't expose entry timestamps, so date windows may return no matches.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FileDateFilter.entries.forEach { f ->
                        FilterChip(
                            selected = dateFilter == f,
                            onClick = { onDateFilterSelected(f) },
                            label = { Text(f.label, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("explorer_date_${f.name.lowercase()}")
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Obfuscation & Layout Cleanup
                Text(
                    text = "Code readability & layout",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                SheetSwitchRow(
                    title = "Group obfuscated folders",
                    subtitle = "Collapse short R8/ProGuard names (aD, aB, nJ…) into one folder",
                    checked = groupObfuscated,
                    onCheckedChange = onGroupObfuscatedChanged,
                    testTag = "explorer_switch_group_obf"
                )
                SheetSwitchRow(
                    title = "Hide obfuscated items",
                    subtitle = "Show only readable packages and class names",
                    checked = hideObfuscated,
                    onCheckedChange = onHideObfuscatedChanged,
                    testTag = "explorer_switch_hide_obf"
                )
                SheetSwitchRow(
                    title = "Flat files list",
                    subtitle = "Skip nested folders and browse all files directly",
                    checked = flatFilesMode,
                    onCheckedChange = onFlatFilesChanged,
                    testTag = "explorer_switch_flat_files"
                )
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = topTitle,
            onBack = {
                if (viewingObfuscatedGroup || (currentFolderPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL)) {
                    onNavigateUp()
                } else {
                    onBackHome()
                }
            },
            titleContent = {
                Box {
                    Row(
                        modifier = Modifier
                            .clickable(enabled = activeProject != null) { filterMenuOpen = true }
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = topTitle,
                            style = MaterialTheme.typography.titleLarge,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (activeProject != null) {
                            Icon(
                                imageVector = Icons.Rounded.ArrowDropDown,
                                contentDescription = "Filter view",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }
                    DropdownMenu(
                        expanded = filterMenuOpen,
                        onDismissRequest = { filterMenuOpen = false }
                    ) {
                        ExplorerFilter.entries.forEach { filter ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = filter.label,
                                        fontWeight = if (filter == activeFilter) FontWeight.Bold else FontWeight.Normal,
                                        color = if (filter == activeFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    filterMenuOpen = false
                                    onFilterSelected(filter)
                                },
                                modifier = Modifier.testTag("explorer_filter_${filter.name.lowercase()}")
                            )
                        }
                    }
                }
            },
            actions = {
                Box {
                    IconButton(
                        onClick = { showSortFilterSheet = true },
                        modifier = Modifier.testTag("explorer_sort_filter_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FilterList,
                            contentDescription = "Sort and filter",
                            tint = if (hasActiveExtraFilters) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (hasActiveExtraFilters) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 10.dp, end = 10.dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                IconButton(onClick = onOpenSearch, modifier = Modifier.testTag("explorer_search_button")) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search symbols",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                IconButton(
                    onClick = { isGridView = !isGridView },
                    modifier = Modifier.testTag("explorer_view_toggle")
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = "Toggle list or grid view",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box {
                    IconButton(onClick = { overflowOpen = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "More options",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = overflowOpen,
                        onDismissRequest = { overflowOpen = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text("Export Project ZIP") },
                            leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null) },
                            enabled = activeProject != null && !isExporting,
                            onClick = { overflowOpen = false; onExportZipClick() },
                            modifier = Modifier.testTag("export_zip_button")
                        )
                        DropdownMenuItem(
                            text = { Text("Memory & Corpus") },
                            leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null) },
                            onClick = { overflowOpen = false; onOpenCorpusMemory() }
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                            onClick = { overflowOpen = false; onOpenSettings() }
                        )
                    }
                }
            }
        )

        if (activeProject == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CxFolderIcon(iconSize = 56.dp)
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = stringResource(R.string.empty_explorer_tip),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            }
            return
        }

        // Project Archive Overview & Confidence Strip
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            shape = RoundedCornerShape(12.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(0.7.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = activeProject.primaryLanguage.ifBlank { "Archive" },
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Text(
                    text = buildString {
                        append(formatBytes(activeProject.fileSizeBytes, fileSizeUnit))
                        append(" • ")
                        append("${activeProject.classCount} cls")
                        if (activeProject.nativeLibCount > 0) {
                            append(" • ${activeProject.nativeLibCount} native")
                        }
                        append(" • ${visibleNodes.size} shown")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = "${(activeProject.overallConfidence * 100).toInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }

        // Modern M3 Pill Breadcrumb Strip + Quick Parent Up Button
        val canGoUp = viewingObfuscatedGroup || (currentFolderPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (canGoUp) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigateUp() }
                        .testTag("explorer_up_button")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Parent folder",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                ExplorerCrumbChip(
                    label = null,
                    icon = Icons.Rounded.Home,
                    contentDescription = "Home",
                    highlighted = false,
                    onClick = { onBackHome() }
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp)
                )
                ExplorerCrumbChip(
                    label = "Root",
                    icon = Icons.Rounded.Memory,
                    contentDescription = "Root",
                    highlighted = activeFilter == ExplorerFilter.ALL && currentFolderPath.isEmpty() && !viewingObfuscatedGroup,
                    onClick = { onFilterSelected(ExplorerFilter.ALL) }
                )
                if (activeFilter != ExplorerFilter.ALL) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    ExplorerCrumbChip(
                        label = activeFilter.label,
                        highlighted = true,
                        onClick = {}
                    )
                } else if (currentFolderPath.isNotEmpty()) {
                    val parts = currentFolderPath.split('/').filter { it.isNotEmpty() }
                    val showCollapsed = parts.size > 3
                    var acc = ""
                    parts.forEachIndexed { idx, part ->
                        acc = if (acc.isEmpty()) part else "$acc/$part"
                        val target = acc
                        val visiblePart = !showCollapsed || idx == 0 || idx >= parts.size - 2
                        if (showCollapsed && idx == 1) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "…",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        }
                        if (visiblePart) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            ExplorerCrumbChip(
                                label = part,
                                highlighted = !viewingObfuscatedGroup && idx == parts.lastIndex,
                                onClick = { onFolderClick(target) }
                            )
                        }
                    }
                }
                if (viewingObfuscatedGroup) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    ExplorerCrumbChip(
                        label = "Obfuscated",
                        highlighted = true,
                        highlightColor = SignalAmber,
                        onClick = {}
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Inline quick filter bar + 1-tap Deep Search jump
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = inlineFilter,
                onValueChange = { inlineFilter = it },
                placeholder = {
                    Text(
                        text = if (currentFolderPath.isEmpty()) "Filter folders & files…" else "Filter ${currentFolderPath.substringAfterLast('/')}…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                },
                trailingIcon = {
                    if (inlineFilter.isNotEmpty()) {
                        IconButton(onClick = { inlineFilter = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear filter", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                textStyle = MaterialTheme.typography.bodySmall,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow
                ),
                modifier = Modifier
                    .weight(1f)
                    .testTag("explorer_inline_filter")
            )
            if (inlineFilter.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .bounceClick(pressedScale = 0.93f) { onDeepSearch(inlineFilter.trim()) }
                        .testTag("explorer_deep_search_button")
                ) {
                    Box(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "All APK",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        // Quick Sort / Obfuscation Grouping / Category chip row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = sortMode != ExplorerSortMode.NAME_ASC,
                onClick = { showSortFilterSheet = true },
                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text(sortMode.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                modifier = Modifier.height(48.dp).testTag("explorer_quick_sort_chip")
            )
            FilterChip(
                selected = groupObfuscated,
                onClick = { onGroupObfuscatedChanged(!groupObfuscated) },
                leadingIcon = { Icon(Icons.Rounded.FolderZip, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Group R8", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.height(48.dp).testTag("explorer_group_obf_chip")
            )
            FilterChip(
                selected = flatFilesMode,
                onClick = { onFlatFilesChanged(!flatFilesMode) },
                leadingIcon = { Icon(Icons.Rounded.LayersClear, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Flat Files", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier.height(48.dp).testTag("explorer_flat_files_chip")
            )
            FilterChip(
                selected = activeFilter == ExplorerFilter.IMAGES,
                onClick = {
                    onFilterSelected(if (activeFilter == ExplorerFilter.IMAGES) ExplorerFilter.ALL else ExplorerFilter.IMAGES)
                },
                leadingIcon = { Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Images", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                modifier = Modifier.height(48.dp).testTag("explorer_quick_images_chip")
            )
            FilterChip(
                selected = activeFilter == ExplorerFilter.MEDIA,
                onClick = {
                    onFilterSelected(if (activeFilter == ExplorerFilter.MEDIA) ExplorerFilter.ALL else ExplorerFilter.MEDIA)
                },
                leadingIcon = { Icon(Icons.Rounded.Videocam, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Media", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                modifier = Modifier.height(48.dp).testTag("explorer_quick_media_chip")
            )
            FilterChip(
                selected = activeFilter == ExplorerFilter.CODE,
                onClick = {
                    onFilterSelected(if (activeFilter == ExplorerFilter.CODE) ExplorerFilter.ALL else ExplorerFilter.CODE)
                },
                leadingIcon = { Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(16.dp)) },
                label = { Text("Code", style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                modifier = Modifier.height(48.dp).testTag("explorer_quick_code_chip")
            )
            if (sizeFilter != FileSizeFilter.ANY) {
                FilterChip(
                    selected = true,
                    onClick = { onSizeFilterSelected(FileSizeFilter.ANY) },
                    trailingIcon = { Icon(Icons.Rounded.Clear, contentDescription = "Clear size filter", modifier = Modifier.size(15.dp)) },
                    label = { Text(sizeFilter.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                    modifier = Modifier.height(48.dp).testTag("explorer_active_size_chip")
                )
            }
            if (dateFilter != FileDateFilter.ANY) {
                FilterChip(
                    selected = true,
                    onClick = { onDateFilterSelected(FileDateFilter.ANY) },
                    trailingIcon = { Icon(Icons.Rounded.Clear, contentDescription = "Clear date filter", modifier = Modifier.size(15.dp)) },
                    label = { Text(dateFilter.label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
                    modifier = Modifier.height(48.dp).testTag("explorer_active_date_chip")
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        if (isExporting) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            Text(
                text = exportProgressText,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
        }

        AnimatedContent(
            targetState = isLoading to isGridView,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "explorer_view_mode",
            modifier = Modifier.fillMaxSize()
        ) { (loadingState, gridState) ->
            when {
                loadingState -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(40.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                    }
                }
                visibleNodes.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = when {
                                    inlineFilter.isNotBlank() -> "No items matching \"$inlineFilter\" in this folder. Tap \"All APK\" to search everywhere."
                                    dateFilter != FileDateFilter.ANY && !hasAnyTimestamps -> "This archive has no entry timestamps for date filtering."
                                    hasActiveExtraFilters -> "No files match your active size, date, or obfuscation filters."
                                    else -> "No entries match this filter."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            if (hasActiveExtraFilters) {
                                TextButton(onClick = { onResetFilters() }) {
                                    Text("Reset Filters")
                                }
                            }
                        }
                    }
                }
                gridState -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(visibleNodes, key = { it.virtualPath }) { node ->
                            ExplorerGridTile(
                                node = node,
                                fileSizeUnit = fileSizeUnit,
                                modifier = Modifier.animateItem(),
                                onClick = {
                                    if (node.kind == NodeKind.FOLDER) onFolderClick(node.virtualPath)
                                    else onFileClick(node)
                                }
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(visibleNodes, key = { it.virtualPath }) { node ->
                            val ts = remember(node.virtualPath, entryTimestampsMs) {
                                ExplorerOrganizer.timestampFor(node, entryTimestampsMs)
                            }
                            ExplorerNodeRow(
                                node = node,
                                fileSizeUnit = fileSizeUnit,
                                entryTimestampMs = ts,
                                showParentPath = flatFilesMode || activeFilter != ExplorerFilter.ALL,
                                modifier = Modifier.animateItem(),
                                onClick = {
                                    if (node.kind == NodeKind.FOLDER) onFolderClick(node.virtualPath)
                                    else onFileClick(node)
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplorerCrumbChip(
    label: String?,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    highlighted: Boolean,
    highlightColor: Color = MaterialTheme.colorScheme.primary,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) highlightColor.copy(alpha = 0.14f) else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.6.dp,
            if (highlighted) highlightColor.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = if (highlighted) highlightColor else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                    color = if (highlighted) highlightColor else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun SheetSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

private fun folderGlyphFor(name: String): ImageVector? {
    val lower = name.lowercase()
    return when {
        lower.startsWith("obfuscated packages") -> Icons.Rounded.FolderZip
        lower.contains("res") || lower.contains("drawable") || lower.contains("picture") -> Icons.Rounded.Image
        lower.contains("asset") -> Icons.Rounded.Archive
        lower.contains("lib") || lower.contains("jni") || lower.contains("native") -> Icons.Rounded.Memory
        lower.contains("kotlin") || lower.contains("java") || lower.contains("src") || lower == "app" -> Icons.Rounded.Code
        lower.contains("android") || lower.contains("decompiled") -> Icons.Rounded.Android
        lower.contains("doc") || lower.contains("meta") -> Icons.Rounded.Description
        else -> null
    }
}

private fun nodeIconAndTint(node: ReconstructedNode): Pair<ImageVector, Color?> {
    return when {
        ExplorerOrganizer.isImageNode(node) -> Icons.Rounded.Image to CxTileEmerald
        ExplorerOrganizer.isVideoNode(node) -> Icons.Rounded.Videocam to CxTileCrimson
        ExplorerOrganizer.isAudioNode(node) -> Icons.Rounded.AudioFile to CxTileAmber
        node.kind == NodeKind.DEX_CLASS -> Icons.Rounded.Code to
            if (node.summary.contains("@Metadata") || node.summary.contains("Kotlin")) CxTilePurple else CxTileTeal
        node.kind in setOf(NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB) -> Icons.Rounded.Code to CxTilePurple
        node.kind == NodeKind.DOTNET_PROJECT -> Icons.Rounded.DataObject to CxTileTeal
        node.kind == NodeKind.JVM_CLASS -> Icons.Rounded.Code to CxTileTeal
        node.kind == NodeKind.PYTHON_MODULE || node.kind == NodeKind.LUA_SCRIPT -> Icons.Rounded.Code to CxTileCobalt
        node.kind == NodeKind.ACTIONSCRIPT -> Icons.Rounded.Code to CxTileAmber
        node.kind == NodeKind.FLASH_SWF -> Icons.Rounded.Archive to CxTileAmber
        node.kind in setOf(NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER) -> Icons.Rounded.Code to CxTileCrimson
        node.kind == NodeKind.IOS_SYMBOL -> Icons.Rounded.Code to CxTileCobalt
        node.kind in setOf(NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY) -> Icons.Rounded.Memory to CxTileCrimson
        node.kind == NodeKind.DOTNET_ASSEMBLY -> Icons.Rounded.Memory to CxTileTeal
        node.kind in setOf(NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.PLIST) -> Icons.Rounded.Description to CxTileCobalt
        node.kind in setOf(NodeKind.GRADLE_META, NodeKind.UNITY_META) -> Icons.Rounded.DataObject to CxTileCobalt
        node.kind == NodeKind.RESOURCE_TABLE -> Icons.Rounded.Security to CxTileCobalt
        node.kind == NodeKind.ELECTRON_FILE -> Icons.Rounded.Archive to CxTileEmerald
        node.kind == NodeKind.SCRIPT_SOURCE -> Icons.Rounded.Code to CxTileCobalt
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile to null
    }
}

@Composable
private fun ExplorerNodeRow(
    node: ReconstructedNode,
    fileSizeUnit: String,
    entryTimestampMs: Long,
    showParentPath: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isObfGroup = ExplorerOrganizer.isObfuscatedGroupVirtualPath(node.virtualPath)
    val (provColor, _) = provenanceAccent(node.provenance)
    val dateLabel = remember(entryTimestampMs) {
        if (entryTimestampMs > 0L) SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(entryTimestampMs)) else null
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag(if (isObfGroup) "node_row_obfuscated_group" else "node_row_${node.displayName}")
            .clip(RoundedCornerShape(12.dp))
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (node.kind == NodeKind.FOLDER) {
                if (isObfGroup) {
                    Surface(
                        modifier = Modifier.size(42.dp),
                        shape = RoundedCornerShape(10.dp),
                        color = SignalAmber.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.4f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.FolderZip,
                                contentDescription = "Obfuscated packages group",
                                tint = SignalAmber,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                } else {
                    CxFolderIcon(
                        glyph = folderGlyphFor(node.displayName),
                        iconSize = 42.dp
                    )
                }
            } else {
                val (icon, rawTint) = nodeIconAndTint(node)
                val badgeTint = rawTint ?: MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(badgeTint.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = node.kind.label,
                        tint = badgeTint,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.sp,
                    fontWeight = if (isObfGroup || node.kind == NodeKind.FOLDER) FontWeight.SemiBold else FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(2.dp))
                val subtitle = if (node.kind == NodeKind.FOLDER) {
                    node.summary.ifBlank { "Directory" }
                } else {
                    buildString {
                        append(formatBytes(node.sizeBytes, fileSizeUnit))
                        if (dateLabel != null) {
                            append(" • ")
                            append(dateLabel)
                        }
                        append(" • ")
                        append(node.provenance.shortLabel)
                    }
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (showParentPath && node.kind != NodeKind.FOLDER && node.parentPath.isNotBlank()) {
                    Text(
                        text = node.parentPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (node.kind != NodeKind.FOLDER) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = provColor.copy(alpha = 0.14f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(provColor)
                        )
                        Text(
                            text = node.provenance.shortLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = provColor
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ExplorerGridTile(
    node: ReconstructedNode,
    fileSizeUnit: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isObfGroup = ExplorerOrganizer.isObfuscatedGroupVirtualPath(node.virtualPath)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .testTag(if (isObfGroup) "node_grid_obfuscated_group" else "node_grid_${node.displayName}")
            .bounceClick(pressedScale = 0.93f, onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (node.kind == NodeKind.FOLDER) {
                if (isObfGroup) {
                    Surface(
                        modifier = Modifier.size(48.dp),
                        shape = RoundedCornerShape(12.dp),
                        color = SignalAmber.copy(alpha = 0.16f),
                        border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.4f))
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.FolderZip,
                                contentDescription = "Obfuscated packages group",
                                tint = SignalAmber,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                } else {
                    CxFolderIcon(
                        glyph = folderGlyphFor(node.displayName),
                        iconSize = 48.dp
                    )
                }
            } else {
                val (icon, rawTint) = nodeIconAndTint(node)
                val badgeTint = rawTint ?: CxTileCobalt
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(badgeTint.copy(alpha = 0.12f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = node.kind.label,
                        tint = badgeTint,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = node.displayName,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center
            )
            if (node.kind != NodeKind.FOLDER) {
                Text(
                    text = formatBytes(node.sizeBytes, fileSizeUnit),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}
