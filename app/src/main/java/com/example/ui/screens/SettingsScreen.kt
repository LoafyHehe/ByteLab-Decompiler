package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.BuildConfig
import com.example.core.diagnostics.RuntimeStatusReport
import com.example.core.editor.CodeEditorSettings
import com.example.core.integration.ShizukuAccessManager
import com.example.ui.components.CodeEditorSettingsDialog
import com.example.ui.components.CxTopBar
import com.example.ui.components.bounceClick

/**
 * CX File Explorer-inspired flat Settings screen with blue section headers and hairline dividers.
 */
@Composable
fun SettingsScreen(
    isDarkTheme: Boolean,
    fileSizeUnit: String,
    runtimeReport: RuntimeStatusReport,
    shizukuStatus: ShizukuAccessManager.Status,
    hasLastCrashLog: Boolean,
    onBack: () -> Unit,
    onToggleDarkTheme: (Boolean) -> Unit,
    onCycleFileSizeUnit: () -> Unit,
    onOpenRuntimeDialog: () -> Unit,
    onRequestShizuku: () -> Unit,
    onClearCaches: () -> Unit,
    onViewCrashLog: () -> Unit,
    editorSettings: CodeEditorSettings = CodeEditorSettings(),
    onUpdateEditorSettings: (CodeEditorSettings) -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    var showEditorSettings by remember { mutableStateOf(false) }

    if (showEditorSettings) {
        CodeEditorSettingsDialog(
            settings = editorSettings,
            onUpdateSettings = onUpdateEditorSettings,
            onDismiss = { showEditorSettings = false }
        )
    }

    Column(modifier = modifier.fillMaxSize()) {
        CxTopBar(title = "Settings", onBack = onBack)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            SettingsSectionHeader("Display")
            SettingsRow(
                title = "File size unit",
                subtitle = when (fileSizeUnit) {
                    "KB" -> "Kilobytes (KB)"
                    "MB" -> "Megabytes (MB)"
                    else -> "Automatic (B / KB / MB)"
                },
                onClick = onCycleFileSizeUnit,
                testTag = "settings_file_unit"
            )
            SettingsCheckboxRow(
                title = "Dark workbench theme",
                subtitle = if (isDarkTheme) "Dark slate code theme active" else "CX crisp light theme active",
                checked = isDarkTheme,
                onCheckedChange = onToggleDarkTheme,
                testTag = "settings_dark_theme"
            )

            SettingsDivider()
            SettingsSectionHeader("Code Editor")
            SettingsRow(
                title = "Text & Code Editor Preferences",
                subtitle = buildString {
                    append(if (editorSettings.syntaxHighlighting) "Syntax ON" else "Syntax OFF")
                    append(" • ")
                    append(if (editorSettings.showLineNumbers) "Line # ON" else "Line # OFF")
                    append(" • ${editorSettings.fontSizeSp}sp • Tab ${editorSettings.tabSize}")
                },
                onClick = { showEditorSettings = true },
                testTag = "settings_code_editor_row"
            )

            SettingsDivider()
            SettingsSectionHeader("Storage & Cache")
            SettingsRow(
                title = "Temporary files",
                subtitle = "Clear LRU caches, spill files, and idle JADX handles",
                onClick = onClearCaches,
                testTag = "settings_clear_cache"
            )

            SettingsDivider()
            SettingsSectionHeader("Runtime & Native")
            SettingsRow(
                title = "Native core & runtime",
                subtitle = "${if (runtimeReport.isDebugBuild) "Debug" else "Release"} • ${if (runtimeReport.nativeCoreLoaded) "Rust native core active" else "Kotlin fallback"}",
                onClick = onOpenRuntimeDialog,
                testTag = "settings_security_row"
            )
            SettingsRow(
                title = "Shizuku privileged access",
                subtitle = shizukuStatus.label,
                onClick = onRequestShizuku,
                testTag = "settings_shizuku_row"
            )

            SettingsDivider()
            SettingsSectionHeader("Diagnostics")
            SettingsRow(
                title = "Previous crash log",
                subtitle = if (hasLastCrashLog) "Tap to view and copy saved stack trace" else "No crashes recorded",
                onClick = onViewCrashLog,
                testTag = "settings_crash_log_row"
            )

            SettingsDivider()
            SettingsSectionHeader("About")
            SettingsRow(
                title = "About ByteLab",
                subtitle = "Version ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) • Multi-backend reconstruction engine",
                onClick = {},
                testTag = "settings_about_row"
            )
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontSize = 14.sp,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .bounceClick(pressedScale = 0.97f, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontSize = 16.sp,
            fontWeight = FontWeight.Normal,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SettingsCheckboxRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(testTag)
            .bounceClick(pressedScale = 0.97f) { onCheckedChange(!checked) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontSize = 16.sp,
                fontWeight = FontWeight.Normal,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
        )
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
}
