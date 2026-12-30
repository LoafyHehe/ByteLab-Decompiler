package com.example.core.engine

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.Locale
import kotlin.math.min

/**
 * Pure-JVM Godot (.pck / .res / .tscn / .tres) and Unity (.assets / UnityFS) inspector (#11 & #12).
 */
object GodotAndUnityParser {

    // ───────── Godot PCK ─────────

    data class GodotPckEntry(
        val path: String,
        val offset: Long,
        val sizeBytes: Long,
        val md5Hex: String,
        val flags: Int,
        val isEncrypted: Boolean = (flags and 1) != 0,
        val isRemoval: Boolean = (flags and 2) != 0,
        val isSparseExternal: Boolean = false
    )

    data class GodotPckCatalog(
        val packVersion: Int,
        val engineVersion: String,
        val fileBaseOffset: Long,
        val totalFiles: Int,
        val entries: List<GodotPckEntry>,
        val error: String? = null,
        val packFlags: Int = 0,
        val dirEncrypted: Boolean = false,
        val relFilebase: Boolean = false,
        val isSparse: Boolean = false,
        val hasProjectGodot: Boolean = false,
        val hasProjectBinary: Boolean = false,
        val gdCount: Int = 0,
        val gdcCount: Int = 0,
        val tscnCount: Int = 0,
        val tresCount: Int = 0,
        val remapCount: Int = 0,
        val importCount: Int = 0,
        val mediaCount: Int = 0
    )

    data class GodotRemapInfo(
        val path: String? = null,
        val importer: String? = null,
        val type: String? = null,
        val uid: String? = null
    )

    data class GdcInspectReport(
        val magic: String,
        val formatVersion: Int,
        val isGodot4: Boolean,
        val isCompressed: Boolean,
        val fileSize: Long,
        val identifiers: List<String>,
        val resourcePaths: List<String>,
        val autoloadRefs: List<String>,
        val likelyApiSymbols: List<String>,
        val reconstructedStub: String,
        val tokenCount: Int = 0,
        val disassembledLines: List<String> = emptyList()
    )

    fun isGodotPackPath(path: String): Boolean {
        val low = path.lowercase(Locale.US)
        return low.endsWith(".pck") || low.endsWith(".sparsepck")
    }

    fun parseGodotRemap(text: String): GodotRemapInfo {
        var path: String? = null
        var importer: String? = null
        var type: String? = null
        var uid: String? = null
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";") || line.startsWith("[")) continue
            val idx = line.indexOf('=')
            if (idx <= 0) continue
            val k = line.substring(0, idx).trim()
            val v = line.substring(idx + 1).trim().trim('"')
            when (k) {
                "path" -> path = v
                "importer" -> importer = v
                "type" -> type = v
                "uid" -> uid = v
            }
        }
        return GodotRemapInfo(path = path, importer = importer, type = type, uid = uid)
    }

    data class GodotProjectConfigReport(
        val ok: Boolean,
        val configVersion: Int,
        val projectName: String?,
        val mainScene: String?,
        val features: List<String>,
        val autoloads: List<Pair<String, String>>,
        val propertyCount: Int,
        val projectGodotIni: String,
        val error: String? = null
    )

    private fun align4(n: Int): Int = (n + 3) and 3.inv()

    private fun escapeGodotString(s: String): String = buildString(s.length) {
        for (ch in s) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    private data class DecodedVariant(
        val formatted: String,
        val rawString: String? = null,
        val stringList: List<String> = emptyList()
    )

    private fun readGodotVariant(bytes: ByteArray, posBox: IntArray): DecodedVariant? {
        val p = posBox[0]
        if (p + 4 > bytes.size) return null
        val header = ByteBuffer.wrap(bytes, p, 4).order(ByteOrder.LITTLE_ENDIAN).int
        posBox[0] = p + 4
        val vtype = header and 0xFFFF
        val flags = header ushr 16
        val is64 = (flags and 1) != 0

        return when (vtype) {
            0 -> DecodedVariant("null")
            1 -> {
                if (posBox[0] + 4 > bytes.size) return null
                val v = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int != 0
                posBox[0] += 4
                DecodedVariant(if (v) "true" else "false")
            }
            2 -> {
                if (is64) {
                    if (posBox[0] + 8 > bytes.size) return null
                    val v = ByteBuffer.wrap(bytes, posBox[0], 8).order(ByteOrder.LITTLE_ENDIAN).long
                    posBox[0] += 8
                    DecodedVariant(v.toString())
                } else {
                    if (posBox[0] + 4 > bytes.size) return null
                    val v = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int
                    posBox[0] += 4
                    DecodedVariant(v.toString())
                }
            }
            3 -> {
                if (is64) {
                    if (posBox[0] + 8 > bytes.size) return null
                    val v = ByteBuffer.wrap(bytes, posBox[0], 8).order(ByteOrder.LITTLE_ENDIAN).double
                    posBox[0] += 8
                    DecodedVariant(v.toString())
                } else {
                    if (posBox[0] + 4 > bytes.size) return null
                    val v = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).float
                    posBox[0] += 4
                    DecodedVariant(v.toString())
                }
            }
            4, 21 -> {
                if (posBox[0] + 4 > bytes.size) return null
                val len = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int
                posBox[0] += 4
                if (len < 0 || len > 1024 * 1024 || posBox[0] + len > bytes.size) return null
                val raw = String(bytes, posBox[0], len, StandardCharsets.UTF_8)
                posBox[0] += align4(len)
                DecodedVariant("\"${escapeGodotString(raw)}\"", rawString = raw)
            }
            5 -> {
                val (x, y) = if (is64) {
                    if (posBox[0] + 16 > bytes.size) return null
                    val bb = ByteBuffer.wrap(bytes, posBox[0], 16).order(ByteOrder.LITTLE_ENDIAN)
                    posBox[0] += 16
                    bb.double to bb.double
                } else {
                    if (posBox[0] + 8 > bytes.size) return null
                    val bb = ByteBuffer.wrap(bytes, posBox[0], 8).order(ByteOrder.LITTLE_ENDIAN)
                    posBox[0] += 8
                    bb.float.toDouble() to bb.float.toDouble()
                }
                DecodedVariant("Vector2($x, $y)")
            }
            6 -> {
                if (posBox[0] + 8 > bytes.size) return null
                val bb = ByteBuffer.wrap(bytes, posBox[0], 8).order(ByteOrder.LITTLE_ENDIAN)
                posBox[0] += 8
                DecodedVariant("Vector2i(${bb.int}, ${bb.int})")
            }
            20 -> {
                if (posBox[0] + 16 > bytes.size) return null
                val bb = ByteBuffer.wrap(bytes, posBox[0], 16).order(ByteOrder.LITTLE_ENDIAN)
                posBox[0] += 16
                DecodedVariant("Color(${bb.float}, ${bb.float}, ${bb.float}, ${bb.float})")
            }
            34 -> {
                if (posBox[0] + 4 > bytes.size) return null
                val count = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int
                posBox[0] += 4
                if (count < 0 || count > 4096) return null
                val rawItems = ArrayList<String>(min(count, 64))
                val fmtItems = ArrayList<String>(min(count, 64))
                for (i in 0 until count) {
                    if (posBox[0] + 4 > bytes.size) return null
                    val slen = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int
                    posBox[0] += 4
                    if (slen < 0 || slen > 65_536 || posBox[0] + slen > bytes.size) return null
                    val s = String(bytes, posBox[0], slen, StandardCharsets.UTF_8)
                    posBox[0] += align4(slen)
                    rawItems.add(s)
                    fmtItems.add("\"${escapeGodotString(s)}\"")
                }
                DecodedVariant("PackedStringArray(${fmtItems.joinToString(", ")})", stringList = rawItems)
            }
            28 -> {
                if (posBox[0] + 4 > bytes.size) return null
                val count = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int
                posBox[0] += 4
                if (count < 0 || count > 2048) return null
                val items = ArrayList<String>(min(count, 64))
                for (i in 0 until count) {
                    val v = readGodotVariant(bytes, posBox) ?: return null
                    items.add(v.formatted)
                }
                DecodedVariant("[${items.joinToString(", ")}]")
            }
            27 -> {
                if (posBox[0] + 4 > bytes.size) return null
                val count = ByteBuffer.wrap(bytes, posBox[0], 4).order(ByteOrder.LITTLE_ENDIAN).int and 0x7FFF_FFFF
                posBox[0] += 4
                if (count < 0 || count > 2048) return null
                val pairs = ArrayList<String>(min(count, 64))
                for (i in 0 until count) {
                    val k = readGodotVariant(bytes, posBox) ?: return null
                    val v = readGodotVariant(bytes, posBox) ?: return null
                    pairs.add("${k.formatted}: ${v.formatted}")
                }
                DecodedVariant("{ ${pairs.joinToString(", ")} }")
            }
            else -> null
        }
    }

    fun decodeProjectBinaryFile(file: File): GodotProjectConfigReport {
        if (com.example.core.nativecore.NativeBridge.isAvailable && file.exists()) {
            val raw = com.example.core.nativecore.NativeBridge.decodeGodotProjectBinaryJson(file.absolutePath)
            if (!raw.isNullOrBlank()) {
                parseProjectBinaryNativeJson(raw)?.let { return it }
            }
        }
        if (!file.exists()) {
            return GodotProjectConfigReport(false, 0, null, null, emptyList(), emptyList(), 0, "", "Missing project.binary")
        }
        val cap = min(file.length(), 4L * 1024L * 1024L).toInt()
        val bytes = RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(cap)
            val n = raf.read(buf)
            if (n <= 0) ByteArray(0) else if (n < buf.size) buf.copyOf(n) else buf
        }
        return decodeProjectBinaryBytes(bytes)
    }

    private fun parseProjectBinaryNativeJson(raw: String): GodotProjectConfigReport? = runCatching {
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            ?: return@runCatching null
        fun str(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        val ok = str("ok") == "true"
        if (!ok) return@runCatching null
        val features = (obj["features"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            ?: emptyList()
        val autoloads = (obj["autoloads"] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { el ->
                val pair = el as? kotlinx.serialization.json.JsonArray ?: return@mapNotNull null
                val k = (pair.getOrNull(0) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                val v = (pair.getOrNull(1) as? kotlinx.serialization.json.JsonPrimitive)?.content ?: return@mapNotNull null
                k to v
            }
            ?: emptyList()
        GodotProjectConfigReport(
            ok = true,
            configVersion = str("config_version")?.toIntOrNull() ?: 5,
            projectName = str("project_name")?.takeIf { it != "null" },
            mainScene = str("main_scene")?.takeIf { it != "null" },
            features = features,
            autoloads = autoloads,
            propertyCount = str("property_count")?.toIntOrNull() ?: 0,
            projectGodotIni = str("project_godot_ini").orEmpty(),
            error = null
        )
    }.getOrNull()

    fun decodeProjectBinaryBytes(bytes: ByteArray): GodotProjectConfigReport {
        if (bytes.size < 8 || String(bytes, 0, 4, StandardCharsets.US_ASCII) != "ECFG") {
            return GodotProjectConfigReport(
                ok = false,
                configVersion = 0,
                projectName = null,
                mainScene = null,
                features = emptyList(),
                autoloads = emptyList(),
                propertyCount = 0,
                projectGodotIni = "",
                error = "Missing ECFG magic header in project.binary"
            )
        }
        val count = ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int
        if (count < 0 || count > 20_000) {
            return GodotProjectConfigReport(
                ok = false,
                configVersion = 0,
                projectName = null,
                mainScene = null,
                features = emptyList(),
                autoloads = emptyList(),
                propertyCount = 0,
                projectGodotIni = "",
                error = "Out-of-bounds ECFG property count: $count"
            )
        }

        var pos = 8
        val sections = java.util.TreeMap<String, MutableList<Pair<String, String>>>()
        var projectName: String? = null
        var mainScene: String? = null
        var features: List<String> = emptyList()
        val autoloads = mutableListOf<Pair<String, String>>()
        var decodedCount = 0

        for (i in 0 until count) {
            if (pos + 4 > bytes.size) break
            val klen = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 4
            if (klen <= 0 || klen > 2048 || pos + klen + 4 > bytes.size) break
            val key = String(bytes, pos, klen, StandardCharsets.UTF_8)
            pos += klen

            val vlen = ByteBuffer.wrap(bytes, pos, 4).order(ByteOrder.LITTLE_ENDIAN).int
            pos += 4
            if (vlen < 0 || pos + vlen > bytes.size) break
            val valSlice = bytes.copyOfRange(pos, pos + vlen)
            pos += vlen

            val decoded = readGodotVariant(valSlice, intArrayOf(0))
            val iniVal = decoded?.formatted ?: "\"<binary_variant:${vlen}B>\""

            when {
                key == "application/config/name" -> projectName = decoded?.rawString
                key == "application/run/main_scene" -> mainScene = decoded?.rawString
                key == "application/config/features" && !decoded?.stringList.isNullOrEmpty() ->
                    features = decoded.stringList
                key.startsWith("autoload/") && decoded?.rawString != null ->
                    autoloads.add(key.removePrefix("autoload/") to decoded.rawString)
            }

            val slash = key.indexOf('/')
            val sec = if (slash > 0) key.substring(0, slash) else ""
            val prop = if (slash > 0) key.substring(slash + 1) else key
            sections.getOrPut(sec) { mutableListOf() }.add(prop to iniVal)
            decodedCount++
        }

        val isGodot4 = features.any { it.startsWith("4.") } ||
            sections.containsKey("rendering") ||
            sections["application"]?.any { it.first == "config/features" } == true
        val configVersion = if (isGodot4) 5 else 4

        val ini = buildString {
            appendLine("; Reconstructed by ByteLab from compiled project.binary (ECFG)")
            appendLine("; Engine configuration file.")
            appendLine()
            appendLine("config_version=$configVersion")
            sections[""]?.forEach { (k, v) -> appendLine("$k=$v") }
            for ((sec, props) in sections) {
                if (sec.isEmpty()) continue
                appendLine()
                appendLine("[$sec]")
                appendLine()
                props.forEach { (k, v) -> appendLine("$k=$v") }
            }
        }

        return GodotProjectConfigReport(
            ok = true,
            configVersion = configVersion,
            projectName = projectName,
            mainScene = mainScene,
            features = features,
            autoloads = autoloads,
            propertyCount = decodedCount,
            projectGodotIni = ini,
            error = null
        )
    }

    /**
     * Resolves a Godot `.remap` target `path="res://..."` to an actual entry inside an APK/ZIP.
     * Falls back to fuzzy stem matching for `.gdc`/`.scn`/`.res` targets inside `assets/`.
     */
    fun resolveRemapTargetInZip(zipFile: File, remapEntryPath: String, remapText: String): String? {
        if (!zipFile.exists()) return null
        val remap = parseGodotRemap(remapText)
        val rawTarget = remap.path?.trim().orEmpty()
        return runCatching {
            java.util.zip.ZipFile(zipFile).use { zip ->
                val names = zip.entries().asSequence().filter { !it.isDirectory }.map { it.name }.toList()
                val lowerMap = HashMap<String, String>(names.size * 2)
                for (n in names) lowerMap.putIfAbsent(n.lowercase(Locale.US), n)

                if (rawTarget.isNotEmpty()) {
                    val rel = rawTarget.removePrefix("res://").replace('\\', '/').trimStart('/')
                    for (cand in listOf("assets/$rel", rel)) {
                        lowerMap[cand.lowercase(Locale.US)]?.let { return@use it }
                    }
                    val targetName = rel.substringAfterLast('/').lowercase(Locale.US)
                    if (targetName.isNotEmpty()) {
                        names.firstOrNull { it.substringAfterLast('/').equals(targetName, ignoreCase = true) }
                            ?.let { return@use it }
                    }
                }

                // Fallback: foo.gd.remap -> foo.gdc, foo.tscn.remap -> foo.scn, foo.tres.remap -> foo.res
                val withoutRemap = remapEntryPath.removeSuffix(".remap")
                val fallbackCandidates = listOfNotNull(
                    if (withoutRemap.endsWith(".gd", true)) withoutRemap.dropLast(3) + ".gdc" else null,
                    if (withoutRemap.endsWith(".tscn", true)) withoutRemap.dropLast(5) + ".scn" else null,
                    if (withoutRemap.endsWith(".tres", true)) withoutRemap.dropLast(5) + ".res" else null
                )
                for (fb in fallbackCandidates) {
                    lowerMap[fb.lowercase(Locale.US)]?.let { return@use it }
                    val fbName = fb.substringAfterLast('/')
                    names.firstOrNull { it.substringAfterLast('/').equals(fbName, ignoreCase = true) }
                        ?.let { return@use it }
                }
                null
            }
        }.getOrNull()
    }

    fun inspectGdcFile(file: File): GdcInspectReport {
        if (com.example.core.nativecore.NativeBridge.isAvailable) {
            val nativeJson = com.example.core.nativecore.NativeBridge.inspectGodotGdcJson(file.absolutePath)
            if (!nativeJson.isNullOrBlank()) {
                parseGdcNativeJson(nativeJson)?.let { return it }
            }
        }
        if (!file.exists()) {
            return GdcInspectReport("", 0, false, false, 0L, emptyList(), emptyList(), emptyList(), emptyList(), "# Missing .gdc file")
        }
        val cap = min(file.length(), 512L * 1024L).toInt()
        val bytes = RandomAccessFile(file, "r").use { raf ->
            val buf = ByteArray(cap)
            val n = raf.read(buf)
            if (n <= 0) ByteArray(0) else if (n < buf.size) buf.copyOf(n) else buf
        }
        return inspectGdcBytes(bytes, file.name, file.length())
    }

    fun inspectGdcBytes(bytes: ByteArray, fileName: String, totalSize: Long = bytes.size.toLong()): GdcInspectReport {
        if (bytes.size < 8) {
            return GdcInspectReport("", 0, false, false, totalSize, emptyList(), emptyList(), emptyList(), emptyList(), "# Truncated .gdc bytecode")
        }
        val magic = String(bytes, 0, 4, StandardCharsets.US_ASCII)
        val isGdsc = magic == "GDSC"
        val formatVer = if (isGdsc) ByteBuffer.wrap(bytes, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int else 0
        val isGodot4 = formatVer >= 100
        val decompHint = if (isGdsc && isGodot4 && bytes.size >= 12) {
            ByteBuffer.wrap(bytes, 8, 4).order(ByteOrder.LITTLE_ENDIAN).int
        } else 0
        val zlibOffset = (0 until min(bytes.size - 3, 64)).firstOrNull { i ->
            val b0 = bytes[i].toInt() and 0xFF
            val b1 = bytes[i + 1].toInt() and 0xFF
            b0 == 0x78 && (b1 == 0x9C || b1 == 0xDA || b1 == 0x01)
        }
        val isZstd = (0 until min(bytes.size - 3, 64)).any { i ->
            (bytes[i].toInt() and 0xFF) == 0x28 &&
                (bytes[i + 1].toInt() and 0xFF) == 0xB5 &&
                (bytes[i + 2].toInt() and 0xFF) == 0x2F &&
                (bytes[i + 3].toInt() and 0xFF) == 0xFD
        }
        val isCompressed = zlibOffset != null || isZstd || (isGodot4 && decompHint > bytes.size)

        // If zlib-compressed (e.g. Godot 4 deflate-packed GDSC), inflate payload before token/string inspection
        val payloadBytes = if (zlibOffset != null) {
            inflateZlibBounded(bytes, zlibOffset, min(maxOf(decompHint, 512 * 1024), 2 * 1024 * 1024)) ?: bytes
        } else bytes

        val decodedGdc = if (isGdsc && !isZstd) parseStructuredGdscTokens(payloadBytes, formatVer) else null

        val rawStrings = extractPrintableAssetStrings(payloadBytes, 400)
        val apiHints = listOf(
            "save", "load", "unlock", "currency", "coin", "gold", "gem", "money", "score",
            "chapter", "scene", "level", "health", "inventory", "debug", "dev", "reset",
            "set_", "get_", "add_", "has_", "is_", "_ready", "_process", "change_scene"
        )
        val idents = LinkedHashSet<String>()
        decodedGdc?.identifiers?.forEach { if (idents.size < 200) idents.add(it) }
        val resPaths = LinkedHashSet<String>()
        val autoloads = LinkedHashSet<String>()
        val apiSyms = LinkedHashSet<String>()
        val identRegex = Regex("""^[A-Za-z_][A-Za-z0-9_]{2,63}$""")

        for (s in rawStrings + decodedGdc?.constants.orEmpty()) {
            val low = s.lowercase(Locale.US)
            if (low.contains("res://") || low.contains("user://")) {
                if (resPaths.size < 80) resPaths.add(s)
                if (low.contains("autoload") && autoloads.size < 40) autoloads.add(s)
                continue
            }
            if ((low.contains("manager") || low.contains("autoload") || low.contains("singleton")) && autoloads.size < 40) {
                autoloads.add(s)
            }
            if (identRegex.matches(s)) {
                if (idents.size < 200) idents.add(s)
                if (apiHints.any { low.contains(it) } && apiSyms.size < 80) apiSyms.add(s)
            }
        }
        for (id in decodedGdc?.identifiers.orEmpty()) {
            val low = id.lowercase(Locale.US)
            if (apiHints.any { low.contains(it) } && apiSyms.size < 80) apiSyms.add(id)
        }

        val stub = buildString {
            appendLine("# ByteLab GDScript Bytecode Disassembler & Reconstructor — $fileName")
            appendLine("# Magic: $magic | Format v$formatVer | Engine: ${if (isGodot4) "Godot 4.x" else "Godot 3.x / Unknown"} | Compressed: $isCompressed")
            if (decompHint > 0) appendLine("# Decompressed Payload Hint: $decompHint bytes")
            appendLine("# File Size: $totalSize bytes | Tokens Decoded: ${decodedGdc?.disassembledLines?.size ?: 0}")
            if (decodedGdc != null && decodedGdc.reconstructedSource.isNotBlank()) {
                appendLine()
                appendLine("# ── Reconstructed GDScript Structure ──")
                appendLine(decodedGdc.reconstructedSource.trimEnd())
            }
            if (autoloads.isNotEmpty()) {
                appendLine("\n# Autoload / Manager References:")
                autoloads.take(25).forEach { appendLine("#   -> $it") }
            }
            if (resPaths.isNotEmpty()) {
                appendLine("\n# Referenced Resource Paths:")
                resPaths.take(40).forEach { appendLine("#   $it") }
            }
            if (decodedGdc == null || decodedGdc.reconstructedSource.isBlank()) {
                if (apiSyms.isNotEmpty()) {
                    appendLine("\n# Detected Likely State / API Symbols:")
                    apiSyms.take(40).forEach { appendLine("func $it() -> Variant: pass  # bytecode symbol hint") }
                } else if (idents.isNotEmpty()) {
                    appendLine("\n# Extracted Bytecode Identifiers (sample):")
                    idents.take(40).forEach { appendLine("#   $it") }
                }
            }
            if (decodedGdc != null && decodedGdc.disassembledLines.isNotEmpty()) {
                appendLine()
                appendLine("# ── Bytecode Token Disassembly (${decodedGdc.disassembledLines.size} tokens) ──")
                decodedGdc.disassembledLines.take(180).forEach { appendLine("# $it") }
            }
        }.trimEnd()

        return GdcInspectReport(
            magic = magic,
            formatVersion = formatVer,
            isGodot4 = isGodot4,
            isCompressed = isCompressed,
            fileSize = totalSize,
            identifiers = idents.toList(),
            resourcePaths = resPaths.toList(),
            autoloadRefs = autoloads.toList(),
            likelyApiSymbols = apiSyms.toList(),
            reconstructedStub = stub,
            tokenCount = decodedGdc?.disassembledLines?.size ?: 0,
            disassembledLines = decodedGdc?.disassembledLines ?: emptyList()
        )
    }

    private data class ParsedGdscTokens(
        val identifiers: List<String>,
        val constants: List<String>,
        val disassembledLines: List<String>,
        val reconstructedSource: String
    )

    private fun inflateZlibBounded(bytes: ByteArray, offset: Int, maxOut: Int): ByteArray? = runCatching {
        val inflater = java.util.zip.Inflater()
        try {
            inflater.setInput(bytes, offset, bytes.size - offset)
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8192)
            var total = 0
            while (!inflater.finished() && total < maxOut) {
                val n = inflater.inflate(buf)
                if (n <= 0) break
                out.write(buf, 0, n)
                total += n
            }
            if (total > 0) out.toByteArray() else null
        } finally {
            inflater.end()
        }
    }.getOrNull()

    private fun parseStructuredGdscTokens(bytes: ByteArray, formatVer: Int): ParsedGdscTokens? {
        if (bytes.size < 16) return null
        val startPos = if (formatVer >= 100 && bytes.size >= 16 && String(bytes, 0, 4, StandardCharsets.US_ASCII) == "GDSC") 12 else 8
        if (startPos + 16 > bytes.size) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val identCount = buf.getInt(startPos)
        val constCount = buf.getInt(startPos + 4)
        val lineCount = buf.getInt(startPos + 8)
        val tokenCount = buf.getInt(startPos + 12)
        if (identCount !in 0..8192 || constCount !in 0..8192 || lineCount !in 0..65536 || tokenCount !in 0..200_000) {
            return null
        }

        var pos = startPos + 16
        val idents = ArrayList<String>(min(identCount, 512))
        for (i in 0 until identCount) {
            if (pos + 4 > bytes.size) return null
            val slen = buf.getInt(pos)
            pos += 4
            if (slen < 0 || slen > 1024 || pos + slen > bytes.size) return null
            val slice = bytes.copyOfRange(pos, pos + slen)
            pos += slen
            val plain = String(slice, StandardCharsets.UTF_8).trimEnd('\u0000')
            // Godot 3 XORs identifier characters with 0xB6 in exported bytecode
            val xoredBytes = ByteArray(slice.size) { k -> ((slice[k].toInt() and 0xFF) xor 0xB6).toByte() }
            val xored = String(xoredBytes, StandardCharsets.UTF_8).trimEnd('\u0000')
            val chosen = if (xored.isNotEmpty() && xored.all { it in '\u0020'..'\u007E' } &&
                !plain.all { it in 'a'..'z' || it in 'A'..'Z' || it == '_' || it in '0'..'9' }) xored else plain
            idents.add(chosen)
        }

        val constants = ArrayList<String>(min(constCount, 512))
        val posBox = intArrayOf(pos)
        for (i in 0 until constCount) {
            val v = readGodotVariant(bytes, posBox)
            if (v != null) {
                constants.add(v.rawString ?: v.formatted)
            } else break
        }
        pos = posBox[0]

        // Skip line map table (lineCount * 8 bytes in Godot 3) if present
        val lineMapBytes = lineCount.toLong() * 8L
        if (lineMapBytes in 0..(bytes.size - pos).toLong()) {
            pos += lineMapBytes.toInt()
        }

        val disasm = ArrayList<String>(min(tokenCount, 300))
        val src = StringBuilder()
        var indentLevel = 0
        var needIndent = false

        val tokenMap = mapOf(
            1 to ("INDENT" to ""),
            2 to ("DEDENT" to ""),
            3 to ("NEWLINE" to "\n"),
            6 to ("IDENT" to ""),
            7 to ("CONST" to ""),
            13 to ("DOT" to "."),
            14 to ("COMMA" to ", "),
            15 to ("COLON" to ":"),
            16 to ("PAREN_OPEN" to "("),
            17 to ("PAREN_CLOSE" to ")"),
            18 to ("BRACKET_OPEN" to "["),
            19 to ("BRACKET_CLOSE" to "]"),
            24 to ("ASSIGN" to " = "),
            25 to ("OP_ADD" to " + "),
            26 to ("OP_SUB" to " - "),
            27 to ("OP_MUL" to " * "),
            28 to ("OP_DIV" to " / "),
            36 to ("PR_FUNCTION" to "func "),
            37 to ("PR_CLASS" to "class "),
            38 to ("PR_EXTENDS" to "extends "),
            40 to ("PR_VAR" to "var "),
            41 to ("PR_CONST" to "const "),
            42 to ("PR_SIGNAL" to "signal "),
            43 to ("PR_EXPORT" to "@export "),
            44 to ("PR_ONREADY" to "@onready "),
            46 to ("PR_IF" to "if "),
            47 to ("PR_ELIF" to "elif "),
            48 to ("PR_ELSE" to "else"),
            49 to ("PR_FOR" to "for "),
            50 to ("PR_WHILE" to "while "),
            51 to ("PR_RETURN" to "return "),
            52 to ("PR_PASS" to "pass")
        )

        var tkIdx = 0
        while (tkIdx < tokenCount && pos + 4 <= bytes.size && disasm.size < 300) {
            val raw = buf.getInt(pos)
            pos += 4
            val tk = raw and 0xFF
            val arg = (raw ushr 8) and 0xFFFF
            val (mnem, emitted) = when (tk) {
                1 -> {
                    indentLevel++
                    "INDENT" to ""
                }
                2 -> {
                    indentLevel = (indentLevel - 1).coerceAtLeast(0)
                    "DEDENT" to ""
                }
                3 -> {
                    needIndent = true
                    "NEWLINE" to "\n"
                }
                6 -> {
                    val id = idents.getOrElse(arg) { "id_$arg" }
                    "IDENT($id)" to id
                }
                7 -> {
                    val c = constants.getOrElse(arg) { "const_$arg" }
                    "CONST($c)" to if (c.startsWith("\"") || c.all { it.isDigit() || it == '.' || it == '-' }) c else "\"$c\""
                }
                else -> tokenMap[tk] ?: ("TOK_0x${Integer.toHexString(tk)}" to "")
            }
            disasm.add("%04d: %s".format(tkIdx, mnem))
            if (emitted.isNotEmpty()) {
                if (needIndent && emitted != "\n") {
                    src.append("    ".repeat(indentLevel))
                    needIndent = false
                }
                src.append(emitted)
            }
            tkIdx++
        }

        return ParsedGdscTokens(
            identifiers = idents,
            constants = constants,
            disassembledLines = disasm,
            reconstructedSource = src.toString()
        )
    }

    private fun parseGdcNativeJson(raw: String): GdcInspectReport? = runCatching {
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            ?: return@runCatching null
        val ok = (obj["ok"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true"
        if (!ok) return@runCatching null
        fun str(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content.orEmpty()
        fun int(k: String) = str(k).toIntOrNull() ?: 0
        fun bool(k: String) = str(k) == "true"
        fun list(k: String) = (obj[k] as? kotlinx.serialization.json.JsonArray)
            ?.mapNotNull { (it as? kotlinx.serialization.json.JsonPrimitive)?.content }
            ?: emptyList()
        GdcInspectReport(
            magic = str("magic"),
            formatVersion = int("format_version"),
            isGodot4 = bool("is_godot4"),
            isCompressed = bool("is_compressed"),
            fileSize = str("file_size").toLongOrNull() ?: 0L,
            identifiers = list("identifiers"),
            resourcePaths = list("resource_paths"),
            autoloadRefs = list("autoload_refs"),
            likelyApiSymbols = list("likely_api_symbols"),
            reconstructedStub = str("reconstructed_stub")
        )
    }.getOrNull()

    private fun parsePckNativeJson(raw: String): GodotPckCatalog? = runCatching {
        val obj = kotlinx.serialization.json.Json.parseToJsonElement(raw) as? kotlinx.serialization.json.JsonObject
            ?: return@runCatching null
        fun str(k: String) = (obj[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
        fun int(k: String) = str(k)?.toIntOrNull() ?: 0
        fun long(k: String) = str(k)?.toLongOrNull() ?: 0L
        fun bool(k: String) = str(k) == "true"
        val ok = bool("ok")
        if (!ok) return@runCatching null
        val arr = obj["entries"] as? kotlinx.serialization.json.JsonArray ?: kotlinx.serialization.json.JsonArray(emptyList())
        val entries = arr.mapNotNull { el ->
            val eo = el as? kotlinx.serialization.json.JsonObject ?: return@mapNotNull null
            fun es(k: String) = (eo[k] as? kotlinx.serialization.json.JsonPrimitive)?.content
            GodotPckEntry(
                path = es("path") ?: return@mapNotNull null,
                offset = es("offset")?.toLongOrNull() ?: 0L,
                sizeBytes = es("size_bytes")?.toLongOrNull() ?: 0L,
                md5Hex = es("md5_hex").orEmpty(),
                flags = es("flags")?.toIntOrNull() ?: 0,
                isEncrypted = es("is_encrypted") == "true",
                isRemoval = es("is_removal") == "true",
                isSparseExternal = es("is_sparse_external") == "true"
            )
        }
        GodotPckCatalog(
            packVersion = int("pack_version"),
            engineVersion = str("engine_version") ?: "Unknown",
            fileBaseOffset = long("file_base_offset"),
            totalFiles = int("total_files"),
            entries = entries,
            error = str("error")?.takeIf { it != "null" && it.isNotBlank() },
            packFlags = int("pack_flags"),
            dirEncrypted = bool("dir_encrypted"),
            relFilebase = bool("rel_filebase"),
            isSparse = bool("is_sparse"),
            hasProjectGodot = bool("has_project_godot"),
            hasProjectBinary = bool("has_project_binary"),
            gdCount = int("gd_count"),
            gdcCount = int("gdc_count"),
            tscnCount = int("tscn_count"),
            tresCount = int("tres_count"),
            remapCount = int("remap_count"),
            importCount = int("import_count"),
            mediaCount = int("media_count")
        )
    }.getOrNull()

    fun parseGodotPck(file: File, maxEntries: Int = 500): GodotPckCatalog {
        if (!file.exists() || file.length() < 32L) {
            return GodotPckCatalog(0, "Unknown", 0L, 0, emptyList(), "File too small for Godot PCK/sparsepck")
        }
        if (com.example.core.nativecore.NativeBridge.isAvailable) {
            val nativeJson = com.example.core.nativecore.NativeBridge.inspectGodotPckJson(file.absolutePath, maxEntries)
            if (!nativeJson.isNullOrBlank()) {
                parsePckNativeJson(nativeJson)?.let { return it }
            }
        }
        val isSparseName = file.name.lowercase(Locale.US).endsWith(".sparsepck")
        return runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val magic = ByteArray(4)
                raf.readFully(magic)
                if (String(magic, StandardCharsets.US_ASCII) != "GDPC") {
                    return GodotPckCatalog(0, "Unknown", 0L, 0, emptyList(), "Missing GDPC magic header")
                }
                val hdr = ByteArray(28)
                raf.readFully(hdr)
                val hb = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN)
                val packVersion = hb.int
                val major = hb.int
                val minor = hb.int
                val patch = hb.int
                val engineVer = "$major.$minor.$patch"

                var packFlags = 0
                var fileBase = 0L
                var dirEncrypted = false
                var relFilebase = false
                if (packVersion >= 2) {
                    packFlags = hb.int
                    fileBase = hb.long
                    dirEncrypted = (packFlags and 1) != 0
                    relFilebase = (packFlags and 2) != 0
                    // Reserved 16 ints (64 bytes)
                    raf.skipBytes(16 * 4)
                    if (dirEncrypted) {
                        return GodotPckCatalog(
                            packVersion = packVersion,
                            engineVersion = engineVer,
                            fileBaseOffset = fileBase,
                            totalFiles = 0,
                            entries = emptyList(),
                            error = "PCK directory is encrypted",
                            packFlags = packFlags,
                            dirEncrypted = true,
                            relFilebase = relFilebase,
                            isSparse = isSparseName
                        )
                    }
                } else {
                    // PCK v1 has 16 reserved ints right after patch version
                    raf.seek(20L + 16L * 4L)
                }

                val countBuf = ByteArray(4)
                raf.readFully(countBuf)
                val fileCount = ByteBuffer.wrap(countBuf).order(ByteOrder.LITTLE_ENDIAN).int.coerceAtLeast(0)
                val readCount = min(fileCount, maxEntries)
                val entries = ArrayList<GodotPckEntry>(readCount)
                var hasProjGodot = false
                var hasProjBin = false
                var gdCount = 0
                var gdcCount = 0
                var tscnCount = 0
                var tresCount = 0
                var remapCount = 0
                var importCount = 0
                var mediaCount = 0
                var sawSparseExternal = false
                val fileLen = raf.length()

                for (i in 0 until fileCount) {
                    if (raf.filePointer + 4 > fileLen) break
                    val lenBuf = ByteArray(4)
                    raf.readFully(lenBuf)
                    val pathLen = ByteBuffer.wrap(lenBuf).order(ByteOrder.LITTLE_ENDIAN).int
                    if (pathLen <= 0 || pathLen > 4096 || raf.filePointer + pathLen + 32 > fileLen) break
                    val pathBytes = ByteArray(pathLen)
                    raf.readFully(pathBytes)
                    val cleanPath = String(pathBytes, StandardCharsets.UTF_8).trimEnd('\u0000')

                    val metaBuf = ByteArray(if (packVersion >= 2) 36 else 32)
                    raf.readFully(metaBuf)
                    val mb = ByteBuffer.wrap(metaBuf).order(ByteOrder.LITTLE_ENDIAN)
                    val entryOffset = mb.long + fileBase
                    val entrySize = mb.long.coerceAtLeast(0L)
                    val md5 = ByteArray(16)
                    mb.get(md5)
                    val entryFlags = if (packVersion >= 2) mb.int else 0
                    val isEnc = (entryFlags and 1) != 0
                    val isRem = (entryFlags and 2) != 0
                    val isSparseExt = !isRem && entrySize > 0L && entryOffset + entrySize > fileLen
                    if (isSparseExt) sawSparseExternal = true

                    val low = cleanPath.lowercase(Locale.US)
                    if (low.endsWith("project.godot")) hasProjGodot = true
                    if (low.endsWith("project.binary")) hasProjBin = true
                    when {
                        low.endsWith(".gd") -> gdCount++
                        low.endsWith(".gdc") -> gdcCount++
                        low.endsWith(".tscn") || low.endsWith(".scn") -> tscnCount++
                        low.endsWith(".tres") || low.endsWith(".res") -> tresCount++
                        low.endsWith(".remap") -> remapCount++
                        low.endsWith(".import") -> importCount++
                        MediaSignatureDetector.isRenderableMediaName(cleanPath) -> mediaCount++
                    }

                    if (entries.size < readCount) {
                        val md5Hex = md5.joinToString("") { String.format(Locale.US, "%02x", it.toInt() and 0xFF) }
                        entries.add(
                            GodotPckEntry(
                                path = cleanPath,
                                offset = entryOffset,
                                sizeBytes = entrySize,
                                md5Hex = md5Hex,
                                flags = entryFlags,
                                isEncrypted = isEnc,
                                isRemoval = isRem,
                                isSparseExternal = isSparseExt
                            )
                        )
                    }
                }

                GodotPckCatalog(
                    packVersion = packVersion,
                    engineVersion = engineVer,
                    fileBaseOffset = fileBase,
                    totalFiles = fileCount,
                    entries = entries,
                    packFlags = packFlags,
                    dirEncrypted = dirEncrypted,
                    relFilebase = relFilebase,
                    isSparse = isSparseName || sawSparseExternal,
                    hasProjectGodot = hasProjGodot,
                    hasProjectBinary = hasProjBin,
                    gdCount = gdCount,
                    gdcCount = gdcCount,
                    tscnCount = tscnCount,
                    tresCount = tresCount,
                    remapCount = remapCount,
                    importCount = importCount,
                    mediaCount = mediaCount
                )
            }
        }.getOrElse { e ->
            GodotPckCatalog(0, "Unknown", 0L, 0, emptyList(), e.message ?: "Failed to parse PCK")
        }
    }

    fun extractGodotPckEntry(pckFile: File, entry: GodotPckEntry, destFile: File): Boolean {
        if (!pckFile.exists()) return false
        if (com.example.core.nativecore.NativeBridge.isAvailable) {
            val ok = com.example.core.nativecore.NativeBridge.extractGodotPckEntry(
                pckFile.absolutePath,
                entry.path,
                destFile.absolutePath
            )
            if (ok == true) return true
        }
        if (entry.isEncrypted || entry.isRemoval || entry.isSparseExternal ||
            entry.offset < 0 || entry.offset + entry.sizeBytes > pckFile.length()
        ) {
            return false
        }
        return runCatching {
            destFile.parentFile?.mkdirs()
            RandomAccessFile(pckFile, "r").use { raf ->
                raf.seek(entry.offset)
                destFile.outputStream().use { out ->
                    var remaining = entry.sizeBytes
                    val buf = ByteArray(65_536)
                    while (remaining > 0L) {
                        val toRead = min(buf.size.toLong(), remaining).toInt()
                        val got = raf.read(buf, 0, toRead)
                        if (got <= 0) break
                        out.write(buf, 0, got)
                        remaining -= got
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    fun extractGodotPckBatch(
        pckFile: File,
        destDir: File,
        prefixFilter: String = "",
        maxFiles: Int = 2000
    ): Int {
        if (com.example.core.nativecore.NativeBridge.isAvailable) {
            val json = com.example.core.nativecore.NativeBridge.extractGodotPckBatchJson(
                pckFile.absolutePath,
                destDir.absolutePath,
                prefixFilter,
                maxFiles
            )
            if (!json.isNullOrBlank()) {
                val parsed = runCatching {
                    val obj = kotlinx.serialization.json.Json.parseToJsonElement(json) as? kotlinx.serialization.json.JsonObject
                    (obj?.get("extracted_count") as? kotlinx.serialization.json.JsonPrimitive)?.content?.toIntOrNull()
                }.getOrNull()
                if (parsed != null) return parsed
            }
        }
        val catalog = parseGodotPck(pckFile, maxFiles.coerceAtLeast(1))
        val normPrefix = prefixFilter.removePrefix("res://").replace('\\', '/').trimStart('/').lowercase(Locale.US)
        var count = 0
        for (entry in catalog.entries) {
            if (count >= maxFiles) break
            val rel = entry.path.removePrefix("res://").replace('\\', '/').trimStart('/')
            if (normPrefix.isNotEmpty() && !rel.lowercase(Locale.US).startsWith(normPrefix)) continue
            if (rel.contains("..") || rel.contains('\u0000')) continue
            val dest = File(destDir, rel)
            if (extractGodotPckEntry(pckFile, entry, dest)) count++
        }
        return count
    }

    /**
     * Resolves and extracts a single `.import` companion asset (`.ctex`, `.stex`, `.oggvorbisstr`,
     * `.oggstr`, `.sample`, or stripped sibling) stored inside a Godot `.pck` / `.sparsepck` file.
     */
    fun extractGodotImportCompanionFromPck(
        pckFile: File,
        importFileName: String,
        importText: String,
        cacheOutDir: File,
        parentApkOrZip: File? = null
    ): File? {
        if (!pckFile.exists() || !pckFile.isFile) return null
        val desc = MediaSignatureDetector.parseGodotImportFile(importText)
        val stripped = MediaSignatureDetector.stripImportSuffix(importFileName)
        val stem = stripped.substringBeforeLast('.', stripped).lowercase(Locale.US)
        val targets = buildList {
            desc?.importedPath?.let { add(it.removePrefix("res://").replace('\\', '/').trimStart('/')) }
            desc?.destFiles?.forEach { add(it.removePrefix("res://").replace('\\', '/').trimStart('/')) }
            desc?.sourceFile?.let { add(it.removePrefix("res://").replace('\\', '/').trimStart('/')) }
            add(stripped)
        }.filter { it.isNotBlank() }.distinct()

        val catalog = parseGodotPck(pckFile, maxEntries = 5000)
        val matchEntry = catalog.entries.firstOrNull { pe ->
            val rel = pe.path.removePrefix("res://").replace('\\', '/').trimStart('/').lowercase(Locale.US)
            targets.any { tgt ->
                val tl = tgt.lowercase(Locale.US)
                rel == tl || rel.endsWith("/$tl") || rel.substringAfterLast('/') == tl.substringAfterLast('/')
            }
        } ?: if (stem.length >= 2) {
            val mediaExts = setOf("ctex", "stex", "oggvorbisstr", "oggstr", "sample", "png", "webp", "jpg", "ogg", "wav", "ogv")
            catalog.entries.firstOrNull { pe ->
                val base = pe.path.substringAfterLast('/').lowercase(Locale.US)
                val ext = base.substringAfterLast('.', "")
                ext in mediaExts && (base.startsWith("${stripped.lowercase(Locale.US)}-") || base.startsWith("$stem-") || base.startsWith("$stem."))
            }
        } else null

        if (matchEntry == null) return null
        cacheOutDir.mkdirs()
        val safeName = matchEntry.path.substringAfterLast('/').replace(Regex("""[^A-Za-z0-9._-]"""), "_")
        val destFile = File(cacheOutDir, "${pckFile.name.hashCode()}_${matchEntry.path.hashCode()}_$safeName")
        if (destFile.exists() && destFile.length() > 0L) return destFile

        if (!matchEntry.isSparseExternal && !matchEntry.isEncrypted && !matchEntry.isRemoval) {
            if (extractGodotPckEntry(pckFile, matchEntry, destFile)) return destFile
        } else if (matchEntry.isSparseExternal && parentApkOrZip != null && parentApkOrZip.exists()) {
            val rel = matchEntry.path.removePrefix("res://").replace('\\', '/').trimStart('/').lowercase(Locale.US)
            val ok = runCatching {
                java.util.zip.ZipFile(parentApkOrZip).use { zf ->
                    val ze = zf.entries().asSequence().firstOrNull { e ->
                        val el = e.name.lowercase(Locale.US)
                        !e.isDirectory && (el == "assets/$rel" || el == rel)
                    } ?: return@use false
                    zf.getInputStream(ze).use { inp -> destFile.outputStream().use { out -> inp.copyTo(out) } }
                    destFile.exists() && destFile.length() > 0L
                }
            }.getOrDefault(false)
            if (ok) return destFile
        }
        return null
    }

    fun extractGodotImportCompanionFromArchivePck(
        zipFile: File,
        importFileName: String,
        importText: String,
        cacheOutDir: File
    ): File? {
        if (!zipFile.exists() || !zipFile.isFile) return null
        val pckCacheDir = File(cacheOutDir, "pck_cache").apply { mkdirs() }
        val pckEntries = runCatching {
            java.util.zip.ZipFile(zipFile).use { zf ->
                zf.entries().asSequence()
                    .filter { !it.isDirectory && (it.name.endsWith(".pck", true) || it.name.endsWith(".sparsepck", true)) }
                    .map { it.name }
                    .take(4)
                    .toList()
            }
        }.getOrDefault(emptyList())

        for (pckEntryName in pckEntries) {
            val safePckName = pckEntryName.substringAfterLast('/').replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            val cachedPck = File(pckCacheDir, "${zipFile.name.hashCode()}_${pckEntryName.hashCode()}_$safePckName")
            val ready = (cachedPck.exists() && cachedPck.length() > 0L) || runCatching {
                java.util.zip.ZipFile(zipFile).use { zf ->
                    val ze = zf.getEntry(pckEntryName) ?: return@use false
                    zf.getInputStream(ze).use { inp -> cachedPck.outputStream().use { out -> inp.copyTo(out) } }
                    cachedPck.exists() && cachedPck.length() > 0L
                }
            }.getOrDefault(false)
            if (ready) {
                extractGodotImportCompanionFromPck(
                    pckFile = cachedPck,
                    importFileName = importFileName,
                    importText = importText,
                    cacheOutDir = cacheOutDir,
                    parentApkOrZip = zipFile
                )?.let { return it }
            }
        }
        return null
    }

    fun extractGodotImportCompanionFromNearbyLocalPck(
        importFile: File,
        importText: String,
        cacheOutDir: File
    ): File? {
        var cur = importFile.parentFile
        repeat(4) {
            if (cur != null && cur.isDirectory) {
                val pcks = cur.listFiles { f ->
                    f.isFile && (f.name.endsWith(".pck", true) || f.name.endsWith(".sparsepck", true))
                }?.take(4).orEmpty()
                for (pck in pcks) {
                    extractGodotImportCompanionFromPck(pck, importFile.name, importText, cacheOutDir)?.let { return it }
                }
                cur = cur.parentFile
            }
        }
        return null
    }

    data class SparseExternalCheck(
        val totalSparseEntries: Int,
        val matchedInApkCount: Int,
        val unmatchedCount: Int,
        val sampleMatches: List<Pair<String, String>>
    )

    data class SparsePckExtractReport(
        val totalCatalogEntries: Int,
        val embeddedExtracted: Int,
        val externalResolvedFromApk: Int,
        val skippedEncrypted: Int,
        val skippedRemoval: Int,
        val unresolvedExternal: Int,
        val bytesWritten: Long
    )

    fun inspectSparseExternalResolution(
        pckFile: File,
        apkOrZipFile: File,
        maxEntries: Int = 2000
    ): SparseExternalCheck {
        if (!pckFile.exists() || !apkOrZipFile.exists()) {
            return SparseExternalCheck(0, 0, 0, emptyList())
        }
        val catalog = parseGodotPck(pckFile, maxEntries = maxEntries)
        val sparseEntries = catalog.entries.filter { it.isSparseExternal && !it.isRemoval }
        if (sparseEntries.isEmpty()) return SparseExternalCheck(0, 0, 0, emptyList())

        return runCatching {
            java.util.zip.ZipFile(apkOrZipFile).use { zip ->
                val lowerToExact = HashMap<String, String>()
                val entries = zip.entries()
                while (entries.hasMoreElements()) {
                    val e = entries.nextElement()
                    if (!e.isDirectory) {
                        lowerToExact.putIfAbsent(e.name.lowercase(Locale.US), e.name)
                    }
                }
                var matched = 0
                var unmatched = 0
                val samples = ArrayList<Pair<String, String>>(16)
                for (entry in sparseEntries) {
                    val rel = entry.path.removePrefix("res://").replace('\\', '/').trimStart('/')
                    val resolved = lowerToExact["assets/${rel.lowercase(Locale.US)}"]
                        ?: lowerToExact[rel.lowercase(Locale.US)]
                    if (resolved != null) {
                        matched++
                        if (samples.size < 16) samples.add(entry.path to resolved)
                    } else {
                        unmatched++
                    }
                }
                SparseExternalCheck(sparseEntries.size, matched, unmatched, samples)
            }
        }.getOrElse { SparseExternalCheck(sparseEntries.size, 0, sparseEntries.size, emptyList()) }
    }

    /**
     * Full `.sparsepck` & companion PCK extractor (#6):
     * extracts embedded `[BIN]` entries directly AND resolves `[EXT]` sparse entries
     * from the parent APK/ZIP `assets/` tree into `destDir`.
     */
    fun extractSparseOrCompanionPck(
        pckFile: File,
        apkOrZipFile: File?,
        destDir: File,
        prefixFilter: String = "",
        maxFiles: Int = 5000
    ): SparsePckExtractReport {
        if (!pckFile.exists()) return SparsePckExtractReport(0, 0, 0, 0, 0, 0, 0L)
        val catalog = parseGodotPck(pckFile, maxEntries = maxFiles.coerceAtLeast(500))
        val normPrefix = prefixFilter.removePrefix("res://").replace('\\', '/').trimStart('/').lowercase(Locale.US)

        // Extract embedded entries first (Rust fast path when available)
        val embeddedCount = extractGodotPckBatch(pckFile, destDir, prefixFilter, maxFiles)

        var extResolved = 0
        var extUnresolved = 0
        var skippedEnc = 0
        var skippedRem = 0
        var bytesWritten = 0L

        val zipMap = if (apkOrZipFile != null && apkOrZipFile.exists()) {
            runCatching {
                java.util.zip.ZipFile(apkOrZipFile).use { zip ->
                    val map = HashMap<String, String>()
                    val en = zip.entries()
                    while (en.hasMoreElements()) {
                        val ze = en.nextElement()
                        if (!ze.isDirectory) map.putIfAbsent(ze.name.lowercase(Locale.US), ze.name)
                    }
                    map
                }
            }.getOrNull()
        } else null

        if (apkOrZipFile != null && zipMap != null) {
            runCatching {
                java.util.zip.ZipFile(apkOrZipFile).use { zip ->
                    val buf = ByteArray(65_536)
                    for (entry in catalog.entries) {
                        if (embeddedCount + extResolved >= maxFiles) break
                        val rel = entry.path.removePrefix("res://").replace('\\', '/').trimStart('/')
                        if (normPrefix.isNotEmpty() && !rel.lowercase(Locale.US).startsWith(normPrefix)) continue
                        if (rel.contains("..") || rel.contains('\u0000') || rel.isBlank()) continue
                        if (entry.isRemoval) {
                            skippedRem++
                            continue
                        }
                        if (entry.isEncrypted) {
                            skippedEnc++
                            continue
                        }
                        if (!entry.isSparseExternal) continue

                        val matchedZipName = zipMap["assets/${rel.lowercase(Locale.US)}"]
                            ?: zipMap[rel.lowercase(Locale.US)]
                        val ze = matchedZipName?.let { zip.getEntry(it) }
                        if (ze == null) {
                            extUnresolved++
                            continue
                        }
                        val outFile = File(destDir, rel)
                        outFile.parentFile?.mkdirs()
                        zip.getInputStream(ze).use { inp ->
                            outFile.outputStream().use { out ->
                                while (true) {
                                    val n = inp.read(buf)
                                    if (n <= 0) break
                                    out.write(buf, 0, n)
                                    bytesWritten += n
                                }
                            }
                        }
                        extResolved++
                    }
                }
            }
        } else {
            for (entry in catalog.entries) {
                if (entry.isRemoval) skippedRem++
                else if (entry.isEncrypted) skippedEnc++
                else if (entry.isSparseExternal) extUnresolved++
            }
        }

        return SparsePckExtractReport(
            totalCatalogEntries = catalog.totalFiles,
            embeddedExtracted = embeddedCount,
            externalResolvedFromApk = extResolved,
            skippedEncrypted = skippedEnc,
            skippedRemoval = skippedRem,
            unresolvedExternal = extUnresolved,
            bytesWritten = bytesWritten
        )
    }

    // ───────── Godot .tscn / .tres / .res ─────────

    data class GodotSceneNode(
        val name: String,
        val type: String?,
        val parent: String?,
        val properties: List<Pair<String, String>>
    )

    data class GodotSceneSummary(
        val headerKind: String,
        val formatVersion: Int?,
        val uid: String?,
        val extResources: List<String>,
        val subResources: List<String>,
        val nodes: List<GodotSceneNode>
    )

    fun parseGodotTextResource(text: String): GodotSceneSummary {
        var headerKind = "Godot Resource"
        var formatVersion: Int? = null
        var uid: String? = null
        val extResources = mutableListOf<String>()
        val subResources = mutableListOf<String>()
        val nodes = mutableListOf<GodotSceneNode>()

        var curNodeName: String? = null
        var curNodeType: String? = null
        var curNodeParent: String? = null
        var curProps = mutableListOf<Pair<String, String>>()

        fun flushNode() {
            val n = curNodeName ?: return
            nodes.add(GodotSceneNode(n, curNodeType, curNodeParent, curProps.toList()))
            curNodeName = null
            curNodeType = null
            curNodeParent = null
            curProps = mutableListOf()
        }

        val attrRegex = Regex("""(\w+)\s*=\s*(?:"([^"]*)"|([^\s\]]+))""")
        for (rawLine in text.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith(";")) continue
            if (line.startsWith("[") && line.endsWith("]")) {
                flushNode()
                val inner = line.substring(1, line.length - 1).trim()
                val tag = inner.substringBefore(' ')
                val attrs = attrRegex.findAll(inner).associate { m ->
                    m.groupValues[1] to (m.groupValues[2].ifEmpty { m.groupValues[3] })
                }
                when (tag) {
                    "gd_scene" -> {
                        headerKind = "Godot Scene (.tscn)"
                        formatVersion = attrs["format"]?.toIntOrNull()
                        uid = attrs["uid"]
                    }
                    "gd_resource" -> {
                        headerKind = "Godot Resource (.tres)"
                        formatVersion = attrs["format"]?.toIntOrNull()
                        uid = attrs["uid"]
                    }
                    "ext_resource" -> {
                        val path = attrs["path"] ?: ""
                        val type = attrs["type"] ?: "Resource"
                        extResources.add("$type: $path")
                    }
                    "sub_resource" -> {
                        val id = attrs["id"] ?: ""
                        val type = attrs["type"] ?: "SubResource"
                        subResources.add("$type ($id)")
                    }
                    "node" -> {
                        curNodeName = attrs["name"] ?: "Node"
                        curNodeType = attrs["type"]
                        curNodeParent = attrs["parent"]
                    }
                }
            } else if (curNodeName != null && line.contains("=")) {
                val k = line.substringBefore('=').trim()
                val v = line.substringAfter('=').trim()
                if (curProps.size < 16) curProps.add(k to v)
            }
        }
        flushNode()
        return GodotSceneSummary(
            headerKind = headerKind,
            formatVersion = formatVersion,
            uid = uid,
            extResources = extResources,
            subResources = subResources,
            nodes = nodes
        )
    }

    fun formatGodotResourcePreview(text: String): String {
        val summary = parseGodotTextResource(text)
        val sb = StringBuilder()
        sb.appendLine("── ${summary.headerKind} ──")
        summary.formatVersion?.let { sb.appendLine("Format version: $it") }
        summary.uid?.let { sb.appendLine("UID: $it") }
        if (summary.extResources.isNotEmpty()) {
            sb.appendLine("\nExternal Resources (${summary.extResources.size}):")
            summary.extResources.take(40).forEach { sb.appendLine("  • $it") }
        }
        if (summary.subResources.isNotEmpty()) {
            sb.appendLine("\nSub-Resources (${summary.subResources.size}):")
            summary.subResources.take(40).forEach { sb.appendLine("  • $it") }
        }
        if (summary.nodes.isNotEmpty()) {
            sb.appendLine("\nScene Tree (${summary.nodes.size} nodes):")
            for (n in summary.nodes.take(120)) {
                val indent = if (n.parent == null) "" else if (n.parent == ".") "  " else "    "
                val typeStr = n.type?.let { " ($it)" } ?: ""
                sb.appendLine("$indent├─ ${n.name}$typeStr")
            }
        }
        return sb.toString().trimEnd()
    }

    fun parseGodotBinaryResHeader(bytes: ByteArray): String {
        if (bytes.size < 16) return "Godot binary resource (truncated header)"
        val magic = String(bytes, 0, 4, StandardCharsets.US_ASCII)
        if (magic != "RSRC" && magic != "RSCC") {
            return "Not a Godot binary resource (magic=$magic)"
        }
        val buf = ByteBuffer.wrap(bytes, 4, min(bytes.size - 4, 32)).order(ByteOrder.LITTLE_ENDIAN)
        return if (magic == "RSRC") {
            val bigEndian = buf.int != 0
            val useReal64 = buf.int != 0
            val major = buf.int
            val minor = buf.int
            val format = buf.int
            buildString {
                appendLine("Godot Binary Resource (RSRC)")
                appendLine("Engine version: $major.$minor  •  Format v$format")
                appendLine("Endianness: ${if (bigEndian) "Big-Endian" else "Little-Endian"}  •  Float64: $useReal64")
            }.trimEnd()
        } else {
            val mode = buf.int
            val blockSize = buf.int
            val readTotal = buf.int
            buildString {
                appendLine("Godot Compressed Binary Resource (RSCC)")
                appendLine("Compression mode: $mode  •  Block size: $blockSize B  •  Uncompressed: $readTotal B")
            }.trimEnd()
        }
    }

    data class GodotBinaryDecodedResource(
        val ok: Boolean,
        val magic: String,
        val resourceType: String,
        val engineVersion: String,
        val extResources: List<Pair<String, String>>,
        val stringTable: List<String>,
        val textOutput: String
    )

    /**
     * Converts Godot binary `.scn` / `.res` (`RSRC` or `RSCC`) resources back into readable
     * `.tscn` / `.tres` text representation (#5).
     */
    fun decodeGodotBinaryResToText(bytes: ByteArray, fileName: String = "resource.res"): GodotBinaryDecodedResource {
        if (bytes.size < 20) {
            return GodotBinaryDecodedResource(false, "", "Unknown", "", emptyList(), emptyList(), "# Truncated binary Godot resource")
        }
        val magic = String(bytes, 0, 4, StandardCharsets.US_ASCII)
        var workingBytes = bytes
        var compressionNote: String? = null

        if (magic == "RSCC") {
            val hdr = ByteBuffer.wrap(bytes, 4, min(bytes.size - 4, 16)).order(ByteOrder.LITTLE_ENDIAN)
            val compMode = hdr.int
            val blockSize = hdr.int
            val uncompressedTotal = hdr.int.coerceIn(0, 8 * 1024 * 1024)
            compressionNote = "RSCC compressed (mode=$compMode, block=$blockSize, raw=${bytes.size}B, target=${uncompressedTotal}B)"
            // Mode 1 = Deflate/Zlib, Mode 3 = Gzip, or auto-detect 0x78 zlib stream
            val zlibStart = (16 until min(bytes.size - 2, 128)).firstOrNull { i ->
                (bytes[i].toInt() and 0xFF) == 0x78 && ((bytes[i + 1].toInt() and 0xFF) in listOf(0x9C, 0xDA, 0x01))
            }
            val decompressed = when {
                zlibStart != null -> inflateZlibBounded(bytes, zlibStart, maxOf(uncompressedTotal, 1024 * 1024))
                compMode == 3 -> runCatching {
                    java.util.zip.GZIPInputStream(java.io.ByteArrayInputStream(bytes, 16, bytes.size - 16)).use { it.readBytes() }
                }.getOrNull()
                else -> null
            }
            if (decompressed != null && decompressed.size >= 20) {
                workingBytes = if (String(decompressed, 0, 4, StandardCharsets.US_ASCII) == "RSRC") {
                    decompressed
                } else {
                    // Some RSCC payloads start directly at post-magic RSRC fields
                    "RSRC".toByteArray(StandardCharsets.US_ASCII) + decompressed
                }
            } else {
                val strings = extractPrintableAssetStrings(bytes, 120)
                val paths = strings.filter { it.contains("res://") || it.contains("/") }
                val fallback = buildString {
                    appendLine("; ByteLab Godot Binary-to-Text Decoder — $fileName")
                    appendLine("; $compressionNote (Zstd/FastLZ payload blocks)")
                    appendLine("[gd_resource format=3]")
                    appendLine()
                    paths.forEachIndexed { idx, p ->
                        appendLine("[ext_resource type=\"Resource\" path=\"$p\" id=\"ext_$idx\"]")
                    }
                    appendLine()
                    appendLine("; Extracted embedded symbols:")
                    strings.filterNot { it in paths }.take(60).forEach { appendLine(";   $it") }
                }.trimEnd()
                return GodotBinaryDecodedResource(true, magic, "CompressedResource", "", paths.map { "Resource" to it }, strings, fallback)
            }
        }

        val wMagic = String(workingBytes, 0, 4, StandardCharsets.US_ASCII)
        if (wMagic != "RSRC") {
            val strings = extractPrintableAssetStrings(workingBytes, 80)
            return GodotBinaryDecodedResource(
                false, wMagic, "Unknown", "", emptyList(), strings,
                "# Not an RSRC/RSCC Godot resource ($fileName, magic=$wMagic)"
            )
        }

        val probeLe = ByteBuffer.wrap(workingBytes, 4, 20).order(ByteOrder.LITTLE_ENDIAN)
        val bigEndian = probeLe.int != 0
        val useReal64 = probeLe.int != 0
        val major = probeLe.int
        val minor = probeLe.int
        val formatVer = probeLe.int
        val engineVer = "$major.$minor (format v$formatVer)"
        val order = if (bigEndian) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val bb = ByteBuffer.wrap(workingBytes).order(order)

        var pos = 24
        fun readLenString(): String? {
            if (pos + 4 > workingBytes.size) return null
            val slen = bb.getInt(pos)
            pos += 4
            if (slen < 0 || slen > 65_536 || pos + slen > workingBytes.size) return null
            val s = String(workingBytes, pos, slen, StandardCharsets.UTF_8).trimEnd('\u0000')
            pos += slen
            return s
        }

        val resType = readLenString()?.ifBlank { "Resource" } ?: "Resource"
        // Skip importmd_ofs (8) + flags (4) + uid (8 if fmt>=4) + 11*4 reserved = 64 or 56 bytes
        val skipHeaderTail = (if (formatVer >= 4) 8 else 0) + 12 + 44
        if (pos + skipHeaderTail <= workingBytes.size) {
            pos += skipHeaderTail
        }

        val stringTable = mutableListOf<String>()
        if (pos + 4 <= workingBytes.size) {
            val strTableCount = bb.getInt(pos)
            if (strTableCount in 0..8192) {
                pos += 4
                for (i in 0 until strTableCount) {
                    val s = readLenString() ?: break
                    stringTable.add(s)
                }
            }
        }

        val extResources = mutableListOf<Pair<String, String>>()
        if (pos + 4 <= workingBytes.size) {
            val extCount = bb.getInt(pos)
            if (extCount in 0..2048) {
                pos += 4
                for (i in 0 until extCount) {
                    val t = readLenString() ?: break
                    val p = readLenString() ?: break
                    if (formatVer >= 4 && pos + 8 <= workingBytes.size) pos += 8 // UID
                    extResources.add(t to p)
                }
            }
        }

        // Also supplement with printable res:// paths and key/value property hints
        val printable = extractPrintableAssetStrings(workingBytes, 240)
        val resPaths = (extResources.map { it.second } + printable.filter { it.startsWith("res://") }).distinct()
        val isScene = resType == "PackedScene" || fileName.endsWith(".scn", ignoreCase = true)

        val textOut = buildString {
            appendLine("; Reconstructed by ByteLab Binary-to-Text Decoder from $fileName")
            compressionNote?.let { appendLine("; Decompressed from $it") }
            appendLine("; Engine: Godot $engineVer | Type: $resType | Real64: $useReal64")
            appendLine()
            if (isScene) {
                appendLine("[gd_scene load_steps=${extResources.size + 1} format=$formatVer]")
            } else {
                appendLine("[gd_resource type=\"$resType\" load_steps=${extResources.size + 1} format=$formatVer]")
            }
            if (extResources.isNotEmpty()) {
                appendLine()
                extResources.forEachIndexed { idx, (t, p) ->
                    appendLine("[ext_resource type=\"$t\" path=\"$p\" id=\"${idx + 1}\"]")
                }
            } else if (resPaths.isNotEmpty()) {
                appendLine()
                resPaths.forEachIndexed { idx, p ->
                    appendLine("[ext_resource type=\"Resource\" path=\"$p\" id=\"${idx + 1}\"]")
                }
            }
            if (stringTable.isNotEmpty()) {
                appendLine()
                appendLine("; Resource Property / Symbol Table (${stringTable.size} entries):")
                stringTable.filter { it.isNotBlank() }.take(80).forEachIndexed { idx, s ->
                    appendLine(";   [$idx] $s")
                }
            }
            val extraStrings = printable.filter { p -> p !in stringTable && !p.startsWith("res://") }
            if (extraStrings.isNotEmpty()) {
                appendLine()
                appendLine("; Additional Decoded Values:")
                extraStrings.take(50).forEach { appendLine(";   \"$it\"") }
            }
        }.trimEnd()

        return GodotBinaryDecodedResource(
            ok = true,
            magic = wMagic,
            resourceType = resType,
            engineVersion = engineVer,
            extResources = extResources.ifEmpty { resPaths.map { "Resource" to it } },
            stringTable = stringTable.ifEmpty { printable },
            textOutput = textOut
        )
    }

    // ───────── Unity .assets & UnityFS ─────────

    data class UnityAssetSummary(
        val formatLabel: String,
        val unityVersion: String?,
        val formatVersion: Int?,
        val metadataSize: Long,
        val fileSize: Long,
        val isBigEndian: Boolean,
        val previewStrings: List<String>
    )

    fun parseUnityHeader(bytes: ByteArray, totalSize: Long = bytes.size.toLong()): UnityAssetSummary {
        val ascii = String(bytes, 0, min(bytes.size, 96), StandardCharsets.US_ASCII)
        if (ascii.startsWith("UnityFS") || ascii.startsWith("UnityWeb") || ascii.startsWith("UnityRaw")) {
            val parts = ascii.split('\u0000').filter { it.isNotBlank() }
            val sig = parts.getOrNull(0) ?: "UnityFS"
            val playerVer = parts.getOrNull(1)?.takeIf { it.contains('.') }
            val unityVer = parts.getOrNull(2)?.takeIf { it.any { c -> c.isDigit() } } ?: playerVer
            val fmtVer = if (bytes.size >= 12) {
                // After null-terminated signature string
                val afterSig = bytes.indexOf(0.toByte())
                if (afterSig > 0 && afterSig + 5 <= bytes.size) {
                    ByteBuffer.wrap(bytes, afterSig + 1, 4).order(ByteOrder.BIG_ENDIAN).int
                } else null
            } else null
            val strings = extractPrintableAssetStrings(bytes, 24)
            return UnityAssetSummary(
                formatLabel = "Unity AssetBundle ($sig)",
                unityVersion = unityVer,
                formatVersion = fmtVer,
                metadataSize = 0L,
                fileSize = totalSize,
                isBigEndian = true,
                previewStrings = strings
            )
        }

        // Serialized Unity .assets header (big-endian v1..v22+)
        if (bytes.size >= 20) {
            val be = ByteBuffer.wrap(bytes, 0, 20).order(ByteOrder.BIG_ENDIAN)
            val metadataSize = be.int.toLong() and 0xFFFFFFFFL
            val fileSize = be.int.toLong() and 0xFFFFFFFFL
            val formatVersion = be.int
            val dataOffset = be.int.toLong() and 0xFFFFFFFFL
            val endian = bytes[16].toInt() != 0
            val strings = extractPrintableAssetStrings(bytes, 28)
            val verHint = strings.firstOrNull { Regex("""20\d\d\.\d+\.\d+""").containsMatchIn(it) || Regex("""6000\.\d+\.\d+""").containsMatchIn(it) }
            val valid = formatVersion in 5..30 && dataOffset <= totalSize.coerceAtLeast(fileSize)
            return UnityAssetSummary(
                formatLabel = if (valid) "Unity Serialized .assets (v$formatVersion)" else "Unity Binary / Resource Stream",
                unityVersion = verHint,
                formatVersion = formatVersion.takeIf { valid },
                metadataSize = if (valid) metadataSize else 0L,
                fileSize = if (valid && fileSize > 0L) fileSize else totalSize,
                isBigEndian = endian,
                previewStrings = strings
            )
        }

        return UnityAssetSummary(
            formatLabel = "Unity Data Blob",
            unityVersion = null,
            formatVersion = null,
            metadataSize = 0L,
            fileSize = totalSize,
            isBigEndian = false,
            previewStrings = emptyList()
        )
    }

    fun formatUnitySummary(summary: UnityAssetSummary): String = buildString {
        appendLine("── ${summary.formatLabel} ──")
        summary.unityVersion?.let { appendLine("Unity version: $it") }
        summary.formatVersion?.let { appendLine("Format version: $it") }
        if (summary.metadataSize > 0L) appendLine("Metadata size: ${summary.metadataSize} bytes")
        appendLine("File size: ${summary.fileSize} bytes  •  Endian: ${if (summary.isBigEndian) "Big" else "Little"}")
        if (summary.previewStrings.isNotEmpty()) {
            appendLine("\nEmbedded Identifiers / Asset Names:")
            summary.previewStrings.forEach { appendLine("  • $it") }
        }
    }.trimEnd()

    private fun extractPrintableAssetStrings(bytes: ByteArray, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val cur = StringBuilder()
        val scanLimit = min(bytes.size, 65_536)
        for (i in 0 until scanLimit) {
            val b = bytes[i].toInt() and 0xFF
            if (b in 32..126) {
                cur.append(b.toChar())
            } else {
                if (cur.length >= 4) {
                    val s = cur.toString().trim()
                    if (s.any { it.isLetterOrDigit() } && !s.all { it == ' ' }) {
                        out.add(s.take(80))
                        if (out.size >= limit) return out.toList()
                    }
                }
                cur.setLength(0)
            }
        }
        if (cur.length >= 4 && out.size < limit) {
            val s = cur.toString().trim()
            if (s.any { it.isLetterOrDigit() } && !s.all { it == ' ' }) {
                out.add(s.take(80))
            }
        }
        return out.toList()
    }
}
