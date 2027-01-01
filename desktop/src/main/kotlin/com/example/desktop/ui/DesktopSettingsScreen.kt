package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.engine.BackendType
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.HolidayThemePolicy
import com.example.core.sandbox.SandboxConfig
import com.example.core.security.ScanSensitivity
import com.example.core.security.ThreatDatabaseModuleStats
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.UpdateCheckState
import com.example.core.updater.UpdateHistoryEntry
import com.example.core.updater.UpdateSettings
import com.example.desktop.DesktopGitHubUpdater
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class DesktopSettingsCategory(val label: String) {
    ALL("All"),
    APPEARANCE("Appearance"),
    ANALYSIS("Analysis"),
    SECURITY("Security"),
    STORAGE("Storage"),
    UPDATES("Updates"),
    ABOUT("About ByteLab")
}

@Composable
fun DesktopSettingsScreen(
    prefs: DesktopPreferences,
    isDarkResolved: Boolean,
    sandboxConfig: SandboxConfig,
    sandboxAuditCount: Int,
    threatDbModules: List<ThreatDatabaseModuleStats>,
    threatDbRuleCount: Int,
    updateSettings: UpdateSettings,
    updateState: UpdateCheckState,
    updateHistory: List<UpdateHistoryEntry>,
    onBack: () -> Unit,
    onUpdatePrefs: (DesktopPreferences) -> Unit,
    onUpdateSandboxConfig: (SandboxConfig) -> Unit,
    onOpenMalwareAnalysis: (Int) -> Unit,
    onOpenSandboxSecurity: () -> Unit,
    onOpenRuntimeModal: () -> Unit,
    onClearCaches: () -> Unit,
    onReloadThreatDb: () -> Unit,
    onUpdateUpdateSettings: (UpdateSettings) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onDismissUpdateBanner: (String) -> Unit,
    onOpenVerifiedFolder: (String) -> Unit,
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit,
    onOpenRepositoryUrl: () -> Unit,
    onOpenThemeStudio: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var activeCategory by remember { mutableStateOf(DesktopSettingsCategory.ALL) }
    var showEditorDialog by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showUpdateHistoryDialog by remember { mutableStateOf(false) }
    var showConsentDialog by remember { mutableStateOf(false) }

    if (showEditorDialog) {
        DesktopEditorPreferencesDialog(
            settings = prefs.editorSettings,
            onUpdate = { ed -> onUpdatePrefs(prefs.copy(editorSettings = ed)) },
            onDismiss = { showEditorDialog = false }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            icon = { Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Credits & Open-Source Licenses") },
            text = {
                Column(modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("ByteLab Desktop Workbench — GNU GPL v3 (2027)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                    Text("Repository: ${DesktopGitHubUpdater.REPO_URL}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "• JetBrains Compose Multiplatform & Material 3 (Apache 2.0)\n" +
                            "• Kotlin Serialization & Coroutines (Apache 2.0)\n" +
                            "• JADX / CFR / Dexlib2 / PE / ELF / Rust Native Core\n" +
                            "• Modular Threat Knowledge Base (streaming local modules)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showLicensesDialog = false }) { Text("Close") } }
        )
    }

    if (showUpdateHistoryDialog) {
        val fmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()) }
        AlertDialog(
            onDismissRequest = { showUpdateHistoryDialog = false },
            icon = { Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Update Check & Release History") },
            text = {
                Column(modifier = Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (updateHistory.isEmpty()) {
                        Text("No update checks recorded yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        updateHistory.forEach { item ->
                            Column {
                                Text("${item.versionTag} • ${item.status}", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = if (item.verified) ProvenanceEmerald else SignalAmber)
                                Text("${item.detail} (${fmt.format(Date(item.timestampMs))})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showUpdateHistoryDialog = false }) { Text("Close") } }
        )
    }

    if (showConsentDialog) {
        AlertDialog(
            onDismissRequest = { showConsentDialog = false },
            title = { Text("Authorize Disposable Dry-Trace?") },
            text = {
                Text(
                    "Enables bounded read-only behavioral dry-trace probes with network policy blocked. Native binaries and APKs are never executed directly on Desktop.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(onClick = {
                    showConsentDialog = false
                    onUpdateSandboxConfig(sandboxConfig.copy(dynamicAnalysisAuthorized = true))
                }) { Text("Authorize") }
            },
            dismissButton = { TextButton(onClick = { showConsentDialog = false }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(title = "Settings", onBack = onBack)

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DesktopSettingsCategory.entries.forEach { cat ->
                FilterChip(
                    selected = activeCategory == cat,
                    onClick = { activeCategory = cat },
                    label = { Text(cat.label) }
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            if (activeCategory == DesktopSettingsCategory.ALL || activeCategory == DesktopSettingsCategory.APPEARANCE) {
                DesktopSettingsGroup("Appearance", Icons.Rounded.Palette) {
                    Text("Accent Color", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ByteLabDesktopAccent.entries.forEach { accent ->
                            val selected = prefs.accentColor == accent
                            val swatch = Color(if (isDarkResolved) accent.primaryDark else accent.primaryLight)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onUpdatePrefs(prefs.copy(accentColor = accent)) }
                                    .padding(6.dp)
                            ) {
                                Box(
                                    modifier = Modifier.size(36.dp).clip(CircleShape).background(swatch),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(accent.label.substringBefore(" "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Theme Mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DesktopThemeMode.entries.forEach { mode ->
                            FilterChip(
                                selected = prefs.themeMode == mode,
                                onClick = {
                                    onUpdatePrefs(prefs.copy(themeMode = mode, darkTheme = mode == DesktopThemeMode.DARK))
                                },
                                label = { Text(mode.label) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    DesktopSettingsSwitch(
                        title = "Compact Layout Density",
                        subtitle = "Tighter card padding & spacing across workbench, tools grid, and code inspector",
                        checked = prefs.compactDensity,
                        onCheckedChange = { onUpdatePrefs(prefs.copy(compactDensity = it)) }
                    )

                    DesktopSettingsSwitch(
                        title = "Frosted Glass Dock & Search Pill",
                        subtitle = "Translucent blur glassmorphism on bottom dock & search bar (toggle off if lagging)",
                        checked = prefs.glassmorphismEnabled,
                        onCheckedChange = { onUpdatePrefs(prefs.copy(glassmorphismEnabled = it)) }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Interface Style", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "ByteLab Workspace v$DESKTOP_APP_VERSION (Active)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "The redesigned workspace is permanently enabled starting in v0.0.2.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Code Editor Font", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CodeFontChoice.entries.forEach { fontChoice ->
                            FilterChip(
                                selected = prefs.editorSettings.fontChoice == fontChoice,
                                onClick = {
                                    onUpdatePrefs(prefs.copy(editorSettings = prefs.editorSettings.copy(fontChoice = fontChoice)))
                                },
                                label = { Text(fontChoice.label) }
                            )
                        }
                    }

                    DesktopSettingsRow(
                        title = "Theme & Preset Studio",
                        subtitle = if (prefs.customPrimaryHex != null) {
                            "Custom Accent ${prefs.customPrimaryHex} • ${prefs.savedThemePresets.size} saved preset(s)"
                        } else {
                            "Custom hex accent colors, hero gradients & JSON presets"
                        },
                        onClick = onOpenThemeStudio
                    )

                    if (HolidayThemePolicy.isChristmasSeasonAvailable()) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.AcUnit, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                            Text(
                                text = "Holiday Edition • ${HolidayThemePolicy.EXPIRATION_LABEL}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        DesktopSettingsSwitch(
                            title = "Christmas Holiday Theme",
                            subtitle = "Snow caps, falling snowflakes & lights garland (auto-expires Jan 1, 2027)",
                            checked = prefs.christmasThemeEnabled,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(christmasThemeEnabled = it)) }
                        )
                        if (prefs.christmasThemeEnabled) {
                            DesktopSettingsSwitch(
                                title = "Falling Snowflakes & Snow Caps",
                                subtitle = "Animated snowfall + snow drifts resting on Hero card, dock & + button",
                                checked = prefs.christmasSnowEnabled,
                                onCheckedChange = { onUpdatePrefs(prefs.copy(christmasSnowEnabled = it)) }
                            )
                            DesktopSettingsSwitch(
                                title = "Twinkling Holiday Lights",
                                subtitle = "String light garland on top of the workbench hero card",
                                checked = prefs.christmasLightsEnabled,
                                onCheckedChange = { onUpdatePrefs(prefs.copy(christmasLightsEnabled = it)) }
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DesktopSettingsSwitch(
                        title = "New Year 2027 Gold Theme",
                        subtitle = HolidayThemePolicy.NEW_YEAR_LABEL,
                        checked = prefs.newYearThemeEnabled,
                        onCheckedChange = { onUpdatePrefs(prefs.copy(newYearThemeEnabled = it)) }
                    )
                    if (prefs.newYearThemeEnabled) {
                        DesktopSettingsSwitch(
                            title = "Preview New Year Theme Now",
                            subtitle = "Enable gold accents & confetti early before Jan 1, 2027",
                            checked = prefs.newYearPreviewForced,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(newYearPreviewForced = it)) }
                        )
                        DesktopSettingsSwitch(
                            title = "Gold Confetti Overlay",
                            subtitle = "Subtle floating champagne & gold confetti across Desktop",
                            checked = prefs.newYearConfettiEnabled,
                            onCheckedChange = { onUpdatePrefs(prefs.copy(newYearConfettiEnabled = it)) }
                        )
                    }
                    DesktopSettingsSwitch(
                        title = "Live Scan & Memory Profiler Overlay",
                        subtitle = "Show throughput, cache hits, and JVM heap usage during scans",
                        checked = prefs.profilerOverlayEnabled,
                        onCheckedChange = { onUpdatePrefs(prefs.copy(profilerOverlayEnabled = it)) }
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    DesktopSettingsRow(
                        title = "Code & Text Editor Preferences",
                        subtitle = "${prefs.editorSettings.fontChoice.label} • ${prefs.editorSettings.fontSizeSp}sp • ${if (prefs.editorSettings.syntaxHighlighting) "Syntax ON" else "Syntax OFF"} • Tab ${prefs.editorSettings.tabSize}",
                        onClick = { showEditorDialog = true }
                    )
                    DesktopSettingsRow(
                        title = "File Size Unit",
                        subtitle = when (prefs.fileSizeUnit) {
                            "KB" -> "Kilobytes (KB)"
                            "MB" -> "Megabytes (MB)"
                            else -> "Automatic (B / KB / MB)"
                        },
                        onClick = {
                            val next = when (prefs.fileSizeUnit) {
                                "AUTO" -> "KB"
                                "KB" -> "MB"
                                else -> "AUTO"
                            }
                            onUpdatePrefs(prefs.copy(fileSizeUnit = next))
                        }
                    )
                }
            }

            if (activeCategory == DesktopSettingsCategory.ALL || activeCategory == DesktopSettingsCategory.ANALYSIS) {
                DesktopSettingsGroup("Analysis", Icons.Rounded.Tune) {
                    Text("Default Decompiler Backend", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(BackendType.JAVA, BackendType.KOTLIN, BackendType.SMALI, BackendType.DOTNET, BackendType.NATIVE_CPP).forEach { b ->
                            FilterChip(
                                selected = prefs.preferredDecompiler == b,
                                onClick = { onUpdatePrefs(prefs.copy(preferredDecompiler = b)) },
                                label = { Text(b.displayName) }
                            )
                        }
                    }
                    DesktopSettingsSwitch(
                        title = "Automatic malware scanning",
                        subtitle = "Run contextual source-to-sink threat scan after opening or analyzing files",
                        checked = prefs.autoMalwareScan,
                        onCheckedChange = { onUpdatePrefs(prefs.copy(autoMalwareScan = it)) }
                    )
                    Text("Scan Sensitivity", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ScanSensitivity.entries.forEach { sens ->
                            FilterChip(
                                selected = prefs.scanSensitivity == sens,
                                onClick = { onUpdatePrefs(prefs.copy(scanSensitivity = sens)) },
                                label = { Text(sens.label.substringBefore(" ")) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                    DesktopSettingsRow(
                        title = "Open Malware Analysis & History",
                        subtitle = "View scan reports, data-flow traces & rule database",
                        onClick = { onOpenMalwareAnalysis(0) }
                    )
                }
            }

            if (activeCategory == DesktopSettingsCategory.ALL || activeCategory == DesktopSettingsCategory.SECURITY) {
                DesktopSettingsGroup("Security", Icons.Rounded.Security) {
                    DesktopSettingsSwitch(
                        title = "Strict container & zip-bomb limits",
                        subtitle = "Block ../ traversal, >${sandboxConfig.maxSingleEntryMb}MB entries & malformed headers",
                        checked = sandboxConfig.strictResourceLimits,
                        onCheckedChange = { onUpdateSandboxConfig(sandboxConfig.copy(strictResourceLimits = it)) }
                    )
                    DesktopSettingsSwitch(
                        title = "Authorize Disposable Dry-Trace",
                        subtitle = "Explicit opt-in required for behavioral dry-trace probes",
                        checked = sandboxConfig.dynamicAnalysisAuthorized,
                        onCheckedChange = { en ->
                            if (en) showConsentDialog = true
                            else onUpdateSandboxConfig(sandboxConfig.copy(dynamicAnalysisAuthorized = false))
                        }
                    )
                    DesktopSettingsSwitch(
                        title = "Block outbound network in dry-trace",
                        subtitle = "Restrict outbound connections during behavioral trace probes",
                        checked = sandboxConfig.dynamicBlockNetwork,
                        onCheckedChange = { onUpdateSandboxConfig(sandboxConfig.copy(dynamicBlockNetwork = it)) }
                    )
                    DesktopSettingsRow(
                        title = "Isolated Sandbox Console & Audit Trail",
                        subtitle = "$sandboxAuditCount event(s) logged • Inspect boundaries & realistic limitations",
                        onClick = onOpenSandboxSecurity
                    )
                }
            }

            if (activeCategory == DesktopSettingsCategory.ALL || activeCategory == DesktopSettingsCategory.STORAGE) {
                DesktopSettingsGroup("Storage", Icons.Rounded.Storage) {
                    DesktopSettingsRow(
                        title = "Clear LRU & Extracted Media Cache",
                        subtitle = "Free temporary workspace & preview buffers immediately",
                        onClick = onClearCaches
                    )
                    DesktopSettingsRow(
                        title = "Runtime & Memory Diagnostics",
                        subtitle = "Inspect JVM heap footprint, Rust JNI core status & cache hits",
                        onClick = onOpenRuntimeModal
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Threat Reference Database", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text("${threatDbModules.size} modules • $threatDbRuleCount rules (streaming index)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = onReloadThreatDb) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Re-index Threat DB", tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    OutlinedButton(onClick = { onOpenMalwareAnalysis(2) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Browse Modular Threat DB (${threatDbModules.size} files)")
                    }
                }
            }

            if (activeCategory == DesktopSettingsCategory.ALL || activeCategory == DesktopSettingsCategory.UPDATES) {
                DesktopSettingsGroup("Updates (GitHub Releases)", Icons.Rounded.SystemUpdate) {
                    Text("Installed Version: ByteLab v$DESKTOP_APP_VERSION (Desktop)", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold)
                    DesktopSettingsSwitch(
                        title = "Automatic update checks on launch",
                        subtitle = "Non-blocking HTTPS check against ${DesktopGitHubUpdater.REPO_OWNER}/${DesktopGitHubUpdater.REPO_NAME}",
                        checked = updateSettings.autoCheckOnLaunch,
                        onCheckedChange = { onUpdateUpdateSettings(updateSettings.copy(autoCheckOnLaunch = it)) }
                    )
                    DesktopSettingsSwitch(
                        title = "Require SHA-256 verification",
                        subtitle = "Reject packages missing valid SHA-256 digest matching",
                        checked = updateSettings.requireChecksumVerification,
                        onCheckedChange = { onUpdateUpdateSettings(updateSettings.copy(requireChecksumVerification = it)) }
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onCheckUpdates, modifier = Modifier.weight(1f)) { Text("Check for Updates") }
                        OutlinedButton(onClick = { showUpdateHistoryDialog = true }, modifier = Modifier.weight(1f)) { Text("Update History") }
                    }
                    if (updateState is UpdateCheckState.Checking) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.primary)
                    } else if (updateState is UpdateCheckState.UpToDate) {
                        Text("ByteLab v${updateState.currentVersion} is up to date.", style = MaterialTheme.typography.bodySmall, color = ProvenanceEmerald)
                    } else if (updateState is UpdateCheckState.Error) {
                        Text(updateState.message, style = MaterialTheme.typography.bodySmall, color = AlertRose)
                    }
                    DesktopUpdateBanner(
                        state = updateState,
                        onOpenChangelog = { onOpenReleasePage(it) },
                        onDownload = onDownloadUpdate,
                        onCancelDownload = onCancelUpdateDownload,
                        onDismissBanner = onDismissUpdateBanner,
                        onOpenVerifiedFolder = onOpenVerifiedFolder,
                        onOpenReleasePage = onOpenReleasePage
                    )
                }
            }

            if (activeCategory == DesktopSettingsCategory.ALL || activeCategory == DesktopSettingsCategory.ABOUT) {
                DesktopSettingsGroup("About ByteLab", Icons.Rounded.Info) {
                    val bannerBmp = loadDesktopResourceBitmap("icons/bytelab_banner_v2.png")
                    if (bannerBmp != null) {
                        Image(
                            bitmap = bannerBmp,
                            contentDescription = "ByteLab branding banner",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxWidth().height(128.dp).clip(RoundedCornerShape(14.dp))
                        )
                    }
                    Text("ByteLab Desktop v$DESKTOP_APP_VERSION", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Explore binaries, reconstruct source, and analyze threats with contextual data-flow tracing and bounded inspection.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onOpenRepositoryUrl, modifier = Modifier.weight(1f)) {
                            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                            Text(" GitHub Repo")
                        }
                        OutlinedButton(onClick = { showLicensesDialog = true }, modifier = Modifier.weight(1f)) {
                            Text("Credits & Licenses")
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun DesktopEditorPreferencesDialog(
    settings: DesktopCodeEditorSettings,
    onUpdate: (DesktopCodeEditorSettings) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Code & Text Editor Preferences", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                DesktopSettingsSwitch(
                    title = "Syntax highlighting",
                    subtitle = "Colorize keywords, types, comments, and literals",
                    checked = settings.syntaxHighlighting,
                    onCheckedChange = { onUpdate(settings.copy(syntaxHighlighting = it)) }
                )
                DesktopSettingsSwitch(
                    title = "Show line numbers",
                    subtitle = "Display line gutter along code viewer",
                    checked = settings.showLineNumbers,
                    onCheckedChange = { onUpdate(settings.copy(showLineNumbers = it)) }
                )
                DesktopSettingsSwitch(
                    title = "Word wrap by default",
                    subtitle = "Wrap long source lines inside the inspector viewport",
                    checked = settings.wordWrap,
                    onCheckedChange = { onUpdate(settings.copy(wordWrap = it)) }
                )
                Text("Font Family", style = MaterialTheme.typography.labelMedium)
                Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CodeFontChoice.entries.forEach { fc ->
                        FilterChip(
                            selected = settings.fontChoice == fc,
                            onClick = { onUpdate(settings.copy(fontChoice = fc)) },
                            label = { Text(fc.label) }
                        )
                    }
                }
                Text("Font Size: ${settings.fontSizeSp}sp", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(11, 13, 15, 18).forEach { sz ->
                        FilterChip(
                            selected = settings.fontSizeSp == sz,
                            onClick = { onUpdate(settings.copy(fontSizeSp = sz)) },
                            label = { Text("${sz}sp") }
                        )
                    }
                }
                Text("Tab Width: ${settings.tabSize} spaces", style = MaterialTheme.typography.labelMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(2, 4, 8).forEach { t ->
                        FilterChip(
                            selected = settings.tabSize == t,
                            onClick = { onUpdate(settings.copy(tabSize = t)) },
                            label = { Text("$t sp") }
                        )
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun DesktopSettingsGroup(
    title: String,
    icon: ImageVector,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.widthIn(max = 960.dp).fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            content()
        }
    }
}

@Composable
private fun DesktopSettingsSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}

@Composable
private fun DesktopSettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
