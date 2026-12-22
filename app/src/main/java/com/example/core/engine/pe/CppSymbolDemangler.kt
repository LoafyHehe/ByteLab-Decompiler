package com.example.core.engine.pe

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin symbol demangler for MSVC (`?`), Itanium/MinGW C++ (`_Z`), Rust (`_R` v0 & `_ZN...17h...E` legacy),
 * plus MSVC & MinGW RTTI class/vtable recovery from PE `.rdata`/`.data` sections.
 */
object CppSymbolDemangler {

    data class DemangledSymbol(
        val raw: String,
        val displayName: String,
        val ownerClass: String?,
        val memberName: String,
        val paramsLabel: String,
        val scheme: String // "MSVC", "Itanium", "Rust", "C"
    )

    data class RttiClassInfo(
        val className: String,
        val vtableRva: Long?,
        val slotCount: Int,
        val baseClasses: List<String>,
        val rttiScheme: String
    )

    fun demangle(raw: String): DemangledSymbol {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("?") -> demangleMsvc(trimmed)
            trimmed.startsWith("_R") -> demangleRustV0(trimmed)
            trimmed.startsWith("_Z") && Regex(""".*17h[0-9a-f]{16}E$""").matches(trimmed) ->
                demangleRustLegacy(trimmed)
            trimmed.startsWith("_Z") -> demangleItanium(trimmed)
            else -> DemangledSymbol(
                raw = trimmed,
                displayName = trimmed,
                ownerClass = null,
                memberName = trimmed,
                paramsLabel = "",
                scheme = "C"
            )
        }
    }

    private fun demangleMsvc(name: String): DemangledSymbol {
        if (name.startsWith("??0")) {
            val parts = name.removePrefix("??0").substringBefore("@@").split("@").filter { it.isNotBlank() }.reversed()
            val cls = parts.joinToString("::").ifBlank { "Class" }
            val simple = cls.substringAfterLast("::")
            return DemangledSymbol(name, "$cls::$simple(...)", cls, simple, "...", "MSVC")
        }
        if (name.startsWith("??1")) {
            val parts = name.removePrefix("??1").substringBefore("@@").split("@").filter { it.isNotBlank() }.reversed()
            val cls = parts.joinToString("::").ifBlank { "Class" }
            val simple = "~${cls.substringAfterLast("::")}"
            return DemangledSymbol(name, "$cls::$simple()", cls, simple, "", "MSVC")
        }
        if (name.startsWith("??_7")) {
            val parts = name.removePrefix("??_7").substringBefore("@@").split("@").filter { it.isNotBlank() }.reversed()
            val cls = parts.joinToString("::").ifBlank { "Class" }
            return DemangledSymbol(name, "$cls::`vftable`", cls, "`vftable`", "", "MSVC")
        }
        val body = name.removePrefix("?")
        val atAt = body.indexOf("@@")
        if (atAt <= 0) {
            return DemangledSymbol(name, name, null, name, "", "MSVC")
        }
        val nameParts = body.substring(0, atAt).split("@").filter { it.isNotBlank() }
        val sigTail = body.substring(atAt + 2)
        val member = nameParts.firstOrNull() ?: name
        val owner = if (nameParts.size > 1) nameParts.drop(1).reversed().joinToString("::") else null
        val params = parseMsvcParamSummary(sigTail)
        val full = if (owner != null) "$owner::$member($params)" else "$member($params)"
        return DemangledSymbol(name, full, owner, member, params, "MSVC")
    }

    private fun parseMsvcParamSummary(sigTail: String): String {
        if (sigTail.isEmpty()) return ""
        // Skip access + calling convention tags e.g. QEAAX... or YAX...
        var idx = 0
        while (idx < sigTail.length && sigTail[idx] in listOf('Q', 'U', 'S', 'Y', 'E', 'A', 'I', 'F', 'C', 'B', 'K', 'L')) {
            idx++
            if (idx >= 5) break
        }
        if (idx >= sigTail.length) return ""
        val rest = sigTail.substring(idx)
        val args = ArrayList<String>()
        var i = 1 // skip return type code for summary
        while (i < rest.length && args.size < 6) {
            val ch = rest[i]
            if (ch == 'Z' || ch == '@') break
            val mapped = when (ch) {
                'X' -> "void"
                'D' -> "char"
                'E' -> "unsigned char"
                'F' -> "short"
                'G' -> "unsigned short"
                'H' -> "int"
                'I' -> "unsigned int"
                'J' -> "long"
                'K' -> "unsigned long"
                'M' -> "float"
                'N' -> "double"
                '_', 'W' -> {
                    i++
                    if (i < rest.length && rest[i] == 'N') "bool" else "int64_t"
                }
                'P' -> {
                    i++
                    if (i < rest.length && (rest[i] == 'E' || rest[i] == 'A' || rest[i] == 'B')) i++
                    "void*"
                }
                'A' -> {
                    i++
                    "const void&"
                }
                else -> null
            }
            if (mapped != null && mapped != "void") {
                args += mapped
            }
            i++
        }
        return args.joinToString(", ")
    }

    private fun demangleItanium(raw: String): DemangledSymbol {
        var pos = 2 // after "_Z"
        if (pos < raw.length && raw[pos] == 'L') pos++
        if (pos < raw.length && raw[pos] == 'N') {
            pos++
            // skip CV qualifiers
            while (pos < raw.length && raw[pos] in charArrayOf('r', 'V', 'K')) pos++
            val segments = ArrayList<String>()
            while (pos < raw.length && raw[pos] != 'E') {
                when {
                    raw[pos] == 'S' -> {
                        pos++
                        when {
                            pos < raw.length && raw[pos] == 't' -> { segments += "std"; pos++ }
                            pos < raw.length && raw[pos] == 's' -> { segments += "std::string"; pos++ }
                            pos < raw.length && raw[pos] == 'i' -> { segments += "std::istream"; pos++ }
                            pos < raw.length && raw[pos] == 'o' -> { segments += "std::ostream"; pos++ }
                            else -> {
                                while (pos < raw.length && raw[pos] != '_' && raw[pos].isLetterOrDigit()) pos++
                                if (pos < raw.length && raw[pos] == '_') pos++
                            }
                        }
                    }
                    raw[pos] in listOf('C', 'D') && pos + 1 < raw.length && raw[pos + 1].isDigit() -> {
                        val isDtor = raw[pos] == 'D'
                        pos += 2
                        val last = segments.lastOrNull() ?: "Object"
                        segments += if (isDtor) "~$last" else last
                    }
                    raw[pos].isDigit() -> {
                        val start = pos
                        while (pos < raw.length && raw[pos].isDigit()) pos++
                        val len = raw.substring(start, pos).toIntOrNull() ?: break
                        if (pos + len <= raw.length) {
                            segments += raw.substring(pos, pos + len)
                            pos += len
                        } else {
                            break
                        }
                    }
                    else -> break
                }
            }
            if (pos < raw.length && raw[pos] == 'E') pos++
            val params = parseItaniumParams(raw.substring(pos))
            val member = segments.lastOrNull() ?: raw
            val owner = if (segments.size > 1) segments.dropLast(1).joinToString("::") else null
            val display = if (owner != null) "$owner::$member($params)" else "$member($params)"
            return DemangledSymbol(raw, display, owner, member, params, "Itanium")
        }

        if (pos < raw.length && raw[pos].isDigit()) {
            val start = pos
            while (pos < raw.length && raw[pos].isDigit()) pos++
            val len = raw.substring(start, pos).toIntOrNull()
            if (len != null && pos + len <= raw.length) {
                val fn = raw.substring(pos, pos + len)
                val params = parseItaniumParams(raw.substring(pos + len))
                return DemangledSymbol(raw, "$fn($params)", null, fn, params, "Itanium")
            }
        }
        return DemangledSymbol(raw, raw, null, raw, "", "Itanium")
    }

    private fun parseItaniumParams(tail: String): String {
        if (tail.isEmpty() || tail == "v") return ""
        val out = ArrayList<String>()
        var i = 0
        var prefix = ""
        while (i < tail.length && out.size < 6) {
            when (tail[i]) {
                'P' -> { prefix += "*"; i++ }
                'R' -> { prefix += "&"; i++ }
                'K' -> { prefix = "const $prefix"; i++ }
                'i' -> { out += "${prefix}int".trim(); prefix = ""; i++ }
                'j' -> { out += "${prefix}unsigned int".trim(); prefix = ""; i++ }
                'l' -> { out += "${prefix}long".trim(); prefix = ""; i++ }
                'm' -> { out += "${prefix}unsigned long".trim(); prefix = ""; i++ }
                'x' -> { out += "${prefix}long long".trim(); prefix = ""; i++ }
                'y' -> { out += "${prefix}unsigned long long".trim(); prefix = ""; i++ }
                'b' -> { out += "${prefix}bool".trim(); prefix = ""; i++ }
                'c' -> { out += "${prefix}char".trim(); prefix = ""; i++ }
                'f' -> { out += "${prefix}float".trim(); prefix = ""; i++ }
                'd' -> { out += "${prefix}double".trim(); prefix = ""; i++ }
                'v' -> { if (prefix.isNotEmpty()) out += "${prefix}void".trim(); prefix = ""; i++ }
                else -> { prefix = ""; i++ }
            }
        }
        return out.joinToString(", ")
    }

    private fun demangleRustLegacy(raw: String): DemangledSymbol {
        val itanium = demangleItanium(raw)
        val cleanSegments = itanium.displayName
            .substringBeforeLast("(")
            .split("::")
            .filter { !Regex("""^h[0-9a-f]{16}$""").matches(it) }
            .map { seg ->
                seg.replace("\$u20\$", " ")
                    .replace("\$u7b\$", "{")
                    .replace("\$u7d\$", "}")
                    .replace("\$C\$", ",")
                    .replace("\$LT\$", "<")
                    .replace("\$GT\$", ">")
                    .replace("\$RF\$", "&")
                    .replace("\$BP\$", "*")
            }
        val member = cleanSegments.lastOrNull() ?: raw
        val owner = if (cleanSegments.size > 1) cleanSegments.dropLast(1).joinToString("::") else null
        val full = cleanSegments.joinToString("::").ifBlank { raw }
        return DemangledSymbol(raw, full, owner, member, "", "Rust")
    }

    private fun demangleRustV0(raw: String): DemangledSymbol {
        // Extract crate/path identifiers embedded as length-prefixed identifiers inside Rust v0 symbols (_R...)
        val matches = Regex("""(\d+)([A-Za-z_][A-Za-z0-9_]*)""").findAll(raw).mapNotNull { m ->
            val len = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val text = m.groupValues[2]
            if (len in 2..48 && text.length >= len) text.substring(0, len) else null
        }.toList()
        val filtered = matches.filterNot { it.startsWith("Cs") && it.length > 8 }
        val full = if (filtered.isNotEmpty()) filtered.joinToString("::") else raw
        val member = filtered.lastOrNull() ?: raw
        val owner = if (filtered.size > 1) filtered.dropLast(1).joinToString("::") else null
        return DemangledSymbol(raw, full, owner, member, "", "Rust")
    }

    /**
     * Scans `.rdata` / `.data` for MSVC RTTI TypeDescriptors (`.\?AV...@@`) and
     * MinGW RTTI typeinfo strings (`N10__cxxabiv1...` / `St...`).
     */
    fun recoverRttiClasses(
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ): List<RttiClassInfo> {
        val out = LinkedHashMap<String, RttiClassInfo>()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

        // 1. MSVC TypeDescriptors: ".?AV<Name>@@" or ".?AU<Name>@@"
        for ((rva, s) in pe.stringsByRva) {
            if (s.startsWith(".?AV") || s.startsWith(".?AU")) {
                val inner = s.drop(4).substringBefore("@@")
                val clean = inner.split("@").filter { it.isNotBlank() }.reversed().joinToString("::")
                if (clean.isNotBlank() && !clean.contains("type_info") && !clean.startsWith("__")) {
                    out.putIfAbsent(
                        clean,
                        RttiClassInfo(
                            className = clean,
                            vtableRva = findMsvcVtableForTypeDescriptor(bytes, buf, pe, rva),
                            slotCount = 0,
                            baseClasses = emptyList(),
                            rttiScheme = "MSVC RTTI"
                        )
                    )
                }
            } else if (s.startsWith("_ZTV") || (s.startsWith("N") && s.contains("__cxxabiv1"))) {
                val dem = if (s.startsWith("_Z")) demangle(s).displayName else s
                if (dem.isNotBlank()) {
                    out.putIfAbsent(
                        dem,
                        RttiClassInfo(
                            className = dem,
                            vtableRva = rva,
                            slotCount = 0,
                            baseClasses = emptyList(),
                            rttiScheme = "Itanium RTTI"
                        )
                    )
                }
            }
            if (out.size >= 120) break
        }

        return out.values.toList()
    }

    private fun findMsvcVtableForTypeDescriptor(
        bytes: ByteArray,
        buf: ByteBuffer,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        typeDescRva: Long
    ): Long? {
        // On x64, RTTICompleteObjectLocator has pTypeDescriptor at offset +12 (relative RVA to TypeDescriptor - 16 bytes header)
        val tdStructRva = (typeDescRva - if (pe.is64Bit) 16L else 8L).toInt()
        if (tdStructRva <= 0) return null
        val rdata = pe.sections.firstOrNull { it.name == ".rdata" || it.name == ".data" } ?: return null
        val start = rdata.rawOffset.coerceAtLeast(0)
        val end = minOf(bytes.size - 16, start + rdata.rawSize, start + 512 * 1024)
        var off = start
        while (off < end) {
            if (pe.is64Bit) {
                if (buf.getInt(off) == 1 && buf.getInt(off + 12) == tdStructRva) {
                    return rdata.virtualAddress + (off - rdata.rawOffset)
                }
            } else {
                val tdVa = (pe.imageBase + (typeDescRva - 8L)).toInt()
                if (buf.getInt(off) == 0 && buf.getInt(off + 12) == tdVa) {
                    return rdata.virtualAddress + (off - rdata.rawOffset)
                }
            }
            off += 4
        }
        return null
    }
}
