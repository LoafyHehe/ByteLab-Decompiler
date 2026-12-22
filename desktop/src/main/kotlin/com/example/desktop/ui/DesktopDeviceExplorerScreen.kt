package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.ArrowUpward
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
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceFileTools
import com.example.core.engine.ExplorerOrganizer
import com.example.core.engine.FileDateFilter
import com.example.core.engine.FileSizeFilter
import java.awt.Desktop
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.imageio.ImageIO
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.Clip

private data class DesktopDiskEntry(
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val sizeBytes: Long,
    val lastModifiedMs: Long,
    val extension: String,
    val badge: String?
)

@Composable
fun DesktopDeviceExplorerScreen(
    currentDir: File,
    workspacesDir: File,
    initialCategory: DesktopDeviceCategory,
    onDirChanged: (File) -> Unit,
    onBackHome: () -> Unit,
    onDecompileFile: (File) -> Unit,
    onStatusMessage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    var category by remember(initialCategory) { mutableStateOf(initialCategory) }
    var sortMode by remember { mutableStateOf(DesktopSortMode.NAME_ASC) }
    var sizeFilter by remember { mutableStateOf(FileSizeFilter.ANY) }
    var dateFilter by remember { mutableStateOf(FileDateFilter.ANY) }
    var searchQuery by remember { mutableStateOf("") }
    var showHidden by remember { mutableStateOf(false) }
    var isGridView by remember { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }

    var previewFile by remember { mutableStateOf<File?>(null) }
    var showNewFolderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }
    var renameTarget by remember { mutableStateOf<File?>(null) }
    var renameValue by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<File?>(null) }

    val homeDir = remember { File(System.getProperty("user.home", ".")) }
    val downloadsDir = remember { File(homeDir, "Downloads") }
    val desktopDir = remember { File(homeDir, "Desktop") }
    val docsDir = remember { File(homeDir, "Documents") }
    val rootDrives = remember { File.listRoots()?.toList().orEmpty() }

    val entries = remember(currentDir.absolutePath, refreshTick, showHidden, category, sortMode, sizeFilter, dateFilter, searchQuery) {
        val raw = runCatching { currentDir.listFiles()?.toList().orEmpty() }.getOrDefault(emptyList())
        val mapped = raw.mapNotNull { f ->
            val name = f.name
            if (name.isBlank()) return@mapNotNull null
            if (!showHidden && (name.startsWith(".") || f.isHidden)) return@mapNotNull null
            val isDir = f.isDirectory
            val ext = if (isDir) "" else name.substringAfterLast('.', "").lowercase(Locale.US)
            DesktopDiskEntry(
                file = f,
                name = name,
                isDirectory = isDir,
                sizeBytes = if (isDir) 0L else f.length(),
                lastModifiedMs = f.lastModified(),
                extension = ext,
                badge = if (isDir) null else DeviceFileBrowser.categoryBadgeFor(name)
            )
        }
        val q = searchQuery.trim()
        val nowMs = System.currentTimeMillis()
        val filtered = mapped.filter { e ->
            if (q.isNotEmpty() && !e.name.contains(q, ignoreCase = true)) return@filter false
            if (e.isDirectory) return@filter true
            if (!matchesDesktopCategory(e, category)) return@filter false
            if (!ExplorerOrganizer.matchesSize(e.sizeBytes, sizeFilter)) return@filter false
            if (!ExplorerOrganizer.matchesDate(e.lastModifiedMs, dateFilter, nowMs)) return@filter false
            true
        }
        filtered.sortedWith(
            compareBy<DesktopDiskEntry> { if (it.isDirectory) 0 else 1 }
                .thenComparing { a, b ->
                    when (sortMode) {
                        DesktopSortMode.NAME_ASC -> a.name.lowercase(Locale.US).compareTo(b.name.lowercase(Locale.US))
                        DesktopSortMode.NAME_DESC -> b.name.lowercase(Locale.US).compareTo(a.name.lowercase(Locale.US))
                        DesktopSortMode.SIZE_DESC -> b.sizeBytes.compareTo(a.sizeBytes)
                        DesktopSortMode.SIZE_ASC -> a.sizeBytes.compareTo(b.sizeBytes)
                        DesktopSortMode.DATE_DESC -> b.lastModifiedMs.compareTo(a.lastModifiedMs)
                        DesktopSortMode.DATE_ASC -> a.lastModifiedMs.compareTo(b.lastModifiedMs)
                    }
                }
        )
    }

    val dateFormatter = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US) }

    // Dialogs
    previewFile?.let { file ->
        DesktopMediaPreviewDialog(
            file = file,
            onDismiss = { previewFile = null },
            onDecompile = {
                previewFile = null
                onDecompileFile(file)
            },
            onOpenExternal = { openFileWithOs(file, onStatusMessage) }
        )
    }

    if (showNewFolderDialog) {
        AlertDialog(
            onDismissRequest = { showNewFolderDialog = false },
            title = { Text("Create New Folder") },
            text = {
                OutlinedTextField(
                    value = newFolderName,
                    onValueChange = { newFolderName = it },
                    placeholder = { Text("Folder name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val trimmed = newFolderName.trim()
                    if (trimmed.isNotEmpty()) {
                        val dest = File(currentDir, trimmed)
                        if (dest.mkdirs()) {
                            onStatusMessage("Created folder ${dest.name}")
                            refreshTick++
                        } else {
                            onStatusMessage("Unable to create folder ${dest.name}")
                        }
                    }
                    newFolderName = ""
                    showNewFolderDialog = false
                }) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewFolderDialog = false }) { Text("Cancel") }
            }
        )
    }

    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename ${target.name}") },
            text = {
                OutlinedTextField(
                    value = renameValue,
                    onValueChange = { renameValue = it },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val clean = renameValue.trim()
                    if (clean.isNotEmpty() && clean != target.name) {
                        val dest = File(target.parentFile, clean)
                        if (target.renameTo(dest)) {
                            onStatusMessage("Renamed to $clean")
                            refreshTick++
                        } else {
                            onStatusMessage("Rename failed for ${target.name}")
                        }
                    }
                    renameTarget = null
                }) { Text("Rename") }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) { Text("Cancel") }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete ${target.name}?") },
            text = { Text("This permanently deletes \"${target.absolutePath}\" from disk.") },
            confirmButton = {
                Button(onClick = {
                    val ok = if (target.isDirectory) target.deleteRecursively() else target.delete()
                    onStatusMessage(if (ok) "Deleted ${target.name}" else "Failed to delete ${target.name}")
                    refreshTick++
                    deleteTarget = null
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        CxTopBar(
            title = currentDir.name.ifBlank { currentDir.absolutePath },
            onBack = onBackHome,
            actions = {
                IconButton(onClick = {
                    currentDir.parentFile?.let { onDirChanged(it) }
                }, enabled = currentDir.parentFile != null) {
                    Icon(Icons.Rounded.ArrowUpward, contentDescription = "Up directory")
                }
                IconButton(onClick = { showNewFolderDialog = true }) {
                    Icon(Icons.Rounded.CreateNewFolder, contentDescription = "New Folder")
                }
                IconButton(onClick = { showHidden = !showHidden }) {
                    Icon(
                        imageVector = if (showHidden) Icons.Rounded.Visibility else Icons.Rounded.VisibilityOff,
                        contentDescription = "Toggle hidden files",
                        tint = if (showHidden) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                }
                Box {
                    IconButton(onClick = { sortMenuOpen = true }) {
                        Icon(Icons.AutoMirrored.Rounded.Sort, contentDescription = "Sort order")
                    }
                    DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                        DesktopSortMode.entries.forEach { mode ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = mode.label,
                                        fontWeight = if (mode == sortMode) FontWeight.Bold else FontWeight.Normal,
                                        color = if (mode == sortMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                    )
                                },
                                onClick = { sortMode = mode; sortMenuOpen = false }
                            )
                        }
                    }
                }
                IconButton(onClick = { isGridView = !isGridView }) {
                    Icon(
                        imageVector = if (isGridView) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView,
                        contentDescription = "Toggle Grid/List"
                    )
                }
                IconButton(onClick = { refreshTick++ }) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "Refresh")
                }
            }
        )

        // Places & Drives bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlaceChip("Home", Icons.Rounded.Home, currentDir.absolutePath == homeDir.absolutePath) {
                onDirChanged(homeDir)
            }
            if (downloadsDir.exists()) {
                PlaceChip("Downloads", Icons.Rounded.Download, currentDir.absolutePath == downloadsDir.absolutePath) {
                    onDirChanged(downloadsDir)
                }
            }
            if (desktopDir.exists()) {
                PlaceChip("Desktop", Icons.Rounded.FolderOpen, currentDir.absolutePath == desktopDir.absolutePath) {
                    onDirChanged(desktopDir)
                }
            }
            if (docsDir.exists()) {
                PlaceChip("Documents", Icons.Rounded.Description, currentDir.absolutePath == docsDir.absolutePath) {
                    onDirChanged(docsDir)
                }
            }
            PlaceChip("Workspaces", Icons.Rounded.Memory, currentDir.absolutePath == workspacesDir.absolutePath) {
                workspacesDir.mkdirs()
                onDirChanged(workspacesDir)
            }
            rootDrives.forEach { root ->
                val label = root.absolutePath.ifBlank { "/" }
                PlaceChip(label, Icons.Rounded.Storage, currentDir.absolutePath == root.absolutePath) {
                    onDirChanged(root)
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Breadcrumb + Search bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = currentDir.absolutePath,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Filter current folder…", style = MaterialTheme.typography.bodySmall) },
                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Rounded.Clear, contentDescription = "Clear", modifier = Modifier.size(16.dp))
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                textStyle = MaterialTheme.typography.bodySmall,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline
                ),
                modifier = Modifier.width(260.dp)
            )
        }

        // Category + Size + Date filters strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            DesktopDeviceCategory.entries.forEach { cat ->
                FilterChip(
                    selected = category == cat,
                    onClick = { category = cat },
                    label = { Text(cat.label, style = MaterialTheme.typography.labelMedium) }
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            FileSizeFilter.entries.forEach { sf ->
                if (sf != FileSizeFilter.ANY || sizeFilter != FileSizeFilter.ANY) {
                    FilterChip(
                        selected = sizeFilter == sf,
                        onClick = { sizeFilter = if (sizeFilter == sf) FileSizeFilter.ANY else sf },
                        label = { Text(sf.label, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
            FileDateFilter.entries.forEach { df ->
                if (df != FileDateFilter.ANY || dateFilter != FileDateFilter.ANY) {
                    FilterChip(
                        selected = dateFilter == df,
                        onClick = { dateFilter = if (dateFilter == df) FileDateFilter.ANY else df },
                        label = { Text(df.label, style = MaterialTheme.typography.labelMedium) }
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)

        if (entries.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CxFolderIcon(iconSize = 52.dp)
                    Text(
                        text = "No matching files in ${currentDir.name.ifBlank { currentDir.absolutePath }}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (category != DesktopDeviceCategory.ALL || sizeFilter != FileSizeFilter.ANY || dateFilter != FileDateFilter.ANY || searchQuery.isNotEmpty()) {
                        TextButton(onClick = {
                            category = DesktopDeviceCategory.ALL
                            sizeFilter = FileSizeFilter.ANY
                            dateFilter = FileDateFilter.ANY
                            searchQuery = ""
                        }) { Text("Reset Filters") }
                    }
                }
            }
        } else if (isGridView) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(entries, key = { it.file.absolutePath }) { entry ->
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.bounceClick {
                            if (entry.isDirectory) onDirChanged(entry.file)
                            else if (DeviceFileBrowser.isInspectableBinary(entry.name) && !DeviceFileTools.isMediaFile(entry.name)) {
                                onDecompileFile(entry.file)
                            } else {
                                previewFile = entry.file
                            }
                        }
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (entry.isDirectory) {
                                CxFolderIcon(iconSize = 44.dp)
                            } else {
                                val (ico, tint) = diskIconAndTint(entry.name)
                                Icon(ico, contentDescription = null, tint = tint, modifier = Modifier.size(38.dp))
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = entry.name,
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                            Text(
                                text = if (entry.isDirectory) "Folder" else formatBytes(entry.sizeBytes),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(entries, key = { it.file.absolutePath }) { entry ->
                    val inspectable = !entry.isDirectory && DeviceFileBrowser.isInspectableBinary(entry.name)
                    val isMediaOrText = !entry.isDirectory && (
                        DeviceFileTools.isMediaFile(entry.name) || entry.extension in setOf("txt", "md", "json", "xml", "log", "yaml", "yml", "c", "cpp", "h", "hpp", "kt", "java", "py", "cs", "go", "rs", "lua", "js", "ts")
                        )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                when {
                                    entry.isDirectory -> onDirChanged(entry.file)
                                    isMediaOrText && !inspectable -> previewFile = entry.file
                                    inspectable -> onDecompileFile(entry.file)
                                    else -> previewFile = entry.file
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (entry.isDirectory) {
                            CxFolderIcon(iconSize = 38.dp)
                        } else {
                            val (ico, tint) = diskIconAndTint(entry.name)
                            Box(modifier = Modifier.size(38.dp), contentAlignment = Alignment.Center) {
                                Icon(ico, contentDescription = null, tint = tint, modifier = Modifier.size(28.dp))
                            }
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = entry.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                entry.badge?.let { badge ->
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer
                                    ) {
                                        Text(
                                            text = badge,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                        )
                                    }
                                }
                            }
                            val meta = if (entry.isDirectory) {
                                dateFormatter.format(Date(entry.lastModifiedMs))
                            } else {
                                "${formatBytes(entry.sizeBytes)} • ${dateFormatter.format(Date(entry.lastModifiedMs))}"
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        if (!entry.isDirectory) {
                            if (inspectable) {
                                OutlinedButton(
                                    onClick = { onDecompileFile(entry.file) },
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                                    modifier = Modifier.height(34.dp).padding(end = 6.dp)
                                ) {
                                    Text("Decompile", style = MaterialTheme.typography.labelMedium)
                                }
                            }
                            IconButton(onClick = { previewFile = entry.file }) {
                                Icon(Icons.Rounded.Visibility, contentDescription = "Preview", modifier = Modifier.size(19.dp))
                            }
                        }
                        IconButton(onClick = {
                            renameTarget = entry.file
                            renameValue = entry.name
                        }) {
                            Icon(Icons.Rounded.DriveFileRenameOutline, contentDescription = "Rename", modifier = Modifier.size(19.dp))
                        }
                        IconButton(onClick = { deleteTarget = entry.file }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "Delete", tint = AlertRose, modifier = Modifier.size(19.dp))
                        }
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant, modifier = Modifier.padding(start = 64.dp))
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
    onClick: () -> Unit
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        leadingIcon = { Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp)) },
        label = { Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
            selectedLabelColor = MaterialTheme.colorScheme.primary
        )
    )
}

@Composable
private fun DesktopMediaPreviewDialog(
    file: File,
    onDismiss: () -> Unit,
    onDecompile: () -> Unit,
    onOpenExternal: () -> Unit
) {
    val isImage = DeviceFileTools.isImageFile(file.name)
    val isAudio = DeviceFileTools.isAudioFile(file.name)
    val bitmap: ImageBitmap? = remember(file.absolutePath, isImage) {
        if (!isImage) null
        else runCatching { ImageIO.read(file)?.toComposeImageBitmap() }.getOrNull()
    }
    var audioClip by remember(file.absolutePath) { mutableStateOf<Clip?>(null) }
    var isPlaying by remember(file.absolutePath) { mutableStateOf(false) }

    DisposableEffect(file.absolutePath) {
        onDispose {
            runCatching { audioClip?.stop(); audioClip?.close() }
        }
    }

    val textPreview: String? = remember(file.absolutePath, isImage, isAudio) {
        if (isImage || isAudio || DeviceFileTools.isVideoFile(file.name)) null
        else runCatching {
            val max = minOf(file.length(), 128L * 1024L).toInt()
            val bytes = ByteArray(max)
            file.inputStream().use { inp -> inp.read(bytes) }
            val nonPrintable = bytes.take(512).count { it.toInt() == 0 }
            if (nonPrintable == 0) String(bytes, Charsets.UTF_8) else null
        }.getOrNull()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(formatBytes(file.length()), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 180.dp, max = 440.dp),
                contentAlignment = Alignment.Center
            ) {
                when {
                    bitmap != null -> {
                        Image(
                            bitmap = bitmap,
                            contentDescription = file.name,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp))
                        )
                    }
                    isAudio -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = CxTileOrange, modifier = Modifier.size(56.dp))
                            Text(file.name, style = MaterialTheme.typography.titleMedium)
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                if (file.extension.equals("wav", ignoreCase = true)) {
                                    Button(onClick = {
                                        if (isPlaying) {
                                            audioClip?.stop()
                                            isPlaying = false
                                        } else {
                                            runCatching {
                                                val ais = AudioSystem.getAudioInputStream(file)
                                                val clip = AudioSystem.getClip()
                                                clip.open(ais)
                                                clip.start()
                                                audioClip = clip
                                                isPlaying = true
                                            }
                                        }
                                    }) {
                                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (isPlaying) "Stop WAV" else "Play WAV")
                                    }
                                }
                                OutlinedButton(onClick = onOpenExternal) {
                                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Open in System Player")
                                }
                            }
                        }
                    }
                    textPreview != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(MaterialTheme.colorScheme.surfaceContainerLow, RoundedCornerShape(8.dp))
                                .verticalScroll(rememberScrollState())
                                .padding(10.dp)
                        ) {
                            Text(
                                text = textPreview,
                                fontFamily = JetBrainsMonoFamily,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    else -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(48.dp))
                            Text(
                                text = "Binary file (${formatBytes(file.length())}). Open with ByteLab Decompiler to disassemble, deobfuscate & inspect.",
                                style = MaterialTheme.typography.bodyMedium,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (DeviceFileBrowser.isInspectableBinary(file.name)) {
                Button(onClick = onDecompile) { Text("Decompile in ByteLab") }
            } else {
                Button(onClick = onOpenExternal) { Text("Open Externally") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

private fun matchesDesktopCategory(e: DesktopDiskEntry, cat: DesktopDeviceCategory): Boolean = when (cat) {
    DesktopDeviceCategory.ALL -> true
    DesktopDeviceCategory.INSPECTABLE -> DeviceFileBrowser.isInspectableBinary(e.name)
    DesktopDeviceCategory.APK_DEX -> e.extension in DeviceFileBrowser.APK_EXTS || e.extension in setOf("jar", "class")
    DesktopDeviceCategory.DOTNET_PE -> e.extension in DeviceFileBrowser.DOTNET_EXTS || e.extension == "so" || e.extension == "elf"
    DesktopDeviceCategory.IOS_IPA -> e.extension in DeviceFileBrowser.IOS_EXTS
    DesktopDeviceCategory.IMAGES -> DeviceFileTools.isImageFile(e.name)
    DesktopDeviceCategory.MEDIA -> DeviceFileTools.isAudioFile(e.name) || DeviceFileTools.isVideoFile(e.name)
    DesktopDeviceCategory.DOCUMENTS -> e.extension in DeviceFileBrowser.DOC_EXTS
    DesktopDeviceCategory.ARCHIVES -> DeviceFileBrowser.isArchiveFile(e.name)
}

private fun diskIconAndTint(name: String): Pair<ImageVector, Color> {
    val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
    return when {
        DeviceFileTools.isImageFile(name) -> Icons.Rounded.Image to CxTileEmerald
        DeviceFileTools.isVideoFile(name) -> Icons.Rounded.Videocam to CxTileCrimson
        DeviceFileTools.isAudioFile(name) -> Icons.Rounded.AudioFile to CxTileAmber
        ext in DeviceFileBrowser.APK_EXTS -> Icons.Rounded.Android to CxTileLime
        ext in DeviceFileBrowser.IOS_EXTS -> Icons.Rounded.PhoneIphone to CxTilePurple
        ext in DeviceFileBrowser.DOTNET_EXTS || ext == "so" || ext == "elf" -> Icons.Rounded.Memory to CxTileIndigo
        ext in DeviceFileBrowser.ARCHIVE_CONTAINER_EXTS -> Icons.Rounded.Archive to CxTileCobalt
        ext in DeviceFileBrowser.CODE_EXTS -> Icons.Rounded.Code to CxTileTeal
        ext in DeviceFileBrowser.DOC_EXTS -> Icons.Rounded.Description to CxTileSlate
        else -> Icons.AutoMirrored.Rounded.InsertDriveFile to CxTileSlate
    }
}

private fun openFileWithOs(file: File, onStatus: (String) -> Unit) {
    runCatching {
        if (Desktop.isDesktopSupported()) {
            Desktop.getDesktop().open(file)
        } else {
            onStatus("Desktop open not supported on this OS.")
        }
    }.onFailure { err ->
        onStatus("Cannot open ${file.name}: ${err.message}")
    }
}
