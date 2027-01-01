package com.example.core.engine.pe

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Pure-Kotlin symbol demangler for MSVC (`?`), Itanium/MinGW/ELF C++ (`_Z`), Rust (`_R` v0 & `_ZN...17h...E` legacy),
 * plus MSVC & Itanium RTTI class/vtable slot recovery from PE `.rdata`/`.data` sections.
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
        val rttiScheme: String,
        val slotRvas: List<Long> = emptyList()
    )

    private val RUST_LEGACY_TAIL_REGEX = Regex(""".*17h[0-9a-f]{16}E$""")
    private val RUST_HASH_SEG_REGEX = Regex("""^h[0-9a-f]{16}$""")
    private val RUST_V0_IDENT_REGEX = Regex("""(\d+)([A-Za-z_][A-Za-z0-9_]*)""")

    private val ITANIUM_OPERATORS = mapOf(
        "nw" to "operator new",
        "na" to "operator new[]",
        "dl" to "operator delete",
        "da" to "operator delete[]",
        "ps" to "operator+",
        "ng" to "operator-",
        "ad" to "operator&",
        "de" to "operator*",
        "co" to "operator~",
        "pl" to "operator+",
        "mi" to "operator-",
        "ml" to "operator*",
        "dv" to "operator/",
        "rm" to "operator%",
        "an" to "operator&",
        "or" to "operator|",
        "eo" to "operator^",
        "aS" to "operator=",
        "pL" to "operator+=",
        "mI" to "operator-=",
        "mL" to "operator*=",
        "dV" to "operator/=",
        "rM" to "operator%=",
        "aN" to "operator&=",
        "oR" to "operator|=",
        "eO" to "operator^=",
        "ls" to "operator<<",
        "rs" to "operator>>",
        "lS" to "operator<<=",
        "rS" to "operator>>=",
        "eq" to "operator==",
        "ne" to "operator!=",
        "lt" to "operator<",
        "gt" to "operator>",
        "le" to "operator<=",
        "ge" to "operator>=",
        "nt" to "operator!",
        "aa" to "operator&&",
        "oo" to "operator||",
        "pp" to "operator++",
        "mm" to "operator--",
        "cm" to "operator,",
        "pm" to "operator->*",
        "pt" to "operator->",
        "cl" to "operator()",
        "ix" to "operator[]",
        "qu" to "operator?"
    )

    private val MSVC_OPERATORS = mapOf(
        "2" to "operator new",
        "3" to "operator delete",
        "_U" to "operator new[]",
        "_V" to "operator delete[]",
        "4" to "operator=",
        "R" to "operator()",
        "A" to "operator[]",
        "C" to "operator->",
        "8" to "operator==",
        "9" to "operator!=",
        "H" to "operator+",
        "G" to "operator-",
        "D" to "operator*",
        "K" to "operator/",
        "Y" to "operator+=",
        "Z" to "operator-=",
        "M" to "operator<",
        "O" to "operator>"
    )

    fun demangle(raw: String): DemangledSymbol {
        val trimmed = raw.trim()
        return when {
            trimmed.startsWith("?") -> demangleMsvc(trimmed)
            trimmed.startsWith("_R") -> demangleRustV0(trimmed)
            trimmed.startsWith("_Z") && RUST_LEGACY_TAIL_REGEX.matches(trimmed) ->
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

    // -------------------------------------------------------------------------
    // MSVC Demangler
    // -------------------------------------------------------------------------

    private fun demangleMsvc(name: String): DemangledSymbol {
        if (name.startsWith("??0")) {
            val parts = decodeMsvcScope(name.removePrefix("??0").substringBefore("@@"))
            val cls = parts.joinToString("::").ifBlank { "Class" }
            val simple = cls.substringAfterLast("::").substringBefore('<')
            val params = parseMsvcParamSummary(name.substringAfter("@@", ""))
            return DemangledSymbol(name, "$cls::$simple($params)", cls, simple, params, "MSVC")
        }
        if (name.startsWith("??1")) {
            val parts = decodeMsvcScope(name.removePrefix("??1").substringBefore("@@"))
            val cls = parts.joinToString("::").ifBlank { "Class" }
            val simple = "~${cls.substringAfterLast("::").substringBefore('<')}"
            return DemangledSymbol(name, "$cls::$simple()", cls, simple, "", "MSVC")
        }
        if (name.startsWith("??_7")) {
            val parts = decodeMsvcScope(name.removePrefix("??_7").substringBefore("@@"))
            val cls = parts.joinToString("::").ifBlank { "Class" }
            return DemangledSymbol(name, "$cls::`vftable`", cls, "`vftable`", "", "MSVC")
        }
        if (name.startsWith("??")) {
            val afterPrefix = name.removePrefix("??")
            val opKey = MSVC_OPERATORS.keys.firstOrNull { afterPrefix.startsWith(it) }
            if (opKey != null) {
                val opName = MSVC_OPERATORS.getValue(opKey)
                val rest = afterPrefix.removePrefix(opKey)
                val atAt = rest.indexOf("@@")
                val scopeRaw = if (atAt >= 0) rest.substring(0, atAt) else ""
                val sigTail = if (atAt >= 0) rest.substring(atAt + 2) else ""
                val scope = decodeMsvcScope(scopeRaw)
                val owner = if (scope.isNotEmpty()) scope.joinToString("::") else null
                val params = parseMsvcParamSummary(sigTail)
                val full = if (owner != null) "$owner::$opName($params)" else "$opName($params)"
                return DemangledSymbol(name, full, owner, opName, params, "MSVC")
            }
        }
        val body = name.removePrefix("?")
        val atAt = body.indexOf("@@")
        if (atAt <= 0) {
            return DemangledSymbol(name, name, null, name, "", "MSVC")
        }
        val scope = decodeMsvcScope(body.substring(0, atAt), firstIsMember = true)
        val sigTail = body.substring(atAt + 2)
        val member = scope.lastOrNull() ?: name
        val owner = if (scope.size > 1) scope.dropLast(1).joinToString("::") else null
        val params = parseMsvcParamSummary(sigTail)
        val full = if (owner != null) "$owner::$member($params)" else "$member($params)"
        return DemangledSymbol(name, full, owner, member, params, "MSVC")
    }

    private fun decodeMsvcScope(scopeRaw: String, firstIsMember: Boolean = false): List<String> {
        if (scopeRaw.isBlank()) return emptyList()
        val rawTokens = scopeRaw.split('@').filter { it.isNotBlank() }
        if (rawTokens.isEmpty()) return emptyList()
        val out = ArrayList<String>(rawTokens.size)
        for (tok in rawTokens) {
            val cleaned = if (tok.startsWith("?$")) {
                val tName = tok.removePrefix("?$")
                "$tName<>"
            } else {
                tok
            }
            out += cleaned
        }
        return if (firstIsMember && out.size > 1) {
            val member = out.first()
            out.drop(1).reversed() + member
        } else {
            out.reversed()
        }
    }

    private fun parseMsvcParamSummary(sigTail: String): String {
        if (sigTail.isEmpty()) return ""
        var idx = 0
        while (idx < sigTail.length && sigTail[idx] in listOf('Q', 'U', 'S', 'Y', 'E', 'A', 'I', 'F', 'C', 'B', 'K', 'L')) {
            idx++
            if (idx >= 5) break
        }
        if (idx >= sigTail.length) return ""
        val rest = sigTail.substring(idx)
        val args = ArrayList<String>()
        var i = 1 // skip return type code for summary
        while (i < rest.length && args.size < 8) {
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
                '_' -> {
                    i++
                    when (rest.getOrNull(i)) {
                        'N' -> "bool"
                        'J' -> "int64_t"
                        'K' -> "uint64_t"
                        'W' -> "wchar_t"
                        else -> "int64_t"
                    }
                }
                'W' -> {
                    i++
                    "enum"
                }
                'P' -> {
                    if (i + 2 < rest.length && rest[i + 1] == '6' && rest[i + 2] == 'A') {
                        i += 3
                        "fn*"
                    } else {
                        i++
                        if (i < rest.length && (rest[i] == 'E' || rest[i] == 'A' || rest[i] == 'B' || rest[i] == 'C')) i++
                        "void*"
                    }
                }
                'A' -> {
                    i++
                    if (i < rest.length && (rest[i] == 'E' || rest[i] == 'A' || rest[i] == 'B')) i++
                    "const void&"
                }
                'V', 'U' -> {
                    val end = rest.indexOf("@@", i + 1)
                    if (end > i) {
                        val cls = decodeMsvcScope(rest.substring(i + 1, end)).joinToString("::")
                        i = end + 1
                        cls.ifBlank { "struct" }
                    } else {
                        "struct"
                    }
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

    // -------------------------------------------------------------------------
    // Itanium C++ ABI Demangler (_Z...)
    // -------------------------------------------------------------------------

    private class Cursor(val s: String, var pos: Int = 0) {
        fun eof(): Boolean = pos >= s.length
        fun peek(): Char = if (pos < s.length) s[pos] else '\u0000'
        fun consume(): Char = s[pos++]
        fun startsWith(prefix: String): Boolean = s.startsWith(prefix, pos)
    }

    private fun demangleItanium(raw: String): DemangledSymbol {
        val c = Cursor(raw, 2) // skip "_Z"
        if (c.peek() == 'L') c.consume()

        // RTTI & metadata symbols: _ZTV (vtable), _ZTI (typeinfo), _ZTS (typeinfo name), _ZTT (VTT), _ZGV (guard)
        val rttiTag = when {
            c.startsWith("TV") -> { c.pos += 2; "vtable" }
            c.startsWith("TI") -> { c.pos += 2; "typeinfo" }
            c.startsWith("TS") -> { c.pos += 2; "typeinfo name" }
            c.startsWith("TT") -> { c.pos += 2; "VTT" }
            c.startsWith("GV") -> { c.pos += 2; "guard variable" }
            else -> null
        }
        if (rttiTag != null) {
            val subs = ArrayList<String>()
            val targetType = parseItaniumType(c, subs).ifBlank { raw.substring(c.pos) }
            val clsOwner = targetType.substringBefore('<').trim().ifBlank { null }
            return DemangledSymbol(
                raw = raw,
                displayName = "$rttiTag for $targetType",
                ownerClass = clsOwner,
                memberName = rttiTag,
                paramsLabel = "",
                scheme = "Itanium"
            )
        }

        // Non-virtual & virtual thunks: _ZThn<off>_... or _ZTv<off>_n<voff>_...
        var isThunk = false
        if (c.startsWith("Th") || c.startsWith("Tv")) {
            isThunk = true
            val us = raw.indexOf('_', c.pos)
            if (us > 0) {
                c.pos = us + 1
                if (c.startsWith("_Z")) c.pos += 2
            }
        }

        val subs = ArrayList<String>()
        val isConstMethod: Boolean
        val segments = ArrayList<String>()

        if (c.peek() == 'N') {
            c.consume()
            while (!c.eof() && c.peek() in charArrayOf('r', 'V', 'K', 'R', 'O')) {
                c.consume()
            }
            parseNestedName(c, subs, segments)
            isConstMethod = false
        } else {
            val parsed = parseUnscopedName(c, subs)
            if (parsed.isNotEmpty()) segments += parsed
            isConstMethod = false
        }

        if (segments.isEmpty()) {
            return DemangledSymbol(raw, raw, null, raw, "", "Itanium")
        }

        val tail = if (!c.eof()) raw.substring(c.pos) else ""
        val params = if (tail.isNotEmpty()) parseItaniumParamList(Cursor(tail), subs) else ""
        val member = segments.last()
        val owner = if (segments.size > 1) segments.dropLast(1).joinToString("::") else null
        val core = if (owner != null) "$owner::$member($params)" else "$member($params)"
        val display = if (isThunk) "[thunk] $core" else if (isConstMethod) "$core const" else core
        return DemangledSymbol(raw, display, owner, member, params, "Itanium")
    }

    private fun parseNestedName(c: Cursor, subs: MutableList<String>, outSegments: MutableList<String>) {
        while (!c.eof() && c.peek() != 'E') {
            when {
                c.peek() == 'S' -> {
                    val sub = parseSubstitution(c, subs)
                    if (sub.isNotEmpty()) {
                        outSegments += sub
                    }
                }
                (c.peek() == 'C' || c.peek() == 'D') && c.pos + 1 < c.s.length && c.s[c.pos + 1].isDigit() -> {
                    val isDtor = c.consume() == 'D'
                    c.consume() // ctor/dtor variant digit
                    val cls = outSegments.lastOrNull()?.substringBefore('<') ?: "Object"
                    outSegments += if (isDtor) "~$cls" else cls
                }
                c.peek() == 'I' -> {
                    val tArgs = parseTemplateArgs(c, subs)
                    if (outSegments.isNotEmpty()) {
                        val lastIdx = outSegments.lastIndex
                        outSegments[lastIdx] = "${outSegments[lastIdx]}<$tArgs>"
                        subs += outSegments.joinToString("::")
                    }
                }
                c.peek().isDigit() -> {
                    val name = parseSourceName(c) ?: break
                    outSegments += name
                    if (c.peek() != 'I') {
                        subs += outSegments.joinToString("::")
                    }
                }
                c.pos + 1 < c.s.length && c.s.substring(c.pos, c.pos + 2) in ITANIUM_OPERATORS -> {
                    val code = c.s.substring(c.pos, c.pos + 2)
                    c.pos += 2
                    outSegments += ITANIUM_OPERATORS.getValue(code)
                }
                else -> break
            }
        }
        if (c.peek() == 'E') c.consume()
    }

    private fun parseUnscopedName(c: Cursor, subs: MutableList<String>): List<String> {
        val segs = ArrayList<String>(2)
        if (c.startsWith("St")) {
            c.pos += 2
            segs += "std"
        }
        when {
            c.peek().isDigit() -> {
                val n = parseSourceName(c)
                if (n != null) {
                    segs += n
                    if (c.peek() == 'I') {
                        val tArgs = parseTemplateArgs(c, subs)
                        segs[segs.lastIndex] = "${segs.last()}<$tArgs>"
                    }
                }
            }
            c.pos + 1 < c.s.length && c.s.substring(c.pos, c.pos + 2) in ITANIUM_OPERATORS -> {
                val code = c.s.substring(c.pos, c.pos + 2)
                c.pos += 2
                segs += ITANIUM_OPERATORS.getValue(code)
            }
        }
        return segs
    }

    private fun parseSourceName(c: Cursor): String? {
        val start = c.pos
        while (!c.eof() && c.peek().isDigit()) c.consume()
        val len = c.s.substring(start, c.pos).toIntOrNull() ?: return null
        if (len <= 0 || c.pos + len > c.s.length) return null
        val ident = c.s.substring(c.pos, c.pos + len)
        c.pos += len
        return ident
    }

    private fun parseTemplateArgs(c: Cursor, subs: MutableList<String>): String {
        if (c.peek() != 'I') return ""
        c.consume()
        val args = ArrayList<String>(4)
        while (!c.eof() && c.peek() != 'E') {
            if (c.peek() == 'L') {
                // Literal template arg: L<type><val>E
                c.consume()
                val litType = parseItaniumType(c, subs)
                val valStart = c.pos
                while (!c.eof() && c.peek() != 'E') c.consume()
                val litVal = c.s.substring(valStart, c.pos)
                if (c.peek() == 'E') c.consume()
                args += if (litVal.isNotEmpty()) litVal else litType
            } else {
                val t = parseItaniumType(c, subs)
                if (t.isNotEmpty()) args += t else c.consume()
            }
        }
        if (c.peek() == 'E') c.consume()
        return args.joinToString(", ")
    }

    private fun parseSubstitution(c: Cursor, subs: List<String>): String {
        c.consume() // 'S'
        if (c.eof()) return "std"
        return when (val ch = c.consume()) {
            't' -> "std"
            'a' -> "std::allocator"
            'b' -> "std::basic_string"
            's' -> "std::string"
            'i' -> "std::istream"
            'o' -> "std::ostream"
            'd' -> "std::iostream"
            '_' -> subs.firstOrNull() ?: "S_"
            else -> {
                val idBuf = StringBuilder().append(ch)
                while (!c.eof() && c.peek() != '_') idBuf.append(c.consume())
                if (c.peek() == '_') c.consume()
                val key = idBuf.toString()
                val idx = key.toIntOrNull(36)?.plus(1)
                if (idx != null && idx in subs.indices) subs[idx] else subs.lastOrNull() ?: "T"
            }
        }
    }

    private fun parseItaniumParamList(c: Cursor, subs: MutableList<String>): String {
        if (c.eof() || (c.s == "v")) return ""
        val out = ArrayList<String>(6)
        while (!c.eof() && out.size < 8) {
            val t = parseItaniumType(c, subs)
            if (t.isEmpty()) break
            if (t == "void" && out.isEmpty() && c.eof()) return ""
            out += t
        }
        return out.joinToString(", ")
    }

    private fun parseItaniumType(c: Cursor, subs: MutableList<String>): String {
        if (c.eof()) return ""
        return when (val ch = c.consume()) {
            'v' -> "void"
            'b' -> "bool"
            'c' -> "char"
            'a' -> "signed char"
            'h' -> "unsigned char"
            's' -> "short"
            't' -> "unsigned short"
            'i' -> "int"
            'j' -> "unsigned int"
            'l' -> "long"
            'm' -> "unsigned long"
            'x' -> "long long"
            'y' -> "unsigned long long"
            'f' -> "float"
            'd' -> "double"
            'e' -> "long double"
            'z' -> "..."
            'n' -> "__int128"
            'o' -> "unsigned __int128"
            'w' -> "wchar_t"
            'P' -> "${parseItaniumType(c, subs)}*"
            'R' -> "${parseItaniumType(c, subs)}&"
            'O' -> "${parseItaniumType(c, subs)}&&"
            'K' -> "const ${parseItaniumType(c, subs)}"
            'V' -> "volatile ${parseItaniumType(c, subs)}"
            'r' -> "restrict ${parseItaniumType(c, subs)}"
            'D' -> when (c.peek()) {
                'n' -> { c.consume(); "std::nullptr_t" }
                'i' -> { c.consume(); "char32_t" }
                's' -> { c.consume(); "char16_t" }
                else -> "auto"
            }
            'N' -> {
                val segs = ArrayList<String>()
                parseNestedName(c, subs, segs)
                val full = segs.joinToString("::")
                if (full.isNotEmpty()) subs += full
                full
            }
            'S' -> {
                c.pos--
                val base = parseSubstitution(c, subs)
                if (c.peek() == 'I') "$base<${parseTemplateArgs(c, subs)}>" else base
            }
            'F' -> {
                val ret = parseItaniumType(c, subs)
                val pList = ArrayList<String>()
                while (!c.eof() && c.peek() != 'E') {
                    val pt = parseItaniumType(c, subs)
                    if (pt.isEmpty()) break
                    if (pt != "void" || pList.isNotEmpty()) pList += pt
                }
                if (c.peek() == 'E') c.consume()
                "$ret(*)(${pList.joinToString(", ")})"
            }
            'A' -> {
                val dim = StringBuilder()
                while (!c.eof() && c.peek() != '_') dim.append(c.consume())
                if (c.peek() == '_') c.consume()
                val elem = parseItaniumType(c, subs)
                "$elem[$dim]"
            }
            in '0'..'9' -> {
                c.pos--
                val name = parseSourceName(c) ?: return ""
                val resolved = if (c.peek() == 'I') "$name<${parseTemplateArgs(c, subs)}>" else name
                subs += resolved
                resolved
            }
            else -> ""
        }
    }

    // -------------------------------------------------------------------------
    // Rust Demanglers
    // -------------------------------------------------------------------------

    private fun demangleRustLegacy(raw: String): DemangledSymbol {
        val itanium = demangleItanium(raw)
        val cleanSegments = itanium.displayName
            .substringBeforeLast("(")
            .split("::")
            .filter { !RUST_HASH_SEG_REGEX.matches(it) }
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
        val matches = RUST_V0_IDENT_REGEX.findAll(raw).mapNotNull { m ->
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

    // -------------------------------------------------------------------------
    // MSVC & MinGW RTTI Class & VTable Slot Recovery (PE)
    // -------------------------------------------------------------------------

    fun recoverRttiClasses(
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ): List<RttiClassInfo> {
        val out = LinkedHashMap<String, RttiClassInfo>()
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val ptrSize = if (pe.is64Bit) 8 else 4

        for ((rva, s) in pe.stringsByRva) {
            if (s.startsWith(".?AV") || s.startsWith(".?AU")) {
                val inner = s.drop(4).substringBefore("@@")
                val clean = inner.split("@").filter { it.isNotBlank() }.reversed().joinToString("::")
                if (clean.isNotBlank() && !clean.contains("type_info") && !clean.startsWith("__")) {
                    val colRva = findMsvcCompleteObjectLocator(bytes, buf, pe, rva)
                    val (vtableRva, slots) = if (colRva != null) {
                        findMsvcVtableSlotsByCol(bytes, buf, pe, colRva, ptrSize)
                    } else {
                        null to emptyList()
                    }
                    out.putIfAbsent(
                        clean,
                        RttiClassInfo(
                            className = clean,
                            vtableRva = vtableRva ?: colRva,
                            slotCount = slots.size,
                            baseClasses = emptyList(),
                            rttiScheme = "MSVC RTTI",
                            slotRvas = slots
                        )
                    )
                }
            } else if (s.startsWith("_ZTV") || (s.startsWith("N") && s.contains("__cxxabiv1"))) {
                val dem = if (s.startsWith("_Z")) demangle(s).ownerClass ?: demangle(s).displayName else s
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

    private fun findMsvcCompleteObjectLocator(
        bytes: ByteArray,
        buf: ByteBuffer,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        typeDescNameRva: Long
    ): Long? {
        // MSVC TypeDescriptor begins 8 bytes (x86) or 16 bytes (x64) before its ".?AV..." name string.
        val tdStructRva = (typeDescNameRva - if (pe.is64Bit) 16L else 8L).toInt()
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
                val tdVa = (pe.imageBase + (typeDescNameRva - 8L)).toInt()
                if (buf.getInt(off) == 0 && buf.getInt(off + 12) == tdVa) {
                    return rdata.virtualAddress + (off - rdata.rawOffset)
                }
            }
            off += 4
        }
        return null
    }

    private fun findMsvcVtableSlotsByCol(
        bytes: ByteArray,
        buf: ByteBuffer,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        colRva: Long,
        ptrSize: Int
    ): Pair<Long?, List<Long>> {
        val targetColVa = pe.imageBase + colRva
        val execRanges = pe.sections.filter { it.isExecutable }.map {
            it.virtualAddress until (it.virtualAddress + maxOf(it.virtualSize, it.rawSize))
        }
        for (sec in pe.sections) {
            if (sec.name != ".rdata" && sec.name != ".data") continue
            val start = sec.rawOffset.coerceAtLeast(0)
            val end = minOf(bytes.size - ptrSize * 2, start + sec.rawSize, start + 512 * 1024)
            var off = start
            while (off + ptrSize <= end) {
                val va = if (pe.is64Bit) buf.getLong(off) else (buf.getInt(off).toLong() and 0xFFFFFFFFL)
                if (va == targetColVa) {
                    val vftableOff = off + ptrSize
                    val vftableRva = sec.virtualAddress + (vftableOff - sec.rawOffset)
                    val slots = ArrayList<Long>(16)
                    var slotOff = vftableOff
                    while (slotOff + ptrSize <= bytes.size && slots.size < 32) {
                        val fnVa = if (pe.is64Bit) buf.getLong(slotOff) else (buf.getInt(slotOff).toLong() and 0xFFFFFFFFL)
                        val fnRva = fnVa - pe.imageBase
                        if (execRanges.any { fnRva in it }) {
                            slots += fnRva
                        } else {
                            break
                        }
                        slotOff += ptrSize
                    }
                    return vftableRva to slots
                }
                off += ptrSize
            }
        }
        return null to emptyList()
    }
}
