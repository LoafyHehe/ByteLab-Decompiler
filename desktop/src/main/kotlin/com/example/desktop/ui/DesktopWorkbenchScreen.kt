package com.example.desktop.ui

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DataObject
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Rule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UploadFile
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import kotlinx.coroutines.launch

/**
 * Desktop mirror of Android's CX-inspired Classic WorkbenchScreen:
 * Accent hero header + 3-page storage/workspace/runtime ring pager + wave cutout,
 * LOCAL / INSPECT / TOOLS animated tab strip, 3-column circular colored action grid,
 * GitHub updater banner, Drag & Drop banner, and flat recent workspaces list.
 */
@Composable
fun DesktopWorkbenchScreen(
    recentProjects: List<RecentDesktopProject>,
    activeBundle: SourceReconstructionEngine.AnalysisBundle?,
    memorySnapshot: MemorySnapshot,
    progress: AnalysisProgress,
    nativeCoreAvailable: Boolean,
    darkTheme: Boolean,
    updateState: UpdateCheckState = UpdateCheckState.Idle,
    fileSizeUnit: String = "AUTO",
    onToggleTheme: () -> Unit,
    onOpenFileDialog: () -> Unit,
    onOpenDeviceExplorer: (DesktopDeviceCategory?) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDecompiler: (ExplorerFilter) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMalwareAnalysis: () -> Unit = {},
    onOpenSandboxSecurity: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onSwitchToExperimentalUi: () -> Unit = {},
    onCheckUpdates: () -> Unit = {},
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit = {},
    onCancelDownload: () -> Unit = {},
    onDismissUpdateBanner: (String) -> Unit = {},
    onOpenVerifiedFolder: (String) -> Unit = {},
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit = {},
    onSelectRecentProject: (RecentDesktopProject) -> Unit,
    onDeleteRecentProject: (RecentDesktopProject) -> Unit,
    onExportActiveZip: () -> Unit,
    onClearCaches: () -> Unit,
    onSimulateTrim: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onOpenRuntimeModal: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onDismissProgress: () -> Unit,
    onOpenPromptCompactor: () -> Unit = {},
    onOpenCodeConsole: () -> Unit = {},
    onOpenDevToolsInspector: () -> Unit = {},
    onOpenVmManager: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var changelogRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    val pagerState = rememberPagerState(pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val accent = LocalAccentColor.current

    changelogRelease?.let { rel ->
        DesktopReleaseChangelogDialog(
            release = rel,
            onDismiss = { changelogRelease = null },
            onDownload = onDownloadUpdate,
            onOpenReleasePage = onOpenReleasePage
        )
    }

    val heroBrush = if (darkTheme) {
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
        item(key = "cx_hero") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(heroBrush)
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    // Header top bar inside accent hero
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .padding(start = 18.dp, end = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ByteLabLogoMark(size = 28.dp)
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "ByteLab",
                            color = Color.White,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White.copy(alpha = 0.22f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.40f)),
                            modifier = Modifier.padding(end = 6.dp).clickable { onSwitchToExperimentalUi() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color.White, modifier = Modifier.size(13.dp))
                                Text(
                                    text = "New UI",
                                    color = Color.White,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = Color.White.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.30f)),
                            modifier = Modifier.padding(end = 4.dp).clickable { onOpenRuntimeModal() }
                        ) {
                            Text(
                                text = if (nativeCoreAvailable) "Rust Core: ON" else "JVM Mode",
                                color = Color.White,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(
                                imageVector = Icons.Rounded.Settings,
                                contentDescription = "Settings",
                                tint = Color.White
                            )
                        }
                        IconButton(onClick = onToggleTheme) {
                            Icon(
                                imageVector = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                contentDescription = "Toggle theme",
                                tint = Color.White
                            )
                        }
                        Box {
                            IconButton(onClick = { menuExpanded = true }) {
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
                                    text = { Text("Malware Analysis & Threat DB") },
                                    leadingIcon = { Icon(Icons.Rounded.Security, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenMalwareAnalysis() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Isolated Security Sandbox") },
                                    leadingIcon = { Icon(Icons.Rounded.Shield, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenSandboxSecurity() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Prompt Compactor") },
                                    leadingIcon = { Icon(Icons.Rounded.Compress, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenPromptCompactor() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Code Execution Console") },
                                    leadingIcon = { Icon(Icons.Rounded.Terminal, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenCodeConsole() }
                                )
                                DropdownMenuItem(
                                    text = { Text("DevTools & CDP Inspector") },
                                    leadingIcon = { Icon(Icons.Rounded.DeveloperMode, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenDevToolsInspector() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Virtual Machine Lab") },
                                    leadingIcon = { Icon(Icons.Rounded.Computer, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenVmManager() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Settings") },
                                    leadingIcon = { Icon(Icons.Rounded.Settings, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenSettings() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Switch to New Interface (Experimental)") },
                                    leadingIcon = { Icon(Icons.Rounded.AutoAwesome, contentDescription = null) },
                                    onClick = { menuExpanded = false; onSwitchToExperimentalUi() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Check for GitHub Updates") },
                                    leadingIcon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null) },
                                    onClick = { menuExpanded = false; onCheckUpdates() }
                                )
                                HorizontalDivider()
                                DropdownMenuItem(
                                    text = { Text("Runtime & Memory Diagnostics") },
                                    leadingIcon = { Icon(Icons.Rounded.Memory, contentDescription = null) },
                                    onClick = { menuExpanded = false; onOpenRuntimeModal() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Refresh Telemetry") },
                                    leadingIcon = { Icon(Icons.Rounded.Refresh, contentDescription = null) },
                                    onClick = { menuExpanded = false; onRefreshTelemetry() }
                                )
                                DropdownMenuItem(
                                    text = { Text("Clear LRU Caches") },
                                    leadingIcon = { Icon(Icons.Rounded.CleaningServices, contentDescription = null) },
                                    onClick = { menuExpanded = false; onClearCaches() }
                                )
                                DropdownMenuItem(
                                    text = { Text(if (darkTheme) "Switch to Light Theme" else "Switch to Dark Theme") },
                                    leadingIcon = { Icon(if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode, contentDescription = null) },
                                    onClick = { menuExpanded = false; onToggleTheme() }
                                )
                            }
                        }
                    }

                    // 3-page hero ring summary
                    HorizontalPager(
                        state = pagerState,
                        modifier = Modifier.fillMaxWidth()
                    ) { page ->
                        when (page) {
                            0 -> DesktopHeroMemoryPage(memorySnapshot, onClearCaches)
                            1 -> DesktopHeroWorkspacePage(activeBundle) { onOpenDecompiler(ExplorerFilter.ALL) }
                            else -> DesktopHeroRuntimePage(nativeCoreAvailable, onOpenRuntimeModal)
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 8.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(3) { idx ->
                            val active = pagerState.currentPage == idx
                            Box(
                                modifier = Modifier
                                    .padding(horizontal = 6.dp)
                                    .size(if (active) 9.dp else 7.dp)
                                    .clip(CircleShape)
                                    .background(if (active) CxIndigo else Color.White.copy(alpha = 0.55f))
                                    .clickable { scope.launch { pagerState.animateScrollToPage(idx) } }
                            )
                        }
                    }

                    CxHeaderWave(surfaceColor = MaterialTheme.colorScheme.background)
                }
            }
        }

        // Animated 3-tab strip
        item(key = "cx_tabs") {
            Column(modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background)) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    BoxWithConstraints(modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
                        val tabWidth = maxWidth / tabLabels.size
                        val indicatorOffset by animateDpAsState(
                            targetValue = tabWidth * selectedTab,
                            animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium),
                            label = "tab_indicator_offset"
                        )
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(modifier = Modifier.fillMaxWidth()) {
                                tabLabels.forEachIndexed { idx, label ->
                                    val active = selectedTab == idx
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .bounceClick(pressedScale = 0.96f) { selectedTab = idx },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.6.sp,
                                            modifier = Modifier.padding(vertical = 13.dp)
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
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
            }
        }

        // Progress / Error Banner
        item(key = "progress") {
            AnimatedVisibility(visible = progress !is AnalysisProgress.Idle) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
                        when (progress) {
                            is AnalysisProgress.Working -> {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    border = BorderStroke(1.dp, CxSkyTop.copy(alpha = 0.45f))
                                ) {
                                    Column(modifier = Modifier.padding(14.dp)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    text = "${progress.stage} (${(progress.fraction * 100).toInt()}%)",
                                                    style = MaterialTheme.typography.titleSmall,
                                                    color = if (darkTheme) CxSkyBottom else CxSkyDark,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Text(
                                                    text = progress.detail,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                            OutlinedButton(onClick = onCancelAnalysis) {
                                                Text("Cancel")
                                            }
                                        }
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
                                        OutlinedButton(onClick = onDismissProgress) {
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
                                            text = "Analyzed ${progress.projectName} — Click Decompiler to explore",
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
        }

        // 3-column circular CX action grid
        item(key = "cx_grid") {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = selectedTab,
                    transitionSpec = {
                        val forward = targetState > initialState
                        val slideIn = slideInHorizontally(tween(220)) { width -> if (forward) width / 8 else -width / 8 }
                        val slideOut = slideOutHorizontally(tween(170)) { width -> if (forward) -width / 8 else width / 8 }
                        (fadeIn(tween(220)) + scaleIn(initialScale = 0.96f, animationSpec = tween(220)) + slideIn) togetherWith
                            (fadeOut(tween(150)) + scaleOut(targetScale = 0.97f, animationSpec = tween(150)) + slideOut)
                    },
                    label = "desktop_workbench_grid",
                    modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth()
                ) { tab ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        when (tab) {
                            0 -> {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Files",
                                        icon = Icons.Rounded.FolderOpen,
                                        circleColor = CxTileOrange,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.ALL) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Downloads",
                                        icon = Icons.Rounded.Download,
                                        circleColor = CxTileSkyBlue,
                                        onClick = onOpenDownloads,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Open File",
                                        icon = Icons.Rounded.UploadFile,
                                        circleColor = CxTileCobalt,
                                        onClick = onOpenFileDialog,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "DLL / EXE",
                                        subtitle = "C++ Deobf",
                                        icon = Icons.Rounded.Code,
                                        circleColor = CxTileIndigo,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.DOTNET_PE) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "iOS IPA",
                                        icon = Icons.Rounded.PhoneIphone,
                                        circleColor = CxTilePurple,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.IOS_IPA) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Decompiler",
                                        icon = Icons.Rounded.Memory,
                                        circleColor = CxTileCharcoal,
                                        onClick = { onOpenDecompiler(ExplorerFilter.ALL) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Search",
                                        icon = Icons.Rounded.Search,
                                        circleColor = CxTileTeal,
                                        onClick = onOpenSearch,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "APK / DEX",
                                        icon = Icons.Rounded.Terminal,
                                        circleColor = CxTileLime,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.APK_DEX) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Images",
                                        icon = Icons.Rounded.Image,
                                        circleColor = CxTileEmerald,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.IMAGES) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Audio",
                                        icon = Icons.Rounded.AudioFile,
                                        circleColor = CxTileAmber,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.MEDIA) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Videos",
                                        icon = Icons.Rounded.Videocam,
                                        circleColor = CxTileCrimson,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.MEDIA) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Docs",
                                        icon = Icons.Rounded.Description,
                                        circleColor = CxTileSlate,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.DOCUMENTS) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            1 -> {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Original",
                                        icon = Icons.Rounded.Description,
                                        circleColor = CxTilePurple,
                                        onClick = { onOpenDecompiler(ExplorerFilter.ORIGINAL) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Decompiled",
                                        icon = Icons.Rounded.Code,
                                        circleColor = CxTileTeal,
                                        onClick = { onOpenDecompiler(ExplorerFilter.DECOMPILED) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Metadata",
                                        icon = Icons.Rounded.DataObject,
                                        circleColor = CxTileCrimson,
                                        onClick = { onOpenDecompiler(ExplorerFilter.METADATA) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Native / PE",
                                        icon = Icons.Rounded.Memory,
                                        circleColor = CxTileCobalt,
                                        onClick = { onOpenDecompiler(ExplorerFilter.NATIVE) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Assets",
                                        icon = Icons.Rounded.Folder,
                                        circleColor = CxTileSlate,
                                        onClick = { onOpenDecompiler(ExplorerFilter.ASSETS) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Images",
                                        icon = Icons.Rounded.Image,
                                        circleColor = CxTileAmber,
                                        onClick = { onOpenDecompiler(ExplorerFilter.IMAGES) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                            else -> {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Malware Scan",
                                        icon = Icons.Rounded.BugReport,
                                        circleColor = CxTileCrimson,
                                        onClick = onOpenMalwareAnalysis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Sandbox",
                                        icon = Icons.Rounded.Shield,
                                        circleColor = CxTileEmerald,
                                        onClick = onOpenSandboxSecurity,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Settings",
                                        icon = Icons.Rounded.Settings,
                                        circleColor = CxTileIndigo,
                                        onClick = onOpenSettings,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Runtime Info",
                                        icon = Icons.Rounded.Speed,
                                        circleColor = CxTileOrange,
                                        onClick = onOpenRuntimeModal,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Clean Cache",
                                        icon = Icons.Rounded.CleaningServices,
                                        circleColor = CxTileTeal,
                                        onClick = onClearCaches,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Check Updates",
                                        icon = Icons.Rounded.SystemUpdate,
                                        circleColor = CxTileCobalt,
                                        onClick = onCheckUpdates,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Export ZIP",
                                        icon = Icons.Rounded.Archive,
                                        circleColor = if (activeBundle != null) CxTileSkyBlue else CxTileSlate,
                                        onClick = {
                                            if (activeBundle != null) onExportActiveZip() else onOpenFileDialog()
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Archives",
                                        icon = Icons.Rounded.Rule,
                                        circleColor = CxTileAmber,
                                        onClick = { onOpenDeviceExplorer(DesktopDeviceCategory.ARCHIVES) },
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = if (darkTheme) "Light Theme" else "Dark Theme",
                                        icon = if (darkTheme) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                                        circleColor = CxTilePurple,
                                        onClick = onToggleTheme,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "Prompt AI",
                                        icon = Icons.Rounded.Compress,
                                        circleColor = CxTileIndigo,
                                        onClick = onOpenPromptCompactor,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "Code Console",
                                        icon = Icons.Rounded.Terminal,
                                        circleColor = CxTileTeal,
                                        onClick = onOpenCodeConsole,
                                        modifier = Modifier.weight(1f)
                                    )
                                    CxCircleActionTile(
                                        label = "DevTools",
                                        icon = Icons.Rounded.DeveloperMode,
                                        circleColor = CxTilePurple,
                                        onClick = onOpenDevToolsInspector,
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    CxCircleActionTile(
                                        label = "VM Lab",
                                        icon = Icons.Rounded.Computer,
                                        circleColor = CxTileSlate,
                                        onClick = onOpenVmManager,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.weight(1f))
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }
        }

        item(key = "update_banner") {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                    DesktopUpdateBanner(
                        state = updateState,
                        onOpenChangelog = { changelogRelease = it },
                        onDownload = onDownloadUpdate,
                        onCancelDownload = onCancelDownload,
                        onDismissBanner = onDismissUpdateBanner,
                        onOpenVerifiedFolder = onOpenVerifiedFolder,
                        onOpenReleasePage = onOpenReleasePage
                    )
                }
            }
        }

        // Drag & drop banner
        item(key = "drop_hint") {
            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 780.dp)
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 6.dp)
                        .clickable { onOpenFileDialog() },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.UploadFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Drag & Drop Any Binary, DLL, EXE, APK, IPA, or Folder Anywhere",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Includes C/C++ Multi-Obfuscator Deobfuscator (OLLVM CFF/BCF/MBA, xorstr, PEB API hash, VMProtect/Themida telemetry)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        // Recent workspaces list
        if (selectedTab == 0) {
            item(key = "recent_header") {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(modifier = Modifier.widthIn(max = 780.dp).fillMaxWidth()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Recent Workspaces",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${recentProjects.size} saved",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            if (recentProjects.isEmpty()) {
                item(key = "empty_projects") {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 780.dp)
                                .fillMaxWidth()
                                .clickable { onOpenFileDialog() }
                                .padding(horizontal = 24.dp, vertical = 26.dp),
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
                                text = "No analyzed binaries yet",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Click Files, Downloads, or Open File above to inspect .dll, .exe, .apk, .dex, .ipa, .jar, or .zip files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(recentProjects, key = { it.projectId }) { project ->
                    val isSelected = project.projectId == activeBundle?.projectId
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Column(
                            modifier = Modifier
                                .widthIn(max = 780.dp)
                                .fillMaxWidth()
                                .bounceClick(pressedScale = 0.98f) { onSelectRecentProject(project) }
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
                                        text = "${formatBytes(project.fileSizeBytes, fileSizeUnit)} • ${project.primaryLanguage} • ${project.primaryFramework}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                                IconButton(onClick = { onDeleteRecentProject(project) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.DeleteOutline,
                                        contentDescription = "Remove from recents",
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
}

@Composable
private fun DesktopHeroMemoryPage(
    snapshot: MemorySnapshot,
    onCleanClick: () -> Unit
) {
    val pct = ((snapshot.jvmUsedMb.toFloat() / snapshot.jvmMaxMb.coerceAtLeast(1L).toFloat()) * 100f)
        .toInt().coerceIn(0, 100)
    val frac = (snapshot.jvmUsedMb.toFloat() / snapshot.jvmMaxMb.coerceAtLeast(1L).toFloat()).coerceIn(0.04f, 1f)

    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CxStorageRing(
                fraction = frac,
                centerHeadline = "$pct%",
                centerTitle = "Heap RAM",
                centerSubtitle = "${snapshot.jvmUsedMb}/${snapshot.jvmMaxMb} MB"
            )
            Spacer(modifier = Modifier.width(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Bounded Memory",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${snapshot.tier.label} • ${snapshot.maxConcurrency} worker",
                    color = Color.White.copy(alpha = 0.90f),
                    style = MaterialTheme.typography.bodySmall
                )
                Text(
                    text = "LRU Cache ${snapshot.cacheUsedKb}/${snapshot.cacheLimitKb} KB",
                    color = Color.White.copy(alpha = 0.86f),
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    modifier = Modifier.clickable { onCleanClick() }
                ) {
                    Text(
                        text = "Clean Cache",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopHeroWorkspacePage(
    bundle: SourceReconstructionEngine.AnalysisBundle?,
    onOpenClick: () -> Unit
) {
    val pct = ((bundle?.confidence?.overallScore ?: 0f) * 100f).toInt().coerceIn(0, 100)
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CxStorageRing(
                fraction = if (bundle == null) 0.12f else bundle.confidence.overallScore.coerceIn(0.08f, 1f),
                centerHeadline = if (bundle == null) "0" else "$pct%",
                centerTitle = bundle?.displayName?.take(12) ?: "No Project",
                centerSubtitle = if (bundle == null) "Open a file" else "${bundle.nodes.size} tree nodes"
            )
            Spacer(modifier = Modifier.width(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = bundle?.displayName ?: "Decompiler Ready",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (bundle == null) "APK, DLL/EXE, IPA, JAR, PYC, LUA, SWF" else "${bundle.primaryLanguage} • ${bundle.primaryFramework}",
                    color = Color.White.copy(alpha = 0.90f),
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    modifier = Modifier.clickable { onOpenClick() }
                ) {
                    Text(
                        text = if (bundle == null) "Open Decompiler" else "Inspect Workspace",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun DesktopHeroRuntimePage(
    nativeCoreAvailable: Boolean,
    onCheckClick: () -> Unit
) {
    val activeEngines = if (nativeCoreAvailable) 6 else 5
    Box(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
        Row(
            modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CxStorageRing(
                fraction = activeEngines / 6f,
                centerHeadline = "$activeEngines/6",
                centerTitle = "Decompilers",
                centerSubtitle = if (nativeCoreAvailable) "Rust JNI Active" else "Pure Kotlin Engine"
            )
            Spacer(modifier = Modifier.width(24.dp))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Engine Telemetry",
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "JADX • CFR • Smali • C++ Deobf • .NET • Mach-O",
                    color = Color.White.copy(alpha = 0.90f),
                    style = MaterialTheme.typography.bodySmall
                )
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.22f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.45f)),
                    modifier = Modifier.clickable { onCheckClick() }
                ) {
                    Text(
                        text = "View Diagnostics",
                        color = Color.White,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}
