package com.example.core.engine

import java.io.File
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

/**
 * Pure-JVM implementation for Features #14, #16, and #18:
 * - #14 Project-Wide Regex Find & Replace (with match preview + patched export)
 * - #16 Project Dependency Tree (libraries, native .so/.dll libs, third-party packages)
 * - #18 Endpoint & Secret Extractor (URLs, IPs, webhooks, exposed keys/tokens)
 */
object ProjectToolsEngine {

    // === Feature #14: Regex Find & Replace ===
    data class RegexMatchLocation(
        val filePath: String,
        val lineNumber: Int,
        val lineText: String,
        val previewReplacedLine: String
    )

    data class RegexSearchReport(
        val pattern: String,
        val replacement: String,
        val filesMatched: Int,
        val totalMatches: Int,
        val matches: List<RegexMatchLocation>,
        val errorMessage: String? = null
    )

    fun searchProjectRegex(
        archiveFile: File,
        pattern: String,
        replacement: String,
        ignoreCase: Boolean = true,
        maxMatches: Int = 500
    ): RegexSearchReport {
        val regex = runCatching {
            val opts = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
            Regex(pattern, opts)
        }.getOrElse { err ->
            return RegexSearchReport(pattern, replacement, 0, 0, emptyList(), err.message ?: "Invalid regex")
        }

        if (!archiveFile.exists()) {
            return RegexSearchReport(pattern, replacement, 0, 0, emptyList(), "Target archive not found.")
        }

        val matches = ArrayList<RegexMatchLocation>()
        val matchedFiles = LinkedHashSet<String>()
        val isZip = StreamingArchiveReader().isZipArchive(archiveFile)

        if (isZip) {
            runCatching {
                ZipFile(archiveFile).use { zf ->
                    val entries = zf.entries().asSequence()
                        .filter { !it.isDirectory && it.size in 1..512_000 && isTextLikePath(it.name) }
                        .take(350)
                        .toList()
                    for (entry in entries) {
                        val bytes = zf.getInputStream(entry).use { it.readNBytes(256 * 1024) }
                        val text = if (entry.name.equals("AndroidManifest.xml", ignoreCase = true)) {
                            runCatching { AxmlDecoder.decode(bytes) }.getOrElse { String(bytes, StandardCharsets.UTF_8) }
                        } else {
                            String(bytes, StandardCharsets.UTF_8)
                        }
                        var lineNum = 0
                        for (line in text.lineSequence()) {
                            lineNum++
                            if (regex.containsMatchIn(line)) {
                                matchedFiles.add(entry.name)
                                val replaced = runCatching { regex.replace(line, replacement) }.getOrDefault(line)
                                matches.add(
                                    RegexMatchLocation(
                                        filePath = entry.name,
                                        lineNumber = lineNum,
                                        lineText = line.trim().take(220),
                                        previewReplacedLine = replaced.trim().take(220)
                                    )
                                )
                                if (matches.size >= maxMatches) break
                            }
                        }
                        if (matches.size >= maxMatches) break
                    }
                }
            }
        }

        return RegexSearchReport(
            pattern = pattern,
            replacement = replacement,
            filesMatched = matchedFiles.size,
            totalMatches = matches.size,
            matches = matches
        )
    }

    // === Feature #16: Project Dependency Tree ===
    data class DependencyNode(
        val name: String,
        val versionOrDetail: String,
        val source: String
    )

    data class DependencyGroup(
        val category: String,
        val items: List<DependencyNode>
    )

    fun extractDependencyTree(
        archiveFile: File,
        dexClasses: List<DexClassSummary> = emptyList(),
        elfLibs: List<String> = emptyList()
    ): List<DependencyGroup> {
        val androidX = LinkedHashSet<String>()
        val thirdPartyPackages = LinkedHashSet<String>()
        val versionArtifacts = LinkedHashMap<String, String>()
        val nativeLibs = LinkedHashSet<String>()
        val jsOrRustDeps = LinkedHashMap<String, String>()

        elfLibs.forEach { nativeLibs.add(it.substringAfterLast('/')) }

        for (cls in dexClasses) {
            val pkg = cls.packageName
            when {
                pkg.startsWith("androidx.") -> androidX.add(pkg.split('.').take(3).joinToString("."))
                pkg.startsWith("com.google.") || pkg.startsWith("okhttp3") || pkg.startsWith("retrofit2") ||
                    pkg.startsWith("io.ktor") || pkg.startsWith("kotlinx.") || pkg.startsWith("io.coil") ||
                    pkg.startsWith("org.apache.") || pkg.startsWith("com.squareup.") ||
                    pkg.startsWith("com.facebook.") || pkg.startsWith("com.airbnb.") -> {
                    thirdPartyPackages.add(pkg.split('.').take(3).joinToString("."))
                }
            }
        }

        if (archiveFile.exists() && StreamingArchiveReader().isZipArchive(archiveFile)) {
            runCatching {
                ZipFile(archiveFile).use { zf ->
                    val entries = zf.entries().asSequence().filter { !it.isDirectory }.toList()
                    for (entry in entries) {
                        val lower = entry.name.lowercase()
                        when {
                            lower.startsWith("meta-inf/") && lower.endsWith(".version") -> {
                                val ver = zf.getInputStream(entry).use { String(it.readNBytes(256), StandardCharsets.UTF_8) }.trim()
                                val lib = entry.name.substringAfterLast('/').removeSuffix(".version")
                                versionArtifacts[lib] = ver
                            }
                            lower.endsWith(".so") || lower.endsWith(".dll") || lower.endsWith(".dylib") -> {
                                nativeLibs.add(entry.name.substringAfterLast('/'))
                            }
                            lower.endsWith("package.json") && entry.size < 256_000 -> {
                                val text = zf.getInputStream(entry).use { String(it.readNBytes(128 * 1024), StandardCharsets.UTF_8) }
                                parsePackageJsonDeps(text, jsOrRustDeps)
                            }
                            lower.endsWith("cargo.toml") && entry.size < 128_000 -> {
                                val text = zf.getInputStream(entry).use { String(it.readNBytes(64 * 1024), StandardCharsets.UTF_8) }
                                parseCargoDeps(text, jsOrRustDeps)
                            }
                        }
                    }
                }
            }
        }

        val groups = ArrayList<DependencyGroup>()
        if (versionArtifacts.isNotEmpty()) {
            groups.add(
                DependencyGroup(
                    category = "Packaged Library Versions (META-INF)",
                    items = versionArtifacts.entries.sortedBy { it.key }.map { (k, v) ->
                        DependencyNode(k, v, "META-INF/*.version")
                    }
                )
            )
        }
        if (jsOrRustDeps.isNotEmpty()) {
            groups.add(
                DependencyGroup(
                    category = "JS / Tauri / Rust Dependencies",
                    items = jsOrRustDeps.entries.sortedBy { it.key }.map { (k, v) ->
                        DependencyNode(k, v, "package.json / Cargo.toml")
                    }
                )
            )
        }
        if (androidX.isNotEmpty()) {
            groups.add(
                DependencyGroup(
                    category = "AndroidX & Jetpack Modules",
                    items = androidX.sorted().map { DependencyNode(it, "DEX bytecode", "classes.dex") }
                )
            )
        }
        if (thirdPartyPackages.isNotEmpty()) {
            groups.add(
                DependencyGroup(
                    category = "Detected Third-Party SDKs",
                    items = thirdPartyPackages.sorted().map { DependencyNode(it, "DEX package", "classes.dex") }
                )
            )
        }
        if (nativeLibs.isNotEmpty()) {
            groups.add(
                DependencyGroup(
                    category = "Native & Dynamic Libraries",
                    items = nativeLibs.sorted().map { DependencyNode(it, "Native binary", "lib/ or bundle") }
                )
            )
        }
        return groups
    }

    // === Feature #18: Endpoint & Secret Extractor ===
    enum class FindingKind(val label: String) {
        WEBHOOK("Webhook"),
        SECRET_KEY("Potential Secret / Token"),
        ENDPOINT_URL("API / URL Endpoint"),
        IP_ADDRESS("IPv4 Endpoint")
    }

    data class ExtractedIndicator(
        val kind: FindingKind,
        val value: String,
        val sourceLocation: String,
        val riskNote: String
    )

    fun extractEndpointsAndSecrets(
        archiveFile: File,
        dexStrings: List<String> = emptyList(),
        maxFindings: Int = 350
    ): List<ExtractedIndicator> {
        val seen = LinkedHashSet<String>()
        val results = ArrayList<ExtractedIndicator>()

        val urlRegex = Regex("""https?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]{6,180}""")
        val wsRegex = Regex("""wss?://[A-Za-z0-9._~:/?#\[\]@!$&'()*+,;=%-]{6,180}""")
        val ipRegex = Regex("""\b(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)(?::\d{2,5})?\b""")
        val secretPatterns = listOf(
            "AWS Access Key" to Regex("""\bAKIA[0-9A-Z]{16}\b"""),
            "Google / Firebase API Key" to Regex("""\bAIza[0-9A-Za-z_-]{35}\b"""),
            "GitHub Token" to Regex("""\bgh[pousr]_[A-Za-z0-9_]{30,}\b"""),
            "Discord Webhook" to Regex("""https://(?:discord\.com|discordapp\.com)/api/webhooks/\d+/[A-Za-z0-9_-]+"""),
            "Slack Webhook" to Regex("""https://hooks\.slack\.com/services/[A-Za-z0-9/_-]+"""),
            "Stripe Live Secret" to Regex("""\bsk_live_[0-9a-zA-Z]{20,}\b"""),
            "Private Key Block" to Regex("""-----BEGIN (?:RSA |EC |OPENSSH )?PRIVATE KEY-----"""),
            "JWT Token" to Regex("""\beyJ[A-Za-z0-9_-]{12,}\.[A-Za-z0-9_-]{12,}\.[A-Za-z0-9_-]{12,}\b""")
        )

        fun scanChunk(text: String, sourceLabel: String) {
            if (results.size >= maxFindings) return
            for ((label, regex) in secretPatterns) {
                for (m in regex.findAll(text)) {
                    val v = m.value.take(160)
                    val kind = if (label.contains("Webhook")) FindingKind.WEBHOOK else FindingKind.SECRET_KEY
                    if (seen.add("${kind.name}:$v")) {
                        results.add(ExtractedIndicator(kind, v, sourceLabel, label))
                        if (results.size >= maxFindings) return
                    }
                }
            }
            for (m in urlRegex.findAll(text)) {
                val v = m.value.trimEnd('.', ',', '"', '\'', ')', ';')
                if (v.contains("schemas.android.com") || v.contains("www.w3.org") || v.contains("ns.adobe.com")) continue
                val kind = if (v.contains("webhook", ignoreCase = true)) FindingKind.WEBHOOK else FindingKind.ENDPOINT_URL
                if (seen.add("${kind.name}:$v")) {
                    results.add(ExtractedIndicator(kind, v, sourceLabel, if (v.startsWith("http://")) "Cleartext HTTP" else "HTTPS endpoint"))
                    if (results.size >= maxFindings) return
                }
            }
            for (m in wsRegex.findAll(text)) {
                val v = m.value
                if (seen.add("ENDPOINT:$v")) {
                    results.add(ExtractedIndicator(FindingKind.ENDPOINT_URL, v, sourceLabel, "WebSocket endpoint"))
                    if (results.size >= maxFindings) return
                }
            }
            for (m in ipRegex.findAll(text)) {
                val v = m.value
                if (v.startsWith("0.") || v.startsWith("127.0.0.") || v == "255.255.255.255") continue
                if (seen.add("IP:$v")) {
                    results.add(ExtractedIndicator(FindingKind.IP_ADDRESS, v, sourceLabel, "Direct IPv4 reference"))
                    if (results.size >= maxFindings) return
                }
            }
        }

        if (dexStrings.isNotEmpty()) {
            scanChunk(dexStrings.joinToString("\n"), "DEX string pool")
        }

        if (archiveFile.exists() && StreamingArchiveReader().isZipArchive(archiveFile)) {
            runCatching {
                ZipFile(archiveFile).use { zf ->
                    val candidateEntries = zf.entries().asSequence()
                        .filter {
                            !it.isDirectory && it.size in 1..2_500_000 && (
                                isTextLikePath(it.name) ||
                                    it.name.endsWith(".dex", ignoreCase = true) ||
                                    it.name.endsWith(".so", ignoreCase = true) ||
                                    it.name.endsWith(".dll", ignoreCase = true) ||
                                    it.name.endsWith(".arsc", ignoreCase = true)
                                )
                        }
                        .take(180)
                        .toList()

                    for (entry in candidateEntries) {
                        if (results.size >= maxFindings) break
                        val bytes = zf.getInputStream(entry).use { it.readNBytes(256 * 1024) }
                        val text = String(bytes, StandardCharsets.ISO_8859_1)
                        scanChunk(text, entry.name)
                    }
                }
            }
        } else if (archiveFile.exists() && archiveFile.isFile) {
            val bytes = archiveFile.inputStream().use { it.readNBytes(1024 * 1024) }
            scanChunk(String(bytes, StandardCharsets.ISO_8859_1), archiveFile.name)
        }

        return results.sortedBy { it.kind.ordinal }
    }

    private fun parsePackageJsonDeps(text: String, out: MutableMap<String, String>) {
        val depSection = Regex(""""(?:dependencies|devDependencies)"\s*:\s*\{([^}]*)\}""").findAll(text)
        val entryRegex = Regex(""""([^"]+)"\s*:\s*"([^"]+)"""")
        for (sec in depSection) {
            for (m in entryRegex.findAll(sec.groupValues[1])) {
                out[m.groupValues[1]] = m.groupValues[2]
            }
        }
    }

    private fun parseCargoDeps(text: String, out: MutableMap<String, String>) {
        var inDeps = false
        for (line in text.lineSequence()) {
            val t = line.trim()
            if (t.startsWith("[")) {
                inDeps = t.equals("[dependencies]", ignoreCase = true) || t.equals("[dev-dependencies]", ignoreCase = true)
                continue
            }
            if (inDeps && '=' in t && !t.startsWith("#")) {
                val k = t.substringBefore('=').trim()
                val v = t.substringAfter('=').trim().trim('"')
                if (k.isNotBlank()) out[k] = v.take(36)
            }
        }
    }

    private fun isTextLikePath(path: String): Boolean {
        val ext = path.substringAfterLast('.', "").lowercase()
        return ext in setOf("json", "xml", "js", "ts", "tsx", "jsx", "html", "htm", "css", "kt", "java", "py", "lua", "rs", "txt", "yml", "yaml", "properties", "toml", "env", "plist", "cs")
    }
}
