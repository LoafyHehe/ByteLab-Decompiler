package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.data.ProjectEntity
import com.example.ui.components.ByteLabLogoMark
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.theme.CxTileAmber
import com.example.ui.theme.CxTileCobalt
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.CxTileEmerald
import com.example.ui.theme.CxTileOrange
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.LocalAccentColor
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.viewmodel.ExplorerFilter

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
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    val accent = LocalAccentColor.current
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val activeProject = remember(projects, activeProjectId) {
        projects.firstOrNull { it.projectId == activeProjectId } ?: projects.firstOrNull()
    }

    // Soft airy tinted canvas in light mode so pure white cards float cleanly without heavy borders
    val canvasColor = if (dark) {
        MaterialTheme.colorScheme.background
    } else {
        lerp(Color(0xFFF4F7FB), MaterialTheme.colorScheme.primary, 0.025f)
    }

    val cardColor = if (dark) {
        MaterialTheme.colorScheme.surfaceContainer
    } else {
        Color.White
    }

    val heroGradient = Brush.linearGradient(
        colors = if (dark) {
            listOf(Color(accent.heroStartDark), Color(accent.heroEndDark))
        } else {
            listOf(Color(accent.heroStartLight), Color(accent.heroEndLight))
        }
    )

    val subtleBorder = if (dark) {
        BorderStroke(0.8.dp, Color.White.copy(alpha = 0.08f))
    } else {
        BorderStroke(0.6.dp, Color(0xFFE6ECF4))
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(canvasColor)
            .testTag("experimental_workbench_root")
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = 18.dp,
                top = statusTop + 14.dp,
                bottom = 112.dp + navBottom
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp)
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
                                shape = RoundedCornerShape(50),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = if (dark) 0.22f else 0.12f)
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(1.dp))
                        Text(
                            text = if (runtimeReport.nativeCoreLoaded) "Rust Core • Static Sandbox" else "JVM Engine • Static Sandbox",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HeaderCircleAction(
                        icon = Icons.Rounded.Memory,
                        contentDescription = "Runtime info",
                        surfaceColor = cardColor,
                        iconTint = MaterialTheme.colorScheme.onSurfaceVariant,
                        border = subtleBorder,
                        onClick = onOpenRuntimeDialog
                    )
                    Spacer(modifier = Modifier.width(2.dp))
                    HeaderCircleAction(
                        icon = Icons.Rounded.Refresh,
                        contentDescription = "Refresh status",
                        surfaceColor = cardColor,
                        iconTint = MaterialTheme.colorScheme.onSurface,
                        border = subtleBorder,
                        onClick = onRefreshAll
                    )
                }
            }

            // Soft floating search capsule (no thick boxy outline)
            item(key = "exp_search_pill") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .bounceClick(pressedScale = 0.98f, onClick = onOpenSearch)
                        .testTag("exp_search_pill"),
                    shape = RoundedCornerShape(25.dp),
                    color = cardColor,
                    shadowElevation = if (dark) 0.dp else 3.dp,
                    border = subtleBorder
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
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
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Update Banner (non-blocking)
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
                    shape = RoundedCornerShape(26.dp),
                    color = Color.Transparent,
                    shadowElevation = if (dark) 4.dp else 10.dp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(heroGradient)
                    ) {
                        // Subtle decorative translucent circles (inspired by reference cards)
                        Canvas(modifier = Modifier.matchParentSize()) {
                            drawCircle(
                                color = Color.White.copy(alpha = 0.08f),
                                radius = size.minDimension * 0.62f,
                                center = Offset(size.width * 0.96f, size.height * 0.10f)
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.06f),
                                radius = size.minDimension * 0.42f,
                                center = Offset(size.width * 0.06f, size.height * 0.98f)
                            )
                            drawCircle(
                                color = Color.White.copy(alpha = 0.05f),
                                radius = size.minDimension * 0.20f,
                                center = Offset(size.width * 0.72f, size.height * 0.85f)
                            )
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(16.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                ModernUsageRing(
                                    fraction = frac,
                                    percentText = "$pct%",
                                    captionText = "RAM",
                                    ringSize = 96.dp,
                                    strokeWidth = 8.dp
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Text(
                                        text = activeProject?.displayName ?: "Workbench Ready",
                                        fontSize = 18.sp,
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
                                            shape = RoundedCornerShape(50),
                                            color = Color.White.copy(alpha = 0.18f)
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
                                        if (activeScanReport != null) {
                                            Surface(
                                                shape = RoundedCornerShape(50),
                                                color = Color.Black.copy(alpha = 0.25f),
                                                modifier = Modifier.clickable(onClick = onOpenMalwareAnalysis)
                                            ) {
                                                Text(
                                                    text = "${activeScanReport.overallRiskLevel.label} (${activeScanReport.confirmedMaliciousCount})",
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

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = onOpenDocumentClick,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = Color(accent.primaryLight)
                                    ),
                                    shape = RoundedCornerShape(16.dp),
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
                                    border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.72f)),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        containerColor = Color.White.copy(alpha = 0.12f),
                                        contentColor = Color.White
                                    ),
                                    shape = RoundedCornerShape(16.dp),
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
                                shape = RoundedCornerShape(20.dp),
                                color = cardColor,
                                shadowElevation = if (dark) 0.dp else 2.dp,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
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
                                    LinearProgressIndicator(
                                        progress = { progress.fraction.coerceIn(0.04f, 1f) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                    )
                                }
                            }
                        }
                        is AnalysisProgress.Error -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(20.dp),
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
                                    .clip(RoundedCornerShape(20.dp))
                                    .clickable(onClick = onDismissProgress),
                                shape = RoundedCornerShape(20.dp),
                                color = ProvenanceEmerald.copy(alpha = 0.14f)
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
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    PastelFeatureCard(
                        title = "Malware Scan",
                        subtitle = activeScanReport?.let { "${it.findings.size} findings • ${it.overallRiskLevel.label}" }
                            ?: "Taint & flow engine",
                        icon = Icons.Rounded.Security,
                        tint = MaterialTheme.colorScheme.primary,
                        dark = dark,
                        onClick = onOpenMalwareAnalysis,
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
                        onClick = onOpenSandboxSecurity,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("exp_sandbox_card")
                    )
                }
            }

            // Airy 3x3 Workbench & Tools Grid (no harsh borders, zero label truncation)
            item(key = "exp_squircle_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Workbench & Tools",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = "9 tools",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        SquircleToolCard("Files", Icons.Rounded.FolderOpen, CxTileOrange, cardColor, dark, subtleBorder, onOpenDeviceExplorer, Modifier.weight(1f).testTag("open_device_files_button"))
                        SquircleToolCard("Apps", Icons.Rounded.Apps, CxTileAmber, cardColor, dark, subtleBorder, onOpenInstalledApps, Modifier.weight(1f).testTag("open_installed_apps_button"))
                        SquircleToolCard("Explorer", Icons.Rounded.Memory, MaterialTheme.colorScheme.primary, cardColor, dark, subtleBorder, { onOpenExplorer(ExplorerFilter.ALL) }, Modifier.weight(1f).testTag("nav_explorer"))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        SquircleToolCard("DLL / EXE", Icons.Rounded.Code, CxTileCobalt, cardColor, dark, subtleBorder, { onOpenDeviceCategory(DeviceCategoryFilter.DOTNET_PE) }, Modifier.weight(1f))
                        SquircleToolCard("iOS IPA", Icons.Rounded.PhoneIphone, CxTilePurple, cardColor, dark, subtleBorder, { onOpenDeviceCategory(DeviceCategoryFilter.IOS_IPA) }, Modifier.weight(1f))
                        SquircleToolCard("Storage", Icons.Rounded.PieChart, CxTileTeal, cardColor, dark, subtleBorder, onOpenStorageAnalyzer, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                        SquircleToolCard("Self APK", Icons.Rounded.VerifiedUser, CxTileEmerald, cardColor, dark, subtleBorder, onInspectSelfClick, Modifier.weight(1f).testTag("inspect_self_button"))
                        SquircleToolCard("Cache", Icons.Rounded.CleaningServices, CxTileCrimson, cardColor, dark, subtleBorder, onClearCaches, Modifier.weight(1f))
                        SquircleToolCard("Updates", Icons.Rounded.SystemUpdate, MaterialTheme.colorScheme.primary, cardColor, dark, subtleBorder, onCheckUpdates, Modifier.weight(1f).testTag("exp_check_updates_tile"))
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
                            .clip(RoundedCornerShape(22.dp))
                            .bounceClick { onOpenDeviceExplorer() },
                        shape = RoundedCornerShape(22.dp),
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
                                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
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
                items(projects, key = { it.projectId }) { project ->
                    val isSelected = project.projectId == activeProjectId
                    val rowTint = when (projects.indexOf(project) % 3) {
                        0 -> MaterialTheme.colorScheme.primary
                        1 -> CxTileEmerald
                        else -> CxTileAmber
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .testTag("project_card_${project.projectId}")
                            .clip(RoundedCornerShape(20.dp))
                            .bounceClick(pressedScale = 0.98f) { onSelectProject(project.projectId) },
                        shape = RoundedCornerShape(20.dp),
                        color = if (!dark && isSelected) {
                            lerp(Color.White, MaterialTheme.colorScheme.primary, 0.06f)
                        } else {
                            cardColor
                        },
                        shadowElevation = if (dark) 0.dp else 2.dp,
                        border = if (isSelected) {
                            BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.65f))
                        } else {
                            subtleBorder
                        }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(rowTint.copy(alpha = if (dark) 0.22f else 0.13f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = rowTint)
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = project.displayName,
                                    style = MaterialTheme.typography.titleMedium,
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
                                shape = RoundedCornerShape(50),
                                color = rowTint.copy(alpha = if (dark) 0.22f else 0.12f)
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
                                onClick = { onDeleteProject(project.projectId) },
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

        // Floating Bottom Capsule Dock + Circular Action FAB — properly inset above system navigation bar!
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(66.dp),
                shape = RoundedCornerShape(33.dp),
                color = if (dark) {
                    MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f)
                } else {
                    Color.White.copy(alpha = 0.97f)
                },
                border = subtleBorder,
                shadowElevation = if (dark) 6.dp else 12.dp
            ) {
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
                        onClick = {},
                        modifier = Modifier.weight(1f)
                    )
                    DockNavItem(
                        activeIcon = Icons.Rounded.Shield,
                        inactiveIcon = Icons.Outlined.Shield,
                        label = "Security",
                        active = false,
                        onClick = onOpenMalwareAnalysis,
                        modifier = Modifier.weight(1f)
                    )
                    DockNavItem(
                        activeIcon = Icons.Rounded.FolderOpen,
                        inactiveIcon = Icons.Outlined.FolderOpen,
                        label = "Files",
                        active = false,
                        onClick = onOpenDeviceExplorer,
                        modifier = Modifier.weight(1f)
                    )
                    DockNavItem(
                        activeIcon = Icons.Outlined.Settings,
                        inactiveIcon = Icons.Outlined.Settings,
                        label = "Settings",
                        active = false,
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("open_settings_tile")
                    )
                }
            }

            FloatingActionButton(
                onClick = onOpenDocumentClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                shape = CircleShape,
                elevation = FloatingActionButtonDefaults.elevation(
                    defaultElevation = 8.dp,
                    pressedElevation = 3.dp
                ),
                modifier = Modifier
                    .size(60.dp)
                    .testTag("exp_fab_import")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Import file for analysis",
                    modifier = Modifier.size(28.dp)
                )
            }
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
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = strokeWidth.toPx()
            val inset = strokePx / 2f + 2f
            val arcSize = Size(size.width - inset * 2f, size.height - inset * 2f)
            val topLeft = Offset(inset, inset)
            drawArc(
                color = Color.White.copy(alpha = 0.25f),
                startAngle = 0f,
                sweepAngle = 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
            )
            drawArc(
                color = Color.White,
                startAngle = -90f,
                sweepAngle = animated * 360f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round)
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
private fun PastelFeatureCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    dark: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bg = if (dark) {
        tint.copy(alpha = 0.14f)
    } else {
        lerp(Color.White, tint, 0.08f)
    }
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .bounceClick(pressedScale = 0.96f, onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = bg,
        shadowElevation = if (dark) 0.dp else 2.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (dark) tint.copy(alpha = 0.24f) else Color.White),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(23.dp))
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
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(22.dp))
            .bounceClick(pressedScale = 0.94f, onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = cardColor,
        shadowElevation = if (dark) 0.dp else 2.dp,
        border = border
    ) {
        Column(
            modifier = Modifier.padding(vertical = 15.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tint.copy(alpha = if (dark) 0.22f else 0.13f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            }
            Text(
                text = label,
                fontSize = 12.sp,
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
    Column(
        modifier = modifier
            .fillMaxHeight()
            .padding(vertical = 5.dp, horizontal = 2.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(if (active) accent.copy(alpha = 0.12f) else Color.Transparent)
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
