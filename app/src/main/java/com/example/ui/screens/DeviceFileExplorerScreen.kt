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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowRight
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceSortMode
import com.example.core.engine.MountedTree
import com.example.ui.components.CxFolderIcon
import com.example.ui.components.CxTopBar
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.components.rememberBounceInteraction
import com.example.ui.theme.AlertRose
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.DeviceBrowseMode
import com.example.ui.viewmodel.DeviceBrowserUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun DeviceFileExplorerScreen(
    state: DeviceBrowserUiState,
    fileSizeUnit: String,
    onBackHome: () -> Unit,
    onNavigateUp: () -> Boolean,
    onOpenInternalRoot: () -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDocuments: () -> Unit,
    onOpenWorkspaces: () -> Unit,
    onOpenMountedTree: (MountedTree) -> Unit,
    onUnmountTree: (String) -> Unit,
    onMountFolderRequest: () -> Unit,
    onOpenSystemPicker: () -> Unit,
    onBreadcrumbClick: (String) -> Unit,
    onEntryClick: (DeviceFileEntry) -> Unit,
    onInspectEntry: (DeviceFileEntry) -> Unit,
    onPreviewEntry: (DeviceFileEntry) -> Unit,
    onDismissPreview: () -> Unit,
    onCategorySelected: (DeviceCategoryFilter) -> Unit,
    onSortSelected: (DeviceSortMode) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onCreateFolder: (String) -> Unit,
    onRenameEntry: (DeviceFileEntry, String) -> Unit,
    onDeleteEntry: (DeviceFileEntry) -> Unit,
    onRefresh: () -> Unit,
    onExtractEntry: ((DeviceFileEntry) -> Unit)? = null,
    onOpenInstalledApps: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    BackHandler {
        if (!onNavigateUp()) {
            onBackHome()
        }
    }

    var isGridView by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var overflowOpen by remember { mutableStateOf(false) }
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var folderNameInput by remember { mutableStateOf("") }
    var entryToRename by remember { mutableStateOf<DeviceFileEntry?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var entryToDelete by remember { mutableStateOf<DeviceFileEntry?>(null) }

    // Dialogs
    if (showCreateFolderDialog) {
        AlertDialog(
            onDismissRequest = { showCreateFolderDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(
                    value = folderNameInput,
                    onValueChange = { folderNameInput = it },
                    label = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("device_new_folder_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val name = folderNameInput.trim()
                        showCreateFolderDialog = false
                        folderNameInput = ""
                        if (name.isNotEmpty()) onCreateFolder(name)
                    },
                    modifier = Modifier.testTag("device_new_folder_confirm")
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    entryToRename?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToRename = null },
            title = { Text("Rename") },
            text = {
                OutlinedTextField(
                    value = renameInput,
                    onValueChange = { renameInput = it },
                    label = { Text("New name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("device_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val next = renameInput.trim()
                        entryToRename = null
                        if (next.isNotEmpty() && next != target.name) {
                            onRenameEntry(target, next)
                        }
                    },
                    modifier = Modifier.testTag("device_rename_confirm")
                ) {
                    Text("Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToRename = null }) { Text("Cancel") }
            }
        )
    }

    entryToDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { entryToDelete = null },
            title = { Text("Delete ${if (target.isDirectory) "Folder" else "File"}?") },
            text = { Text("Permanently delete \"${target.name}\"?") },
            confirmButton = {
                Button(
                    onClick = {
                        entryToDelete = null
                        onDeleteEntry(target)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRose),
                    modifier = Modifier.testTag("device_delete_confirm")
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { entryToDelete = null }) { Text("Cancel") }
            }
        )
    }

    if (state.previewTitle != null && state.previewContent != null) {
        AlertDialog(
            onDismissRequest = onDismissPreview,
            title = {
                Text(
                    text = state.previewTitle,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Box(
                    modifier = Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState())
                        .horizontalScroll(rememberScrollState())
                ) {
                    Text(
                        text = state.previewContent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        lineHeight = 16.sp,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissPreview) { Text("Close") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = state.listing.title.ifBlank { "Device Files" },
            onBack = {
                if (!onNavigateUp()) onBackHome()
            },
            actions = {
                Box {
                    IconButton(
                        onClick = { sortMenuOpen = true },
                        modifier = Modifier.testTag("device_sort_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Sort files",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false }
                    ) {
                        DeviceSortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.label,
                                        fontWeight = if (mode == state.sortMode) FontWeight.Bold else FontWeight.Normal,
                                        color = if (mode == state.sortMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = {
                                    sortMenuOpen = false
                                    onSortSelected(mode)
                                }
                            )
                        }
                    }
                }
                IconButton(
                    onClick = { isGridView = !isGridView },
                    modifier = Modifier.testTag("device_view_toggle")
                ) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = "Toggle list or grid",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
                Box {
                    IconButton(
                        onClick = { overflowOpen = true },
                        modifier = Modifier.testTag("device_overflow_button")
                    ) {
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
                            text = { Text("Mount Folder") },
                            leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                            onClick = { overflowOpen = false; onMountFolderRequest() }
                        )
                        DropdownMenuItem(
                            text = { Text("System File Picker") },
                            leadingIcon = { Icon(Icons.Rounded.Smartphone, contentDescription = null) },
                            onClick = { overflowOpen = false; onOpenSystemPicker() }
                        )
                        DropdownMenuItem(
                            text = { Text("New Folder") },
                            leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
                            enabled = state.mode == DeviceBrowseMode.LOCAL_DIR || state.mode == DeviceBrowseMode.MOUNTED_TREE,
                            onClick = {
                                overflowOpen = false
                                folderNameInput = ""
                                showCreateFolderDialog = true
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Refresh") },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            onClick = { overflowOpen = false; onRefresh() }
                        )
                    }
                }
            }
        )

        // Quick Places & Mounted Folders Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlaceChip(
                label = "Downloads",
                icon = Icons.Rounded.Download,
                selected = state.listing.title.equals("Download", ignoreCase = true) ||
                    state.listing.title.equals("Downloads", ignoreCase = true),
                onClick = onOpenDownloads,
                testTag = "place_downloads"
            )
            PlaceChip(
                label = "Internal",
                icon = Icons.Rounded.Smartphone,
                selected = state.mode == DeviceBrowseMode.LOCAL_DIR && state.listing.title == "Internal Storage",
                onClick = onOpenInternalRoot,
                testTag = "place_internal"
            )
            if (onOpenInstalledApps != null) {
                PlaceChip(
                    label = "Apps",
                    icon = Icons.Rounded.Apps,
                    selected = false,
                    onClick = onOpenInstalledApps,
                    testTag = "place_installed_apps"
                )
            }
            PlaceChip(
                label = "Documents",
                icon = Icons.Rounded.FolderOpen,
                selected = state.mode == DeviceBrowseMode.LOCAL_DIR && state.listing.title == "Documents",
                onClick = onOpenDocuments,
                testTag = "place_documents"
            )
            PlaceChip(
                label = "Workspaces",
                icon = Icons.Rounded.Memory,
                selected = state.listing.title == "workspaces",
                onClick = onOpenWorkspaces,
                testTag = "place_workspaces"
            )
            state.mountedTrees.forEach { tree ->
                val isSelected = state.listing.activeMountedTreeUri == tree.uriString
                var mountMenu by remember(tree.uriString) { mutableStateOf(false) }
                Box {
                    PlaceChip(
                        label = tree.label,
                        icon = Icons.Rounded.FolderOpen,
                        selected = isSelected,
                        onClick = {
                            if (isSelected) mountMenu = true else onOpenMountedTree(tree)
                        },
                        testTag = "place_mount_${tree.label}"
                    )
                    DropdownMenu(expanded = mountMenu, onDismissRequest = { mountMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Unmount ${tree.label}") },
                            onClick = { mountMenu = false; onUnmountTree(tree.uriString) }
                        )
                    }
                }
            }
            PlaceChip(
                label = "+ Mount",
                icon = Icons.Rounded.CreateNewFolder,
                selected = false,
                onClick = onMountFolderRequest,
                testTag = "place_mount_add"
            )
        }

        // Quick Binary Category Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DeviceCategoryFilter.entries.forEach { cat ->
                val selected = state.categoryFilter == cat
                val (chipInteraction, chipScale) = rememberBounceInteraction(pressedScale = 0.92f)
                FilterChip(
                    selected = selected,
                    onClick = { onCategorySelected(cat) },
                    interactionSource = chipInteraction,
                    label = {
                        Text(
                            text = cat.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1
                        )
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .graphicsLayer {
                            scaleX = chipScale
                            scaleY = chipScale
                        }
                        .testTag("device_category_${cat.name.lowercase()}")
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Breadcrumb bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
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
                state.listing.breadcrumbs.forEach { (label, key) ->
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clickable { onBreadcrumbClick(key) }
                    )
                }
            }
            Text(
                text = "${state.listing.entries.size} items",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // Inline Filter Search
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchQueryChanged,
            placeholder = { Text("Filter files in current view…", style = MaterialTheme.typography.bodySmall) },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
            },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchQueryChanged("") }) {
                        Icon(Icons.Rounded.Clear, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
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
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .testTag("device_search_input")
        )

        if (state.listing.accessRestricted && state.listing.restrictionHint != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(10.dp),
                color = SignalAmber.copy(alpha = 0.12f),
                border = BorderStroke(1.dp, SignalAmber.copy(alpha = 0.45f))
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = state.listing.restrictionHint,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onMountFolderRequest, modifier = Modifier.height(48.dp)) {
                            Text("Mount Folder")
                        }
                        OutlinedButton(onClick = onOpenSystemPicker, modifier = Modifier.height(48.dp)) {
                            Text("System Picker")
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        AnimatedContent(
            targetState = state.isLoading to isGridView,
            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(140)) },
            label = "device_files_content",
            modifier = Modifier.fillMaxSize()
        ) { (loading, grid) ->
            when {
                loading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(30.dp))
                    }
                }
                state.listing.entries.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize().padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            CxFolderIcon(iconSize = 54.dp)
                            Text(
                                text = state.listing.restrictionHint ?: "Folder is empty or no matching files here.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedButton(onClick = onMountFolderRequest, modifier = Modifier.height(48.dp)) {
                                    Text("Mount Folder")
                                }
                                Button(onClick = onOpenSystemPicker, modifier = Modifier.height(48.dp)) {
                                    Text("System Picker")
                                }
                            }
                        }
                    }
                }
                grid -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(state.listing.entries, key = { it.id }) { entry ->
                            DeviceFileGridTile(
                                entry = entry,
                                fileSizeUnit = fileSizeUnit,
                                onClick = {
                                    if (entry.isDirectory || entry.isArchive) onEntryClick(entry)
                                    else if (entry.isInspectable) onInspectEntry(entry)
                                    else onPreviewEntry(entry)
                                },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("device_file_list")
                    ) {
                        items(state.listing.entries, key = { it.id }) { entry ->
                            DeviceFileListRow(
                                entry = entry,
                                fileSizeUnit = fileSizeUnit,
                                onClick = {
                                    if (entry.isDirectory || entry.isArchive) onEntryClick(entry)
                                    else if (entry.isInspectable) onInspectEntry(entry)
                                    else onPreviewEntry(entry)
                                },
                                onDecompileClick = { onInspectEntry(entry) },
                                onPreviewClick = { onPreviewEntry(entry) },
                                onRenameClick = {
                                    renameInput = entry.name
                                    entryToRename = entry
                                },
                                onDeleteClick = { entryToDelete = entry },
                                onExtractClick = { onExtractEntry?.invoke(entry) },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlaceChip(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = Modifier
            .height(48.dp)
            .clip(RoundedCornerShape(10.dp))
            .bounceClick(pressedScale = 0.94f, onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DeviceFileListRow(
    entry: DeviceFileEntry,
    fileSizeUnit: String,
    onClick: () -> Unit,
    onDecompileClick: () -> Unit,
    onPreviewClick: () -> Unit,
    onRenameClick: () -> Unit,
    onDeleteClick: () -> Unit,
    onExtractClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }
    val dateStr = remember(entry.lastModifiedMs) {
        if (entry.lastModifiedMs <= 0L) ""
        else SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(entry.lastModifiedMs))
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
            .testTag("device_entry_${entry.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (entry.isDirectory) {
                CxFolderIcon(iconSize = 42.dp)
            } else {
                val (icon, tint) = iconForDeviceFile(entry)
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(tint.copy(alpha = 0.13f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = tint,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = entry.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Normal,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val metaText = if (entry.isDirectory) {
                    listOfNotNull(entry.subtitleHint, dateStr.ifBlank { null }).joinToString(" • ")
                } else {
                    listOfNotNull(
                        formatBytes(entry.sizeBytes, fileSizeUnit),
                        entry.subtitleHint,
                        dateStr.ifBlank { null }
                    ).joinToString(" • ")
                }
                if (metaText.isNotBlank()) {
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (!entry.isDirectory && entry.isInspectable) {
                val badge = entry.categoryBadge ?: "DECOMPILE"
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .bounceClick(pressedScale = 0.93f, onClick = onDecompileClick)
                ) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.testTag("device_entry_menu_${entry.name}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "File actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (entry.isArchive) {
                        DropdownMenuItem(
                            text = { Text("Browse Archive") },
                            leadingIcon = { Icon(Icons.Rounded.FolderOpen, contentDescription = null) },
                            onClick = { menuOpen = false; onClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Extract Here") },
                            leadingIcon = { Icon(Icons.Rounded.Unarchive, contentDescription = null) },
                            onClick = { menuOpen = false; onExtractClick() }
                        )
                    }
                    if (!entry.isDirectory) {
                        DropdownMenuItem(
                            text = { Text("Decompile / Inspect") },
                            leadingIcon = { Icon(Icons.Rounded.Code, contentDescription = null) },
                            onClick = { menuOpen = false; onDecompileClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Quick Preview") },
                            leadingIcon = { Icon(Icons.Rounded.Visibility, contentDescription = null) },
                            onClick = { menuOpen = false; onPreviewClick() }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Rename") },
                        leadingIcon = { Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = null) },
                        onClick = { menuOpen = false; onRenameClick() }
                    )
                    DropdownMenuItem(
                        text = { Text("Delete", color = AlertRose) },
                        leadingIcon = { Icon(Icons.Rounded.Delete, contentDescription = null, tint = AlertRose) },
                        onClick = { menuOpen = false; onDeleteClick() }
                    )
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(start = 70.dp)
        )
    }
}

@Composable
private fun DeviceFileGridTile(
    entry: DeviceFileEntry,
    fileSizeUnit: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .bounceClick(pressedScale = 0.92f, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (entry.isDirectory) {
            CxFolderIcon(iconSize = 56.dp)
        } else {
            val (icon, tint) = iconForDeviceFile(entry)
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
            }
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = entry.name,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )
        if (!entry.isDirectory) {
            Text(
                text = entry.categoryBadge ?: formatBytes(entry.sizeBytes, fileSizeUnit),
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                color = if (entry.isInspectable) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

private fun iconForDeviceFile(entry: DeviceFileEntry): Pair<ImageVector, Color> {
    val ext = entry.extension.lowercase(Locale.US)
    return when {
        ext in setOf("apk", "apks", "xapk", "aab", "dex", "smali") -> Icons.Rounded.Android to CxTileOrange
        ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "tgz", "zst", "jar", "war", "ear", "aar", "asar", "pck") -> Icons.Rounded.Archive to CxTileAmber
        ext in setOf("jpg", "jpeg", "png", "gif", "webp", "svg", "bmp", "ico", "tif", "tiff", "heic") -> Icons.Rounded.Image to CxTileTeal
        ext in setOf("mp4", "mkv", "webm", "avi", "mov", "wmv", "3gp", "flv", "m4v") -> Icons.Rounded.Videocam to AlertRose
        ext in setOf("mp3", "wav", "ogg", "m4a", "aac", "flac", "opus", "wma", "mid") -> Icons.Rounded.AudioFile to CxTileOrange
        ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "rtf", "odt", "ods", "odp", "csv", "tsv", "log") -> Icons.Rounded.Description to CxTileCobalt
        ext in setOf("java", "kt", "kts", "py", "pyc", "cs", "fs", "vb", "cpp", "cc", "c", "h", "hpp", "js", "ts", "html", "css", "json", "xml", "yaml", "yml", "toml", "lua", "rs", "go", "swf", "sh", "bat", "ps1") -> Icons.Rounded.Code to CxTilePurple
        ext in setOf("dll", "exe", "winmd", "so", "dylib", "class", "bin", "elf") -> Icons.Rounded.Memory to CxTileTeal
        ext in setOf("ipa", "mobileprovision", "plist") -> Icons.Rounded.PhoneIphone to CxTilePurple
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile to CxTileCobalt
    }
}
