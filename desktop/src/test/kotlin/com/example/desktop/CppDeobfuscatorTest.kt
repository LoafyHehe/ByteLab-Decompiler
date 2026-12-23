package com.example.desktop

import com.example.core.engine.pe.CppControlFlowLifter
import com.example.core.engine.pe.CppDeobfuscator
import com.example.core.engine.pe.CppDeobfuscator.BinOp
import com.example.core.engine.pe.CppDeobfuscator.DetectedTechnique
import com.example.core.engine.pe.CppDeobfuscator.Expr
import com.example.core.engine.pe.CppDeobfuscator.UnaryOp
import com.example.core.engine.pe.PeBinaryAnalyzer
import com.example.core.engine.pe.X86Disassembler
import com.example.core.engine.pe.X86Disassembler.DecodedInstruction
import com.example.core.engine.pe.X86Disassembler.FlowKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class CppDeobfuscatorTest {

    private fun dummyPeInfo(): PeBinaryAnalyzer.PeBinaryInfo = PeBinaryAnalyzer.PeBinaryInfo(
        isValidPe = true,
        is64Bit = true,
        isDll = true,
        machine = 0x8664,
        machineLabel = "x86_64",
        imageBase = 0x180000000L,
        entryPointRva = 0x1000L,
        sections = emptyList(),
        imports = emptyList(),
        exports = emptyList(),
        debugPdb = null,
        runtimeFunctions = emptyList(),
        stringsByRva = emptyMap(),
        hasClrHeader = false,
        protectionHints = null
    )

    @Test
    fun mbaSimplifierReducesAlgebraicAndTruthTableExpressions() {
        val a = Expr.Var("a")
        val b = Expr.Var("b")

        // (a ^ b) + 2 * (a & b) == a + b
        val mbaAdd = Expr.Bin(
            BinOp.ADD,
            Expr.Bin(BinOp.XOR, a, b),
            Expr.Bin(BinOp.MUL, Expr.Const(2L), Expr.Bin(BinOp.AND, a, b))
        )
        val count1 = intArrayOf(0)
        val simplifiedAdd = CppDeobfuscator.simplifyExpr(mbaAdd, count1)
        assertEquals(Expr.Bin(BinOp.ADD, a, b), simplifiedAdd)
        assertTrue(count1[0] > 0)

        // (a | b) + (a & b) == a + b
        val mbaOrAnd = Expr.Bin(
            BinOp.ADD,
            Expr.Bin(BinOp.OR, a, b),
            Expr.Bin(BinOp.AND, a, b)
        )
        assertEquals(Expr.Bin(BinOp.ADD, a, b), CppDeobfuscator.simplifyExpr(mbaOrAnd))

        // (~a & b) | (a & ~b) == a ^ b via truth-table oracle
        val mbaXor = Expr.Bin(
            BinOp.OR,
            Expr.Bin(BinOp.AND, Expr.Unary(UnaryOp.NOT, a), b),
            Expr.Bin(BinOp.AND, a, Expr.Unary(UnaryOp.NOT, b))
        )
        val simplifiedXor = CppDeobfuscator.simplifyExpr(mbaXor)
        assertTrue(
            "Expected simplified XOR expression, got $simplifiedXor",
            simplifiedXor == Expr.Bin(BinOp.XOR, a, b) || simplifiedXor == Expr.Bin(BinOp.XOR, b, a)
        )
    }

    @Test
    fun bcfOpaquePredicatePrunesUnreachableBogusBlock() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "testBcfFunc",
            rawSymbol = "testBcfFunc",
            rva = 0x1000L,
            sizeBytes = 0x60
        )

        val insns = listOf(
            // Entry @ 0x1000: always-true self compare -> jumps directly to 0x1020
            DecodedInstruction(0x1000L, 2, "39c0", "cmp", "eax, eax", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x1002L, 2, "741c", "jz", "0x1020", FlowKind.CONDITIONAL_JUMP, targetRva = 0x1020L, branchCond = "z"),
            // Bogus dead block @ 0x1004 (never reached)
            DecodedInstruction(0x1004L, 5, "b8efbeadde", "mov", "eax, 0xdeadbeef", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x1009L, 1, "c3", "ret", "", FlowKind.RETURN),
            // Real target @ 0x1020
            DecodedInstruction(0x1020L, 5, "b82a000000", "mov", "eax, 0x2a", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x1025L, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        assertTrue("BCF technique should be detected", DetectedTechnique.BCF in result.detectedTechniques)
        assertTrue("At least one bogus block should be pruned", result.bcfPrunedCount >= 1)
        val joined = result.renderedLines.joinToString("\n")
        assertFalse("Dead constant 0xdeadbeef should be pruned from rendered output", joined.contains("deadbeef", ignoreCase = true))
        assertTrue("Real return value 0x2a should remain", joined.contains("0x2a"))
    }

    @Test
    fun cffDispatcherDetectsAndUnflattensSwitchStateMachine() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "testCffFunc",
            rawSymbol = "testCffFunc",
            rva = 0x2000L,
            sizeBytes = 0x120
        )

        val insns = listOf(
            // Prologue setting initial state 0x1111
            DecodedInstruction(0x2000L, 5, "b811110000", "mov", "eax, 0x1111", FlowKind.SEQUENTIAL),
            // Dispatcher hub @ 0x2005 with 3+ switch cases
            DecodedInstruction(0x2005L, 5, "3d11110000", "cmp", "eax, 0x1111", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x200AL, 2, "7420", "jz", "0x202c", FlowKind.CONDITIONAL_JUMP, targetRva = 0x202cL, branchCond = "z"),
            DecodedInstruction(0x200CL, 5, "3d22220000", "cmp", "eax, 0x2222", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x2011L, 2, "7430", "jz", "0x2043", FlowKind.CONDITIONAL_JUMP, targetRva = 0x2043L, branchCond = "z"),
            DecodedInstruction(0x2013L, 5, "3d33330000", "cmp", "eax, 0x3333", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x2018L, 2, "7440", "jz", "0x205a", FlowKind.CONDITIONAL_JUMP, targetRva = 0x205aL, branchCond = "z"),
            DecodedInstruction(0x201AL, 2, "ebe9", "jmp", "0x2005", FlowKind.UNCONDITIONAL_JUMP, targetRva = 0x2005L),

            // Case 1 @ 0x202c -> next state 0x2222
            DecodedInstruction(0x202CL, 3, "83c105", "add", "ecx, 0x5", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x202FL, 5, "b822220000", "mov", "eax, 0x2222", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x2034L, 2, "ebcf", "jmp", "0x2005", FlowKind.UNCONDITIONAL_JUMP, targetRva = 0x2005L),

            // Case 2 @ 0x2043 -> next state 0x3333
            DecodedInstruction(0x2043L, 3, "83c107", "add", "ecx, 0x7", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x2046L, 5, "b833330000", "mov", "eax, 0x3333", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x204BL, 2, "ebb8", "jmp", "0x2005", FlowKind.UNCONDITIONAL_JUMP, targetRva = 0x2005L),

            // Case 3 (exit) @ 0x205a
            DecodedInstruction(0x205AL, 2, "89c8", "mov", "eax, ecx", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x205CL, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        assertTrue("CFF technique should be detected", DetectedTechnique.CFF in result.detectedTechniques)
        assertTrue("CFF switch dispatcher should be removed", result.cffFlattenedRemoved)
    }

    @Test
    fun stackStringXorDecryptionAndPebFnv1aApiHashResolutionWork() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "resolveLoaderAndDecrypt",
            rawSymbol = "resolveLoaderAndDecrypt",
            rva = 0x3000L,
            sizeBytes = 0x100
        )

        // Plaintext "Hello!\0\0" XORed with 0x22222222
        val plain0 = 0x6c6c6548L // "Hell" LE
        val plain1 = 0x0000216fL // "o!\0\0" LE
        val key = 0x22222222L
        val enc0 = plain0 xor key
        val enc1 = plain1 xor key

        // FNV-1a 32-bit hash of "VirtualAlloc" == 0x03285501 (verify directly)
        var fnvVirtualAlloc = 0x811c9dc5L
        for (ch in "VirtualAlloc") {
            fnvVirtualAlloc = (fnvVirtualAlloc xor ch.code.toLong()) and 0xFFFFFFFFL
            fnvVirtualAlloc = (fnvVirtualAlloc * 0x01000193L) and 0xFFFFFFFFL
        }

        val insns = listOf(
            DecodedInstruction(0x3000L, 9, "65488b042560000000", "mov", "rax, gs:[0x60]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x3009L, 7, "c7442420", "mov", "dword ptr [rsp+0x20], 0x${enc0.toString(16)}", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x3010L, 7, "c7442424", "mov", "dword ptr [rsp+0x24], 0x${enc1.toString(16)}", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x3017L, 7, "81742420", "xor", "dword ptr [rsp+0x20], 0x${key.toString(16)}", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x301EL, 7, "81742424", "xor", "dword ptr [rsp+0x24], 0x${key.toString(16)}", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x3025L, 5, "b9", "mov", "ecx, 0x${fnvVirtualAlloc.toString(16)}", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x302AL, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        assertTrue("Should detect stack string encryption", DetectedTechnique.STRING_ENCRYPT in result.detectedTechniques)
        assertTrue("Should decrypt 'Hello!' from stack XOR", result.recoveredStrings.any { it.contains("Hello!") })
        assertTrue("Should detect PEB API hash resolution", DetectedTechnique.PEB_API_HASH in result.detectedTechniques)
        val resolved = result.resolvedHashes[fnvVirtualAlloc] ?: ""
        assertTrue("Expected VirtualAlloc hash resolution, got '$resolved'", resolved.contains("VirtualAlloc"))
    }

    @Test
    fun peProtectionAnalyzerFlagsVmp0HighEntropyRwxSection() {
        // Construct a minimal synthetic PE32+ (64-bit) with 2 sections: .text and .vmp0 (high entropy RWX)
        val fileSize = 0x1000
        val buf = ByteBuffer.allocate(fileSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0, 'M'.code.toByte())
        buf.put(1, 'Z'.code.toByte())
        val peOff = 0x80
        buf.putInt(0x3C, peOff)
        // PE\0\0
        buf.put(peOff + 0, 'P'.code.toByte())
        buf.put(peOff + 1, 'E'.code.toByte())
        // COFF Header (20 bytes @ peOff + 4)
        buf.putShort(peOff + 4, 0x8664.toShort()) // AMD64
        buf.putShort(peOff + 6, 2) // NumberOfSections
        buf.putShort(peOff + 20, 0xF0.toShort()) // SizeOfOptionalHeader
        buf.putShort(peOff + 22, 0x2022.toShort()) // EXECUTABLE_IMAGE | LARGE_ADDRESS_AWARE | DLL
        // Optional Header PE32+ @ peOff + 24
        val optOff = peOff + 24
        buf.putShort(optOff, 0x020B) // PE32+ magic
        buf.putInt(optOff + 16, 0x2000) // EntryPoint inside .vmp0
        buf.putLong(optOff + 24, 0x180000000L) // ImageBase
        buf.putInt(optOff + 108, 16) // NumberOfRvaAndSizes

        // Section headers start at optOff + 0xF0 = 0x188
        val secOff = optOff + 0xF0
        // Section 0: .text
        ".text".toByteArray().forEachIndexed { idx, b -> buf.put(secOff + idx, b) }
        buf.putInt(secOff + 8, 0x200)
        buf.putInt(secOff + 12, 0x1000)
        buf.putInt(secOff + 16, 0x200)
        buf.putInt(secOff + 20, 0x400)
        buf.putInt(secOff + 36, 0x60000020) // RX CODE

        // Section 1: .vmp0 (RWX + high entropy pseudo-random payload)
        val sec1 = secOff + 40
        ".vmp0".toByteArray().forEachIndexed { idx, b -> buf.put(sec1 + idx, b) }
        buf.putInt(sec1 + 8, 0x600)
        buf.putInt(sec1 + 12, 0x2000)
        buf.putInt(sec1 + 16, 0x600)
        buf.putInt(sec1 + 20, 0x600)
        buf.putInt(sec1 + 36, 0xE0000020.toInt()) // RWX CODE

        val raw = buf.array()
        // Fill .vmp0 with pseudo-random bytes so Shannon entropy > 7.5
        val rng = java.util.Random(42L)
        for (i in 0x600 until 0xC00) {
            raw[i] = rng.nextInt(256).toByte()
        }

        val pe = PeBinaryAnalyzer.analyze(raw)
            ?: throw AssertionError("Expected valid synthetic PE64 header")
        assertTrue(pe.isValidPe)
        assertEquals(2, pe.sections.size)
        val vmpSec = pe.sections[1]
        assertTrue("Expected RWX on .vmp0", vmpSec.isRwx)
        assertTrue("Expected high entropy (>7.2) on .vmp0, got ${vmpSec.entropy}", vmpSec.entropy > 7.2)

        val hints = pe.protectionHints!!
        assertTrue("Expected VMProtect in suspectedProtectors", hints.suspectedProtectors.any { it.contains("VMProtect") })
        assertTrue(hints.hasHighEntropySections)
        assertTrue(hints.hasRwxSections)

        val report = CppDeobfuscator.deobfuscateBinary(
            bytes = raw,
            pe = pe,
            functions = emptyList(),
            symLookup = emptyMap(),
            targetLanguage = CppControlFlowLifter.TargetLanguage.CPP
        )
        assertTrue(DetectedTechnique.VM_PACKER in report.profile.techniques)
    }

    @Test
    fun x64DisassemblerDecodesLongNopUd2AndStopsAtFunctionBoundary() {
        // Function 1 @ 0x1000: xor eax, eax; ret (0x31 0xC0 0xC3)
        // Alignment: 15-byte MSVC NOP (66 66 66 66 66 66 2E 0F 1F 84 00 00 00 00 00)
        // Function 2 @ 0x1012: mov [rsp+0x10], rdx (48 89 54 24 10); ud2 (0F 0B)
        val bytes = byteArrayOf(
            0x31, 0xC0.toByte(), 0xC3.toByte(),
            0x66, 0x66, 0x66, 0x66, 0x66, 0x66, 0x2E, 0x0F, 0x1F, 0x84.toByte(), 0x00, 0x00, 0x00, 0x00, 0x00,
            0x48, 0x89.toByte(), 0x54, 0x24, 0x10,
            0x0F, 0x0B
        )

        val bounded = X86Disassembler.disassembleRange(
            bytes = bytes,
            startOffset = 0,
            startRva = 0x1000L,
            maxBytes = bytes.size,
            is64Bit = true,
            stopAtFunctionEnd = true
        )
        assertEquals(listOf("xor", "ret"), bounded.map { it.mnemonic })

        val full = X86Disassembler.disassembleRange(
            bytes = bytes,
            startOffset = 0,
            startRva = 0x1000L,
            maxBytes = bytes.size,
            is64Bit = true,
            stopAtFunctionEnd = false
        )
        assertTrue("Expected multi-byte 66..0F1F to decode as nop", full.any { it.mnemonic == "nop" && it.length == 15 })
        assertTrue("Expected 0F 0B to decode as ud2 RETURN", full.any { it.mnemonic == "ud2" && it.flowKind == FlowKind.RETURN })
        assertFalse("Should not produce db 0x66 for 15-byte NOP", full.any { it.mnemonic == "db" })
    }

    @Test
    fun deobfuscatorPreservesExternalBranchCleansFrameSehAndLiftsCmov() {
        val pe = dummyPeInfo().copy(
            stringsByRva = mapOf(0x5000L to "luaL_loadstring")
        )
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "sub_100C",
            rawSymbol = "sub_100C",
            rva = 0x100CL,
            sizeBytes = 0x80
        )
        val insns = listOf(
            // Frame setup + SEH unwind cookie should be suppressed cleanly
            DecodedInstruction(0x100CL, 4, "488d6c2420", "lea", "rbp, [rsp+0x20]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x1010L, 7, "c78540050000feffffff", "mov", "dword ptr [rbp+0x540], 0xfffffffe", FlowKind.SEQUENTIAL),
            // Redundant zero + register swap copy should collapse
            DecodedInstruction(0x1017L, 2, "31f6", "xor", "esi, esi", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x1019L, 2, "89f1", "mov", "ecx, esi", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x101BL, 2, "89ce", "mov", "esi, ecx", FlowKind.SEQUENTIAL),
            // RIP-relative string reference
            DecodedInstruction(0x101DL, 7, "488d05dc3f0000", "lea", "rax, [rip+0x3fdc]", FlowKind.SEQUENTIAL, memDispRva = 0x5000L),
            // CMOV conversion after cmp
            DecodedInstruction(0x1024L, 3, "83fa01", "cmp", "edx, 1", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x1027L, 3, "0f44d9", "cmovz", "ebx, ecx", FlowKind.SEQUENTIAL),
            // Conditional branch outside local slice must NOT be dropped
            DecodedInstruction(0x102AL, 6, "0f84bd020000", "jz", "0x12ed", FlowKind.CONDITIONAL_JUMP, targetRva = 0x12edL, branchCond = "z"),
            DecodedInstruction(0x1030L, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = result.renderedLines.joinToString("\n")
        assertTrue("External branch loc_12ed should be preserved:\n$rendered", rendered.contains("loc_12ed"))
        assertTrue("cmovz should lift to conditional assignment:\n$rendered", rendered.contains("if (rdx == 1) ebx ="))
        assertTrue("RIP-relative string should be resolved:\n$rendered", rendered.contains("\"luaL_loadstring\""))
        assertFalse("SEH -2 cookie should be suppressed:\n$rendered", rendered.contains("fffffffe"))
        assertFalse("Frame pointer rbp setup should be suppressed:\n$rendered", rendered.contains("rbp ="))
        assertFalse("Raw rip+offset should not leak when memDispRva is resolved:\n$rendered", rendered.contains("&rip"))
    }

    @Test
    fun peBinaryAnalyzerParsesDelayLoadImports() {
        val fileSize = 0x1000
        val buf = ByteBuffer.allocate(fileSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0, 'M'.code.toByte())
        buf.put(1, 'Z'.code.toByte())
        val peOff = 0x80
        buf.putInt(0x3C, peOff)
        buf.put(peOff, 'P'.code.toByte())
        buf.put(peOff + 1, 'E'.code.toByte())
        buf.putShort(peOff + 4, 0x8664.toShort())
        buf.putShort(peOff + 6, 1) // 1 section: .rdata @ RVA 0x1000 -> file off 0x400
        buf.putShort(peOff + 20, 0xF0.toShort())
        buf.putShort(peOff + 22, 0x2022.toShort())

        val optOff = peOff + 24
        buf.putShort(optOff, 0x020B)
        buf.putLong(optOff + 24, 0x180000000L)
        buf.putInt(optOff + 108, 16)
        // DataDirectory[13] Delay Import Descriptor @ optOff + 112 + 13 * 8 = optOff + 216
        buf.putInt(optOff + 216, 0x1000) // RVA 0x1000 -> file offset 0x400
        buf.putInt(optOff + 220, 0x40)

        val secOff = optOff + 0xF0
        ".rdata".toByteArray().forEachIndexed { idx, b -> buf.put(secOff + idx, b) }
        buf.putInt(secOff + 8, 0x800)
        buf.putInt(secOff + 12, 0x1000)
        buf.putInt(secOff + 16, 0x800)
        buf.putInt(secOff + 20, 0x400)
        buf.putInt(secOff + 36, 0x40000040)

        // ImgDelayDescr @ file 0x400 (RVA 0x1000), attributes=1 (RVA-based)
        buf.putInt(0x400 + 0, 1) // grAttrs = dlattrRva
        buf.putInt(0x400 + 4, 0x1060) // szName RVA -> "winhttp.dll"
        buf.putInt(0x400 + 12, 0x1080) // pIAT RVA
        buf.putInt(0x400 + 16, 0x1090) // pINT RVA

        "winhttp.dll\u0000".toByteArray().forEachIndexed { i, b -> buf.put(0x460 + i, b) }
        // Delay INT[0] @ 0x490 -> hint/name RVA 0x10A0, then 0
        buf.putLong(0x490, 0x10A0L)
        buf.putLong(0x498, 0L)
        // IMAGE_IMPORT_BY_NAME @ 0x4A0: Hint (2 bytes) + "WinHttpOpen"
        buf.putShort(0x4A0, 1)
        "WinHttpOpen\u0000".toByteArray().forEachIndexed { i, b -> buf.put(0x4A2 + i, b) }

        val pe = PeBinaryAnalyzer.analyze(buf.array())
            ?: throw AssertionError("Expected valid PE64")
        assertTrue(
            "Expected delay-loaded winhttp.dll!WinHttpOpen in pe.imports, got ${pe.imports}",
            pe.imports.any { it.dllName.equals("winhttp.dll", ignoreCase = true) && it.functionName == "WinHttpOpen" && it.iatSlotRva == 0x1080L }
        )
    }

    @Test
    fun deobfuscatorAvoidsDuplicateCallsDoubleIndirectCallsAndStaleFlags() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "testCleanCallsAndFlags",
            rawSymbol = "testCleanCallsAndFlags",
            rva = 0x4000L,
            sizeBytes = 0x80
        )
        val insns = listOf(
            // Call followed by test rax, rax; jz should NOT re-emit the call inside if(...)
            DecodedInstruction(0x4000L, 5, "e800100000", "call", "0x5005", FlowKind.CALL, targetRva = 0x5005L),
            DecodedInstruction(0x4005L, 3, "4885c0", "test", "rax, rax", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x4008L, 2, "7420", "jz", "0x402a", FlowKind.CONDITIONAL_JUMP, targetRva = 0x402aL, branchCond = "z"),
            // Indirect call ending a block must NOT also emit `return ((fn_t)r10)()`
            DecodedInstruction(0x400AL, 3, "41ffd2", "call", "r10", FlowKind.CALL, isIndirectBranch = true),
            // dec r14; jnz must test r14 != 0 rather than stale rax
            DecodedInstruction(0x400DL, 3, "49ffce", "dec", "r14", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x4010L, 2, "75f8", "jnz", "0x400a", FlowKind.CONDITIONAL_JUMP, targetRva = 0x400aL, branchCond = "nz"),
            // test rax, rax; js must render `< 0` instead of `== /* s */ 0`
            DecodedInstruction(0x4012L, 3, "4885c0", "test", "rax, rax", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x4015L, 2, "7813", "js", "0x402a", FlowKind.CONDITIONAL_JUMP, targetRva = 0x402aL, branchCond = "s"),
            DecodedInstruction(0x4017L, 1, "c3", "ret", "", FlowKind.RETURN),
            DecodedInstruction(0x402AL, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = result.renderedLines.joinToString("\n")
        val callOccurrences = Regex("""sub_5005\(""").findAll(rendered).count()
        assertEquals("Call sub_5005() should only appear once, not cloned into if/args:\n$rendered", 1, callOccurrences)
        assertFalse("Indirect CALL must not double-emit indirect branch:\n$rendered", rendered.contains("((fn_t)r10)"))
        assertTrue("dec r14; jnz should test r14 != 0:\n$rendered", rendered.contains("if (r14 != 0)"))
        assertTrue("js should render `< 0`:\n$rendered", rendered.contains("rax < 0"))
        assertFalse("js must not leak raw comment marker:\n$rendered", rendered.contains("/* s */"))
    }

    @Test
    fun mbaSimplifierFoldsRedundantOrAndBitmaskClear() {
        val rdi = Expr.Var("rdi")
        // (rdi | 0x20) & 0xffffffdf -> rdi & 0xffffffdf
        val expr = Expr.Bin(
            BinOp.AND,
            Expr.Bin(BinOp.OR, rdi, Expr.Const(0x20L)),
            Expr.Const(0xFFFFFFDFL)
        )
        assertEquals(Expr.Bin(BinOp.AND, rdi, Expr.Const(0xFFFFFFDFL)), CppDeobfuscator.simplifyExpr(expr))
    }

    @Test
    fun tlsCallbacksAloneDoNotTriggerVmPackerAlert() {
        val pe = dummyPeInfo().copy(
            protectionHints = PeBinaryAnalyzer.PeProtectionHints(
                suspectedProtectors = listOf("TLS Pre-Main Callbacks (2)"),
                hasHighEntropySections = false,
                hasRwxSections = false,
                tlsCallbackCount = 2,
                antiDebugImports = listOf("IsDebuggerPresent"),
                hasSparseIat = false,
                maxCodeEntropy = 6.56
            )
        )
        val report = CppDeobfuscator.deobfuscateBinary(
            bytes = ByteArray(0),
            pe = pe,
            functions = emptyList(),
            symLookup = emptyMap(),
            targetLanguage = CppControlFlowLifter.TargetLanguage.CPP
        )
        assertFalse("Standard TLS callbacks must not flag VM_PACKER", DetectedTechnique.VM_PACKER in report.profile.techniques)
    }

    @Test
    fun x64DisassemblerDecodesSse2BitscanAndLockDec() {
        // 66 0F D7 F0          pmovmskb esi, xmm0
        // F3 0F BC F6          tzcnt    esi, esi
        // 66 0F 6E C9          movd     xmm1, ecx
        // F0 48 FF 08          dec      [rax]
        val bytes = byteArrayOf(
            0x66, 0x0F, 0xD7.toByte(), 0xF0.toByte(),
            0xF3.toByte(), 0x0F, 0xBC.toByte(), 0xF6.toByte(),
            0x66, 0x0F, 0x6E, 0xC9.toByte(),
            0xF0.toByte(), 0x48, 0xFF.toByte(), 0x08
        )
        val decoded = X86Disassembler.disassembleRange(bytes, 0, 0x3A000L, bytes.size, is64Bit = true)
        assertEquals(listOf("pmovmskb", "tzcnt", "movd", "dec"), decoded.map { it.mnemonic })
        assertFalse("Should not emit db fallback", decoded.any { it.mnemonic == "db" })
    }

    @Test
    fun x64DisassemblerDecodesPsubqAndWordImmediateMovWithoutDesync() {
        // 66 0F FB C1             psubq xmm0, xmm1
        // 66 41 C7 45 0D 01 01    mov   [r13+0xd], 0x101 (word imm16, NOT 4-byte!)
        // 48 8D 45 10             lea   rax, [rbp+0x10]
        val bytes = byteArrayOf(
            0x66, 0x0F, 0xFB.toByte(), 0xC1.toByte(),
            0x66, 0x41, 0xC7.toByte(), 0x45, 0x0D, 0x01, 0x01,
            0x48, 0x8D.toByte(), 0x45, 0x10
        )
        val decoded = X86Disassembler.disassembleRange(bytes, 0, 0x9C8C1CL, bytes.size, is64Bit = true)
        assertEquals(listOf("psubq", "mov", "lea"), decoded.map { it.mnemonic })
        assertEquals("0x101", decoded[1].operands.substringAfter(",").trim())
        assertFalse("Should not emit db fallback", decoded.any { it.mnemonic == "db" })
    }

    @Test
    fun deobfuscatorFixesRipCmpIncLoopCmpxchgImulLeaAndJumpTableTrim() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "sub_5000",
            rawSymbol = "sub_5000",
            rva = 0x5000L,
            sizeBytes = 0x100
        )
        val insns = listOf(
            // mov eax, [rdx+0x8]; cmp eax, [rip+0x100]; cmovz rcx, rdx must NOT compare g_data to itself
            DecodedInstruction(0x5000L, 3, "8b4208", "mov", "eax, [rdx+0x8]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x5003L, 6, "3b0500010000", "cmp", "eax, [rip+0x100]", FlowKind.SEQUENTIAL, memDispRva = 0xCA0080L),
            DecodedInstruction(0x5009L, 4, "480f44ca", "cmovz", "rcx, rdx", FlowKind.SEQUENTIAL),
            // inc r15; cmp r15, r14; jz must render `if (r15 == r14)`, NOT `if (r15 + 1 == r14)`
            DecodedInstruction(0x500DL, 3, "49ffc7", "inc", "r15", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x5010L, 3, "4d39f7", "cmp", "r15, r14", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x5013L, 2, "7410", "jz", "0x5025", FlowKind.CONDITIONAL_JUMP, targetRva = 0x5025L, branchCond = "z"),
            // xor eax, eax; cmpxchg [r15+0x8], cl; jnz must compare [r15+0x8] != 0, NOT 0 != 0
            DecodedInstruction(0x5015L, 2, "31c0", "xor", "eax, eax", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x5017L, 4, "410fb04f08", "cmpxchg", "byte ptr [r15+0x8], cl", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x501BL, 2, "7508", "jnz", "0x5025", FlowKind.CONDITIONAL_JUMP, targetRva = 0x5025L, branchCond = "nz"),
            // Single-operand imul [rcx] must NOT emit `[rcx] *= ;`
            DecodedInstruction(0x501DL, 3, "48f729", "imul", "[rcx]", FlowKind.SEQUENTIAL),
            // lea rax, [rcx-0x8] and lea rsi, [r11+rax*2] must NOT emit `&[...]`
            DecodedInstruction(0x5020L, 4, "488d41f8", "lea", "rax, [rcx-0x8]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x5024L, 4, "498d3443", "lea", "rsi, [r11+rax*2]", FlowKind.SEQUENTIAL),
            // Embedded jump table pointer @ 0x5040 inside [0x5000..0x5100)
            DecodedInstruction(0x5025L, 5, "8b0c80", "mov", "ecx, [r8+rax*4+0x5040]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x502AL, 1, "c3", "ret", "", FlowKind.RETURN),
            // Trailing jump-table bytes that should be trimmed
            DecodedInstruction(0x5040L, 2, "9100", "xchg", "eax, ecx", FlowKind.SEQUENTIAL)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = result.renderedLines.joinToString("\n")
        assertFalse("Must not self-compare RIP global:\n$rendered", rendered.contains("g_data_ca0080 == g_data_ca0080"))
        assertTrue("cmovz should compare loaded field against global:\n$rendered", rendered.contains("*(rdx+0x8) == g_data_ca0080"))
        assertTrue("inc r15; cmp r15, r14 must not double-add +1:\n$rendered", rendered.contains("if (r15 == r14)"))
        assertFalse("Must not emit off-by-one r15 + 1:\n$rendered", rendered.contains("r15 + 1"))
        assertFalse("cmpxchg must not emit opaque 0 != 0:\n$rendered", rendered.contains("if (0 != 0)"))
        assertTrue("cmpxchg jnz should check memory against 0:\n$rendered", rendered.contains("[r15+0x8] != 0"))
        assertEquals("cmpxchg must not trigger false BCF prune", 0, result.bcfPrunedCount)
        assertFalse("Single-operand imul must not emit empty RHS:\n$rendered", rendered.contains("*= ;"))
        assertTrue("Single-operand imul should emit imul_full:\n$rendered", rendered.contains("imul_full(rax, *(rcx))") || rendered.contains("imul_full(rax, [rcx])"))
        assertFalse("lea should not emit &[rcx-0x8]:\n$rendered", rendered.contains("&[rcx-0x8]"))
        assertFalse("lea should not emit &[r11+rax*2]:\n$rendered", rendered.contains("&[r11+rax*2]"))
        assertFalse("Embedded jump-table bytes after 0x5040 should be trimmed:\n$rendered", rendered.contains("swap("))
    }

    @Test
    fun bareRspAndRbpKeepRegisterNamesWhileMemorySlotsStillRename() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "sub_6000",
            rawSymbol = "sub_6000",
            rva = 0x6000L,
            sizeBytes = 0x60
        )
        val insns = listOf(
            DecodedInstruction(0x6000L, 3, "4831e0", "xor", "rax, rsp", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6003L, 3, "4831e9", "xor", "rcx, rbp", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6006L, 4, "48c1c5f5", "rol", "rbp, 0xf5", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x600AL, 5, "4889442428", "mov", "[rsp+0x28], rax", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x600FL, 3, "48890d", "mov", "[rbp], rcx", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6012L, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = result.renderedLines.joinToString("\n")
        assertTrue("xor rax, rsp must render rsp, not stack_0:\n$rendered", rendered.contains("rax ^= rsp;"))
        assertTrue("xor rcx, rbp must render rbp, not local_0:\n$rendered", rendered.contains("rcx ^= rbp;"))
        assertTrue("rol rbp must render rbp, not local_0:\n$rendered", rendered.contains("rbp = _rotl(rbp, 0xf5);"))
        assertFalse("Bare rsp/rbp must not trigger stack_0:\n$rendered", rendered.contains("rax ^= stack_0"))
        assertFalse("Bare rbp must not trigger local_0 in xor/rol:\n$rendered", rendered.contains("local_0 = _rotl"))
        assertTrue("True memory slot [rsp+0x28] should still render stack_28:\n$rendered", rendered.contains("stack_28 ="))
        assertTrue("True memory slot [rbp] should still render local_0:\n$rendered", rendered.contains("local_0 ="))
    }

    @Test
    fun leaShiftParenthesizesCompoundExpressionsAndDropsSelfRef() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "sub_6100",
            rawSymbol = "sub_6100",
            rva = 0x6100L,
            sizeBytes = 0x60
        )
        val insns = listOf(
            DecodedInstruction(0x6100L, 4, "488b4110", "mov", "rax, [rcx+0x10]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6104L, 4, "488d04c0", "lea", "rax, [rax+rax*8]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6108L, 4, "48c1e004", "shl", "rax, 4", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x610CL, 4, "498d0ca7", "lea", "rcx, [r15+r15*4]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6110L, 4, "48c1e105", "shl", "rcx, 5", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x6114L, 1, "c3", "ret", "", FlowKind.RETURN)
        )

        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = result.renderedLines.joinToString("\n")
        assertTrue("Self-referencing lea followed by shl must emit `rax <<= 4;`:\n$rendered", rendered.contains("rax <<= 4;"))
        assertFalse("Must not emit unparenthesized stale lea<<4:\n$rendered", rendered.contains("rax*8 << 4"))
        assertTrue("Non-self-ref lea followed by shl must parenthesize:\n$rendered", rendered.contains("rcx = (r15 + r15*4) << 5;"))
    }

    @Test
    fun x64DisassemblerDecodesVexAvx2AndPunpcklqdqWithoutDesync() {
        // Exact sequence from unobfuscated MSVC sub_AE33F:
        // 66 0F 6C C0          punpcklqdq xmm0, xmm0
        // C4 E2 D9 45 C0       vpsrlvq    xmm0, xmm4, xmm0
        // 66 0F 38 00 C5       pshufb     xmm0, xmm5
        val bytes = byteArrayOf(
            0x66, 0x0F, 0x6C, 0xC0.toByte(),
            0xC4.toByte(), 0xE2.toByte(), 0xD9.toByte(), 0x45, 0xC0.toByte(),
            0x66, 0x0F, 0x38, 0x00, 0xC5.toByte()
        )
        val decoded = X86Disassembler.disassembleRange(bytes, 0, 0xAE35EL, bytes.size, is64Bit = true)
        assertEquals(listOf("punpcklqdq", "vpsrlvq", "pshufb"), decoded.map { it.mnemonic })
        assertFalse("Must not emit db fallback", decoded.any { it.mnemonic == "db" })
    }

    @Test
    fun plaintextStackStringsDoNotTriggerFalseXorstrAlert() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "sub_12cfe0",
            rawSymbol = "sub_12cfe0",
            rva = 0x12CFE0L,
            sizeBytes = 0x80
        )
        val insns = listOf(
            DecodedInstruction(0x12CFE0L, 8, "c74424686d6e6f70", "mov", "[rsp+0x68], 0x706f6e6d", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x12CFE8L, 8, "c744246c71727374", "mov", "[rsp+0x6c], 0x74737271", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x12CFF0L, 8, "c744247075767778", "mov", "[rsp+0x70], 0x78777675", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x12CFF8L, 7, "66c7442474797a", "mov", "[rsp+0x74], 0x7a79", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x12CFFFL, 1, "c3", "ret", "", FlowKind.RETURN)
        )
        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        assertFalse("Plaintext stack alphabet must not trigger STRING_ENCRYPT", DetectedTechnique.STRING_ENCRYPT in result.detectedTechniques)
        assertTrue("Plaintext stack alphabet must not appear in decrypted strings", result.recoveredStrings.isEmpty())
    }

    @Test
    fun xchgRipWriteAndCallInvalidateStaleSymbolicState() {
        val pe = dummyPeInfo()
        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "sub_7000",
            rawSymbol = "sub_7000",
            rva = 0x7000L,
            sizeBytes = 0x80
        )
        val insns = listOf(
            // mov eax, 1; xchg [rip+0x45e52c], al; test al, al; jnz must NOT emit `if ([rip+0x45e52c] != 0)`
            DecodedInstruction(0x7000L, 5, "b801000000", "mov", "eax, 0x1", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x7005L, 6, "86052ce54500", "xchg", "byte ptr [rip+0x45e52c], al", FlowKind.SEQUENTIAL, memDispRva = 0x6C145DL),
            DecodedInstruction(0x700BL, 2, "84c0", "test", "al, al", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x700DL, 2, "7520", "jnz", "0x702f", FlowKind.CONDITIONAL_JUMP, targetRva = 0x702FL, branchCond = "nz"),
            // mov rax, [rip+0x100]; mov [rip+0x100], rcx; mov [rsp+0x20], rax must NOT store new global into stack_20
            DecodedInstruction(0x700FL, 7, "488b0500010000", "mov", "rax, [rip+0x100]", FlowKind.SEQUENTIAL, memDispRva = 0x6D1BF0L),
            DecodedInstruction(0x7016L, 7, "48890d00010000", "mov", "[rip+0x100], rcx", FlowKind.SEQUENTIAL, memDispRva = 0x6D1BF0L),
            DecodedInstruction(0x701DL, 5, "4889442420", "mov", "[rsp+0x20], rax", FlowKind.SEQUENTIAL),
            // mov rdi, [rax]; call sub_4eb3d0; mov rax, rdi must emit `rax = rdi;`, NOT `rax = *(rax);`
            DecodedInstruction(0x7022L, 3, "488b38", "mov", "rdi, [rax]", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x7025L, 5, "e800000000", "call", "0x7050", FlowKind.CALL, targetRva = 0x7050L),
            DecodedInstruction(0x702AL, 3, "4889f8", "mov", "rax, rdi", FlowKind.SEQUENTIAL),
            DecodedInstruction(0x702FL, 1, "c3", "ret", "", FlowKind.RETURN)
        )
        val result = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = result.renderedLines.joinToString("\n")
        assertFalse("xchg must not leak raw [rip+...] into branch test:\n$rendered", rendered.contains("[rip+0x45e52c] != 0"))
        assertTrue("xchg test al, al should check rax != 0:\n$rendered", rendered.contains("if (rax != 0)"))
        assertFalse("RIP write must invalidate cached g_data_6d1bf0 in rax:\n$rendered", rendered.contains("stack_20 = g_data_6d1bf0"))
        assertFalse("Call must invalidate rdi = *(rax) dependent on volatile rax:\n$rendered", rendered.contains("rax = *(rax);"))
        assertTrue("Post-call mov rax, rdi should emit rax = rdi;\n$rendered", rendered.contains("rax = rdi;"))
    }
}
