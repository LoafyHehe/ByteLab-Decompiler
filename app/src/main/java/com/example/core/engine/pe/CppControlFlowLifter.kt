package com.example.core.engine.pe

/**
 * Control-Flow Graph (CFG) & pseudocode lifter for x86/x64 Windows PE binaries.
 * Combines PDB symbols, `.gopclntab`, RTTI, `.pdata`, Exports, IAT calls, and RVA strings
 * to lift machine code into structured basic blocks and C/C++, Go, or Rust pseudocode.
 */
object CppControlFlowLifter {

    enum class TargetLanguage(val label: String) {
        CPP("C / C++"),
        GO("Go"),
        RUST("Rust")
    }

    data class DiscoveredFunction(
        val name: String,
        val rawSymbol: String,
        val rva: Long,
        val sizeBytes: Int,
        val sourceHint: String? = null,
        val hasDebugSymbol: Boolean = false
    )

    fun discoverFunctions(
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        pdb: PdbReader.PdbInfo?,
        go: GoAndRustPeAnalyzer.GoAnalysis?,
        limit: Int = 240
    ): List<DiscoveredFunction> {
        val byRva = LinkedHashMap<Long, DiscoveredFunction>()

        // 1. Go pclntab functions
        go?.functions?.forEach { gf ->
            if (gf.entryRva > 0L && byRva.size < limit) {
                byRva[gf.entryRva] = DiscoveredFunction(
                    name = gf.fullName,
                    rawSymbol = gf.fullName,
                    rva = gf.entryRva,
                    sizeBytes = 256,
                    sourceHint = gf.packageName,
                    hasDebugSymbol = true
                )
            }
        }

        // 2. PDB symbols
        pdb?.symbols?.forEach { sym ->
            val rva = sym.rva ?: return@forEach
            if (rva > 0L && byRva.size < limit) {
                val dem = CppSymbolDemangler.demangle(sym.name)
                byRva.putIfAbsent(
                    rva,
                    DiscoveredFunction(
                        name = dem.displayName,
                        rawSymbol = sym.name,
                        rva = rva,
                        sizeBytes = sym.length.coerceIn(64, 2048),
                        sourceHint = dem.ownerClass,
                        hasDebugSymbol = true
                    )
                )
            }
        }

        // 3. PE Exports
        pe.exports.forEach { exp ->
            if (exp.rva > 0L && byRva.size < limit) {
                val dem = CppSymbolDemangler.demangle(exp.name)
                byRva.putIfAbsent(
                    exp.rva,
                    DiscoveredFunction(
                        name = dem.displayName,
                        rawSymbol = exp.name,
                        rva = exp.rva,
                        sizeBytes = 256,
                        sourceHint = dem.ownerClass,
                        hasDebugSymbol = true
                    )
                )
            }
        }

        // 4. Entry Point
        if (pe.entryPointRva > 0L) {
            byRva.putIfAbsent(
                pe.entryPointRva,
                DiscoveredFunction(
                    name = if (pe.isDll) "DllMain_entry" else "mainCRTStartup",
                    rawSymbol = "entry_0x${pe.entryPointRva.toString(16)}",
                    rva = pe.entryPointRva,
                    sizeBytes = 256,
                    hasDebugSymbol = false
                )
            )
        }

        // 5. .pdata RUNTIME_FUNCTION boundaries (exact x64 unwind table functions)
        pe.runtimeFunctions.forEach { rf ->
            if (byRva.size < limit) {
                val span = (rf.endRva - rf.beginRva).toInt().coerceIn(16, 2048)
                val existing = byRva[rf.beginRva]
                if (existing != null) {
                    byRva[rf.beginRva] = existing.copy(sizeBytes = span)
                } else {
                    byRva[rf.beginRva] = DiscoveredFunction(
                        name = "sub_%X".format(rf.beginRva),
                        rawSymbol = "sub_%X".format(rf.beginRva),
                        rva = rf.beginRva,
                        sizeBytes = span,
                        hasDebugSymbol = false
                    )
                }
            }
        }

        // 6. Prologue sweep in executable sections (for x86 or stripped sections without .pdata)
        if (byRva.size < 32) {
            scanPrologues(bytes, pe, byRva, limit = minOf(limit, 80))
        }

        return byRva.values.sortedBy { it.rva }
    }

    private fun scanPrologues(
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        byRva: MutableMap<Long, DiscoveredFunction>,
        limit: Int
    ) {
        for (sec in pe.sections) {
            if (!sec.isExecutable || sec.rawSize <= 8 || sec.rawOffset < 0) continue
            val start = sec.rawOffset
            val end = minOf(bytes.size - 6, start + sec.rawSize, start + 512 * 1024)
            var i = start
            while (i < end && byRva.size < limit) {
                val b0 = bytes[i].toInt() and 0xFF
                val b1 = bytes[i + 1].toInt() and 0xFF
                val b2 = bytes[i + 2].toInt() and 0xFF
                val b3 = bytes[i + 3].toInt() and 0xFF
                val isWin64Prologue = pe.is64Bit && (
                    (b0 == 0x48 && b1 == 0x89 && b2 == 0x5C && b3 == 0x24) || // mov [rsp+..], rbx
                        (b0 == 0x48 && b1 == 0x83 && b2 == 0xEC) || // sub rsp, imm8
                        (b0 == 0x48 && b1 == 0x81 && b2 == 0xEC) || // sub rsp, imm32
                        (b0 == 0x55 && b1 == 0x48 && b2 == 0x8B && b3 == 0xEC) // push rbp; mov rbp, rsp
                    )
                val isX86Prologue = !pe.is64Bit && b0 == 0x55 && b1 == 0x8B && b2 == 0xEC
                if (isWin64Prologue || isX86Prologue) {
                    val rva = sec.virtualAddress + (i - sec.rawOffset)
                    byRva.putIfAbsent(
                        rva,
                        DiscoveredFunction(
                            name = "sub_%X".format(rva),
                            rawSymbol = "sub_%X".format(rva),
                            rva = rva,
                            sizeBytes = 192,
                            hasDebugSymbol = false
                        )
                    )
                    i += 16
                } else {
                    i++
                }
            }
        }
    }

    fun buildSymbolLookup(
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        functions: List<DiscoveredFunction>
    ): Map<Long, String> {
        val map = HashMap<Long, String>(pe.imports.size + functions.size + 16)
        pe.imports.forEach { imp ->
            map[imp.iatSlotRva] = "${imp.dllName}!${imp.functionName}"
        }
        functions.forEach { fn ->
            map[fn.rva] = fn.name
        }
        return map
    }

    fun renderHeaderFile(
        binaryName: String,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        pdb: PdbReader.PdbInfo?,
        rttiClasses: List<CppSymbolDemangler.RttiClassInfo>,
        functions: List<DiscoveredFunction>
    ): String = buildString {
        appendLine("// ByteLab Recovered C/C++ Header Representation")
        appendLine("// Binary   : $binaryName (${pe.machineLabel})")
        appendLine("// PDB      : ${pdb?.let { "${it.guid} (${it.types.size} TPI types, ${it.symbols.size} symbols)" } ?: pe.debugPdb?.pdbPath ?: "Not available"}")
        appendLine("#pragma once")
        appendLine("#include <cstdint>")
        appendLine("#include <cstddef>")
        appendLine()

        if (pdb != null && pdb.types.isNotEmpty()) {
            appendLine("// --- TPI Types Recovered from Companion PDB ---")
            pdb.types.take(80).forEach { t ->
                appendLine("${t.kind} ${t.name} { /* ${t.fieldCount} fields in PDB TPI */ };")
            }
            appendLine()
        }

        if (rttiClasses.isNotEmpty()) {
            appendLine("// --- Polymorphic Classes Recovered from RTTI / VTables ---")
            rttiClasses.take(60).forEach { cls ->
                val vt = cls.vtableRva?.let { " // vtable @ RVA 0x${it.toString(16)}" } ?: ""
                appendLine("class ${cls.className} { public: virtual ~${cls.className.substringAfterLast("::")}(); };$vt")
            }
            appendLine()
        }

        appendLine("// --- Recovered Function Prototypes (${functions.size} total) ---")
        functions.take(80).forEach { fn ->
            val sig = if (fn.name.contains('(')) fn.name else "int64_t ${fn.name}(void)"
            appendLine("$sig; // RVA 0x${fn.rva.toString(16)}")
        }
    }

    fun liftBinaryToSource(
        binaryName: String,
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        pdb: PdbReader.PdbInfo?,
        rttiClasses: List<CppSymbolDemangler.RttiClassInfo>,
        go: GoAndRustPeAnalyzer.GoAnalysis?,
        rust: GoAndRustPeAnalyzer.RustAnalysis?,
        targetLanguage: TargetLanguage,
        maxFunctionsToLift: Int = 20,
        deobfuscate: Boolean = true
    ): String {
        val functions = discoverFunctions(bytes, pe, pdb, go)
        val symLookup = buildSymbolLookup(pe, functions)
        val deobfReport = if (deobfuscate) {
            CppDeobfuscator.deobfuscateBinary(
                bytes = bytes,
                pe = pe,
                functions = functions,
                symLookup = symLookup,
                targetLanguage = targetLanguage,
                maxFunctionsToLift = maxFunctionsToLift
            )
        } else null

        return buildString {
            when (targetLanguage) {
                TargetLanguage.GO -> {
                    appendLine("// ByteLab Go PE Reconstructor (${go?.goVersion ?: "Go"})")
                    appendLine("// Binary   : $binaryName • ${pe.machineLabel}")
                    go?.buildModule?.let { appendLine("// Module   : $it") }
                    appendLine("// PCLnTab  : ${go?.functions?.size ?: 0} functions, ${go?.sourceFiles?.size ?: 0} .go files recovered")
                    appendLine()
                    val pkg = functions.firstOrNull { !it.sourceHint.isNullOrBlank() }?.sourceHint ?: "main"
                    appendLine("package ${pkg.substringAfterLast('/')}")
                    appendLine()
                    val importedDlls = pe.imports.map { it.dllName }.distinct().take(6)
                    if (importedDlls.isNotEmpty()) {
                        appendLine("// Host PE DLL imports: ${importedDlls.joinToString(", ")}")
                        appendLine()
                    }
                }
                TargetLanguage.RUST -> {
                    appendLine("// ByteLab Rust PE Reconstructor")
                    appendLine("// Binary   : $binaryName • ${pe.machineLabel}")
                    if (!rust?.crates.isNullOrEmpty()) {
                        appendLine("// Crates   : ${rust!!.crates.take(10).joinToString(", ")}")
                    }
                    if (!rust?.sourceFiles.isNullOrEmpty()) {
                        appendLine("// Sources  : ${rust!!.sourceFiles.take(5).joinToString(", ")}")
                    }
                    appendLine()
                }
                TargetLanguage.CPP -> {
                    val pdbBanner = if (pdb != null) {
                        "Companion PDB attached (${pdb.symbols.size} symbols, ${pdb.types.size} types)"
                    } else {
                        "Stripped / no PDB (${pe.exports.size} exports, ${pe.runtimeFunctions.size} .pdata functions, ${rttiClasses.size} RTTI classes)"
                    }
                    val modeLabel = if (deobfuscate) "CFG-Lifted & Deobfuscated Pseudocode" else "Raw Un-Simplified CFG Pseudocode"
                    appendLine("// ByteLab C / C++ PE $modeLabel")
                    appendLine("// Binary     : $binaryName • ${pe.machineLabel} (ImageBase 0x${pe.imageBase.toString(16)})")
                    appendLine("// Provenance : $pdbBanner")
                    pe.debugPdb?.let {
                        appendLine("// CodeView   : ${it.signatureType} ${it.guid} -> ${it.pdbPath}")
                    }
                    appendLine()
                    appendLine("#include <stdint.h>")
                    appendLine("#include <stdbool.h>")
                    appendLine()
                }
            }

            if (deobfReport != null) {
                val prof = deobfReport.profile
                val hints = deobfReport.protectionHints
                val hasFindings = prof.techniques.isNotEmpty() ||
                    hints?.suspectedProtectors?.isNotEmpty() == true ||
                    hints?.hasHighEntropySections == true

                if (hasFindings || targetLanguage == TargetLanguage.CPP) {
                    appendLine("/* === ByteLab Deobfuscation & Protection Report ===")
                    appendLine(" * Suspected Obfuscators : ${if (prof.suspectedObfuscators.isEmpty()) "None detected (standard compiler codegen)" else prof.suspectedObfuscators.joinToString("; ")}")
                    appendLine(" * Techniques Observed   : ${if (prof.techniques.isEmpty()) "None" else prof.techniques.joinToString { it.label }}")
                    appendLine(" * Static Passes Applied : CFF hubs removed=${prof.dispatcherBlockCount}, BCF bogus blocks pruned=${prof.prunedBogusBlocks}, MBA expressions simplified=${prof.simplifiedMbaCount}")
                    if (prof.recoveredStrings.isNotEmpty()) {
                        appendLine(" * Decrypted Stack/XMM   : ${prof.recoveredStrings.take(12).joinToString(" | ") { "\"$it\"" }}")
                    }
                    if (prof.resolvedApiHashes.isNotEmpty()) {
                        appendLine(" * Resolved API Hashes   : ${prof.resolvedApiHashes.entries.take(12).joinToString { "0x${it.key.toString(16)}->${it.value}" }}")
                    }
                    if (hints != null && (hints.suspectedProtectors.isNotEmpty() || hints.hasHighEntropySections || hints.hasRwxSections || hints.hasSparseIat)) {
                        appendLine(" * Protection Telemetry  : maxEntropy=${"%.2f".format(hints.maxCodeEntropy)} bits/byte, RWX=${hints.hasRwxSections}, sparseIAT=${hints.hasSparseIat}, TLS=${hints.tlsCallbackCount}, antiDebugImports=${hints.antiDebugImports.take(6).joinToString().ifEmpty { "none" }}")
                    }
                    if (hints != null && (hints.hasHighEntropySections || hints.suspectedProtectors.any {
                            it.contains("VMProtect", ignoreCase = true) ||
                                it.contains("Themida", ignoreCase = true) ||
                                it.contains("UPX", ignoreCase = true) ||
                                it.contains("Packed", ignoreCase = true)
                        })
                    ) {
                        appendLine(" * NOTE (Packed / VM)    : High-entropy packed or custom-virtualized code detected (e.g. VMProtect/Themida/UPX).")
                        appendLine(" *                         Static CFG/MBA passes clean visible stubs/wrappers, while stripped VM bytecode")
                        appendLine(" *                         handlers cannot be faithfully devirtualized without a memory dump / runtime trace.")
                    }
                    appendLine(" */")
                    appendLine()
                }

                for (df in deobfReport.functions) {
                    df.renderedLines.forEach { appendLine(it) }
                    appendLine()
                }
                if (functions.size > deobfReport.functions.size) {
                    appendLine("// ... ${functions.size - deobfReport.functions.size} additional functions indexed in symbol directory.")
                }
            } else {
                // Raw un-simplified CFG pass
                val prioritized = functions.sortedWith(
                    compareByDescending<DiscoveredFunction> {
                        when {
                            it.name.startsWith("main.main") -> 100
                            it.hasDebugSymbol && !it.name.startsWith("_") && !it.name.startsWith("runtime.") -> 90
                            it.rva == pe.entryPointRva -> 80
                            it.hasDebugSymbol -> 70
                            else -> 10
                        }
                    }.thenBy { it.rva }
                ).take(maxFunctionsToLift)

                for (fn in prioritized) {
                    val off = pe.rvaToOffset(fn.rva) ?: continue
                    val insns = X86Disassembler.disassembleRange(
                        bytes = bytes,
                        startOffset = off,
                        startRva = fn.rva,
                        maxBytes = fn.sizeBytes.coerceIn(64, 1536),
                        is64Bit = pe.is64Bit,
                        maxInstructions = 140
                    )
                    append(liftSingleFunction(fn, insns, pe, symLookup, targetLanguage))
                    appendLine()
                }

                if (functions.size > prioritized.size) {
                    appendLine("// ... ${functions.size - prioritized.size} additional functions indexed in symbol directory.")
                }
            }
        }
    }

    fun renderDisassembly(
        binaryName: String,
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        pdb: PdbReader.PdbInfo?,
        go: GoAndRustPeAnalyzer.GoAnalysis?
    ): String {
        val functions = discoverFunctions(bytes, pe, pdb, go)
        val symLookup = buildSymbolLookup(pe, functions)
        return buildString {
            appendLine("; ByteLab x86/x64 PE Disassembly")
            appendLine("; File    : $binaryName (${pe.machineLabel}, ImageBase 0x${pe.imageBase.toString(16)})")
            appendLine("; Sections: ${pe.sections.joinToString { "${it.name}@0x${it.virtualAddress.toString(16)}" }}")
            appendLine("; Imports : ${pe.imports.size} IAT thunks • Exports: ${pe.exports.size}")
            appendLine()
            functions.take(12).forEach { fn ->
                val off = pe.rvaToOffset(fn.rva) ?: return@forEach
                appendLine("; ------------------------------------------------------------")
                appendLine("; ${fn.name}  (RVA 0x${fn.rva.toString(16)}, size ~${fn.sizeBytes}B)")
                val insns = X86Disassembler.disassembleRange(
                    bytes = bytes,
                    startOffset = off,
                    startRva = fn.rva,
                    maxBytes = fn.sizeBytes.coerceIn(48, 512),
                    is64Bit = pe.is64Bit,
                    maxInstructions = 70
                )
                insns.forEach { ins ->
                    appendLine(
                        ins.formatLine(
                            symbolLookup = { symLookup[it] },
                            stringLookup = { pe.stringsByRva[it] }
                        )
                    )
                }
                appendLine()
            }
        }
    }

    private fun liftSingleFunction(
        fn: DiscoveredFunction,
        insns: List<X86Disassembler.DecodedInstruction>,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        symLookup: Map<Long, String>,
        lang: TargetLanguage
    ): String {
        if (insns.isEmpty()) return "// [empty body @ 0x${fn.rva.toString(16)}]\n"

        // Discover Basic Block leaders and back-edges for loop / if-else hints
        val leaders = sortedSetOf(fn.rva)
        val backEdgeTargets = HashSet<Long>()
        val branchTargets = HashSet<Long>()
        for (i in insns.indices) {
            val ins = insns[i]
            if (ins.flowKind == X86Disassembler.FlowKind.CONDITIONAL_JUMP ||
                ins.flowKind == X86Disassembler.FlowKind.UNCONDITIONAL_JUMP
            ) {
                ins.targetRva?.let { tgt ->
                    leaders += tgt
                    branchTargets += tgt
                    if (tgt <= ins.rva && tgt >= fn.rva) backEdgeTargets += tgt
                }
                if (i + 1 < insns.size) leaders += insns[i + 1].rva
            } else if (ins.flowKind == X86Disassembler.FlowKind.RETURN && i + 1 < insns.size) {
                leaders += insns[i + 1].rva
            }
        }

        val argState = LinkedHashMap<String, String>()
        var lastCmp = "cond"
        var blockIndent = "    "
        val bodyLines = ArrayList<String>()

        var activeLoopEnd: Long? = null
        for (ins in insns) {
            if (ins.rva in backEdgeTargets && activeLoopEnd == null) {
                bodyLines += "    while ($lastCmp) { // loop @ 0x${ins.rva.toString(16)}"
                blockIndent = "        "
                activeLoopEnd = ins.rva
            } else if (ins.rva in branchTargets && ins.rva != fn.rva) {
                bodyLines += "loc_${ins.rva.toString(16)}:"
            }

            when (ins.flowKind) {
                X86Disassembler.FlowKind.CALL -> {
                    val targetName = ins.targetRva?.let { symLookup[it] }
                        ?: ins.targetRva?.let { "sub_${it.toString(16)}" }
                        ?: ins.operands
                    val callArgs = listOfNotNull(
                        argState["rcx"] ?: argState["ecx"],
                        argState["rdx"] ?: argState["edx"],
                        argState["r8"] ?: argState["r8d"],
                        argState["r9"] ?: argState["r9d"]
                    ).joinToString(", ")
                    argState.clear()
                    val cleanCall = targetName.replace('!', '_')
                    bodyLines += "${blockIndent}rax = $cleanCall($callArgs);"
                }
                X86Disassembler.FlowKind.CONDITIONAL_JUMP -> {
                    val condExpr = "$lastCmp /* ${ins.mnemonic} */"
                    val tgt = ins.targetRva
                    if (tgt != null && tgt <= ins.rva && tgt >= fn.rva) {
                        bodyLines += "${blockIndent}if ($condExpr) continue; // back-edge -> 0x${tgt.toString(16)}"
                        if (activeLoopEnd == tgt) {
                            bodyLines += "    }"
                            blockIndent = "    "
                            activeLoopEnd = null
                        }
                    } else if (tgt != null) {
                        bodyLines += "${blockIndent}if ($condExpr) goto loc_${tgt.toString(16)};"
                    }
                }
                X86Disassembler.FlowKind.UNCONDITIONAL_JUMP -> {
                    val tgt = ins.targetRva
                    if (tgt != null && tgt in fn.rva..(fn.rva + fn.sizeBytes)) {
                        bodyLines += "${blockIndent}goto loc_${tgt.toString(16)};"
                    } else if (tgt != null) {
                        val tailTarget = symLookup[tgt] ?: "sub_${tgt.toString(16)}"
                        bodyLines += "${blockIndent}return $tailTarget(); // tail call"
                    }
                }
                X86Disassembler.FlowKind.RETURN -> {
                    bodyLines += "${blockIndent}return rax;"
                }
                X86Disassembler.FlowKind.SEQUENTIAL -> {
                    liftSequentialInsn(ins, pe, argState, blockIndent)?.let { stmt ->
                        if (stmt.startsWith("CMP:")) {
                            lastCmp = stmt.removePrefix("CMP:")
                        } else {
                            bodyLines += stmt
                        }
                    }
                }
            }
        }
        if (activeLoopEnd != null) bodyLines += "    }"

        return buildString {
            when (lang) {
                TargetLanguage.GO -> {
                    appendLine("// RVA 0x${fn.rva.toString(16)} (${insns.size} insns)")
                    val fnName = fn.name.substringAfterLast('.').ifBlank { fn.name }
                    appendLine("func $fnName() any {")
                    bodyLines.take(64).forEach { appendLine(it) }
                    appendLine("}")
                }
                TargetLanguage.RUST -> {
                    appendLine("// RVA 0x${fn.rva.toString(16)} (${insns.size} insns)")
                    val fnName = fn.name.substringAfterLast("::").ifBlank { fn.name }
                    appendLine("pub unsafe fn $fnName() -> i64 {")
                    bodyLines.take(64).forEach { appendLine(it) }
                    appendLine("}")
                }
                TargetLanguage.CPP -> {
                    appendLine("// RVA 0x${fn.rva.toString(16)} (${insns.size} insns, ${leaders.size} basic blocks)")
                    val header = if (fn.name.contains('(')) fn.name else "int64_t ${fn.name}(int64_t arg1, int64_t arg2)"
                    appendLine("$header {")
                    bodyLines.take(64).forEach { appendLine(it) }
                    appendLine("}")
                }
            }
        }
    }

    private fun liftSequentialInsn(
        ins: X86Disassembler.DecodedInstruction,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        argState: MutableMap<String, String>,
        indent: String
    ): String? {
        val parts = ins.operands.split(',').map { it.trim() }
        val dst = parts.getOrNull(0).orEmpty()
        val src = parts.getOrNull(1).orEmpty()
        val resolvedString = ins.memDispRva?.let { pe.stringsByRva[it] }?.let { "\"$it\"" }

        when (ins.mnemonic) {
            "push", "pop", "nop", "int3", "leave" -> return null
            "lea" -> {
                val rhs = resolvedString ?: src
                if (dst in listOf("rcx", "ecx", "rdx", "edx", "r8", "r8d", "r9", "r9d")) {
                    argState[dst] = rhs
                    return null
                }
                return "${indent}$dst = &$rhs;"
            }
            "mov", "movzx", "movsx", "movsxd" -> {
                val rhs = resolvedString ?: src
                if (dst == "rsp" || dst == "rbp" || dst == "esp" || dst == "ebp") return null
                if (dst in listOf("rcx", "ecx", "rdx", "edx", "r8", "r8d", "r9", "r9d")) {
                    argState[dst] = rhs
                    return null
                }
                return "${indent}$dst = $rhs;"
            }
            "xor" -> {
                if (dst == src && dst.isNotEmpty()) {
                    if (dst in listOf("rcx", "ecx", "rdx", "edx", "r8", "r8d", "r9", "r9d")) {
                        argState[dst] = "0"
                        return null
                    }
                    return "${indent}$dst = 0;"
                }
                return "${indent}$dst ^= $src;"
            }
            "add" -> {
                if (dst == "rsp" || dst == "esp") return null
                return "${indent}$dst += $src;"
            }
            "sub" -> {
                if (dst == "rsp" || dst == "esp") return null
                return "${indent}$dst -= $src;"
            }
            "cmp" -> return "CMP:($dst == $src)"
            "test" -> return if (dst == src) "CMP:($dst != 0)" else "CMP:(($dst & $src) != 0)"
        }
        return null
    }
}
