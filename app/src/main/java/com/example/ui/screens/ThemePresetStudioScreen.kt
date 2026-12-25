package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.editor.CodeEditorSettings
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.ThemePresetCodec
import com.example.ui.components.CxTopBar
import com.example.ui.theme.AppUiConfig
import com.example.ui.theme.ThemeDisplayMode

@Composable
fun ThemePresetStudioScreen(
    uiConfig: AppUiConfig,
    editorSettings: CodeEditorSettings,
    onApplyPreset: (CustomThemePreset) -> Unit,
    onSavePreset: (CustomThemePreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportPresetJson: (String) -> Boolean,
    onShowMessage: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler { onBack() }
    val context = LocalContext.current

    var presetName by remember { mutableStateOf("My ByteLab Theme") }
    var primaryHex by remember(uiConfig.customPrimaryHex, uiConfig.accentColor) {
        mutableStateOf(
            uiConfig.customPrimaryHex ?: String.format("#%06X", (uiConfig.accentColor.primaryDark and 0xFFFFFFL))
        )
    }
    var heroStartHex by remember(uiConfig.customHeroStartHex, uiConfig.accentColor) {
        mutableStateOf(
            uiConfig.customHeroStartHex ?: String.format("#%06X", (uiConfig.accentColor.heroStartLight and 0xFFFFFFL))
        )
    }
    var heroEndHex by remember(uiConfig.customHeroEndHex, uiConfig.accentColor) {
        mutableStateOf(
            uiConfig.customHeroEndHex ?: String.format("#%06X", (uiConfig.accentColor.heroEndLight and 0xFFFFFFL))
        )
    }
    var isDark by remember(uiConfig.themeMode) { mutableStateOf(uiConfig.themeMode != ThemeDisplayMode.LIGHT) }
    var selectedFont by remember(editorSettings.fontChoice) { mutableStateOf(editorSettings.fontChoice) }
    var importJsonText by remember { mutableStateOf("") }

    val previewPrimary = Color(ThemePresetCodec.parseColorLong(primaryHex, 0xFFEF3B3FL))
    val previewStart = Color(ThemePresetCodec.parseColorLong(heroStartHex, 0xFFB91015L))
    val previewEnd = Color(ThemePresetCodec.parseColorLong(heroEndHex, 0xFFE1272CL))

    fun currentDraftPreset(): CustomThemePreset = CustomThemePreset(
        id = "custom_${System.currentTimeMillis()}",
        name = presetName.trim().ifBlank { "Custom Preset" },
        isDark = isDark,
        primaryHex = ThemePresetCodec.normalizeHexColor(primaryHex) ?: "#EF3B3F",
        heroStartHex = ThemePresetCodec.normalizeHexColor(heroStartHex) ?: "#B91015",
        heroEndHex = ThemePresetCodec.normalizeHexColor(heroEndHex) ?: "#E1272C",
        codeFont = selectedFont,
        fontSizeSp = editorSettings.fontSizeSp,
        tabSize = editorSettings.tabSize,
        christmasEffectsEnabled = uiConfig.christmasThemeEnabled
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("theme_studio_screen")
    ) {
        CxTopBar(title = "Theme & Preset Studio", onBack = onBack)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "studio_custom_editor") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Brush.linearGradient(listOf(previewStart, previewEnd))),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(modifier = Modifier.size(22.dp).clip(CircleShape).background(previewPrimary))
                                Text(presetName.ifBlank { "Preview" }, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }

                        OutlinedTextField(
                            value = presetName,
                            onValueChange = { presetName = it },
                            label = { Text("Preset Name") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = primaryHex,
                                onValueChange = { primaryHex = it },
                                label = { Text("Accent #Hex") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = heroStartHex,
                                onValueChange = { heroStartHex = it },
                                label = { Text("Hero Start") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = heroEndHex,
                                onValueChange = { heroEndHex = it },
                                label = { Text("Hero End") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Text("Dark Canvas", fontWeight = FontWeight.Medium)
                            Switch(checked = isDark, onCheckedChange = { isDark = it })
                        }

                        Text("Code Font Family", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CodeFontChoice.entries.forEach { font ->
                                FilterChip(
                                    selected = selectedFont == font,
                                    onClick = { selectedFont = font },
                                    label = { Text(font.label) }
                                )
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onApplyPreset(currentDraftPreset()) },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Apply")
                            }
                            Button(
                                onClick = {
                                    val draft = currentDraftPreset()
                                    onSavePreset(draft)
                                    onApplyPreset(draft)
                                },
                                modifier = Modifier.weight(1f).height(48.dp)
                            ) {
                                Icon(Icons.Rounded.Save, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text("Save Preset")
                            }
                        }
                    }
                }
            }

            item(key = "studio_presets_heading") {
                Text("Saved & Built-in Presets (Cross-Platform JSON)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }

            val allPresets = uiConfig.savedThemePresets + ThemePresetCodec.builtInPresets
            items(allPresets, key = { it.id }) { preset ->
                val isUserPreset = uiConfig.savedThemePresets.any { it.id == preset.id }
                val swatch = Color(ThemePresetCodec.parseColorLong(preset.primaryHex))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { onApplyPreset(preset) },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(modifier = Modifier.size(28.dp).clip(CircleShape).background(swatch))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.name, fontWeight = FontWeight.SemiBold)
                            Text("${preset.primaryHex} • ${preset.codeFont.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = {
                            val jsonStr = ThemePresetCodec.exportPresetJson(preset)
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            cm?.setPrimaryClip(ClipData.newPlainText("ByteLab Preset", jsonStr))
                            onShowMessage("Copied '${preset.name}' JSON for Windows / Android sharing")
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy JSON preset")
                        }
                        if (isUserPreset) {
                            IconButton(onClick = { onDeletePreset(preset.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete preset")
                            }
                        }
                    }
                }
            }

            item(key = "studio_import_json") {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Import Shared Preset JSON", fontWeight = FontWeight.SemiBold)
                        OutlinedTextField(
                            value = importJsonText,
                            onValueChange = { importJsonText = it },
                            label = { Text("Paste ByteLab Theme JSON") },
                            minLines = 3,
                            maxLines = 6,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                if (onImportPresetJson(importJsonText)) {
                                    importJsonText = ""
                                }
                            },
                            enabled = importJsonText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth().height(48.dp)
                        ) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Import & Apply JSON Preset")
                        }
                    }
                }
            }
        }
    }
}
