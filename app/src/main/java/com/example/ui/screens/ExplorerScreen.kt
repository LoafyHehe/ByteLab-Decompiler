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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowRight
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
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
import com.example.ui.viewmodel.ExplorerFilter

/**
 * CX File Explorer-inspired folder browser:
 * flat light-gray top bar with filter dropdown, breadcrumb row + confidence pill,
 * inline quick filter, and edge-to-edge white list (or 3-column grid) with spring interactions.
 */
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
    modifier: Modifier = Modifier
) {
    BackHandler {
        if (currentFolderPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL) {
            onNavigateUp()
        } else {
            onBackHome()
        }
    }

    var isGridView by remember { mutableStateOf(false) }
    var filterMenuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var inlineFilter by remember(currentFolderPath, activeFilter) { mutableStateOf("") }
    val visibleNodes = remember(nodes, inlineFilter) {
        val q = inlineFilter.trim()
        if (q.isEmpty()) nodes
        else nodes.filter {
            it.displayName.contains(q, ignoreCase = true) ||
                it.summary.contains(q, ignoreCase = true)
        }
    }

    val topTitle = when {
        activeProject == null -> "Explorer"
        activeFilter != ExplorerFilter.ALL -> activeFilter.label
        currentFolderPath.isEmpty() -> activeProject.displayName
        else -> currentFolderPath.substringAfterLast('/')
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = topTitle,
            onBack = {
                if (currentFolderPath.isNotEmpty() && activeFilter == ExplorerFilter.ALL) {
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

        // CX Breadcrumb strip + right-aligned outlined pill badge (mirrors CX's "● 0.9%" chip!)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Home,
                    contentDescription = "Home",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(20.dp)
                        .clickable { onBackHome() }
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Icon(
                    imageVector = Icons.Rounded.Memory,
                    contentDescription = "Root",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .size(18.dp)
                        .clickable { onFilterSelected(ExplorerFilter.ALL) }
                )
                if (activeFilter != ExplorerFilter.ALL) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = activeFilter.label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else if (currentFolderPath.isNotEmpty()) {
                    val parts = currentFolderPath.split('/').filter { it.isNotEmpty() }
                    var acc = ""
                    parts.forEach { part ->
                        acc = if (acc.isEmpty()) part else "$acc/$part"
                        val target = acc
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = part,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clickable { onFolderClick(target) }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = MaterialTheme.colorScheme.background,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.onSurfaceVariant)
                    )
                    Text(
                        text = "${(activeProject.overallConfidence * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        // Inline quick filter bar for current folder / filter view + 1-tap Deep Search jump
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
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
                        Text(
                            text = if (inlineFilter.isNotBlank()) "No items matching \"$inlineFilter\" in this folder. Tap \"All APK\" to search everywhere." else "No entries match this filter.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                gridState -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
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
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(visibleNodes, key = { it.virtualPath }) { node ->
                            ExplorerNodeRow(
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
            }
        }
    }
}

private fun folderGlyphFor(name: String): ImageVector? {
    val lower = name.lowercase()
    return when {
        lower.contains("res") || lower.contains("drawable") || lower.contains("picture") -> Icons.Rounded.Image
        lower.contains("asset") -> Icons.Rounded.Archive
        lower.contains("lib") || lower.contains("jni") || lower.contains("native") -> Icons.Rounded.Memory
        lower.contains("kotlin") || lower.contains("java") || lower.contains("src") || lower == "app" -> Icons.Rounded.Code
        lower.contains("android") || lower.contains("decompiled") -> Icons.Rounded.Android
        lower.contains("doc") || lower.contains("meta") -> Icons.Rounded.Description
        else -> null
    }
}

@Composable
private fun ExplorerNodeRow(
    node: ReconstructedNode,
    fileSizeUnit: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (provColor, _) = provenanceAccent(node.provenance)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("node_row_${node.displayName}")
            .bounceClick(pressedScale = 0.96f, onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (node.kind == NodeKind.FOLDER) {
                CxFolderIcon(
                    glyph = folderGlyphFor(node.displayName),
                    iconSize = 42.dp
                )
            } else {
                val icon = when (node.kind) {
                    NodeKind.DEX_CLASS, NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB,
                    NodeKind.JVM_CLASS, NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT, NodeKind.ACTIONSCRIPT,
                    NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE,
                    NodeKind.IOS_SYMBOL, NodeKind.SCRIPT_SOURCE -> Icons.Rounded.Code
                    NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.PLIST -> Icons.Rounded.Description
                    NodeKind.NATIVE_LIB, NodeKind.DOTNET_ASSEMBLY, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY -> Icons.Rounded.Memory
                    NodeKind.GRADLE_META, NodeKind.UNITY_META, NodeKind.DOTNET_PROJECT -> Icons.Rounded.DataObject
                    NodeKind.RESOURCE_TABLE -> Icons.Rounded.Security
                    NodeKind.FLASH_SWF, NodeKind.ELECTRON_FILE -> Icons.Rounded.Archive
                    else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                }
                val tint = when (node.kind) {
                    NodeKind.DEX_CLASS -> if (node.summary.contains("@Metadata") || node.summary.contains("Kotlin")) CxTilePurple else CxTileTeal
                    NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB -> CxTilePurple
                    NodeKind.DOTNET_PROJECT -> CxTileTeal
                    NodeKind.JVM_CLASS -> CxTileTeal
                    NodeKind.PYTHON_MODULE -> CxTileCobalt
                    NodeKind.LUA_SCRIPT -> CxTileCobalt
                    NodeKind.ACTIONSCRIPT, NodeKind.FLASH_SWF -> CxTileAmber
                    NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE, NodeKind.CPP_UNIT, NodeKind.CPP_HEADER -> CxTileCrimson
                    NodeKind.IOS_SYMBOL -> CxTileCobalt
                    NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY -> CxTileCrimson
                    NodeKind.DOTNET_ASSEMBLY -> CxTileTeal
                    NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.PLIST -> CxTileCobalt
                    NodeKind.ELECTRON_FILE -> CxTileEmerald
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    modifier = Modifier.size(42.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = node.kind.label,
                        tint = tint,
                        modifier = Modifier.size(30.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = node.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(1.dp))
                val subtitle = if (node.kind == NodeKind.FOLDER) {
                    node.summary.ifBlank { "Directory" }
                } else {
                    "${formatBytes(node.sizeBytes, fileSizeUnit)} • ${node.provenance.shortLabel}"
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (node.kind != NodeKind.FOLDER) {
                Box(
                    modifier = Modifier
                        .padding(end = 8.dp)
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(provColor)
                )
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(start = 68.dp)
        )
    }
}

@Composable
private fun ExplorerGridTile(
    node: ReconstructedNode,
    fileSizeUnit: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .testTag("node_grid_${node.displayName}")
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (node.kind == NodeKind.FOLDER) {
            CxFolderIcon(
                glyph = folderGlyphFor(node.displayName),
                iconSize = 48.dp
            )
        } else {
            Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = when (node.kind) {
                        NodeKind.DEX_CLASS, NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB,
                        NodeKind.JVM_CLASS, NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT, NodeKind.ACTIONSCRIPT,
                        NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE,
                        NodeKind.IOS_SYMBOL, NodeKind.SCRIPT_SOURCE -> Icons.Rounded.Code
                        NodeKind.NATIVE_LIB, NodeKind.DOTNET_ASSEMBLY, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY -> Icons.Rounded.Memory
                        NodeKind.MANIFEST, NodeKind.RESOURCE_XML, NodeKind.PLIST -> Icons.Rounded.Description
                        NodeKind.GRADLE_META, NodeKind.UNITY_META, NodeKind.DOTNET_PROJECT -> Icons.Rounded.DataObject
                        NodeKind.FLASH_SWF, NodeKind.ELECTRON_FILE -> Icons.Rounded.Archive
                        else -> Icons.AutoMirrored.Rounded.InsertDriveFile
                    },
                    contentDescription = node.kind.label,
                    tint = when (node.kind) {
                        NodeKind.NATIVE_LIB, NodeKind.PE_NATIVE, NodeKind.IOS_BINARY,
                        NodeKind.CPP_UNIT, NodeKind.CPP_HEADER, NodeKind.GO_PACKAGE, NodeKind.RUST_CRATE -> CxTileCrimson
                        NodeKind.DOTNET_CLASS, NodeKind.DOTNET_FSHARP, NodeKind.DOTNET_VB -> CxTilePurple
                        NodeKind.DOTNET_PROJECT, NodeKind.JVM_CLASS -> CxTileTeal
                        NodeKind.PYTHON_MODULE, NodeKind.LUA_SCRIPT -> CxTileCobalt
                        NodeKind.FLASH_SWF, NodeKind.ACTIONSCRIPT -> CxTileAmber
                        NodeKind.ELECTRON_FILE -> CxTileEmerald
                        else -> CxTileCobalt
                    },
                    modifier = Modifier.size(34.dp)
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
