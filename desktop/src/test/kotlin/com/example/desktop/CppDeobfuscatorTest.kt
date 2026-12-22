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
}
