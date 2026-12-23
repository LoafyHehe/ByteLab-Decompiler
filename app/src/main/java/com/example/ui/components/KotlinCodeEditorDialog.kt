package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FindReplace
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.editor.CodeEditorSettings
import com.example.core.editor.EditorPalette
import com.example.core.editor.EditorUndoManager
import com.example.core.editor.FastCodeEngine
import com.example.core.editor.LanguageMode
import com.example.core.engine.DeviceFileEntry
import com.example.ui.theme.LocalIsDarkTheme
import com.example.ui.theme.ProvenanceEmerald

/**
 * Custom Native Kotlin Monaco-class Code Editor Dialog:
 * - Zero WebView / zero JS overhead — pure Kotlin single-pass syntax engine with per-line LRU cache
 * - Synchronized line numbers gutter, active-line accent, bracket matching, whitespace dots
 * - Undo/Redo history, Find & Replace bar, Go-to-Line jumper, Quick Symbol Accessory strip
 * - Full interactive Editor Settings sheet (syntax highlight, line numbers, wrap, tab size, theme, etc.)
 */
@Composable
fun KotlinCodeEditorDialog(
    title: String,
    initialContent: String,
    isEditable: Boolean,
    entry: DeviceFileEntry?,
    settings: CodeEditorSettings,
    onUpdateSettings: (CodeEditorSettings) -> Unit,
    onDismiss: () -> Unit,
    onSave: ((DeviceFileEntry, String) -> Unit)?
) {
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val appIsDark = LocalIsDarkTheme.current
    val palette = remember(settings.theme, appIsDark) { EditorPalette.resolve(settings.theme, appIsDark) }

    var language by remember(title) { mutableStateOf(LanguageMode.fromFileName(title)) }
    var langMenuOpen by remember { mutableStateOf(false) }
    var fieldValue by remember(title, initialContent) { mutableStateOf(TextFieldValue(initialContent)) }
    val undoManager = remember(title) { EditorUndoManager() }
    var undoTick by remember { mutableIntStateOf(0) }

    var findReplaceOpen by remember { mutableStateOf(false) }
    var findQuery by remember { mutableStateOf("") }
    var replaceQuery by remember { mutableStateOf("") }
    var activeMatchIdx by remember { mutableIntStateOf(0) }
    var settingsOpen by remember { mutableStateOf(false) }
    var goToLineOpen by remember { mutableStateOf(false) }
    var goToLineInput by remember { mutableStateOf("") }
    var copiedNotice by remember(title) { mutableStateOf(false) }

    val canWrite = isEditable && entry != null && onSave != null
    val isDirty = canWrite && fieldValue.text != initialContent

    val totalLines by remember {
        derivedStateOf {
            val t = fieldValue.text
            if (t.isEmpty()) 1 else t.count { it == '\n' } + 1
        }
    }
    val (cursorLine, cursorCol) = remember(fieldValue.text, fieldValue.selection) {
        FastCodeEngine.cursorLineColumn(fieldValue.text, fieldValue.selection.start)
    }
    val findMatchOffsets = remember(fieldValue.text, findQuery) {
        val q = findQuery.trim()
        if (q.isEmpty()) emptyList()
        else buildList {
            var idx = fieldValue.text.indexOf(q, 0, ignoreCase = true)
            while (idx >= 0 && size < 500) {
                add(idx)
                idx = fieldValue.text.indexOf(q, idx + q.length.coerceAtLeast(1), ignoreCase = true)
            }
        }
    }
    LaunchedEffect(findQuery) { activeMatchIdx = 0 }

    val vScroll = rememberScrollState()
    val hScroll = rememberScrollState()

    val visualTransformation = remember(
        language,
        palette,
        settings.syntaxHighlighting,
        settings.showWhitespace,
        settings.bracketMatching,
        fieldValue.selection.start,
        findQuery
    ) {
        FastCodeEngine.createVisualTransformation(
            language = language,
            palette = palette,
            settings = settings,
            cursorOffset = fieldValue.selection.start,
            findQuery = findQuery
        )
    }

    if (settingsOpen) {
        CodeEditorSettingsDialog(
            settings = settings,
            onUpdateSettings = onUpdateSettings,
            onDismiss = { settingsOpen = false }
        )
    }

    if (goToLineOpen) {
        AlertDialog(
            onDismissRequest = { goToLineOpen = false },
            title = { Text("Go to Line (1–$totalLines)") },
            text = {
                OutlinedTextField(
                    value = goToLineInput,
                    onValueChange = { ch -> goToLineInput = ch.filter { it.isDigit() } },
                    label = { Text("Line number") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("editor_goto_line_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val ln = goToLineInput.toIntOrNull()?.coerceIn(1, totalLines) ?: 1
                        val off = FastCodeEngine.offsetForLine(fieldValue.text, ln)
                        fieldValue = fieldValue.copy(selection = TextRange(off))
                        goToLineOpen = false
                    },
                    modifier = Modifier.height(48.dp).testTag("editor_goto_line_confirm")
                ) { Text("Jump") }
            },
            dismissButton = {
                TextButton(onClick = { goToLineOpen = false }) { Text("Cancel") }
            }
        )
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Surface(
            color = palette.background,
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .testTag("kotlin_code_editor_root")
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Top Editor Toolbar
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    tonalElevation = 2.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconButton(onClick = onDismiss, modifier = Modifier.testTag("editor_close_button")) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close editor")
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = title + if (isDirty) " •" else "",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${language.displayName} • ${if (canWrite) "Writable" else "Read-only"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (copiedNotice) ProvenanceEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (canWrite) {
                            IconButton(
                                enabled = undoTick >= 0 && undoManager.canUndo,
                                onClick = {
                                    undoManager.undo(fieldValue)?.let {
                                        fieldValue = it
                                        undoTick++
                                    }
                                },
                                modifier = Modifier.testTag("device_editor_undo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
                            }
                            IconButton(
                                enabled = undoTick >= 0 && undoManager.canRedo,
                                onClick = {
                                    undoManager.redo(fieldValue)?.let {
                                        fieldValue = it
                                        undoTick++
                                    }
                                },
                                modifier = Modifier.testTag("device_editor_redo_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
                            }
                        }
                        IconButton(
                            onClick = { findReplaceOpen = !findReplaceOpen },
                            modifier = Modifier.testTag("device_editor_find_toggle")
                        ) {
                            Icon(
                                imageVector = if (canWrite) Icons.Rounded.FindReplace else Icons.Rounded.Search,
                                contentDescription = "Find and replace",
                                tint = if (findReplaceOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                        IconButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(fieldValue.text))
                                copiedNotice = true
                            },
                            modifier = Modifier.testTag("device_editor_copy_button")
                        ) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy code")
                        }
                        IconButton(
                            onClick = { settingsOpen = true },
                            modifier = Modifier.testTag("device_editor_settings_button")
                        ) {
                            Icon(Icons.Rounded.Settings, contentDescription = "Editor settings")
                        }
                        if (canWrite) {
                            IconButton(
                                enabled = isDirty,
                                onClick = { onSave(entry, fieldValue.text) },
                                modifier = Modifier.testTag("device_editor_save_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Save,
                                    contentDescription = "Save file",
                                    tint = if (isDirty) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                )
                            }
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                // Find & Replace Drawer
                AnimatedVisibility(visible = findReplaceOpen) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                OutlinedTextField(
                                    value = findQuery,
                                    onValueChange = { findQuery = it },
                                    placeholder = { Text("Find…", style = MaterialTheme.typography.bodySmall) },
                                    singleLine = true,
                                    textStyle = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f).testTag("device_editor_find_input")
                                )
                                Text(
                                    text = if (findQuery.isBlank()) "" else if (findMatchOffsets.isEmpty()) "0" else "${activeMatchIdx + 1}/${findMatchOffsets.size}",
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.padding(horizontal = 4.dp)
                                )
                                IconButton(
                                    enabled = findMatchOffsets.isNotEmpty(),
                                    onClick = {
                                        val next = if (activeMatchIdx <= 0) findMatchOffsets.lastIndex else activeMatchIdx - 1
                                        activeMatchIdx = next
                                        val start = findMatchOffsets[next]
                                        fieldValue = fieldValue.copy(selection = TextRange(start, start + findQuery.trim().length))
                                    }
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match")
                                }
                                IconButton(
                                    enabled = findMatchOffsets.isNotEmpty(),
                                    onClick = {
                                        val next = (activeMatchIdx + 1) % findMatchOffsets.size
                                        activeMatchIdx = next
                                        val start = findMatchOffsets[next]
                                        fieldValue = fieldValue.copy(selection = TextRange(start, start + findQuery.trim().length))
                                    }
                                ) {
                                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match")
                                }
                                IconButton(onClick = { findReplaceOpen = false; findQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Close find bar")
                                }
                            }
                            if (canWrite) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    OutlinedTextField(
                                        value = replaceQuery,
                                        onValueChange = { replaceQuery = it },
                                        placeholder = { Text("Replace with…", style = MaterialTheme.typography.bodySmall) },
                                        singleLine = true,
                                        textStyle = MaterialTheme.typography.bodySmall,
                                        modifier = Modifier.weight(1f).testTag("device_editor_replace_input")
                                    )
                                    TextButton(
                                        enabled = findMatchOffsets.isNotEmpty(),
                                        onClick = {
                                            val start = findMatchOffsets.getOrNull(activeMatchIdx) ?: return@TextButton
                                            val qLen = findQuery.trim().length
                                            val prev = fieldValue
                                            val updated = prev.text.substring(0, start) + replaceQuery + prev.text.substring(start + qLen)
                                            val next = TextFieldValue(updated, TextRange(start + replaceQuery.length))
                                            undoManager.recordEdit(prev, next)
                                            undoTick++
                                            fieldValue = next
                                        },
                                        modifier = Modifier.height(48.dp)
                                    ) { Text("Replace") }
                                    TextButton(
                                        enabled = findMatchOffsets.isNotEmpty(),
                                        onClick = {
                                            val q = findQuery.trim()
                                            if (q.isEmpty()) return@TextButton
                                            val prev = fieldValue
                                            val updated = prev.text.replace(q, replaceQuery, ignoreCase = true)
                                            val next = TextFieldValue(updated, TextRange(0))
                                            undoManager.recordEdit(prev, next)
                                            undoTick++
                                            fieldValue = next
                                        },
                                        modifier = Modifier.height(48.dp).testTag("device_editor_replace_all")
                                    ) { Text("All") }
                                }
                            }
                        }
                    }
                }

                // Core Synchronized Editor Viewport (Gutter + Monospace Editor Canvas)
                val fontSp = settings.fontSizeSp.sp
                val lineHeightSp = (settings.fontSizeSp + 6).sp
                val codeStyle = TextStyle(
                    fontFamily = FontFamily.Monospace,
                    fontSize = fontSp,
                    lineHeight = lineHeightSp,
                    color = palette.textDefault
                )

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(palette.background)
                        .verticalScroll(vScroll)
                ) {
                    if (settings.showLineNumbers) {
                        val digits = totalLines.toString().length.coerceAtLeast(3)
                        val gutterWidth = (digits * (settings.fontSizeSp * 0.72f) + 18f).dp
                        Column(
                            modifier = Modifier
                                .width(gutterWidth)
                                .fillMaxHeight()
                                .background(palette.gutterBackground)
                                .padding(vertical = 10.dp, horizontal = 6.dp)
                                .testTag("editor_line_numbers_gutter"),
                            horizontalAlignment = Alignment.End
                        ) {
                            for (ln in 1..totalLines) {
                                val isActive = settings.highlightCurrentLine && ln == cursorLine
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isActive) palette.activeLineBg else palette.gutterBackground),
                                    contentAlignment = Alignment.CenterEnd
                                ) {
                                    Text(
                                        text = ln.toString(),
                                        style = TextStyle(
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = fontSp,
                                            lineHeight = lineHeightSp,
                                            fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                            color = if (isActive) palette.gutterActiveText else palette.gutterText
                                        ),
                                        textAlign = TextAlign.End
                                    )
                                }
                            }
                        }
                    }

                    if (settings.wordWrap) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 10.dp, vertical = 10.dp)
                        ) {
                            BasicTextField(
                                value = fieldValue,
                                onValueChange = { rawNext ->
                                    if (!canWrite) {
                                        fieldValue = fieldValue.copy(selection = rawNext.selection)
                                        return@BasicTextField
                                    }
                                    val processed = FastCodeEngine.applySmartEdit(fieldValue, rawNext, settings)
                                    if (processed.text != fieldValue.text) {
                                        undoManager.recordEdit(fieldValue, processed)
                                        undoTick++
                                    }
                                    fieldValue = processed
                                },
                                readOnly = !canWrite,
                                textStyle = codeStyle,
                                cursorBrush = SolidColor(palette.gutterActiveText),
                                visualTransformation = visualTransformation,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("device_editor_textfield")
                            )
                        }
                    } else {
                        BoxWithConstraints(modifier = Modifier.weight(1f)) {
                            val minViewportWidth = maxWidth
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(hScroll)
                                    .padding(horizontal = 10.dp, vertical = 10.dp)
                            ) {
                                BasicTextField(
                                    value = fieldValue,
                                    onValueChange = { rawNext ->
                                        if (!canWrite) {
                                            fieldValue = fieldValue.copy(selection = rawNext.selection)
                                            return@BasicTextField
                                        }
                                        val processed = FastCodeEngine.applySmartEdit(fieldValue, rawNext, settings)
                                        if (processed.text != fieldValue.text) {
                                            undoManager.recordEdit(fieldValue, processed)
                                            undoTick++
                                        }
                                        fieldValue = processed
                                    },
                                    readOnly = !canWrite,
                                    textStyle = codeStyle,
                                    cursorBrush = SolidColor(palette.gutterActiveText),
                                    visualTransformation = visualTransformation,
                                    modifier = Modifier
                                        .widthIn(min = (minViewportWidth - 20.dp).coerceAtLeast(120.dp))
                                        .testTag("device_editor_textfield")
                                )
                            }
                        }
                    }
                }

                // Mobile Quick Symbol Accessory Bar
                if (canWrite && settings.showQuickSymbolBar) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    val tabUnit = if (settings.useSpacesForTab) " ".repeat(settings.tabSize) else "\t"
                    val keys = listOf(
                        "TAB" to (tabUnit to tabUnit.length),
                        "{ }" to ("{}" to 1),
                        "( )" to ("()" to 1),
                        "[ ]" to ("[]" to 1),
                        "\" \"" to ("\"\"" to 1),
                        "=" to ("=" to 1),
                        ";" to (";" to 1),
                        "->" to (" -> " to 4),
                        "//" to ("// " to 3)
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                            .testTag("editor_quick_symbol_bar"),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        keys.forEach { (label, action) ->
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier
                                    .height(48.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        val prev = fieldValue
                                        val next = FastCodeEngine.insertTextAtSelection(prev, action.first, action.second)
                                        undoManager.recordEdit(prev, next)
                                        undoTick++
                                        fieldValue = next
                                    }
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        fontFamily = FontFamily.Monospace,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                    }
                }

                // Monaco-style Bottom Status Bar
                if (settings.showStatusBar) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        modifier = Modifier.fillMaxWidth().testTag("editor_status_bar")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = "Ln $cursorLine, Col $cursorCol",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clickable {
                                        goToLineInput = cursorLine.toString()
                                        goToLineOpen = true
                                    }
                                    .testTag("editor_status_cursor")
                            )
                            Text(
                                text = "$totalLines lines",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.weight(1f))
                            Box {
                                Text(
                                    text = language.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { langMenuOpen = true }
                                        .testTag("editor_language_picker")
                                )
                                DropdownMenu(expanded = langMenuOpen, onDismissRequest = { langMenuOpen = false }) {
                                    LanguageMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    text = mode.displayName,
                                                    fontWeight = if (mode == language) FontWeight.Bold else FontWeight.Normal
                                                )
                                            },
                                            onClick = {
                                                langMenuOpen = false
                                                language = mode
                                            }
                                        )
                                    }
                                }
                            }
                            Text(
                                text = if (settings.useSpacesForTab) "Spaces: ${settings.tabSize}" else "Tabs: ${settings.tabSize}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = "UTF-8",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}
