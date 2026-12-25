package com.example.desktop.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.engine.CodeFontChoice
import com.example.core.engine.CustomThemePreset
import com.example.core.engine.ThemePresetCodec
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

@Composable
fun DesktopThemeStudioScreen(
    prefs: DesktopPreferences,
    onApplyPreset: (CustomThemePreset) -> Unit,
    onSavePreset: (CustomThemePreset) -> Unit,
    onDeletePreset: (String) -> Unit,
    onImportPresetJson: (String) -> Boolean,
    onToast: (String) -> Unit,
    onBack: () -> Unit
) {
    var presetName by remember { mutableStateOf("My Custom Preset") }
    var primaryHex by remember(prefs.customPrimaryHex, prefs.accentColor) {
        mutableStateOf(
            prefs.customPrimaryHex ?: String.format("#%06X", prefs.accentColor.primaryLight and 0xFFFFFFL)
        )
    }
    var heroStartHex by remember(prefs.customHeroStartHex, prefs.accentColor) {
        mutableStateOf(
            prefs.customHeroStartHex ?: String.format("#%06X", prefs.accentColor.heroStartLight and 0xFFFFFFL)
        )
    }
    var heroEndHex by remember(prefs.customHeroEndHex, prefs.accentColor) {
        mutableStateOf(
            prefs.customHeroEndHex ?: String.format("#%06X", prefs.accentColor.heroEndLight and 0xFFFFFFL)
        )
    }
    var darkMode by remember(prefs.themeMode) { mutableStateOf(prefs.themeMode != DesktopThemeMode.LIGHT) }
    var fontChoice by remember(prefs.editorSettings.fontChoice) { mutableStateOf(prefs.editorSettings.fontChoice) }
    var importJsonText by remember { mutableStateOf("") }

    val draftPreset = remember(presetName, primaryHex, heroStartHex, heroEndHex, darkMode, fontChoice) {
        CustomThemePreset(
            id = presetName.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").ifBlank { "custom" },
            name = presetName.trim().ifBlank { "Custom Theme" },
            isDark = darkMode,
            primaryHex = ThemePresetCodec.normalizeHexColor(primaryHex) ?: "#EF3B3F",
            heroStartHex = ThemePresetCodec.normalizeHexColor(heroStartHex) ?: "#42080D",
            heroEndHex = ThemePresetCodec.normalizeHexColor(heroEndHex) ?: "#8C1018",
            codeFont = fontChoice
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text("Theme & Preset Studio", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("Customize accent colors, code fonts, and shareable JSON theme presets.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            OutlinedButton(onClick = onBack) { Text("Back") }
        }

        LazyColumn(modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                val pColor = Color(ThemePresetCodec.parseColorLong(draftPreset.primaryHex))
                val hsColor = Color(ThemePresetCodec.parseColorLong(draftPreset.heroStartHex))
                val heColor = Color(ThemePresetCodec.parseColorLong(draftPreset.heroEndHex))
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(Brush.horizontalGradient(listOf(hsColor, heColor))),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Row(modifier = Modifier.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(modifier = Modifier.size(18.dp).clip(CircleShape).background(pColor))
                                Spacer(Modifier.width(10.dp))
                                Text("${draftPreset.name} • ${fontChoice.label}", color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(value = presetName, onValueChange = { presetName = it }, label = { Text("Preset Name") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = primaryHex, onValueChange = { primaryHex = it }, label = { Text("Accent Hex") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = heroStartHex, onValueChange = { heroStartHex = it }, label = { Text("Hero Start") }, singleLine = true, modifier = Modifier.weight(1f))
                            OutlinedTextField(value = heroEndHex, onValueChange = { heroEndHex = it }, label = { Text("Hero End") }, singleLine = true, modifier = Modifier.weight(1f))
                        }

                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Text("Dark Canvas", fontWeight = FontWeight.SemiBold)
                            Switch(checked = darkMode, onCheckedChange = { darkMode = it })
                        }

                        Row(modifier = Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            CodeFontChoice.entries.forEach { choice ->
                                FilterChip(
                                    selected = fontChoice == choice,
                                    onClick = { fontChoice = choice },
                                    label = { Text(choice.label) }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Button(onClick = { onApplyPreset(draftPreset); onToast("Applied ${draftPreset.name}") }) {
                                Icon(Icons.Rounded.Check, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Apply")
                            }
                            OutlinedButton(onClick = { onSavePreset(draftPreset); onToast("Saved ${draftPreset.name}") }) {
                                Icon(Icons.Rounded.Save, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Save Preset")
                            }
                            OutlinedButton(onClick = {
                                val json = ThemePresetCodec.exportPresetJson(draftPreset)
                                runCatching {
                                    Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(json), null)
                                }
                                onToast("Preset JSON copied to clipboard")
                            }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                                Spacer(Modifier.width(6.dp))
                                Text("Copy JSON")
                            }
                        }
                    }
                }
            }

            item { Text("Built-in & Saved Presets", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold) }
            val allPresets = ThemePresetCodec.builtInPresets + prefs.savedThemePresets
            items(allPresets, key = { it.id }) { preset ->
                val isBuiltIn = ThemePresetCodec.builtInPresets.any { it.id == preset.id }
                Surface(
                    modifier = Modifier.fillMaxWidth().clickable {
                        onApplyPreset(preset)
                        onToast("Applied ${preset.name}")
                    },
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color(ThemePresetCodec.parseColorLong(preset.primaryHex)))
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(preset.name, fontWeight = FontWeight.SemiBold)
                            Text("${if (preset.isDark) "Dark" else "Light"} • ${preset.codeFont.label}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (!isBuiltIn) {
                            IconButton(onClick = { onDeletePreset(preset.id) }) {
                                Icon(Icons.Outlined.DeleteOutline, contentDescription = "Delete preset")
                            }
                        }
                    }
                }
            }

            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Import Theme JSON", fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = importJsonText,
                            onValueChange = { importJsonText = it },
                            placeholder = { Text("Paste ByteLab Theme JSON…") },
                            minLines = 3,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(onClick = {
                            if (onImportPresetJson(importJsonText)) {
                                importJsonText = ""
                                onToast("Imported & applied preset")
                            } else {
                                onToast("Invalid theme JSON")
                            }
                        }) {
                            Icon(Icons.Rounded.FileDownload, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Import & Apply")
                        }
                    }
                }
            }
        }
    }
}
