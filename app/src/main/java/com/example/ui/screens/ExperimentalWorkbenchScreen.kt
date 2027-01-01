package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.AccountTree
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.CompareArrows
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Computer
import androidx.compose.material.icons.rounded.DeveloperMode
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.ViewCompact
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.R
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.MemorySnapshot
import com.example.core.integration.ShizukuAccessManager
import com.example.core.security.MalwareScanReport
import com.example.core.security.ThreatSeverity
import com.example.core.nativecore.FastCppBridge
import com.example.core.nativecore.ZigBridge
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.data.ProjectEntity
import com.example.ui.components.ByteLabLogoMark
import com.example.ui.components.PolyglotBenchmarkCard
import com.example.ui.components.DrawnSnowflakeIcon
import com.example.ui.components.FestiveCandyCaneProgressBar
import com.example.ui.components.FestiveRiskBadge
import com.example.ui.components.HolidayLightsGarland
import com.example.ui.components.SnowCapOverlay
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.theme.AlertRose
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.CxTileEmerald
import com.example.ui.theme.CxTileIndigo
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileSkyBlue
import com.example.ui.theme.CxTileSlate
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.LocalAccentColor
import com.example.ui.theme.LocalChristmasConfig
import com.example.ui.theme.LocalCompactDensity
import com.example.ui.theme.LocalGlassmorphismEnabled
import com.example.ui.theme.LocalHapticEnabled
import com.example.ui.theme.LocalHeroGradientColors
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.viewmodel.ExplorerFilter

private val LightCanvasBase = Color(0xFFF4F7FB)
private val DarkSubtleBorder = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.08f))
private val LightSubtleBorder = BorderStroke(0.6.dp, Color(0xFFE6ECF4))
private val HeroOutlineBorder = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.72f))
private val HeroCircleColor1 = Color.White.copy(alpha = 0.08f)
private val HeroCircleColor2 = Color.White.copy(alpha = 0.06f)
private val HeroCircleColor3 = Color.White.copy(alpha = 0.05f)
private val RingTrackColor = Color.White.copy(alpha = 0.25f)
private val WhiteAlpha12 = Color.White.copy(alpha = 0.12f)
private val WhiteAlpha18 = Color.White.copy(alpha = 0.18f)
private val WhiteAlpha85 = Color.White.copy(alpha = 0.85f)
private val WhiteAlpha88 = Color.White.copy(alpha = 0.88f)
private val RiskPillBg = Color.Black.copy(alpha = 0.25f)
private val LightDockBg = Color.White.copy(alpha = 0.97f)
private val CompletedBannerBg = ProvenanceEmerald.copy(alpha = 0.14f)

private val PillShape = RoundedCornerShape(50)
private val SearchCapsuleShape = RoundedCornerShape(25.dp)
private val HeroCardShape = RoundedCornerShape(26.dp)
private val FeatureCardShape = RoundedCornerShape(22.dp)
private val ToolCardShape = RoundedCornerShape(22.dp)
private val IconSquircleShape = RoundedCornerShape(16.dp)
private val ProjectCardShape = RoundedCornerShape(20.dp)
private val ProjectIconShape = RoundedCornerShape(14.dp)
private val BannerShape = RoundedCornerShape(20.dp)
private val EmptyIconShape = RoundedCornerShape(18.dp)
private val ButtonShape = RoundedCornerShape(16.dp)
private val ProgressShape = RoundedCornerShape(3.dp)
private val DockShape = RoundedCornerShape(33.dp)
private val DockItemShape = RoundedCornerShape(26.dp)

@Composable
fun ExperimentalWorkbenchScreen(
    projects: List<ProjectEntity>,
    activeProjectId: String?,
    memorySnapshot: MemorySnapshot,
    progress: AnalysisProgress,
    runtimeReport: RuntimeStatusReport,
    shizukuStatus: ShizukuAccessManager.Status,
    activeScanReport: MalwareScanReport?,
    updateState: UpdateCheckState,
    fileSizeUnit: String,
    onOpenDocumentClick: () -> Unit,
    onInspectSelfClick: () -> Unit,
    onSelectProject: (String) -> Unit,
    onDeleteProject: (String) -> Unit,
    onDismissProgress: () -> Unit,
    onRefreshAll: () -> Unit,
    onOpenRuntimeDialog: () -> Unit,
    onOpenExplorer: (ExplorerFilter?) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenCorpusMemory: () -> Unit,
    onOpenSettings: () -> Unit,
    onClearCaches: () -> Unit,
    onOpenDeviceExplorer: () -> Unit,
    onOpenDeviceCategory: (DeviceCategoryFilter) -> Unit,
    onOpenInstalledApps: () -> Unit,
    onOpenStorageAnalyzer: () -> Unit,
    onOpenMalwareAnalysis: () -> Unit,
    onOpenSandboxSecurity: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissUpdateBanner: (String) -> Unit,
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit,
    onExportVerifiedApk: (String, GitHubReleaseInfo) -> Unit,
    onOpenPromptCompactor: () -> Unit = {},
    onOpenAiVoiceChat: () -> Unit = {},
    onOpenCodeConsole: () -> Unit = {},
    onOpenDevToolsInspector: () -> Unit = {},
    onOpenVmManager: () -> Unit = {},
    pinnedProjectIds: Set<String> = emptySet(),
    recentFiles: List<String> = emptyList(),
    onTogglePinProject: (String) -> Unit = {},
    onOpenCommandPalette: () -> Unit = {},
    onOpenDiffViewer: () -> Unit = {},
    onOpenCallGraph: () -> Unit = {},
    onOpenGameAssets: () -> Unit = {},
    onOpenBatchQueue: () -> Unit = {},
    onOpenProjectTools: (Int) -> Unit = {},
    onOpenThemeStudio: () -> Unit = {},
    onOpenRecentFile: (String) -> Unit = {},
    onToggleCompactDensity: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    val accent = LocalAccentColor.current
    val christmas = LocalChristmasConfig.current
    val compact = LocalCompactDensity.current
    val glassEnabled = LocalGlassmorphismEnabled.current
    val hapticsEnabled = LocalHapticEnabled.current
    val haptic = LocalHapticFeedback.current
    val heroOverride = LocalHeroGradientColors.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val activeProject = remember(projects, activeProjectId) {
        projects.firstOrNull { it.projectId == activeProjectId } ?: projects.firstOrNull()
    }
    var peekProject by remember { mutableStateOf<ProjectEntity?>(null) }

    fun tickHaptic(strong: Boolean = false) {
        if (hapticsEnabled) {
            haptic.performHapticFeedback(
                if (strong) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
            )
        }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val backgroundColor = MaterialTheme.colorScheme.background
    val surfaceContainerColor = MaterialTheme.colorScheme.surfaceContainer
    val surfaceContainerHighColor = MaterialTheme.colorScheme.surfaceContainerHigh

    // Soft airy tinted canvas in light mode so pure white cards float cleanly without heavy borders
    val canvasColor = remember(dark, backgroundColor, primaryColor) {
        if (dark) {
            backgroundColor
        } else {
            lerp(LightCanvasBase, primaryColor, 0.025f)
        }
    }

    val cardColor = if (dark) surfaceContainerColor else Color.White

    val heroGradient = remember(dark, accent, heroOverride) {
        Brush.linearGradient(
            colors = if (heroOverride != null) {
                listOf(heroOverride.first, heroOverride.second)
            } else if (dark) {
                listOf(Color(accent.heroStartDark), Color(accent.heroEndDark))
            } else {
                listOf(Color(accent.heroStartLight), Color(accent.heroEndLight))
            }
        )
    }

    val subtleBorder = if (dark) DarkSubtleBorder else LightSubtleBorder
    val glassBorder = remember(dark) {
        BorderStroke(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (dark) 0.28f else 0.72f),
                    Color.White.copy(alpha = if (dark) 0.06f else 0.22f)
                )
            )
        )
    }
    val versionPillColor = remember(dark, primaryColor) {
        primaryColor.copy(alpha = if (dark) 0.22f else 0.12f)
    }
    val searchBadgeColor = remember(primaryColor) { primaryColor.copy(alpha = 0.12f) }
    val dockColor = remember(dark, surfaceContainerHighColor) {
        if (dark) surfaceContainerHighColor.copy(alpha = 0.96f) else LightDockBg
    }
    val progressBorder = remember(primaryColor) {
        BorderStroke(1.dp, primaryColor.copy(alpha = 0.35f))
    }
    val selectedBorder = remember(primaryColor) {
        BorderStroke(1.2.dp, primaryColor.copy(alpha = 0.65f))
    }
    val selectedCardBg = remember(dark, primaryColor, cardColor) {
        if (!dark) lerp(Color.White, primaryColor, 0.06f) else cardColor
    }
    val heroButtonContentColor = remember(accent) { Color(accent.primaryLight) }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasColor)
            .testTag("experimental_workbench_root")
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .testTag("experimental_workbench_list"),
            contentPadding = PaddingValues(
                start = if (compact) 14.dp else 18.dp,
                end = if (compact) 14.dp else 18.dp,
                top = statusTop + if (compact) 8.dp else 14.dp,
                bottom = (if (compact) 98.dp else 112.dp) + navBottom
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp)
        ) {
            // Clean airy top bar with soft circular action buttons
            item(key = "exp_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ByteLabLogoMark(size = 44.dp, cornerRadius = 14.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                fontSize = 21.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1
                            )
                            Surface(
                                shape = PillShape,
                                color = versionPillColor
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    if (christmas.active) {
                                        DrawnSnowflakeIcon(
                                            tint = MaterialTheme.colorScheme.primary,
                                            size = 11.dp
                                        )
                                    }
                                    Text(
                                        text = "v${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = buildString {
                                val engines = buildList {
                                    if (runtimeReport.nativeCoreLoaded) add("Rust")
                                    if (FastCppBridge.isAvailable) add("C++20")
                                    if (ZigBridge.isAvailable) add("Zig")
                                }
                                if (engines.isNotEmpty()) {
                                    append(engines.joinToString(" + "))
                                    append(" Core • Static Sandbox")
                                } else {
                                    append("JVM Engine • Static Sandbox")
                                }
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HeaderCircleAction(
                        icon = Icons.Rounded.Bolt,
                        contentDescription = "Command palette",
                        surfaceColor = cardColor,
                        iconTint = MaterialTheme.colorScheme.primary,
                        border = subtleBorder,
                        onClick = {
                            tickHaptic()
                            onOpenCommandPalette()
                        },
                        modifier = Modifier.testTag("exp_command_palette_button")
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    HeaderCircleAction(
                        icon = Icons.Rounded.Memory,
                        contentDescription = "Runtime info",
                        surfaceColor = cardColor,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        border = subtleBorder,
                        onClick = {
                            tickHaptic()
                            onOpenRuntimeDialog()
                        }
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    HeaderCircleAction(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Refresh status",
                        surfaceColor = cardColor,
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        border = subtleBorder,
                        onClick = {
                            tickHaptic()
                            onRefreshAll()
                        }
                    )
                }
            }

            // Soft floating search capsule (with optional toggleable frosted glassmorphism #15)
            item(key = "exp_search_pill") {
                val searchHeight = if (compact) 44.dp else 50.dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(searchHeight)
                        .clip(SearchCapsuleShape)
                        .bounceClick(pressedScale = 0.98f) {
                            tickHaptic()
                            onOpenSearch()
                        }
                        .testTag("exp_search_pill")
                ) {
                    if (glassEnabled) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .clip(SearchCapsuleShape)
                                .blur(12.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            cardColor.copy(alpha = if (dark) 0.52f else 0.72f),
                                            cardColor.copy(alpha = if (dark) 0.36f else 0.54f)
                                        )
                                    )
                                )
                                .border(glassBorder, SearchCapsuleShape)
                        )
                    } else {
                        Surface(
                            modifier = Modifier.matchParentSize(),
                            shape = SearchCapsuleShape,
                            color = cardColor,
                            shadowElevation = if (dark) 0.dp else 3.dp,
                            border = subtleBorder
                        ) {}
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = if (compact) 12.dp else 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(if (compact) 26.dp else 30.dp)
                                .clip(CircleShape)
                                .background(searchBadgeColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Text(
                            text = "Search classes, symbols, or files…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Surface(
                            shape = PillShape,
                            color = searchBadgeColor,
                            modifier = Modifier
                                .clip(PillShape)
                                .clickable {
                                    tickHaptic()
                                    onOpenCommandPalette()
                                }
                        ) {
                            Text(
                                text = "Palette",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }

            // #4 Pinned & Recent Bar
            val pinnedProjects = projects.filter { it.projectId in pinnedProjectIds }
            if (pinnedProjects.isNotEmpty() || recentFiles.isNotEmpty()) {
                item(key = "exp_pinned_recent_bar") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        pinnedProjects.forEach { pinned ->
                            Surface(
                                shape = PillShape,
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.13f),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
                                modifier = Modifier
                                    .clip(PillShape)
                                    .clickable { onSelectProject(pinned.projectId) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.PushPin, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
                                    Text(pinned.displayName, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                }
                            }
                        }
                        recentFiles.take(4).forEach { recentLabel ->
                            Surface(
                                shape = PillShape,
                                color = cardColor,
                                border = subtleBorder,
                                modifier = Modifier
                                    .clip(PillShape)
                                    .clickable { onOpenRecentFile(recentLabel) }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(13.dp))
                                    Text(recentLabel.substringBefore(" ("), style = MaterialTheme.typography.labelSmall, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Update Banner (non-blocking) — only add list item when visible so no empty gap pushes hero card down
            val hasVisibleUpdateBanner = when (val st = updateState) {
                is UpdateCheckState.UpdateAvailable -> st.isNewerThanDismissed
                is UpdateCheckState.Downloading,
                is UpdateCheckState.Verifying,
                is UpdateCheckState.VerifiedReady,
                is UpdateCheckState.VerificationRejected -> true
                else -> false
            }
            if (hasVisibleUpdateBanner) {
                item(key = "exp_update_banner") {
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

            // Hero Status Card with translucent geometric decor, spacious donut ring, and zero-clipping pill buttons
            item(key = "exp_hero_card") {
                val totalMb = memorySnapshot.systemTotalMb.coerceAtLeast(1L)
                val usedMb = (totalMb - memorySnapshot.systemAvailableMb).coerceIn(0L, totalMb)
                val pct = ((usedMb * 100L) / totalMb).toInt()
                val frac = usedMb.toFloat() / totalMb.toFloat()

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_gauge_strip"),
                    shape = HeroCardShape,
                    color = Color.Transparent,
                    shadowElevation = if (dark) 4.dp else 10.dp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(heroGradient)
                    ) {
                        // Subtle decorative translucent circles (inspired by reference cards)
                        Spacer(
                            modifier = Modifier
                                .matchParentSize()
                                .drawWithCache {
                                    val minDim = size.minDimension
                                    val r1 = minDim * 0.62f
                                    val c1 = Offset(size.width * 0.96f, size.height * 0.10f)
                                    val r2 = minDim * 0.42f
                                    val c2 = Offset(size.width * 0.06f, size.height * 0.98f)
                                    val r3 = minDim * 0.20f
                                    val c3 = Offset(size.width * 0.72f, size.height * 0.85f)
                                    onDrawBehind {
                                        drawCircle(color = HeroCircleColor1, radius = r1, center = c1)
                                        drawCircle(color = HeroCircleColor2, radius = r2, center = c2)
                                        drawCircle(color = HeroCircleColor3, radius = r3, center = c3)
                                    }
                                }
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(if (compact) 14.dp else 18.dp),
                            verticalArrangement = Arrangement.spacedBy(if (compact) 11.dp else 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ModernUsageRing(
                                    fraction = frac,
                                    percentText = "$pct%",
                                    captionText = "RAM",
                                    ringSize = if (compact) 80.dp else 96.dp,
                                    strokeWidth = if (compact) 7.dp else 8.dp
                                )
                                Spacer(modifier = Modifier.width(if (compact) 12.dp else 16.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)
                                ) {
                                    Text(
                                        text = activeProject?.displayName ?: "Workbench Ready",
                                        fontSize = if (compact) 16.sp else 18.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (activeProject != null) {
                                            "${activeProject.primaryFramework} • ${activeProject.classCount} classes"
                                        } else {
                                            "Import APK, IPA, .NET or ZIP safely"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WhiteAlpha88,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Spacer(modifier = Modifier.height(2.dp))
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Surface(
                                            shape = PillShape,
                                            color = WhiteAlpha18
                                        ) {
                                            Text(
                                                text = "${memorySnapshot.jvmUsedMb} MB JVM",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        if (activeProject != null) {
                                            Surface(
                                                shape = PillShape,
                                                color = WhiteAlpha18,
                                                modifier = Modifier
                                                    .clip(PillShape)
                                                    .clickable {
                                                        tickHaptic()
                                                        peekProject = activeProject
                                                    }
                                                    .testTag("hero_peek_project")
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Visibility, contentDescription = "Peek active project", tint = Color.White, modifier = Modifier.size(12.dp))
                                                    Text("Peek", style = MaterialTheme.typography.labelSmall, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                                }
                                            }
                                        }
                                        if (activeScanReport != null) {
                                            val riskAccent = when (activeScanReport.overallRiskLevel) {
                                                ThreatSeverity.CRITICAL, ThreatSeverity.HIGH -> AlertRose
                                                ThreatSeverity.MEDIUM -> SignalAmber
                                                else -> ProvenanceEmerald
                                            }
                                            val riskLabel = "${activeScanReport.overallRiskLevel.label} (${activeScanReport.confirmedMaliciousCount})"
                                            if (christmas.active) {
                                                FestiveRiskBadge(
                                                    label = riskLabel,
                                                    accentColor = riskAccent,
                                                    onClick = {
                                                        tickHaptic()
                                                        onOpenMalwareAnalysis()
                                                    }
                                                )
                                            } else {
                                                Surface(
                                                    shape = PillShape,
                                                    color = RiskPillBg,
                                                    modifier = Modifier
                                                        .clip(PillShape)
                                                        .clickable {
                                                            tickHaptic()
                                                            onOpenMalwareAnalysis()
                                                        }
                                                ) {
                                                    Text(
                                                        text = riskLabel,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = Color.White,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        softWrap = false,
                                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onOpenDocumentClick,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = heroButtonContentColor
                                    ),
                                    shape = ButtonShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("open_archive_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.UploadFile,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Import File",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                                OutlinedButton(
                                    onClick = onOpenMalwareAnalysis,
                                    border = HeroOutlineBorder,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = WhiteAlpha12,
                                        contentColor = Color.White
                                    ),
                                    shape = ButtonShape,
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("exp_malware_hero_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.BugReport,
                                        contentDescription = null,
                                        modifier = Modifier.size(17.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "Threat Scan",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (christmas.active && christmas.lightsEnabled) {
                            HolidayLightsGarland(
                                enabled = true,
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                        if (christmas.active && christmas.snowEnabled) {
                            SnowCapOverlay(
                                height = 20.dp,
                                modifier = Modifier.align(Alignment.TopCenter)
                            )
                        }
                    }
                }
            }

            // Progress banner when active
            item(key = "exp_progress") {
                AnimatedVisibility(visible = progress !is AnalysisProgress.Idle) {
                    when (progress) {
                        is AnalysisProgress.Working -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = BannerShape,
                                color = cardColor,
                                shadowElevation = if (dark) 0.dp else 2.dp,
                                border = progressBorder
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(
                                            text = progress.stage,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                        Text(
                                            text = "${(progress.fraction * 100).toInt()}%",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }
                                    Text(
                                        text = progress.detail,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (christmas.active) {
                                        FestiveCandyCaneProgressBar(
                                            progress = progress.fraction.coerceIn(0.04f, 1f),
                                            height = 8.dp
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            progress = { progress.fraction.coerceIn(0.04f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(ProgressShape)
                                        )
                                    }
                                }
                            }
                        }
                        is AnalysisProgress.Error -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = BannerShape,
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                    .clip(BannerShape)
                                    .clickable(onClick = onDismissProgress),
                                shape = BannerShape,
                                color = CompletedBannerBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ProvenanceEmerald)
                                    Text(
                                        text = "Ready: ${progress.projectName}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = ProvenanceEmerald,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                        AnalysisProgress.Idle -> Unit
                    }
                }
            }

            // Soft Pastel Featured Pair (inspired by File.Co & storage card mockups)
            item(key = "exp_featured_pair") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
                ) {
                    PastelFeatureCard(
                        title = "Malware Scan",
                        subtitle = activeScanReport?.let { "${it.findings.size} findings • ${it.overallRiskLevel.label}" }
                            ?: "Taint & flow engine",
                        icon = Icons.Rounded.Security,
                        tint = MaterialTheme.colorScheme.primary,
                        dark = dark,
                        compact = compact,
                        onClick = {
                            tickHaptic()
                            onOpenMalwareAnalysis()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exp_malware_card")
                    )
                    PastelFeatureCard(
                        title = "Sandbox",
                        subtitle = "Isolated & audited",
                        icon = Icons.Rounded.Shield,
                        tint = ProvenanceEmerald,
                        dark = dark,
                        compact = compact,
                        onClick = {
                            tickHaptic()
                            onOpenSandboxSecurity()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exp_sandbox_card")
                    )
                }
            }

            // Polyglot Native Benchmark Card (side-by-side Rust, C++20 NEON, Zig & Kotlin JVM)
            item(key = "exp_polyglot_benchmark") {
                PolyglotBenchmarkCard(
                    cardColor = cardColor,
                    border = subtleBorder,
                    dark = dark,
                    compact = compact
                )
            }

            // Categorized & Filterable Workbench & Tools Grid (Material 3 tonal sections, zero label truncation)
            item(key = "exp_squircle_grid") {
                val gridGap = if (compact) 8.dp else 11.dp
                var selectedToolCategory by remember { mutableStateOf(WorkbenchToolCategory.ALL) }
                val allTools = remember(
                    onOpenDeviceExplorer,
                    onOpenInstalledApps,
                    onOpenExplorer,
                    onOpenDeviceCategory,
                    onOpenStorageAnalyzer,
                    onOpenDiffViewer,
                    onOpenCallGraph,
                    onOpenGameAssets,
                    onOpenBatchQueue,
                    onOpenProjectTools,
                    onInspectSelfClick,
                    onClearCaches,
                    onCheckUpdates,
                    onOpenPromptCompactor,
                    onOpenAiVoiceChat,
                    onOpenCodeConsole,
                    onOpenDevToolsInspector,
                    onOpenVmManager,
                    onOpenThemeStudio
                ) {
                    listOf(
                        WorkbenchToolSpec("Files", Icons.Rounded.FolderOpen, CxTileOrange, WorkbenchToolCategory.INSPECT, "open_device_files_button", onOpenDeviceExplorer),
                        WorkbenchToolSpec("Apps", Icons.Rounded.Apps, CxTileAmber, WorkbenchToolCategory.INSPECT, "open_installed_apps_button", onOpenInstalledApps),
                        WorkbenchToolSpec("Explorer", Icons.Rounded.Memory, primaryColor, WorkbenchToolCategory.INSPECT, "nav_explorer") { onOpenExplorer(ExplorerFilter.ALL) },
                        WorkbenchToolSpec("DLL / EXE", Icons.Rounded.Code, CxTileCobalt, WorkbenchToolCategory.INSPECT, null) { onOpenDeviceCategory(DeviceCategoryFilter.DOTNET_PE) },
                        WorkbenchToolSpec("iOS IPA", Icons.Rounded.PhoneIphone, CxTilePurple, WorkbenchToolCategory.INSPECT, null) { onOpenDeviceCategory(DeviceCategoryFilter.IOS_IPA) },
                        WorkbenchToolSpec("Diff / APK", Icons.Rounded.CompareArrows, CxTileIndigo, WorkbenchToolCategory.INSPECT, "exp_diff_tile", onOpenDiffViewer),
                        WorkbenchToolSpec("Call Graph", Icons.Rounded.AccountTree, CxTileSkyBlue, WorkbenchToolCategory.INSPECT, "exp_call_graph_tile", onOpenCallGraph),
                        WorkbenchToolSpec("Game Assets", Icons.Rounded.SportsEsports, CxTileEmerald, WorkbenchToolCategory.INSPECT, "exp_game_assets_tile", onOpenGameAssets),
                        WorkbenchToolSpec("Batch Queue", Icons.Rounded.Layers, CxTileAmber, WorkbenchToolCategory.INSPECT, "exp_batch_queue_tile", onOpenBatchQueue),

                        WorkbenchToolSpec("Tools/Keys", Icons.Rounded.VpnKey, CxTileCrimson, WorkbenchToolCategory.SECURITY, "exp_project_tools_tile") { onOpenProjectTools(0) },
                        WorkbenchToolSpec("APK Signer", Icons.Rounded.Build, CxTileTeal, WorkbenchToolCategory.SECURITY, "exp_apk_signer_tile") { onOpenProjectTools(3) },
                        WorkbenchToolSpec("Self APK", Icons.Rounded.VerifiedUser, CxTileEmerald, WorkbenchToolCategory.SECURITY, "inspect_self_button", onInspectSelfClick),
                        WorkbenchToolSpec("Storage", Icons.Rounded.PieChart, CxTileTeal, WorkbenchToolCategory.SECURITY, null, onOpenStorageAnalyzer),
                        WorkbenchToolSpec("Prompt AI", Icons.Rounded.Compress, CxTileIndigo, WorkbenchToolCategory.SECURITY, "exp_prompt_compactor_tile", onOpenPromptCompactor),
                        WorkbenchToolSpec("Voice Chat", Icons.Rounded.GraphicEq, CxTileSkyBlue, WorkbenchToolCategory.SECURITY, "exp_voice_chat_tile", onOpenAiVoiceChat),

                        WorkbenchToolSpec("Console", Icons.Rounded.Terminal, CxTileTeal, WorkbenchToolCategory.SYSTEM, "exp_code_console_tile", onOpenCodeConsole),
                        WorkbenchToolSpec("DevTools", Icons.Rounded.DeveloperMode, CxTilePurple, WorkbenchToolCategory.SYSTEM, "exp_devtools_tile", onOpenDevToolsInspector),
                        WorkbenchToolSpec("VM Lab", Icons.Rounded.Computer, CxTileSlate, WorkbenchToolCategory.SYSTEM, "exp_vm_lab_tile", onOpenVmManager),
                        WorkbenchToolSpec("Themes", Icons.Rounded.Palette, CxTileOrange, WorkbenchToolCategory.SYSTEM, "exp_theme_studio_tile", onOpenThemeStudio),
                        WorkbenchToolSpec("Cache", Icons.Rounded.CleaningServices, CxTileCrimson, WorkbenchToolCategory.SYSTEM, null, onClearCaches),
                        WorkbenchToolSpec("Updates", Icons.Rounded.SystemUpdate, primaryColor, WorkbenchToolCategory.SYSTEM, "exp_check_updates_tile", onCheckUpdates)
                    )
                }
                val visibleTools = remember(allTools, selectedToolCategory) {
                    if (selectedToolCategory == WorkbenchToolCategory.ALL) allTools
                    else allTools.filter { it.category == selectedToolCategory }
                }

                Column(verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = "Workbench & Tools",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Text(
                                text = "${visibleTools.size} of ${allTools.size} utilities ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onToggleCompactDensity != null) {
                                Surface(
                                    shape = PillShape,
                                    color = if (compact) MaterialTheme.colorScheme.primaryContainer else cardColor,
                                    border = subtleBorder,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clip(PillShape)
                                        .clickable {
                                            tickHaptic()
                                            onToggleCompactDensity()
                                        }
                                        .testTag("exp_density_toggle")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (compact) Icons.Rounded.ViewCompact else Icons.Rounded.ViewAgenda,
                                            contentDescription = "Toggle layout density",
                                            tint = if (compact) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Text(
                                            text = if (compact) "Compact" else "Spacious",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (compact) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        WorkbenchToolCategory.entries.forEach { category ->
                            val selected = selectedToolCategory == category
                            FilterChip(
                                selected = selected,
                                onClick = {
                                    tickHaptic()
                                    selectedToolCategory = category
                                },
                                label = {
                                    Text(
                                        text = category.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("workbench_cat_${category.name.lowercase()}")
                            )
                        }
                    }

                    val sections = if (selectedToolCategory == WorkbenchToolCategory.ALL) {
                        listOf(
                            WorkbenchToolCategory.INSPECT,
                            WorkbenchToolCategory.SECURITY,
                            WorkbenchToolCategory.SYSTEM
                        )
                    } else {
                        listOf(selectedToolCategory)
                    }

                    sections.forEach { section ->
                        val sectionTools = allTools.filter { it.category == section }
                        Surface(
                            shape = FeatureCardShape,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = subtleBorder,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(if (compact) 10.dp else 12.dp),
                                verticalArrangement = Arrangement.spacedBy(gridGap)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = section.sectionTitle,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${sectionTools.size} tools",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                sectionTools.chunked(3).forEach { rowTools ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(gridGap)
                                    ) {
                                        rowTools.forEach { tool ->
                                            val tileMod = Modifier.weight(1f).let { base ->
                                                if (tool.testTag != null) base.testTag(tool.testTag) else base
                                            }
                                            SquircleToolCard(
                                                label = tool.label,
                                                icon = tool.icon,
                                                tint = tool.tint,
                                                cardColor = cardColor,
                                                dark = dark,
                                                border = subtleBorder,
                                                onClick = tool.onClick,
                                                modifier = tileMod,
                                                compact = compact
                                            )
                                        }
                                        repeat((3 - rowTools.size).coerceAtLeast(0)) {
                                            Spacer(modifier = Modifier.weight(1f))
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Recent Workspaces Header
            item(key = "exp_recent_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.recent_projects_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${projects.size} saved",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (projects.isEmpty()) {
                item(key = "exp_empty_projects") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(FeatureCardShape)
                            .bounceClick { onOpenDeviceExplorer() },
                        shape = FeatureCardShape,
                        color = cardColor,
                        shadowElevation = if (dark) 0.dp else 2.dp,
                        border = subtleBorder
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 28.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(EmptyIconShape)
                                    .background(searchBadgeColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text(
                                text = stringResource(R.string.empty_projects_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = "Import an APK, AAB, .NET DLL/EXE, iOS IPA, or archive to begin.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(projects, key = { _, project -> project.projectId }) { index, project ->
                    val isSelected = project.projectId == activeProjectId
                    val rowTint = when (index % 3) {
                        0 -> primaryColor
                        1 -> CxTileEmerald
                        else -> CxTileAmber
                    }
                    val rowTintBg = remember(rowTint, dark) {
                        rowTint.copy(alpha = if (dark) 0.22f else 0.13f)
                    }
                    val rowPillBg = remember(rowTint, dark) {
                        rowTint.copy(alpha = if (dark) 0.22f else 0.12f)
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .testTag("project_card_${project.projectId}")
                            .clip(ProjectCardShape)
                            .bounceClick(pressedScale = 0.98f) { onSelectProject(project.projectId) },
                        shape = ProjectCardShape,
                        color = if (isSelected) selectedCardBg else cardColor,
                        shadowElevation = if (dark) 0.dp else 2.dp,
                        border = if (isSelected) selectedBorder else subtleBorder
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 8.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (compact) 40.dp else 46.dp)
                                    .clip(ProjectIconShape)
                                    .background(rowTintBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = rowTint)
                            }
                            Spacer(modifier = Modifier.width(if (compact) 10.dp else 12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project.displayName,
                                    style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${formatBytes(project.fileSizeBytes, fileSizeUnit)} • ${project.primaryFramework} • ${project.classCount} cls",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                shape = PillShape,
                                color = rowPillBg
                            ) {
                                Text(
                                    text = "${(project.overallConfidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = rowTint,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                )
                            }
                            IconButton(
                                onClick = {
                                    tickHaptic()
                                    peekProject = project
                                },
                                modifier = Modifier.testTag("peek_project_${project.projectId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Visibility,
                                    contentDescription = "Quick preview workspace",
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                            val isPinned = project.projectId in pinnedProjectIds
                            IconButton(
                                onClick = {
                                    tickHaptic(strong = true)
                                    onTogglePinProject(project.projectId)
                                },
                                modifier = Modifier.testTag("pin_project_${project.projectId}")
                            ) {
                                Icon(
                                    imageVector = if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = if (isPinned) "Unpin workspace" else "Pin workspace",
                                    tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = {
                                    tickHaptic(strong = true)
                                    onDeleteProject(project.projectId)
                                },
                                modifier = Modifier.testTag("delete_project_${project.projectId}")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = stringResource(R.string.action_delete_project),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // Floating Bottom Capsule Dock + Circular Action FAB (with optional toggleable frosted glassmorphism #15)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = if (compact) 8.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (compact) 58.dp else 66.dp)
            ) {
                if (glassEnabled) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(DockShape)
                            .blur(14.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        dockColor.copy(alpha = if (dark) 0.56f else 0.72f),
                                        dockColor.copy(alpha = if (dark) 0.38f else 0.52f)
                                    )
                                )
                            )
                            .border(glassBorder, DockShape)
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = DockShape,
                        color = dockColor,
                        border = subtleBorder,
                        shadowElevation = if (dark) 6.dp else 12.dp
                    ) {}
                }
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DockNavItem(
                        activeIcon = Icons.Rounded.Home,
                        inactiveIcon = Icons.Rounded.Home,
                        label = "Home",
                        active = true,
                        onClick = { tickHaptic() },
                        modifier = Modifier.weight(1f)
                    )
                    DockNavItem(
                        activeIcon = Icons.Rounded.Shield,
                        inactiveIcon = Icons.Outlined.Shield,
                        label = "Security",
                        active = false,
                        onClick = {
                            tickHaptic()
                            onOpenMalwareAnalysis()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    DockNavItem(
                        activeIcon = Icons.Rounded.FolderOpen,
                        inactiveIcon = Icons.Outlined.FolderOpen,
                        label = "Files",
                        active = false,
                        onClick = {
                            tickHaptic()
                            onOpenDeviceExplorer()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    DockNavItem(
                        activeIcon = Icons.Outlined.Settings,
                        inactiveIcon = Icons.Outlined.Settings,
                        label = "Settings",
                        active = false,
                        onClick = {
                            tickHaptic()
                            onOpenSettings()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_settings_tile")
                    )
                }
                if (christmas.active && christmas.snowEnabled) {
                    SnowCapOverlay(
                        height = 15.dp,
                        cornerLift = 14.dp,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }

            Box(modifier = Modifier.size(if (compact) 54.dp else 60.dp)) {
                FloatingActionButton(
                    onClick = {
                        tickHaptic(strong = true)
                        onOpenDocumentClick()
                    },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = Color.White,
                    shape = CircleShape,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 8.dp,
                        pressedElevation = 3.dp
                    ),
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("exp_fab_import")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Add,
                        contentDescription = "Import file for analysis",
                        modifier = Modifier.size(28.dp)
                    )
                }
                if (christmas.active && christmas.snowEnabled) {
                    SnowCapOverlay(
                        height = 15.dp,
                        circleMode = true,
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }

        // #5 Quick Preview Modal Bottom Sheet
        val currentPeek = peekProject
        if (currentPeek != null) {
            QuickPreviewProjectBottomSheet(
                project = currentPeek,
                scanReport = activeScanReport?.takeIf { it.projectId == currentPeek.projectId },
                fileSizeUnit = fileSizeUnit,
                christmasActive = christmas.active,
                onDismiss = { peekProject = null },
                onOpenExplorer = {
                    tickHaptic()
                    peekProject = null
                    onSelectProject(currentPeek.projectId)
                },
                onOpenMalwareScan = {
                    tickHaptic()
                    peekProject = null
                    onOpenMalwareAnalysis()
                },
                onOpenCallGraph = {
                    tickHaptic()
                    peekProject = null
                    onOpenCallGraph()
                },
                onOpenDependencies = {
                    tickHaptic()
                    peekProject = null
                    onOpenProjectTools(1)
                }
            )
        }
    }
}

@Composable
private fun HeaderCircleAction(
    icon: ImageVector,
    contentDescription: String,
    surfaceColor: Color,
    iconTint: Color,
    border: BorderStroke,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    IconButton(onClick = onClick, modifier = modifier) {
        Surface(
            modifier = Modifier.size(38.dp),
            shape = CircleShape,
            color = surfaceColor,
            shadowElevation = 2.dp,
            border = border
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = contentDescription,
                    tint = iconTint,
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

@Composable
private fun ModernUsageRing(
    fraction: Float,
    percentText: String,
    captionText: String,
    ringSize: Dp,
    strokeWidth: Dp
) {
    val clamped = fraction.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = spring(dampingRatio = 0.78f, stiffness = Spring.StiffnessLow),
        label = "modern_ring_progress"
    )
    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val strokePx = strokeWidth.toPx()
                    val inset = strokePx / 2f + 2f
                    val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
                    val topLeft = Offset(inset, inset)
                    val strokeStyle = Stroke(width = strokePx, cap = StrokeCap.Round)
                    onDrawBehind {
                        drawArc(
                            color = RingTrackColor,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = strokeStyle
                        )
                        drawArc(
                            color = Color.White,
                            startAngle = -90f,
                            sweepAngle = animated * 360f,
                            useCenter = false,
                            topLeft = topLeft,
                            size = arcSize,
                            style = strokeStyle
                        )
                    }
                }
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = percentText,
                color = Color.White,
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                softWrap = false
            )
            Text(
                text = captionText,
                color = WhiteAlpha85,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun PastelFeatureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val bg = remember(dark, tint) {
        if (dark) {
            tint.copy(alpha = 0.14f)
        } else {
            lerp(Color.White, tint, 0.08f)
        }
    }
    val iconBg = remember(dark, tint) {
        if (dark) tint.copy(alpha = 0.24f) else Color.White
    }
    Surface(
        modifier = modifier
            .clip(FeatureCardShape)
            .bounceClick(pressedScale = 0.96f, onClick = onClick),
        shape = FeatureCardShape,
        color = bg,
        shadowElevation = if (dark) 0.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.padding(if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 7.dp else 10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 38.dp else 44.dp)
                    .clip(ProjectIconShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(if (compact) 20.dp else 23.dp))
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun SquircleToolCard(
    label: String,
    icon: ImageVector,
    tint: Color,
    cardColor: Color,
    dark: Boolean,
    border: BorderStroke,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val iconBg = remember(tint, dark) {
        tint.copy(alpha = if (dark) 0.22f else 0.13f)
    }
    val hapticsEnabled = LocalHapticEnabled.current
    val haptic = LocalHapticFeedback.current
    Surface(
        modifier = modifier
            .clip(ToolCardShape)
            .bounceClick(pressedScale = 0.94f) {
                if (hapticsEnabled) haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        shape = ToolCardShape,
        color = cardColor,
        shadowElevation = if (dark) 0.dp else 2.dp,
        border = border
    ) {
        Column(
            modifier = Modifier.padding(vertical = if (compact) 10.dp else 15.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(if (compact) 40.dp else 48.dp)
                    .clip(IconSquircleShape)
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(if (compact) 21.dp else 24.dp))
            }
            Text(
                text = label,
                fontSize = if (compact) 11.sp else 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DockNavItem(
    activeIcon: ImageVector,
    inactiveIcon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val fg = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant
    val activeBg = remember(active, accent) {
        if (active) accent.copy(alpha = 0.12f) else Color.Transparent
    }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 5.dp, horizontal = 2.dp)
            .clip(DockItemShape)
            .background(activeBg)
            .clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = if (active) activeIcon else inactiveIcon,
            contentDescription = label,
            tint = fg,
            modifier = Modifier.size(21.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = fg,
            maxLines = 1,
            softWrap = false
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun QuickPreviewProjectBottomSheet(
    project: ProjectEntity,
    scanReport: MalwareScanReport?,
    fileSizeUnit: String,
    christmasActive: Boolean,
    onDismiss: () -> Unit,
    onOpenExplorer: () -> Unit,
    onOpenMalwareScan: () -> Unit,
    onOpenCallGraph: () -> Unit,
    onOpenDependencies: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("quick_preview_bottom_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = project.displayName,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append(project.primaryLanguage)
                            append(" • ")
                            append(project.primaryFramework)
                            if (project.packageName.isNotBlank()) {
                                append(" • ")
                                append(project.packageName)
                            }
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close preview")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PeekStatChip(label = "Size", value = formatBytes(project.fileSizeBytes, fileSizeUnit))
                PeekStatChip(label = "Classes", value = "${project.classCount}")
                PeekStatChip(label = "Entries", value = "${project.entryCount}")
                if (project.nativeLibCount > 0) {
                    PeekStatChip(label = "Native Libs", value = "${project.nativeLibCount}")
                }
                if (project.kotlinClassCount > 0) {
                    PeekStatChip(label = "Kotlin", value = "${project.kotlinClassCount}")
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Reconstruction Confidence",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "${(project.overallConfidence * 100).toInt()}%",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                if (christmasActive) {
                    FestiveCandyCaneProgressBar(progress = project.overallConfidence.coerceIn(0.05f, 1f), height = 8.dp)
                } else {
                    LinearProgressIndicator(
                        progress = { project.overallConfidence.coerceIn(0.05f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(ProgressShape)
                    )
                }
            }

            if (scanReport != null) {
                val riskAccent = when (scanReport.overallRiskLevel) {
                    ThreatSeverity.CRITICAL, ThreatSeverity.HIGH -> AlertRose
                    ThreatSeverity.MEDIUM -> SignalAmber
                    else -> ProvenanceEmerald
                }
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = riskAccent.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, riskAccent.copy(alpha = 0.35f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Security Scan: ${scanReport.overallRiskLevel.label}",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = riskAccent
                            )
                            Text(
                                text = "${scanReport.findings.size} finding(s) • ${scanReport.confirmedMaliciousCount} confirmed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        if (christmasActive) {
                            FestiveRiskBadge(
                                label = scanReport.overallRiskLevel.label,
                                accentColor = riskAccent
                            )
                        }
                    }
                }
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onOpenExplorer,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("peek_open_explorer_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Open Explorer", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenMalwareScan,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Threat Scan", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onOpenCallGraph,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Call Graph", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onOpenDependencies,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Dependencies", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun PeekStatChip(label: String, value: String) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

private enum class WorkbenchToolCategory(
    val label: String,
    val sectionTitle: String
) {
    ALL("All", "All Utilities"),
    INSPECT("Inspect", "Inspect & Reconstruct"),
    SECURITY("Security", "Security, Keys & AI"),
    SYSTEM("System", "System & Studio")
}

private data class WorkbenchToolSpec(
    val label: String,
    val icon: ImageVector,
    val tint: Color,
    val category: WorkbenchToolCategory,
    val testTag: String?,
    val onClick: () -> Unit
)
