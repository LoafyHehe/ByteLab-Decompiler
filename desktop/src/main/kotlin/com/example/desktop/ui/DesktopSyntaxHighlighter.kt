package com.example.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString

/**
 * Line-level syntax highlighter matching Android's SyntaxHighlighter for Compose Desktop.
 */
object DesktopSyntaxHighlighter {

    private val keywords = setOf(
        "package", "import", "class", "interface", "object", "enum", "data", "open",
        "sealed", "abstract", "final", "static", "public", "private", "protected",
        "internal", "readonly", "virtual", "namespace", "using", "struct", "protocol",
        "extension", "guard", "defer", "async", "await", "throw", "string", "bool",
        "int", "long", "uint", "ulong", "float", "double", "byte", "char", "void",
        "fun", "suspend", "val", "var", "return", "if", "else", "when", "for",
        "while", "try", "catch", "finally", "extends", "implements", "new", "extern",
        "func", "const", "let", "export", "default", "function", "override", "companion",
        "def", "elif", "lambda", "pass", "yield", "raise", "with", "from", "None", "True", "False",
        "local", "then", "end", "nil", "repeat", "until",
        "Sub", "Function", "Dim", "As", "Imports", "Namespace", "Module", "Structure", "Inherits", "Shared", "ByVal", "ByRef", "Nothing",
        "fn", "mut", "pub", "impl", "crate", "trait", "type", "match", "mod", "use", "self", "Self", "unsafe", "where",
        "go", "select", "chan",
        "template", "typename", "constexpr", "nullptr", "sizeof", "decltype", "explicit", "friend", "inline", "auto",
        "goto", "int64_t", "uint64_t", "int32_t", "uint32_t", "uint8_t",
        "mutable", "member", "inherit", "rec"
    )

    private val smaliDirectives = setOf(
        ".class", ".super", ".source", ".implements", ".field", ".end", ".method",
        ".registers", ".locals", ".param", ".line", ".annotation", ".prologue", ".local"
    )

    fun highlightLine(line: String, isSmali: Boolean = false, darkTheme: Boolean = false): AnnotatedString {
        val commentColor = if (darkTheme) TextMutedDark else CxTextMuted
        val stringColor = if (darkTheme) ProvenanceEmeraldDark else CxTileTeal
        val annotationColor = if (darkTheme) SignalAmberDark else SignalAmber
        val keywordColor = if (darkTheme) KotlinVioletDark else CxTilePurple
        val typeColor = if (darkTheme) ElectricCyanDark else CxIndigo
        val numberColor = if (darkTheme) Color(0xFFFDA4AF) else CxTileCrimson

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
                            isSmali && tok.matches(Regex("[vp]\\d+")) ->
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
