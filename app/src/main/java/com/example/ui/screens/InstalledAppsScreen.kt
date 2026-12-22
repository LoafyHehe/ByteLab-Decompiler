package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.Devices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LaptopMac
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAs
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.apps.AppPlatformTarget
import com.example.core.engine.apps.InstalledAppEntry
import com.example.core.engine.apps.PlatformInstalledAppAdapters
import com.example.ui.components.CxTopBar
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.components.rememberBounceInteraction
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class InstalledAppFilter(val label: String) {
    USER_ONLY("User Apps"),
    ALL("All Apps"),
    SPLIT_ONLY("Split APKs")
}

enum class InstalledAppSort(val label: String) {
    NAME("Name (A-Z)"),
    SIZE_DESC("Size (Largest)"),
    UPDATED_DESC("Updated (Newest)")
}

data class InstalledAppsUiState(
    val apps: List<InstalledAppEntry> = emptyList(),
    val isLoading: Boolean = false,
    val searchQuery: String = "",
    val filter: InstalledAppFilter = InstalledAppFilter.USER_ONLY,
    val sortMode: InstalledAppSort = InstalledAppSort.NAME,
    val activePlatform: AppPlatformTarget = AppPlatformTarget.ANDROID,
    val extractingPackageId: String? = null,
    val extractionProgress: Float = 0f,
    val error: String? = null
) {
    val visibleApps: List<InstalledAppEntry>
        get() {
            val q = searchQuery.trim()
            val filtered = apps.filter { entry ->
                val matchesFilter = when (filter) {
                    InstalledAppFilter.USER_ONLY -> !entry.isSystemApp || entry.isSelfApp
                    InstalledAppFilter.ALL -> true
                    InstalledAppFilter.SPLIT_ONLY -> entry.hasSplitPackages
                }
                val matchesQuery = q.isEmpty() ||
                    entry.appName.contains(q, ignoreCase = true) ||
                    entry.packageId.contains(q, ignoreCase = true)
                matchesFilter && matchesQuery
            }
            return when (sortMode) {
                InstalledAppSort.NAME -> filtered.sortedBy { it.appName.lowercase() }
                InstalledAppSort.SIZE_DESC -> filtered.sortedByDescending { it.totalSizeBytes }
                InstalledAppSort.UPDATED_DESC -> filtered.sortedByDescending { it.lastUpdatedMs }
            }
        }
}

@Composable
fun InstalledAppsScreen(
    state: InstalledAppsUiState,
    fileSizeUnit: String,
    loadIcon: (String) -> Drawable?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onSearchChanged: (String) -> Unit,
    onFilterSelected: (InstalledAppFilter) -> Unit,
    onSortSelected: (InstalledAppSort) -> Unit,
    onDecompileApp: (InstalledAppEntry) -> Unit,
    onExtractApp: (InstalledAppEntry, Boolean) -> Unit,
    onSaveAppAs: (InstalledAppEntry, Boolean) -> Unit,
    onImportIpaFallback: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var sortMenuOpen by remember { mutableStateOf(false) }
    var showPlatformsDialog by remember { mutableStateOf(false) }
    var inspectInfoApp by remember { mutableStateOf<InstalledAppEntry?>(null) }

    if (showPlatformsDialog) {
        PlatformSupportDialog(
            activePlatform = state.activePlatform,
            onDismiss = { showPlatformsDialog = false },
            onImportIpaFallback = {
                showPlatformsDialog = false
                onImportIpaFallback()
            }
        )
    }

    inspectInfoApp?.let { app ->
        AlertDialog(
            onDismissRequest = { inspectInfoApp = null },
            title = { Text(app.appName, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    InfoLine("Package ID", app.packageId)
                    InfoLine("Version", "${app.versionName} (${app.versionCode})")
                    InfoLine("Platform", "${app.platform.displayName} • ${app.platform.bundleFormat}")
                    InfoLine("Total Size", formatBytes(app.totalSizeBytes, fileSizeUnit))
                    InfoLine("Format", app.installLocationLabel)
                    InfoLine("Base Path", app.primaryPackagePath, mono = true)
                    if (app.splitPackagePaths.isNotEmpty()) {
                        InfoLine("Split APKs", app.splitPackagePaths.joinToString("\n"), mono = true)
                    }
                    if (app.isSelfApp) {
                        Text(
                            text = "Open-source build: ByteLab can be freely extracted and inspected.",
                            style = MaterialTheme.typography.bodySmall,
                            color = ProvenanceEmerald
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        inspectInfoApp = null
                        onDecompileApp(app)
                    },
                    modifier = Modifier.testTag("app_info_decompile_button")
                ) {
                    Text("Decompile")
                }
            },
            dismissButton = {
                TextButton(onClick = { inspectInfoApp = null }) { Text("Close") }
            }
        )
    }

    val visibleApps = state.visibleApps

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(
            title = "Installed Apps",
            onBack = onBack,
            actions = {
                IconButton(
                    onClick = { showPlatformsDialog = true },
                    modifier = Modifier.testTag("apps_platforms_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Devices,
                        contentDescription = "Cross-platform support",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Box {
                    IconButton(
                        onClick = { sortMenuOpen = true },
                        modifier = Modifier.testTag("apps_sort_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Sort,
                            contentDescription = "Sort apps",
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    DropdownMenu(
                        expanded = sortMenuOpen,
                        onDismissRequest = { sortMenuOpen = false }
                    ) {
                        InstalledAppSort.entries.forEach { mode ->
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
                    onClick = onRefresh,
                    modifier = Modifier.testTag("apps_refresh_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh installed apps",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        )

        // Extraction progress strip
        AnimatedVisibility(
            visible = state.extractingPackageId != null,
            enter = fadeIn(tween(150)),
            exit = fadeOut(tween(180))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Extracting ${state.extractingPackageId.orEmpty()} (${(state.extractionProgress * 100).toInt()}%)…",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                LinearProgressIndicator(
                    progress = { state.extractionProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        // Cross-platform header card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp)
                .bounceClick(pressedScale = 0.98f, onClick = { showPlatformsDialog = true })
                .testTag("apps_platform_banner"),
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(CxTileOrange.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Android,
                        contentDescription = null,
                        tint = CxTileOrange,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${visibleApps.size} apps • ${state.activePlatform.displayName} (${state.activePlatform.bundleFormat})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "Tap any app to decompile directly or extract its APK • Win/macOS/iOS ready",
                        style = MaterialTheme.typography.bodySmall,
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Icon(
                    imageVector = Icons.Rounded.Info,
                    contentDescription = "Platform support details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Filter chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            InstalledAppFilter.entries.forEach { filter ->
                val selected = state.filter == filter
                val (interaction, scale) = rememberBounceInteraction(pressedScale = 0.92f)
                FilterChip(
                    selected = selected,
                    onClick = { onFilterSelected(filter) },
                    interactionSource = interaction,
                    label = { Text(filter.label, style = MaterialTheme.typography.labelMedium) },
                    modifier = Modifier
                        .height(48.dp)
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                        }
                        .testTag("apps_filter_${filter.name.lowercase()}")
                )
            }
        }

        // Search input
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = onSearchChanged,
            placeholder = { Text("Search installed apps or package ID…") },
            leadingIcon = {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
            },
            trailingIcon = {
                if (state.searchQuery.isNotEmpty()) {
                    IconButton(onClick = { onSearchChanged("") }) {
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
                .testTag("apps_search_input")
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when {
            state.isLoading -> {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(30.dp))
                        Text(
                            text = "Scanning installed apps…",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            visibleApps.isEmpty() -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Apps,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(48.dp)
                        )
                        Text(
                            text = if (state.error != null) state.error else "No matching installed apps found.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        OutlinedButton(onClick = onRefresh, modifier = Modifier.height(48.dp)) {
                            Text("Rescan Apps")
                        }
                    }
                }
            }
            else -> {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("installed_apps_list"),
                    contentPadding = PaddingValues(bottom = 24.dp)
                ) {
                    items(visibleApps, key = { it.id }) { app ->
                        InstalledAppRow(
                            entry = app,
                            fileSizeUnit = fileSizeUnit,
                            loadIcon = loadIcon,
                            onDecompileClick = { onDecompileApp(app) },
                            onExtractClick = { forceBase -> onExtractApp(app, forceBase) },
                            onSaveAsClick = { forceBase -> onSaveAppAs(app, forceBase) },
                            onInfoClick = { inspectInfoApp = app },
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledAppRow(
    entry: InstalledAppEntry,
    fileSizeUnit: String,
    loadIcon: (String) -> Drawable?,
    onDecompileClick: () -> Unit,
    onExtractClick: (Boolean) -> Unit,
    onSaveAsClick: (Boolean) -> Unit,
    onInfoClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuOpen by remember { mutableStateOf(false) }
    var appBitmap by remember(entry.packageId) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(entry.packageId) {
        val loaded = withContext(Dispatchers.IO) {
            runCatching { loadIcon(entry.packageId)?.toSafeImageBitmap() }.getOrNull()
        }
        appBitmap = loaded
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .bounceClick(pressedScale = 0.97f, onClick = onDecompileClick)
            .testTag("installed_app_row_${entry.packageId}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (appBitmap != null) {
                Image(
                    bitmap = appBitmap!!,
                    contentDescription = "${entry.appName} icon",
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(CxTileCobalt.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Android,
                        contentDescription = null,
                        tint = CxTileCobalt,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = entry.appName,
                        style = MaterialTheme.typography.titleMedium,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (entry.isSelfApp) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = SignalAmber.copy(alpha = 0.16f)
                        ) {
                            Text(
                                text = "SELF",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = SignalAmber,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    } else if (entry.hasSplitPackages) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = CxTilePurple.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "SPLIT",
                                style = MaterialTheme.typography.labelSmall,
                                fontSize = 9.sp,
                                fontWeight = FontWeight.Bold,
                                color = CxTilePurple,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                            )
                        }
                    }
                }
                Text(
                    text = entry.packageId,
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "v${entry.versionName} • ${formatBytes(entry.totalSizeBytes, fileSizeUnit)}",
                    style = MaterialTheme.typography.bodySmall,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }

            // Quick extract button (48.dp touch target)
            IconButton(
                onClick = { onExtractClick(false) },
                enabled = entry.canExtractDirectly,
                modifier = Modifier.testTag("extract_app_${entry.packageId}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Download,
                    contentDescription = "Extract ${entry.appName} ${entry.exportExtension.uppercase()}",
                    tint = if (entry.canExtractDirectly) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Box {
                IconButton(
                    onClick = { menuOpen = true },
                    modifier = Modifier.testTag("app_menu_${entry.packageId}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "App actions",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Decompile / Inspect") },
                        leadingIcon = { Icon(Icons.Rounded.Code, contentDescription = null) },
                        onClick = { menuOpen = false; onDecompileClick() }
                    )
                    DropdownMenuItem(
                        text = {
                            Text(if (entry.hasSplitPackages) "Extract Full Bundle (.apks)" else "Extract APK")
                        },
                        leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null) },
                        enabled = entry.canExtractDirectly,
                        onClick = { menuOpen = false; onExtractClick(false) }
                    )
                    if (entry.hasSplitPackages) {
                        DropdownMenuItem(
                            text = { Text("Extract Base APK Only") },
                            leadingIcon = { Icon(Icons.Rounded.Android, contentDescription = null) },
                            enabled = entry.canExtractDirectly,
                            onClick = { menuOpen = false; onExtractClick(true) }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Save As… (Choose Folder)") },
                        leadingIcon = { Icon(Icons.Rounded.SaveAs, contentDescription = null) },
                        enabled = entry.canExtractDirectly,
                        onClick = { menuOpen = false; onSaveAsClick(false) }
                    )
                    DropdownMenuItem(
                        text = { Text("Package Info") },
                        leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                        onClick = { menuOpen = false; onInfoClick() }
                    )
                }
            }
        }
        HorizontalDivider(
            color = MaterialTheme.colorScheme.outlineVariant,
            modifier = Modifier.padding(start = 72.dp)
        )
    }
}

@Composable
private fun PlatformSupportDialog(
    activePlatform: AppPlatformTarget,
    onDismiss: () -> Unit,
    onImportIpaFallback: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Cross-Platform App Discovery") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "ByteLab uses one shared InstalledAppProvider contract so the exact same Decompile & Extract workflow works across platforms:",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                PlatformInstalledAppAdapters.allTargets.forEach { target ->
                    val isCurrent = target == activePlatform
                    val icon = when (target) {
                        AppPlatformTarget.ANDROID -> Icons.Rounded.Android
                        AppPlatformTarget.WINDOWS -> Icons.Rounded.Computer
                        AppPlatformTarget.MACOS -> Icons.Rounded.LaptopMac
                        AppPlatformTarget.IOS -> Icons.Rounded.PhoneIphone
                    }
                    val accent = when (target) {
                        AppPlatformTarget.ANDROID -> ProvenanceEmerald
                        AppPlatformTarget.WINDOWS -> CxTileCobalt
                        AppPlatformTarget.MACOS -> CxTileTeal
                        AppPlatformTarget.IOS -> CxTileAmber
                    }
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isCurrent) accent.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(
                            1.dp,
                            if (isCurrent) accent.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "${target.displayName} (${target.bundleFormat})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                                if (isCurrent) {
                                    Text(
                                        text = "ACTIVE",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = accent
                                    )
                                }
                            }
                            Text(
                                text = target.discoveryMechanism,
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = target.limitationNote,
                                style = MaterialTheme.typography.bodySmall,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            TextButton(onClick = onImportIpaFallback) {
                Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(4.dp))
                Text("Import File")
            }
        }
    )
}

@Composable
private fun InfoLine(label: String, value: String, mono: Boolean = false) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = if (mono) FontFamily.Monospace else FontFamily.Default,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

private fun Drawable.toSafeImageBitmap(): ImageBitmap {
    if (this is BitmapDrawable && bitmap != null && !bitmap.isRecycled) {
        return bitmap.asImageBitmap()
    }
    val w = intrinsicWidth.coerceIn(48, 128)
    val h = intrinsicHeight.coerceIn(48, 128)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bmp.asImageBitmap()
}
