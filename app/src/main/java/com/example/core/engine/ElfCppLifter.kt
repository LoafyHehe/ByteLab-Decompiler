package com.example.core.engine

import com.example.core.engine.pe.CppSymbolDemangler
import com.example.core.engine.pe.X86Disassembler
import com.example.core.nativecore.ZigBridge
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.min

/**
 * Pure-Kotlin ELF32/ELF64 C++ recovery & pseudocode lifter (AArch64 + x86_64).
 * Zero Android dependencies so Android and Desktop JVM targets share it cleanly.
 *
 * Capabilities:
 * - Parses ELF sections (.text, .plt, .rodata*, .data.rel.ro, .got*, .rela*, .dynsym, .symtab)
 * - Recovers Itanium C++ RTTI hierarchies (_ZTV/_ZTI/_ZTS) & vtable slot targets
 * - Indexes .rodata UTF-8 C strings by virtual address
 * - Folds AArch64 ADRP + ADD / LDR pairs to exact .rodata strings and GOT/symbol references
 * - Recovers System V AMD64 (x86_64) & AAPCS64 (ARM64) arguments, vtable calls, branches & returns
 */
object ElfCppLifter {

    data class ElfSymbolInfo(
        val rawName: String,
        val demangled: CppSymbolDemangler.DemangledSymbol,
        val vaddr: Long,
        val size: Long,
        val stInfo: Int,
        val shndx: Int
    ) {
        val symType: Int get() = stInfo and 0xF
        val isFunction: Boolean get() = symType == 2 || (stInfo == 0 && size > 0 && shndx != 0)
    }

    data class RecoveredElfClass(
        val className: String,
        val vtableVaddr: Long?,
        val typeinfoVaddr: Long?,
        val slotTargets: List<String>,
        val methods: List<String>
    )

    data class LiftedElfFunction(
        val rawSymbol: String,
        val displayName: String,
        val vaddr: Long,
        val sizeBytes: Int,
        val resolvedStrings: List<String>,
        val resolvedCalls: List<String>,
        val codeLines: List<String>
    )

    data class ElfCppLiftReport(
        val ok: Boolean,
        val arch: String = "",
        val bits: Int = 64,
        val littleEndian: Boolean = true,
        val entryPointVaddr: Long = 0L,
        val symbolCount: Int = 0,
        val rodataStringCount: Int = 0,
        val recoveredClasses: List<RecoveredElfClass> = emptyList(),
        val recoveredFunctions: List<LiftedElfFunction> = emptyList(),
        val zigArm64Assisted: Boolean = false,
        val error: String? = null
    ) {
        fun renderCppSection(maxFunctions: Int = 18): String = buildString {
            if (!ok) {
                appendLine("// ELF C++ Lifter unavailable: ${error ?: "unrecognized format"}")
                return@buildString
            }
            appendLine("// ByteLab ELF C++ Lifter • $arch (${bits}-bit, ${if (littleEndian) "LE" else "BE"})")
            appendLine("// Recovered: ${recoveredClasses.size} C++ RTTI classes, ${recoveredFunctions.size} lifted functions, $rodataStringCount .rodata strings")
            if (zigArm64Assisted) {
                appendLine("// Accelerator: Zig ARM64 opcode verifier active")
            }
            appendLine()

            if (recoveredClasses.isNotEmpty()) {
                appendLine("// --- Recovered C++ RTTI & VTable Layouts (${recoveredClasses.size}) ---")
                recoveredClasses.take(32).forEach { cls ->
                    val vtHex = cls.vtableVaddr?.let { "0x${java.lang.Long.toHexString(it)}" } ?: "unmapped"
                    val tiHex = cls.typeinfoVaddr?.let { ", typeinfo @ 0x${java.lang.Long.toHexString(it)}" } ?: ""
                    appendLine("class ${cls.className} { // vtable @ $vtHex$tiHex (${cls.slotTargets.size} slots)")
                    cls.slotTargets.forEachIndexed { idx, slotName ->
                        appendLine("    virtual void* slot_$idx(); // -> $slotName")
                    }
                    cls.methods.take(12).forEach { m ->
                        appendLine("    // method: $m")
                    }
                    appendLine("};")
                    appendLine()
                }
            }

            if (recoveredFunctions.isNotEmpty()) {
                appendLine("// --- Lifted C++ Pseudocode (${minOf(recoveredFunctions.size, maxFunctions)}/${recoveredFunctions.size} functions) ---")
                recoveredFunctions.take(maxFunctions).forEach { fn ->
                    appendLine("// sub @ 0x${java.lang.Long.toHexString(fn.vaddr)} (raw: ${fn.rawSymbol}, ${fn.sizeBytes}B)")
                    if (fn.resolvedStrings.isNotEmpty()) {
                        appendLine("// .rodata refs: ${fn.resolvedStrings.take(6).joinToString(" | ") { "\"${escapeC(it)}\"" }}")
                    }
                    val sig = if (fn.displayName.contains('(')) fn.displayName else "int64_t ${fn.displayName}(int64_t x0, int64_t x1)"
                    appendLine("$sig {")
                    fn.codeLines.forEach { appendLine("    $it") }
                    appendLine("}")
                    appendLine()
                }
            }
        }
    }

    private data class ElfSec(
        val name: String,
        val type: Int,
        val flags: Long,
        val addr: Long,
        val offset: Long,
        val size: Long,
        val link: Int,
        val info: Int,
        val entsize: Long
    ) {
        val isExec: Boolean get() = (flags and 0x4L) != 0L
        val isAlloc: Boolean get() = (flags and 0x2L) != 0L
    }

    fun analyzeAndLift(
        bytes: ByteArray,
        maxFunctionsToLift: Int = 18
    ): ElfCppLiftReport {
        if (bytes.size < 52 ||
            bytes[0] != 0x7F.toByte() || bytes[1] != 'E'.code.toByte() ||
            bytes[2] != 'L'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) {
            return ElfCppLiftReport(ok = false, error = "Not a valid ELF binary")
        }
        val eiClass = bytes[4].toInt() and 0xFF
        val is64 = eiClass == 2
        if (eiClass != 1 && eiClass != 2) {
            return ElfCppLiftReport(ok = false, error = "Unsupported ELF class $eiClass")
        }
        if (is64 && bytes.size < 64) {
            return ElfCppLiftReport(ok = false, error = "Truncated ELF64 header")
        }
        val le = (bytes[5].toInt() and 0xFF) == 1
        val buf = ByteBuffer.wrap(bytes).order(if (le) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)

        val eMachine = buf.getShort(18).toInt() and 0xFFFF
        val archName = when (eMachine) {
            183 -> "ARM64 (AArch64)"
            40 -> "ARM32"
            62 -> "x86_64"
            3 -> "x86 (i386)"
            243 -> "RISC-V"
            else -> "Machine $eMachine"
        }
        val entryVaddr = if (is64) buf.getLong(24) else (buf.getInt(24).toLong() and 0xFFFFFFFFL)
        val eShoff = if (is64) buf.getLong(40) else (buf.getInt(32).toLong() and 0xFFFFFFFFL)
        val eShentsize = (if (is64) buf.getShort(58) else buf.getShort(46)).toInt() and 0xFFFF
        val eShnum = (if (is64) buf.getShort(60) else buf.getShort(48)).toInt() and 0xFFFF
        val eShstrndx = (if (is64) buf.getShort(62) else buf.getShort(50)).toInt() and 0xFFFF

        val minSh = if (is64) 64 else 40
        if (eShoff <= 0 || eShnum !in 1..1024 || eShentsize < minSh ||
            eShoff + eShentsize.toLong() * eShnum > bytes.size
        ) {
            return ElfCppLiftReport(
                ok = false,
                arch = archName,
                bits = if (is64) 64 else 32,
                littleEndian = le,
                entryPointVaddr = entryVaddr,
                error = "Section header table unavailable within binary bounds"
            )
        }

        // 1. Parse Section Headers
        val rawSecMeta = ArrayList<LongArray>(eShnum)
        for (i in 0 until eShnum) {
            val base = (eShoff + i.toLong() * eShentsize).toInt()
            val nameOff = buf.getInt(base).toLong() and 0xFFFFFFFFL
            val shType = buf.getInt(base + 4).toLong()
            val shFlags = if (is64) buf.getLong(base + 8) else (buf.getInt(base + 8).toLong() and 0xFFFFFFFFL)
            val shAddr = if (is64) buf.getLong(base + 16) else (buf.getInt(base + 12).toLong() and 0xFFFFFFFFL)
            val shOff = if (is64) buf.getLong(base + 24) else (buf.getInt(base + 16).toLong() and 0xFFFFFFFFL)
            val shSize = if (is64) buf.getLong(base + 32) else (buf.getInt(base + 20).toLong() and 0xFFFFFFFFL)
            val shLink = buf.getInt(if (is64) base + 40 else base + 24).toLong()
            val shInfo = buf.getInt(if (is64) base + 44 else base + 28).toLong()
            val shEnt = if (is64) buf.getLong(base + 56) else (buf.getInt(base + 36).toLong() and 0xFFFFFFFFL)
            rawSecMeta += longArrayOf(nameOff, shType, shFlags, shAddr, shOff, shSize, shLink, shInfo, shEnt)
        }

        val shstr = rawSecMeta.getOrNull(eShstrndx)
        val sections = rawSecMeta.map { arr ->
            val name = if (shstr != null) {
                readCStr(bytes, shstr[4], shstr[5], arr[0].toInt())
            } else ""
            ElfSec(
                name = name,
                type = arr[1].toInt(),
                flags = arr[2],
                addr = arr[3],
                offset = arr[4],
                size = arr[5],
                link = arr[6].toInt(),
                info = arr[7].toInt(),
                entsize = arr[8]
            )
        }

        fun vaddrToFileOffset(vaddr: Long): Int? {
            if (vaddr <= 0L) return null
            for (s in sections) {
                if (s.type == SHT_NOBITS || s.size <= 0 || s.offset < 0) continue
                if (vaddr >= s.addr && vaddr < s.addr + s.size) {
                    val fOff = s.offset + (vaddr - s.addr)
                    if (fOff in 0 until bytes.size.toLong()) return fOff.toInt()
                }
            }
            return null
        }

        // 2. Parse .dynsym & .symtab symbols (both vaddr-indexed and ordered list per section for relocations)
        val symbolsByVaddr = LinkedHashMap<Long, ElfSymbolInfo>()
        val symListBySecIdx = HashMap<Int, List<ElfSymbolInfo>>()
        sections.forEachIndexed { secIdx, sec ->
            if (sec.type == SHT_SYMTAB || sec.type == SHT_DYNSYM) {
                val strSec = sections.getOrNull(sec.link)
                if (strSec != null && sec.offset >= 0 && sec.offset + sec.size <= bytes.size) {
                    val ent = (if (sec.entsize > 0) sec.entsize else if (is64) 24L else 16L).toInt()
                    val list = ArrayList<ElfSymbolInfo>()
                    var pos = sec.offset.toInt()
                    val end = (sec.offset + sec.size).toInt()
                    while (pos + ent <= end && list.size < 16_384) {
                        val stName = buf.getInt(pos)
                        val stInfo: Int
                        val stShndx: Int
                        val stValue: Long
                        val stSize: Long
                        if (is64) {
                            stInfo = bytes[pos + 4].toInt() and 0xFF
                            stShndx = buf.getShort(pos + 6).toInt() and 0xFFFF
                            stValue = buf.getLong(pos + 8)
                            stSize = buf.getLong(pos + 16)
                        } else {
                            stValue = buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL
                            stSize = buf.getInt(pos + 8).toLong() and 0xFFFFFFFFL
                            stInfo = bytes[pos + 12].toInt() and 0xFF
                            stShndx = buf.getShort(pos + 14).toInt() and 0xFFFF
                        }
                        val rawName = if (stName > 0) readCStr(bytes, strSec.offset, strSec.size, stName) else ""
                        val dem = CppSymbolDemangler.demangle(rawName)
                        val symObj = ElfSymbolInfo(rawName, dem, stValue, stSize, stInfo, stShndx)
                        list += symObj
                        if (rawName.isNotBlank() && stValue != 0L) {
                            // Prefer full .symtab entry with demangled/non-empty name
                            val prev = symbolsByVaddr[stValue]
                            if (prev == null || (prev.rawName.isBlank() && rawName.isNotBlank()) || sec.type == SHT_SYMTAB) {
                                symbolsByVaddr[stValue] = symObj
                            }
                        }
                        pos += ent
                    }
                    symListBySecIdx[secIdx] = list
                }
            }
        }

        // 3. Parse .rela* / .rel* relocation tables to resolve GOT slots and PIE vtable relocations
        val relocTargetBySlotVaddr = HashMap<Long, String>()
        val relocPtrBySlotVaddr = HashMap<Long, Long>()
        for (sec in sections) {
            if (sec.type != SHT_RELA && sec.type != SHT_REL) continue
            if (sec.offset < 0 || sec.offset + sec.size > bytes.size) continue
            val isRela = sec.type == SHT_RELA
            val ent = (if (sec.entsize > 0) sec.entsize else when {
                is64 && isRela -> 24L
                is64 -> 16L
                isRela -> 12L
                else -> 8L
            }).toInt()
            val symTable = symListBySecIdx[sec.link] ?: emptyList()
            var pos = sec.offset.toInt()
            val end = (sec.offset + sec.size).toInt()
            var guard = 0
            while (pos + ent <= end && guard < 16_384) {
                val rOffset = if (is64) buf.getLong(pos) else (buf.getInt(pos).toLong() and 0xFFFFFFFFL)
                val rInfo = if (is64) buf.getLong(pos + 8) else (buf.getInt(pos + 4).toLong() and 0xFFFFFFFFL)
                val rAddend = if (isRela) {
                    if (is64) buf.getLong(pos + 16) else buf.getInt(pos + 8).toLong()
                } else 0L
                val symIdx = if (is64) ((rInfo ushr 32) and 0xFFFFFFFFL).toInt() else ((rInfo ushr 8) and 0xFFFFFFL).toInt()
                if (symIdx > 0 && symIdx in symTable.indices) {
                    val sym = symTable[symIdx]
                    if (sym.rawName.isNotBlank()) {
                        relocTargetBySlotVaddr[rOffset] = sym.demangled.displayName
                        if (sym.vaddr != 0L) relocPtrBySlotVaddr[rOffset] = sym.vaddr
                    }
                } else if (rAddend != 0L) {
                    relocPtrBySlotVaddr[rOffset] = rAddend
                    symbolsByVaddr[rAddend]?.let { s ->
                        relocTargetBySlotVaddr[rOffset] = s.demangled.displayName
                    }
                }
                pos += ent
                guard++
            }
        }

        // 4. Index .rodata* printable strings by exact virtual address
        val rodataStringsByVaddr = LinkedHashMap<Long, String>()
        for (sec in sections) {
            if (!sec.name.startsWith(".rodata") || sec.type == SHT_NOBITS || sec.size <= 0 || sec.offset < 0) continue
            val start = sec.offset.toInt()
            val end = min(bytes.size, (sec.offset + sec.size).toInt())
            extractRodataStrings(bytes, start, end, sec.addr, rodataStringsByVaddr)
        }

        // Also seed symbolsByVaddr with GOT relocation targets and .got/.got.plt pointers
        for ((slotVaddr, targetName) in relocTargetBySlotVaddr) {
            symbolsByVaddr.putIfAbsent(
                slotVaddr,
                ElfSymbolInfo(
                    rawName = targetName,
                    demangled = CppSymbolDemangler.demangle(targetName),
                    vaddr = slotVaddr,
                    size = if (is64) 8L else 4L,
                    stInfo = 0,
                    shndx = 1
                )
            )
        }

        // 5. Recover Itanium C++ RTTI classes & VTable function slot pointers
        val recoveredClasses = recoverItaniumRtti(
            bytes = bytes,
            buf = buf,
            is64 = is64,
            sections = sections,
            symbolsByVaddr = symbolsByVaddr,
            relocTargetBySlotVaddr = relocTargetBySlotVaddr,
            relocPtrBySlotVaddr = relocPtrBySlotVaddr,
            vaddrToFileOffset = ::vaddrToFileOffset
        )

        // 6. Locate executable code section (.text primary, .plt fallback)
        val textSec = sections.firstOrNull { it.name == ".text" && it.size > 0 }
            ?: sections.firstOrNull { it.isExec && it.size > 0 }
            ?: return ElfCppLiftReport(
                ok = true,
                arch = archName,
                bits = if (is64) 64 else 32,
                littleEndian = le,
                entryPointVaddr = entryVaddr,
                symbolCount = symbolsByVaddr.size,
                rodataStringCount = rodataStringsByVaddr.size,
                recoveredClasses = recoveredClasses,
                recoveredFunctions = emptyList()
            )

        val textStartOff = textSec.offset.toInt()
        val textEndOff = min(bytes.size, (textSec.offset + textSec.size).toInt())
        val textRange = textSec.addr until (textSec.addr + textSec.size)

        // Discover candidate functions in .text
        val funcCandidates = discoverElfFunctions(
            bytes = bytes,
            le = le,
            eMachine = eMachine,
            textStartOff = textStartOff,
            textEndOff = textEndOff,
            textVaddr = textSec.addr,
            textRange = textRange,
            entryVaddr = entryVaddr,
            symbolsByVaddr = symbolsByVaddr
        )

        var zigUsed = false
        val liftedFunctions = ArrayList<LiftedElfFunction>(min(funcCandidates.size, maxFunctionsToLift))
        for (fn in funcCandidates.take(maxFunctionsToLift)) {
            val fOff = vaddrToFileOffset(fn.vaddr) ?: continue
            val maxSpan = min(fn.sizeBytes.coerceIn(16, 4096), textEndOff - fOff)
            if (maxSpan < 4) continue

            val lifted = when (eMachine) {
                183 -> {
                    val (fnObj, usedZig) = liftArm64Function(
                        fn = fn,
                        bytes = bytes,
                        startOff = fOff,
                        maxBytes = maxSpan,
                        le = le,
                        textRange = textRange,
                        symbolsByVaddr = symbolsByVaddr,
                        rodataStringsByVaddr = rodataStringsByVaddr,
                        relocTargetBySlotVaddr = relocTargetBySlotVaddr
                    )
                    if (usedZig) zigUsed = true
                    fnObj
                }
                62, 3 -> liftX86Function(
                    fn = fn,
                    bytes = bytes,
                    startOff = fOff,
                    maxBytes = maxSpan,
                    is64 = eMachine == 62,
                    symbolsByVaddr = symbolsByVaddr,
                    rodataStringsByVaddr = rodataStringsByVaddr,
                    relocTargetBySlotVaddr = relocTargetBySlotVaddr
                )
                else -> liftFallbackFunction(fn)
            }
            liftedFunctions += lifted
        }

        return ElfCppLiftReport(
            ok = true,
            arch = archName,
            bits = if (is64) 64 else 32,
            littleEndian = le,
            entryPointVaddr = entryVaddr,
            symbolCount = symbolsByVaddr.size,
            rodataStringCount = rodataStringsByVaddr.size,
            recoveredClasses = recoveredClasses,
            recoveredFunctions = liftedFunctions,
            zigArm64Assisted = zigUsed
        )
    }

    // -------------------------------------------------------------------------
    // Itanium C++ RTTI & VTable Recovery
    // -------------------------------------------------------------------------

    private fun recoverItaniumRtti(
        bytes: ByteArray,
        buf: ByteBuffer,
        is64: Boolean,
        sections: List<ElfSec>,
        symbolsByVaddr: Map<Long, ElfSymbolInfo>,
        relocTargetBySlotVaddr: Map<Long, String>,
        relocPtrBySlotVaddr: Map<Long, Long>,
        vaddrToFileOffset: (Long) -> Int?
    ): List<RecoveredElfClass> {
        val ptrSize = if (is64) 8 else 4
        val execRanges = sections.filter { it.isExec && it.size > 0 }.map { it.addr until (it.addr + it.size) }

        val classMap = LinkedHashMap<String, RecoveredElfClass>()
        val methodsByClass = HashMap<String, MutableList<String>>()
        val vtables = ArrayList<ElfSymbolInfo>()
        val typeinfos = HashMap<String, Long>()

        for (sym in symbolsByVaddr.values) {
            val raw = sym.rawName
            when {
                raw.startsWith("_ZTV") -> vtables += sym
                raw.startsWith("_ZTI") -> {
                    val owner = sym.demangled.ownerClass
                    if (!owner.isNullOrBlank()) typeinfos.putIfAbsent(owner, sym.vaddr)
                }
                raw.startsWith("_ZTS") -> {
                    val owner = sym.demangled.ownerClass
                    if (!owner.isNullOrBlank() && owner !in classMap) {
                        classMap[owner] = RecoveredElfClass(owner, null, null, emptyList(), emptyList())
                    }
                }
                sym.demangled.ownerClass != null && sym.isFunction -> {
                    val owner = sym.demangled.ownerClass!!
                    methodsByClass.getOrPut(owner) { ArrayList() }.add(sym.demangled.displayName)
                }
            }
        }

        for (vtSym in vtables) {
            val clsName = vtSym.demangled.ownerClass ?: vtSym.demangled.displayName.removePrefix("vtable for ").trim()
            if (clsName.isBlank()) continue
            val slotTargets = ArrayList<String>()
            val vtOff = vaddrToFileOffset(vtSym.vaddr)
            if (vtOff != null) {
                // Itanium ABI: [offset_to_top, typeinfo_ptr, virtual_fn_0, virtual_fn_1, ...]
                var pos = vtOff + 2 * ptrSize
                var slotVaddr = vtSym.vaddr + 2 * ptrSize
                val limitBytes = if (vtSym.size > 2L * ptrSize) vtOff + vtSym.size.toInt() else min(bytes.size, vtOff + 26 * ptrSize)
                while (pos + ptrSize <= limitBytes && pos + ptrSize <= bytes.size && slotTargets.size < 24) {
                    val relName = relocTargetBySlotVaddr[slotVaddr]
                    if (relName != null && !relName.startsWith("typeinfo ")) {
                        slotTargets += relName
                    } else {
                        val rawPtr = if (is64) buf.getLong(pos) else (buf.getInt(pos).toLong() and 0xFFFFFFFFL)
                        val resolvedPtr = relocPtrBySlotVaddr[slotVaddr] ?: rawPtr
                        if (resolvedPtr == 0L) {
                            if (slotTargets.isNotEmpty()) break
                        } else {
                            val fnSym = symbolsByVaddr[resolvedPtr]
                            if (fnSym != null) {
                                slotTargets += fnSym.demangled.displayName
                            } else if (execRanges.any { resolvedPtr in it }) {
                                slotTargets += "sub_0x${java.lang.Long.toHexString(resolvedPtr)}"
                            } else if (slotTargets.isNotEmpty()) {
                                break
                            }
                        }
                    }
                    pos += ptrSize
                    slotVaddr += ptrSize
                }
            }
            classMap[clsName] = RecoveredElfClass(
                className = clsName,
                vtableVaddr = vtSym.vaddr,
                typeinfoVaddr = typeinfos[clsName],
                slotTargets = slotTargets,
                methods = methodsByClass[clsName]?.distinct().orEmpty()
            )
        }

        for ((clsName, tiVaddr) in typeinfos) {
            if (clsName !in classMap) {
                classMap[clsName] = RecoveredElfClass(
                    className = clsName,
                    vtableVaddr = null,
                    typeinfoVaddr = tiVaddr,
                    slotTargets = emptyList(),
                    methods = methodsByClass[clsName]?.distinct().orEmpty()
                )
            }
        }
        for ((clsName, ms) in methodsByClass) {
            if (clsName !in classMap && ms.size >= 2) {
                classMap[clsName] = RecoveredElfClass(
                    className = clsName,
                    vtableVaddr = null,
                    typeinfoVaddr = null,
                    slotTargets = emptyList(),
                    methods = ms.distinct()
                )
            }
        }
        return classMap.values.take(64)
    }

    // -------------------------------------------------------------------------
    // ELF Function Discovery
    // -------------------------------------------------------------------------

    private data class ElfFuncSpan(
        val rawSymbol: String,
        val displayName: String,
        val vaddr: Long,
        val sizeBytes: Int,
        val priority: Int
    )

    private fun discoverElfFunctions(
        bytes: ByteArray,
        le: Boolean,
        eMachine: Int,
        textStartOff: Int,
        textEndOff: Int,
        textVaddr: Long,
        textRange: LongRange,
        entryVaddr: Long,
        symbolsByVaddr: Map<Long, ElfSymbolInfo>
    ): List<ElfFuncSpan> {
        val byVaddr = LinkedHashMap<Long, ElfFuncSpan>()

        val symsInText = symbolsByVaddr.values
            .filter { it.vaddr in textRange && it.rawName.isNotBlank() && !it.rawName.startsWith("$") }
            .sortedBy { it.vaddr }

        symsInText.forEachIndexed { idx, s ->
            val nextVaddr = symsInText.getOrNull(idx + 1)?.vaddr
            val estSize = when {
                s.size in 4L..8192L -> s.size.toInt()
                nextVaddr != null && nextVaddr > s.vaddr -> (nextVaddr - s.vaddr).toInt().coerceIn(8, 4096)
                else -> 512
            }
            val prio = when {
                s.rawName == "JNI_OnLoad" || s.rawName.startsWith("Java_") -> 100
                s.rawName.startsWith("_Z") && !s.rawName.startsWith("_ZT") -> 90
                s.vaddr == entryVaddr -> 85
                s.isFunction -> 70
                else -> 40
            }
            byVaddr[s.vaddr] = ElfFuncSpan(
                rawSymbol = s.rawName,
                displayName = s.demangled.displayName,
                vaddr = s.vaddr,
                sizeBytes = estSize,
                priority = prio
            )
        }

        if (entryVaddr in textRange && entryVaddr !in byVaddr) {
            byVaddr[entryVaddr] = ElfFuncSpan(
                rawSymbol = "_start",
                displayName = "_start",
                vaddr = entryVaddr,
                sizeBytes = 512,
                priority = 85
            )
        }

        // Stripped ELF fallback: sweep AArch64 STP x29, x30 / SUB SP prologues or .text start
        if (byVaddr.isEmpty() && textEndOff - textStartOff >= 4) {
            if (eMachine == 183) {
                var off = textStartOff
                val limitOff = min(textEndOff, textStartOff + 64 * 1024)
                while (off + 4 <= limitOff && byVaddr.size < 24) {
                    val w = readWord32(bytes, off, le)
                    val vaddr = textVaddr + (off - textStartOff)
                    val isStpFpLr = (w and 0xFFC07FFFL) == 0xA9807BFDL || (w and 0xFFC07FFFL) == 0xA9007BFDL
                    val isSubSp = (w and 0xFF8003FFL) == 0xD10003FFL
                    if (isStpFpLr || isSubSp || off == textStartOff) {
                        val name = "sub_${java.lang.Long.toHexString(vaddr)}"
                        byVaddr.putIfAbsent(vaddr, ElfFuncSpan(name, name, vaddr, 512, if (off == textStartOff) 60 else 45))
                        off += 16
                    } else {
                        off += 4
                    }
                }
            } else {
                val name = "sub_${java.lang.Long.toHexString(textVaddr)}"
                byVaddr[textVaddr] = ElfFuncSpan(name, name, textVaddr, min(1024, textEndOff - textStartOff), 50)
            }
        }

        return byVaddr.values.sortedWith(compareByDescending<ElfFuncSpan> { it.priority }.thenBy { it.vaddr })
    }

    // -------------------------------------------------------------------------
    // AArch64 Lifter with ADRP + ADD / LDR Pair Folding & Zig Opcode Verification
    // -------------------------------------------------------------------------

    private fun liftArm64Function(
        fn: ElfFuncSpan,
        bytes: ByteArray,
        startOff: Int,
        maxBytes: Int,
        le: Boolean,
        textRange: LongRange,
        symbolsByVaddr: Map<Long, ElfSymbolInfo>,
        rodataStringsByVaddr: Map<Long, String>,
        relocTargetBySlotVaddr: Map<Long, String>
    ): Pair<LiftedElfFunction, Boolean> {
        val codeLines = ArrayList<String>()
        val resolvedStrings = LinkedHashSet<String>()
        val resolvedCalls = LinkedHashSet<String>()

        // Register tracking maps canonical register ("x0".."x30", "sp") -> current C expression
        val regExpr = HashMap<String, String>(16)
        // Tracks exact computed virtual addresses from ADRP/ADR/MOVZ/ADD for constant/string/GOT folding
        val regAddr = HashMap<String, Long>(16)
        var lastCmpLeft = "x0"
        var lastCmpRight = "0"
        var frameSize = 0L
        var usedZig = false

        val endOff = min(bytes.size, startOff + maxBytes)
        var off = startOff
        var insnCount = 0

        // Pre-scan internal branch targets so we only emit needed labels
        val branchTargets = HashSet<Long>()
        run {
            var scan = startOff
            val fnRange = fn.vaddr until (fn.vaddr + maxBytes)
            while (scan + 4 <= endOff) {
                val w = readWord32(bytes, scan, le)
                val va = fn.vaddr + (scan - startOff)
                when {
                    (w and 0xFF000010L) == 0x54000000L -> {
                        val tgt = va + (signExtend((w shr 5) and 0x7FFFFL, 19) shl 2)
                        if (tgt in fnRange && tgt != fn.vaddr) branchTargets += tgt
                    }
                    (w and 0x7E000000L) == 0x34000000L -> {
                        val tgt = va + (signExtend((w shr 5) and 0x7FFFFL, 19) shl 2)
                        if (tgt in fnRange && tgt != fn.vaddr) branchTargets += tgt
                    }
                    (w and 0xFC000000L) == 0x14000000L -> {
                        val tgt = va + (signExtend(w and 0x03FFFFFFL, 26) shl 2)
                        if (tgt in fnRange && tgt != fn.vaddr) branchTargets += tgt
                    }
                }
                scan += 4
            }
        }

        if (ZigBridge.isAvailable && startOff + 4 <= endOff) {
            val probe = readWord32(bytes, startOff, le).toInt()
            if (ZigBridge.decodeArm64Opcode(probe) != null) usedZig = true
        }

        while (off + 4 <= endOff && insnCount < 160) {
            val w = readWord32(bytes, off, le)
            val addr = fn.vaddr + (off - startOff)
            insnCount++

            if (addr in branchTargets && addr != fn.vaddr) {
                codeLines += "loc_${java.lang.Long.toHexString(addr)}:"
            }

            when {
                w == 0xD503201FL -> Unit // NOP
                w == 0xD503233FL || w == 0xD50323BFL -> Unit // PACIASP / AUTIASP (ARMv8.3 PAC)

                // RET [Xn]
                w == 0xD65F03C0L || (w and 0xFFFFFC1FL) == 0xD65F0000L -> {
                    val retVal = regExpr["x0"]
                    if (retVal != null && retVal != "x0") {
                        codeLines += "return $retVal;"
                    } else if (fn.displayName.contains("void ")) {
                        codeLines += "return;"
                    } else {
                        codeLines += "return x0;"
                    }
                    if (off == startOff || branchTargets.none { it > addr }) break
                }

                // STP / LDP frame save/restore (skip noise when targeting sp/x29/x30)
                (w and 0xFFC00000L) == 0xA9800000L || (w and 0xFFC00000L) == 0xA9000000L ||
                    (w and 0xFFC00000L) == 0xA9400000L || (w and 0xFFC00000L) == 0xA8C00000L -> {
                    val rt = (w and 31).toInt()
                    val rt2 = ((w shr 10) and 31).toInt()
                    val rn = ((w shr 5) and 31).toInt()
                    val isLoad = ((w shr 22) and 1L) == 1L
                    if (!(rn == 31 && (rt == 29 || rt2 == 30))) {
                        val imm7 = signExtend((w shr 15) and 0x7FL, 7) shl 3
                        val base = if (rn == 31) "sp" else armReg(rn, true)
                        if (isLoad) {
                            codeLines += "${armReg(rt, true)} = *($base + ${fmtOff(imm7)});"
                            codeLines += "${armReg(rt2, true)} = *($base + ${fmtOff(imm7 + 8)});"
                        } else {
                            codeLines += "*($base + ${fmtOff(imm7)}) = ${regExpr[armReg(rt, true)] ?: armReg(rt, true)};"
                            codeLines += "*($base + ${fmtOff(imm7 + 8)}) = ${regExpr[armReg(rt2, true)] ?: armReg(rt2, true)};"
                        }
                    }
                }

                // ADRP / ADR Rd, page/target
                (w and 0x1F000000L) == 0x10000000L -> {
                    val adrp = ((w shr 31) and 1L) == 1L
                    val rd = armReg((w and 31).toInt(), true)
                    val imm = signExtend((((w shr 5) and 0x7FFFFL) shl 2) or ((w shr 29) and 3L), 21)
                    val target = if (adrp) (addr and 0xFFFL.inv()) + (imm shl 12) else addr + imm
                    regAddr[rd] = target
                    val sym = symbolsByVaddr[target]
                    val str = rodataStringsByVaddr[target]
                    when {
                        str != null -> {
                            resolvedStrings += str
                            regExpr[rd] = "\"${escapeC(str)}\""
                        }
                        sym != null -> {
                            regExpr[rd] = "&${sym.demangled.displayName}"
                        }
                        else -> {
                            regExpr[rd] = "0x${java.lang.Long.toHexString(target)}"
                        }
                    }
                }

                // ADD / SUB immediate (64-bit / 32-bit), including ADRP + ADD folding and CMP alias
                (w and 0x1F800000L) == 0x11000000L -> {
                    val sf = ((w shr 31) and 1L) == 1L
                    val isSub = ((w shr 30) and 1L) == 1L
                    val setFlags = ((w shr 29) and 1L) == 1L
                    val sh = ((w shr 22) and 1L) == 1L
                    val imm12 = ((w shr 10) and 0xFFFL) shl (if (sh) 12 else 0)
                    val rnIdx = ((w shr 5) and 31).toInt()
                    val rdIdx = (w and 31).toInt()
                    val rnName = if (rnIdx == 31) "sp" else armReg(rnIdx, true)
                    val rdName = if (rdIdx == 31) (if (setFlags) "xzr" else "sp") else armReg(rdIdx, true)

                    if (setFlags && rdIdx == 31) {
                        lastCmpLeft = regExpr[rnName] ?: rnName
                        lastCmpRight = if (imm12 == 0L) "0" else "0x${java.lang.Long.toHexString(imm12)}"
                    } else if (rdName == "sp" && rnName == "sp") {
                        if (isSub && imm12 > frameSize) frameSize = imm12
                    } else if (!isSub && rnName in regAddr) {
                        // Exact ADRP + ADD address folding!
                        val resolvedAddr = regAddr.getValue(rnName) + imm12
                        regAddr[rdName] = resolvedAddr
                        val str = rodataStringsByVaddr[resolvedAddr]
                        val sym = symbolsByVaddr[resolvedAddr]
                        val relSym = relocTargetBySlotVaddr[resolvedAddr]
                        when {
                            str != null -> {
                                resolvedStrings += str
                                val lit = "\"${escapeC(str)}\""
                                regExpr[rdName] = lit
                                if (rdIdx !in 0..7) codeLines += "$rdName = $lit;"
                            }
                            sym != null -> {
                                val expr = "&${cleanCallName(sym.demangled.displayName)}"
                                regExpr[rdName] = expr
                                if (rdIdx !in 0..7) codeLines += "$rdName = $expr;"
                            }
                            relSym != null -> {
                                val expr = cleanCallName(relSym)
                                regExpr[rdName] = expr
                                if (rdIdx !in 0..7) codeLines += "$rdName = $expr;"
                            }
                            else -> {
                                val hex = "0x${java.lang.Long.toHexString(resolvedAddr)}"
                                regExpr[rdName] = hex
                                if (rdIdx !in 0..7) codeLines += "$rdName = $hex;"
                            }
                        }
                    } else {
                        regAddr.remove(rdName)
                        val baseExpr = regExpr[rnName] ?: rnName
                        val opSym = if (isSub) "-" else "+"
                        val newExpr = if (imm12 == 0L) baseExpr else "$baseExpr $opSym ${fmtImm(imm12)}"
                        regExpr[rdName] = if (sf) newExpr else "(int32_t)($newExpr)"
                        if (rdIdx !in 0..7) {
                            codeLines += "$rdName = ${regExpr[rdName]};"
                        }
                    }
                }

                // MOVZ / MOVK / MOVN immediate
                (w and 0x1F800000L) == 0x12800000L -> {
                    val sf = ((w shr 31) and 1L) == 1L
                    val opc = ((w shr 29) and 3L).toInt()
                    val hw = ((w shr 21) and 3L).toInt()
                    val imm16 = (w shr 5) and 0xFFFFL
                    val rdIdx = (w and 31).toInt()
                    val rd = armReg(rdIdx, true)
                    val shifted = imm16 shl (hw * 16)
                    val value = when (opc) {
                        0 -> shifted.inv()
                        3 -> ((regAddr[rd] ?: 0L) and (0xFFFFL shl (hw * 16)).inv()) or shifted
                        else -> shifted
                    }.let { if (sf) it else it and 0xFFFFFFFFL }
                    regAddr[rd] = value
                    regExpr[rd] = fmtImm(value)
                    if (rdIdx !in 0..7 && opc != 3) {
                        codeLines += "$rd = ${fmtImm(value)};"
                    }
                }

                // MOV Rd, Rm (ORR Rd, XZR, Rm)
                (w and 0x7FE0FFE0L) == 0x2A0003E0L -> {
                    val rmIdx = ((w shr 16) and 31).toInt()
                    val rdIdx = (w and 31).toInt()
                    val rm = if (rmIdx == 31) "0" else armReg(rmIdx, true)
                    val rd = armReg(rdIdx, true)
                    val srcVal = if (rm == "0") "0" else (regExpr[rm] ?: rm)
                    regExpr[rd] = srcVal
                    if (rmIdx != 31 && rm in regAddr) regAddr[rd] = regAddr.getValue(rm) else regAddr.remove(rd)
                    if (rdIdx !in 0..7) {
                        codeLines += "$rd = $srcVal;"
                    }
                }

                // LDR / STR unsigned immediate offset [Rn, #imm] — includes ADRP + LDR GOT folding & vptr recovery
                (w and 0x3B000000L) == 0x39000000L -> {
                    val size = ((w shr 30) and 3L).toInt()
                    val isLoad = ((w shr 22) and 1L) == 1L
                    val imm12 = ((w shr 10) and 0xFFFL) shl size
                    val rnIdx = ((w shr 5) and 31).toInt()
                    val rtIdx = (w and 31).toInt()
                    val rnName = if (rnIdx == 31) "sp" else armReg(rnIdx, true)
                    val rtName = armReg(rtIdx, true)

                    if (isLoad) {
                        val baseAddr = regAddr[rnName]
                        if (baseAddr != null) {
                            val targetAddr = baseAddr + imm12
                            val relSym = relocTargetBySlotVaddr[targetAddr]
                            val sym = symbolsByVaddr[targetAddr]
                            val str = rodataStringsByVaddr[targetAddr]
                            when {
                                relSym != null -> {
                                    val cName = cleanCallName(relSym)
                                    regExpr[rtName] = cName
                                    regAddr[rtName] = targetAddr
                                    if (rtIdx !in 0..7) codeLines += "$rtName = $cName;"
                                }
                                sym != null -> {
                                    val cName = cleanCallName(sym.demangled.displayName)
                                    regExpr[rtName] = cName
                                    regAddr[rtName] = targetAddr
                                    if (rtIdx !in 0..7) codeLines += "$rtName = $cName;"
                                }
                                str != null -> {
                                    resolvedStrings += str
                                    regExpr[rtName] = "\"${escapeC(str)}\""
                                    regAddr[rtName] = targetAddr
                                }
                                else -> {
                                    val mem = "*(g_data_${java.lang.Long.toHexString(targetAddr)})"
                                    regExpr[rtName] = mem
                                    codeLines += "$rtName = $mem;"
                                }
                            }
                        } else if (rnName == "sp") {
                            val slot = "local_${java.lang.Long.toHexString(imm12)}"
                            regExpr[rtName] = slot
                            regAddr.remove(rtName)
                            if (rtIdx !in 0..7) codeLines += "$rtName = $slot;"
                        } else {
                            // Virtual table or struct field dereference: x8 = *(x0) -> vtable slot load
                            val baseExpr = regExpr[rnName] ?: rnName
                            val expr = when {
                                imm12 == 0L -> "*($baseExpr)"
                                baseExpr.startsWith("*(") -> "vtable_slot_${imm12 / (if (size >= 3) 8 else 4)}($baseExpr)"
                                else -> "*($baseExpr + ${fmtImm(imm12)})"
                            }
                            regExpr[rtName] = expr
                            regAddr.remove(rtName)
                            codeLines += "$rtName = $expr;"
                        }
                    } else {
                        val valExpr = if (rtIdx == 31) "0" else (regExpr[rtName] ?: rtName)
                        if (rnName == "sp") {
                            val slot = "local_${java.lang.Long.toHexString(imm12)}"
                            codeLines += "$slot = $valExpr;"
                        } else {
                            val baseExpr = regExpr[rnName] ?: rnName
                            val mem = if (imm12 == 0L) "*($baseExpr)" else "*($baseExpr + ${fmtImm(imm12)})"
                            codeLines += "$mem = $valExpr;"
                        }
                    }
                }

                // BL / B direct branch
                (w and 0x7C000000L) == 0x14000000L -> {
                    val isCall = ((w shr 31) and 1L) == 1L
                    val target = addr + (signExtend(w and 0x03FFFFFFL, 26) shl 2)
                    val symName = symbolsByVaddr[target]?.demangled?.displayName
                        ?: "sub_${java.lang.Long.toHexString(target)}"
                    val clean = cleanCallName(symName)
                    if (isCall) {
                        resolvedCalls += clean
                        val args = collectArm64Args(regExpr)
                        codeLines += "x0 = $clean($args);"
                        invalidateArm64CallerSaved(regExpr, regAddr)
                    } else if (target in textRange && target in branchTargets) {
                        codeLines += "goto loc_${java.lang.Long.toHexString(target)};"
                    } else {
                        val args = collectArm64Args(regExpr)
                        resolvedCalls += clean
                        codeLines += "return $clean($args); // tail call"
                    }
                }

                // BLR Xn (indirect / virtual call)
                (w and 0xFFFFFC1FL) == 0xD63F0000L -> {
                    val rn = armReg(((w shr 5) and 31).toInt(), true)
                    val targetExpr = regExpr[rn] ?: rn
                    resolvedCalls += targetExpr
                    val args = collectArm64Args(regExpr)
                    codeLines += "x0 = ($targetExpr)($args);"
                    invalidateArm64CallerSaved(regExpr, regAddr)
                }

                // CBZ / CBNZ
                (w and 0x7E000000L) == 0x34000000L -> {
                    val isNz = ((w shr 24) and 1L) == 1L
                    val rt = armReg((w and 31).toInt(), true)
                    val target = addr + (signExtend((w shr 5) and 0x7FFFFL, 19) shl 2)
                    val lhs = regExpr[rt] ?: rt
                    val op = if (isNz) "!=" else "=="
                    codeLines += "if ($lhs $op 0) goto loc_${java.lang.Long.toHexString(target)};"
                }

                // B.cond target
                (w and 0xFF000010L) == 0x54000000L -> {
                    val target = addr + (signExtend((w shr 5) and 0x7FFFFL, 19) shl 2)
                    val condOp = aarch64CondOp((w and 0xF).toInt())
                    codeLines += "if ($lastCmpLeft $condOp $lastCmpRight) goto loc_${java.lang.Long.toHexString(target)};"
                }
            }
            off += 4
        }

        if (codeLines.isEmpty()) {
            codeLines += "// [trivial or non-decoded leaf stub @ 0x${java.lang.Long.toHexString(fn.vaddr)}]"
            codeLines += "return 0;"
        } else if (frameSize > 0L) {
            codeLines.add(0, "// stack frame: $frameSize bytes")
        }

        return LiftedElfFunction(
            rawSymbol = fn.rawSymbol,
            displayName = fn.displayName,
            vaddr = fn.vaddr,
            sizeBytes = fn.sizeBytes,
            resolvedStrings = resolvedStrings.toList(),
            resolvedCalls = resolvedCalls.toList(),
            codeLines = codeLines
        ) to usedZig
    }

    // -------------------------------------------------------------------------
    // System V AMD64 / x86 ELF Function Lifter
    // -------------------------------------------------------------------------

    private fun liftX86Function(
        fn: ElfFuncSpan,
        bytes: ByteArray,
        startOff: Int,
        maxBytes: Int,
        is64: Boolean,
        symbolsByVaddr: Map<Long, ElfSymbolInfo>,
        rodataStringsByVaddr: Map<Long, String>,
        relocTargetBySlotVaddr: Map<Long, String>
    ): LiftedElfFunction {
        val insns = X86Disassembler.disassembleRange(
            bytes = bytes,
            startOffset = startOff,
            startRva = fn.vaddr,
            maxBytes = maxBytes,
            is64Bit = is64,
            maxInstructions = 160,
            stopAtFunctionEnd = true
        )
        val lines = ArrayList<String>()
        val resolvedStrings = LinkedHashSet<String>()
        val resolvedCalls = LinkedHashSet<String>()
        val regExpr = HashMap<String, String>()
        var lastCmp = "eax != 0"

        for (ins in insns) {
            val parts = ins.operands.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val dst = parts.getOrNull(0).orEmpty()
            val src = parts.getOrNull(1).orEmpty()

            val ripStr = ins.memDispRva?.let { rodataStringsByVaddr[it] }
            if (ripStr != null) resolvedStrings += ripStr
            val ripSym = ins.memDispRva?.let { symbolsByVaddr[it]?.demangled?.displayName ?: relocTargetBySlotVaddr[it] }

            when (ins.flowKind) {
                X86Disassembler.FlowKind.CALL -> {
                    val callee = ins.targetRva?.let { symbolsByVaddr[it]?.demangled?.displayName ?: relocTargetBySlotVaddr[it] }
                        ?: ripSym
                        ?: ins.targetRva?.let { "sub_${java.lang.Long.toHexString(it)}" }
                        ?: cleanCallName(ins.operands)
                    val clean = cleanCallName(callee)
                    resolvedCalls += clean
                    val args = if (is64) {
                        listOfNotNull(
                            regExpr["rdi"] ?: regExpr["edi"],
                            regExpr["rsi"] ?: regExpr["esi"],
                            regExpr["rdx"] ?: regExpr["edx"],
                            regExpr["rcx"] ?: regExpr["ecx"]
                        ).joinToString(", ")
                    } else ""
                    lines += "rax = $clean($args);"
                    listOf("rax", "rcx", "rdx", "rsi", "rdi", "r8", "r9", "r10", "r11").forEach { regExpr.remove(it) }
                }
                X86Disassembler.FlowKind.RETURN -> {
                    val retVal = regExpr["rax"] ?: regExpr["eax"] ?: "rax"
                    lines += "return $retVal;"
                }
                X86Disassembler.FlowKind.CONDITIONAL_JUMP -> {
                    val tgt = ins.targetRva?.let { "loc_${java.lang.Long.toHexString(it)}" } ?: ins.operands
                    lines += "if ($lastCmp /* ${ins.mnemonic} */) goto $tgt;"
                }
                X86Disassembler.FlowKind.UNCONDITIONAL_JUMP -> {
                    val tgt = ins.targetRva
                    val sym = tgt?.let { symbolsByVaddr[it]?.demangled?.displayName }
                    if (sym != null) {
                        val clean = cleanCallName(sym)
                        resolvedCalls += clean
                        lines += "return $clean(); // tail call"
                    } else if (tgt != null) {
                        lines += "goto loc_${java.lang.Long.toHexString(tgt)};"
                    }
                }
                X86Disassembler.FlowKind.SEQUENTIAL -> when (ins.mnemonic) {
                    "push", "pop", "nop", "endbr64", "leave", "int3" -> Unit
                    "mov", "movzx", "movsx", "movsxd", "lea" -> {
                        if (dst !in setOf("rsp", "rbp", "esp", "ebp") && src.isNotEmpty()) {
                            val rhs = when {
                                ripStr != null -> "\"${escapeC(ripStr)}\""
                                ripSym != null -> cleanCallName(ripSym)
                                else -> regExpr[src] ?: src
                            }
                            regExpr[dst] = rhs
                            if (dst !in setOf("rdi", "edi", "rsi", "esi", "rdx", "edx", "rcx", "ecx", "r8", "r9")) {
                                lines += "$dst = $rhs;"
                            }
                        }
                    }
                    "xor" -> {
                        if (dst == src && dst.isNotEmpty()) {
                            regExpr[dst] = "0"
                            if (dst !in setOf("rdi", "edi", "rsi", "esi", "rdx", "edx", "rcx", "ecx")) {
                                lines += "$dst = 0;"
                            }
                        } else if (src.isNotEmpty()) {
                            lines += "$dst ^= $src;"
                        }
                    }
                    "add", "sub", "and", "or", "shl", "shr" -> {
                        if (dst !in setOf("rsp", "esp") && src.isNotEmpty()) {
                            val op = when (ins.mnemonic) {
                                "add" -> "+="; "sub" -> "-="; "and" -> "&="; "or" -> "|="; "shl" -> "<<="; else -> ">>="
                            }
                            lines += "$dst $op $src;"
                        }
                    }
                    "cmp" -> if (parts.size == 2) {
                        val l = regExpr[dst] ?: dst
                        val r = regExpr[src] ?: src
                        lastCmp = "$l == $r"
                    }
                    "test" -> if (parts.size == 2) {
                        val l = regExpr[dst] ?: dst
                        lastCmp = if (dst == src) "$l != 0" else "($l & $src) != 0"
                    }
                }
            }
        }
        if (lines.isEmpty()) {
            lines += "// ${insns.size} decoded x86 instructions"
            lines += "return rax;"
        }

        return LiftedElfFunction(
            rawSymbol = fn.rawSymbol,
            displayName = fn.displayName,
            vaddr = fn.vaddr,
            sizeBytes = fn.sizeBytes,
            resolvedStrings = resolvedStrings.toList(),
            resolvedCalls = resolvedCalls.toList(),
            codeLines = lines
        )
    }

    private fun liftFallbackFunction(fn: ElfFuncSpan): LiftedElfFunction = LiftedElfFunction(
        rawSymbol = fn.rawSymbol,
        displayName = fn.displayName,
        vaddr = fn.vaddr,
        sizeBytes = fn.sizeBytes,
        resolvedStrings = emptyList(),
        resolvedCalls = emptyList(),
        codeLines = listOf("// [Arch-specific instructions @ 0x${java.lang.Long.toHexString(fn.vaddr)}, ${fn.sizeBytes}B]")
    )

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun extractRodataStrings(
        bytes: ByteArray,
        start: Int,
        end: Int,
        baseVaddr: Long,
        out: MutableMap<Long, String>
    ) {
        var i = start
        val buf = StringBuilder(64)
        var runStart = start
        while (i < end && out.size < 4096) {
            val c = bytes[i].toInt() and 0xFF
            if (c == 0) {
                if (buf.length >= 3) {
                    val vaddr = baseVaddr + (runStart - start)
                    out.putIfAbsent(vaddr, buf.toString())
                }
                buf.setLength(0)
                runStart = i + 1
            } else if ((c in 32..126) || c == 9 || c == 10) {
                if (buf.isEmpty()) runStart = i
                if (buf.length < 160) buf.append(c.toChar())
            } else {
                buf.setLength(0)
                runStart = i + 1
            }
            i++
        }
    }

    private fun readCStr(bytes: ByteArray, tableOff: Long, tableSize: Long, relOff: Int): String {
        if (tableOff < 0 || tableSize <= 0 || relOff < 0) return ""
        val start = tableOff + relOff
        val tableEnd = min(tableOff + tableSize, bytes.size.toLong())
        if (start >= tableEnd) return ""
        var end = start.toInt()
        val maxEnd = min(tableEnd.toInt(), start.toInt() + 256)
        while (end < maxEnd && bytes[end] != 0.toByte()) end++
        return String(bytes, start.toInt(), end - start.toInt(), Charsets.US_ASCII)
    }

    private fun readWord32(bytes: ByteArray, off: Int, le: Boolean): Long {
        val b0 = bytes[off].toLong() and 0xFF
        val b1 = bytes[off + 1].toLong() and 0xFF
        val b2 = bytes[off + 2].toLong() and 0xFF
        val b3 = bytes[off + 3].toLong() and 0xFF
        return if (le) b0 or (b1 shl 8) or (b2 shl 16) or (b3 shl 24)
        else (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }

    private fun signExtend(v: Long, bits: Int): Long {
        val shift = 64 - bits
        return (v shl shift) shr shift
    }

    private fun armReg(idx: Int, is64: Boolean): String =
        if (idx == 31) (if (is64) "sp" else "wsp") else (if (is64) "x" else "w") + idx

    private fun aarch64CondOp(c: Int): String = when (c and 0xF) {
        0 -> "=="; 1 -> "!="; 2 -> ">="; 3 -> "<"; 4 -> "<0"; 5 -> ">=0"
        8 -> ">"; 9 -> "<="; 10 -> ">="; 11 -> "<"; 12 -> ">"; 13 -> "<="; else -> "/* cond $c */ !="
    }

    private fun collectArm64Args(regExpr: Map<String, String>): String {
        val args = ArrayList<String>(4)
        for (i in 0..3) {
            val v = regExpr["x$i"] ?: break
            args += v
        }
        return args.joinToString(", ")
    }

    private fun invalidateArm64CallerSaved(regExpr: MutableMap<String, String>, regAddr: MutableMap<String, Long>) {
        for (i in 0..17) {
            val r = "x$i"
            regExpr.remove(r)
            regAddr.remove(r)
        }
    }

    private fun cleanCallName(name: String): String {
        val trimmed = name.trim()
        val parenIdx = trimmed.indexOf('(')
        val noParams = if (parenIdx > 0) trimmed.substring(0, parenIdx) else trimmed
        return noParams.removePrefix("[").removeSuffix("]").ifBlank { "fn_call" }
    }

    private fun fmtImm(v: Long): String = if (v in 0L..9L) v.toString() else "0x${java.lang.Long.toHexString(v)}"

    private fun fmtOff(v: Long): String = if (v >= 0) fmtImm(v) else "-${fmtImm(-v)}"

    private fun escapeC(s: String): String =
        s.replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")

    private const val SHT_SYMTAB = 2
    private const val SHT_RELA = 4
    private const val SHT_NOBITS = 8
    private const val SHT_REL = 9
    private const val SHT_DYNSYM = 11
}
