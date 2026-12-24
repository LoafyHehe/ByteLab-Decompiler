package com.example.core.engine

import kotlinx.serialization.Serializable
import java.io.File
import java.util.zip.ZipFile

/**
 * Pure-JVM static inspector for HTML/DOM, CSS, JS/TS, and client storage artifacts
 * inside Tauri, Electron, or general web/hybrid archives.
 *
 * Clearly distinguishes static archive inspection from live CDP runtime debugging.
 */
object WebInspectorAnalyzer {

    @Serializable
    data class DomNodeSummary(
        val tag: String,
        val id: String? = null,
        val classes: List<String> = emptyList(),
        val depth: Int = 0,
        val excerpt: String = ""
    )

    @Serializable
    data class ScriptSummary(
        val path: String,
        val sizeBytes: Long,
        val imports: List<String> = emptyList(),
        val functions: List<String> = emptyList(),
        val eventListeners: List<String> = emptyList(),
        val hasSourceMap: Boolean = false
    )

    @Serializable
    data class StyleSummary(
        val path: String,
        val sizeBytes: Long,
        val selectorCount: Int = 0,
        val customProperties: List<String> = emptyList()
    )

    @Serializable
    data class StorageUsageHint(
        val api: String,
        val filePath: String,
        val keyHint: String? = null
    )

    @Serializable
    data class StaticInspectionReport(
        val sourceName: String,
        val htmlFiles: List<String> = emptyList(),
        val domNodes: List<DomNodeSummary> = emptyList(),
        val scripts: List<ScriptSummary> = emptyList(),
        val styles: List<StyleSummary> = emptyList(),
        val storageHints: List<StorageUsageHint> = emptyList(),
        val cspHeaderHint: String? = null,
        val limitations: List<String> = emptyList()
    )

    private val HTML_TAG_REGEX = Regex("""<(/?)([a-zA-Z][a-zA-Z0-9-]*)\b([^>]*)>""")
    private val ID_ATTR_REGEX = Regex("""\bid\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val CLASS_ATTR_REGEX = Regex("""\bclass\s*=\s*["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val CSP_META_REGEX = Regex("""http-equiv\s*=\s*["']Content-Security-Policy["'][^>]*\bcontent\s*=\s*(?:"([^"]*)"|'([^']*)')""", RegexOption.IGNORE_CASE)
    private val JS_FUNC_REGEX = Regex("""(?:function\s+([A-Za-z_$][A-Za-z0-9_$]*)|(?:const|let|var)\s+([A-Za-z_$][A-Za-z0-9_$]*)\s*=\s*(?:async\s*)?\()""")
    private val JS_IMPORT_REGEX = Regex("""(?:import\s+[^;'"\n]*?from\s+["']([^"']+)["']|require\(["']([^"']+)["']\))""")
    private val EVENT_LISTENER_REGEX = Regex("""addEventListener\(\s*["']([A-Za-z0-9:_-]+)["']""")
    private val STORAGE_REGEX = Regex("""\b(localStorage|sessionStorage|indexedDB|caches\.open)(?:\.(?:getItem|setItem|removeItem|open)\(\s*["']([^"']+)["'])?""")
    private val CSS_VAR_REGEX = Regex("""--[a-zA-Z0-9_-]{2,40}""")
    private val VOID_TAGS = setOf("area", "base", "br", "col", "embed", "hr", "img", "input", "link", "meta", "param", "source", "track", "wbr")

    fun inspectArchive(file: File): StaticInspectionReport {
        if (!file.exists() || !file.isFile) {
            return StaticInspectionReport(
                sourceName = file.name,
                limitations = listOf("Selected archive file was not found.")
            )
        }
        val htmlFiles = ArrayList<String>()
        val domNodes = ArrayList<DomNodeSummary>()
        val scripts = ArrayList<ScriptSummary>()
        val styles = ArrayList<StyleSummary>()
        val storageHints = ArrayList<StorageUsageHint>()
        var csp: String? = null

        runCatching {
            ZipFile(file).use { zip ->
                val allNames = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toSet()
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    if (entry.isDirectory) continue
                    val lower = entry.name.lowercase()
                    when {
                        lower.endsWith(".html") || lower.endsWith(".htm") -> {
                            htmlFiles.add(entry.name)
                            if (domNodes.size < 160) {
                                val text = readBoundedText(zip, entry, 128 * 1024)
                                if (csp == null) {
                                    csp = CSP_META_REGEX.find(text)?.let { m ->
                                        m.groupValues[1].ifBlank { m.groupValues[2] }.takeIf { it.isNotBlank() }
                                    }
                                }
                                domNodes.addAll(parseDomOutline(text, maxNodes = 160 - domNodes.size))
                                collectStorageHints(entry.name, text, storageHints)
                            }
                        }
                        (lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs") || lower.endsWith(".ts") || lower.endsWith(".tsx")) &&
                            !lower.contains("node_modules/") && scripts.size < 80 -> {
                            val text = readBoundedText(zip, entry, 192 * 1024)
                            scripts.add(
                                analyzeScript(
                                    path = entry.name,
                                    sizeBytes = entry.size.coerceAtLeast(text.length.toLong()),
                                    code = text,
                                    hasSourceMap = allNames.contains("${entry.name}.map")
                                )
                            )
                            collectStorageHints(entry.name, text, storageHints)
                        }
                        (lower.endsWith(".css") || lower.endsWith(".scss")) && styles.size < 60 -> {
                            val text = readBoundedText(zip, entry, 128 * 1024)
                            styles.add(analyzeStyle(entry.name, entry.size.coerceAtLeast(text.length.toLong()), text))
                        }
                    }
                }
            }
        }

        return StaticInspectionReport(
            sourceName = file.name,
            htmlFiles = htmlFiles.take(40),
            domNodes = domNodes,
            scripts = scripts,
            styles = styles,
            storageHints = storageHints.distinct().take(60),
            cspHeaderHint = csp,
            limitations = listOf(
                "Static analysis mode: live breakpoints, call stacks, and real-time network traffic capture require an active Chromium/WebView2 remote debugging port (--remote-debugging-port) via ByteLab Desktop CDP Inspector."
            )
        )
    }

    fun inspectRawHtml(name: String, html: String): StaticInspectionReport {
        val storage = ArrayList<StorageUsageHint>()
        collectStorageHints(name, html, storage)
        return StaticInspectionReport(
            sourceName = name,
            htmlFiles = listOf(name),
            domNodes = parseDomOutline(html, maxNodes = 160),
            scripts = emptyList(),
            styles = emptyList(),
            storageHints = storage,
            cspHeaderHint = CSP_META_REGEX.find(html)?.let { m ->
                m.groupValues[1].ifBlank { m.groupValues[2] }.takeIf { it.isNotBlank() }
            },
            limitations = listOf("Static HTML outline only. Attach a live CDP target on Desktop for computed styles and network logs.")
        )
    }

    fun parseDomOutline(html: String, maxNodes: Int = 120): List<DomNodeSummary> {
        val out = ArrayList<DomNodeSummary>()
        var depth = 0
        for (m in HTML_TAG_REGEX.findAll(html)) {
            if (out.size >= maxNodes) break
            val isClosing = m.groupValues[1] == "/"
            val tag = m.groupValues[2].lowercase()
            val attrs = m.groupValues[3]
            val selfClosing = attrs.trimEnd().endsWith("/") || tag in VOID_TAGS
            if (isClosing) {
                depth = (depth - 1).coerceAtLeast(0)
                continue
            }
            val id = ID_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)
            val classes = CLASS_ATTR_REGEX.find(attrs)?.groupValues?.getOrNull(1)
                ?.split(Regex("""\s+"""))?.filter { it.isNotBlank() }?.take(5).orEmpty()
            val excerpt = buildString {
                append("<$tag")
                if (id != null) append(" id=\"$id\"")
                if (classes.isNotEmpty()) append(" class=\"${classes.joinToString(" ")}\"")
                append(if (selfClosing) " />" else ">")
            }
            out.add(DomNodeSummary(tag = tag, id = id, classes = classes, depth = depth.coerceAtMost(12), excerpt = excerpt))
            if (!selfClosing) depth++
        }
        return out
    }

    fun analyzeScript(path: String, sizeBytes: Long, code: String, hasSourceMap: Boolean = false): ScriptSummary {
        val imports = JS_IMPORT_REGEX.findAll(code)
            .mapNotNull { it.groupValues[1].ifBlank { it.groupValues[2] }.takeIf(String::isNotBlank) }
            .distinct().take(20).toList()
        val funcs = JS_FUNC_REGEX.findAll(code)
            .mapNotNull { it.groupValues[1].ifBlank { it.groupValues[2] }.takeIf(String::isNotBlank) }
            .distinct().take(24).toList()
        val listeners = EVENT_LISTENER_REGEX.findAll(code)
            .map { it.groupValues[1] }
            .distinct().take(16).toList()
        return ScriptSummary(
            path = path,
            sizeBytes = sizeBytes,
            imports = imports,
            functions = funcs,
            eventListeners = listeners,
            hasSourceMap = hasSourceMap
        )
    }

    fun analyzeStyle(path: String, sizeBytes: Long, css: String): StyleSummary {
        val selectors = css.count { it == '{' }
        val vars = CSS_VAR_REGEX.findAll(css).map { it.value }.distinct().take(24).toList()
        return StyleSummary(
            path = path,
            sizeBytes = sizeBytes,
            selectorCount = selectors,
            customProperties = vars
        )
    }

    private fun collectStorageHints(path: String, code: String, out: MutableList<StorageUsageHint>) {
        STORAGE_REGEX.findAll(code).take(20).forEach { m ->
            out.add(
                StorageUsageHint(
                    api = m.groupValues[1],
                    filePath = path,
                    keyHint = m.groupValues.getOrNull(2)?.takeIf { it.isNotBlank() }
                )
            )
        }
    }

    private fun readBoundedText(zip: ZipFile, entry: java.util.zip.ZipEntry, maxBytes: Int): String {
        return zip.getInputStream(entry).use { inp ->
            val buf = ByteArray(maxBytes)
            var total = 0
            while (total < maxBytes) {
                val r = inp.read(buf, total, maxBytes - total)
                if (r <= 0) break
                total += r
            }
            String(buf, 0, total, Charsets.UTF_8)
        }
    }
}
