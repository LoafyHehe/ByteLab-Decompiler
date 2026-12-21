package com.example.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.KotlinViolet
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.TextMutedDark
import com.example.ui.theme.TextPrimaryDark

/**
 * Ultra-lightweight line-level syntax highlighter designed for lazy Compose lists.
 * Never allocates span trees for an entire 100 KB file at once.
 */
object SyntaxHighlighter {

    private val keywords = setOf(
        "package", "import", "class", "interface", "object", "enum", "data", "open",
        "sealed", "abstract", "final", "static", "public", "private", "protected",
        "fun", "suspend", "val", "var", "void", "return", "if", "else", "when", "for",
        "while", "try", "catch", "finally", "extends", "implements", "new", "extern",
        "func", "const", "let", "export", "default", "function", "override", "companion"
    )

    private val smaliDirectives = setOf(
        ".class", ".super", ".source", ".implements", ".field", ".end", ".method",
        ".registers", ".locals", ".param", ".line", ".annotation", ".prologue", ".local"
    )

    fun highlightLine(line: String, isSmali: Boolean = false): AnnotatedString {
        val trimmed = line.trimStart()
        if (trimmed.startsWith("//") || trimmed.startsWith("#") || trimmed.startsWith("<!--") || trimmed.startsWith("/*") || trimmed.startsWith("*")) {
            return AnnotatedString(line, spanStyle = SpanStyle(color = TextMutedDark))
        }
        return buildAnnotatedString {
            append(line)
            var i = 0
            val len = line.length
            while (i < len) {
                val c = line[i]
                when {
                    // String literal
                    c == '"' -> {
                        val end = findClosingQuote(line, i)
                        addStyle(SpanStyle(color = ProvenanceEmerald), i, end)
                        i = end
                    }
                    // Annotation
                    c == '@' -> {
                        val end = readIdentEnd(line, i + 1)
                        addStyle(SpanStyle(color = SignalAmber), i, end)
                        i = end
                    }
                    // Smali directive
                    isSmali && c == '.' -> {
                        val end = readIdentEnd(line, i + 1)
                        val tok = line.substring(i, end)
                        if (tok in smaliDirectives) {
                            addStyle(SpanStyle(color = KotlinViolet), i, end)
                        }
                        i = end
                    }
                    // XML tag
                    c == '<' && i + 1 < len && (line[i + 1].isLetter() || line[i + 1] == '/' || line[i + 1] == '?') -> {
                        val end = line.indexOf('>', i).let { if (it == -1) len else it + 1 }
                        val nameEnd = readTagEnd(line, i + 1)
                        addStyle(SpanStyle(color = ElectricCyan), i, minOf(nameEnd, end))
                        i = nameEnd
                    }
                    // Identifier / keyword / register
                    c.isLetter() || c == '_' -> {
                        val end = readIdentEnd(line, i)
                        val tok = line.substring(i, end)
                        when {
                            tok in keywords -> addStyle(SpanStyle(color = KotlinViolet), i, end)
                            isSmali && (tok.matches(Regex("[vp]\\d+"))) ->
                                addStyle(SpanStyle(color = SignalAmber), i, end)
                            tok == "true" || tok == "false" || tok == "null" ->
                                addStyle(SpanStyle(color = SignalAmber), i, end)
                            tok.first().isUpperCase() && tok.length > 1 ->
                                addStyle(SpanStyle(color = ElectricCyan), i, end)
                        }
                        i = end
                    }
                    // Number / hex
                    c.isDigit() -> {
                        val end = readNumberEnd(line, i)
                        addStyle(SpanStyle(color = Color(0xFFFDA4AF)), i, end)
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

    fun defaultLineColor(): Color = TextPrimaryDark
}
