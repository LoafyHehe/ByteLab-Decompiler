package com.example.desktop.ui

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.PhoneIphone
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.engine.AnalysisProgress
import com.example.core.engine.MemorySnapshot
import com.example.core.engine.SourceReconstructionEngine
import com.example.core.security.MalwareScanReport
import com.example.core.security.ThreatSeverity
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState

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
    onOpenFileDialog: () -> Unit,
    onOpenDeviceExplorer: (DesktopDeviceCategory?) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenDecompiler: (ExplorerFilter) -> Unit,
    onOpenSearch: () -> Unit,
    onOpenMalwareAnalysis: () -> Unit,
    onOpenSandboxSecurity: () -> Unit,
    onOpenSettings: () -> Unit,
    onSwitchClassicUi: () -> Unit,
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
    modifier: Modifier = Modifier
) {
    val dark = LocalIsDarkTheme.current
    val accent = LocalAccentColor.current
    var changelogRelease by remember { mutableStateOf<GitHubReleaseInfo?>(null) }

    changelogRelease?.let { rel ->
        DesktopReleaseChangelogDialog(
            release = rel,
            onDismiss = { changelogRelease = null },
            onDownload = onDownloadUpdate,
            onOpenReleasePage = onOpenReleasePage
        )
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
    ) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Branded Header
            item(key = "exp_header") {
                Row(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        ByteLabLogoMark(size = 40.dp)
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = "ByteLab",
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.primaryContainer
                                ) {
                                    Text(
                                        text = "v$DESKTOP_APP_VERSION • NEW UI",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            Text(
                                text = "Desktop Reverse-Engineering & Malware Workbench",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier.clickable { onSwitchClassicUi() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(15.dp))
                                Text("Classic UI", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        IconButton(onClick = onRefreshTelemetry) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh telemetry", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onOpenSettings) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Open Settings", tint = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }

            // 2. Rounded Search Pill + Drag/Drop Hint
            item(key = "exp_search_pill") {
                Surface(
                    modifier = Modifier
                        .widthIn(max = 920.dp)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .clickable { onOpenSearch() },
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                        Text(
                            text = if (activeBundle != null) {
                                "Search classes, methods, strings & native symbols in ${activeBundle.displayName}…"
                            } else {
                                "Drop any APK, EXE, DLL, IPA, ELF, or Folder anywhere — or click + to analyze"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // 3. GitHub Release Auto-Updater Banner
            item(key = "exp_update_banner") {
                Box(modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth()) {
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

            // 4. Red/Accent Glass Hero Status Card
            item(key = "exp_hero_card") {
                Surface(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(26.dp),
                    color = Color.Transparent,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(heroGradient)
                            .padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(20.dp)
                        ) {
                            CxStorageRing(
                                fraction = if (memorySnapshot.jvmMaxMb > 0) memorySnapshot.jvmUsedMb.toFloat() / memorySnapshot.jvmMaxMb else 0.15f,
                                centerHeadline = "${memorySnapshot.jvmUsedMb} MB",
                                centerTitle = "JVM Heap",
                                centerSubtitle = "of ${memorySnapshot.jvmMaxMb} MB",
                                ringSize = 112.dp,
                                strokeWidth = 5.dp
                            )
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = activeBundle?.displayName ?: "Ready for Static Inspection",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = if (activeBundle != null) {
                                        "${activeBundle.primaryLanguage} • ${activeBundle.nodes.size} nodes • ${if (nativeCoreAvailable) "Rust Native Core ON" else "JVM Mode"}"
                                    } else {
                                        "Bounded read-only sandbox + contextual data-flow malware engine active"
                                    },
                                    color = Color.White.copy(alpha = 0.88f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = Color.White.copy(alpha = 0.18f),
                                        modifier = Modifier.clickable { onOpenRuntimeModal() }
                                    ) {
                                        Text(
                                            text = if (nativeCoreAvailable) "Rust JNI Active" else "JVM Engine",
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (activeScanReport == null) Color.White.copy(alpha = 0.16f)
                                        else when (activeScanReport.overallRiskLevel) {
                                            ThreatSeverity.CRITICAL, ThreatSeverity.HIGH -> AlertRose
                                            ThreatSeverity.MEDIUM -> SignalAmber
                                            else -> ProvenanceEmerald
                                        },
                                        modifier = Modifier.clickable { onOpenMalwareAnalysis() }
                                    ) {
                                        Text(
                                            text = if (activeScanReport == null) "Security Scan"
                                            else if (activeScanReport.confirmedMaliciousCount > 0) "${activeScanReport.confirmedMaliciousCount} Malicious"
                                            else activeScanReport.overallRiskLevel.label,
                                            color = Color.White,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Active progress card
            item(key = "exp_progress") {
                AnimatedVisibility(visible = progress !is AnalysisProgress.Idle) {
                    Surface(
                        modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f))
                    ) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            when (progress) {
                                is AnalysisProgress.Working -> {
                                    Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                                        Text(progress.stage, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                        TextButton(onClick = onCancelAnalysis) { Text("Cancel") }
                                    }
                                    LinearProgressIndicator(
                                        progress = { progress.fraction },
                                        modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(progress.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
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

            // 5. Two Featured Security Cards
            item(key = "exp_security_row") {
                Row(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DesktopFeatureTile(
                        title = "Malware Scanner",
                        subtitle = if (activeScanReport != null) {
                            "${activeScanReport.findings.size} indicator(s) • ${activeScanReport.overallRiskLevel.label}"
                        } else {
                            "Contextual source-to-sink threat engine"
                        },
                        icon = Icons.Rounded.Security,
                        tint = MaterialTheme.colorScheme.primary,
                        onClick = onOpenMalwareAnalysis,
                        modifier = Modifier.weight(1f)
                    )
                    DesktopFeatureTile(
                        title = "Security Sandbox",
                        subtitle = "Bounded static & dry-trace boundary",
                        icon = Icons.Rounded.Shield,
                        tint = ProvenanceEmerald,
                        onClick = onOpenSandboxSecurity,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 6. Bubbly Quick-Launch Grid
            item(key = "exp_quick_grid") {
                Surface(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Workbench & Tools",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DesktopSquircleTile("Device Files", Icons.Rounded.FolderOpen, CxTileOrange, { onOpenDeviceExplorer(DesktopDeviceCategory.ALL) }, Modifier.weight(1f))
                            DesktopSquircleTile("Downloads", Icons.Rounded.Archive, CxTileSkyBlue, onOpenDownloads, Modifier.weight(1f))
                            DesktopSquircleTile("Decompiler", Icons.Rounded.Code, MaterialTheme.colorScheme.primary, { onOpenDecompiler(ExplorerFilter.ALL) }, Modifier.weight(1f))
                            DesktopSquircleTile("Search Symbols", Icons.Rounded.Search, CxTileIndigo, onOpenSearch, Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DesktopSquircleTile("Malware Scan", Icons.Rounded.BugReport, CxTileCrimson, onOpenMalwareAnalysis, Modifier.weight(1f))
                            DesktopSquircleTile("Sandbox", Icons.Rounded.VerifiedUser, CxTileEmerald, onOpenSandboxSecurity, Modifier.weight(1f))
                            DesktopSquircleTile(".NET / PE", Icons.Rounded.Memory, CxTilePurple, { onOpenDeviceExplorer(DesktopDeviceCategory.DOTNET_PE) }, Modifier.weight(1f))
                            DesktopSquircleTile("iOS / IPA", Icons.Rounded.PhoneIphone, CxTileTeal, { onOpenDeviceExplorer(DesktopDeviceCategory.IOS_IPA) }, Modifier.weight(1f))
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            DesktopSquircleTile("Updates", Icons.Rounded.SystemUpdate, CxTileCobalt, onCheckUpdates, Modifier.weight(1f))
                            DesktopSquircleTile("Runtime Info", Icons.Rounded.Speed, CxTileAmber, onOpenRuntimeModal, Modifier.weight(1f))
                            DesktopSquircleTile("Clean Cache", Icons.Rounded.CleaningServices, CxTileSlate, onClearCaches, Modifier.weight(1f))
                            DesktopSquircleTile("Settings", Icons.Rounded.Settings, MaterialTheme.colorScheme.primary, onOpenSettings, Modifier.weight(1f))
                        }
                    }
                }
            }

            // 7. Recent Workspaces
            item(key = "exp_recent_header") {
                Row(
                    modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Recent Workspaces",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${recentProjects.size} saved",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (recentProjects.isEmpty()) {
                item(key = "exp_recent_empty") {
                    Surface(
                        modifier = Modifier.widthIn(max = 920.dp).fillMaxWidth().clickable { onOpenFileDialog() },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Column(
                            modifier = Modifier.padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text("No Desktop Workspaces Yet", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                            Text(
                                text = "Drag & drop any APK, .NET DLL/EXE, IPA, ELF, or click + to analyze and auto-scan.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(recentProjects, key = { it.projectId }) { proj ->
                    Surface(
                        modifier = Modifier
                            .widthIn(max = 920.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(18.dp))
                            .clickable { onSelectRecentProject(proj) },
                        shape = RoundedCornerShape(18.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            CxFolderIcon(folderColor = MaterialTheme.colorScheme.primary, iconSize = 36.dp)
                            Column(modifier = Modifier.weight(1f)) {
                                Text(proj.displayName, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    text = "${proj.primaryLanguage} • ${proj.classCount} items • ${formatBytes(proj.fileSizeBytes, fileSizeUnit)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { onDeleteRecentProject(proj) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Remove project", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }

        // 8. Floating Translucent Capsule Bottom Dock + Circular + FAB
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(32.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                shadowElevation = 10.dp
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(18.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DesktopDockItem("Home", Icons.Rounded.Home, true) {}
                    DesktopDockItem("Security", Icons.Rounded.Security, false, onOpenMalwareAnalysis)
                    DesktopDockItem("Files", Icons.Rounded.FolderOpen, false) { onOpenDeviceExplorer(DesktopDeviceCategory.ALL) }
                    DesktopDockItem("Settings", Icons.Rounded.Settings, false, onOpenSettings)
                }
            }
            FloatingActionButton(
                onClick = onOpenFileDialog,
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White,
                modifier = Modifier.size(54.dp)
            ) {
                Icon(Icons.Rounded.Add, contentDescription = "Open file to analyze")
            }
        }
    }
}

@Composable
private fun DesktopFeatureTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.clip(RoundedCornerShape(20.dp)).bounceClick(onClick = onClick),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, tint.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(tint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = title, tint = tint, modifier = Modifier.size(22.dp))
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun DesktopSquircleTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .bounceClick(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(tint.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = label, tint = tint, modifier = Modifier.size(22.dp))
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DesktopDockItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
