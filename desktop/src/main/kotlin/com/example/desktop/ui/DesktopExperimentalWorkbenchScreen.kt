package com.example.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.material.icons.rounded.Archive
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
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.security.MalwareScanReport
import com.example.core.security.ThreatSeverity
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState

private val HeroRingTrackColor = Color.White.copy(alpha = 0.25f)
private val LightCanvasBase = Color(0xFFF4F7FB)
private val LightSubtleBorder = BorderStroke(0.6.dp, Color(0xFFE6ECF4))
private val DarkSubtleBorder = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.08f))
private val HeroDecorLarge = Color.White.copy(alpha = 0.08f)
private val HeroDecorMid = Color.White.copy(alpha = 0.06f)
private val HeroDecorSmall = Color.White.copy(alpha = 0.05f)
private val HeroButtonStroke = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.72f))
private val HeroBadgeBg = Color.White.copy(alpha = 0.18f)
private val PillShape = RoundedCornerShape(50)
private val HeroCardShape = RoundedCornerShape(26.dp)
private val SearchCapsuleShape = RoundedCornerShape(25.dp)
private val FeatureCardShape = RoundedCornerShape(22.dp)
private val ToolCardShape = RoundedCornerShape(22.dp)
private val ProjectCardShape = RoundedCornerShape(20.dp)
private val DockCapsuleShape = RoundedCornerShape(33.dp)

@Composable
fun DesktopExperimentalWorkbenchScreen(
    recentProjects: List<RecentDesktopProject>,
    activeBundle: SourceReconstructionEngine.AnalysisBundle?,
    memorySnapshot: MemorySnapshot,
    progress: AnalysisProgress,
    nativeCoreAvailable: Boolean,
    activeScanReport: MalwareScanReport?,
    updateState: UpdateCheckState,
    fileSizeUnit: String,
    pinnedProjectIds: Set<String> = emptySet(),
    recentFiles: List<String> = emptyList(),
    onOpenFileDialog: () -> Unit,
    onOpenDeviceExplorer: (DesktopDeviceCategory?) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDecompiler: (ExplorerFilter) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMalwareAnalysis: () -> Unit,
    onOpenSandboxSecurity: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCommandPalette: () -> Unit = {},
    onTogglePinProject: (String) -> Unit = {},
    onSelectRecentProject: (RecentDesktopProject) -> Unit,
    onDeleteRecentProject: (RecentDesktopProject) -> Unit,
    onClearCaches: () -> Unit,
    onRefreshTelemetry: () -> Unit,
    onOpenRuntimeModal: () -> Unit,
    onCancelAnalysis: () -> Unit,
    onDismissProgress: () -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit,
    onCancelDownload: () -> Unit,
    onDismissUpdateBanner: (String) -> Unit,
    onOpenVerifiedFolder: (String) -> Unit,
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit,
    onOpenPromptCompactor: () -> Unit = {},
    onOpenCodeConsole: () -> Unit = {},
    onOpenDevToolsInspector: () -> Unit = {},
    onOpenVmManager: () -> Unit = {},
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
    val christmas = LocalDesktopChristmasConfig.current
    val compact = LocalDesktopCompactDensity.current
    val glassEnabled = LocalDesktopGlassmorphismEnabled.current
    val heroOverride = LocalDesktopHeroGradient.current
    val colorScheme = MaterialTheme.colorScheme
    var changelogRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }
    var peekProject by remember { mutableStateOf<RecentDesktopProject?>(null) }

    changelogRelease?.let { rel ->
        DesktopReleaseChangelogDialog(
            release = rel,
            onDismiss = { changelogRelease = null },
            onDownload = onDownloadUpdate,
            onOpenReleasePage = onOpenReleasePage
        )
    }

    val canvasColor = remember(dark, colorScheme.background, colorScheme.primary) {
        if (dark) colorScheme.background else lerp(LightCanvasBase, colorScheme.primary, 0.025f)
    }
    val cardColor = remember(dark, colorScheme.surfaceContainer) {
        if (dark) colorScheme.surfaceContainer else Color.White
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
    val heroGradient = remember(dark, accent, heroOverride) {
        val colors = heroOverride?.let { listOf(it.first, it.second) } ?: if (dark) {
            listOf(Color(accent.heroStartDark), Color(accent.heroEndDark))
        } else {
            listOf(Color(accent.heroStartLight), Color(accent.heroEndLight))
        }
        Brush.linearGradient(colors = colors)
    }
    val heroPrimaryContentColor = colorScheme.primary
    val versionPillColor = remember(dark, colorScheme.primary) {
        colorScheme.primary.copy(alpha = if (dark) 0.22f else 0.12f)
    }
    val dockColor = remember(dark, colorScheme.surfaceContainerHigh) {
        if (dark) colorScheme.surfaceContainerHigh.copy(alpha = 0.96f) else Color.White.copy(alpha = 0.97f)
    }
    val maxWidthMod = remember { Modifier.widthIn(max = 920.dp).fillMaxWidth() }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasColor)
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = if (compact) 14.dp else 20.dp,
                end = if (compact) 14.dp else 20.dp,
                top = if (compact) 10.dp else 16.dp,
                bottom = if (compact) 96.dp else 112.dp
            ),
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Clean airy top bar synced with Android redesign
            item(key = "exp_header") {
                Row(
                    modifier = maxWidthMod,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ByteLabLogoMark(size = 44.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "ByteLab",
                                fontSize = 21.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = colorScheme.onBackground,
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
                                        DesktopDrawnSnowflakeIcon(tint = colorScheme.primary, size = 12.dp)
                                    }
                                    Text(
                                        text = "v$DESKTOP_APP_VERSION",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = if (nativeCoreAvailable) "Rust Core • Static Sandbox" else "JVM Engine • Static Sandbox",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Surface(
                            shape = PillShape,
                            color = cardColor,
                            shadowElevation = if (dark) 0.dp else 2.dp,
                            border = subtleBorder,
                            modifier = Modifier
                                .clip(PillShape)
                                .clickable(onClick = onOpenCommandPalette)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Bolt,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Ctrl+K",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    softWrap = false
                                )
                            }
                        }
                        DesktopHeaderCircleAction(
                            icon = Icons.Rounded.Memory,
                            contentDescription = "Runtime info",
                            surfaceColor = cardColor,
                            iconTint = colorScheme.onSurfaceVariant,
                            border = subtleBorder,
                            onClick = onOpenRuntimeModal
                        )
                        DesktopHeaderCircleAction(
                            icon = Icons.Rounded.Refresh,
                            contentDescription = "Refresh telemetry",
                            surfaceColor = cardColor,
                            iconTint = colorScheme.onSurface,
                            border = subtleBorder,
                            onClick = onRefreshTelemetry
                        )
                    }
                }
            }

            // 2. Soft floating search capsule (with optional toggleable frosted glassmorphism #15)
            item(key = "exp_search_pill") {
                Box(
                    modifier = maxWidthMod
                        .height(if (compact) 44.dp else 50.dp)
                        .clip(SearchCapsuleShape)
                        .bounceClick(pressedScale = 0.98f, onClick = onOpenSearch)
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
                                            cardColor.copy(alpha = if (dark) 0.54f else 0.72f),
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
                                .background(versionPillColor),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Search",
                                tint = colorScheme.primary,
                                modifier = Modifier.size(17.dp)
                            )
                        }
                        Text(
                            text = if (activeBundle != null) {
                                "Search classes, methods, strings & native symbols in ${activeBundle.displayName}…"
                            } else {
                                "Drop any APK, EXE, DLL, IPA, ELF, or Folder anywhere — or click + to analyze"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. GitHub Release Auto-Updater Banner
            item(key = "exp_update_banner") {
                Box(modifier = maxWidthMod) {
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

            // 4. Hero Status Card with translucent geometric decor, spacious donut ring & pill buttons
            item(key = "exp_hero_card") {
                val maxMb = memorySnapshot.jvmMaxMb.coerceAtLeast(1L)
                val usedMb = memorySnapshot.jvmUsedMb.coerceIn(0L, maxMb)
                val pct = ((usedMb * 100L) / maxMb).toInt()
                val frac = usedMb.toFloat() / maxMb.toFloat()

                Box(modifier = maxWidthMod) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().padding(top = if (christmas.active) 8.dp else 0.dp),
                        shape = HeroCardShape,
                        color = Color.Transparent,
                        shadowElevation = if (dark) 4.dp else 10.dp
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(heroGradient)
                                .drawWithCache {
                                    val r1 = size.minDimension * 0.62f
                                    val c1 = Offset(size.width * 0.96f, size.height * 0.10f)
                                    val r2 = size.minDimension * 0.42f
                                    val c2 = Offset(size.width * 0.06f, size.height * 0.98f)
                                    val r3 = size.minDimension * 0.20f
                                    val c3 = Offset(size.width * 0.72f, size.height * 0.85f)
                                    onDrawBehind {
                                        drawCircle(HeroDecorLarge, radius = r1, center = c1)
                                        drawCircle(HeroDecorMid, radius = r2, center = c2)
                                        drawCircle(HeroDecorSmall, radius = r3, center = c3)
                                    }
                                }
                                .padding(if (compact) 14.dp else 20.dp)
                        ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(if (compact) 11.dp else 16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                DesktopModernUsageRing(
                                    fraction = frac,
                                    percentText = "$pct%",
                                    captionText = "JVM",
                                    ringSize = if (compact) 80.dp else 96.dp,
                                    strokeWidth = if (compact) 7.dp else 8.dp
                                )
                                Spacer(modifier = Modifier.width(if (compact) 14.dp else 18.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 5.dp)
                                ) {
                                    Text(
                                        text = activeBundle?.displayName ?: "Ready for Static Inspection",
                                        fontSize = if (compact) 17.sp else 19.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (activeBundle != null) {
                                            "${activeBundle.primaryLanguage} • ${activeBundle.nodes.size} nodes • ${if (nativeCoreAvailable) "Rust Native Core ON" else "JVM Mode"}"
                                        } else {
                                            "Bounded read-only sandbox + contextual data-flow malware engine active"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.88f),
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
                                            color = HeroBadgeBg
                                        ) {
                                            Text(
                                                text = "${memorySnapshot.jvmUsedMb} / ${memorySnapshot.jvmMaxMb} MB",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Color.White,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        Surface(
                                            shape = PillShape,
                                            color = HeroBadgeBg,
                                            modifier = Modifier
                                                .clip(PillShape)
                                                .clickable(onClick = onOpenRuntimeModal)
                                        ) {
                                            Text(
                                                text = if (nativeCoreAvailable) "Rust JNI Active" else "JVM Engine",
                                                color = Color.White,
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                softWrap = false,
                                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                                            )
                                        }
                                        if (activeScanReport != null) {
                                            val riskColor = when (activeScanReport.overallRiskLevel) {
                                                ThreatSeverity.CRITICAL, ThreatSeverity.HIGH -> AlertRose
                                                ThreatSeverity.MEDIUM -> SignalAmber
                                                else -> ProvenanceEmerald
                                            }
                                            val riskText = if (activeScanReport.confirmedMaliciousCount > 0) {
                                                "${activeScanReport.confirmedMaliciousCount} Malicious"
                                            } else {
                                                activeScanReport.overallRiskLevel.label
                                            }
                                            if (christmas.active) {
                                                DesktopFestiveRiskBadge(
                                                    label = riskText,
                                                    accentColor = riskColor,
                                                    onClick = onOpenMalwareAnalysis
                                                )
                                            } else {
                                                Surface(
                                                    shape = PillShape,
                                                    color = riskColor,
                                                    modifier = Modifier
                                                        .clip(PillShape)
                                                        .clickable(onClick = onOpenMalwareAnalysis)
                                                ) {
                                                    Text(
                                                        text = riskText,
                                                        color = Color.White,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        fontWeight = FontWeight.Bold,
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
                                    onClick = onOpenFileDialog,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = heroPrimaryContentColor
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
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
                                    border = HeroButtonStroke,
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = Color.White.copy(alpha = 0.12f),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(16.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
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
                        }
                    }
                    if (christmas.active) {
                        DesktopHolidayLightsGarland(
                            enabled = christmas.lightsEnabled,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp, start = 14.dp, end = 14.dp)
                        )
                        DesktopSnowCapOverlay(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(horizontal = 8.dp),
                            height = 20.dp,
                            cornerLift = 12.dp
                        )
                    }
                }
            }

            // Active progress card
            item(key = "exp_progress") {
                AnimatedVisibility(visible = progress !is AnalysisProgress.Idle) {
                    Surface(
                        modifier = maxWidthMod,
                        shape = ProjectCardShape,
                        color = cardColor,
                        shadowElevation = if (dark) 0.dp else 2.dp,
                        border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (progress) {
                                is AnalysisProgress.Working -> {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Text(progress.stage, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        TextButton(onClick = onCancelAnalysis) { Text("Cancel") }
                                    }
                                    if (christmas.active) {
                                        DesktopFestiveCandyCaneProgressBar(
                                            progress = progress.fraction.coerceIn(0.04f, 1f),
                                            height = 8.dp
                                        )
                                    } else {
                                        LinearProgressIndicator(
                                            progress = { progress.fraction },
                                            modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                            color = colorScheme.primary
                                        )
                                    }
                                    Text(progress.detail, style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurfaceVariant)
                                }
                                is AnalysisProgress.Completed -> {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text("Analyzed ${progress.projectName}", color = ProvenanceEmerald, fontWeight = FontWeight.SemiBold)
                                        TextButton(onClick = onDismissProgress) { Text("Dismiss") }
                                    }
                                }
                                is AnalysisProgress.Error -> {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                        Text(progress.message, color = AlertRose, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                        TextButton(onClick = onDismissProgress) { Text("Dismiss") }
                                    }
                                }
                                else -> Unit
                            }
                        }
                    }
                }
            }

            // 5. Soft Pastel Featured Security Cards
            item(key = "exp_security_row") {
                Row(
                    modifier = maxWidthMod,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
                ) {
                    DesktopPastelFeatureCard(
                        title = "Malware Scanner",
                        subtitle = if (activeScanReport != null) {
                            "${activeScanReport.findings.size} indicator(s) • ${activeScanReport.overallRiskLevel.label}"
                        } else {
                            "Contextual source-to-sink threat engine"
                        },
                        icon = Icons.Rounded.Security,
                        tint = colorScheme.primary,
                        dark = dark,
                        onClick = onOpenMalwareAnalysis,
                        modifier = Modifier.weight(1f),
                        compact = compact
                    )
                    DesktopPastelFeatureCard(
                        title = "Security Sandbox",
                        subtitle = "Bounded static & dry-trace boundary",
                        icon = Icons.Rounded.Shield,
                        tint = ProvenanceEmerald,
                        dark = dark,
                        onClick = onOpenSandboxSecurity,
                        modifier = Modifier.weight(1f),
                        compact = compact
                    )
                }
            }

            // 6. Airy 4x3 Workbench & Tools Squircle Grid
            item(key = "exp_quick_grid") {
                val gridGap = if (compact) 8.dp else 11.dp
                Column(
                    modifier = maxWidthMod,
                    verticalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Workbench & Tools",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onBackground
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (onToggleCompactDensity != null) {
                                Surface(
                                    shape = PillShape,
                                    color = if (compact) colorScheme.primaryContainer else cardColor,
                                    border = subtleBorder,
                                    modifier = Modifier
                                        .clip(PillShape)
                                        .clickable(onClick = onToggleCompactDensity)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (compact) Icons.Rounded.ViewCompact else Icons.Rounded.ViewAgenda,
                                            contentDescription = "Toggle layout density",
                                            tint = if (compact) colorScheme.primary else colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = if (compact) "Compact" else "Spacious",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = if (compact) colorScheme.primary else colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "23 tools",
                                style = MaterialTheme.typography.labelSmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                        DesktopSquircleToolCard("Device Files", Icons.Rounded.FolderOpen, CxTileOrange, cardColor, dark, subtleBorder, { onOpenDeviceExplorer(DesktopDeviceCategory.ALL) }, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Downloads", Icons.Rounded.Archive, CxTileSkyBlue, cardColor, dark, subtleBorder, onOpenDownloads, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Decompiler", Icons.Rounded.Code, colorScheme.primary, cardColor, dark, subtleBorder, { onOpenDecompiler(ExplorerFilter.ALL) }, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Search Symbols", Icons.Rounded.Search, CxTileIndigo, cardColor, dark, subtleBorder, onOpenSearch, Modifier.weight(1f), compact = compact)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                        DesktopSquircleToolCard("Malware Scan", Icons.Rounded.BugReport, CxTileCrimson, cardColor, dark, subtleBorder, onOpenMalwareAnalysis, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Sandbox", Icons.Rounded.VerifiedUser, CxTileEmerald, cardColor, dark, subtleBorder, onOpenSandboxSecurity, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard(".NET / PE", Icons.Rounded.Memory, CxTilePurple, cardColor, dark, subtleBorder, { onOpenDeviceExplorer(DesktopDeviceCategory.DOTNET_PE) }, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("iOS / IPA", Icons.Rounded.PhoneIphone, CxTileTeal, cardColor, dark, subtleBorder, { onOpenDeviceExplorer(DesktopDeviceCategory.IOS_IPA) }, Modifier.weight(1f), compact = compact)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                        DesktopSquircleToolCard("Updates", Icons.Rounded.SystemUpdate, CxTileCobalt, cardColor, dark, subtleBorder, onCheckUpdates, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Runtime Info", Icons.Rounded.Speed, CxTileAmber, cardColor, dark, subtleBorder, onOpenRuntimeModal, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Clean Cache", Icons.Rounded.CleaningServices, CxTileSlate, cardColor, dark, subtleBorder, onClearCaches, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Settings", Icons.Rounded.Settings, colorScheme.primary, cardColor, dark, subtleBorder, onOpenSettings, Modifier.weight(1f), compact = compact)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                        DesktopSquircleToolCard("Prompt AI", Icons.Rounded.Compress, CxTileIndigo, cardColor, dark, subtleBorder, onOpenPromptCompactor, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Code Console", Icons.Rounded.Terminal, CxTileTeal, cardColor, dark, subtleBorder, onOpenCodeConsole, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("DevTools", Icons.Rounded.DeveloperMode, CxTilePurple, cardColor, dark, subtleBorder, onOpenDevToolsInspector, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("VM Lab", Icons.Rounded.Computer, CxTileCobalt, cardColor, dark, subtleBorder, onOpenVmManager, Modifier.weight(1f), compact = compact)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                        DesktopSquircleToolCard("Diff / APK", Icons.Rounded.CompareArrows, CxTileCrimson, cardColor, dark, subtleBorder, onOpenDiffViewer, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Call Graph", Icons.Rounded.AccountTree, CxTileIndigo, cardColor, dark, subtleBorder, onOpenCallGraph, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Game Assets", Icons.Rounded.SportsEsports, CxTileEmerald, cardColor, dark, subtleBorder, onOpenGameAssets, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Batch Queue", Icons.Rounded.Archive, CxTileOrange, cardColor, dark, subtleBorder, onOpenBatchQueue, Modifier.weight(1f), compact = compact)
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gridGap)) {
                        DesktopSquircleToolCard("Tools / Keys", Icons.Rounded.VpnKey, CxTileAmber, cardColor, dark, subtleBorder, { onOpenProjectTools(2) }, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("APK Signer", Icons.Rounded.Build, CxTileTeal, cardColor, dark, subtleBorder, { onOpenProjectTools(3) }, Modifier.weight(1f), compact = compact)
                        DesktopSquircleToolCard("Themes", Icons.Rounded.Palette, colorScheme.primary, cardColor, dark, subtleBorder, onOpenThemeStudio, Modifier.weight(1f), compact = compact)
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }

            // #4 Pinned & Recent Files quick bar
            val pinnedList = recentProjects.filter { it.projectId in pinnedProjectIds }
            if (pinnedList.isNotEmpty() || recentFiles.isNotEmpty()) {
                item(key = "exp_pinned_bar") {
                    Column(modifier = maxWidthMod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Pinned & Recent Files",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = colorScheme.onBackground
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            pinnedList.forEach { proj ->
                                Surface(
                                    shape = PillShape,
                                    color = colorScheme.primary.copy(alpha = 0.14f),
                                    border = BorderStroke(1.dp, colorScheme.primary.copy(alpha = 0.45f)),
                                    modifier = Modifier.clip(PillShape).clickable { onSelectRecentProject(proj) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.PushPin, contentDescription = null, tint = colorScheme.primary, modifier = Modifier.size(14.dp))
                                        Text(proj.displayName, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = colorScheme.primary)
                                    }
                                }
                            }
                            recentFiles.take(8).forEach { label ->
                                Surface(
                                    shape = PillShape,
                                    color = cardColor,
                                    border = subtleBorder,
                                    modifier = Modifier.clip(PillShape).clickable { onOpenRecentFile(label) }
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(Icons.Rounded.History, contentDescription = null, tint = colorScheme.onSurfaceVariant, modifier = Modifier.size(14.dp))
                                        Text(label.substringBefore(" ("), style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 7. Recent Workspaces
            item(key = "exp_recent_header") {
                Row(
                    modifier = maxWidthMod,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Workspaces",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = colorScheme.onBackground
                    )
                    Text(
                        text = "${recentProjects.size} saved",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = colorScheme.primary
                    )
                }
            }

            if (recentProjects.isEmpty()) {
                item(key = "exp_recent_empty") {
                    Surface(
                        modifier = maxWidthMod
                            .clip(FeatureCardShape)
                            .bounceClick(onClick = onOpenFileDialog),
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
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(versionPillColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.FolderOpen,
                                    contentDescription = null,
                                    tint = colorScheme.primary,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Text("No Desktop Workspaces Yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Drag & drop any APK, .NET DLL/EXE, IPA, ELF, or click + to analyze and auto-scan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                itemsIndexed(recentProjects, key = { _, p -> p.projectId }) { index, proj ->
                    val rowTint = when (index % 3) {
                        0 -> colorScheme.primary
                        1 -> CxTileEmerald
                        else -> CxTileAmber
                    }
                    val iconBg = remember(dark, rowTint) {
                        rowTint.copy(alpha = if (dark) 0.22f else 0.13f)
                    }
                    Surface(
                        modifier = maxWidthMod
                            .animateItem()
                            .clip(ProjectCardShape)
                            .bounceClick(pressedScale = 0.98f) { onSelectRecentProject(proj) },
                        shape = ProjectCardShape,
                        color = cardColor,
                        shadowElevation = if (dark) 0.dp else 2.dp,
                        border = subtleBorder
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = if (compact) 11.dp else 14.dp, vertical = if (compact) 8.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 12.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(if (compact) 40.dp else 46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(iconBg),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = rowTint)
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    proj.displayName,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${proj.primaryLanguage} • ${proj.classCount} items • ${formatBytes(proj.fileSizeBytes, fileSizeUnit)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { peekProject = proj }) {
                                Icon(
                                    imageVector = Icons.Rounded.Visibility,
                                    contentDescription = "Quick preview workspace",
                                    tint = colorScheme.primary
                                )
                            }
                            IconButton(onClick = { onTogglePinProject(proj.projectId) }) {
                                val pinned = proj.projectId in pinnedProjectIds
                                Icon(
                                    imageVector = if (pinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                    contentDescription = if (pinned) "Unpin workspace" else "Pin workspace",
                                    tint = if (pinned) colorScheme.primary else colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteRecentProject(proj) }) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Remove project",
                                    tint = colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }

        // 8. Floating Capsule Bottom Dock + Circular Action FAB (with optional toggleable frosted glassmorphism #15)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = if (compact) 10.dp else 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(if (compact) 58.dp else 64.dp)
            ) {
                if (glassEnabled) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(DockCapsuleShape)
                            .blur(14.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(
                                        dockColor.copy(alpha = if (dark) 0.56f else 0.72f),
                                        dockColor.copy(alpha = if (dark) 0.38f else 0.52f)
                                    )
                                )
                            )
                            .border(glassBorder, DockCapsuleShape)
                    )
                } else {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        shape = DockCapsuleShape,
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
                    DesktopDockItem(Icons.Rounded.Home, Icons.Rounded.Home, "Home", true, {}, Modifier.weight(1f))
                    DesktopDockItem(Icons.Rounded.Shield, Icons.Outlined.Shield, "Security", false, onOpenMalwareAnalysis, Modifier.weight(1f))
                    DesktopDockItem(Icons.Rounded.FolderOpen, Icons.Outlined.FolderOpen, "Files", false, { onOpenDeviceExplorer(DesktopDeviceCategory.ALL) }, Modifier.weight(1f))
                    DesktopDockItem(Icons.Outlined.Settings, Icons.Outlined.Settings, "Settings", false, onOpenSettings, Modifier.weight(1f))
                }
                if (christmas.active) {
                    DesktopSnowCapOverlay(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 14.dp),
                        height = 14.dp,
                        cornerLift = 8.dp
                    )
                }
            }
            Box {
                FloatingActionButton(
                    onClick = onOpenFileDialog,
                    shape = CircleShape,
                    containerColor = colorScheme.primary,
                    contentColor = Color.White,
                    elevation = FloatingActionButtonDefaults.elevation(
                        defaultElevation = 8.dp,
                        pressedElevation = 3.dp
                    ),
                    modifier = Modifier.size(if (compact) 52.dp else 58.dp)
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Open file to analyze", modifier = Modifier.size(26.dp))
                }
                if (christmas.active) {
                    DesktopSnowCapOverlay(
                        modifier = Modifier
                            .width(56.dp)
                            .align(Alignment.TopCenter),
                        height = 14.dp,
                        circleMode = true
                    )
                }
            }
        }

        // #5 Right-side Quick Preview Drawer
        AnimatedVisibility(
            visible = peekProject != null,
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            val currentPeek = peekProject
            if (currentPeek != null) {
                Surface(
                    shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 18.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .widthIn(min = 320.dp, max = 380.dp)
                        .fillMaxHeight()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Quick Preview",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = currentPeek.displayName,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            IconButton(onClick = { peekProject = null }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Close preview drawer")
                            }
                        }
                        Text(
                            text = "${currentPeek.primaryLanguage} • ${currentPeek.primaryFramework}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            DesktopPeekMetric("Size", formatBytes(currentPeek.fileSizeBytes, fileSizeUnit), Modifier.weight(1f))
                            DesktopPeekMetric("Classes", "${currentPeek.classCount}", Modifier.weight(1f))
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text("Confidence", style = MaterialTheme.typography.labelMedium, color = colorScheme.onSurfaceVariant)
                                Text("${(currentPeek.overallConfidence * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = colorScheme.primary)
                            }
                            if (christmas.active) {
                                DesktopFestiveCandyCaneProgressBar(progress = currentPeek.overallConfidence.coerceIn(0.05f, 1f), height = 8.dp)
                            } else {
                                LinearProgressIndicator(
                                    progress = { currentPeek.overallConfidence.coerceIn(0.05f, 1f) },
                                    modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp))
                                )
                            }
                        }
                        activeScanReport?.takeIf { it.projectId == currentPeek.projectId }?.let { scan ->
                            val riskAccent = when (scan.overallRiskLevel) {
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
                                    modifier = Modifier.padding(12.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Malware Scan: ${scan.overallRiskLevel.label}", fontWeight = FontWeight.Bold, color = riskAccent, style = MaterialTheme.typography.labelLarge)
                                        Text("${scan.findings.size} finding(s)", style = MaterialTheme.typography.bodySmall, color = colorScheme.onSurfaceVariant)
                                    }
                                    if (christmas.active) {
                                        DesktopFestiveRiskBadge(label = scan.overallRiskLevel.label, accentColor = riskAccent)
                                    }
                                }
                            }
                        }
                        HorizontalDivider()
                        Button(
                            onClick = {
                                val target = currentPeek
                                peekProject = null
                                onSelectRecentProject(target)
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Open & Decompile")
                        }
                        OutlinedButton(
                            onClick = {
                                peekProject = null
                                onOpenMalwareAnalysis()
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Rounded.Security, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Malware Report")
                        }
                        OutlinedButton(
                            onClick = {
                                peekProject = null
                                onOpenCallGraph()
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Rounded.AccountTree, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Call Graph")
                        }
                        OutlinedButton(
                            onClick = {
                                peekProject = null
                                onOpenProjectTools(1)
                            },
                            modifier = Modifier.fillMaxWidth().height(44.dp)
                        ) {
                            Icon(Icons.Rounded.Layers, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Dependencies & Tools")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopHeaderCircleAction(
    icon: ImageVector,
    contentDescription: String,
    surfaceColor: Color,
    iconTint: Color,
    border: BorderStroke,
    onClick: () -> Unit
) {
    IconButton(onClick = onClick) {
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
private fun DesktopModernUsageRing(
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
        label = "desktop_modern_ring_progress"
    )
    Box(
        modifier = Modifier.size(ringSize),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f + 2f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            val stroke = Stroke(width = strokePx, cap = StrokeCap.Round)
            drawArc(
                color = HeroRingTrackColor,
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
            drawArc(
                color = Color.White,
                startAngle = -90f,
                sweepAngle = animated * 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = stroke
            )
        }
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
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun DesktopPastelFeatureCard(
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
        if (dark) tint.copy(alpha = 0.14f) else lerp(Color.White, tint, 0.08f)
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
                    .clip(RoundedCornerShape(14.dp))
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
private fun DesktopSquircleToolCard(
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
    val iconBg = remember(dark, tint) {
        tint.copy(alpha = if (dark) 0.22f else 0.13f)
    }
    Surface(
        modifier = modifier
            .clip(ToolCardShape)
            .bounceClick(pressedScale = 0.94f, onClick = onClick),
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
                    .clip(RoundedCornerShape(16.dp))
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
private fun DesktopPeekMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun DesktopDockItem(
    activeIcon: ImageVector,
    inactiveIcon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val accent = MaterialTheme.colorScheme.primary
    val fg = if (active) accent else MaterialTheme.colorScheme.onSurfaceVariant
    val bg = remember(active, accent) { if (active) accent.copy(alpha = 0.12f) else Color.Transparent }
    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 5.dp, horizontal = 2.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(bg)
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
