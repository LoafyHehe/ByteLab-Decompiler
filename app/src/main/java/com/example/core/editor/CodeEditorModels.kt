package com.example.core.editor

import android.content.Context
import com.example.core.engine.CodeFontChoice
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

@Serializable
enum class EditorColorTheme(val label: String) {
    AUTO("Follow App Theme"),
    DARK_OBSIDIAN("Obsidian Dark"),
    LIGHT_CRISP("Crisp Light"),
    HIGH_CONTRAST("High Contrast")
}

@Serializable
enum class CodeSyntaxTheme(val displayName: String, val isDarkPreferred: Boolean) {
    BYTELAB_DEFAULT("ByteLab", false),
    DRACULA("Dracula", true),
    MONOKAI("Monokai", true),
    TOKYO_NIGHT("Tokyo Night", true),
    NORD("Nord", true)
}

@Serializable
data class CodeEditorSettings(
    val syntaxHighlighting: Boolean = true,
    val showLineNumbers: Boolean = true,
    val wordWrap: Boolean = false,
    val highlightCurrentLine: Boolean = true,
    val bracketMatching: Boolean = true,
    val autoCloseBrackets: Boolean = true,
    val autoIndent: Boolean = true,
    val showWhitespace: Boolean = false,
    val showQuickSymbolBar: Boolean = true,
    val showStatusBar: Boolean = true,
    val useSpacesForTab: Boolean = true,
    val tabSize: Int = 4,
    val fontSizeSp: Int = 13,
    val fontChoice: CodeFontChoice = CodeFontChoice.JETBRAINS_MONO,
    val lineSpacingMultiplier: Float = 1.25f,
    val theme: EditorColorTheme = EditorColorTheme.AUTO,
    val syntaxTheme: CodeSyntaxTheme = CodeSyntaxTheme.BYTELAB_DEFAULT
)

enum class LanguageMode(val displayName: String) {
    KOTLIN("Kotlin"),
    JAVA("Java"),
    XML_HTML("XML / HTML"),
    JSON("JSON"),
    PYTHON("Python"),
    C_CPP("C / C++"),
    JS_TS("JS / TS"),
    SMALI("Smali"),
    SQL("SQL"),
    YAML("YAML"),
    SHELL("Shell"),
    MARKDOWN("Markdown"),
    PLAIN("Plain Text");

    companion object {
        fun fromFileName(name: String): LanguageMode {
            val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
            return when (ext) {
                "kt", "kts" -> KOTLIN
                "java" -> JAVA
                "xml", "html", "htm", "svg", "plist", "resx" -> XML_HTML
                "json", "arb" -> JSON
                "py" -> PYTHON
                "c", "cc", "cpp", "cxx", "h", "hpp" -> C_CPP
                "js", "jsx", "ts", "tsx" -> JS_TS
                "smali" -> SMALI
                "sql" -> SQL
                "yml", "yaml" -> YAML
                "sh", "bash", "zsh", "bat", "ps1" -> SHELL
                "md", "markdown" -> MARKDOWN
                else -> PLAIN
            }
        }
    }
}

object CodeEditorPreferences {
    private const val PREFS_NAME = "bytelab_code_editor_prefs"
    private const val KEY_SETTINGS_JSON = "code_editor_settings_json"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun load(context: Context): CodeEditorSettings {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_SETTINGS_JSON, null) ?: return CodeEditorSettings()
        return runCatching { json.decodeFromString<CodeEditorSettings>(raw) }
            .getOrDefault(CodeEditorSettings())
    }

    fun save(context: Context, settings: CodeEditorSettings) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_SETTINGS_JSON, json.encodeToString(settings)).apply()
    }
}
