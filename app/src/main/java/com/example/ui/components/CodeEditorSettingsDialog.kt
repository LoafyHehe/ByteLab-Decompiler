package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.core.editor.CodeEditorSettings
import com.example.core.editor.CodeSyntaxTheme
import com.example.core.editor.EditorColorTheme
import com.example.core.engine.CodeFontChoice

/**
 * Shared settings dialog for configuring ByteLab's native Kotlin Code Editor.
 * Accessible directly inside the editor toolbar and from ByteLab's Settings screen.
 */
@Composable
fun CodeEditorSettingsDialog(
    settings: CodeEditorSettings,
    onUpdateSettings: (CodeEditorSettings) -> Unit,
    onResetDefaults: () -> Unit = { onUpdateSettings(CodeEditorSettings()) },
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Code Editor Settings") },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Appearance & Rendering",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    EditorColorTheme.entries.forEach { themeOpt ->
                        FilterChip(
                            selected = settings.theme == themeOpt,
                            onClick = { onUpdateSettings(settings.copy(theme = themeOpt)) },
                            label = { Text(themeOpt.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("editor_theme_${themeOpt.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "Syntax Highlight Palette",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CodeSyntaxTheme.entries.forEach { palette ->
                        FilterChip(
                            selected = settings.syntaxTheme == palette,
                            onClick = { onUpdateSettings(settings.copy(syntaxTheme = palette)) },
                            label = { Text(palette.displayName, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("editor_syntax_theme_${palette.name.lowercase()}")
                        )
                    }
                }

                Text(
                    text = "Code Font Family",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CodeFontChoice.entries.forEach { fontOpt ->
                        FilterChip(
                            selected = settings.fontChoice == fontOpt,
                            onClick = { onUpdateSettings(settings.copy(fontChoice = fontOpt)) },
                            label = { Text(fontOpt.label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("editor_font_${fontOpt.id}")
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Font Size", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Text("${settings.fontSizeSp} sp monospace", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                onUpdateSettings(settings.copy(fontSizeSp = (settings.fontSizeSp - 1).coerceAtLeast(9)))
                            },
                            modifier = Modifier.testTag("editor_setting_font_minus")
                        ) {
                            Icon(Icons.Rounded.Remove, contentDescription = "Decrease font size")
                        }
                        Text("${settings.fontSizeSp}sp", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 4.dp))
                        IconButton(
                            onClick = {
                                onUpdateSettings(settings.copy(fontSizeSp = (settings.fontSizeSp + 1).coerceAtMost(24)))
                            },
                            modifier = Modifier.testTag("editor_setting_font_plus")
                        ) {
                            Icon(Icons.Rounded.Add, contentDescription = "Increase font size")
                        }
                    }
                }

                EditorSwitchRow(
                    title = "Syntax Highlighting",
                    subtitle = "Fast native colorizer for Kotlin, Java, JSON, XML, Python, C++ & Smali",
                    checked = settings.syntaxHighlighting,
                    onCheckedChange = { onUpdateSettings(settings.copy(syntaxHighlighting = it)) },
                    testTag = "editor_setting_syntax"
                )
                EditorSwitchRow(
                    title = "Line Numbers",
                    subtitle = "Show line number gutter on left margin",
                    checked = settings.showLineNumbers,
                    onCheckedChange = { onUpdateSettings(settings.copy(showLineNumbers = it)) },
                    testTag = "editor_setting_line_numbers"
                )
                EditorSwitchRow(
                    title = "Word Wrap",
                    subtitle = "Wrap long lines inside viewport instead of horizontal scroll",
                    checked = settings.wordWrap,
                    onCheckedChange = { onUpdateSettings(settings.copy(wordWrap = it)) },
                    testTag = "editor_setting_word_wrap"
                )
                EditorSwitchRow(
                    title = "Highlight Active Line",
                    subtitle = "Accent band on the cursor line",
                    checked = settings.highlightCurrentLine,
                    onCheckedChange = { onUpdateSettings(settings.copy(highlightCurrentLine = it)) },
                    testTag = "editor_setting_active_line"
                )
                EditorSwitchRow(
                    title = "Bracket Pair Matching",
                    subtitle = "Highlight matching (), [], {} around cursor",
                    checked = settings.bracketMatching,
                    onCheckedChange = { onUpdateSettings(settings.copy(bracketMatching = it)) },
                    testTag = "editor_setting_bracket_match"
                )
                EditorSwitchRow(
                    title = "Render Whitespace",
                    subtitle = "Show dots (·) for spaces and arrows (→) for tabs",
                    checked = settings.showWhitespace,
                    onCheckedChange = { onUpdateSettings(settings.copy(showWhitespace = it)) },
                    testTag = "editor_setting_whitespace"
                )

                HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))
                Text(
                    text = "Editing & Ergonomics",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )

                EditorSwitchRow(
                    title = "Auto-Close Brackets & Quotes",
                    subtitle = "Auto-insert closing ), ], }, \", ' and skip over delimiters",
                    checked = settings.autoCloseBrackets,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoCloseBrackets = it)) },
                    testTag = "editor_setting_auto_close"
                )
                EditorSwitchRow(
                    title = "Smart Auto-Indent",
                    subtitle = "Preserve indentation and indent after { or ( on Enter",
                    checked = settings.autoIndent,
                    onCheckedChange = { onUpdateSettings(settings.copy(autoIndent = it)) },
                    testTag = "editor_setting_auto_indent"
                )
                EditorSwitchRow(
                    title = "Quick Symbol Accessory Bar",
                    subtitle = "Show one-tap Tab, { }, ( ), //, ; keys above status bar",
                    checked = settings.showQuickSymbolBar,
                    onCheckedChange = { onUpdateSettings(settings.copy(showQuickSymbolBar = it)) },
                    testTag = "editor_setting_symbol_bar"
                )
                EditorSwitchRow(
                    title = "Bottom Status Bar",
                    subtitle = "Show Ln/Col, language mode, encoding & Go-to-Line trigger",
                    checked = settings.showStatusBar,
                    onCheckedChange = { onUpdateSettings(settings.copy(showStatusBar = it)) },
                    testTag = "editor_setting_status_bar"
                )

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Tab Size", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(2, 4, 8).forEach { sz ->
                            FilterChip(
                                selected = settings.tabSize == sz,
                                onClick = { onUpdateSettings(settings.copy(tabSize = sz)) },
                                label = { Text("$sz spaces") },
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("editor_setting_tab_$sz")
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(4.dp))
                EditorSwitchRow(
                    title = "Insert Spaces for Tab",
                    subtitle = if (settings.useSpacesForTab) "Inserts ${settings.tabSize} spaces" else "Inserts literal tab (\\t) character",
                    checked = settings.useSpacesForTab,
                    onCheckedChange = { onUpdateSettings(settings.copy(useSpacesForTab = it)) },
                    testTag = "editor_setting_use_spaces"
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onResetDefaults) { Text("Reset") }
                Spacer(modifier = Modifier.width(4.dp))
            }
        }
    )
}

@Composable
private fun EditorSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
