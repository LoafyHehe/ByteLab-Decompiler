package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.test.core.app.ApplicationProvider
import com.example.core.editor.CodeEditorPreferences
import com.example.core.editor.CodeEditorSettings
import com.example.core.editor.EditorColorTheme
import com.example.core.editor.EditorPalette
import com.example.core.editor.EditorUndoManager
import com.example.core.editor.FastCodeEngine
import com.example.core.editor.LanguageMode
import com.example.core.engine.DeviceFileEntry
import com.example.ui.components.KotlinCodeEditorDialog
import com.example.ui.theme.ByteLabTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class KotlinCodeEditorTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun fastCodeEngineTokenizationSmartEditBracketMatchAndUndoWork() {
        assertEquals(LanguageMode.KOTLIN, LanguageMode.fromFileName("Main.kt"))
        assertEquals(LanguageMode.JSON, LanguageMode.fromFileName("config.json"))
        assertEquals(LanguageMode.SMALI, LanguageMode.fromFileName("Dex.smali"))

        // Bracket matching
        val code = "fun test() { val x = (1 + 2) }"
        val matchParen = FastCodeEngine.findMatchingBracket(code, code.indexOf('('))
        assertNotNull(matchParen)
        assertEquals(code.indexOf('(') to code.indexOf(')'), matchParen)
        assertNull(FastCodeEngine.findMatchingBracket(code, 2))

        // Cursor line/col & jump
        val multi = "line1\n  fun foo() {\nline3"
        assertEquals(2 to 3, FastCodeEngine.cursorLineColumn(multi, 8))
        assertEquals(6, FastCodeEngine.offsetForLine(multi, 2))

        // Smart auto-indent after '{' + '\n'
        val settings = CodeEditorSettings(autoIndent = true, autoCloseBrackets = true, tabSize = 4, useSpacesForTab = true)
        val prev = TextFieldValue("  fun foo() {", TextRange(13))
        val rawNew = TextFieldValue("  fun foo() {\n", TextRange(14))
        val indented = FastCodeEngine.applySmartEdit(prev, rawNew, settings)
        assertEquals("  fun foo() {\n      ", indented.text)
        assertEquals(TextRange(20), indented.selection)

        // Auto-pair '(' -> '()'
        val openPrev = TextFieldValue("call", TextRange(4))
        val openRaw = TextFieldValue("call(", TextRange(5))
        val paired = FastCodeEngine.applySmartEdit(openPrev, openRaw, settings)
        assertEquals("call()", paired.text)
        assertEquals(TextRange(5), paired.selection)

        // VisualTransformation with syntax highlighting & whitespace dots
        val palette = EditorPalette.resolve(EditorColorTheme.DARK_OBSIDIAN, appIsDark = true)
        val vt = FastCodeEngine.createVisualTransformation(
            language = LanguageMode.KOTLIN,
            palette = palette,
            settings = settings.copy(syntaxHighlighting = true, showWhitespace = true),
            cursorOffset = 4,
            findQuery = "foo"
        )
        val transformed = vt.filter(androidx.compose.ui.text.AnnotatedString("fun foo()"))
        assertTrue(transformed.text.text.contains("·"))
        assertTrue(transformed.text.spanStyles.isNotEmpty())

        // Undo / Redo manager
        val undoMgr = EditorUndoManager()
        val s0 = TextFieldValue("a")
        val s1 = TextFieldValue("abc")
        undoMgr.recordEdit(s0, s1, nowMs = 1_000L)
        assertTrue(undoMgr.canUndo)
        assertEquals("a", undoMgr.undo(s1)?.text)
        assertTrue(undoMgr.canRedo)
        assertEquals("abc", undoMgr.redo(s0)?.text)
    }

    @Test
    fun codeEditorPreferencesPersistAcrossReads() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val custom = CodeEditorSettings(
            syntaxHighlighting = false,
            showLineNumbers = false,
            wordWrap = true,
            tabSize = 2,
            fontSizeSp = 16,
            theme = EditorColorTheme.HIGH_CONTRAST
        )
        CodeEditorPreferences.save(ctx, custom)
        val loaded = CodeEditorPreferences.load(ctx)
        assertFalse(loaded.syntaxHighlighting)
        assertFalse(loaded.showLineNumbers)
        assertTrue(loaded.wordWrap)
        assertEquals(2, loaded.tabSize)
        assertEquals(16, loaded.fontSizeSp)
        assertEquals(EditorColorTheme.HIGH_CONTRAST, loaded.theme)
    }

    @Test
    fun kotlinCodeEditorDialogRendersGutterStatusBarFindReplaceAndSettings() {
        var currentSettings = CodeEditorSettings(showLineNumbers = true, syntaxHighlighting = true)
        var savedContent = ""
        val fileEntry = DeviceFileEntry(
            id = "file:/tmp/App.kt",
            name = "App.kt",
            isDirectory = false,
            sizeBytes = 64L,
            lastModifiedMs = 0L,
            extension = "kt",
            localPath = "/tmp/App.kt"
        )

        composeRule.setContent {
            ByteLabTheme {
                KotlinCodeEditorDialog(
                    title = "App.kt",
                    initialContent = "fun hello() {\n    val x = 1\n}",
                    isEditable = true,
                    entry = fileEntry,
                    settings = currentSettings,
                    onUpdateSettings = { currentSettings = it },
                    onDismiss = {},
                    onSave = { _, txt -> savedContent = txt }
                )
            }
        }

        composeRule.onNodeWithTag("kotlin_code_editor_root").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_line_numbers_gutter").assertIsDisplayed()
        composeRule.onNodeWithTag("editor_status_bar").assertIsDisplayed()
        composeRule.onNodeWithText("Kotlin").assertIsDisplayed()

        // Find & Replace all
        composeRule.onNodeWithTag("device_editor_find_toggle").performClick()
        composeRule.onNodeWithTag("device_editor_find_input").performTextReplacement("hello")
        composeRule.onNodeWithTag("device_editor_replace_input").performTextReplacement("world")
        composeRule.onNodeWithTag("device_editor_replace_all").performClick()
        composeRule.onNodeWithTag("device_editor_save_button").performClick()
        assertTrue(savedContent.contains("fun world()"))

        // Open Settings dialog and toggle Line Numbers off + Syntax Highlighting off + Tab 2
        composeRule.onNodeWithTag("device_editor_settings_button").performClick()
        composeRule.onNodeWithTag("editor_setting_line_numbers").performScrollTo().performClick()
        assertFalse(currentSettings.showLineNumbers)
        composeRule.onNodeWithTag("editor_setting_syntax").performScrollTo().performClick()
        assertFalse(currentSettings.syntaxHighlighting)
        composeRule.onNodeWithTag("editor_setting_tab_2").performScrollTo().performClick()
        assertEquals(2, currentSettings.tabSize)
    }
}
