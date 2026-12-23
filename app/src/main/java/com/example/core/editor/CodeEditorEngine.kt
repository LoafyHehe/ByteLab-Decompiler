package com.example.core.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.example.ui.theme.CxIndigo
import com.example.ui.theme.CxTextMuted
import com.example.ui.theme.CxTextPrimary
import com.example.ui.theme.CxTileCrimson
import com.example.ui.theme.CxTilePurple
import com.example.ui.theme.CxTileTeal
import com.example.ui.theme.ElectricCyanDark
import com.example.ui.theme.KotlinVioletDark
import com.example.ui.theme.ProvenanceEmeraldDark
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.SignalAmberDark
import com.example.ui.theme.TextMutedDark
import com.example.ui.theme.TextPrimaryDark

data class EditorPalette(
    val background: Color,
    val gutterBackground: Color,
    val activeLineBg: Color,
    val textDefault: Color,
    val gutterText: Color,
    val gutterActiveText: Color,
    val keyword: Color,
    val typeName: Color,
    val stringLit: Color,
    val numberLit: Color,
    val comment: Color,
    val annotation: Color,
    val operator: Color,
    val whitespaceMarker: Color,
    val bracketMatchBg: Color,
    val findMatchBg: Color
) {
    companion object {
        fun resolve(theme: EditorColorTheme, appIsDark: Boolean): EditorPalette {
            val useDark = when (theme) {
                EditorColorTheme.AUTO -> appIsDark
                EditorColorTheme.DARK_OBSIDIAN, EditorColorTheme.HIGH_CONTRAST -> true
                EditorColorTheme.LIGHT_CRISP -> false
            }
            return when {
                theme == EditorColorTheme.HIGH_CONTRAST -> EditorPalette(
                    background = Color(0xFF000000),
                    gutterBackground = Color(0xFF0B0E14),
                    activeLineBg = Color(0xFF17223B),
                    textDefault = Color(0xFFFFFFFF),
                    gutterText = Color(0xFF94A3B8),
                    gutterActiveText = Color(0xFF38BDF8),
                    keyword = Color(0xFFC084FC),
                    typeName = Color(0xFF38BDF8),
                    stringLit = Color(0xFF4ADE80),
                    numberLit = Color(0xFFFB7185),
                    comment = Color(0xFF94A3B8),
                    annotation = Color(0xFFFBBF24),
                    operator = Color(0xFF67E8F9),
                    whitespaceMarker = Color(0xFF475569),
                    bracketMatchBg = Color(0xFF1E3A8A),
                    findMatchBg = Color(0xFF854D0E)
                )
                useDark -> EditorPalette(
                    background = Color(0xFF0D1320),
                    gutterBackground = Color(0xFF111827),
                    activeLineBg = Color(0xFF172033),
                    textDefault = TextPrimaryDark,
                    gutterText = TextMutedDark,
                    gutterActiveText = ElectricCyanDark,
                    keyword = KotlinVioletDark,
                    typeName = ElectricCyanDark,
                    stringLit = ProvenanceEmeraldDark,
                    numberLit = Color(0xFFFDA4AF),
                    comment = TextMutedDark,
                    annotation = SignalAmberDark,
                    operator = Color(0xFF94A3B8),
                    whitespaceMarker = Color(0xFF334155),
                    bracketMatchBg = Color(0xFF1E3A5F),
                    findMatchBg = Color(0xFF713F12)
                )
                else -> EditorPalette(
                    background = Color(0xFFFFFFFF),
                    gutterBackground = Color(0xFFF5F7FA),
                    activeLineBg = Color(0xFFEEF5FD),
                    textDefault = CxTextPrimary,
                    gutterText = CxTextMuted,
                    gutterActiveText = CxIndigo,
                    keyword = CxTilePurple,
                    typeName = CxIndigo,
                    stringLit = CxTileTeal,
                    numberLit = CxTileCrimson,
                    comment = CxTextMuted,
                    annotation = SignalAmber,
                    operator = Color(0xFF475569),
                    whitespaceMarker = Color(0xFFCBD5E1),
                    bracketMatchBg = Color(0xFFDBEAFE),
                    findMatchBg = Color(0xFFFEF08A)
                )
            }
        }
    }
}

/**
 * Cached token span relative to a single line (avoids reallocating Strings or full-document lexing).
 */
internal data class RelativeSpan(
    val start: Int,
    val end: Int,
    val kind: Byte
)

internal const val TOK_KEYWORD: Byte = 1
internal const val TOK_TYPE: Byte = 2
internal const val TOK_STRING: Byte = 3
internal const val TOK_NUMBER: Byte = 4
internal const val TOK_COMMENT: Byte = 5
internal const val TOK_ANNOTATION: Byte = 6

/**
 * Ultra-fast, zero-regex O(n) single-pass lexer + per-line LRU cache + VisualTransformation
 * designed as a pure native Kotlin replacement for Monaco Editor.
 */
object FastCodeEngine {

    private val COMMON_KEYWORDS = hashSetOf(
        "package", "import", "class", "interface", "object", "enum", "data", "open", "sealed",
        "abstract", "final", "static", "public", "private", "protected", "internal", "override",
        "companion", "fun", "suspend", "inline", "reified", "val", "var", "const", "lateinit",
        "return", "if", "else", "when", "for", "while", "do", "break", "continue", "try", "catch",
        "finally", "throw", "throws", "new", "extends", "implements", "super", "this", "void",
        "boolean", "byte", "short", "int", "long", "float", "double", "char", "true", "false",
        "null", "is", "in", "as", "by", "where", "init", "get", "set", "operator", "infix",
        // Python / JS / TS / C++ / SQL
        "def", "elif", "lambda", "pass", "yield", "raise", "with", "from", "None", "True", "False",
        "async", "await", "function", "let", "export", "default", "typeof", "instanceof", "undefined",
        "struct", "typedef", "typename", "template", "namespace", "using", "constexpr", "nullptr",
        "auto", "sizeof", "include", "define", "SELECT", "FROM", "WHERE", "INSERT", "INTO",
        "VALUES", "UPDATE", "SET", "DELETE", "CREATE", "TABLE", "JOIN", "ON", "GROUP", "ORDER",
        "select", "from", "where", "insert", "into", "values", "update", "delete", "create", "table"
    )

    private val SMALI_DIRECTIVES = hashSetOf(
        ".class", ".super", ".source", ".implements", ".field", ".end", ".method",
        ".registers", ".locals", ".param", ".line", ".annotation", ".prologue", ".local",
        ".catch", ".catchall", ".sparse-switch", ".packed-switch", ".array-data"
    )

    private val COMMON_TYPES = hashSetOf(
        "String", "Int", "Long", "Double", "Float", "Boolean", "Byte", "Char", "Unit", "Any",
        "Nothing", "List", "MutableList", "Map", "HashMap", "Set", "HashSet", "Array", "ByteArray",
        "File", "Uri", "Context", "Intent", "ViewModel", "StateFlow", "MutableStateFlow"
    )

    // Bounded thread-safe per-line token cache keyed by (lineHash, languageOrdinal)
    private const val MAX_LINE_CACHE = 4096
    private val lineCache = object : LinkedHashMap<Long, List<RelativeSpan>>(1024, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, List<RelativeSpan>>?): Boolean {
            return size > MAX_LINE_CACHE
        }
    }

    internal fun tokenizeLineCached(
        text: String,
        lineStart: Int,
        lineEnd: Int,
        language: LanguageMode
    ): List<RelativeSpan> {
        val len = lineEnd - lineStart
        if (len <= 0 || language == LanguageMode.PLAIN) return emptyList()

        // Compute fast substring hash without allocating a String
        var h = language.ordinal * 31
        for (idx in lineStart until lineEnd) {
            h = 31 * h + text[idx].code
        }
        val key = (h.toLong() shl 32) or (len.toLong() and 0xFFFFFFFFL)
        synchronized(lineCache) {
            lineCache[key]?.let { return it }
        }

        val spans = tokenizeLineDirect(text, lineStart, lineEnd, language)
        synchronized(lineCache) {
            lineCache[key] = spans
        }
        return spans
    }

    private fun tokenizeLineDirect(
        text: String,
        start: Int,
        end: Int,
        language: LanguageMode
    ): List<RelativeSpan> {
        val spans = ArrayList<RelativeSpan>(8)
        var i = start

        // Fast skip leading whitespace to detect whole-line comments
        var firstNonWs = start
        while (firstNonWs < end && (text[firstNonWs] == ' ' || text[firstNonWs] == '\t')) {
            firstNonWs++
        }
        if (firstNonWs >= end) return emptyList()

        if (isLineCommentPrefix(text, firstNonWs, end, language)) {
            spans.add(RelativeSpan(firstNonWs - start, end - start, TOK_COMMENT))
            return spans
        }

        while (i < end) {
            val c = text[i]
            when {
                // Inline comments
                c == '/' && i + 1 < end && text[i + 1] == '/' -> {
                    spans.add(RelativeSpan(i - start, end - start, TOK_COMMENT))
                    return spans
                }
                c == '#' && (language == LanguageMode.PYTHON || language == LanguageMode.SHELL || language == LanguageMode.YAML || language == LanguageMode.C_CPP) -> {
                    spans.add(RelativeSpan(i - start, end - start, TOK_COMMENT))
                    return spans
                }
                c == '-' && i + 1 < end && text[i + 1] == '-' && language == LanguageMode.SQL -> {
                    spans.add(RelativeSpan(i - start, end - start, TOK_COMMENT))
                    return spans
                }
                // Block comment on same line
                c == '/' && i + 1 < end && text[i + 1] == '*' -> {
                    var j = i + 2
                    while (j + 1 < end && !(text[j] == '*' && text[j + 1] == '/')) j++
                    val close = if (j + 1 < end) j + 2 else end
                    spans.add(RelativeSpan(i - start, close - start, TOK_COMMENT))
                    i = close
                }
                // Strings
                c == '"' || (c == '\'' && language != LanguageMode.PLAIN) -> {
                    val quote = c
                    var j = i + 1
                    while (j < end) {
                        val ch = text[j]
                        if (ch == '\\') {
                            j += 2
                            continue
                        }
                        if (ch == quote) {
                            j++
                            break
                        }
                        j++
                    }
                    // JSON key highlighting before ':'
                    var tokKind = TOK_STRING
                    if (language == LanguageMode.JSON && quote == '"') {
                        var k = j
                        while (k < end && text[k] == ' ') k++
                        if (k < end && text[k] == ':') tokKind = TOK_TYPE
                    }
                    spans.add(RelativeSpan(i - start, j - start, tokKind))
                    i = j
                }
                // Annotations (@Override, @Composable, etc.)
                c == '@' && i + 1 < end && (text[i + 1].isLetter() || text[i + 1] == '_') -> {
                    var j = i + 2
                    while (j < end && isIdentChar(text[j])) j++
                    spans.add(RelativeSpan(i - start, j - start, TOK_ANNOTATION))
                    i = j
                }
                // Smali directives (.method, .locals, etc.)
                language == LanguageMode.SMALI && c == '.' -> {
                    var j = i + 1
                    while (j < end && (isIdentChar(text[j]) || text[j] == '-')) j++
                    val token = text.substring(i, j)
                    if (token in SMALI_DIRECTIVES) {
                        spans.add(RelativeSpan(i - start, j - start, TOK_KEYWORD))
                    }
                    i = j
                }
                // XML/HTML tags
                language == LanguageMode.XML_HTML && c == '<' -> {
                    var j = i + 1
                    if (j < end && text[j] == '/') j++
                    while (j < end && (text[j].isLetterOrDigit() || text[j] == ':' || text[j] == '_' || text[j] == '-')) j++
                    if (j > i + 1) {
                        spans.add(RelativeSpan(i - start, j - start, TOK_TYPE))
                    }
                    i = j
                }
                // YAML key at line start
                language == LanguageMode.YAML && i == firstNonWs && (c.isLetter() || c == '_') -> {
                    var j = i + 1
                    while (j < end && (isIdentChar(text[j]) || text[j] == '-')) j++
                    if (j < end && text[j] == ':') {
                        spans.add(RelativeSpan(i - start, j - start, TOK_TYPE))
                        i = j
                    } else {
                        i = scanWord(text, i, end, start, language, spans)
                    }
                }
                // Identifiers & keywords
                c.isLetter() || c == '_' -> {
                    i = scanWord(text, i, end, start, language, spans)
                }
                // Numbers (decimal, hex 0x..., binary 0b..., floats)
                c.isDigit() && (i == start || !isIdentChar(text[i - 1])) -> {
                    var j = i + 1
                    while (j < end && (text[j].isLetterOrDigit() || text[j] == '.' || text[j] == '_')) j++
                    spans.add(RelativeSpan(i - start, j - start, TOK_NUMBER))
                    i = j
                }
                else -> i++
            }
        }
        return spans
    }

    private fun scanWord(
        text: String,
        i: Int,
        end: Int,
        lineStart: Int,
        language: LanguageMode,
        spans: MutableList<RelativeSpan>
    ): Int {
        var j = i + 1
        while (j < end && isIdentChar(text[j])) j++
        val word = text.substring(i, j)
        when {
            word in COMMON_KEYWORDS -> spans.add(RelativeSpan(i - lineStart, j - lineStart, TOK_KEYWORD))
            language == LanguageMode.SMALI && word.length in 2..4 && (word[0] == 'v' || word[0] == 'p') && word.drop(1).all { it.isDigit() } ->
                spans.add(RelativeSpan(i - lineStart, j - lineStart, TOK_ANNOTATION))
            word in COMMON_TYPES || (word.length > 1 && word[0].isUpperCase() && word.any { it.isLowerCase() }) ->
                spans.add(RelativeSpan(i - lineStart, j - lineStart, TOK_TYPE))
        }
        return j
    }

    private fun isLineCommentPrefix(text: String, i: Int, end: Int, language: LanguageMode): Boolean {
        val rem = end - i
        if (rem >= 2 && text[i] == '/' && (text[i + 1] == '/' || text[i + 1] == '*')) return true
        if (rem >= 1 && text[i] == '*' && (i + 1 == end || text[i + 1] == ' ' || text[i + 1] == '/')) return true
        if (text[i] == '#' && (language == LanguageMode.PYTHON || language == LanguageMode.SHELL || language == LanguageMode.YAML || language == LanguageMode.C_CPP)) return true
        if (text[i] == ';' && language == LanguageMode.SMALI) return true
        if (rem >= 2 && text[i] == '-' && text[i + 1] == '-' && language == LanguageMode.SQL) return true
        if (rem >= 4 && text[i] == '<' && text[i + 1] == '!' && text[i + 2] == '-' && text[i + 3] == '-') return true
        return false
    }

    private fun isIdentChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    /**
     * Computes 1-based (line, column) from a character offset in O(n) single scan without allocations.
     */
    fun cursorLineColumn(text: String, offset: Int): Pair<Int, Int> {
        val safe = offset.coerceIn(0, text.length)
        var line = 1
        var lastNl = -1
        for (i in 0 until safe) {
            if (text[i] == '\n') {
                line++
                lastNl = i
            }
        }
        return line to (safe - lastNl)
    }

    /**
     * Computes character offset for start of 1-based line number.
     */
    fun offsetForLine(text: String, targetLine1Based: Int): Int {
        if (targetLine1Based <= 1) return 0
        var line = 1
        for (i in text.indices) {
            if (text[i] == '\n') {
                line++
                if (line == targetLine1Based) return i + 1
            }
        }
        return text.length
    }

    /**
     * Finds the matching bracket position for cursor adjacent to (), [], or {} within a bounded 8 KB window.
     */
    fun findMatchingBracket(text: String, cursor: Int): Pair<Int, Int>? {
        if (text.isEmpty()) return null
        val checkIdx = when {
            cursor in text.indices && isBracket(text[cursor]) -> cursor
            cursor - 1 in text.indices && isBracket(text[cursor - 1]) -> cursor - 1
            else -> return null
        }
        val ch = text[checkIdx]
        val (partner, step) = when (ch) {
            '(' -> ')' to 1
            '[' -> ']' to 1
            '{' -> '}' to 1
            ')' -> '(' to -1
            ']' -> '[' to -1
            '}' -> '{' to -1
            else -> return null
        }
        var depth = 0
        var pos = checkIdx
        var steps = 0
        while (pos in text.indices && steps < 8192) {
            val cur = text[pos]
            if (cur == ch) depth++
            else if (cur == partner) {
                depth--
                if (depth == 0) return checkIdx to pos
            }
            pos += step
            steps++
        }
        return null
    }

    private fun isBracket(c: Char): Boolean = c == '(' || c == ')' || c == '[' || c == ']' || c == '{' || c == '}'

    /**
     * Applies smart auto-indent on Enter and auto-pair/skip on brackets & quotes.
     */
    fun applySmartEdit(
        previous: TextFieldValue,
        rawNext: TextFieldValue,
        settings: CodeEditorSettings
    ): TextFieldValue {
        if (!settings.autoIndent && !settings.autoCloseBrackets) return rawNext
        val oldText = previous.text
        val newText = rawNext.text
        if (newText.length != oldText.length + 1) return rawNext
        if (!rawNext.selection.collapsed) return rawNext
        val cursor = rawNext.selection.start
        if (cursor <= 0 || cursor > newText.length) return rawNext

        val inserted = newText[cursor - 1]

        // 1. Smart Auto-Indent on Enter
        if (settings.autoIndent && inserted == '\n') {
            val prevLineStart = oldText.lastIndexOf('\n', (cursor - 2).coerceAtLeast(0)).let { if (it < 0) 0 else it + 1 }
            val indentBuilder = StringBuilder()
            var k = prevLineStart
            while (k < cursor - 1 && (oldText[k] == ' ' || oldText[k] == '\t')) {
                indentBuilder.append(oldText[k])
                k++
            }
            var j = cursor - 2
            while (j >= prevLineStart && (oldText[j] == ' ' || oldText[j] == '\t')) j--
            val opensBlock = j >= prevLineStart && (oldText[j] == '{' || oldText[j] == '[' || oldText[j] == '(')
            if (opensBlock) {
                val unit = if (settings.useSpacesForTab) " ".repeat(settings.tabSize) else "\t"
                indentBuilder.append(unit)
            }
            if (indentBuilder.isEmpty()) return rawNext
            val updated = buildString(newText.length + indentBuilder.length) {
                append(newText, 0, cursor)
                append(indentBuilder)
                append(newText, cursor, newText.length)
            }
            val nextCursor = cursor + indentBuilder.length
            return rawNext.copy(text = updated, selection = TextRange(nextCursor))
        }

        // 2. Skip-over closing bracket/quote if already right under cursor
        if (settings.autoCloseBrackets && cursor < newText.length) {
            val nextChar = newText[cursor]
            if ((inserted == ')' || inserted == ']' || inserted == '}' || inserted == '"' || inserted == '\'') && nextChar == inserted) {
                val updated = newText.removeRange(cursor - 1, cursor)
                return rawNext.copy(text = updated, selection = TextRange(cursor))
            }
        }

        // 3. Auto-pair opening brackets & quotes when followed by whitespace or delimiter
        if (settings.autoCloseBrackets) {
            val closing = when (inserted) {
                '(' -> ')'
                '[' -> ']'
                '{' -> '}'
                '"' -> '"'
                '\'' -> '\''
                else -> null
            }
            if (closing != null) {
                val nextOk = cursor == newText.length || newText[cursor].isWhitespace() ||
                    newText[cursor] in charArrayOf(')', ']', '}', ',', ';', ':')
                if (nextOk) {
                    val updated = buildString(newText.length + 1) {
                        append(newText, 0, cursor)
                        append(closing)
                        append(newText, cursor, newText.length)
                    }
                    return rawNext.copy(text = updated, selection = TextRange(cursor))
                }
            }
        }

        return rawNext
    }

    /**
     * Inserts a snippet or soft tab cleanly at the current cursor position.
     */
    fun insertTextAtSelection(current: TextFieldValue, snippet: String, caretOffsetInside: Int = snippet.length): TextFieldValue {
        val min = minOf(current.selection.start, current.selection.end).coerceIn(0, current.text.length)
        val max = maxOf(current.selection.start, current.selection.end).coerceIn(0, current.text.length)
        val updated = current.text.substring(0, min) + snippet + current.text.substring(max)
        val nextCaret = (min + caretOffsetInside).coerceIn(0, updated.length)
        return TextFieldValue(text = updated, selection = TextRange(nextCaret))
    }

    /**
     * Builds a cached VisualTransformation for instant syntax highlighting, optional whitespace
     * symbols, matching-bracket highlights, and active search query highlights.
     */
    fun createVisualTransformation(
        language: LanguageMode,
        palette: EditorPalette,
        settings: CodeEditorSettings,
        cursorOffset: Int,
        findQuery: String
    ): VisualTransformation = VisualTransformation { original ->
        val text = original.text
        val q = findQuery.trim()
        val matchBrackets = if (settings.bracketMatching) findMatchingBracket(text, cursorOffset) else null

        if (text.length > MAX_HIGHLIGHT_CHARS ||
            (!settings.syntaxHighlighting && !settings.showWhitespace && matchBrackets == null && q.isEmpty())
        ) {
            return@VisualTransformation TransformedText(original, OffsetMapping.Identity)
        }

        val builder = AnnotatedString.Builder(text.length)
        if (settings.showWhitespace) {
            val sb = StringBuilder(text.length)
            for (ch in text) {
                sb.append(
                    when (ch) {
                        ' ' -> '·'
                        '\t' -> '→'
                        else -> ch
                    }
                )
            }
            builder.append(sb.toString())
        } else {
            builder.append(text)
        }

        if (settings.syntaxHighlighting && language != LanguageMode.PLAIN) {
            var lineStart = 0
            val len = text.length
            while (lineStart < len) {
                val nl = text.indexOf('\n', lineStart)
                val lineEnd = if (nl == -1) len else nl
                val spans = tokenizeLineCached(text, lineStart, lineEnd, language)
                for (sp in spans) {
                    val color = when (sp.kind) {
                        TOK_KEYWORD -> palette.keyword
                        TOK_TYPE -> palette.typeName
                        TOK_STRING -> palette.stringLit
                        TOK_NUMBER -> palette.numberLit
                        TOK_COMMENT -> palette.comment
                        TOK_ANNOTATION -> palette.annotation
                        else -> palette.textDefault
                    }
                    val style = if (sp.kind == TOK_KEYWORD) {
                        SpanStyle(color = color, fontWeight = FontWeight.SemiBold)
                    } else {
                        SpanStyle(color = color)
                    }
                    builder.addStyle(style, lineStart + sp.start, lineStart + sp.end)
                }
                if (nl == -1) break
                lineStart = nl + 1
            }
        }

        if (settings.showWhitespace) {
            for (idx in text.indices) {
                if (text[idx] == ' ' || text[idx] == '\t') {
                    builder.addStyle(SpanStyle(color = palette.whitespaceMarker), idx, idx + 1)
                }
            }
        }

        if (matchBrackets != null) {
            val (a, b) = matchBrackets
            if (a in text.indices) {
                builder.addStyle(SpanStyle(background = palette.bracketMatchBg, fontWeight = FontWeight.Bold), a, a + 1)
            }
            if (b in text.indices) {
                builder.addStyle(SpanStyle(background = palette.bracketMatchBg, fontWeight = FontWeight.Bold), b, b + 1)
            }
        }

        if (q.isNotEmpty()) {
            var idx = text.indexOf(q, 0, ignoreCase = true)
            var highlighted = 0
            while (idx >= 0 && highlighted < 400) {
                builder.addStyle(SpanStyle(background = palette.findMatchBg), idx, idx + q.length)
                idx = text.indexOf(q, idx + q.length.coerceAtLeast(1), ignoreCase = true)
                highlighted++
            }
        }

        TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }

    private const val MAX_HIGHLIGHT_CHARS = 256 * 1024
}

/**
 * Bounded Undo/Redo snapshot history for smooth mobile code editing.
 */
class EditorUndoManager(private val maxSnapshots: Int = 80) {
    private val undoStack = ArrayDeque<TextFieldValue>()
    private val redoStack = ArrayDeque<TextFieldValue>()
    private var lastSnapshotTimeMs: Long = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()

    fun recordEdit(before: TextFieldValue, after: TextFieldValue, nowMs: Long = System.currentTimeMillis()) {
        if (before.text == after.text) return
        val singleCharDelta = kotlin.math.abs(after.text.length - before.text.length) <= 1
        val shouldCoalesce = undoStack.isNotEmpty() && singleCharDelta && (nowMs - lastSnapshotTimeMs) < 900L &&
            !after.text.endsWith("\n") && !before.text.endsWith("\n")
        if (!shouldCoalesce) {
            if (undoStack.size >= maxSnapshots) undoStack.removeFirst()
            undoStack.addLast(before)
        }
        redoStack.clear()
        lastSnapshotTimeMs = nowMs
    }

    fun undo(current: TextFieldValue): TextFieldValue? {
        if (undoStack.isEmpty()) return null
        val prev = undoStack.removeLast()
        redoStack.addLast(current)
        return prev
    }

    fun redo(current: TextFieldValue): TextFieldValue? {
        if (redoStack.isEmpty()) return null
        val next = redoStack.removeLast()
        undoStack.addLast(current)
        return next
    }
}
