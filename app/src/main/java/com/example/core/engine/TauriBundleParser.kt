package com.example.core.engine

import com.example.core.nativecore.NativeBridge
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

/**
 * Detects and parses Tauri v1/v2 desktop and mobile application bundles (ZIP/MSI/App/DEB/AppImage
 * payloads or standalone Rust PE/ELF/Mach-O executables).
 *
 * Strictly distinguishes extracted original frontend/config assets from inferred metadata and
 * compiled Rust native binaries (whose original `.rs` source cannot be automatically restored).
 */
object TauriBundleParser {

    private val TAURI_BINARY_MARKERS = listOf(
        "tauri::",
        "tauri-runtime",
        "tauri_runtime",
        "__TAURI__",
        "__TAURI_INTERNALS__",
        "tauri.localhost",
        "ipc://localhost",
        "tauri://localhost",
        "wry::webview",
        "tao::window",
        "WebView2Loader.dll",
        "tauri-plugin-"
    )

    private val PLUGIN_REGEX = Regex("""tauri-plugin-([a-z0-9_-]{2,32})""", RegexOption.IGNORE_CASE)
    private val CRATE_REGEX = Regex("""(?:cargo[\\/]registry[\\/]src[\\/][^\\/]+[\\/])([a-zA-Z0-9_-]{2,48}-\d+\.\d+\.\d+)""")
    private val MAX_BINARY_SCAN_BYTES = 16 * 1024 * 1024

    @Serializable
    data class TauriConfigSummary(
        val appName: String? = null,
        val productName: String? = null,
        val identifier: String? = null,
        val version: String? = null,
        val majorVersion: String = "Tauri",
        val csp: String? = null,
        val frontendDist: String? = null,
        val devUrl: String? = null,
        val windowCount: Int = 0,
        val windowTitles: List<String> = emptyList(),
        val plugins: List<String> = emptyList(),
        val permissionsOrAllowlist: List<String> = emptyList(),
        val rawConfigJson: String? = null,
        val configPath: String? = null
    )

    @Serializable
    data class TauriAssetEntry(
        val archivePath: String,
        val relativePath: String,
        val sizeBytes: Long,
        val isFrontendAsset: Boolean,
        val isConfig: Boolean,
        val isRustBinary: Boolean,
        val isWebViewRuntime: Boolean
    )

    @Serializable
    data class TauriInspectionResult(
        val isTauriApp: Boolean,
        val confidence: Float,
        val tauriVersionLabel: String,
        val bundleFormat: String,
        val evidence: List<String>,
        val config: TauriConfigSummary? = null,
        val detectedPlugins: List<String> = emptyList(),
        val detectedCrates: List<String> = emptyList(),
        val entries: List<TauriAssetEntry> = emptyList(),
        val rustBinaryPath: String? = null,
        val rustBinaryTriageJson: String? = null,
        val hasEmbeddedConfigFragment: Boolean = false,
        val recoveryLimitations: List<String> = emptyList()
    )

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    fun inspectArchive(
        archiveFile: File,
        entries: List<ArchiveEntryMeta>,
        archiveReader: StreamingArchiveReader
    ): TauriInspectionResult {
        val evidence = ArrayList<String>()
        val plugins = LinkedHashSet<String>()
        val crates = LinkedHashSet<String>()
        var score = 0f

        val configEntry = entries.firstOrNull {
            !it.isDirectory && (
                it.path.endsWith("tauri.conf.json", ignoreCase = true) ||
                    it.path.endsWith("tauri.conf.json5", ignoreCase = true) ||
                    it.path.endsWith("tauri.windows.conf.json", ignoreCase = true) ||
                    it.path.endsWith("tauri.macos.conf.json", ignoreCase = true) ||
                    it.path.endsWith("tauri.linux.conf.json", ignoreCase = true)
                )
        }
        val cargoTomlEntry = entries.firstOrNull {
            !it.isDirectory && it.path.endsWith("Cargo.toml", ignoreCase = true) &&
                (it.path.contains("src-tauri", ignoreCase = true) || it.sizeBytesSafe() < 128 * 1024)
        }
        val webView2Entry = entries.firstOrNull {
            !it.isDirectory && it.path.substringAfterLast('/').equals("WebView2Loader.dll", ignoreCase = true)
        }
        val hasCapabilities = entries.any {
            !it.isDirectory && (it.path.contains("capabilities/", ignoreCase = true) && it.path.endsWith(".json", ignoreCase = true))
        }
        val hasSrcTauri = entries.any { it.path.contains("src-tauri/", ignoreCase = true) }
        val hasIndexHtml = entries.any { !it.isDirectory && it.path.endsWith("index.html", ignoreCase = true) }
        val hasTauriPluginDir = entries.any { it.path.contains("tauri-plugin-", ignoreCase = true) }

        if (configEntry != null) {
            score += 0.65f
            evidence.add("Found Tauri config: ${configEntry.path}")
        }
        if (hasSrcTauri) {
            score += 0.30f
            evidence.add("Found src-tauri/ project layout")
        }
        if (webView2Entry != null) {
            score += 0.25f
            evidence.add("Found WebView2Loader.dll (Windows Tauri WebView runtime)")
        }
        if (hasCapabilities) {
            score += 0.25f
            evidence.add("Found Tauri v2 capabilities/*.json permission definitions")
        }
        if (hasTauriPluginDir) {
            score += 0.15f
            evidence.add("Found Tauri plugin artifacts")
        }

        var configSummary: TauriConfigSummary? = null
        if (configEntry != null) {
            runCatching {
                val read = archiveReader.readEntryBounded(archiveFile, configEntry.path, 256 * 1024)
                val text = String(read.bytes, Charsets.UTF_8)
                configSummary = parseTauriConfigJson(text, configEntry.path)
                configSummary?.plugins?.let { plugins.addAll(it) }
            }
        }

        if (cargoTomlEntry != null) {
            runCatching {
                val read = archiveReader.readEntryBounded(archiveFile, cargoTomlEntry.path, 128 * 1024)
                val text = String(read.bytes, Charsets.UTF_8)
                if (text.contains("tauri", ignoreCase = true)) {
                    score += 0.35f
                    evidence.add("Cargo.toml declares tauri dependency (${cargoTomlEntry.path})")
                    PLUGIN_REGEX.findAll(text).forEach { m -> plugins.add("tauri-plugin-${m.groupValues[1].lowercase()}") }
                }
            }
        }

        // Probe largest candidate native executable/library in archive for Tauri/WRY Rust markers
        val nativeCandidate = entries
            .filter { !it.isDirectory }
            .filter { e ->
                val l = e.path.lowercase()
                (l.endsWith(".exe") || (!l.contains('.') && e.path.contains("MacOS/")) ||
                    (l.endsWith(".so") && !l.contains("libflutter") && !l.contains("libunity") && !l.contains("libreactnative"))) &&
                    e.uncompressedSize in 64_000L..64_000_000L
            }
            .sortedByDescending { it.uncompressedSize }
            .firstOrNull { !it.path.substringAfterLast('/').equals("WebView2Loader.dll", ignoreCase = true) }

        if (nativeCandidate != null && score < 0.9f) {
            runCatching {
                val read = archiveReader.readEntryBounded(archiveFile, nativeCandidate.path, 4 * 1024 * 1024)
                val markerHits = findBinaryMarkers(read.bytes)
                if (markerHits.isNotEmpty()) {
                    score += (0.20f + markerHits.size * 0.12f).coerceAtMost(0.75f)
                    evidence.add("Binary ${nativeCandidate.path} contains Tauri markers: ${markerHits.take(4).joinToString(", ")}")
                    extractPluginsAndCrates(read.bytes, plugins, crates)
                }
            }
        }

        // Also scan filename markers for plugin names
        entries.forEach { e ->
            PLUGIN_REGEX.findAll(e.path).forEach { m -> plugins.add("tauri-plugin-${m.groupValues[1].lowercase()}") }
        }

        val isTauri = score >= 0.50f || (configEntry != null)
        if (!isTauri) {
            return TauriInspectionResult(
                isTauriApp = false,
                confidence = score.coerceIn(0f, 0.49f),
                tauriVersionLabel = "Unknown",
                bundleFormat = "none",
                evidence = evidence
            )
        }

        val bundleFormat = when {
            entries.any { it.path.contains(".app/Contents/", ignoreCase = true) } -> "macOS .app Bundle (Tauri)"
            webView2Entry != null -> "Windows Desktop Package (Tauri + WebView2)"
            entries.any { it.path.endsWith(".deb", ignoreCase = true) } -> "Debian Package (.deb / Tauri)"
            hasSrcTauri -> "Tauri Source / Project Archive"
            hasCapabilities -> "Tauri v2 Bundle"
            hasIndexHtml -> "Tauri Web + Native Archive"
            else -> "Tauri Application Bundle"
        }

        val versionLabel = configSummary?.majorVersion?.takeIf { it != "Tauri" }
            ?: if (hasCapabilities || evidence.any { it.contains("v2") }) "Tauri v2" else "Tauri v1/v2"

        val assetEntries = entries
            .filter { !it.isDirectory }
            .filter { e -> isRelevantTauriEntry(e.path) }
            .take(400)
            .map { e ->
                val lower = e.path.lowercase()
                val isConfig = lower.endsWith("tauri.conf.json") || lower.endsWith("tauri.conf.json5") ||
                    lower.endsWith("cargo.toml") || lower.endsWith("cargo.lock") ||
                    (lower.contains("capabilities/") && lower.endsWith(".json")) ||
                    lower.endsWith("package.json")
                val isWebView = lower.endsWith("webview2loader.dll")
                val isRustBin = e.path == nativeCandidate?.path ||
                    ((lower.endsWith(".exe") || (lower.endsWith(".dll") && !isWebView)) && lower.contains("tauri"))
                val isFrontend = lower.endsWith(".html") || lower.endsWith(".htm") ||
                    lower.endsWith(".js") || lower.endsWith(".mjs") || lower.endsWith(".cjs") ||
                    lower.endsWith(".ts") || lower.endsWith(".tsx") || lower.endsWith(".jsx") ||
                    lower.endsWith(".css") || lower.endsWith(".scss") || lower.endsWith(".svg") ||
                    lower.endsWith(".wasm") || lower.endsWith(".map") || lower.endsWith(".webmanifest")
                val rel = e.path.trimStart('/')
                TauriAssetEntry(
                    archivePath = e.path,
                    relativePath = rel,
                    sizeBytes = e.uncompressedSize.coerceAtLeast(0L),
                    isFrontendAsset = isFrontend,
                    isConfig = isConfig,
                    isRustBinary = isRustBin,
                    isWebViewRuntime = isWebView
                )
            }

        return TauriInspectionResult(
            isTauriApp = true,
            confidence = score.coerceIn(0.55f, 0.99f),
            tauriVersionLabel = versionLabel,
            bundleFormat = bundleFormat,
            evidence = evidence.distinct(),
            config = configSummary,
            detectedPlugins = plugins.sorted().take(40),
            detectedCrates = crates.sorted().take(60),
            entries = assetEntries,
            rustBinaryPath = nativeCandidate?.path,
            recoveryLimitations = defaultLimitations()
        )
    }

    /**
     * Scans a standalone PE / ELF / Mach-O binary for Tauri + WRY + Tao Rust runtime markers.
     */
    fun inspectStandaloneBinary(file: File): TauriInspectionResult {
        if (!file.exists() || !file.isFile || file.length() < 4096L) {
            return TauriInspectionResult(
                isTauriApp = false,
                confidence = 0f,
                tauriVersionLabel = "Unknown",
                bundleFormat = "none",
                evidence = emptyList()
            )
        }

        val scanLen = file.length().coerceAtMost(MAX_BINARY_SCAN_BYTES.toLong()).toInt()
        val bytes = ByteArray(scanLen)
        val read = runCatching {
            file.inputStream().use { inp ->
                var off = 0
                while (off < scanLen) {
                    val r = inp.read(bytes, off, scanLen - off)
                    if (r <= 0) break
                    off += r
                }
                off
            }
        }.getOrDefault(0)
        if (read <= 0) {
            return TauriInspectionResult(
                isTauriApp = false,
                confidence = 0f,
                tauriVersionLabel = "Unknown",
                bundleFormat = "none",
                evidence = emptyList()
            )
        }
        val slice = if (read == bytes.size) bytes else bytes.copyOf(read)
        val markers = findBinaryMarkers(slice)
        val hasCorePair = markers.size >= 2 ||
            (markers.any { it.contains("tauri", true) } && markers.any { it.contains("wry", true) || it.contains("tao", true) || it.contains("WebView2", true) })

        if (!hasCorePair) {
            return TauriInspectionResult(
                isTauriApp = false,
                confidence = (markers.size * 0.15f).coerceAtMost(0.4f),
                tauriVersionLabel = "Unknown",
                bundleFormat = "none",
                evidence = if (markers.isEmpty()) emptyList() else listOf("Partial marker hit: ${markers.joinToString()}")
            )
        }

        val plugins = LinkedHashSet<String>()
        val crates = LinkedHashSet<String>()
        extractPluginsAndCrates(slice, plugins, crates)

        val embeddedConfig = tryExtractEmbeddedConfigJson(slice)
        val configSummary = embeddedConfig?.let { parseTauriConfigJson(it, "${file.name} (embedded JSON)") }
        configSummary?.plugins?.let { plugins.addAll(it) }

        val triageJson = if (NativeBridge.isAvailable) {
            NativeBridge.triageBinaryJson(file.absolutePath)
        } else {
            null
        }

        val isV2 = markers.any { it.contains("__TAURI_INTERNALS__") } ||
            configSummary?.majorVersion == "Tauri v2"
        val versionLabel = if (isV2) "Tauri v2" else "Tauri v1/v2"
        val formatLabel = when (file.extension.lowercase()) {
            "exe" -> "Standalone Windows Tauri Executable (.exe)"
            "dll" -> "Windows Tauri Native Library (.dll)"
            "so" -> "Linux/Android Tauri ELF Library (.so)"
            else -> "Standalone Tauri Native Binary"
        }

        return TauriInspectionResult(
            isTauriApp = true,
            confidence = (0.62f + markers.size * 0.06f).coerceAtMost(0.95f),
            tauriVersionLabel = versionLabel,
            bundleFormat = formatLabel,
            evidence = listOf(
                "Tauri runtime markers found: ${markers.joinToString(", ")}",
                if (embeddedConfig != null) "Recovered embedded Tauri JSON configuration fragment" else "No plain-text embedded tauri.conf.json found (likely compiled/compressed via tauri-build)."
            ),
            config = configSummary,
            detectedPlugins = plugins.sorted().take(40),
            detectedCrates = crates.sorted().take(60),
            rustBinaryPath = file.name,
            rustBinaryTriageJson = triageJson,
            hasEmbeddedConfigFragment = embeddedConfig != null,
            recoveryLimitations = defaultLimitations()
        )
    }

    fun parseTauriConfigJson(rawText: String, configPath: String): TauriConfigSummary? {
        return runCatching {
            val root = json.parseToJsonElement(rawText).jsonObject
            val packageObj = root["package"] as? JsonObject
            val buildObj = root["build"] as? JsonObject
            val tauriObj = root["tauri"] as? JsonObject
            val appObj = root["app"] as? JsonObject

            val isV2 = root.containsKey("identifier") || root.containsKey("productName") || appObj != null
            val productName = root["productName"]?.jsonPrimitive?.contentOrNull
                ?: packageObj?.get("productName")?.jsonPrimitive?.contentOrNull
            val appName = productName ?: packageObj?.get("name")?.jsonPrimitive?.contentOrNull
            val version = root["version"]?.jsonPrimitive?.contentOrNull
                ?: packageObj?.get("version")?.jsonPrimitive?.contentOrNull
            val identifier = root["identifier"]?.jsonPrimitive?.contentOrNull
                ?: (tauriObj?.get("bundle") as? JsonObject)?.get("identifier")?.jsonPrimitive?.contentOrNull

            val csp = (appObj?.get("security") as? JsonObject)?.get("csp")?.jsonPrimitive?.contentOrNull
                ?: (tauriObj?.get("security") as? JsonObject)?.get("csp")?.jsonPrimitive?.contentOrNull
            val frontendDist = buildObj?.get("frontendDist")?.jsonPrimitive?.contentOrNull
                ?: buildObj?.get("distDir")?.jsonPrimitive?.contentOrNull
            val devUrl = buildObj?.get("devUrl")?.jsonPrimitive?.contentOrNull
                ?: buildObj?.get("devPath")?.jsonPrimitive?.contentOrNull

            val windowsArr = (appObj?.get("windows") as? JsonArray)
                ?: (tauriObj?.get("windows") as? JsonArray)
            val windowTitles = windowsArr?.mapNotNull { el ->
                (el as? JsonObject)?.get("title")?.jsonPrimitive?.contentOrNull
            }.orEmpty()

            val pluginsObj = root["plugins"] as? JsonObject
            val plugins = pluginsObj?.keys?.sorted().orEmpty()

            val allowlistKeys = ArrayList<String>()
            (tauriObj?.get("allowlist") as? JsonObject)?.forEach { (k, v) ->
                if (v is JsonObject) {
                    val enabled = v.entries.filter { it.value.jsonPrimitiveOrNull()?.booleanOrNull == true }.map { "$k.${it.key}" }
                    allowlistKeys.addAll(enabled)
                } else if (v.jsonPrimitiveOrNull()?.booleanOrNull == true) {
                    allowlistKeys.add(k)
                }
            }
            (appObj?.get("security") as? JsonObject)?.get("capabilities")?.let { cap ->
                if (cap is JsonArray) {
                    cap.forEach { item ->
                        item.jsonPrimitiveOrNull()?.contentOrNull?.let { allowlistKeys.add("capability:$it") }
                    }
                }
            }

            TauriConfigSummary(
                appName = appName,
                productName = productName,
                identifier = identifier,
                version = version,
                majorVersion = if (isV2) "Tauri v2" else "Tauri v1",
                csp = csp,
                frontendDist = frontendDist,
                devUrl = devUrl,
                windowCount = windowsArr?.size ?: 0,
                windowTitles = windowTitles,
                plugins = plugins,
                permissionsOrAllowlist = allowlistKeys.distinct().take(60),
                rawConfigJson = rawText.take(64_000),
                configPath = configPath
            )
        }.getOrNull()
    }

    private fun findBinaryMarkers(bytes: ByteArray): List<String> {
        val text = String(bytes, Charsets.ISO_8859_1)
        return TAURI_BINARY_MARKERS.filter { marker ->
            text.contains(marker, ignoreCase = false)
        }
    }

    private fun extractPluginsAndCrates(
        bytes: ByteArray,
        plugins: MutableSet<String>,
        crates: MutableSet<String>
    ) {
        val text = String(bytes, Charsets.ISO_8859_1)
        PLUGIN_REGEX.findAll(text).take(40).forEach { m ->
            plugins.add("tauri-plugin-${m.groupValues[1].lowercase()}")
        }
        CRATE_REGEX.findAll(text).take(60).forEach { m ->
            crates.add(m.groupValues[1])
        }
    }

    private fun tryExtractEmbeddedConfigJson(bytes: ByteArray): String? {
        val text = String(bytes, Charsets.ISO_8859_1)
        val anchor = text.indexOf("\"frontendDist\"").takeIf { it >= 0 }
            ?: text.indexOf("\"distDir\"").takeIf { it >= 0 }
            ?: text.indexOf("\"productName\"").takeIf { it >= 0 }
            ?: return null
        val start = text.lastIndexOf('{', startIndex = anchor).takeIf { it >= 0 && anchor - it < 2048 } ?: return null
        var depth = 0
        val maxEnd = minOf(text.length, start + 16_384)
        for (i in start until maxEnd) {
            when (text[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) {
                        val candidate = text.substring(start, i + 1)
                        if (candidate.contains("windows") || candidate.contains("identifier") || candidate.contains("devUrl") || candidate.contains("distDir")) {
                            return candidate
                        }
                        return null
                    }
                }
            }
        }
        return null
    }

    private fun isRelevantTauriEntry(path: String): Boolean {
        val lower = path.lowercase()
        return lower.endsWith("tauri.conf.json") ||
            lower.endsWith("tauri.conf.json5") ||
            lower.endsWith("cargo.toml") ||
            lower.endsWith("cargo.lock") ||
            lower.endsWith("package.json") ||
            lower.endsWith(".html") ||
            lower.endsWith(".htm") ||
            lower.endsWith(".js") ||
            lower.endsWith(".mjs") ||
            lower.endsWith(".cjs") ||
            lower.endsWith(".ts") ||
            lower.endsWith(".tsx") ||
            lower.endsWith(".jsx") ||
            lower.endsWith(".css") ||
            lower.endsWith(".scss") ||
            lower.endsWith(".svg") ||
            lower.endsWith(".wasm") ||
            lower.endsWith(".map") ||
            lower.endsWith(".json") ||
            lower.endsWith("webview2loader.dll") ||
            lower.contains("capabilities/") ||
            lower.contains("src-tauri/")
    }

    private fun ArchiveEntryMeta.sizeBytesSafe(): Long = uncompressedSize.coerceAtLeast(0L)

    private fun kotlinx.serialization.json.JsonElement.jsonPrimitiveOrNull() =
        this as? kotlinx.serialization.json.JsonPrimitive

    fun defaultLimitations(): List<String> = listOf(
        "Frontend assets (HTML/JS/TS/CSS/JSON) and plain-text tauri.conf.json extracted verbatim where unencrypted.",
        "Assets embedded inside compiled Rust binaries via `tauri::generate_context!()` are Brotli-compressed in `.rdata` and cannot always be extracted verbatim without target-specific unpackers.",
        "Compiled Rust machine code (PE/ELF/Mach-O) cannot be automatically restored to original `.rs` source; ByteLab reports crates, symbols, sections, entropy, and binary triage instead.",
        "For live DOM/JS/CSS inspection, run the Tauri app with WebView debugging enabled and connect ByteLab's Developer Console (CDP Inspector on Desktop)."
    )

    fun formatArchitectureReport(res: TauriInspectionResult): String = buildString {
        appendLine("# Tauri Application Analysis Report")
        appendLine()
        appendLine("- **Version**: ${res.tauriVersionLabel}")
        appendLine("- **Bundle Format**: ${res.bundleFormat}")
        appendLine("- **Confidence**: ${(res.confidence * 100).toInt()}%")
        res.rustBinaryPath?.let { appendLine("- **Native Binary**: `$it`") }
        appendLine()
        res.config?.let { cfg ->
            appendLine("## Configuration Metadata")
            cfg.productName?.let { appendLine("- **Product Name**: $it") }
            cfg.identifier?.let { appendLine("- **Identifier**: $it") }
            cfg.version?.let { appendLine("- **Version**: $it") }
            cfg.frontendDist?.let { appendLine("- **Frontend Dist**: `$it`") }
            cfg.devUrl?.let { appendLine("- **Dev URL**: `$it`") }
            cfg.csp?.let { appendLine("- **CSP**: `$it`") }
            appendLine("- **Windows**: ${cfg.windowCount} (${cfg.windowTitles.joinToString(", ").ifBlank { "untitled" }})")
            if (cfg.permissionsOrAllowlist.isNotEmpty()) {
                appendLine("- **Allowlist / Capabilities**: ${cfg.permissionsOrAllowlist.joinToString(", ")}")
            }
            appendLine()
        }
        if (res.detectedPlugins.isNotEmpty()) {
            appendLine("## Detected Tauri Plugins (${res.detectedPlugins.size})")
            res.detectedPlugins.forEach { appendLine("- `$it`") }
            appendLine()
        }
        if (res.detectedCrates.isNotEmpty()) {
            appendLine("## Detected Rust Crates (${res.detectedCrates.size})")
            res.detectedCrates.forEach { appendLine("- `$it`") }
            appendLine()
        }
        appendLine("## Detection Evidence")
        res.evidence.forEach { appendLine("- $it") }
        appendLine()
        appendLine("## Recovery Accuracy & Limitations")
        res.recoveryLimitations.forEach { appendLine("- $it") }
        if (!res.rustBinaryTriageJson.isNullOrBlank()) {
            appendLine()
            appendLine("## Native Rust Binary Triage (Rust Core)")
            appendLine("```json")
            appendLine(res.rustBinaryTriageJson.take(8000))
            appendLine("```")
        }
    }
}
