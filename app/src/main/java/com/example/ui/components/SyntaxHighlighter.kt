package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.example.core.editor.CodeSyntaxTheme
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

data class CodeSyntaxPalette(
    val comment: Color,
    val string: Color,
    val annotation: Color,
    val keyword: Color,
    val type: Color,
    val number: Color,
    val background: Color?,
    val defaultText: Color?
)

/**
 * Ultra-lightweight line-level syntax highlighter designed for lazy Compose lists.
 * Supports ByteLab Default, Dracula, Monokai, Tokyo Night, and Nord syntax palettes.
 */
object SyntaxHighlighter {

    fun paletteFor(theme: CodeSyntaxTheme, darkTheme: Boolean = false): CodeSyntaxPalette = when (theme) {
        CodeSyntaxTheme.DRACULA -> CodeSyntaxPalette(
            comment = Color(0xFF6272A4),
            string = Color(0xFFF1FA8C),
            annotation = Color(0xFFFFB86C),
            keyword = Color(0xFFFF79C6),
            type = Color(0xFF8BE9FD),
            number = Color(0xFFBD93F9),
            background = Color(0xFF282A36),
            defaultText = Color(0xFFF8F8F2)
        )
        CodeSyntaxTheme.MONOKAI -> CodeSyntaxPalette(
            comment = Color(0xFF75715E),
            string = Color(0xFFE6DB74),
            annotation = Color(0xFFFD971F),
            keyword = Color(0xFFF92672),
            type = Color(0xFF66D9EF),
            number = Color(0xFFAE81FF),
            background = Color(0xFF272822),
            defaultText = Color(0xFFF8F8F2)
        )
        CodeSyntaxTheme.TOKYO_NIGHT -> CodeSyntaxPalette(
            comment = Color(0xFF565F89),
            string = Color(0xFF9ECE6A),
            annotation = Color(0xFFE0AF68),
            keyword = Color(0xFFBB9AF7),
            type = Color(0xFF7DCFFF),
            number = Color(0xFFFF9E64),
            background = Color(0xFF1A1B26),
            defaultText = Color(0xFFC0CAF5)
        )
        CodeSyntaxTheme.NORD -> CodeSyntaxPalette(
            comment = Color(0xFF616E88),
            string = Color(0xFFA3BE8C),
            annotation = Color(0xFFEBCB8B),
            keyword = Color(0xFF81A1C1),
            type = Color(0xFF88C0D0),
            number = Color(0xFFB48EAD),
            background = Color(0xFF2E3440),
            defaultText = Color(0xFFD8DEE9)
        )
        CodeSyntaxTheme.BYTELAB_DEFAULT -> CodeSyntaxPalette(
            comment = if (darkTheme) TextMutedDark else CxTextMuted,
            string = if (darkTheme) ProvenanceEmeraldDark else CxTileTeal,
            annotation = if (darkTheme) SignalAmberDark else SignalAmber,
            keyword = if (darkTheme) KotlinVioletDark else CxTilePurple,
            type = if (darkTheme) ElectricCyanDark else CxIndigo,
            number = if (darkTheme) Color(0xFFFDA4AF) else CxTileCrimson,
            background = null,
            defaultText = null
        )
    }

    private val keywords = setOf(
        "package", "import", "class", "interface", "object", "enum", "data", "open",
        "sealed", "abstract", "final", "static", "public", "private", "protected",
        "internal", "readonly", "virtual", "namespace", "using", "struct", "protocol",
        "extension", "guard", "defer", "async", "await", "throw", "string", "bool",
        "int", "long", "uint", "ulong", "float", "double", "byte", "char", "void",
        "fun", "suspend", "val", "var", "return", "if", "else", "when", "for",
        "while", "try", "catch", "finally", "extends", "implements", "new", "extern",
        "func", "const", "let", "export", "default", "function", "override", "companion",
        // Python
        "def", "elif", "lambda", "pass", "yield", "raise", "with", "from", "None", "True", "False",
        // Lua
        "local", "then", "end", "nil", "repeat", "until",
        // Visual Basic
        "Sub", "Function", "Dim", "As", "Imports", "Namespace", "Module", "Structure", "Inherits", "Shared", "ByVal", "ByRef", "Nothing",
        // Rust
        "fn", "mut", "pub", "impl", "crate", "trait", "type", "match", "mod", "use", "self", "Self", "unsafe", "where",
        // Go
        "go", "select", "chan",
        // C / C++ / Modern
        "template", "typename", "constexpr", "nullptr", "sizeof", "decltype", "explicit", "friend", "inline", "auto",
        // F#
        "mutable", "member", "inherit", "rec"
    )

    private val smaliDirectives = setOf(
        ".class", ".super", ".source", ".implements", ".field", ".end", ".method",
        ".registers", ".locals", ".param", ".line", ".annotation", ".prologue", ".local"
    )

    fun highlightLine(
        line: String,
        isSmali: Boolean = false,
        darkTheme: Boolean = false,
        syntaxTheme: CodeSyntaxTheme = CodeSyntaxTheme.BYTELAB_DEFAULT
    ): AnnotatedString {
        val pal = paletteFor(syntaxTheme, darkTheme)
        val commentColor = pal.comment
        val stringColor = pal.string
        val annotationColor = pal.annotation
        val keywordColor = pal.keyword
        val typeColor = pal.type
        val numberColor = pal.number

        val trimmed = line.trimStart()
        if (trimmed.startsWith("//") || trimmed.startsWith("#") || trimmed.startsWith(";") ||
            trimmed.startsWith("'") || trimmed.startsWith("--") ||
            trimmed.startsWith("<!--") || trimmed.startsWith("/*") || trimmed.startsWith("*")
        ) {
            return AnnotatedString(line, spanStyle = SpanStyle(color = commentColor))
        }
        return buildAnnotatedString {
            append(line)
            var i = 0
            val len = line.length
            while (i < len) {
                val c = line[i]
                when {
                    c == '"' -> {
                        val end = findClosingQuote(line, i)
                        addStyle(SpanStyle(color = stringColor), i, end)
                        i = end
                    }
                    c == '@' -> {
                        val end = readIdentEnd(line, i + 1)
                        addStyle(SpanStyle(color = annotationColor), i, end)
                        i = end
                    }
                    isSmali && c == '.' -> {
                        val end = readIdentEnd(line, i + 1)
                        val tok = line.substring(i, end)
                        if (tok in smaliDirectives) {
                            addStyle(SpanStyle(color = keywordColor), i, end)
                        }
                        i = end
                    }
                    c == '<' && i + 1 < len && (line[i + 1].isLetter() || line[i + 1] == '/' || line[i + 1] == '?') -> {
                        val end = line.indexOf('>', i).let { if (it == -1) len else it + 1 }
                        val nameEnd = readTagEnd(line, i + 1)
                        addStyle(SpanStyle(color = typeColor), i, minOf(nameEnd, end))
                        i = nameEnd
                    }
                    c.isLetter() || c == '_' -> {
                        val end = readIdentEnd(line, i)
                        val tok = line.substring(i, end)
                        when {
                            tok in keywords -> addStyle(SpanStyle(color = keywordColor), i, end)
                            isSmali && (tok.matches(Regex("[vp]\\d+"))) ->
                                addStyle(SpanStyle(color = annotationColor), i, end)
                            tok == "true" || tok == "false" || tok == "null" ->
                                addStyle(SpanStyle(color = annotationColor), i, end)
                            tok.first().isUpperCase() && tok.length > 1 ->
                                addStyle(SpanStyle(color = typeColor), i, end)
                        }
                        i = end
                    }
                    c.isDigit() -> {
                        val end = readNumberEnd(line, i)
                        addStyle(SpanStyle(color = numberColor), i, end)
                        i = end
                    }
                    else -> i++
                }
            }
        }
    }

    private fun findClosingQuote(s: String, start: Int): Int {
        var i = start + 1
        while (i < s.length) {
            if (s[i] == '\\') {
                i += 2
                continue
            }
            if (s[i] == '"') return i + 1
            i++
        }
        return s.length
    }

    private fun readIdentEnd(s: String, start: Int): Int {
        var i = start
        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '_' || s[i] == '-')) i++
        return i
    }

    private fun readTagEnd(s: String, start: Int): Int {
        var i = start
        while (i < s.length && !s[i].isWhitespace() && s[i] != '>' && s[i] != '/') i++
        return i
    }

    private fun readNumberEnd(s: String, start: Int): Int {
        var i = start
        while (i < s.length && (s[i].isLetterOrDigit() || s[i] == '.' || s[i] == '_')) i++
        return i
    }

    fun defaultLineColor(darkTheme: Boolean = false): Color =
        if (darkTheme) TextPrimaryDark else CxTextPrimary
}
