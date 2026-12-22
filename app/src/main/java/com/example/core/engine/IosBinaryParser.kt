package com.example.core.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.regex.Pattern

/**
 * Decodes Apple XML Property Lists, Binary Property Lists (`bplist00`), `.mobileprovision`
 * profiles, and 32/64-bit / Universal Fat Mach-O iOS executables & frameworks.
 */
object PlistDecoder {

    data class PlistSummary(
        val format: String,
        val bundleId: String,
        val bundleName: String,
        val displayName: String,
        val executableName: String,
        val version: String,
        val shortVersion: String,
        val minOsVersion: String,
        val permissions: List<String>,
        val urlSchemes: List<String>,
        val formattedContent: String
    )

    fun isBinaryPlist(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[0] == 'b'.code.toByte() && bytes[1] == 'p'.code.toByte() &&
            bytes[2] == 'l'.code.toByte() && bytes[3] == 'i'.code.toByte() &&
            bytes[4] == 's'.code.toByte() && bytes[5] == 't'.code.toByte()

    fun decode(bytes: ByteArray): PlistSummary {
        if (isBinaryPlist(bytes)) {
            val root = runCatching { parseBinaryPlist(bytes) }.getOrNull()
            val formatted = if (root != null) renderPlistXml(root) else "// Malformed or truncated binary plist (bplist00)"
            val dict = root as? Map<*, *>
            return extractSummary(format = "Binary Plist (bplist00)", dict = dict, formatted = formatted)
        }

        val text = String(bytes, Charsets.UTF_8)
        // Also handle .mobileprovision CMS PKCS#7 wrapper by extracting <plist ...>...</plist>
        val plistStart = text.indexOf("<plist")
        val plistEnd = text.lastIndexOf("</plist>")
        val cleanXml = if (plistStart >= 0 && plistEnd > plistStart) {
            text.substring(plistStart, plistEnd + "</plist>".length)
        } else text

        val dict = parseSimpleXmlPlistDict(cleanXml)
        return extractSummary(
            format = if (plistStart > 0) "CMS-Wrapped XML Plist" else "XML Plist",
            dict = dict,
            formatted = cleanXml
        )
    }

    private fun extractSummary(
        format: String,
        dict: Map<*, *>?,
        formatted: String
    ): PlistSummary {
        fun str(key: String): String = dict?.get(key)?.toString()?.trim().orEmpty()
        val permissions = dict?.entries
            ?.filter { (k, _) -> k?.toString()?.startsWith("NS") == true && k.toString().endsWith("UsageDescription") }
            ?.map { (k, v) -> "${k}: ${v?.toString()?.take(80).orEmpty()}" }
            .orEmpty()

        val schemes = ArrayList<String>()
        val urlTypes = dict?.get("CFBundleURLTypes") as? List<*>
        urlTypes?.forEach { item ->
            val m = item as? Map<*, *>
            val sList = m?.get("CFBundleURLSchemes") as? List<*>
            sList?.forEach { s -> s?.toString()?.takeIf { it.isNotBlank() }?.let(schemes::add) }
        }

        return PlistSummary(
            format = format,
            bundleId = str("CFBundleIdentifier"),
            bundleName = str("CFBundleName"),
            displayName = str("CFBundleDisplayName").ifBlank { str("CFBundleName") },
            executableName = str("CFBundleExecutable"),
            version = str("CFBundleVersion"),
            shortVersion = str("CFBundleShortVersionString"),
            minOsVersion = str("MinimumOSVersion"),
            permissions = permissions,
            urlSchemes = schemes.distinct(),
            formattedContent = formatted
        )
    }

    private fun parseBinaryPlist(bytes: ByteArray): Any? {
        if (bytes.size < 40) return null
        val trailerOff = bytes.size - 32
        val offsetIntSize = bytes[trailerOff + 6].toInt() and 0xFF
        val objectRefSize = bytes[trailerOff + 7].toInt() and 0xFF
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.BIG_ENDIAN)
        val numObjects = buf.getLong(trailerOff + 8).toInt().coerceIn(0, 50_000)
        val topObject = buf.getLong(trailerOff + 16).toInt()
        val offsetTableOffset = buf.getLong(trailerOff + 24).toInt()

        if (offsetIntSize !in 1..8 || objectRefSize !in 1..8) return null
        if (offsetTableOffset < 8 || offsetTableOffset + numObjects * offsetIntSize > trailerOff) return null

        fun readUInt(off: Int, width: Int): Long {
            if (off < 0 || off + width > bytes.size) return 0L
            var v = 0L
            for (i in 0 until width) {
                v = (v shl 8) or (bytes[off + i].toLong() and 0xFFL)
            }
            return v
        }

        val offsets = IntArray(numObjects) { idx ->
            readUInt(offsetTableOffset + idx * offsetIntSize, offsetIntSize).toInt()
        }

        fun readCount(marker: Int, posAfterMarker: Int): Pair<Int, Int> {
            val low = marker and 0x0F
            if (low != 0x0F) return low to posAfterMarker
            if (posAfterMarker >= bytes.size) return 0 to posAfterMarker
            val intMarker = bytes[posAfterMarker].toInt() and 0xFF
            val byteLen = 1 shl (intMarker and 0x0F)
            val count = readUInt(posAfterMarker + 1, byteLen).toInt().coerceIn(0, 10_000)
            return count to (posAfterMarker + 1 + byteLen)
        }

        val visited = HashSet<Int>()
        fun readObj(objIdx: Int, depth: Int): Any? {
            if (depth > 32 || objIdx !in offsets.indices) return null
            if (!visited.add(objIdx)) return "<cyclic#$objIdx>"
            try {
                val off = offsets[objIdx]
                if (off !in 8 until trailerOff) return null
                val marker = bytes[off].toInt() and 0xFF
                val hi = (marker ushr 4) and 0x0F
                val lo = marker and 0x0F
                return when (hi) {
                    0x0 -> when (lo) {
                        0x00 -> null
                        0x08 -> false
                        0x09 -> true
                        else -> null
                    }
                    0x1 -> { // int
                        val len = 1 shl lo
                        readUInt(off + 1, len)
                    }
                    0x2 -> { // real
                        val len = 1 shl lo
                        if (len == 4 && off + 5 <= bytes.size) buf.getFloat(off + 1)
                        else if (len == 8 && off + 9 <= bytes.size) buf.getDouble(off + 1)
                        else 0.0
                    }
                    0x3 -> "Date(${if (off + 9 <= bytes.size) buf.getDouble(off + 1) else 0.0})"
                    0x4 -> { // data
                        val (len, start) = readCount(marker, off + 1)
                        val safe = len.coerceAtMost((bytes.size - start).coerceAtLeast(0))
                        "<data:$safe bytes>"
                    }
                    0x5 -> { // ASCII string
                        val (len, start) = readCount(marker, off + 1)
                        val safe = len.coerceAtMost((bytes.size - start).coerceAtLeast(0))
                        String(bytes, start, safe, Charsets.US_ASCII)
                    }
                    0x6 -> { // UTF-16BE string
                        val (charLen, start) = readCount(marker, off + 1)
                        val byteLen = (charLen * 2).coerceAtMost((bytes.size - start).coerceAtLeast(0))
                        String(bytes, start, byteLen, Charsets.UTF_16BE)
                    }
                    0xA, 0xC -> { // array / set
                        val (count, start) = readCount(marker, off + 1)
                        val list = ArrayList<Any?>(count.coerceAtMost(256))
                        for (i in 0 until count.coerceAtMost(256)) {
                            val ref = readUInt(start + i * objectRefSize, objectRefSize).toInt()
                            list.add(readObj(ref, depth + 1))
                        }
                        list
                    }
                    0xD -> { // dict
                        val (count, start) = readCount(marker, off + 1)
                        val map = LinkedHashMap<String, Any?>(count.coerceAtMost(256))
                        val keysEnd = start + count * objectRefSize
                        for (i in 0 until count.coerceAtMost(256)) {
                            val kRef = readUInt(start + i * objectRefSize, objectRefSize).toInt()
                            val vRef = readUInt(keysEnd + i * objectRefSize, objectRefSize).toInt()
                            val key = readObj(kRef, depth + 1)?.toString() ?: "key_$i"
                            val value = readObj(vRef, depth + 1)
                            map[key] = value
                        }
                        map
                    }
                    else -> "<bplist:0x${marker.toString(16)}>"
                }
            } finally {
                visited.remove(objIdx)
            }
        }

        return readObj(topObject, 0)
    }

    private fun renderPlistXml(root: Any?): String {
        val sb = StringBuilder()
        sb.appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        sb.appendLine("<!-- Decoded by ByteLab Binary Plist (bplist00) Parser -->")
        sb.appendLine("<plist version=\"1.0\">")
        fun writeNode(v: Any?, indent: String) {
            when (v) {
                is Map<*, *> -> {
                    sb.appendLine("$indent<dict>")
                    v.forEach { (k, value) ->
                        sb.appendLine("$indent    <key>${escapeXml(k.toString())}</key>")
                        writeNode(value, "$indent    ")
                    }
                    sb.appendLine("$indent</dict>")
                }
                is List<*> -> {
                    sb.appendLine("$indent<array>")
                    v.forEach { item -> writeNode(item, "$indent    ") }
                    sb.appendLine("$indent</array>")
                }
                is Boolean -> sb.appendLine("$indent<${if (v) "true" else "false"}/>")
                is Number -> sb.appendLine("$indent<integer>$v</integer>")
                null -> sb.appendLine("$indent<string></string>")
                else -> sb.appendLine("$indent<string>${escapeXml(v.toString())}</string>")
            }
        }
        writeNode(root, "")
        sb.appendLine("</plist>")
        return sb.toString()
    }

    private fun parseSimpleXmlPlistDict(xml: String): Map<String, Any> {
        val out = LinkedHashMap<String, Any>()
        val pairPattern = Pattern.compile(
            "<key>\\s*([^<]+?)\\s*</key>\\s*(?:<string>([^<]*)</string>|<integer>([^<]*)</integer>|<(true|false)\\s*/>)",
            Pattern.CASE_INSENSITIVE
        )
        val m = pairPattern.matcher(xml)
        while (m.find()) {
            val k = m.group(1)?.trim() ?: continue
            val v = m.group(2) ?: m.group(3) ?: m.group(4) ?: ""
            out[k] = v
        }
        return out
    }

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}

/**
 * 32/64-bit & Universal Fat Mach-O Parser for iOS app binaries, `.framework`, and `.dylib`.
 */
class IosBinaryParser {

    data class MachOSection(
        val segName: String,
        val sectName: String,
        val fileOffset: Int,
        val size: Int
    )

    data class MachOInspectionResult(
        val isValidMachO: Boolean,
        val isFatUniversal: Boolean,
        val fatArchitectures: List<String>,
        val activeArchitecture: String,
        val fileTypeLabel: String,
        val isEncryptedAppStore: Boolean,
        val minIosVersion: String,
        val uuid: String,
        val linkedDylibs: List<String>,
        val rpaths: List<String>,
        val objcClasses: List<String>,
        val swiftSymbols: List<String>,
        val exportedFunctions: List<String>,
        val objcSelectors: List<String>,
        val stringHints: List<String>,
        val hasCodeSignature: Boolean
    )

    fun isMachO(bytes: ByteArray): Boolean {
        if (bytes.size < 8) return false
        val be = ByteBuffer.wrap(bytes, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt(0).toLong() and 0xFFFFFFFFL
        return be == 0xCAFEBABEL || be == 0xBEBAFECAL ||
            be == 0xFEEDFACEL || be == 0xCEFAEDFEL ||
            be == 0xFEEDFACFL || be == 0xCFFAEDFEL
    }

    fun isMachOFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() < 16) return false
        return runCatching {
            val head = ByteArray(8)
            file.inputStream().use { it.read(head) == 8 } && isMachO(head)
        }.getOrDefault(false)
    }

    fun parseBoundedFile(file: File, maxBytes: Int = MAX_MACHO_BYTES): MachOInspectionResult {
        val len = file.length().coerceAtMost(maxBytes.toLong()).toInt()
        val buf = ByteArray(len)
        file.inputStream().use { input ->
            var off = 0
            while (off < len) {
                val r = input.read(buf, off, len - off)
                if (r <= 0) break
                off += r
            }
            return parseBytes(if (off == len) buf else buf.copyOf(off))
        }
    }

    fun parseBytes(rawBytes: ByteArray): MachOInspectionResult {
        if (!isMachO(rawBytes)) {
            return MachOInspectionResult(
                isValidMachO = false, isFatUniversal = false, fatArchitectures = emptyList(),
                activeArchitecture = "Unknown", fileTypeLabel = "Not Mach-O",
                isEncryptedAppStore = false, minIosVersion = "", uuid = "",
                linkedDylibs = emptyList(), rpaths = emptyList(),
                objcClasses = emptyList(), swiftSymbols = emptyList(),
                exportedFunctions = emptyList(), objcSelectors = emptyList(),
                stringHints = emptyList(), hasCodeSignature = false
            )
        }

        val beHeader = ByteBuffer.wrap(rawBytes).order(ByteOrder.BIG_ENDIAN)
        val firstMagic = beHeader.getInt(0).toLong() and 0xFFFFFFFFL
        var sliceOffset = 0
        var sliceSize = rawBytes.size
        var isFat = false
        val fatArchs = ArrayList<String>()

        if (firstMagic == 0xCAFEBABEL || firstMagic == 0xBEBAFECAL) {
            isFat = true
            val nFat = beHeader.getInt(4).coerceIn(0, 16)
            var bestOffset = 0
            var bestSize = 0
            for (i in 0 until nFat) {
                val archOff = 8 + i * 20
                if (archOff + 20 > rawBytes.size) break
                val cpuType = beHeader.getInt(archOff)
                val off = beHeader.getInt(archOff + 8)
                val sz = beHeader.getInt(archOff + 12)
                val label = cpuTypeName(cpuType)
                fatArchs.add(label)
                if ((cpuType == CPU_TYPE_ARM64 || bestOffset == 0) && off > 0 && off < rawBytes.size) {
                    bestOffset = off
                    bestSize = sz.coerceAtMost(rawBytes.size - off)
                    if (cpuType == CPU_TYPE_ARM64) break
                }
            }
            if (bestOffset > 0 && bestSize >= 32) {
                sliceOffset = bestOffset
                sliceSize = bestSize
            }
        }

        val slice = if (sliceOffset == 0 && sliceSize == rawBytes.size) rawBytes
        else rawBytes.copyOfRange(sliceOffset, minOf(rawBytes.size, sliceOffset + sliceSize))

        if (slice.size < 32) {
            return MachOInspectionResult(
                isValidMachO = false, isFatUniversal = isFat, fatArchitectures = fatArchs,
                activeArchitecture = "Truncated slice", fileTypeLabel = "Mach-O",
                isEncryptedAppStore = false, minIosVersion = "", uuid = "",
                linkedDylibs = emptyList(), rpaths = emptyList(),
                objcClasses = emptyList(), swiftSymbols = emptyList(),
                exportedFunctions = emptyList(), objcSelectors = emptyList(),
                stringHints = emptyList(), hasCodeSignature = false
            )
        }

        val magicLE = ByteBuffer.wrap(slice, 0, 4).order(ByteOrder.LITTLE_ENDIAN).getInt(0).toLong() and 0xFFFFFFFFL
        val is64 = magicLE == 0xFEEDFACFL ||
            (ByteBuffer.wrap(slice, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt(0).toLong() and 0xFFFFFFFFL) == 0xFEEDFACFL
        val isLittleEndian = magicLE == 0xFEEDFACFL || magicLE == 0xFEEDFACEL
        val buf = ByteBuffer.wrap(slice).order(if (isLittleEndian) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)

        val cpuType = buf.getInt(4)
        val fileType = buf.getInt(12)
        val ncmds = buf.getInt(16).coerceIn(0, 4096)
        val headerSize = if (is64) 32 else 28

        val fileTypeLabel = when (fileType) {
            1 -> "MH_OBJECT"
            2 -> "MH_EXECUTE (Main App)"
            6 -> "MH_DYLIB (Framework / Library)"
            8 -> "MH_BUNDLE (Plug-in)"
            else -> "Mach-O type=$fileType"
        }

        val linkedDylibs = ArrayList<String>()
        val rpaths = ArrayList<String>()
        val sections = ArrayList<MachOSection>()
        var symOff = 0
        var nSyms = 0
        var strOff = 0
        var strSize = 0
        var isEncrypted = false
        var hasCodeSig = false
        var uuid = ""
        var minIos = ""

        var cursor = headerSize
        for (i in 0 until ncmds) {
            if (cursor + 8 > slice.size) break
            val cmd = buf.getInt(cursor)
            val cmdSize = buf.getInt(cursor + 4)
            if (cmdSize < 8 || cursor + cmdSize > slice.size) break

            when (cmd) {
                LC_SYMTAB -> if (cmdSize >= 24) {
                    symOff = buf.getInt(cursor + 8)
                    nSyms = buf.getInt(cursor + 12).coerceIn(0, 30_000)
                    strOff = buf.getInt(cursor + 16)
                    strSize = buf.getInt(cursor + 20)
                }
                LC_LOAD_DYLIB, LC_LOAD_WEAK_DYLIB, LC_REEXPORT_DYLIB, LC_ID_DYLIB -> if (cmdSize >= 24) {
                    val nameRel = buf.getInt(cursor + 8)
                    if (nameRel in 12 until cmdSize) {
                        val libPath = readNullAscii(slice, cursor + nameRel, cmdSize - nameRel)
                        if (libPath.isNotBlank() && cmd != LC_ID_DYLIB) linkedDylibs.add(libPath)
                    }
                }
                LC_RPATH -> if (cmdSize >= 16) {
                    val pathRel = buf.getInt(cursor + 8)
                    if (pathRel in 12 until cmdSize) {
                        rpaths.add(readNullAscii(slice, cursor + pathRel, cmdSize - pathRel))
                    }
                }
                LC_UUID -> if (cmdSize >= 24) {
                    uuid = (0 until 16).joinToString("") { "%02X".format(slice[cursor + 8 + it].toInt() and 0xFF) }
                }
                LC_ENCRYPTION_INFO, LC_ENCRYPTION_INFO_64 -> if (cmdSize >= 20) {
                    val cryptId = buf.getInt(cursor + 16)
                    if (cryptId != 0) isEncrypted = true
                }
                LC_VERSION_MIN_IPHONEOS -> if (cmdSize >= 16) {
                    val ver = buf.getInt(cursor + 8)
                    minIos = "${(ver ushr 16) and 0xFFFF}.${(ver ushr 8) and 0xFF}.${ver and 0xFF}"
                }
                LC_BUILD_VERSION -> if (cmdSize >= 24) {
                    val minOs = buf.getInt(cursor + 16)
                    minIos = "${(minOs ushr 16) and 0xFFFF}.${(minOs ushr 8) and 0xFF}.${minOs and 0xFF}"
                }
                LC_CODE_SIGNATURE -> hasCodeSig = true
                LC_SEGMENT_64 -> if (cmdSize >= 72) {
                    val segName = readNullAscii(slice, cursor + 8, 16)
                    val nSects = buf.getInt(cursor + 64).coerceIn(0, 128)
                    for (si in 0 until nSects) {
                        val sOff = cursor + 72 + si * 80
                        if (sOff + 80 > cursor + cmdSize) break
                        val sectName = readNullAscii(slice, sOff, 16)
                        val sFileOff = buf.getInt(sOff + 48)
                        val sSize = buf.getLong(sOff + 40).toInt().coerceAtLeast(0)
                        sections.add(MachOSection(segName, sectName, sFileOff, sSize))
                    }
                }
            }
            cursor += cmdSize
        }

        val objcClasses = LinkedHashSet<String>()
        val swiftSymbols = LinkedHashSet<String>()
        val exportedFuncs = LinkedHashSet<String>()

        // 1. Parse LC_SYMTAB nlist entries
        if (symOff > 0 && nSyms > 0 && strOff > 0 && strOff < slice.size) {
            val nlistSize = if (is64) 16 else 12
            val strLimit = minOf(slice.size, strOff + strSize)
            for (i in 0 until nSyms) {
                val nOff = symOff + i * nlistSize
                if (nOff + nlistSize > slice.size) break
                val strIdx = buf.getInt(nOff)
                if (strIdx <= 0 || strOff + strIdx >= strLimit) continue
                val rawSym = readNullAscii(slice, strOff + strIdx, 180)
                if (rawSym.isBlank()) continue
                when {
                    rawSym.startsWith("_OBJC_CLASS_\$_") ->
                        objcClasses.add(rawSym.removePrefix("_OBJC_CLASS_\$_"))
                    rawSym.startsWith("_\$s") || rawSym.startsWith("_\$S") ||
                        rawSym.startsWith("\$s") || rawSym.startsWith("_swift_") ->
                        swiftSymbols.add(demangleSwiftHint(rawSym))
                    else -> {
                        val clean = rawSym.removePrefix("_")
                        if (clean.length >= 3 && exportedFuncs.size < 160) exportedFuncs.add(clean)
                    }
                }
            }
        }

        // 2. Scan __objc_classname, __objc_methname, __cstring sections (safe fallback when LC_SYMTAB stripped)
        val objcSelectors = LinkedHashSet<String>()
        val stringHints = LinkedHashSet<String>()
        for (sec in sections) {
            if (sec.fileOffset <= 0 || sec.fileOffset >= slice.size || sec.size <= 0) continue
            val end = minOf(slice.size, sec.fileOffset + sec.size)
            when (sec.sectName) {
                "__objc_classname" -> extractNullAscii(slice, sec.fileOffset, end, 250).forEach(objcClasses::add)
                "__objc_methname" -> extractNullAscii(slice, sec.fileOffset, end, 250).forEach(objcSelectors::add)
                "__cstring" -> extractNullAscii(slice, sec.fileOffset, end, 120)
                    .filter { it.length >= 5 && it.any(Char::isLetter) }
                    .forEach(stringHints::add)
            }
        }

        if (stringHints.isEmpty()) {
            extractPrintableFallback(slice, limit = 60).forEach(stringHints::add)
        }

        return MachOInspectionResult(
            isValidMachO = true,
            isFatUniversal = isFat,
            fatArchitectures = fatArchs,
            activeArchitecture = cpuTypeName(cpuType),
            fileTypeLabel = fileTypeLabel,
            isEncryptedAppStore = isEncrypted,
            minIosVersion = minIos,
            uuid = uuid,
            linkedDylibs = linkedDylibs.distinct(),
            rpaths = rpaths.distinct(),
            objcClasses = objcClasses.toList().take(300),
            swiftSymbols = swiftSymbols.toList().take(300),
            exportedFunctions = exportedFuncs.toList().take(160),
            objcSelectors = objcSelectors.toList().take(200),
            stringHints = stringHints.toList().take(100),
            hasCodeSignature = hasCodeSig
        )
    }

    fun renderReport(path: String, parsed: MachOInspectionResult): String = buildString {
        appendLine("// ByteLab iOS Mach-O Binary Inspector")
        appendLine("// Target       : $path")
        appendLine("// Format       : ${parsed.fileTypeLabel}")
        appendLine("// Architecture : ${parsed.activeArchitecture}${if (parsed.isFatUniversal) " (Fat slices: ${parsed.fatArchitectures.joinToString()})" else ""}")
        if (parsed.minIosVersion.isNotBlank()) appendLine("// Min iOS SDK  : ${parsed.minIosVersion}")
        if (parsed.uuid.isNotBlank()) appendLine("// Mach-O UUID  : ${parsed.uuid}")
        appendLine("// FairPlay DRM : ${if (parsed.isEncryptedAppStore) "ENCRYPTED (App Store cryptid != 0 — decrypt binary before static disassembly)" else "Decrypted / Unencrypted"}")
        appendLine("// Code Sign    : ${if (parsed.hasCodeSignature) "LC_CODE_SIGNATURE present" else "Unsigned"}")
        appendLine()
        appendLine("// Note: Compiled arm64/x86_64 Mach-O machine code is analyzed structurally for classes,")
        appendLine("//       Swift symbols, selectors, and linked frameworks without fabricating fake Swift/ObjC bodies.")

        if (parsed.linkedDylibs.isNotEmpty()) {
            appendLine()
            appendLine("// Linked Frameworks & Dylibs (${parsed.linkedDylibs.size}):")
            parsed.linkedDylibs.forEach { dylib ->
                appendLine("import ${dylib.substringAfterLast('/').removeSuffix(".dylib")}")
            }
        }

        if (parsed.objcClasses.isNotEmpty()) {
            appendLine()
            appendLine("// Objective-C Classes (${parsed.objcClasses.size}):")
            parsed.objcClasses.forEach { cls ->
                appendLine("@interface $cls : NSObject @end")
            }
        }

        if (parsed.swiftSymbols.isNotEmpty()) {
            appendLine()
            appendLine("// Swift Symbols & Demangled Hints (${parsed.swiftSymbols.size}):")
            parsed.swiftSymbols.forEach { sym ->
                appendLine("// swift: $sym")
            }
        }

        if (parsed.objcSelectors.isNotEmpty()) {
            appendLine()
            appendLine("// Objective-C Selectors (${parsed.objcSelectors.size}):")
            parsed.objcSelectors.take(100).forEach { sel ->
                appendLine("// @selector($sel)")
            }
        }

        if (parsed.exportedFunctions.isNotEmpty()) {
            appendLine()
            appendLine("// Imported / Exported C Symbols (${parsed.exportedFunctions.size}):")
            parsed.exportedFunctions.take(80).forEach { fn ->
                appendLine("extern void $fn(void);")
            }
        }

        if (parsed.stringHints.isNotEmpty()) {
            appendLine()
            appendLine("// Embedded __cstring Hints (${minOf(parsed.stringHints.size, 40)}):")
            parsed.stringHints.take(40).forEach { s ->
                appendLine("// \"${s.replace("\"", "\\\"")}\"")
            }
        }
    }

    private fun demangleSwiftHint(raw: String): String {
        val trimmed = raw.removePrefix("_")
        if (!trimmed.startsWith("\$s") && !trimmed.startsWith("\$S")) return trimmed
        // Extract readable length-prefixed identifiers from Swift mangled names (e.g., $s7DemoApp14ViewControllerC...)
        val parts = ArrayList<String>(4)
        var i = 2
        while (i < trimmed.length) {
            if (trimmed[i].isDigit()) {
                var len = 0
                val numStart = i
                while (i < trimmed.length && trimmed[i].isDigit()) {
                    len = len * 10 + (trimmed[i] - '0')
                    i++
                }
                if (len in 1..64 && i + len <= trimmed.length) {
                    val ident = trimmed.substring(i, i + len)
                    if (ident.all { it.isLetterOrDigit() || it == '_' }) {
                        parts.add(ident)
                    }
                    i += len
                    continue
                } else {
                    i = numStart + 1
                }
            } else {
                i++
            }
        }
        return if (parts.isNotEmpty()) "${parts.joinToString(".")}  [$trimmed]" else trimmed
    }

    private fun cpuTypeName(cpu: Int): String = when (cpu) {
        CPU_TYPE_ARM64 -> "ARM64 (AArch64)"
        CPU_TYPE_ARM64_32 -> "ARM64_32"
        CPU_TYPE_X86_64 -> "x86_64 (Simulator)"
        CPU_TYPE_ARM -> "ARMv7"
        CPU_TYPE_I386 -> "i386"
        else -> "CPU 0x${cpu.toString(16)}"
    }

    private fun readNullAscii(bytes: ByteArray, start: Int, maxLen: Int): String {
        var end = start
        val limit = minOf(bytes.size, start + maxLen)
        while (end < limit && bytes[end] != 0.toByte()) end++
        return String(bytes, start, end - start, Charsets.UTF_8)
    }

    private fun extractNullAscii(bytes: ByteArray, start: Int, end: Int, limit: Int): List<String> {
        val out = ArrayList<String>()
        var i = start
        while (i < end && out.size < limit) {
            if (bytes[i] == 0.toByte()) {
                i++
                continue
            }
            val s = i
            var printable = true
            while (i < end && bytes[i] != 0.toByte() && i - s < 120) {
                val c = bytes[i].toInt() and 0xFF
                if (c !in 32..126) printable = false
                i++
            }
            if (printable && i - s >= 2) {
                out.add(String(bytes, s, i - s, Charsets.UTF_8))
            }
            i++
        }
        return out
    }

    private fun extractPrintableFallback(bytes: ByteArray, limit: Int): List<String> {
        val out = LinkedHashSet<String>()
        val sb = StringBuilder(64)
        for (i in 0 until minOf(bytes.size, 256 * 1024)) {
            val c = bytes[i].toInt() and 0xFF
            if (c in 32..126) {
                if (sb.length < 100) sb.append(c.toChar())
            } else {
                if (sb.length >= 6 && sb.any(Char::isLetter)) {
                    out.add(sb.toString())
                    if (out.size >= limit) return out.toList()
                }
                sb.clear()
            }
        }
        return out.toList()
    }

    companion object {
        const val MAX_MACHO_BYTES = 10 * 1024 * 1024

        private const val CPU_TYPE_I386 = 0x00000007
        private const val CPU_TYPE_X86_64 = 0x01000007
        private const val CPU_TYPE_ARM = 0x0000000C
        private const val CPU_TYPE_ARM64 = 0x0100000C
        private const val CPU_TYPE_ARM64_32 = 0x0200000C

        private const val LC_SYMTAB = 0x02
        private const val LC_LOAD_DYLIB = 0x0C
        private const val LC_ID_DYLIB = 0x0D
        private const val LC_LOAD_WEAK_DYLIB = 0x80000018.toInt()
        private const val LC_RPATH = 0x8000001C.toInt()
        private const val LC_REEXPORT_DYLIB = 0x8000001F.toInt()
        private const val LC_SEGMENT_64 = 0x19
        private const val LC_UUID = 0x1B
        private const val LC_CODE_SIGNATURE = 0x1D
        private const val LC_ENCRYPTION_INFO = 0x21
        private const val LC_VERSION_MIN_IPHONEOS = 0x25
        private const val LC_ENCRYPTION_INFO_64 = 0x2C
        private const val LC_BUILD_VERSION = 0x32
    }
}
