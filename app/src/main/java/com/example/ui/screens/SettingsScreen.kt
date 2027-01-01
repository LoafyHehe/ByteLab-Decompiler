package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.BuildConfig
import com.example.R
import com.example.ui.theme.LocalHapticEnabled
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.editor.CodeEditorSettings
import com.example.core.engine.BackendType
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.HolidayThemePolicy
import com.example.core.integration.ShizukuAccessManager
import com.example.core.sandbox.SandboxConfig
import com.example.core.security.ScanSensitivity
import com.example.core.security.ThreatDatabaseModuleStats
import com.example.core.updater.GitHubReleaseInfo
import com.example.core.updater.GitHubUpdateManager
import com.example.core.updater.UpdateCheckState
import com.example.core.updater.UpdateHistoryEntry
import com.example.core.updater.UpdateSettings
import com.example.ui.components.CodeEditorSettingsDialog
import com.example.ui.components.CxTopBar
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.theme.AppUiConfig
import com.example.ui.theme.ByteLabAccentColor
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.ThemeDisplayMode
import com.example.ui.theme.UiInterfaceMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SettingsCategory(val label: String) {
    ALL("All"),
    APPEARANCE("Appearance"),
    ANALYSIS("Analysis"),
    SECURITY("Security"),
    STORAGE("Storage"),
    UPDATES("Updates"),
    ABOUT("About ByteLab")
}

@Composable
fun SettingsScreen(
    uiConfig: AppUiConfig,
    isDarkThemeResolved: Boolean,
    runtimeReport: RuntimeStatusReport,
    shizukuStatus: ShizukuAccessManager.Status,
    hasLastCrashLog: Boolean,
    sandboxConfig: SandboxConfig,
    sandboxAuditCount: Int,
    threatDbModules: List<ThreatDatabaseModuleStats>,
    threatDbRuleCount: Int,
    updateSettings: UpdateSettings,
    updateState: UpdateCheckState,
    updateHistory: List<UpdateHistoryEntry>,
    editorSettings: CodeEditorSettings,
    onBack: () -> Unit,
    onUpdateUiConfig: (AppUiConfig) -> Unit,
    @Suppress("UNUSED_PARAMETER")
    onSelectInterfaceMode: (UiInterfaceMode) -> Unit = {},
    onCycleFileSizeUnit: () -> Unit,
    onUpdateEditorSettings: (CodeEditorSettings) -> Unit,
    onOpenThemeStudio: () -> Unit = {},
    onUpdateSandboxConfig: (SandboxConfig) -> Unit,
    onOpenMalwareAnalysis: (Int) -> Unit,
    onOpenSandboxSecurity: () -> Unit,
    onOpenRuntimeDialog: () -> Unit,
    onRequestShizuku: () -> Unit,
    onClearCaches: () -> Unit,
    onOpenStorageAnalyzer: () -> Unit,
    onReloadThreatDb: () -> Unit,
    onViewCrashLog: () -> Unit,
    onUpdateUpdateSettings: (UpdateSettings) -> Unit,
    onCheckUpdates: () -> Unit,
    onDownloadUpdate: (GitHubReleaseInfo) -> Unit,
    onCancelUpdateDownload: () -> Unit,
    onDismissUpdateBanner: (String) -> Unit,
    onOpenReleasePage: (GitHubReleaseInfo) -> Unit,
    onExportVerifiedApk: (String, GitHubReleaseInfo) -> Unit,
    onOpenRepositoryUrl: () -> Unit,
    cachedReleaseInfo: GitHubReleaseInfo? = null,
    onExportDiagnostics: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }

    var activeCategory by remember { mutableStateOf(SettingsCategory.ALL) }
    var showEditorSettings by remember { mutableStateOf(false) }
    var showLicensesDialog by remember { mutableStateOf(false) }
    var showUpdateHistoryDialog by remember { mutableStateOf(false) }
    var showReleaseChangelogDialog by remember { mutableStateOf(false) }
    var showDynamicConsentDialog by remember { mutableStateOf(false) }

    if (showEditorSettings) {
        CodeEditorSettingsDialog(
            settings = editorSettings,
            onUpdateSettings = onUpdateEditorSettings,
            onDismiss = { showEditorSettings = false }
        )
    }

    if (showLicensesDialog) {
        AlertDialog(
            onDismissRequest = { showLicensesDialog = false },
            icon = { Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text("Credits & Open-Source Licenses") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("ByteLab Reverse-Engineering Workbench — GNU GPL v3 (2027)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
                    Text("Repository: ${GitHubUpdateManager.REPO_URL}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                    Text(
                        "• Android Jetpack Compose & Material 3 (Apache 2.0)\n" +
                            "• AndroidX Room, Navigation & Work/Coroutines (Apache 2.0)\n" +
                            "• Kotlin Serialization & Coroutines (Apache 2.0)\n" +
                            "• Shizuku API integration (MIT / Apache 2.0)\n" +
                            "• Dex2 / AXML / .NET PE / Mach-O / ELF / Rust Native Core\n" +
                            "• Modular Threat Knowledge Base (inert local rules, expandable)",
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
                Column(
                    modifier = Modifier.heightIn(max = 340.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (updateHistory.isEmpty()) {
                        Text("No update checks recorded yet.", style = MaterialTheme.typography.bodySmall)
                    } else {
                        updateHistory.forEach { item ->
                            Column {
                                Text(
                                    text = "${item.versionTag} • ${item.status}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (item.verified) ProvenanceEmerald else SignalAmber
                                )
                                Text(
                                    text = "${item.detail} (${fmt.format(Date(item.timestampMs))})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showUpdateHistoryDialog = false }) { Text("Close") } }
        )
    }

    if (showReleaseChangelogDialog) {
        val releasePreview = cachedReleaseInfo
        val shaNote = when (val st = updateState) {
            is UpdateCheckState.VerifiedReady ->
                "SHA-256 Verified: ${st.verification.sha256Computed.take(16)}... (signature ${if (st.verification.signatureMatched) "matched" else "unverified"})"
            is UpdateCheckState.VerificationRejected ->
                "Verification Rejected: ${st.verification.failureReason ?: "Failed"}"
            else ->
                releasePreview?.expectedSha256?.let { "Expected SHA-256: ${it.take(16)}..." }
                    ?: "SHA-256 & APK signing verification active"
        }
        AlertDialog(
            onDismissRequest = { showReleaseChangelogDialog = false },
            icon = { Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(releasePreview?.title ?: "ByteLab Release Notes") },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${releasePreview?.tagName ?: "v${BuildConfig.VERSION_NAME}"} • ${releasePreview?.publishedAt ?: "Current"}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = shaNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = ProvenanceEmerald
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text(
                        text = releasePreview?.changelogBody?.ifBlank { "No changelog details provided for this release." }
                            ?: "No changelog details cached yet. Check GitHub Releases to pull the latest notes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                if (releasePreview != null && releasePreview.htmlUrl.isNotBlank()) {
                    TextButton(onClick = {
                        showReleaseChangelogDialog = false
                        onOpenReleasePage(releasePreview)
                    }) {
                        Text("Open on GitHub")
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { showReleaseChangelogDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDynamicConsentDialog) {
        AlertDialog(
            onDismissRequest = { showDynamicConsentDialog = false },
            title = { Text("Authorize Disposable Dry-Trace?") },
            text = {
                Text(
                    "Dry-trace runs strictly as an unprivileged binder service (android:isolatedProcess=\"true\") with network disabled by default. Native binaries and APKs are never executed directly.",
                    style = MaterialTheme.typography.bodySmall
                )
            },
            confirmButton = {
                Button(onClick = {
                    showDynamicConsentDialog = false
                    onUpdateSandboxConfig(sandboxConfig.copy(dynamicAnalysisAuthorized = true))
                }) { Text("Authorize") }
            },
            dismissButton = {
                TextButton(onClick = { showDynamicConsentDialog = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        CxTopBar(title = "Settings", onBack = onBack)

        // Category Quick-Jump / Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SettingsCategory.entries.forEach { cat ->
                FilterChip(
                    selected = activeCategory == cat,
                    onClick = { activeCategory = cat },
                    label = { Text(cat.label) },
                    modifier = Modifier.testTag("settings_filter_${cat.name.lowercase()}")
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. APPEARANCE
            if (activeCategory == SettingsCategory.ALL || activeCategory == SettingsCategory.APPEARANCE) {
                SettingsGroupCard(
                    title = "Appearance",
                    icon = Icons.Rounded.Palette,
                    modifier = Modifier.testTag("settings_section_appearance")
                ) {
                    Text("Accent Color", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ByteLabAccentColor.entries.forEach { accent ->
                            val selected = uiConfig.accentColor == accent
                            val swatch = Color(if (isDarkThemeResolved) accent.primaryDark else accent.primaryLight)
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(12.dp))
                                    .clickable { onUpdateUiConfig(uiConfig.copy(accentColor = accent)) }
                                    .padding(6.dp)
                                    .testTag("settings_accent_${accent.name.lowercase()}")
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(swatch),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (selected) {
                                        Icon(Icons.Rounded.Check, contentDescription = "Selected ${accent.label}", tint = Color.White, modifier = Modifier.size(20.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(accent.label.substringBefore(" "), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Theme Mode", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ThemeDisplayMode.entries.forEach { mode ->
                            FilterChip(
                                selected = uiConfig.themeMode == mode,
                                onClick = { onUpdateUiConfig(uiConfig.copy(themeMode = mode)) },
                                label = { Text(mode.label.substringBefore(" ")) },
                                modifier = Modifier.weight(1f).testTag("settings_theme_${mode.name.lowercase()}")
                            )
                        }
                    }

                    val haptics = LocalHapticFeedback.current
                    val hapticsOn = LocalHapticEnabled.current

                    SettingsSwitchItem(
                        title = "Dark workbench theme",
                        subtitle = if (isDarkThemeResolved) "Obsidian dark theme active" else "Crisp light theme active",
                        checked = isDarkThemeResolved,
                        onCheckedChange = { enabled ->
                            if (hapticsOn) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onUpdateUiConfig(
                                uiConfig.copy(themeMode = if (enabled) ThemeDisplayMode.DARK else ThemeDisplayMode.LIGHT)
                            )
                        },
                        testTag = "settings_dark_theme"
                    )

                    SettingsSwitchItem(
                        title = "Compact Layout Density",
                        subtitle = "Tighter card padding & spacing across workbench, tool grid, and inspector",
                        checked = uiConfig.compactDensity,
                        onCheckedChange = { enabled ->
                            if (hapticsOn) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onUpdateUiConfig(uiConfig.copy(compactDensity = enabled))
                        },
                        testTag = "settings_compact_density"
                    )

                    SettingsSwitchItem(
                        title = "Frosted Glass Dock & Search Pill",
                        subtitle = "Translucent blur glassmorphism on bottom dock & search bar (toggle off if lagging)",
                        checked = uiConfig.glassmorphismEnabled,
                        onCheckedChange = { enabled ->
                            if (hapticsOn) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onUpdateUiConfig(uiConfig.copy(glassmorphismEnabled = enabled))
                        },
                        testTag = "settings_glassmorphism"
                    )

                    SettingsSwitchItem(
                        title = "Haptic Feedback",
                        subtitle = "Tactile taps when pinning projects, switching tabs, popping snow & toggling controls",
                        checked = uiConfig.hapticFeedbackEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onUpdateUiConfig(uiConfig.copy(hapticFeedbackEnabled = enabled))
                        },
                        testTag = "settings_haptics"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Text("Interface Style", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("settings_interface_locked"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f))
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = "ByteLab Workspace v0.0.2 (Active)",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "The redesigned workspace is now the permanent interface in v0.0.2+.",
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
                                selected = editorSettings.fontChoice == fontChoice,
                                onClick = { onUpdateEditorSettings(editorSettings.copy(fontChoice = fontChoice)) },
                                label = { Text(fontChoice.label) },
                                modifier = Modifier.testTag("settings_code_font_${fontChoice.id}")
                            )
                        }
                    }

                    SettingsClickableRow(
                        title = "Theme & Preset Studio",
                        subtitle = if (uiConfig.customPrimaryHex != null) {
                            "Custom Accent ${uiConfig.customPrimaryHex} • ${uiConfig.savedThemePresets.size} saved preset(s)"
                        } else {
                            "Custom hex accents, hero gradients & shareable JSON presets"
                        },
                        onClick = onOpenThemeStudio,
                        testTag = "settings_open_theme_studio"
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
                        SettingsSwitchItem(
                            title = "Christmas Holiday Theme",
                            subtitle = "Enable seasonal snow caps, snowfall & holiday lights automatically until Jan 1, 2027",
                            checked = uiConfig.christmasThemeEnabled,
                            onCheckedChange = { onUpdateUiConfig(uiConfig.copy(christmasThemeEnabled = it)) },
                            testTag = "settings_christmas_theme"
                        )
                        if (uiConfig.christmasThemeEnabled) {
                            SettingsSwitchItem(
                                title = "Falling Snowflakes & Snow Caps",
                                subtitle = "Animated snowfall across screens + snow drifts on Hero card, dock & + button",
                                checked = uiConfig.christmasSnowEnabled,
                                onCheckedChange = { onUpdateUiConfig(uiConfig.copy(christmasSnowEnabled = it)) },
                                testTag = "settings_christmas_snow"
                            )
                            SettingsSwitchItem(
                                title = "Twinkling Holiday Lights",
                                subtitle = "String light garland draped along the top workbench hero card",
                                checked = uiConfig.christmasLightsEnabled,
                                onCheckedChange = { onUpdateUiConfig(uiConfig.copy(christmasLightsEnabled = it)) },
                                testTag = "settings_christmas_lights"
                            )
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsSwitchItem(
                        title = "New Year 2027 Gold Theme",
                        subtitle = HolidayThemePolicy.NEW_YEAR_LABEL,
                        checked = uiConfig.newYearThemeEnabled,
                        onCheckedChange = { onUpdateUiConfig(uiConfig.copy(newYearThemeEnabled = it)) },
                        testTag = "settings_new_year_theme"
                    )
                    if (uiConfig.newYearThemeEnabled) {
                        SettingsSwitchItem(
                            title = "Preview New Year Theme Now",
                            subtitle = "Switch on the subtle gold palette & confetti early before Jan 1, 2027",
                            checked = uiConfig.newYearPreviewForced,
                            onCheckedChange = { onUpdateUiConfig(uiConfig.copy(newYearPreviewForced = it)) },
                            testTag = "settings_new_year_preview"
                        )
                        SettingsSwitchItem(
                            title = "Gold Confetti Overlay",
                            subtitle = "Subtle floating champagne & gold confetti across screens",
                            checked = uiConfig.newYearConfettiEnabled,
                            onCheckedChange = { onUpdateUiConfig(uiConfig.copy(newYearConfettiEnabled = it)) },
                            testTag = "settings_new_year_confetti"
                        )
                    }
                    SettingsSwitchItem(
                        title = "Live Scan & Memory Profiler Overlay",
                        subtitle = "Display live MB/s speed, cache hit rate, parse time & JVM heap overlay during scans",
                        checked = uiConfig.profilerOverlayEnabled,
                        onCheckedChange = { onUpdateUiConfig(uiConfig.copy(profilerOverlayEnabled = it)) },
                        testTag = "settings_profiler_overlay"
                    )

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SettingsClickableRow(
                        title = "File size unit",
                        subtitle = when (uiConfig.fileSizeUnit) {
                            "KB" -> "Kilobytes (KB)"
                            "MB" -> "Megabytes (MB)"
                            else -> "Automatic (B / KB / MB)"
                        },
                        onClick = onCycleFileSizeUnit,
                        testTag = "settings_file_unit"
                    )
                    SettingsClickableRow(
                        title = "Code & Text Editor Preferences",
                        subtitle = "${editorSettings.fontChoice.label} • ${editorSettings.fontSizeSp}sp • ${if (editorSettings.syntaxHighlighting) "Syntax ON" else "Syntax OFF"} • Tab ${editorSettings.tabSize}",
                        onClick = { showEditorSettings = true },
                        testTag = "settings_code_editor_row"
                    )
                }
            }

            // 2. ANALYSIS
            if (activeCategory == SettingsCategory.ALL || activeCategory == SettingsCategory.ANALYSIS) {
                SettingsGroupCard(
                    title = "Analysis",
                    icon = Icons.Rounded.Tune,
                    modifier = Modifier.testTag("settings_section_analysis")
                ) {
                    Text("Default Decompiler Backend", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(BackendType.JAVA, BackendType.KOTLIN, BackendType.SMALI, BackendType.DOTNET, BackendType.NATIVE_CPP).forEach { b ->
                            FilterChip(
                                selected = uiConfig.preferredDecompiler == b,
                                onClick = { onUpdateUiConfig(uiConfig.copy(preferredDecompiler = b)) },
                                label = { Text(b.displayName) }
                            )
                        }
                    }

                    SettingsSwitchItem(
                        title = "Automatic malware scanning",
                        subtitle = "Run contextual static & data-flow threat scan after importing or decompiling",
                        checked = uiConfig.autoMalwareScan,
                        onCheckedChange = { onUpdateUiConfig(uiConfig.copy(autoMalwareScan = it)) },
                        testTag = "settings_auto_malware_scan"
                    )

                    Text("Scan Sensitivity", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ScanSensitivity.entries.forEach { sens ->
                            FilterChip(
                                selected = uiConfig.scanSensitivity == sens,
                                onClick = { onUpdateUiConfig(uiConfig.copy(scanSensitivity = sens)) },
                                label = { Text(sens.name.lowercase().replaceFirstChar { it.uppercase() }) },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Text("Analysis Memory Cap", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(256, 512, 768).forEach { mb ->
                            FilterChip(
                                selected = uiConfig.maxAnalysisMemoryMb == mb,
                                onClick = { onUpdateUiConfig(uiConfig.copy(maxAnalysisMemoryMb = mb)) },
                                label = { Text("$mb MB") },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    SettingsClickableRow(
                        title = "Open Malware Analysis Center",
                        subtitle = "Inspect scan reports, data-flow traces, and scan history",
                        onClick = { onOpenMalwareAnalysis(0) },
                        testTag = "settings_open_malware"
                    )
                }
            }

            // 3. SECURITY
            if (activeCategory == SettingsCategory.ALL || activeCategory == SettingsCategory.SECURITY) {
                SettingsGroupCard(
                    title = "Security",
                    icon = Icons.Rounded.Shield,
                    modifier = Modifier.testTag("settings_section_security")
                ) {
                    SettingsClickableRow(
                        title = "Isolated Security Sandbox",
                        subtitle = "Protected boundaries, realistic OS limits & $sandboxAuditCount audit event(s)",
                        onClick = onOpenSandboxSecurity,
                        testTag = "settings_open_sandbox"
                    )
                    SettingsSwitchItem(
                        title = "Isolated process parsing",
                        subtitle = "Route container verification through android:isolatedProcess=\"true\"",
                        checked = sandboxConfig.useIsolatedProcess,
                        onCheckedChange = { onUpdateSandboxConfig(sandboxConfig.copy(useIsolatedProcess = it)) },
                        testTag = "settings_isolated_process"
                    )
                    SettingsSwitchItem(
                        title = "Block network in dynamic probes",
                        subtitle = "Deny outbound sockets by default during authorized dry-trace checks",
                        checked = sandboxConfig.dynamicBlockNetwork,
                        onCheckedChange = { onUpdateSandboxConfig(sandboxConfig.copy(dynamicBlockNetwork = it)) },
                        testTag = "settings_sandbox_block_net"
                    )
                    SettingsSwitchItem(
                        title = "Security notifications",
                        subtitle = "Show threat alerts in status notifications after automatic scans",
                        checked = sandboxConfig.securityNotificationsEnabled,
                        onCheckedChange = { onUpdateSandboxConfig(sandboxConfig.copy(securityNotificationsEnabled = it)) },
                        testTag = "settings_security_notifications"
                    )
                    SettingsSwitchItem(
                        title = "Authorize dynamic dry-trace",
                        subtitle = "Require explicit consent before running disposable trace verification",
                        checked = sandboxConfig.dynamicAnalysisAuthorized,
                        onCheckedChange = { enable ->
                            if (enable) showDynamicConsentDialog = true
                            else onUpdateSandboxConfig(sandboxConfig.copy(dynamicAnalysisAuthorized = false))
                        },
                        testTag = "settings_dynamic_auth"
                    )
                    SettingsClickableRow(
                        title = "Native core & runtime",
                        subtitle = "${if (runtimeReport.isDebugBuild) "Debug" else "Release"} • ${if (runtimeReport.nativeCoreLoaded) "Rust native core active" else "Kotlin fallback"}",
                        onClick = onOpenRuntimeDialog,
                        testTag = "settings_security_row"
                    )
                    SettingsClickableRow(
                        title = "Shizuku privileged access",
                        subtitle = shizukuStatus.label,
                        onClick = onRequestShizuku,
                        testTag = "settings_shizuku_row"
                    )
                    SettingsClickableRow(
                        title = "Previous crash log",
                        subtitle = if (hasLastCrashLog) "Tap to view and copy saved stack trace" else "No crashes recorded",
                        onClick = onViewCrashLog,
                        testTag = "settings_crash_log_row"
                    )
                    SettingsClickableRow(
                        title = "Export diagnostic bundle (.zip)",
                        subtitle = "Package runtime metrics, native core status, scan/update verification & crash log",
                        onClick = onExportDiagnostics,
                        testTag = "settings_export_diagnostics"
                    )
                }
            }

            // 4. STORAGE
            if (activeCategory == SettingsCategory.ALL || activeCategory == SettingsCategory.STORAGE) {
                SettingsGroupCard(
                    title = "Storage",
                    icon = Icons.Rounded.Storage,
                    modifier = Modifier.testTag("settings_section_storage")
                ) {
                    SettingsClickableRow(
                        title = "Clear temporary files & LRU cache",
                        subtitle = "Release LRU caches, spill files, staged updates & idle JADX handles",
                        onClick = onClearCaches,
                        testTag = "settings_clear_cache"
                    )
                    SettingsClickableRow(
                        title = "Device Storage Analyzer",
                        subtitle = "Inspect large artifacts, archives & temp clutter",
                        onClick = onOpenStorageAnalyzer,
                        testTag = "settings_storage_analyzer"
                    )
                    SettingsClickableRow(
                        title = "Threat Database (${threatDbRuleCount} rules / ${threatDbModules.size} modules)",
                        subtitle = "Streaming asset modules with 24-entry LRU cache — tap to browse rules",
                        onClick = { onOpenMalwareAnalysis(4) },
                        testTag = "settings_threat_db_browse"
                    )
                    OutlinedButton(
                        onClick = onReloadThreatDb,
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Re-Index Threat Database")
                    }
                }
            }

            // 5. UPDATES
            if (activeCategory == SettingsCategory.ALL || activeCategory == SettingsCategory.UPDATES) {
                SettingsGroupCard(
                    title = "Updates",
                    icon = Icons.Rounded.SystemUpdate,
                    modifier = Modifier.testTag("settings_section_updates")
                ) {
                    Text(
                        text = "Installed Version: v${BuildConfig.VERSION_NAME} (code ${BuildConfig.VERSION_CODE})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    UpdateAvailableBanner(
                        state = updateState,
                        onDownloadAndVerify = onDownloadUpdate,
                        onCancelDownload = onCancelUpdateDownload,
                        onDismiss = onDismissUpdateBanner,
                        onOpenReleasePage = onOpenReleasePage,
                        onExportVerifiedApk = onExportVerifiedApk
                    )
                    when (updateState) {
                        is UpdateCheckState.Checking -> Text("Checking GitHub Releases…", style = MaterialTheme.typography.bodySmall)
                        is UpdateCheckState.UpToDate -> Text("You are running the latest version (v${updateState.currentVersion}).", style = MaterialTheme.typography.bodySmall, color = ProvenanceEmerald)
                        is UpdateCheckState.Error -> Text(updateState.message, style = MaterialTheme.typography.bodySmall, color = SignalAmber)
                        else -> Unit
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onCheckUpdates,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("settings_check_updates")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Check GitHub")
                        }
                        OutlinedButton(
                            onClick = { showUpdateHistoryDialog = true },
                            modifier = Modifier.weight(1f).height(48.dp)
                        ) {
                            Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("History (${updateHistory.size})")
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { showReleaseChangelogDialog = true },
                            modifier = Modifier.weight(1f).height(48.dp).testTag("settings_release_changelog")
                        ) {
                            Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Release Changelog")
                        }
                        OutlinedButton(
                            onClick = onExportDiagnostics,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("settings_export_diagnostics_btn")
                        ) {
                            Icon(Icons.Rounded.BugReport, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Diagnostics ZIP")
                        }
                    }

                    SettingsSwitchItem(
                        title = "Automatic update checks",
                        subtitle = "Check GitHub Releases asynchronously when ByteLab opens",
                        checked = updateSettings.autoCheckOnLaunch,
                        onCheckedChange = { onUpdateUpdateSettings(updateSettings.copy(autoCheckOnLaunch = it)) },
                        testTag = "settings_auto_updates"
                    )
                    SettingsSwitchItem(
                        title = "Include pre-release builds",
                        subtitle = "Show beta/rc tags published on GitHub Releases",
                        checked = updateSettings.includePrereleases,
                        onCheckedChange = { onUpdateUpdateSettings(updateSettings.copy(includePrereleases = it)) },
                        testTag = "settings_prerelease_updates"
                    )
                    SettingsSwitchItem(
                        title = "Require SHA-256 & signature verification",
                        subtitle = "Verify checksum digest & APK signing identity match ByteLab before accepting downloads",
                        checked = updateSettings.requireChecksumVerification,
                        onCheckedChange = { onUpdateUpdateSettings(updateSettings.copy(requireChecksumVerification = it)) },
                        testTag = "settings_verify_updates"
                    )
                }
            }

            // 6. ABOUT BYTELAB
            if (activeCategory == SettingsCategory.ALL || activeCategory == SettingsCategory.ABOUT) {
                SettingsGroupCard(
                    title = "About ByteLab",
                    icon = Icons.Rounded.Info,
                    modifier = Modifier.testTag("settings_section_about")
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.bytelab_banner_v2),
                        contentDescription = "ByteLab Brand Banner",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(126.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    SettingsClickableRow(
                        title = "ByteLab v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                        subtitle = "Multi-architecture Android, .NET, iOS, ELF & archive reverse-engineering workbench",
                        onClick = { showLicensesDialog = true },
                        testTag = "settings_about_row"
                    )
                    SettingsClickableRow(
                        title = "GitHub Repository",
                        subtitle = GitHubUpdateManager.REPO_URL,
                        onClick = onOpenRepositoryUrl,
                        testTag = "settings_github_repo_row"
                    )
                    SettingsClickableRow(
                        title = "Credits & Open-Source Licenses",
                        subtitle = "GNU GPL v3 (2027) • Jetpack Compose, Rust Core, C++20, Zig, Room",
                        onClick = { showLicensesDialog = true },
                        testTag = "settings_licenses_row"
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsGroupCard(
    title: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            content()
        }
    }
}

@Composable
private fun SettingsClickableRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp)
            .testTag(testTag)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsSwitchItem(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
