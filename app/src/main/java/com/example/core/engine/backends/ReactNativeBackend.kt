package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File

/**
 * React Native / JS / Hermes Bundle decompiler backend.
 *
 * Capabilities:
 * - Parses Hermes HBC bytecode headers, exact UTF-8/UTF-16 string tables, function tables,
 *   and pseudo-JS instruction streams via [HermesBytecodeParser].
 * - Supports standalone `.bundle`/`.hbc`/`.jsbundle`/`.js` files, outer APK/AAB entries,
 *   and nested split-APK entries (`base.apk!/assets/index.android.bundle`).
 * - Un-minifies Metro/Webpack single-line JS bundles, splits module boundaries (`__d(...)`),
 *   and decodes obfuscated JS escapes (`\xHH`, `\uXXXX`, `_0x...` hex literals).
 */
class ReactNativeBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.REACT_NATIVE

    override fun supports(node: ReconstructedNode): Boolean {
        if (node.kind == NodeKind.JS_BUNDLE) return true
        val raw = node.rawArchivePath?.lowercase() ?: return false
        return raw.endsWith(".js") ||
            raw.endsWith(".cjs") ||
            raw.endsWith(".mjs") ||
            raw.endsWith(".ts") ||
            raw.endsWith(".tsx") ||
            raw.endsWith(".bundle") ||
            raw.endsWith(".jsbundle") ||
            raw.endsWith(".bundle.js") ||
            raw.endsWith(".hbc") ||
            raw.endsWith(".hermes") ||
            raw.contains("index.android.bundle") ||
            raw.contains("main.jsbundle")
    }

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: node.virtualPath

        val read = archiveReader.readEntryOrStandaloneBounded(
            sourceFile = workspaceArchive,
            entryPath = rawPath,
            maxBytes = MAX_BUNDLE_READ_BYTES
        )

        val bytes = read.bytes
        val effectiveSize = if (node.sizeBytes > 0L) node.sizeBytes else bytes.size.toLong()
        if (bytes.isEmpty()) {
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = "// Unable to read bundle payload from $rawPath (${workspaceArchive.name}).",
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.2f,
                isFallbackStub = true,
                availableBackends = listOf(BackendType.REACT_NATIVE, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        if (isHermesBytecode(bytes)) {
            val report = HermesBytecodeParser.decompile(rawPath, bytes, effectiveSize)
            return ReconstructionOutput(
                backend = type,
                title = "${node.displayName}.hbc.js",
                virtualPath = node.virtualPath,
                content = report,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                confidence = 0.88f,
                isTruncated = read.isTruncated,
                truncationNote = if (read.isTruncated) "Hermes binary read capped at ${MAX_BUNDLE_READ_BYTES / (1024 * 1024)} MB." else null,
                metadataNotes = listOf(
                    "Compiled Hermes bytecode (HBC) parsed with full string table and function pseudo-JS reconstruction.",
                    "Original JSX/TypeScript identifiers and comments were compiled away."
                ),
                availableBackends = listOf(BackendType.REACT_NATIVE, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        if (com.example.core.engine.UnityScriptOrganizer.isUnityAssetBundleMagic(bytes)) {
            val report = com.example.core.engine.UnityAssetBundleParser.parseAndFormat(rawPath, bytes, effectiveSize)
            return ReconstructionOutput(
                backend = BackendType.UNITY,
                title = "${node.displayName}.unity.txt",
                virtualPath = node.virtualPath,
                content = report.formattedReport,
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (report.ok) 0.89f else 0.55f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf(
                    "Detected Unity AssetBundle (${report.signature}) and decoded via UnityAssetBundleParser instead of JS."
                ),
                availableBackends = listOf(BackendType.UNITY, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val rawText = String(bytes, Charsets.UTF_8)
        val isMinified = detectMinified(rawText)
        val isObfuscated = detectObfuscatedJs(rawText)
        val isOriginalFile = !isMinified && !isObfuscated && (
            rawPath.endsWith(".ts", ignoreCase = true) ||
                rawPath.endsWith(".tsx", ignoreCase = true) ||
                ((rawPath.endsWith(".js", ignoreCase = true) || rawPath.endsWith(".mjs", ignoreCase = true)) &&
                    !rawPath.contains("bundle", ignoreCase = true) && !rawPath.contains(".min."))
            )

        val processedText = if (isOriginalFile) {
            rawText
        } else {
            decompileAndBeautifyJsBundle(rawText)
        }

        val provenance = if (isOriginalFile) {
            SourceProvenance.ORIGINAL_SOURCE
        } else {
            SourceProvenance.DECOMPILED_REPRESENTATION
        }

        val banner = buildString {
            if (isOriginalFile) {
                appendLine("// ByteLab ReactNativeBackend — ORIGINAL PACKAGED SOURCE ($rawPath)")
            } else {
                val mode = when {
                    isObfuscated && isMinified -> "MINIFIED + OBFUSCATED JS BUNDLE (DEOBFUSCATED & FORMATTED)"
                    isObfuscated -> "OBFUSCATED JS BUNDLE (ESCAPES DECODED & FORMATTED)"
                    isMinified -> "MINIFIED JS BUNDLE (METRO / WEBPACK UN-MINIFIED)"
                    else -> "JS BUNDLE ($rawPath)"
                }
                appendLine("// ByteLab ReactNativeBackend — $mode")
                appendLine("// Source path: $rawPath (${effectiveSize} bytes)")
                appendLine("// Note: Un-minified with string escape decoding; original TS/JSX whitespace & comments unavailable.")
            }
            appendLine()
        }

        val combined = banner + processedText
        val wasClipped = read.isTruncated || combined.length > MAX_FORMATTED_CHARS
        val finalContent = if (combined.length > MAX_FORMATTED_CHARS) {
            combined.substring(0, MAX_FORMATTED_CHARS) +
                "\n\n// ... truncated at ${MAX_FORMATTED_CHARS / 1024}K chars for viewer memory safety ..."
        } else {
            combined
        }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = finalContent,
            provenance = provenance,
            confidence = when {
                isOriginalFile -> 1.0f
                isObfuscated -> 0.80f
                else -> 0.84f
            },
            isTruncated = wasClipped,
            truncationNote = if (wasClipped) {
                "Large bundle truncated at memory budget (${MAX_BUNDLE_READ_BYTES / (1024 * 1024)} MB raw / ${MAX_FORMATTED_CHARS / 1024}K formatted chars)."
            } else null,
            metadataNotes = buildList {
                if (isMinified) add("Minified single-line JS bundle formatted with indentation & module markers.")
                if (isObfuscated) add("JS obfuscation detected (_0x symbols / hex escapes) — escapes decoded inline.")
                if (!isMinified && !isObfuscated) add("Readable JavaScript/TypeScript source.")
            },
            availableBackends = listOf(BackendType.REACT_NATIVE, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    internal fun isHermesBytecode(bytes: ByteArray): Boolean =
        HermesBytecodeParser.isHermesBytecode(bytes)

    internal fun parseHermesHeader(path: String, bytes: ByteArray, sizeBytes: Long): String =
        HermesBytecodeParser.decompile(path, bytes, sizeBytes)

    internal fun detectMinified(text: String): Boolean {
        val sample = text.take(24_000)
        val lines = sample.lines()
        if (lines.isEmpty()) return false
        val avgLen = sample.length.toDouble() / lines.size.toDouble()
        return avgLen > 160.0 ||
            sample.contains("__d(") ||
            sample.contains("__r(") ||
            sample.contains("webpackJsonp") ||
            sample.contains("__webpack_require__") ||
            sample.contains("sourceMappingURL=") ||
            sample.contains("__metroStart")
    }

    internal fun detectObfuscatedJs(text: String): Boolean {
        val sample = text.take(32_000)
        return OBFUSCATED_HEX_VAR_REGEX.containsMatchIn(sample) ||
            HEX_ESCAPE_REGEX.containsMatchIn(sample) ||
            sample.contains("eval(function(p,a,c,k,e,")
    }

    /**
     * Cleans obfuscated string escapes, inserts Metro/Webpack module section headers,
     * and formats minified single-line JS into indented multi-line source.
     */
    internal fun decompileAndBeautifyJsBundle(raw: String): String {
        val work = if (raw.length > MAX_FORMAT_INPUT_CHARS) raw.substring(0, MAX_FORMAT_INPUT_CHARS) else raw
        val unescaped = decodeJsStringEscapes(work)
        val formatted = if (needsFormatting(unescaped)) {
            formatMinifiedJs(unescaped)
        } else {
            unescaped
        }
        return annotateBundleModules(formatted)
    }

    private fun needsFormatting(text: String): Boolean {
        val sample = text.take(16_000)
        val lines = sample.lines()
        if (lines.size <= 3 && sample.length > 200) return true
        val longLines = lines.count { it.length > 240 }
        return longLines > 0 && (sample.length / lines.size.coerceAtLeast(1)) > 140
    }

    /**
     * Decodes `\xNN`, `\uNNNN`, and `\u{NNNNN}` escape sequences inside JS source
     * so obfuscated string literals become immediately human-readable.
     */
    internal fun decodeJsStringEscapes(input: String): String {
        if (!input.contains("\\x") && !input.contains("\\u")) return input
        val out = StringBuilder(input.length)
        var i = 0
        val n = input.length
        while (i < n) {
            val c = input[i]
            if (c == '\\' && i + 1 < n) {
                val next = input[i + 1]
                when {
                    next == '\\' -> {
                        out.append("\\\\")
                        i += 2
                        continue
                    }
                    next == 'x' && i + 3 < n -> {
                        val code = input.substring(i + 2, i + 4).toIntOrNull(16)
                        if (code != null && code in 32..126 && code != '"'.code && code != '\''.code && code != '\\'.code) {
                            out.append(code.toChar())
                            i += 4
                            continue
                        }
                    }
                    next == 'u' && i + 2 < n && input[i + 2] == '{' -> {
                        val close = input.indexOf('}', i + 3)
                        if (close in (i + 4)..(i + 9)) {
                            val cp = input.substring(i + 3, close).toIntOrNull(16)
                            if (cp != null && cp in 32..0x10FFFF && cp != '"'.code && cp != '\''.code && cp != '\\'.code) {
                                out.appendCodePoint(cp)
                                i = close + 1
                                continue
                            }
                        }
                    }
                    next == 'u' && i + 5 < n -> {
                        val code = input.substring(i + 2, i + 6).toIntOrNull(16)
                        if (code != null && code >= 32 && code != 127 && code != '"'.code && code != '\''.code && code != '\\'.code) {
                            out.append(code.toChar())
                            i += 6
                            continue
                        }
                    }
                }
            }
            out.append(c)
            i++
        }
        return out.toString()
    }

    /**
     * Single-pass brace/semicolon JS formatter that preserves strings, template literals, and comments.
     */
    internal fun formatMinifiedJs(src: String): String {
        val sb = StringBuilder(minOf((src.length * 1.35).toInt(), MAX_FORMATTED_CHARS + 1024))
        var indent = 0
        var inSingle = false
        var inDouble = false
        var inTemplate = false
        var inLineComment = false
        var inBlockComment = false
        var parenDepth = 0
        var escaped = false
        var atLineStart = true

        fun appendIndent() {
            repeat(indent.coerceIn(0, 16)) { sb.append("  ") }
        }

        fun newline() {
            if (sb.length >= MAX_FORMATTED_CHARS) return
            // Trim trailing spaces on current line
            while (sb.isNotEmpty() && sb[sb.length - 1] == ' ') {
                sb.setLength(sb.length - 1)
            }
            if (sb.isNotEmpty() && sb[sb.length - 1] != '\n') {
                sb.append('\n')
            }
            atLineStart = true
        }

        val n = src.length
        var i = 0
        while (i < n && sb.length < MAX_FORMATTED_CHARS) {
            val ch = src[i]
            val next = if (i + 1 < n) src[i + 1] else '\u0000'

            if (inLineComment) {
                sb.append(ch)
                if (ch == '\n') {
                    inLineComment = false
                    atLineStart = true
                }
                i++
                continue
            }

            if (inBlockComment) {
                sb.append(ch)
                if (ch == '*' && next == '/') {
                    sb.append('/')
                    inBlockComment = false
                    i += 2
                    continue
                }
                if (ch == '\n') atLineStart = true
                i++
                continue
            }

            if (inSingle || inDouble || inTemplate) {
                if (atLineStart && ch != '\n') {
                    appendIndent()
                    atLineStart = false
                }
                sb.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (inSingle && ch == '\'') {
                    inSingle = false
                } else if (inDouble && ch == '"') {
                    inDouble = false
                } else if (inTemplate && ch == '`') {
                    inTemplate = false
                }
                i++
                continue
            }

            if (ch == '/' && next == '/') {
                if (atLineStart) {
                    appendIndent()
                    atLineStart = false
                }
                sb.append("//")
                inLineComment = true
                i += 2
                continue
            }
            if (ch == '/' && next == '*') {
                if (atLineStart) {
                    appendIndent()
                    atLineStart = false
                }
                sb.append("/*")
                inBlockComment = true
                i += 2
                continue
            }

            when (ch) {
                '\r', '\n' -> {
                    if (!atLineStart) newline()
                }
                '\t', ' ' -> {
                    if (!atLineStart && sb.isNotEmpty() && sb[sb.length - 1] != ' ') {
                        sb.append(' ')
                    }
                }
                '\'' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    inSingle = true
                    sb.append(ch)
                }
                '"' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    inDouble = true
                    sb.append(ch)
                }
                '`' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    inTemplate = true
                    sb.append(ch)
                }
                '(' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    parenDepth++
                    sb.append(ch)
                }
                ')' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    parenDepth = (parenDepth - 1).coerceAtLeast(0)
                    sb.append(ch)
                }
                '{' -> {
                    if (atLineStart) {
                        appendIndent()
                    } else if (sb.isNotEmpty() && sb[sb.length - 1] != ' ' && sb[sb.length - 1] != '(') {
                        sb.append(' ')
                    }
                    sb.append('{')
                    indent++
                    newline()
                }
                '}' -> {
                    indent = (indent - 1).coerceAtLeast(0)
                    if (!atLineStart) newline()
                    appendIndent()
                    atLineStart = false
                    sb.append('}')
                    if (next != ';' && next != ',' && next != ')' && next != ']' && next != '.') {
                        newline()
                    }
                }
                ';' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    sb.append(';')
                    if (parenDepth == 0) {
                        newline()
                    } else {
                        sb.append(' ')
                    }
                }
                ',' -> {
                    if (atLineStart) { appendIndent(); atLineStart = false }
                    sb.append(", ")
                }
                else -> {
                    if (atLineStart) {
                        appendIndent()
                        atLineStart = false
                    }
                    sb.append(ch)
                }
            }
            i++
        }
        return sb.toString()
    }

    private fun annotateBundleModules(js: String): String {
        var idx = 0
        val withMetro = METRO_MODULE_START_REGEX.replace(js) { match ->
            idx++
            "\n// === Metro Module #$idx ===\n${match.value}"
        }
        return withMetro
    }

    companion object {
        private const val MAX_BUNDLE_READ_BYTES = 8 * 1024 * 1024
        private const val MAX_FORMAT_INPUT_CHARS = 1_500_000
        private const val MAX_FORMATTED_CHARS = 1_200_000
        private val OBFUSCATED_HEX_VAR_REGEX = Regex("""\b_0x[0-9a-fA-F]{3,8}\b""")
        private val HEX_ESCAPE_REGEX = Regex("""\\x[0-9a-fA-F]{2}""")
        private val METRO_MODULE_START_REGEX = Regex("""(?m)^__d\(""")
    }
}
