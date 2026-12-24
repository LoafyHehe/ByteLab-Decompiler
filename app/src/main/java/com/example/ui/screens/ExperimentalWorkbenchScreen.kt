package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.data.ProjectEntity
import com.example.ui.components.ByteLabLogoMark
import com.example.ui.components.CxStorageRing
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.bounceClick
import com.example.ui.components.formatBytes
import com.example.ui.theme.AlertRose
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
import com.example.ui.theme.SignalAmber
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
    val activeProject = remember(projects, activeProjectId) {
        projects.firstOrNull { it.projectId == activeProjectId } ?: projects.firstOrNull()
    }

    val heroGradient = Brush.linearGradient(
        colors = if (dark) {
            listOf(Color(accent.heroStartDark), Color(accent.heroEndDark))
        } else {
            listOf(Color(accent.heroStartLight), Color(accent.heroEndLight))
        }
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("experimental_workbench_root")
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = statusTop + 12.dp,
                bottom = 112.dp
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Top branded bar
            item(key = "exp_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ByteLabLogoMark(size = 40.dp, cornerRadius = 12.dp)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "v${BuildConfig.VERSION_NAME}",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                )
                            }
                        }
                        Text(
                            text = if (runtimeReport.nativeCoreLoaded) "Rust Native Core • Isolated Sandbox" else "JVM Analysis Engine • Isolated Sandbox",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onOpenRuntimeDialog) {
                        Icon(Icons.Rounded.Memory, contentDescription = "Runtime info", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    IconButton(onClick = onRefreshAll) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "Refresh status", tint = MaterialTheme.colorScheme.onSurface)
                    }
                }
            }

            // Rounded Search Pill
            item(key = "exp_search_pill") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                        .clip(RoundedCornerShape(25.dp))
                        .bounceClick(pressedScale = 0.98f, onClick = onOpenSearch)
                        .testTag("exp_search_pill"),
                    shape = RoundedCornerShape(25.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = "Search", tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Search decompiled classes, symbols, or files…",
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

            // Glass Hero Workbench & Storage/Security Card
            item(key = "exp_hero_card") {
                val totalMb = memorySnapshot.systemTotalMb.coerceAtLeast(1L)
                val usedMb = (totalMb - memorySnapshot.systemAvailableMb).coerceIn(0L, totalMb)
                val pct = ((usedMb * 100L) / totalMb).toInt()
                val frac = usedMb.toFloat() / totalMb.toFloat()

                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("memory_gauge_strip"),
                    shape = RoundedCornerShape(24.dp),
                    color = Color.Transparent,
                    shadowElevation = 6.dp
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(heroGradient)
                            .padding(18.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CxStorageRing(
                                    fraction = frac,
                                    centerHeadline = "$pct%",
                                    centerTitle = "Heap / RAM",
                                    centerSubtitle = "${memorySnapshot.jvmUsedMb} MB JVM",
                                    ringSize = 112.dp,
                                    strokeWidth = 5.dp
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = activeProject?.displayName ?: "Workbench Ready",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = if (activeProject != null) {
                                            "${activeProject.primaryFramework} • ${activeProject.classCount} classes"
                                        } else {
                                            "Import APK, IPA, .NET DLL/EXE or ZIP safely inside sandbox"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.White.copy(alpha = 0.86f),
                                        maxLines = 2
                                    )
                                    if (activeScanReport != null) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = Color.Black.copy(alpha = 0.30f),
                                            modifier = Modifier.clickable(onClick = onOpenMalwareAnalysis)
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(Icons.Rounded.Security, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                                Text(
                                                    text = "Scan: ${activeScanReport.overallRiskLevel.label} (${activeScanReport.confirmedMaliciousCount} threats)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = Color.White,
                                                    fontWeight = FontWeight.SemiBold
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
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("open_archive_button")
                                ) {
                                    Icon(Icons.Rounded.Smartphone, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Import File", fontWeight = FontWeight.Bold)
                                }
                                OutlinedButton(
                                    onClick = onOpenMalwareAnalysis,
                                    border = BorderStroke(1.2.dp, Color.White.copy(alpha = 0.8f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f).height(48.dp).testTag("exp_malware_hero_button")
                                ) {
                                    Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Threat Scan", fontWeight = FontWeight.SemiBold)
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
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                            ) {
                                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(progress.stage, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                                        Text("${(progress.fraction * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                                    }
                                    Text(progress.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    LinearProgressIndicator(progress = { progress.fraction.coerceIn(0.04f, 1f) }, modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)))
                                }
                            }
                        }
                        is AnalysisProgress.Error -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.errorContainer
                            ) {
                                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Text(progress.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer, modifier = Modifier.weight(1f))
                                    OutlinedButton(onClick = onDismissProgress, modifier = Modifier.height(48.dp)) { Text("Dismiss") }
                                }
                            }
                        }
                        is AnalysisProgress.Completed -> {
                            Surface(
                                modifier = Modifier.fillMaxWidth().clickable(onClick = onDismissProgress),
                                shape = RoundedCornerShape(16.dp),
                                color = ProvenanceEmerald.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, ProvenanceEmerald.copy(alpha = 0.45f))
                            ) {
                                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = ProvenanceEmerald)
                                    Text("Analysis & security scan ready: ${progress.projectName}", style = MaterialTheme.typography.bodySmall, color = ProvenanceEmerald, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        AnalysisProgress.Idle -> Unit
                    }
                }
            }

            // Two prominent folder-style feature cards (Security & Decompiler)
            item(key = "exp_featured_pair") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    ExperimentalFeatureTile(
                        title = "Malware Scanner",
                        subtitle = activeScanReport?.let { "${it.findings.size} findings • ${it.overallRiskLevel.label}" } ?: "Contextual taint engine",
                        icon = Icons.Rounded.Security,
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenMalwareAnalysis,
                        modifier = Modifier.weight(1f).testTag("exp_malware_card")
                    )
                    ExperimentalFeatureTile(
                        title = "Security Sandbox",
                        subtitle = "isolatedProcess + Audit Log",
                        icon = Icons.Rounded.Shield,
                        tint = ProvenanceEmerald,
                        onClick = onOpenSandboxSecurity,
                        modifier = Modifier.weight(1f).testTag("exp_sandbox_card")
                    )
                }
            }

            // Bubbly 3x3 reverse-engineering & explorer grid
            item(key = "exp_squircle_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Workbench & Tools",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SquircleToolCard("Files", Icons.Rounded.FolderOpen, CxTileOrange, onOpenDeviceExplorer, Modifier.weight(1f).testTag("open_device_files_button"))
                        SquircleToolCard("Installed Apps", Icons.Rounded.Apps, CxTileAmber, onOpenInstalledApps, Modifier.weight(1f).testTag("open_installed_apps_button"))
                        SquircleToolCard("Explorer", Icons.Rounded.Memory, MaterialTheme.colorScheme.primary, { onOpenExplorer(ExplorerFilter.ALL) }, Modifier.weight(1f).testTag("nav_explorer"))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SquircleToolCard("DLL / EXE", Icons.Rounded.Code, CxTileCobalt, { onOpenDeviceCategory(DeviceCategoryFilter.DOTNET_PE) }, Modifier.weight(1f))
                        SquircleToolCard("iOS IPA", Icons.Rounded.PhoneIphone, CxTilePurple, { onOpenDeviceCategory(DeviceCategoryFilter.IOS_IPA) }, Modifier.weight(1f))
                        SquircleToolCard("Storage", Icons.Rounded.PieChart, CxTileTeal, onOpenStorageAnalyzer, Modifier.weight(1f))
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        SquircleToolCard("Self APK", Icons.Rounded.VerifiedUser, CxTileEmerald, onInspectSelfClick, Modifier.weight(1f).testTag("inspect_self_button"))
                        SquircleToolCard("Clean Cache", Icons.Rounded.CleaningServices, CxTileCrimson, onClearCaches, Modifier.weight(1f))
                        SquircleToolCard("Updates", Icons.Rounded.SystemUpdate, MaterialTheme.colorScheme.primary, onCheckUpdates, Modifier.weight(1f).testTag("exp_check_updates_tile"))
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
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${projects.size} saved",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (projects.isEmpty()) {
                item(key = "exp_empty_projects") {
                    Surface(
                        modifier = Modifier.fillMaxWidth().bounceClick { onOpenDeviceExplorer() },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                            Text(stringResource(R.string.empty_projects_title), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Import an APK, AAB, C# .NET DLL/EXE, iOS IPA, or archive to begin reverse engineering.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(projects, key = { it.projectId }) { project ->
                    val isSelected = project.projectId == activeProjectId
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .testTag("project_card_${project.projectId}")
                            .bounceClick(pressedScale = 0.97f) { onSelectProject(project.projectId) },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline
                        )
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.primaryContainer),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.Code, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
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
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "${(project.overallConfidence * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary,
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

        // Floating Bottom Capsule Dock + Circular + Action FAB (inspired by FilesSnap dark mockup)
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .height(64.dp),
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 8.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    DockNavItem(Icons.Rounded.Home, "Home", active = true, onClick = {})
                    DockNavItem(Icons.Rounded.Security, "Security", active = false, onClick = onOpenMalwareAnalysis)
                    DockNavItem(Icons.Rounded.FolderOpen, "Files", active = false, onClick = onOpenDeviceExplorer)
                    DockNavItem(Icons.Rounded.Settings, "Settings", active = false, onClick = onOpenSettings, modifier = Modifier.testTag("open_settings_tile"))
                }
            }

            FloatingActionButton(
                onClick = onOpenDocumentClick,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                shape = CircleShape,
                modifier = Modifier.size(60.dp).testTag("exp_fab_import")
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Import file for analysis", modifier = Modifier.size(28.dp))
            }
        }
    }
}

@Composable
private fun ExperimentalFeatureTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .bounceClick(pressedScale = 0.95f, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.30f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(22.dp))
            }
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SquircleToolCard(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .bounceClick(pressedScale = 0.93f, onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(vertical = 14.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(24.dp))
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun DockNavItem(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val fg = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = label, tint = fg, modifier = Modifier.size(20.dp))
        Text(label, fontSize = 10.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, color = fg)
    }
}
