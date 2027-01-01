package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.core.editor.CodeEditorSettings
import com.example.core.engine.BatchRenamePreviewItem
import com.example.core.engine.ClipboardOp
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.DeviceFileEntry
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.DeviceSortMode
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import com.example.core.engine.FolderBookmark
import com.example.core.engine.LibrarySection
import com.example.core.engine.MountedTree
import com.example.ui.components.BatchRenameDialog
import com.example.ui.components.CxFolderIcon
import com.example.ui.components.CxTopBar
import com.example.ui.components.DevicePropertiesDialog
import com.example.ui.components.KotlinCodeEditorDialog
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

@OptIn(ExperimentalFoundationApi::class)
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
    onOpenMediaEntry: ((DeviceFileEntry) -> Unit)? = null,
    onOpenLibrarySection: ((LibrarySection) -> Unit)? = null,
    onOpenStorageAnalyzer: (() -> Unit)? = null,
    onGrantAllFilesAccess: (() -> Unit)? = null,
    onToggleShowHidden: (() -> Unit)? = null,
    onToggleSelect: ((DeviceFileEntry) -> Unit)? = null,
    onSelectAll: (() -> Unit)? = null,
    onClearSelection: (() -> Unit)? = null,
    onStageClipboard: ((List<DeviceFileEntry>, ClipboardOp) -> Unit)? = null,
    onClearClipboard: (() -> Unit)? = null,
    onPasteHere: (() -> Unit)? = null,
    onDeleteSelected: (() -> Unit)? = null,
    onCompressEntries: ((List<DeviceFileEntry>, String) -> Unit)? = null,
    onShareEntries: ((List<DeviceFileEntry>) -> Unit)? = null,
    onOpenExternal: ((DeviceFileEntry) -> Unit)? = null,
    onToggleBookmark: (() -> Unit)? = null,
    onOpenBookmark: ((FolderBookmark) -> Unit)? = null,
    onSizeFilterSelected: ((FileSizeFilter) -> Unit)? = null,
    onDateFilterSelected: ((FileDateFilter) -> Unit)? = null,
    onBatchRename: ((List<BatchRenamePreviewItem>) -> Unit)? = null,
    onSaveTextFile: ((DeviceFileEntry, String) -> Unit)? = null,
    onToggleSearchSubfolders: (() -> Unit)? = null,
    editorSettings: CodeEditorSettings = CodeEditorSettings(),
    onUpdateEditorSettings: (CodeEditorSettings) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isSelecting = state.selectedIds.isNotEmpty()
    BackHandler {
        if (isSelecting) {
            onClearSelection?.invoke()
        } else if (!onNavigateUp()) {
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
    var confirmDeleteSelected by remember { mutableStateOf(false) }
    var itemsToCompress by remember { mutableStateOf<List<DeviceFileEntry>?>(null) }
    var compressNameInput by remember { mutableStateOf("") }
    var propertiesEntry by remember { mutableStateOf<DeviceFileEntry?>(null) }
    var itemsToBatchRename by remember { mutableStateOf<List<DeviceFileEntry>?>(null) }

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
        KotlinCodeEditorDialog(
            title = state.previewTitle,
            initialContent = state.previewContent,
            isEditable = state.previewIsEditable,
            entry = state.previewEntry,
            settings = editorSettings,
            onUpdateSettings = onUpdateEditorSettings,
            onDismiss = onDismissPreview,
            onSave = onSaveTextFile
        )
    }

    if (confirmDeleteSelected) {
        AlertDialog(
            onDismissRequest = { confirmDeleteSelected = false },
            title = { Text("Delete ${state.selectedIds.size} item(s)?") },
            text = { Text("Permanently delete the selected files and folders?") },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDeleteSelected = false
                        onDeleteSelected?.invoke()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = AlertRose)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDeleteSelected = false }) { Text("Cancel") }
            }
        )
    }

    itemsToCompress?.let { targets ->
        AlertDialog(
            onDismissRequest = { itemsToCompress = null },
            title = { Text("Compress to ZIP") },
            text = {
                OutlinedTextField(
                    value = compressNameInput,
                    onValueChange = { compressNameInput = it },
                    label = { Text("Archive name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val nm = compressNameInput.trim().ifBlank { "archive" }
                    itemsToCompress = null
                    onCompressEntries?.invoke(targets, nm)
                }) { Text("Create ZIP") }
            },
            dismissButton = {
                TextButton(onClick = { itemsToCompress = null }) { Text("Cancel") }
            }
        )
    }

    itemsToBatchRename?.let { targets ->
        BatchRenameDialog(
            entries = targets,
            onDismiss = { itemsToBatchRename = null },
            onApply = { previews ->
                itemsToBatchRename = null
                onBatchRename?.invoke(previews)
            }
        )
    }

    propertiesEntry?.let { prop ->
        DevicePropertiesDialog(
            entry = prop,
            fileSizeUnit = fileSizeUnit,
            onDismiss = { propertiesEntry = null }
        )
    }

    val isCurrentBookmarked = remember(state.bookmarks, state.listing.pathLabel) {
        state.bookmarks.any { it.path == state.listing.pathLabel }
    }
    val selectedEntries = remember(state.selectedIds, state.listing.entries) {
        state.listing.entries.filter { it.id in state.selectedIds }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        if (isSelecting) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                tonalElevation = 4.dp,
                modifier = Modifier.fillMaxWidth().height(56.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { onClearSelection?.invoke() }) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "Cancel selection",
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    Text(
                        text = "${state.selectedIds.size} selected",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { onSelectAll?.invoke() }) {
                        Icon(Icons.Rounded.SelectAll, contentDescription = "Select all")
                    }
                    IconButton(onClick = { onStageClipboard?.invoke(selectedEntries, ClipboardOp.COPY) }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy selected")
                    }
                    IconButton(onClick = { onStageClipboard?.invoke(selectedEntries, ClipboardOp.MOVE) }) {
                        Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move selected")
                    }
                    if (onBatchRename != null) {
                        IconButton(
                            onClick = { itemsToBatchRename = selectedEntries },
                            modifier = Modifier.testTag("device_batch_rename_button")
                        ) {
                            Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = "Batch rename selected")
                        }
                    }
                    IconButton(onClick = {
                        compressNameInput = if (selectedEntries.size == 1) {
                            selectedEntries.first().name.substringBeforeLast('.')
                        } else "selected_files"
                        itemsToCompress = selectedEntries
                    }) {
                        Icon(Icons.Rounded.Archive, contentDescription = "Compress to ZIP")
                    }
                    IconButton(onClick = { onShareEntries?.invoke(selectedEntries) }) {
                        Icon(Icons.Rounded.Share, contentDescription = "Share selected")
                    }
                    IconButton(onClick = { confirmDeleteSelected = true }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "Delete selected", tint = AlertRose)
                    }
                }
            }
        } else {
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
                        val hasExtraDeviceFilter = state.sizeFilter != FileSizeFilter.ANY || state.dateFilter != FileDateFilter.ANY
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Sort and filter files",
                            tint = if (hasExtraDeviceFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false }
                    ) {
                        Text(
                            text = "Sort by",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                        )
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
                        if (onSizeFilterSelected != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Size filter",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            FileSizeFilter.entries.forEach { f ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = f.label,
                                            fontWeight = if (f == state.sizeFilter) FontWeight.Bold else FontWeight.Normal,
                                            color = if (f == state.sizeFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        sortMenuOpen = false
                                        onSizeFilterSelected(f)
                                    }
                                )
                            }
                        }
                        if (onDateFilterSelected != null) {
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text(
                                text = "Date filter",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                            )
                            FileDateFilter.entries.forEach { f ->
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            text = f.label,
                                            fontWeight = if (f == state.dateFilter) FontWeight.Bold else FontWeight.Normal,
                                            color = if (f == state.dateFilter) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                        )
                                    },
                                    onClick = {
                                        sortMenuOpen = false
                                        onDateFilterSelected(f)
                                    }
                                )
                            }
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
                        if (!state.hasAllFilesAccess && onGrantAllFilesAccess != null) {
                            DropdownMenuItem(
                                text = { Text("Grant All Files Access", fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary) },
                                leadingIcon = { Icon(Icons.Rounded.Security, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
                                onClick = { overflowOpen = false; onGrantAllFilesAccess() }
                            )
                        }
                        if (onToggleShowHidden != null) {
                            DropdownMenuItem(
                                text = { Text(if (state.showHiddenFiles) "Hide Hidden Files" else "Show Hidden Files") },
                                leadingIcon = { Icon(Icons.Rounded.Visibility, contentDescription = null) },
                                onClick = { overflowOpen = false; onToggleShowHidden() }
                            )
                        }
                        if (state.mode == DeviceBrowseMode.LOCAL_DIR && onToggleBookmark != null) {
                            DropdownMenuItem(
                                text = { Text(if (isCurrentBookmarked) "Remove Bookmark" else "Bookmark Folder") },
                                leadingIcon = {
                                    Icon(
                                        if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        contentDescription = null
                                    )
                                },
                                onClick = { overflowOpen = false; onToggleBookmark() }
                            )
                        }
                        if (onOpenStorageAnalyzer != null) {
                            DropdownMenuItem(
                                text = { Text("Storage Analyzer") },
                                leadingIcon = { Icon(Icons.Rounded.PieChart, contentDescription = null) },
                                onClick = { overflowOpen = false; onOpenStorageAnalyzer() }
                            )
                        }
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
                            text = { Text("Refresh") },
                            leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                            onClick = { overflowOpen = false; onRefresh() }
                        )
                    }
                }
            }
        )
        }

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
            if (onOpenLibrarySection != null) {
                PlaceChip(
                    label = "Images",
                    icon = Icons.Rounded.Image,
                    selected = state.mode == DeviceBrowseMode.LIBRARY && state.activeLibrarySection == LibrarySection.IMAGES,
                    onClick = { onOpenLibrarySection(LibrarySection.IMAGES) },
                    testTag = "place_library_images"
                )
                PlaceChip(
                    label = "Audio",
                    icon = Icons.Rounded.AudioFile,
                    selected = state.mode == DeviceBrowseMode.LIBRARY && state.activeLibrarySection == LibrarySection.AUDIO,
                    onClick = { onOpenLibrarySection(LibrarySection.AUDIO) },
                    testTag = "place_library_audio"
                )
                PlaceChip(
                    label = "Videos",
                    icon = Icons.Rounded.Videocam,
                    selected = state.mode == DeviceBrowseMode.LIBRARY && state.activeLibrarySection == LibrarySection.VIDEOS,
                    onClick = { onOpenLibrarySection(LibrarySection.VIDEOS) },
                    testTag = "place_library_videos"
                )
                PlaceChip(
                    label = "Docs",
                    icon = Icons.Rounded.Description,
                    selected = state.mode == DeviceBrowseMode.LIBRARY && state.activeLibrarySection == LibrarySection.DOCUMENTS,
                    onClick = { onOpenLibrarySection(LibrarySection.DOCUMENTS) },
                    testTag = "place_library_docs"
                )
            }
            if (onOpenStorageAnalyzer != null) {
                PlaceChip(
                    label = "Analyze",
                    icon = Icons.Rounded.PieChart,
                    selected = false,
                    onClick = onOpenStorageAnalyzer,
                    testTag = "place_analyze_storage"
                )
            }
            state.bookmarks.forEach { bm ->
                PlaceChip(
                    label = bm.label,
                    icon = Icons.Rounded.Bookmark,
                    selected = state.listing.pathLabel == bm.path,
                    onClick = { onOpenBookmark?.invoke(bm) },
                    testTag = "place_bookmark_${bm.label}"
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

        // Modern M3 Pill Breadcrumb Bar + Parent Up Action + Item Count Pill
        val crumbs = state.listing.breadcrumbs
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (crumbs.size > 1) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(0.6.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onNavigateUp() }
                        .testTag("device_up_button")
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
                DeviceCrumbChip(
                    label = null,
                    icon = Icons.Rounded.Home,
                    contentDescription = "Home",
                    highlighted = crumbs.isEmpty(),
                    onClick = { onBackHome() }
                )
                val collapseCrumbs = crumbs.size > 3
                crumbs.forEachIndexed { idx, (label, key) ->
                    val visibleCrumb = !collapseCrumbs || idx == 0 || idx >= crumbs.size - 2
                    if (collapseCrumbs && idx == 1) {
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
                    if (visibleCrumb) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                        DeviceCrumbChip(
                            label = label,
                            highlighted = idx == crumbs.lastIndex,
                            onClick = { onBreadcrumbClick(key) }
                        )
                    }
                }
            }
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = "${state.listing.entries.size} items",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Compact M3 Storage Capacity Card for local folders
        if (state.mode == DeviceBrowseMode.LOCAL_DIR && state.storageUsedTotal != null) {
            val (used, total) = state.storageUsedTotal
            val frac = if (total > 0L) (used.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
            val pct = (frac * 100f).toInt()
            val barColor = if (frac > 0.9f) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                border = BorderStroke(
                    0.7.dp,
                    if (frac > 0.9f) MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 4.dp)
                    .testTag("device_storage_capacity_bar")
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Device Storage",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${formatBytes(used, fileSizeUnit)} / ${formatBytes(total, fileSizeUnit)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = barColor.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "$pct%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = barColor,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    LinearProgressIndicator(
                        progress = { frac },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp)),
                        color = barColor
                    )
                }
            }
        }

        // Inline Filter Search (+ recursive subfolder toggle for local browsing)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchQueryChanged,
                placeholder = {
                    Text(
                        text = if (state.searchSubfolders && state.mode == DeviceBrowseMode.LOCAL_DIR) {
                            "Search folder & subfolders…"
                        } else {
                            "Filter files in current view…"
                        },
                        style = MaterialTheme.typography.bodySmall
                    )
                },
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
                    .weight(1f)
                    .testTag("device_search_input")
            )
            if (state.mode == DeviceBrowseMode.LOCAL_DIR && onToggleSearchSubfolders != null) {
                FilterChip(
                    selected = state.searchSubfolders,
                    onClick = onToggleSearchSubfolders,
                    label = { Text("Subfolders", style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("device_search_subfolders_chip")
                )
            }
        }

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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (!state.hasAllFilesAccess && onGrantAllFilesAccess != null) {
                            Button(
                                onClick = onGrantAllFilesAccess,
                                modifier = Modifier.height(48.dp).testTag("grant_all_files_button")
                            ) {
                                Text("Grant All Files Access")
                            }
                        }
                        OutlinedButton(onClick = onMountFolderRequest, modifier = Modifier.height(48.dp)) {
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
            modifier = Modifier.weight(1f).fillMaxWidth()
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
                                if (!state.hasAllFilesAccess && onGrantAllFilesAccess != null) {
                                    Button(onClick = onGrantAllFilesAccess, modifier = Modifier.height(48.dp)) {
                                        Text("Grant Access")
                                    }
                                }
                                OutlinedButton(onClick = onOpenSystemPicker, modifier = Modifier.height(48.dp)) {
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
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(state.listing.entries, key = { it.id }) { entry ->
                            val selected = entry.id in state.selectedIds
                            DeviceFileGridTile(
                                entry = entry,
                                selected = selected,
                                fileSizeUnit = fileSizeUnit,
                                onClick = {
                                    if (isSelecting) onToggleSelect?.invoke(entry)
                                    else handleSmartEntryTap(entry, onEntryClick, onOpenMediaEntry, onInspectEntry, onPreviewEntry)
                                },
                                onLongClick = { onToggleSelect?.invoke(entry) },
                                modifier = Modifier.animateItem()
                            )
                        }
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("device_file_list"),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(state.listing.entries, key = { it.id }) { entry ->
                            val selected = entry.id in state.selectedIds
                            DeviceFileListRow(
                                entry = entry,
                                selected = selected,
                                fileSizeUnit = fileSizeUnit,
                                onClick = {
                                    if (isSelecting) onToggleSelect?.invoke(entry)
                                    else handleSmartEntryTap(entry, onEntryClick, onOpenMediaEntry, onInspectEntry, onPreviewEntry)
                                },
                                onLongClick = { onToggleSelect?.invoke(entry) },
                                onPlayMediaClick = { onOpenMediaEntry?.invoke(entry) },
                                onDecompileClick = { onInspectEntry(entry) },
                                onPreviewClick = { onPreviewEntry(entry) },
                                onCopyClick = { onStageClipboard?.invoke(listOf(entry), ClipboardOp.COPY) },
                                onMoveClick = { onStageClipboard?.invoke(listOf(entry), ClipboardOp.MOVE) },
                                onCompressClick = {
                                    compressNameInput = entry.name.substringBeforeLast('.')
                                    itemsToCompress = listOf(entry)
                                },
                                onShareClick = { onShareEntries?.invoke(listOf(entry)) },
                                onOpenExternalClick = { onOpenExternal?.invoke(entry) },
                                onPropertiesClick = { propertiesEntry = entry },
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

        // CX-style persistent clipboard Paste bar
        state.clipboard?.let { clip ->
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                tonalElevation = 6.dp,
                shadowElevation = 6.dp,
                modifier = Modifier.fillMaxWidth().testTag("device_clipboard_bar")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        text = "${clip.entries.size} item(s) to ${if (clip.operation == ClipboardOp.COPY) "copy" else "move"}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = { onClearClipboard?.invoke() }) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = { onPasteHere?.invoke() },
                        modifier = Modifier.height(48.dp).testTag("device_paste_button")
                    ) {
                        Text("Paste Here")
                    }
                }
            }
        }
    }
}

private fun handleSmartEntryTap(
    entry: DeviceFileEntry,
    onEntryClick: (DeviceFileEntry) -> Unit,
    onOpenMediaEntry: ((DeviceFileEntry) -> Unit)?,
    onInspectEntry: (DeviceFileEntry) -> Unit,
    onPreviewEntry: (DeviceFileEntry) -> Unit
) {
    when {
        entry.isDirectory || entry.isArchive -> onEntryClick(entry)
        DeviceFileTools.isMediaFile(entry.name) && onOpenMediaEntry != null -> onOpenMediaEntry(entry)
        entry.isInspectable -> onInspectEntry(entry)
        else -> onPreviewEntry(entry)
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceFileListRow(
    entry: DeviceFileEntry,
    selected: Boolean = false,
    fileSizeUnit: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    onPlayMediaClick: () -> Unit = {},
    onDecompileClick: () -> Unit,
    onPreviewClick: () -> Unit,
    onCopyClick: () -> Unit = {},
    onMoveClick: () -> Unit = {},
    onCompressClick: () -> Unit = {},
    onShareClick: () -> Unit = {},
    onOpenExternalClick: () -> Unit = {},
    onPropertiesClick: () -> Unit = {},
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
    val isMedia = remember(entry.name) { DeviceFileTools.isMediaFile(entry.name) }
    val isImage = remember(entry.name) { DeviceFileTools.isImageFile(entry.name) }
    val thumbModel = remember(entry.localPath, entry.documentUri, entry.archiveInternalPath) {
        if (entry.archiveInternalPath != null) null else entry.localPath ?: entry.documentUri
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (selected) 1.dp else 0.6.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .testTag("device_entry_${entry.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            } else if (entry.isDirectory) {
                CxFolderIcon(iconSize = 42.dp)
            } else if (isImage && thumbModel != null) {
                AsyncImage(
                    model = thumbModel,
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(42.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                )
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
            if (!entry.isDirectory && isMedia) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = CxTileTeal.copy(alpha = 0.14f),
                    border = BorderStroke(1.dp, CxTileTeal.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(6.dp))
                        .bounceClick(pressedScale = 0.93f, onClick = onPlayMediaClick)
                ) {
                    Text(
                        text = if (isImage) "VIEW" else "PLAY",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = CxTileTeal,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            } else if (!entry.isDirectory && entry.isInspectable) {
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
                    if (isMedia) {
                        DropdownMenuItem(
                            text = { Text(if (isImage) "View Image" else "Play Media") },
                            leadingIcon = { Icon(if (isImage) Icons.Rounded.Image else Icons.Rounded.PlayArrow, contentDescription = null) },
                            onClick = { menuOpen = false; onPlayMediaClick() }
                        )
                    }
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
                            text = { Text("Open With…") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null) },
                            onClick = { menuOpen = false; onOpenExternalClick() }
                        )
                        DropdownMenuItem(
                            text = { Text("Share") },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = { menuOpen = false; onShareClick() }
                        )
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
                        text = { Text("Copy") },
                        leadingIcon = { Icon(Icons.Rounded.ContentCopy, contentDescription = null) },
                        onClick = { menuOpen = false; onCopyClick() }
                    )
                    DropdownMenuItem(
                        text = { Text("Move") },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = null) },
                        onClick = { menuOpen = false; onMoveClick() }
                    )
                    DropdownMenuItem(
                        text = { Text("Compress to ZIP") },
                        leadingIcon = { Icon(Icons.Rounded.Archive, contentDescription = null) },
                        onClick = { menuOpen = false; onCompressClick() }
                    )
                    DropdownMenuItem(
                        text = { Text("Properties") },
                        leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        onClick = { menuOpen = false; onPropertiesClick() }
                    )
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
    }
}

@Composable
private fun DeviceCrumbChip(
    label: String?,
    icon: ImageVector? = null,
    contentDescription: String? = null,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (highlighted) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(
            0.6.dp,
            if (highlighted) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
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
                    tint = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(15.dp)
                )
            }
            if (label != null) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (highlighted) FontWeight.Bold else FontWeight.Medium,
                    color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceFileGridTile(
    entry: DeviceFileEntry,
    selected: Boolean = false,
    fileSizeUnit: String,
    onClick: () -> Unit,
    onLongClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val isImage = remember(entry.name) { DeviceFileTools.isImageFile(entry.name) }
    val thumbModel = remember(entry.localPath, entry.documentUri, entry.archiveInternalPath) {
        if (entry.archiveInternalPath != null) null else entry.localPath ?: entry.documentUri
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f) else MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(
            if (selected) 1.dp else 0.6.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = "Selected", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(30.dp))
            }
        } else if (entry.isDirectory) {
            CxFolderIcon(iconSize = 56.dp)
        } else if (isImage && thumbModel != null) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainer)
            ) {
                AsyncImage(
                    model = thumbModel,
                    contentDescription = entry.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                if (entry.name.lowercase().endsWith(".import")) {
                    Surface(
                        color = Color.Black.copy(alpha = 0.68f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                    ) {
                        Text(
                            text = "IMP",
                            fontSize = 8.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }
            }
        } else {
            val (icon, tint) = iconForDeviceFile(entry)
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tint.copy(alpha = 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(30.dp))
                if (entry.name.lowercase().endsWith(".ogv") || entry.name.lowercase().endsWith(".import")) {
                    Surface(
                        color = tint.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(4.dp),
                        modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                    ) {
                        Text(
                            text = if (entry.name.lowercase().endsWith(".import")) "IMP" else "OGV",
                            fontSize = 8.sp,
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 3.dp, vertical = 1.dp)
                        )
                    }
                }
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
                    color = if (entry.isInspectable || DeviceFileTools.isMediaFile(entry.name)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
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
