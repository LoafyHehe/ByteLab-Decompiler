package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.minimumInteractiveComponentSize
import com.example.R
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.LibrarySection
import com.example.core.engine.MemorySnapshot
import com.example.core.integration.ShizukuAccessManager
import com.example.core.security.MalwareScanReport
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.data.ProjectEntity
import com.example.ui.components.ByteLabLogoMark
import com.example.ui.components.CxCircleActionTile
import com.example.ui.components.CxFolderIcon
import com.example.ui.components.CxHeaderWave
import com.example.ui.components.CxStorageRing
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.components.rememberBounceInteraction
import com.example.ui.theme.AlertRose
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCharcoal
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.CxTileIndigo
import com.example.ui.theme.CxTileLime
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileSkyBlue
import com.example.ui.theme.CxTileSlate
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.LocalAccentColor
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.ExplorerFilter
import kotlinx.coroutines.launch

/**
 * ByteLab Classic Workbench screen:
 * signature hero with swipeable circular gauge & wave cutout, 3-tab bar,
 * 3-column circular action grid, integrated malware/sandbox/updater cards, and recent workspace list.
 */
@Composable
fun WorkbenchScreen(
    projects: List<ProjectEntity>,
    activeProjectId: String?,
    memorySnapshot: MemorySnapshot,
    progress: AnalysisProgress,
    runtimeReport: RuntimeStatusReport,
    shizukuStatus: ShizukuAccessManager.Status,
    fileSizeUnit: String,
    onOpenDocumentClick: () -> Unit,
    onInspectSelfClick: () -> Unit,
    onSelectProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onDismissProgress: () -> Unit,
    onRefreshAll: () -> Unit,
    onOpenRuntimeDialog: () -> Unit,
    onRequestShizuku: () -> Unit,
    onOpenExplorer: (ExplorerFilter?) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCorpusMemory: () -> Unit,
    onOpenSettings: () -> Unit,
    onClearCaches: () -> Unit,
    onSimulateTrim: () -> Unit,
    onExportActiveZip: () -> Unit,
    onOpenDeviceExplorer: () -> Unit = onOpenDocumentClick,
    onOpenDownloads: () -> Unit = onOpenDocumentClick,
    onOpenDeviceCategory: (DeviceCategoryFilter) -> Unit = { onOpenDocumentClick() },
    onOpenInstalledApps: () -> Unit = onOpenDeviceExplorer,
    onOpenLibrarySection: (LibrarySection) -> Unit = { onOpenDeviceExplorer() },
    onOpenStorageAnalyzer: () -> Unit = onOpenDeviceExplorer,
    activeScanReport: MalwareScanReport? = null,
    updateState: UpdateCheckState = UpdateCheckState.Idle,
    onOpenMalwareAnalysis: () -> Unit = {},
    onOpenSandboxSecurity: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onDismissUpdateBanner: (String) -> Unit = {},
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit = {},
    onExportVerifiedApk: (String, GitHubReleaseInfo) -> Unit = { _, _ -> },
    onOpenPromptCompactor: () -> Unit = {},
    onOpenAiVoiceChat: () -> Unit = {},
    onOpenCodeConsole: () -> Unit = {},
    onOpenDevToolsInspector: () -> Unit = {},
    onOpenVmManager: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    val accent = LocalAccentColor.current
    val activeProject = remember(projects, activeProjectId) {
        projects.firstOrNull { it.projectId == activeProjectId } ?: projects.firstOrNull()
    }
    var selectedTab by remember { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    val heroBrush = if (dark) {
        Brush.verticalGradient(listOf(Color(accent.heroStartDark), Color(accent.heroEndDark)))
    } else {
        Brush.verticalGradient(listOf(Color(accent.heroStartLight), Color(accent.heroEndLight)))
    }

    val tabLabels = listOf("LOCAL", "INSPECT", "TOOLS")

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(bottom = 28.dp)
    ) {
        // Sky-cyan hero header + curved translucent wave cutout
        item(key = "cx_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(heroBrush)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = statusTop)
                ) {
                    // Top bar with refreshed ByteLab logo
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(start = 16.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ByteLabLogoMark(size = 32.dp, cornerRadius = 8.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.app_name),
                            color = Color.White,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onRefreshAll,
                            modifier = Modifier.testTag("home_refresh_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh status",
                                tint = Color.White
                            )
                        }
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.testTag("home_overflow_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = "More options",
                                    tint = Color.White
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Malware Analysis") },
                                    leadingIcon = { Icon(Icons.Rounded.VerifiedUser, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenMalwareAnalysis() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Security Sandbox") },
                                    leadingIcon = { Icon(Icons.Rounded.Shield, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenSandboxSecurity() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Prompt Compactor") },
                                    leadingIcon = { Icon(Icons.Rounded.Compress, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenPromptCompactor() }
                                )
                                DropdownMenuItem(
                                    text = { Text("AI Voice Chat") },
                                    leadingIcon = { Icon(Icons.Rounded.GraphicEq, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenAiVoiceChat() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Code Console") },
                                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenCodeConsole() }
                                )
                                DropdownMenuItem(
                                    text = { Text("DevTools Inspector") },
                                    leadingIcon = { Icon(Icons.Rounded.DeveloperMode, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenDevToolsInspector() }
                                )
                                DropdownMenuItem(
                                    text = { Text("VM Lab") },
                                    leadingIcon = { Icon(Icons.Rounded.Computer, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenVmManager() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Native Core & Runtime") },
                                    leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenRuntimeDialog() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Memory & Corpus") },
                                    leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenCorpusMemory() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Clear Caches") },
                                    leadingIcon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                                    onClick = { menuExpanded = false; onClearCaches() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenSettings() }
                                )
                            }
                        }
                    }

                    // Swipeable 3-page hero ring summary
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("memory_gauge_strip")
                    ) { page ->
                        when (page) {
                            0 -> HeroMemoryPage(
                                snapshot = memorySnapshot,
                                onCleanClick = onClearCaches
                            )
                            1 -> HeroWorkspacePage(
                                project = activeProject,
                                onOpenClick = onOpenDeviceExplorer
                            )
                            else -> HeroRuntimePage(
                                runtimeReport = runtimeReport,
                                shizukuStatus = shizukuStatus,
                                onCheckClick = onOpenRuntimeDialog
                            )
                        }
                    }

                    // 3 subtle pager dots (exact CX style)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp, bottom = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) { idx ->
                            val active = pagerState.currentPage == idx
                            Box(
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .padding(horizontal = 6.dp)
                                    .size(if (active) 8.dp else 7.dp)
                                    .clip(CircleShape)
                                    .background(if (active) Color.White else Color.White.copy(alpha = 0.45f))
                                    .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                            )
                        }
                    }

                    CxHeaderWave(surfaceColor = MaterialTheme.colorScheme.background)
                }
            }
        }

        // Uppercase 3-tab strip matching CX File Explorer with spring-sliding indicator bar
        item(key = "cx_tabs") {
            Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val tabWidth = maxWidth / tabLabels.size
                    val indicatorOffset by animateDpAsState(
                        targetValue = tabWidth * selectedTab,
                        animationSpec = spring(
                            dampingRatio = 0.72f,
                            stiffness = Spring.StiffnessMedium
                        ),
                        label = "tab_indicator_offset"
                    )
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            tabLabels.forEachIndexed { idx, label ->
                                val active = selectedTab == idx
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("home_tab_${label.lowercase()}")
                                        .bounceClick(pressedScale = 0.96f) { selectedTab = idx },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 0.6.sp,
                                        modifier = Modifier.padding(vertical = 14.dp)
                                    )
                                }
                            }
                        }
                        Box(
                            modifier = Modifier
                                .offset(x = indicatorOffset)
                                .width(tabWidth)
                                .height(3.dp)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }

        item(key = "update_banner") {
            Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                UpdateAvailableBanner(
                    state = updateState,
                    onDownloadAndVerify = onDownloadUpdate,
                    onCancelDownload = onCancelDownload,
                    onDismiss = onDismissUpdateBanner,
                    onOpenReleasePage = onOpenReleasePage,
                    onExportVerifiedApk = onExportVerifiedApk
                )
            }
        }

        // Active analysis or error status banner (only visible when active)
        item(key = "progress") {
            AnimatedVisibility(visible = progress !is AnalysisProgress.Idle) {
                Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    when (progress) {
                        is AnalysisProgress.Working -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = progress.stage,
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${(progress.fraction * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = progress.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LinearProgressIndicator(
                                        progress = { progress.fraction.coerceIn(0.05f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(3.dp)),
                                        color = MaterialTheme.colorScheme.primary,
                                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                                    )
                                }
                            }
                        }
                        is AnalysisProgress.Error -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.errorContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = progress.message,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.weight(1f)
                                    )
                                    OutlinedButton(onClick = onDismissProgress, modifier = Modifier.height(48.dp)) {
                                        Text("Dismiss")
                                    }
                                }
                            }
                        }
                        is AnalysisProgress.Completed -> {
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onDismissProgress() },
                                shape = RoundedCornerShape(10.dp),
                                color = ProvenanceEmerald.copy(alpha = 0.12f),
                                border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.4f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ProvenanceEmerald, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Ready: ${progress.projectName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ProvenanceEmerald,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                        AnalysisProgress.Idle -> Unit
                    }
                }
            }
        }

        // 3-column circular action grid with smooth AnimatedContent transitions across tabs
        item(key = "cx_grid") {
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState > initialState
                    val slideIn = slideInHorizontally(tween(220)) { width -> if (forward) width / 8 else -width / 8 }
                    val slideOut = slideOutHorizontally(tween(170)) { width -> if (forward) -width / 8 else width / 8 }
                    (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(220)) + slideIn) togetherWith
                        (fadeOut(tween(150)) + scaleOut(targetScale = 0.97f, animationSpec = tween(150)) + slideOut)
                },
                label = "workbench_tab_grid"
            ) { tab ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (tab) {
                    0 -> {
                        // LOCAL — CX File Explorer 3x3 circular action grid
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Files",
                                icon = Icons.Rounded.FolderOpen,
                                circleColor = CxTileOrange,
                                onClick = onOpenDeviceExplorer,
                                modifier = Modifier.weight(1f).testTag("open_device_files_button")
                            )
                            CxCircleActionTile(
                                label = "Downloads",
                                icon = Icons.Rounded.Download,
                                circleColor = CxTileSkyBlue,
                                onClick = onOpenDownloads,
                                modifier = Modifier.weight(1f).testTag("open_downloads_button")
                            )
                            CxCircleActionTile(
                                label = "System Pick",
                                icon = Icons.Rounded.Smartphone,
                                circleColor = CxTileCobalt,
                                onClick = onOpenDocumentClick,
                                modifier = Modifier.weight(1f).testTag("open_archive_button")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "DLL / EXE",
                                icon = Icons.Rounded.Code,
                                circleColor = CxTileIndigo,
                                onClick = { onOpenDeviceCategory(DeviceCategoryFilter.DOTNET_PE) },
                                modifier = Modifier.weight(1f).testTag("open_dotnet_category_button")
                            )
                            CxCircleActionTile(
                                label = "iOS IPA",
                                icon = Icons.Rounded.PhoneIphone,
                                circleColor = CxTilePurple,
                                onClick = { onOpenDeviceCategory(DeviceCategoryFilter.IOS_IPA) },
                                modifier = Modifier.weight(1f).testTag("open_ios_category_button")
                            )
                            CxCircleActionTile(
                                label = "Explorer",
                                icon = Icons.Rounded.Memory,
                                circleColor = CxTileCharcoal,
                                onClick = { onOpenExplorer(ExplorerFilter.ALL) },
                                modifier = Modifier.weight(1f).testTag("nav_explorer")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Search",
                                icon = Icons.Rounded.Search,
                                circleColor = CxTileTeal,
                                onClick = onOpenSearch,
                                modifier = Modifier.weight(1f).testTag("nav_search")
                            )
                            CxCircleActionTile(
                                label = "Self APK",
                                icon = Icons.Rounded.Shield,
                                circleColor = CxTileLime,
                                onClick = onInspectSelfClick,
                                modifier = Modifier.weight(1f).testTag("inspect_self_button")
                            )
                            CxCircleActionTile(
                                label = "Shizuku",
                                icon = Icons.Rounded.Usb,
                                circleColor = if (shizukuStatus == ShizukuAccessManager.Status.SERVICE_CONNECTED) CxTileTeal else CxTileSlate,
                                onClick = onRequestShizuku,
                                modifier = Modifier.weight(1f).testTag("shizuku_status_chip")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Apps",
                                icon = Icons.Rounded.Apps,
                                circleColor = CxTileAmber,
                                onClick = onOpenInstalledApps,
                                modifier = Modifier.weight(1f).testTag("open_installed_apps_button")
                            )
                            CxCircleActionTile(
                                label = "Images",
                                icon = Icons.Rounded.Image,
                                circleColor = CxTileTeal,
                                onClick = { onOpenLibrarySection(LibrarySection.IMAGES) },
                                modifier = Modifier.weight(1f).testTag("open_library_images_button")
                            )
                            CxCircleActionTile(
                                label = "Audio",
                                icon = Icons.Rounded.AudioFile,
                                circleColor = CxTileOrange,
                                onClick = { onOpenLibrarySection(LibrarySection.AUDIO) },
                                modifier = Modifier.weight(1f).testTag("open_library_audio_button")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Videos",
                                icon = Icons.Rounded.Videocam,
                                circleColor = CxTileCrimson,
                                onClick = { onOpenLibrarySection(LibrarySection.VIDEOS) },
                                modifier = Modifier.weight(1f).testTag("open_library_videos_button")
                            )
                            CxCircleActionTile(
                                label = "Docs",
                                icon = Icons.Rounded.Description,
                                circleColor = CxTileCobalt,
                                onClick = { onOpenLibrarySection(LibrarySection.DOCUMENTS) },
                                modifier = Modifier.weight(1f).testTag("open_library_docs_button")
                            )
                            CxCircleActionTile(
                                label = "Analyze",
                                icon = Icons.Rounded.PieChart,
                                circleColor = CxTilePurple,
                                onClick = onOpenStorageAnalyzer,
                                modifier = Modifier.weight(1f).testTag("open_storage_analyzer_button")
                            )
                        }
                    }
                    1 -> {
                        // INSPECT — mirrors CX LIBRARY grid
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Original",
                                icon = Icons.Rounded.Description,
                                circleColor = CxTilePurple,
                                onClick = { onOpenExplorer(ExplorerFilter.ORIGINAL) },
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Decompiled",
                                icon = Icons.Rounded.Code,
                                circleColor = CxTileTeal,
                                onClick = { onOpenExplorer(ExplorerFilter.DECOMPILED) },
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Metadata",
                                icon = Icons.Rounded.DataObject,
                                circleColor = CxTileCrimson,
                                onClick = { onOpenExplorer(ExplorerFilter.METADATA) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Native / Bin",
                                icon = Icons.Rounded.Memory,
                                circleColor = CxTileCobalt,
                                onClick = { onOpenExplorer(ExplorerFilter.NATIVE) },
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Assets",
                                icon = Icons.Rounded.Folder,
                                circleColor = CxTileSlate,
                                onClick = { onOpenExplorer(ExplorerFilter.ASSETS) },
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Corpus",
                                icon = Icons.Rounded.Rule,
                                circleColor = CxTileAmber,
                                onClick = onOpenCorpusMemory,
                                modifier = Modifier.weight(1f).testTag("nav_corpus")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Recent",
                                icon = Icons.Rounded.History,
                                circleColor = CxTileSkyBlue,
                                onClick = { onOpenLibrarySection(LibrarySection.RECENT) },
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Large Files",
                                icon = Icons.Rounded.PieChart,
                                circleColor = CxTileOrange,
                                onClick = { onOpenLibrarySection(LibrarySection.LARGE) },
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Analyze",
                                icon = Icons.Rounded.Speed,
                                circleColor = CxTileIndigo,
                                onClick = onOpenStorageAnalyzer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    else -> {
                        // TOOLS — Security, Sandbox, Runtime, Settings & Updates
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Malware Scan",
                                subtitle = activeScanReport?.overallRiskLevel?.label,
                                icon = Icons.Rounded.VerifiedUser,
                                circleColor = CxTileCrimson,
                                onClick = onOpenMalwareAnalysis,
                                modifier = Modifier.weight(1f).testTag("open_malware_tile")
                            )
                            CxCircleActionTile(
                                label = "Sandbox",
                                icon = Icons.Rounded.Shield,
                                circleColor = CxTileTeal,
                                onClick = onOpenSandboxSecurity,
                                modifier = Modifier.weight(1f).testTag("open_sandbox_tile")
                            )
                            CxCircleActionTile(
                                label = "Settings",
                                icon = Icons.Rounded.Settings,
                                circleColor = CxTileCobalt,
                                onClick = onOpenSettings,
                                modifier = Modifier.weight(1f).testTag("open_settings_tile")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Memory",
                                icon = Icons.Rounded.Speed,
                                circleColor = CxTileOrange,
                                onClick = onOpenCorpusMemory,
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Runtime",
                                icon = Icons.Rounded.Memory,
                                circleColor = CxTileIndigo,
                                onClick = onOpenRuntimeDialog,
                                modifier = Modifier.weight(1f).testTag("security_status_chip")
                            )
                            CxCircleActionTile(
                                label = "Updates",
                                icon = Icons.Rounded.Refresh,
                                circleColor = CxTilePurple,
                                onClick = onCheckUpdates,
                                modifier = Modifier.weight(1f).testTag("open_updates_tile")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Clean Cache",
                                icon = Icons.Rounded.CleaningServices,
                                circleColor = CxTileTeal,
                                onClick = onClearCaches,
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Test Trim",
                                icon = Icons.Rounded.Tune,
                                circleColor = CxTileAmber,
                                onClick = onSimulateTrim,
                                modifier = Modifier.weight(1f)
                            )
                            CxCircleActionTile(
                                label = "Export ZIP",
                                icon = Icons.Rounded.Archive,
                                circleColor = if (activeProject != null) CxTileSkyBlue else CxTileSlate,
                                onClick = {
                                    if (activeProject != null) onExportActiveZip()
                                    else onOpenDocumentClick()
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "Prompt AI",
                                icon = Icons.Rounded.Compress,
                                circleColor = CxTileIndigo,
                                onClick = onOpenPromptCompactor,
                                modifier = Modifier.weight(1f).testTag("open_prompt_compactor_tile")
                            )
                            CxCircleActionTile(
                                label = "Voice Chat",
                                icon = Icons.Rounded.GraphicEq,
                                circleColor = CxTileSkyBlue,
                                onClick = onOpenAiVoiceChat,
                                modifier = Modifier.weight(1f).testTag("open_voice_chat_tile")
                            )
                            CxCircleActionTile(
                                label = "Code Console",
                                icon = Icons.Rounded.Terminal,
                                circleColor = CxTileTeal,
                                onClick = onOpenCodeConsole,
                                modifier = Modifier.weight(1f).testTag("open_code_console_tile")
                            )
                        }
                        Row(modifier = Modifier.fillMaxWidth()) {
                            CxCircleActionTile(
                                label = "DevTools",
                                icon = Icons.Rounded.DeveloperMode,
                                circleColor = CxTilePurple,
                                onClick = onOpenDevToolsInspector,
                                modifier = Modifier.weight(1f).testTag("open_devtools_tile")
                            )
                            CxCircleActionTile(
                                label = "VM Lab",
                                icon = Icons.Rounded.Computer,
                                circleColor = CxTileSlate,
                                onClick = onOpenVmManager,
                                modifier = Modifier.weight(1f).testTag("open_vm_lab_tile")
                            )
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
            }
        }

        // Section divider + Recent Workspaces flat CX list (visible on LOCAL tab)
        if (selectedTab == 0) {
            item(key = "recent_header") {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.recent_projects_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${projects.size} saved",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (projects.isEmpty()) {
                item(key = "empty_projects") {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDeviceExplorer)
                            .padding(horizontal = 24.dp, vertical = 28.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.FolderOpen,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = stringResource(R.string.empty_projects_title),
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tap Files or Downloads above to open APK, AAB, DEX, C# .NET DLL/EXE, or iOS IPA files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                items(projects, key = { it.projectId }) { project ->
                    val isSelected = project.projectId == activeProjectId
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .testTag("project_card_${project.projectId}")
                            .bounceClick(pressedScale = 0.97f) { onSelectProject(project.projectId) }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 6.dp, top = 11.dp, bottom = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CxFolderIcon(glyph = Icons.Rounded.FolderOpen, iconSize = 44.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project.displayName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatBytes(project.fileSizeBytes, fileSizeUnit)} • ${project.dexCount} DEX • ${project.primaryFramework}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${project.classCount} cls • Orig ${project.originalCount} • Dec ${project.decompiledCount} • Meta ${project.metadataCount}",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontSize = 11.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = Color.Transparent,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                            ) {
                                Text(
                                    text = "${(project.overallConfidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                )
                            }
                            IconButton(
                                onClick = { onDeleteProject(project.projectId) },
                                modifier = Modifier.testTag("delete_project_${project.projectId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_delete_project),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(start = 72.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroMemoryPage(
    snapshot: MemorySnapshot,
    onCleanClick: () -> Unit
) {
    val totalMb = snapshot.systemTotalMb.coerceAtLeast(1L)
    val usedMb = (totalMb - snapshot.systemAvailableMb).coerceIn(0L, totalMb)
    val pct = ((usedMb * 100L) / totalMb).toInt()
    val fraction = usedMb.toFloat() / totalMb.toFloat()

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CxStorageRing(
            fraction = fraction,
            centerHeadline = "$pct%",
            centerTitle = "Device RAM",
            centerSubtitle = "$usedMb / $totalMb MB"
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeroStatLine("JVM Heap", "${snapshot.jvmUsedMb} MB")
            HeroStatLine("Process PSS", "${snapshot.totalPssMb} MB")
            HeroStatLine("LRU Cache", "${snapshot.cacheUsedKb} KB")
            Spacer(modifier = Modifier.height(2.dp))
            HeroActionButton(text = "CLEAN", onClick = onCleanClick)
        }
    }
}

@Composable
private fun HeroWorkspacePage(
    project: ProjectEntity?,
    onOpenClick: () -> Unit
) {
    val pct = project?.let { (it.overallConfidence * 100).toInt() } ?: 0
    val fraction = project?.overallConfidence ?: 0f

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CxStorageRing(
            fraction = fraction,
            centerHeadline = if (project != null) "$pct%" else "—",
            centerTitle = "Workspace",
            centerSubtitle = project?.displayName?.take(14) ?: "No APK loaded"
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeroStatLine("Original", project?.originalCount?.toString() ?: "0")
            HeroStatLine("Decompiled", project?.decompiledCount?.toString() ?: "0")
            HeroStatLine("Metadata", project?.metadataCount?.toString() ?: "0")
            Spacer(modifier = Modifier.height(2.dp))
            HeroActionButton(text = "BROWSE FILES", onClick = onOpenClick)
        }
    }
}

@Composable
private fun HeroRuntimePage(
    runtimeReport: RuntimeStatusReport,
    shizukuStatus: ShizukuAccessManager.Status,
    onCheckClick: () -> Unit
) {
    val fraction = if (runtimeReport.nativeCoreLoaded) 1.0f else 0.65f
    val headline = if (runtimeReport.nativeCoreLoaded) "RUST" else "JVM"
    val primaryAbi = runtimeReport.supportedAbis.firstOrNull() ?: "universal"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CxStorageRing(
            fraction = fraction,
            centerHeadline = headline,
            centerTitle = "Runtime",
            centerSubtitle = if (runtimeReport.nativeCoreLoaded) "Rust active" else "Kotlin path"
        )
        Spacer(modifier = Modifier.width(18.dp))
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HeroStatLine("Build", if (runtimeReport.isDebugBuild) "Debug" else "Release")
            HeroStatLine("ABI", primaryAbi)
            HeroStatLine(
                "Shizuku",
                if (shizukuStatus == ShizukuAccessManager.Status.SERVICE_CONNECTED) "Ready" else "SAF"
            )
            Spacer(modifier = Modifier.height(2.dp))
            HeroActionButton(text = "INSPECT", onClick = onCheckClick)
        }
    }
}

@Composable
private fun HeroStatLine(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
        Text(
            text = value,
            color = Color.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun HeroActionButton(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(RoundedCornerShape(4.dp))
            .bounceClick(pressedScale = 0.92f, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .height(38.dp),
            shape = RoundedCornerShape(4.dp),
            color = Color.Transparent,
            border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.9f))
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = text,
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp
                )
            }
        }
    }
}
