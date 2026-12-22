package com.example.core.engine.pe

import java.util.Locale
import kotlin.random.Random

/**
 * Multi-obfuscator static C/C++ PE deobfuscation engine ported to pure Kotlin.
 *
 * Detects and statically simplifies patterns produced by:
 * - OLLVM / Pluto-Obfuscator / Polaris-Obfuscator / Hikari:
 *   - Control Flow Flattening (CFF switch-dispatcher recovery & edge reconstruction)
 *   - Bogus Control Flow (BCF opaque predicate folding & dead-block DCE)
 *   - Mixed Boolean Arithmetic (MBA algebraic rules + 1..3-var gooMBA truth-table oracle)
 *   - IndirectBranch / IndirectCall constant folding (`mov reg, imm; call/jmp reg`, `push imm; ret`)
 * - Stack / XMM string encryption (`xorstr`, `obfusheader.h`, MSVC/Pluto encrypted stack arrays)
 * - Dynamic Win32 API resolution (`gs:[0x60]` / `fs:[0x30]` PEB walks + FNV-1a / ROR13 / DJB2 hashes)
 * - Commercial packers / VM protectors (VMProtect, Themida/WinLicense, UPX, Enigma, ASPack):
 *   reported accurately via [PeBinaryAnalyzer.PeProtectionHints] without fabricating devirtualization.
 */
object CppDeobfuscator {

    enum class DetectedTechnique(val label: String) {
        CFF("Control Flow Flattening (OLLVM / Pluto / Polaris)"),
        BCF("Bogus Control Flow / Opaque Predicates"),
        MBA("Mixed Boolean Arithmetic (MBA)"),
        INDIRECT_CF("Indirect Calls / Indirect Branches"),
        STRING_ENCRYPT("Stack / XMM Encrypted Strings (xorstr / obfusheader)"),
        PEB_API_HASH("PEB Walk & Dynamic API Hashing (obfusheader / shellcode)"),
        VM_PACKER("Commercial Packer / Virtualizer Detected")
    }

    data class ObfuscationProfile(
        val techniques: Set<DetectedTechnique>,
        val suspectedObfuscators: List<String>,
        val dispatcherBlockCount: Int,
        val prunedBogusBlocks: Int,
        val simplifiedMbaCount: Int,
        val recoveredStrings: List<String>,
        val resolvedApiHashes: Map<Long, String>
    )

    data class DeobfuscatedFunction(
        val function: CppControlFlowLifter.DiscoveredFunction,
        val instructions: List<X86Disassembler.DecodedInstruction>,
        val renderedLines: List<String>,
        val blockCount: Int,
        val cffFlattenedRemoved: Boolean,
        val bcfPrunedCount: Int,
        val mbaSimplifiedCount: Int,
        val recoveredStrings: List<String>,
        val resolvedHashes: Map<Long, String>,
        val detectedTechniques: Set<DetectedTechnique>
    )

    data class BinaryDeobfuscationReport(
        val functions: List<DeobfuscatedFunction>,
        val profile: ObfuscationProfile,
        val protectionHints: PeBinaryAnalyzer.PeProtectionHints?
    )

    // -------------------------------------------------------------------------
    // Symbolic / Algebraic Expression AST + MBA Simplifier (Rules + Truth Oracle)
    // -------------------------------------------------------------------------

    sealed interface Expr {
        data class Const(val value: Long) : Expr {
            val u32: Long get() = value and 0xFFFFFFFFL
        }
        data class Var(val name: String) : Expr
        data class Unary(val op: UnaryOp, val inner: Expr) : Expr
        data class Bin(val op: BinOp, val left: Expr, val right: Expr) : Expr
        data class Mem(val addr: String) : Expr
        data class CallResult(val callText: String) : Expr
    }

    enum class UnaryOp { NOT, NEG }
    enum class BinOp { ADD, SUB, XOR, AND, OR, SHL, SHR, MUL }

    private fun Expr.nodeCount(): Int = when (this) {
        is Expr.Const, is Expr.Var, is Expr.Mem, is Expr.CallResult -> 1
        is Expr.Unary -> 1 + inner.nodeCount()
        is Expr.Bin -> 1 + left.nodeCount() + right.nodeCount()
    }

    private fun Expr.collectVars(out: LinkedHashSet<String>) {
        when (this) {
            is Expr.Var -> out += name
            is Expr.Mem -> out += "mem[$addr]"
            is Expr.Unary -> inner.collectVars(out)
            is Expr.Bin -> {
                left.collectVars(out)
                right.collectVars(out)
            }
            is Expr.Const, is Expr.CallResult -> Unit
        }
    }

    private fun Expr.eval32(env: Map<String, Long>): Long? = when (this) {
        is Expr.Const -> value and 0xFFFFFFFFL
        is Expr.Var -> env[name]?.let { it and 0xFFFFFFFFL }
        is Expr.Mem -> env["mem[$addr]"]?.let { it and 0xFFFFFFFFL }
        is Expr.CallResult -> null
        is Expr.Unary -> {
            val v = inner.eval32(env) ?: return null
            when (op) {
                UnaryOp.NOT -> v.inv() and 0xFFFFFFFFL
                UnaryOp.NEG -> (-v) and 0xFFFFFFFFL
            }
        }
        is Expr.Bin -> {
            val l = left.eval32(env) ?: return null
            val r = right.eval32(env) ?: return null
            when (op) {
                BinOp.ADD -> (l + r) and 0xFFFFFFFFL
                BinOp.SUB -> (l - r) and 0xFFFFFFFFL
                BinOp.XOR -> (l xor r) and 0xFFFFFFFFL
                BinOp.AND -> (l and r) and 0xFFFFFFFFL
                BinOp.OR -> (l or r) and 0xFFFFFFFFL
                BinOp.SHL -> (l shl (r.toInt() and 31)) and 0xFFFFFFFFL
                BinOp.SHR -> (l ushr (r.toInt() and 31)) and 0xFFFFFFFFL
                BinOp.MUL -> (l * r) and 0xFFFFFFFFL
            }
        }
    }

    private fun Expr.render(): String = when (this) {
        is Expr.Const -> {
            val u = value and 0xFFFFFFFFL
            if (u in 0L..9L) u.toString() else "0x${u.toString(16)}"
        }
        is Expr.Var -> name
        is Expr.Mem -> "*($addr)"
        is Expr.CallResult -> callText
        is Expr.Unary -> when (op) {
            UnaryOp.NOT -> "~${wrapIfCompound(inner)}"
            UnaryOp.NEG -> "-${wrapIfCompound(inner)}"
        }
        is Expr.Bin -> {
            val sym = when (op) {
                BinOp.ADD -> "+"
                BinOp.SUB -> "-"
                BinOp.XOR -> "^"
                BinOp.AND -> "&"
                BinOp.OR -> "|"
                BinOp.SHL -> "<<"
                BinOp.SHR -> ">>"
                BinOp.MUL -> "*"
            }
            "${wrapBin(left, op)} $sym ${wrapBin(right, op)}"
        }
    }

    private fun wrapIfCompound(e: Expr): String = when (e) {
        is Expr.Bin -> "(${e.render()})"
        else -> e.render()
    }

    private fun wrapBin(e: Expr, parentOp: BinOp): String = when (e) {
        is Expr.Bin -> if (e.op == parentOp && (parentOp == BinOp.ADD || parentOp == BinOp.XOR || parentOp == BinOp.OR || parentOp == BinOp.AND)) {
            e.render()
        } else {
            "(${e.render()})"
        }
        else -> e.render()
    }

    private val ORACLE_VECTORS_1 = longArrayOf(
        0L, 1L, 0xFFFFFFFFL, 0x12345678L, 0xCAFEBABEL, 0x7FFFFFFFL, 0x80000000L, 0xA5A55A5AL,
        0x13579BDFL, 0x2468ACE0L, 0x0F0F0F0FL, 0xDEADBEEFL
    )

    /**
     * Simplifies an IR expression using constant folding, algebraic MBA rules, and a
     * gooMBA-style 1..3-variable 32-bit truth-table equivalence oracle.
     */
    fun simplifyExpr(raw: Expr, statsCounter: IntArray? = null): Expr {
        val folded = foldAlgebraic(raw)
        if (folded != raw && raw.nodeCount() >= 3) {
            statsCounter?.let { it[0]++ }
        }
        if (folded.nodeCount() < 3 || folded.nodeCount() > 36) return folded
        val oracle = simplifyByTruthTable(folded)
        if (oracle != null && oracle.nodeCount() < folded.nodeCount()) {
            statsCounter?.let { it[0]++ }
            return oracle
        }
        return folded
    }

    private fun foldAlgebraic(e: Expr, depth: Int = 0): Expr {
        if (depth > 16) return e
        return when (e) {
            is Expr.Const, is Expr.Var, is Expr.Mem, is Expr.CallResult -> e
            is Expr.Unary -> {
                val inner = foldAlgebraic(e.inner, depth + 1)
                if (inner is Expr.Const) {
                    val v = when (e.op) {
                        UnaryOp.NOT -> inner.value.inv() and 0xFFFFFFFFL
                        UnaryOp.NEG -> (-inner.value) and 0xFFFFFFFFL
                    }
                    return Expr.Const(v)
                }
                if (e.op == UnaryOp.NOT && inner is Expr.Unary && inner.op == UnaryOp.NOT) return inner.inner
                if (e.op == UnaryOp.NEG && inner is Expr.Unary && inner.op == UnaryOp.NEG) return inner.inner
                // ~(~a & ~b) -> a | b ; ~(~a | ~b) -> a & b
                if (e.op == UnaryOp.NOT && inner is Expr.Bin) {
                    val l = inner.left
                    val r = inner.right
                    if (l is Expr.Unary && l.op == UnaryOp.NOT && r is Expr.Unary && r.op == UnaryOp.NOT) {
                        if (inner.op == BinOp.AND) return foldAlgebraic(Expr.Bin(BinOp.OR, l.inner, r.inner), depth + 1)
                        if (inner.op == BinOp.OR) return foldAlgebraic(Expr.Bin(BinOp.AND, l.inner, r.inner), depth + 1)
                    }
                }
                // -(~a) -> a + 1 ; ~(-a) -> a - 1
                if (e.op == UnaryOp.NEG && inner is Expr.Unary && inner.op == UnaryOp.NOT) {
                    return foldAlgebraic(Expr.Bin(BinOp.ADD, inner.inner, Expr.Const(1)), depth + 1)
                }
                if (e.op == UnaryOp.NOT && inner is Expr.Unary && inner.op == UnaryOp.NEG) {
                    return foldAlgebraic(Expr.Bin(BinOp.SUB, inner.inner, Expr.Const(1)), depth + 1)
                }
                Expr.Unary(e.op, inner)
            }
            is Expr.Bin -> {
                val l = foldAlgebraic(e.left, depth + 1)
                val r = foldAlgebraic(e.right, depth + 1)

                if (l is Expr.Const && r is Expr.Const) {
                    val lv = l.u32
                    val rv = r.u32
                    val res = when (e.op) {
                        BinOp.ADD -> (lv + rv) and 0xFFFFFFFFL
                        BinOp.SUB -> (lv - rv) and 0xFFFFFFFFL
                        BinOp.XOR -> (lv xor rv) and 0xFFFFFFFFL
                        BinOp.AND -> (lv and rv) and 0xFFFFFFFFL
                        BinOp.OR -> (lv or rv) and 0xFFFFFFFFL
                        BinOp.SHL -> (lv shl (rv.toInt() and 31)) and 0xFFFFFFFFL
                        BinOp.SHR -> (lv ushr (rv.toInt() and 31)) and 0xFFFFFFFFL
                        BinOp.MUL -> (lv * rv) and 0xFFFFFFFFL
                    }
                    return Expr.Const(res)
                }

                // Basic identity & annihilator rules
                when (e.op) {
                    BinOp.XOR -> {
                        if (l == r) return Expr.Const(0)
                        if (r is Expr.Const && r.u32 == 0L) return l
                        if (l is Expr.Const && l.u32 == 0L) return r
                        if (r is Expr.Const && r.u32 == 0xFFFFFFFFL) return foldAlgebraic(Expr.Unary(UnaryOp.NOT, l), depth + 1)
                        // (x ^ k) ^ k -> x
                        if (l is Expr.Bin && l.op == BinOp.XOR && l.right == r) return l.left
                        if (l is Expr.Bin && l.op == BinOp.XOR && l.left == r) return l.right
                    }
                    BinOp.ADD -> {
                        if (r is Expr.Const && r.u32 == 0L) return l
                        if (l is Expr.Const && l.u32 == 0L) return r
                        // (x - k) + k -> x
                        if (l is Expr.Bin && l.op == BinOp.SUB && l.right == r) return l.left
                        // (a ^ b) + 2*(a & b) -> a + b
                        val mbaAdd = matchMbaAddXorAnd(l, r) ?: matchMbaAddXorAnd(r, l)
                        if (mbaAdd != null) return foldAlgebraic(mbaAdd, depth + 1)
                        // (a | b) + (a & b) -> a + b
                        val mbaOrAnd = matchMbaAddOrAnd(l, r) ?: matchMbaAddOrAnd(r, l)
                        if (mbaOrAnd != null) return foldAlgebraic(mbaOrAnd, depth + 1)
                        // (a & ~b) + b -> a | b
                        val mbaAndNotB = matchMbaAndNotPlusB(l, r) ?: matchMbaAndNotPlusB(r, l)
                        if (mbaAndNotB != null) return foldAlgebraic(mbaAndNotB, depth + 1)
                    }
                    BinOp.SUB -> {
                        if (l == r) return Expr.Const(0)
                        if (r is Expr.Const && r.u32 == 0L) return l
                        if (r is Expr.Unary && r.op == UnaryOp.NEG) return foldAlgebraic(Expr.Bin(BinOp.ADD, l, r.inner), depth + 1)
                        // (x + k) - k -> x
                        if (l is Expr.Bin && l.op == BinOp.ADD && l.right == r) return l.left
                        if (l is Expr.Bin && l.op == BinOp.ADD && l.left == r) return l.right
                        // (a | b) - (a & b) -> a ^ b
                        if (l is Expr.Bin && l.op == BinOp.OR && r is Expr.Bin && r.op == BinOp.AND && samePair(l.left, l.right, r.left, r.right)) {
                            return foldAlgebraic(Expr.Bin(BinOp.XOR, l.left, l.right), depth + 1)
                        }
                        // (a + b) - 2*(a & b) -> a ^ b
                        if (l is Expr.Bin && l.op == BinOp.ADD) {
                            val andPair = extractDoubleAnd(r)
                            if (andPair != null && samePair(l.left, l.right, andPair.first, andPair.second)) {
                                return foldAlgebraic(Expr.Bin(BinOp.XOR, l.left, l.right), depth + 1)
                            }
                        }
                    }
                    BinOp.AND -> {
                        if (l == r) return l
                        if (r is Expr.Const && r.u32 == 0L) return Expr.Const(0)
                        if (l is Expr.Const && l.u32 == 0L) return Expr.Const(0)
                        if (r is Expr.Const && r.u32 == 0xFFFFFFFFL) return l
                        if (l is Expr.Unary && l.op == UnaryOp.NOT && l.inner == r) return Expr.Const(0)
                        if (r is Expr.Unary && r.op == UnaryOp.NOT && r.inner == l) return Expr.Const(0)
                    }
                    BinOp.OR -> {
                        if (l == r) return l
                        if (r is Expr.Const && r.u32 == 0L) return l
                        if (l is Expr.Const && l.u32 == 0L) return r
                        if (r is Expr.Const && r.u32 == 0xFFFFFFFFL) return Expr.Const(0xFFFFFFFFL)
                    }
                    BinOp.MUL -> {
                        if (r is Expr.Const && r.u32 == 0L) return Expr.Const(0)
                        if (l is Expr.Const && l.u32 == 0L) return Expr.Const(0)
                        if (r is Expr.Const && r.u32 == 1L) return l
                        if (l is Expr.Const && l.u32 == 1L) return r
                    }
                    else -> Unit
                }
                Expr.Bin(e.op, l, r)
            }
        }
    }

    private fun samePair(a1: Expr, b1: Expr, a2: Expr, b2: Expr): Boolean =
        (a1 == a2 && b1 == b2) || (a1 == b2 && b1 == a2)

    private fun extractDoubleAnd(e: Expr): Pair<Expr, Expr>? {
        if (e is Expr.Bin) {
            if (e.op == BinOp.SHL && e.right is Expr.Const && e.right.u32 == 1L && e.left is Expr.Bin && e.left.op == BinOp.AND) {
                return e.left.left to e.left.right
            }
            if (e.op == BinOp.MUL && e.right is Expr.Const && e.right.u32 == 2L && e.left is Expr.Bin && e.left.op == BinOp.AND) {
                return e.left.left to e.left.right
            }
            if (e.op == BinOp.MUL && e.left is Expr.Const && e.left.u32 == 2L && e.right is Expr.Bin && e.right.op == BinOp.AND) {
                return e.right.left to e.right.right
            }
        }
        return null
    }

    private fun matchMbaAddXorAnd(l: Expr, r: Expr): Expr? {
        if (l is Expr.Bin && l.op == BinOp.XOR) {
            val andPair = extractDoubleAnd(r)
            if (andPair != null && samePair(l.left, l.right, andPair.first, andPair.second)) {
                return Expr.Bin(BinOp.ADD, l.left, l.right)
            }
        }
        return null
    }

    private fun matchMbaAddOrAnd(l: Expr, r: Expr): Expr? {
        if (l is Expr.Bin && l.op == BinOp.OR && r is Expr.Bin && r.op == BinOp.AND) {
            if (samePair(l.left, l.right, r.left, r.right)) {
                return Expr.Bin(BinOp.ADD, l.left, l.right)
            }
        }
        return null
    }

    private fun matchMbaAndNotPlusB(l: Expr, r: Expr): Expr? {
        if (l is Expr.Bin && l.op == BinOp.AND) {
            if (l.right is Expr.Unary && l.right.op == UnaryOp.NOT && l.right.inner == r) {
                return Expr.Bin(BinOp.OR, l.left, r)
            }
            if (l.left is Expr.Unary && l.left.op == UnaryOp.NOT && l.left.inner == r) {
                return Expr.Bin(BinOp.OR, l.right, r)
            }
        }
        return null
    }

    /**
     * Evaluates candidate compact ASTs over deterministic + random 32-bit test vectors
     * (inspired by gooMBA / Syntia small-variable synthesis).
     */
    private fun simplifyByTruthTable(expr: Expr): Expr? {
        val varsSet = LinkedHashSet<String>()
        expr.collectVars(varsSet)
        val vars = varsSet.toList()
        if (vars.isEmpty() || vars.size > 3) return null

        val rng = Random(0x5B7E1AB)
        val envs = ArrayList<Map<String, Long>>(12)
        for (idx in 0 until 12) {
            val m = HashMap<String, Long>(4)
            vars.forEachIndexed { vIdx, name ->
                val v = if (idx < 8) {
                    ORACLE_VECTORS_1[(idx + vIdx * 3) % ORACLE_VECTORS_1.size]
                } else {
                    rng.nextLong() and 0xFFFFFFFFL
                }
                m[name] = v
            }
            envs += m
        }

        val targetVals = LongArray(envs.size)
        for (i in envs.indices) {
            targetVals[i] = expr.eval32(envs[i]) ?: return null
        }

        val vExprs = vars.map { v ->
            if (v.startsWith("mem[") && v.endsWith("]")) Expr.Mem(v.removePrefix("mem[").removeSuffix("]"))
            else Expr.Var(v)
        }

        val candidates = ArrayList<Expr>(48)
        candidates += Expr.Const(0)
        candidates += Expr.Const(1)
        candidates += Expr.Const(0xFFFFFFFFL)
        for (a in vExprs) {
            candidates += a
            candidates += Expr.Unary(UnaryOp.NOT, a)
            candidates += Expr.Unary(UnaryOp.NEG, a)
            candidates += Expr.Bin(BinOp.ADD, a, Expr.Const(1))
            candidates += Expr.Bin(BinOp.SUB, a, Expr.Const(1))
        }
        if (vExprs.size >= 2) {
            for (i in vExprs.indices) {
                for (j in i + 1 until vExprs.size) {
                    val a = vExprs[i]
                    val b = vExprs[j]
                    candidates += Expr.Bin(BinOp.ADD, a, b)
                    candidates += Expr.Bin(BinOp.SUB, a, b)
                    candidates += Expr.Bin(BinOp.SUB, b, a)
                    candidates += Expr.Bin(BinOp.XOR, a, b)
                    candidates += Expr.Bin(BinOp.AND, a, b)
                    candidates += Expr.Bin(BinOp.OR, a, b)
                    candidates += Expr.Bin(BinOp.MUL, a, b)
                    candidates += Expr.Unary(UnaryOp.NOT, Expr.Bin(BinOp.XOR, a, b))
                    candidates += Expr.Unary(UnaryOp.NOT, Expr.Bin(BinOp.AND, a, b))
                    candidates += Expr.Unary(UnaryOp.NOT, Expr.Bin(BinOp.OR, a, b))
                }
            }
        }
        if (vExprs.size == 3) {
            val a = vExprs[0]
            val b = vExprs[1]
            val c = vExprs[2]
            candidates += Expr.Bin(BinOp.ADD, Expr.Bin(BinOp.ADD, a, b), c)
            candidates += Expr.Bin(BinOp.XOR, Expr.Bin(BinOp.XOR, a, b), c)
            candidates += Expr.Bin(BinOp.OR, Expr.Bin(BinOp.AND, a, b), c)
            candidates += Expr.Bin(BinOp.ADD, Expr.Bin(BinOp.XOR, a, b), c)
        }

        for (cand in candidates) {
            var matched = true
            for (i in envs.indices) {
                if (cand.eval32(envs[i]) != targetVals[i]) {
                    matched = false
                    break
                }
            }
            if (matched) return cand
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Basic Block CFG & Multi-Pass Deobfuscation Pipeline
    // -------------------------------------------------------------------------

    private data class BasicBlock(
        val id: Int,
        val startRva: Long,
        val insns: MutableList<X86Disassembler.DecodedInstruction>,
        var fallthroughRva: Long? = null,
        var jumpTargetRva: Long? = null,
        var jumpCondition: String? = null,
        var isDispatcherHub: Boolean = false,
        var unreachable: Boolean = false,
        val predecessors: LinkedHashSet<Long> = LinkedHashSet(),
        val successors: LinkedHashSet<Long> = LinkedHashSet()
    )

    private sealed interface CondEval {
        data object AlwaysTrue : CondEval
        data object AlwaysFalse : CondEval
        data class Symbolic(val text: String) : CondEval
    }

    // -------------------------------------------------------------------------
    // Precomputed Win32 API Hash Database (FNV-1a / ROR13 / DJB2 for obfusheader/shellcode)
    // -------------------------------------------------------------------------

    private val COMMON_WIN32_APIS = listOf(
        "LoadLibraryA", "LoadLibraryW", "LoadLibraryExA", "LoadLibraryExW",
        "GetProcAddress", "GetModuleHandleA", "GetModuleHandleW", "GetModuleHandleExW",
        "VirtualAlloc", "VirtualAllocEx", "VirtualProtect", "VirtualProtectEx", "VirtualFree",
        "VirtualQuery", "VirtualQueryEx", "HeapAlloc", "HeapCreate", "HeapFree",
        "CreateThread", "CreateRemoteThread", "OpenThread", "ResumeThread", "SuspendThread",
        "GetThreadContext", "SetThreadContext", "OpenProcess", "TerminateProcess", "ExitProcess",
        "ReadProcessMemory", "WriteProcessMemory", "CreateFileA", "CreateFileW", "ReadFile",
        "WriteFile", "CloseHandle", "CreateMutexA", "CreateMutexW", "OpenMutexA",
        "WaitForSingleObject", "Sleep", "GetTickCount", "GetTickCount64", "QueryPerformanceCounter",
        "IsDebuggerPresent", "CheckRemoteDebuggerPresent", "OutputDebugStringA", "OutputDebugStringW",
        "AddVectoredExceptionHandler", "RemoveVectoredExceptionHandler", "SetUnhandledExceptionFilter",
        "NtAllocateVirtualMemory", "NtProtectVirtualMemory", "NtWriteVirtualMemory",
        "NtQueryInformationProcess", "NtSetInformationThread", "NtCreateThreadEx", "LdrLoadDll",
        "LdrGetProcedureAddress", "RtlAllocateHeap", "RtlInitUnicodeString", "RtlCopyMemory",
        "MessageBoxA", "MessageBoxW", "FindWindowA", "FindWindowW", "GetAsyncKeyState",
        "SetWindowsHookExA", "SetWindowsHookExW", "UnhookWindowsHookEx", "CallNextHookEx",
        "EnumWindows", "GetWindowThreadProcessId", "WinHttpOpen", "WinHttpConnect",
        "WinHttpOpenRequest", "WinHttpSendRequest", "WinHttpReceiveResponse", "WinHttpReadData",
        "InternetOpenA", "InternetOpenUrlA", "InternetReadFile", "WSAStartup", "socket",
        "connect", "send", "recv", "closesocket", "RegOpenKeyExA", "RegQueryValueExA",
        "CryptUnprotectData", "BCryptOpenAlgorithmProvider", "BCryptDecrypt",
        "AllocConsole", "FreeConsole", "GetConsoleWindow"
    )

    private val API_HASH_TABLE: Map<Long, String> by lazy {
        val map = HashMap<Long, String>(COMMON_WIN32_APIS.size * 6)
        for (api in COMMON_WIN32_APIS) {
            val fnv32 = fnv1a32(api)
            map.putIfAbsent(fnv32, "$api [FNV-1a]")
            map.putIfAbsent(fnv1a32(api.lowercase(Locale.US)), "$api [FNV-1a lower]")
            map.putIfAbsent(djb2(api), "$api [DJB2]")
            map.putIfAbsent(ror13Ascii(api), "$api [ROR13]")
            map.putIfAbsent(fnv1a64Lower32(api), "$api [FNV-1a-64]")
        }
        map
    }

    private fun fnv1a32(s: String): Long {
        var h = 0x811c9dc5L
        for (ch in s) {
            h = (h xor (ch.code.toLong() and 0xFFL)) and 0xFFFFFFFFL
            h = (h * 0x01000193L) and 0xFFFFFFFFL
        }
        return h
    }

    private fun fnv1a64Lower32(s: String): Long {
        var h = 0xcbf29ce484222325uL
        val prime = 0x100000001b3uL
        for (ch in s) {
            h = h xor ch.code.toULong()
            h *= prime
        }
        return (h.toLong() and 0xFFFFFFFFL)
    }

    private fun djb2(s: String): Long {
        var h = 5381L
        for (ch in s) {
            h = (((h shl 5) + h) + ch.code.toLong()) and 0xFFFFFFFFL
        }
        return h
    }

    private fun ror13Ascii(s: String): Long {
        var h = 0L
        for (ch in s) {
            h = ((h ushr 13) or ((h shl 19) and 0xFFFFFFFFL)) and 0xFFFFFFFFL
            h = (h + (ch.code.toLong() and 0xFFL)) and 0xFFFFFFFFL
        }
        return h
    }

    // -------------------------------------------------------------------------
    // Main Entry Points
    // -------------------------------------------------------------------------

    fun deobfuscateBinary(
        bytes: ByteArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        functions: List<CppControlFlowLifter.DiscoveredFunction>,
        symLookup: Map<Long, String>,
        targetLanguage: CppControlFlowLifter.TargetLanguage,
        maxFunctionsToLift: Int = 22
    ): BinaryDeobfuscationReport {
        val prioritized = functions.sortedWith(
            compareByDescending<CppControlFlowLifter.DiscoveredFunction> {
                when {
                    it.name.startsWith("main.main") -> 100
                    it.hasDebugSymbol && !it.name.startsWith("_") && !it.name.startsWith("runtime.") -> 90
                    it.rva == pe.entryPointRva -> 80
                    it.hasDebugSymbol -> 70
                    it.sizeBytes >= 256 -> 35
                    else -> 10
                }
            }.thenBy { it.rva }
        ).take(maxFunctionsToLift)

        val allTechniques = LinkedHashSet<DetectedTechnique>()
        var totalDispatchers = 0
        var totalPrunedBcf = 0
        var totalMba = 0
        val allRecoveredStrings = LinkedHashSet<String>()
        val allResolvedHashes = LinkedHashMap<Long, String>()

        pe.protectionHints?.let { hints ->
            if (hints.suspectedProtectors.isNotEmpty() || hints.hasHighEntropySections) {
                allTechniques += DetectedTechnique.VM_PACKER
            }
            if (hints.hasSparseIat) {
                allTechniques += DetectedTechnique.PEB_API_HASH
            }
        }

        val liftedFunctions = prioritized.map { fn ->
            val off = pe.rvaToOffset(fn.rva)
            val insns = if (off != null) {
                X86Disassembler.disassembleRange(
                    bytes = bytes,
                    startOffset = off,
                    startRva = fn.rva,
                    maxBytes = fn.sizeBytes.coerceIn(64, 6144),
                    is64Bit = pe.is64Bit,
                    maxInstructions = 850
                )
            } else emptyList()

            val df = deobfuscateFunction(fn, insns, pe, symLookup, targetLanguage)
            allTechniques += df.detectedTechniques
            if (df.cffFlattenedRemoved) totalDispatchers++
            totalPrunedBcf += df.bcfPrunedCount
            totalMba += df.mbaSimplifiedCount
            allRecoveredStrings += df.recoveredStrings
            allResolvedHashes.putAll(df.resolvedHashes)
            df
        }

        val suspected = buildList {
            pe.protectionHints?.suspectedProtectors?.forEach { add(it) }
            if (DetectedTechnique.CFF in allTechniques && DetectedTechnique.MBA in allTechniques) {
                add("OLLVM / Pluto-Obfuscator / Polaris-Obfuscator (CFF + MBA)")
            } else if (DetectedTechnique.CFF in allTechniques) {
                add("OLLVM / Hikari Control-Flow Flattening")
            } else if (DetectedTechnique.MBA in allTechniques) {
                add("Mixed Boolean Arithmetic (Pluto / Polaris / LLVM-MBA)")
            }
            if (DetectedTechnique.STRING_ENCRYPT in allTechniques) {
                add("Inline Stack/XMM String Encryption (xorstr / obfusheader.h)")
            }
            if (DetectedTechnique.PEB_API_HASH in allTechniques) {
                add("Dynamic PEB API Resolution (obfusheader.h / custom loader)")
            }
        }.distinct()

        return BinaryDeobfuscationReport(
            functions = liftedFunctions,
            profile = ObfuscationProfile(
                techniques = allTechniques,
                suspectedObfuscators = suspected,
                dispatcherBlockCount = totalDispatchers,
                prunedBogusBlocks = totalPrunedBcf,
                simplifiedMbaCount = totalMba,
                recoveredStrings = allRecoveredStrings.toList(),
                resolvedApiHashes = allResolvedHashes
            ),
            protectionHints = pe.protectionHints
        )
    }

    fun deobfuscateFunction(
        fn: CppControlFlowLifter.DiscoveredFunction,
        insns: List<X86Disassembler.DecodedInstruction>,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        symLookup: Map<Long, String>,
        lang: CppControlFlowLifter.TargetLanguage
    ): DeobfuscatedFunction {
        if (insns.isEmpty()) {
            return DeobfuscatedFunction(
                function = fn,
                instructions = emptyList(),
                renderedLines = listOf("// [empty body @ 0x${fn.rva.toString(16)}]"),
                blockCount = 0,
                cffFlattenedRemoved = false,
                bcfPrunedCount = 0,
                mbaSimplifiedCount = 0,
                recoveredStrings = emptyList(),
                resolvedHashes = emptyMap(),
                detectedTechniques = emptySet()
            )
        }

        val detected = LinkedHashSet<DetectedTechnique>()
        val resolvedHashes = LinkedHashMap<Long, String>()

        // Detect PEB walks, FNV/ROR13 constants, indirect branches, and recover stack/XMM strings
        detectSignalsAndHashes(insns, detected, resolvedHashes)
        val recoveredStrings = recoverStackAndXmmStrings(insns)
        if (recoveredStrings.isNotEmpty()) {
            detected += DetectedTechnique.STRING_ENCRYPT
        }

        // Build CFG
        val blocks = buildBasicBlocks(fn.rva, insns)
        val blockByRva = blocks.associateBy { it.startRva }.toMutableMap()

        // Pass 1: Constant & expression propagation + MBA simplification + Opaque Predicate pruning
        val mbaStats = intArrayOf(0)
        var bcfPruned = 0
        for (block in blocks) {
            val env = HashMap<String, Expr>()
            var lastCmpLeft: Expr? = null
            var lastCmpRight: Expr? = null
            var isTestSelf = false

            for (i in block.insns.indices) {
                val ins = block.insns[i]
                updateSymbolicEnv(ins, env, mbaStats, pe)
                if (ins.mnemonic == "cmp") {
                    val parts = splitOperands(ins.operands)
                    if (parts.size == 2) {
                        lastCmpLeft = parseOperandExpr(parts[0], env, pe)
                        lastCmpRight = parseOperandExpr(parts[1], env, pe)
                        isTestSelf = false
                    }
                } else if (ins.mnemonic == "test") {
                    val parts = splitOperands(ins.operands)
                    if (parts.size == 2) {
                        val l = parseOperandExpr(parts[0], env, pe)
                        val r = parseOperandExpr(parts[1], env, pe)
                        isTestSelf = (parts[0] == parts[1])
                        lastCmpLeft = if (isTestSelf) l else simplifyExpr(Expr.Bin(BinOp.AND, l, r), mbaStats)
                        lastCmpRight = Expr.Const(0)
                    }
                }
            }

            if (block.jumpTargetRva != null && block.jumpCondition != null) {
                val eval = evaluateOpaqueCondition(block.jumpCondition!!, lastCmpLeft, lastCmpRight, isTestSelf)
                when (eval) {
                    CondEval.AlwaysTrue -> {
                        block.fallthroughRva = null
                        block.jumpCondition = null
                        bcfPruned++
                        detected += DetectedTechnique.BCF
                    }
                    CondEval.AlwaysFalse -> {
                        block.jumpTargetRva = null
                        block.jumpCondition = null
                        bcfPruned++
                        detected += DetectedTechnique.BCF
                    }
                    is CondEval.Symbolic -> Unit
                }
            }
        }
        relinkCfgEdges(blocks, blockByRva)

        // Pass 2: Reachability DCE after BCF opaque predicate removal
        if (bcfPruned > 0) {
            bcfPruned += markUnreachableBlocks(fn.rva, blocks, blockByRva)
        }

        // Pass 3: Control Flow Flattening (CFF) Dispatcher Detection & Edge Recovery
        var cffRemoved = false
        val cffResult = detectAndUnflattenCff(blocks, blockByRva)
        if (cffResult.dispatcherFound) {
            cffRemoved = true
            detected += DetectedTechnique.CFF
            relinkCfgEdges(blocks, blockByRva)
            markUnreachableBlocks(fn.rva, blocks, blockByRva)
        }

        val activeBlocks = blocks.filter { !it.unreachable && !it.isDispatcherHub }
        if (mbaStats[0] > 0) detected += DetectedTechnique.MBA

        // Pass 4: Lift cleaned CFG into structured C/C++ / Go / Rust lines
        val bodyLines = renderCleanedCfg(
            fn = fn,
            blocks = activeBlocks,
            pe = pe,
            symLookup = symLookup,
            resolvedHashes = resolvedHashes,
            recoveredStrings = recoveredStrings,
            mbaStats = mbaStats
        )

        if (mbaStats[0] > 0) detected += DetectedTechnique.MBA

        val finalLines = buildList {
            when (lang) {
                CppControlFlowLifter.TargetLanguage.GO -> {
                    add("// RVA 0x${fn.rva.toString(16)} (${insns.size} insns, ${activeBlocks.size} blocks)")
                    val fnName = fn.name.substringAfterLast('.').ifBlank { fn.name }
                    add("func $fnName() any {")
                    bodyLines.take(110).forEach { add(it) }
                    add("}")
                }
                CppControlFlowLifter.TargetLanguage.RUST -> {
                    add("// RVA 0x${fn.rva.toString(16)} (${insns.size} insns, ${activeBlocks.size} blocks)")
                    val fnName = fn.name.substringAfterLast("::").ifBlank { fn.name }
                    add("pub unsafe fn $fnName() -> i64 {")
                    bodyLines.take(110).forEach { add(it) }
                    add("}")
                }
                CppControlFlowLifter.TargetLanguage.CPP -> {
                    val tags = buildList {
                        if (cffRemoved) add("CFF un-flattened")
                        if (bcfPruned > 0) add("BCF -$bcfPruned bogus")
                        if (mbaStats[0] > 0) add("MBA simplified x${mbaStats[0]}")
                        if (recoveredStrings.isNotEmpty()) add("${recoveredStrings.size} decrypted str")
                        if (resolvedHashes.isNotEmpty()) add("${resolvedHashes.size} API hashes")
                    }
                    val tagSuffix = if (tags.isNotEmpty()) " • Deobf: ${tags.joinToString(", ")}" else ""
                    add("// RVA 0x${fn.rva.toString(16)} (${insns.size} insns, ${activeBlocks.size} blocks$tagSuffix)")
                    if (recoveredStrings.isNotEmpty()) {
                        add("// Decrypted strings: ${recoveredStrings.joinToString(" | ") { "\"$it\"" }}")
                    }
                    val header = if (fn.name.contains('(')) fn.name else "int64_t ${fn.name}(int64_t arg1, int64_t arg2)"
                    add("$header {")
                    bodyLines.take(110).forEach { add(it) }
                    add("}")
                }
            }
        }

        return DeobfuscatedFunction(
            function = fn,
            instructions = insns,
            renderedLines = finalLines,
            blockCount = activeBlocks.size,
            cffFlattenedRemoved = cffRemoved,
            bcfPrunedCount = bcfPruned,
            mbaSimplifiedCount = mbaStats[0],
            recoveredStrings = recoveredStrings,
            resolvedHashes = resolvedHashes,
            detectedTechniques = detected
        )
    }

    private fun detectSignalsAndHashes(
        insns: List<X86Disassembler.DecodedInstruction>,
        detected: MutableSet<DetectedTechnique>,
        resolvedHashes: MutableMap<Long, String>
    ) {
        var aluMixCount = 0
        var hasPebSeg = false
        for (ins in insns) {
            if (ins.isIndirectBranch) {
                detected += DetectedTechnique.INDIRECT_CF
            }
            val opsLower = ins.operands.lowercase(Locale.US)
            if (opsLower.contains("gs:[0x60]") || opsLower.contains("gs:[60]") ||
                opsLower.contains("fs:[0x30]") || opsLower.contains("fs:[30]")
            ) {
                hasPebSeg = true
            }
            if (ins.mnemonic in listOf("xor", "and", "or", "not", "imul", "shl", "shr")) {
                aluMixCount++
            }
            // Check 32-bit hex immediates for FNV-1a prime/offset or precomputed Win32 API hashes
            val immMatch = HEX_IMM_REGEX.findAll(ins.operands)
            for (m in immMatch) {
                val v = m.groupValues[1].toLongOrNull(16)?.let { it and 0xFFFFFFFFL } ?: continue
                if (v == 0x811c9dc5L || v == 0x01000193L) {
                    detected += DetectedTechnique.PEB_API_HASH
                }
                API_HASH_TABLE[v]?.let { apiName ->
                    resolvedHashes[v] = apiName
                    detected += DetectedTechnique.PEB_API_HASH
                }
            }
            if (ins.mnemonic == "ror" && (opsLower.endsWith("0xd") || opsLower.endsWith("13"))) {
                detected += DetectedTechnique.PEB_API_HASH
            }
        }
        if (hasPebSeg) detected += DetectedTechnique.PEB_API_HASH
        if (aluMixCount >= 18) detected += DetectedTechnique.MBA
    }

    /**
     * Micro-emulates stack byte/dword/qword writes + XOR/ADD/SUB key application (e.g. `xorstr`,
     * MSVC / Pluto encrypted stack buffers, `obfusheader.h` constexpr string decryption).
     */
    private fun recoverStackAndXmmStrings(insns: List<X86Disassembler.DecodedInstruction>): List<String> {
        val stackMem = sortedMapOf<Int, Byte>()
        val regVals = HashMap<String, Long>()
        val out = LinkedHashSet<String>()

        fun putIntLE(baseOff: Int, value: Long, byteCount: Int) {
            for (k in 0 until byteCount) {
                stackMem[baseOff + k] = ((value ushr (k * 8)) and 0xFFL).toByte()
            }
        }

        fun xorIntLE(baseOff: Int, mask: Long, byteCount: Int) {
            for (k in 0 until byteCount) {
                val cur = (stackMem[baseOff + k]?.toInt() ?: continue) and 0xFF
                val mByte = ((mask ushr (k * 8)) and 0xFFL).toInt()
                stackMem[baseOff + k] = (cur xor mByte).toByte()
            }
        }

        fun addIntLE(baseOff: Int, delta: Long, byteCount: Int, sub: Boolean) {
            val d = ((delta and 0xFFL) * (if (sub) -1L else 1L)).toInt()
            if (byteCount == 1) {
                val cur = (stackMem[baseOff]?.toInt() ?: return) and 0xFF
                stackMem[baseOff] = ((cur + d) and 0xFF).toByte()
            }
        }

        for (ins in insns) {
            val parts = splitOperands(ins.operands)
            if (parts.size != 2) continue
            val dst = parts[0]
            val src = parts[1]

            if (ins.mnemonic == "mov") {
                val imm = parseImm(src)
                if (imm != null) {
                    if (isSimpleReg(dst)) {
                        regVals[normalizeReg(dst)] = imm
                    } else {
                        val stackOff = parseStackSlotOffset(dst)
                        if (stackOff != null) {
                            val width = if (dst.startsWith("byte ptr")) 1 else if (src.length > 10) 8 else 4
                            putIntLE(stackOff, imm, width)
                        }
                    }
                } else if (isSimpleReg(src)) {
                    val stackOff = parseStackSlotOffset(dst)
                    val rv = regVals[normalizeReg(src)]
                    if (stackOff != null && rv != null) {
                        val width = if (src.length <= 3 && !src.startsWith("r") && src.endsWith("l")) 1 else if (src.startsWith("r")) 8 else 4
                        putIntLE(stackOff, rv, width)
                    }
                }
            } else if (ins.mnemonic == "xor") {
                val imm = parseImm(src)
                val stackOff = parseStackSlotOffset(dst)
                if (imm != null && stackOff != null) {
                    val width = if (dst.startsWith("byte ptr")) 1 else 4
                    xorIntLE(stackOff, imm, width)
                } else if (imm != null && isSimpleReg(dst)) {
                    val cur = regVals[normalizeReg(dst)]
                    if (cur != null) regVals[normalizeReg(dst)] = cur xor imm
                }
            } else if (ins.mnemonic == "add" || ins.mnemonic == "sub") {
                val imm = parseImm(src)
                val stackOff = parseStackSlotOffset(dst)
                if (imm != null && stackOff != null && dst.startsWith("byte ptr")) {
                    addIntLE(stackOff, imm, 1, sub = (ins.mnemonic == "sub"))
                }
            }
        }

        // Scan contiguous runs in stackMem for printable ASCII strings (after decryption)
        if (stackMem.size >= 4) {
            val keys = stackMem.keys.toList()
            val run = ArrayList<Byte>()
            var prev = Int.MIN_VALUE
            fun flushRun() {
                if (run.size >= 4) {
                    // Trim trailing NUL
                    while (run.isNotEmpty() && run.last() == 0.toByte()) run.removeAt(run.lastIndex)
                    if (run.size >= 4 && run.all { (it.toInt() and 0xFF) in 0x20..0x7E }) {
                        out += String(run.toByteArray(), Charsets.UTF_8)
                    }
                }
                run.clear()
            }
            for (k in keys) {
                if (prev != Int.MIN_VALUE && k != prev + 1) {
                    flushRun()
                }
                val b = stackMem[k]!!
                if (b == 0.toByte()) {
                    flushRun()
                } else {
                    run += b
                }
                prev = k
            }
            flushRun()
        }
        return out.toList()
    }

    private fun buildBasicBlocks(
        fnStartRva: Long,
        insns: List<X86Disassembler.DecodedInstruction>
    ): MutableList<BasicBlock> {
        val leaders = sortedSetOf(fnStartRva)
        val validRvas = insns.map { it.rva }.toHashSet()
        for (i in insns.indices) {
            val ins = insns[i]
            if (ins.flowKind == X86Disassembler.FlowKind.CONDITIONAL_JUMP ||
                ins.flowKind == X86Disassembler.FlowKind.UNCONDITIONAL_JUMP
            ) {
                ins.targetRva?.let { if (it in validRvas) leaders += it }
                if (i + 1 < insns.size) leaders += insns[i + 1].rva
            } else if (ins.flowKind == X86Disassembler.FlowKind.RETURN && i + 1 < insns.size) {
                leaders += insns[i + 1].rva
            }
        }

        val blocks = ArrayList<BasicBlock>()
        var currentInsns = ArrayList<X86Disassembler.DecodedInstruction>()
        var currentStart = insns.first().rva

        for (i in insns.indices) {
            val ins = insns[i]
            if (ins.rva != currentStart && ins.rva in leaders && currentInsns.isNotEmpty()) {
                blocks += finalizeBlock(blocks.size, currentStart, currentInsns, ins.rva, validRvas)
                currentInsns = ArrayList()
                currentStart = ins.rva
            }
            currentInsns += ins
        }
        if (currentInsns.isNotEmpty()) {
            blocks += finalizeBlock(blocks.size, currentStart, currentInsns, null, validRvas)
        }
        return blocks
    }

    private fun finalizeBlock(
        id: Int,
        startRva: Long,
        insns: MutableList<X86Disassembler.DecodedInstruction>,
        nextBlockRva: Long?,
        validRvas: Set<Long>
    ): BasicBlock {
        val last = insns.last()
        var fallthrough: Long? = nextBlockRva
        var jumpTgt: Long? = null
        var jumpCond: String? = null

        when (last.flowKind) {
            X86Disassembler.FlowKind.RETURN -> {
                fallthrough = null
            }
            X86Disassembler.FlowKind.UNCONDITIONAL_JUMP -> {
                fallthrough = null
                jumpTgt = last.targetRva?.takeIf { it in validRvas }
            }
            X86Disassembler.FlowKind.CONDITIONAL_JUMP -> {
                jumpTgt = last.targetRva?.takeIf { it in validRvas }
                jumpCond = last.branchCond
            }
            else -> Unit
        }
        return BasicBlock(
            id = id,
            startRva = startRva,
            insns = insns,
            fallthroughRva = fallthrough,
            jumpTargetRva = jumpTgt,
            jumpCondition = jumpCond
        )
    }

    private fun relinkCfgEdges(
        blocks: List<BasicBlock>,
        blockByRva: Map<Long, BasicBlock>
    ) {
        blocks.forEach {
            it.predecessors.clear()
            it.successors.clear()
        }
        for (b in blocks) {
            if (b.unreachable) continue
            b.fallthroughRva?.let { ft ->
                if (ft in blockByRva) {
                    b.successors += ft
                    blockByRva[ft]!!.predecessors += b.startRva
                }
            }
            b.jumpTargetRva?.let { jt ->
                if (jt in blockByRva) {
                    b.successors += jt
                    blockByRva[jt]!!.predecessors += b.startRva
                }
            }
        }
    }

    private fun markUnreachableBlocks(
        entryRva: Long,
        blocks: List<BasicBlock>,
        blockByRva: Map<Long, BasicBlock>
    ): Int {
        val visited = HashSet<Long>()
        val queue = ArrayDeque<Long>()
        queue += entryRva
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (!visited.add(cur)) continue
            val b = blockByRva[cur] ?: continue
            if (b.isDispatcherHub) continue
            b.successors.forEach { s ->
                if (s !in visited) queue += s
            }
        }
        var newlyUnreachable = 0
        for (b in blocks) {
            if (!b.unreachable && !b.isDispatcherHub && b.startRva !in visited) {
                b.unreachable = true
                newlyUnreachable++
            }
        }
        return newlyUnreachable
    }

    // -------------------------------------------------------------------------
    // CFF Un-Flattener (MODeflattener / D-810 Dispatcher Recovery)
    // -------------------------------------------------------------------------

    private data class CffRecoveryResult(
        val dispatcherFound: Boolean,
        val stateVar: String?
    )

    private fun detectAndUnflattenCff(
        blocks: List<BasicBlock>,
        blockByRva: MutableMap<Long, BasicBlock>
    ): CffRecoveryResult {
        // Identify candidate dispatcher backbone blocks: small blocks ending in `cmp stateVar, imm32; jz/je caseBlock`
        val dispatchMap = LinkedHashMap<Long, Long>() // stateConst -> caseBlockRva
        val dispatcherBlocks = LinkedHashSet<BasicBlock>()
        var stateVar: String? = null

        for (b in blocks) {
            if (b.unreachable) continue
            if (b.insns.size !in 2..5) continue
            val cmp = b.insns.lastOrNull { it.mnemonic == "cmp" } ?: continue
            val last = b.insns.last()
            if (last.flowKind != X86Disassembler.FlowKind.CONDITIONAL_JUMP) continue
            if (last.branchCond != "z" && last.branchCond != "e") continue
            val parts = splitOperands(cmp.operands)
            if (parts.size != 2) continue
            val stateVal = parseImm(parts[1]) ?: continue
            // OLLVM/Pluto state variables typically use multi-byte randomized constants (or >= 0x100)
            val lhs = normalizeVar(parts[0])
            if (stateVar == null) stateVar = lhs
            if (lhs != stateVar) continue
            val tgt = b.jumpTargetRva ?: continue
            dispatchMap[stateVal] = tgt
            dispatcherBlocks += b
        }

        // Fallback: single switch table loop where a hub has high in-degree (>= 3 back-edges)
        if (dispatchMap.size < 2 || stateVar == null) {
            return CffRecoveryResult(dispatcherFound = false, stateVar = null)
        }

        // Find the head dispatcher block (first in RVA order or highest in-degree among dispatcher chain)
        val hubHead = dispatcherBlocks.maxByOrNull { it.predecessors.size } ?: return CffRecoveryResult(false, null)
        val dispatcherRvas = dispatcherBlocks.map { it.startRva }.toSet()
        // Include any unconditional jump trampolines pointing directly into hubHead (pre-dispatcher)
        val trampolines = blocks.filter { b ->
            b.insns.size <= 2 && b.jumpTargetRva == hubHead.startRva && b.fallthroughRva == null
        }.map { it.startRva }.toSet()
        val allHubRvas = dispatcherRvas + trampolines

        // Reconstruct predecessor-to-case edges: for every non-hub block whose edge goes into hub/dispatcher,
        // inspect writes to `stateVar` (including conditional cmovcc or last constant assignment).
        var rewiredCount = 0
        for (b in blocks) {
            if (b.unreachable || b.startRva in dispatcherRvas) continue
            val pointsIntoHub = (b.jumpTargetRva in allHubRvas) || (b.fallthroughRva in allHubRvas)
            if (!pointsIntoHub) continue

            var assignedState: Long? = null
            var cmovCond: String? = null
            var cmovTrueState: Long? = null
            val tmpRegConsts = HashMap<String, Long>()

            for (ins in b.insns) {
                val parts = splitOperands(ins.operands)
                if (parts.size == 2) {
                    val dstNorm = normalizeVar(parts[0])
                    val srcImm = parseImm(parts[1]) ?: tmpRegConsts[normalizeVar(parts[1])]
                    if (ins.mnemonic == "mov") {
                        if (srcImm != null && isSimpleReg(parts[0])) {
                            tmpRegConsts[dstNorm] = srcImm
                        }
                        if (dstNorm == stateVar && srcImm != null) {
                            assignedState = srcImm
                        }
                    } else if (ins.mnemonic.startsWith("cmov") && dstNorm == stateVar && srcImm != null) {
                        cmovCond = ins.mnemonic.removePrefix("cmov")
                        cmovTrueState = srcImm
                    }
                }
            }

            if (assignedState != null && cmovCond != null && cmovTrueState != null) {
                val tTarget = dispatchMap[cmovTrueState]
                val fTarget = dispatchMap[assignedState]
                if (tTarget != null && fTarget != null) {
                    b.jumpCondition = cmovCond
                    b.jumpTargetRva = tTarget
                    b.fallthroughRva = fTarget
                    rewiredCount++
                }
            } else if (assignedState != null) {
                val nextTarget = dispatchMap[assignedState]
                if (nextTarget != null) {
                    if (b.jumpTargetRva in allHubRvas) {
                        b.jumpTargetRva = nextTarget
                        rewiredCount++
                    } else if (b.fallthroughRva in allHubRvas) {
                        b.fallthroughRva = nextTarget
                        rewiredCount++
                    }
                }
            }
        }

        if (rewiredCount == 0) return CffRecoveryResult(dispatcherFound = false, stateVar = null)

        // Entry pre-dispatcher edge: check if block 0 assigns initial state and falls into hub
        val entry = blockByRva[blocks.first().startRva]
        if (entry != null && (entry.fallthroughRva in allHubRvas || entry.jumpTargetRva in allHubRvas)) {
            for (ins in entry.insns) {
                val parts = splitOperands(ins.operands)
                if (ins.mnemonic == "mov" && parts.size == 2 && normalizeVar(parts[0]) == stateVar) {
                    val initState = parseImm(parts[1])
                    val target = initState?.let { dispatchMap[it] }
                    if (target != null) {
                        if (entry.jumpTargetRva in allHubRvas) entry.jumpTargetRva = target
                        if (entry.fallthroughRva in allHubRvas) entry.fallthroughRva = target
                    }
                }
            }
        }

        // Mark dispatcher switch chain blocks & pure trampolines as eliminated
        dispatcherBlocks.forEach { it.isDispatcherHub = true }
        blocks.filter { it.startRva in trampolines && it.insns.size == 1 }.forEach { it.isDispatcherHub = true }
        return CffRecoveryResult(dispatcherFound = true, stateVar = stateVar)
    }

    // -------------------------------------------------------------------------
    // Symbolic Env, Opaque Predicate Evaluation & Cleaned AST/C++ Rendering
    // -------------------------------------------------------------------------

    private fun updateSymbolicEnv(
        ins: X86Disassembler.DecodedInstruction,
        env: MutableMap<String, Expr>,
        mbaStats: IntArray,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ) {
        val parts = splitOperands(ins.operands)
        when (ins.mnemonic) {
            "mov", "movzx", "movsx", "movsxd", "lea" -> {
                if (parts.size == 2) {
                    val dst = normalizeVar(parts[0])
                    if (dst == "rsp" || dst == "rbp" || dst == "esp" || dst == "ebp") return
                    val srcExpr = if (ins.mnemonic == "lea") {
                        parseLeaExpr(parts[1], env)
                    } else {
                        parseOperandExpr(parts[1], env, pe)
                    }
                    env[dst] = simplifyExpr(srcExpr, mbaStats)
                }
            }
            "xor" -> {
                if (parts.size == 2) {
                    val dst = normalizeVar(parts[0])
                    if (parts[0] == parts[1]) {
                        env[dst] = Expr.Const(0)
                    } else {
                        val l = parseOperandExpr(parts[0], env, pe)
                        val r = parseOperandExpr(parts[1], env, pe)
                        env[dst] = simplifyExpr(Expr.Bin(BinOp.XOR, l, r), mbaStats)
                    }
                }
            }
            "add", "sub", "and", "or", "shl", "shr" -> {
                if (parts.size == 2) {
                    val dst = normalizeVar(parts[0])
                    if (dst == "rsp" || dst == "esp") return
                    val op = when (ins.mnemonic) {
                        "add" -> BinOp.ADD
                        "sub" -> BinOp.SUB
                        "and" -> BinOp.AND
                        "or" -> BinOp.OR
                        "shl" -> BinOp.SHL
                        else -> BinOp.SHR
                    }
                    val l = parseOperandExpr(parts[0], env, pe)
                    val r = parseOperandExpr(parts[1], env, pe)
                    env[dst] = simplifyExpr(Expr.Bin(op, l, r), mbaStats)
                }
            }
            "imul" -> {
                if (parts.size == 2) {
                    val dst = normalizeVar(parts[0])
                    val l = parseOperandExpr(parts[0], env, pe)
                    val r = parseOperandExpr(parts[1], env, pe)
                    env[dst] = simplifyExpr(Expr.Bin(BinOp.MUL, l, r), mbaStats)
                } else if (parts.size == 3) {
                    val dst = normalizeVar(parts[0])
                    val l = parseOperandExpr(parts[1], env, pe)
                    val r = parseOperandExpr(parts[2], env, pe)
                    env[dst] = simplifyExpr(Expr.Bin(BinOp.MUL, l, r), mbaStats)
                }
            }
            "not", "neg" -> {
                if (parts.size == 1) {
                    val dst = normalizeVar(parts[0])
                    val inner = parseOperandExpr(parts[0], env, pe)
                    val op = if (ins.mnemonic == "not") UnaryOp.NOT else UnaryOp.NEG
                    env[dst] = simplifyExpr(Expr.Unary(op, inner), mbaStats)
                }
            }
        }
    }

    private fun evaluateOpaqueCondition(
        cond: String,
        left: Expr?,
        right: Expr?,
        isTestSelf: Boolean
    ): CondEval {
        if (left == null || right == null) return CondEval.Symbolic(cond)

        // Constant comparison folding
        if (left is Expr.Const && right is Expr.Const) {
            val l = left.u32
            val r = right.u32
            val truth = when (cond) {
                "z", "e" -> l == r
                "nz", "ne" -> l != r
                "b", "c" -> l < r
                "ae", "nc" -> l >= r
                "be" -> l <= r
                "a" -> l > r
                "l" -> l.toInt() < r.toInt()
                "ge" -> l.toInt() >= r.toInt()
                "le" -> l.toInt() <= r.toInt()
                "g" -> l.toInt() > r.toInt()
                else -> return CondEval.Symbolic(cond)
            }
            return if (truth) CondEval.AlwaysTrue else CondEval.AlwaysFalse
        }

        // Same expression comparison: cmp X, X
        if (!isTestSelf && left == right) {
            return when (cond) {
                "z", "e", "ae", "be", "ge", "le" -> CondEval.AlwaysTrue
                "nz", "ne", "b", "a", "l", "g" -> CondEval.AlwaysFalse
                else -> CondEval.Symbolic(cond)
            }
        }

        // BCF OLLVM number-theoretic opaque predicate: (x * (x - 1)) & 1 == 0
        if (right is Expr.Const && right.u32 == 0L && isConsecutiveProductOddCheck(left)) {
            return when (cond) {
                "z", "e" -> CondEval.AlwaysTrue
                "nz", "ne" -> CondEval.AlwaysFalse
                else -> CondEval.Symbolic(cond)
            }
        }

        // BCF (x | oddConst) != 0 -> Always non-zero
        if (right is Expr.Const && right.u32 == 0L && left is Expr.Bin && left.op == BinOp.OR &&
            ((left.right is Expr.Const && (left.right.u32 and 1L) != 0L) ||
                (left.left is Expr.Const && (left.left.u32 and 1L) != 0L))
        ) {
            return when (cond) {
                "nz", "ne" -> CondEval.AlwaysTrue
                "z", "e" -> CondEval.AlwaysFalse
                else -> CondEval.Symbolic(cond)
            }
        }

        return CondEval.Symbolic(cond)
    }

    private fun isConsecutiveProductOddCheck(e: Expr): Boolean {
        // Matches ((x * (x - 1)) & 1) or (((x - 1) * x) & 1)
        if (e is Expr.Bin && e.op == BinOp.AND) {
            val inner = if (e.right is Expr.Const && e.right.u32 == 1L) e.left
            else if (e.left is Expr.Const && e.left.u32 == 1L) e.right
            else return false
            if (inner is Expr.Bin && inner.op == BinOp.MUL) {
                val a = inner.left
                val b = inner.right
                if (b is Expr.Bin && b.op == BinOp.SUB && b.right is Expr.Const && b.right.u32 == 1L && b.left == a) return true
                if (a is Expr.Bin && a.op == BinOp.SUB && a.right is Expr.Const && a.right.u32 == 1L && a.left == b) return true
            }
        }
        return false
    }

    private fun renderCleanedCfg(
        fn: CppControlFlowLifter.DiscoveredFunction,
        blocks: List<BasicBlock>,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        symLookup: Map<Long, String>,
        resolvedHashes: Map<Long, String>,
        recoveredStrings: List<String>,
        mbaStats: IntArray
    ): List<String> {
        val out = ArrayList<String>()
        val targetBlockRvas = HashSet<Long>()
        val backEdgeTargets = HashSet<Long>()
        blocks.forEach { b ->
            b.jumpTargetRva?.let { tgt ->
                targetBlockRvas += tgt
                if (tgt <= b.startRva) backEdgeTargets += tgt
            }
            if (b.jumpTargetRva != null && b.fallthroughRva != null) {
                targetBlockRvas += b.fallthroughRva!!
            }
        }

        val argState = LinkedHashMap<String, String>()
        var strIdx = 0
        var lastCmpText = "cond"

        for ((bIdx, b) in blocks.withIndex()) {
            if (b.startRva in backEdgeTargets) {
                out += "    // loop_head @ 0x${b.startRva.toString(16)}"
            }
            if (b.startRva != fn.rva && b.startRva in targetBlockRvas) {
                out += "loc_${b.startRva.toString(16)}:"
            }

            val env = HashMap<String, Expr>()
            for (ins in b.insns) {
                if (ins.flowKind == X86Disassembler.FlowKind.CONDITIONAL_JUMP ||
                    ins.flowKind == X86Disassembler.FlowKind.UNCONDITIONAL_JUMP
                ) {
                    continue // Handled explicitly via CFG edges below
                }

                when (ins.flowKind) {
                    X86Disassembler.FlowKind.CALL -> {
                        val targetName = ins.targetRva?.let { symLookup[it] }
                            ?: ins.targetRva?.let { "sub_${it.toString(16)}" }
                            ?: resolveIndirectCallTarget(ins.operands, env, symLookup, resolvedHashes)
                        val callArgs = listOfNotNull(
                            argState["rcx"] ?: argState["ecx"],
                            argState["rdx"] ?: argState["edx"],
                            argState["r8"] ?: argState["r8d"],
                            argState["r9"] ?: argState["r9d"]
                        ).joinToString(", ")
                        argState.clear()
                        val cleanCall = targetName.replace('!', '_')
                        out += "    rax = $cleanCall($callArgs);"
                    }
                    X86Disassembler.FlowKind.RETURN -> {
                        val retExpr = env["rax"]?.render() ?: "rax"
                        out += "    return $retExpr;"
                    }
                    else -> {
                        val stmt = liftDeobfInsn(ins, pe, env, argState, resolvedHashes, mbaStats)
                        if (stmt != null) {
                            if (stmt.startsWith("CMP:")) {
                                lastCmpText = stmt.removePrefix("CMP:")
                            } else {
                                // Attach decrypted stack string hint once near stack decryption ops
                                val hint = if (strIdx < recoveredStrings.size &&
                                    (ins.mnemonic == "xor" || ins.mnemonic == "pxor" || ins.mnemonic == "mov") &&
                                    ins.operands.contains("[r")
                                ) {
                                    " /* decrypted str: \"${recoveredStrings[strIdx++]}\" */"
                                } else ""
                                out += "    $stmt$hint"
                            }
                        }
                    }
                }
            }

            // Emit block outgoing edge cleanly
            val nextSequentialRva = blocks.getOrNull(bIdx + 1)?.startRva
            val jt = b.jumpTargetRva
            val ft = b.fallthroughRva
            val cond = b.jumpCondition

            if (jt != null && cond != null) {
                val condRendered = formatCondition(lastCmpText, cond)
                if (ft != null && ft != nextSequentialRva) {
                    out += "    if ($condRendered) goto loc_${jt.toString(16)}; else goto loc_${ft.toString(16)};"
                } else {
                    out += "    if ($condRendered) goto loc_${jt.toString(16)};"
                }
            } else if (jt != null && b.insns.lastOrNull()?.flowKind == X86Disassembler.FlowKind.UNCONDITIONAL_JUMP) {
                if (jt != nextSequentialRva) {
                    if (blocks.any { it.startRva == jt }) {
                        out += "    goto loc_${jt.toString(16)};"
                    } else {
                        val tailTarget = symLookup[jt] ?: "sub_${jt.toString(16)}"
                        out += "    return $tailTarget(); // tail call"
                    }
                }
            } else if (ft != null && ft != nextSequentialRva) {
                out += "    goto loc_${ft.toString(16)};"
            } else if (b.insns.lastOrNull()?.isIndirectBranch == true) {
                val lastOp = b.insns.last().operands
                val resolved = env[normalizeVar(lastOp)]?.render() ?: lastOp
                out += "    return ((fn_t)$resolved)(); // indirect branch"
            }
        }
        return out
    }

    private fun resolveIndirectCallTarget(
        operands: String,
        env: Map<String, Expr>,
        symLookup: Map<Long, String>,
        resolvedHashes: Map<Long, String>
    ): String {
        val norm = normalizeVar(operands)
        val tracked = env[norm]
        if (tracked is Expr.Const) {
            val h = resolvedHashes[tracked.u32]
            if (h != null) return "resolved_api_${h.substringBefore(' ')}"
            symLookup[tracked.value]?.let { return it }
        }
        return operands
    }

    private fun liftDeobfInsn(
        ins: X86Disassembler.DecodedInstruction,
        pe: PeBinaryAnalyzer.PeBinaryInfo,
        env: MutableMap<String, Expr>,
        argState: MutableMap<String, String>,
        resolvedHashes: Map<Long, String>,
        mbaStats: IntArray
    ): String? {
        val parts = splitOperands(ins.operands)
        val dst = parts.getOrNull(0).orEmpty()
        val src = parts.getOrNull(1).orEmpty()
        val resolvedStr = ins.memDispRva?.let { pe.stringsByRva[it] }?.let { "\"$it\"" }

        // First update symbolic state
        val beforeExpr = if (parts.isNotEmpty()) env[normalizeVar(dst)] else null
        updateSymbolicEnv(ins, env, mbaStats, pe)
        val afterExpr = if (parts.isNotEmpty()) env[normalizeVar(dst)] else null

        // Annotate PEB walks explicitly
        if (ins.operands.lowercase(Locale.US).contains("gs:[0x60]") ||
            ins.operands.lowercase(Locale.US).contains("fs:[0x30]")
        ) {
            return "$dst = NtCurrentPeb(); // PEB walk ($src)"
        }

        // Annotate API hash constants if seen in operand
        val imm = parseImm(src)
        val hashHint = imm?.let { resolvedHashes[it and 0xFFFFFFFFL] }?.let { " /* hash->$it */" }.orEmpty()

        return when (ins.mnemonic) {
            "push", "pop", "nop", "int3", "leave" -> null
            "lea" -> {
                val rhs = resolvedStr ?: afterExpr?.render() ?: "&$src"
                if (isWin64ArgReg(dst)) {
                    argState[dst] = rhs
                    null
                } else {
                    "$dst = $rhs;"
                }
            }
            "mov", "movzx", "movsx", "movsxd" -> {
                val normDst = normalizeVar(dst)
                if (normDst == "rsp" || normDst == "rbp" || normDst == "esp" || normDst == "ebp") return null
                val rhs = resolvedStr ?: afterExpr?.render() ?: src
                if (isWin64ArgReg(dst)) {
                    argState[dst] = rhs + hashHint
                    null
                } else {
                    "$dst = $rhs;$hashHint"
                }
            }
            "xor" -> {
                if (dst == src && dst.isNotEmpty()) {
                    if (isWin64ArgReg(dst)) {
                        argState[dst] = "0"
                        null
                    } else "$dst = 0;"
                } else {
                    val rhs = afterExpr?.takeIf { it != beforeExpr }?.render()
                    if (rhs != null) "$dst = $rhs;$hashHint" else "$dst ^= $src;$hashHint"
                }
            }
            "add", "sub", "and", "or", "shl", "shr", "imul" -> {
                val normDst = normalizeVar(dst)
                if (normDst == "rsp" || normDst == "esp") return null
                val simplified = afterExpr?.render()
                val sym = when (ins.mnemonic) {
                    "add" -> "+="
                    "sub" -> "-="
                    "and" -> "&="
                    "or" -> "|="
                    "shl" -> "<<="
                    "shr" -> ">>="
                    else -> "*="
                }
                if (simplified != null && afterExpr is Expr.Bin && afterExpr.nodeCount() <= 5) {
                    "$dst = $simplified;$hashHint"
                } else {
                    "$dst $sym $src;$hashHint"
                }
            }
            "not", "neg" -> {
                val op = if (ins.mnemonic == "not") "~" else "-"
                "$dst = $op$dst;"
            }
            "pxor", "xorps", "paddb", "psubb", "movdqa", "movdqu" -> {
                "$dst = ${ins.mnemonic}($dst, $src); // SIMD string/crypto op"
            }
            "cmp" -> {
                val l = parseOperandExpr(dst, env, pe).render()
                val r = parseOperandExpr(src, env, pe).render()
                "CMP:($l, $r)$hashHint"
            }
            "test" -> {
                val l = parseOperandExpr(dst, env, pe).render()
                if (dst == src) "CMP:($l, 0)" else "CMP:(($l & ${parseOperandExpr(src, env, pe).render()}), 0)"
            }
            else -> null
        }
    }

    private fun formatCondition(cmpText: String, cc: String): String {
        val op = when (cc) {
            "z", "e" -> "=="
            "nz", "ne" -> "!="
            "b", "c" -> "<"
            "ae", "nc" -> ">="
            "be" -> "<="
            "a" -> ">"
            "l" -> "<"
            "ge" -> ">="
            "le" -> "<="
            "g" -> ">"
            else -> "== /* $cc */"
        }
        val clean = cmpText.removePrefix("(").substringBeforeLast(")")
        val parts = clean.split(',').map { it.trim() }
        if (parts.size == 2) {
            val l = parts[0]
            val r = parts[1]
            return if (op == "!=" && r == "0") "$l != 0" else "$l $op $r"
        }
        return "$cmpText /* j$cc */"
    }

    // -------------------------------------------------------------------------
    // Parsing & Register Normalization Helpers
    // -------------------------------------------------------------------------

    private val HEX_IMM_REGEX = Regex("""0x([0-9a-fA-F]+)""")
    private val STACK_SLOT_REGEX = Regex("""(?:\[)(?:rbp|rsp|ebp|esp)([+-]0x[0-9a-fA-F]+)?\]""")

    private val REG_ALIAS = mapOf(
        "rax" to "rax", "eax" to "rax", "ax" to "rax", "al" to "rax",
        "rcx" to "rcx", "ecx" to "rcx", "cx" to "rcx", "cl" to "rcx",
        "rdx" to "rdx", "edx" to "rdx", "dx" to "rdx", "dl" to "rdx",
        "rbx" to "rbx", "ebx" to "rbx", "bx" to "rbx", "bl" to "rbx",
        "rsp" to "rsp", "esp" to "rsp", "rbp" to "rbp", "ebp" to "rbp",
        "rsi" to "rsi", "esi" to "rsi", "sil" to "rsi",
        "rdi" to "rdi", "edi" to "rdi", "dil" to "rdi",
        "r8" to "r8", "r8d" to "r8", "r8w" to "r8", "r8b" to "r8",
        "r9" to "r9", "r9d" to "r9", "r9w" to "r9", "r9b" to "r9",
        "r10" to "r10", "r10d" to "r10", "r10b" to "r10",
        "r11" to "r11", "r11d" to "r11", "r11b" to "r11",
        "r12" to "r12", "r12d" to "r12", "r12b" to "r12",
        "r13" to "r13", "r13d" to "r13", "r13b" to "r13",
        "r14" to "r14", "r14d" to "r14", "r14b" to "r14",
        "r15" to "r15", "r15d" to "r15", "r15b" to "r15"
    )

    private fun isSimpleReg(tok: String): Boolean = tok.trim().lowercase(Locale.US) in REG_ALIAS

    private fun normalizeReg(tok: String): String = REG_ALIAS[tok.trim().lowercase(Locale.US)] ?: tok.trim()

    private fun normalizeVar(tok: String): String {
        val t = tok.trim().removePrefix("byte ptr ").trim()
        return REG_ALIAS[t.lowercase(Locale.US)] ?: t
    }

    private fun isWin64ArgReg(reg: String): Boolean =
        reg in setOf("rcx", "ecx", "rdx", "edx", "r8", "r8d", "r9", "r9d")

    private fun splitOperands(ops: String): List<String> =
        ops.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private fun parseImm(tok: String): Long? {
        val t = tok.trim()
        if (t.isEmpty()) return null
        val neg = t.startsWith("-")
        val body = if (neg || t.startsWith("+")) t.substring(1).trim() else t
        val raw = when {
            body.startsWith("0x", ignoreCase = true) -> body.substring(2).toULongOrNull(16)?.toLong()
            body.all { it.isDigit() } -> body.toLongOrNull()
            else -> null
        } ?: return null
        return if (neg) -raw else raw
    }

    private fun parseStackSlotOffset(op: String): Int? {
        val m = STACK_SLOT_REGEX.find(op.lowercase(Locale.US)) ?: return null
        val disp = m.groupValues[1]
        if (disp.isEmpty()) return 0
        return parseImm(disp)?.toInt()
    }

    private fun parseOperandExpr(
        op: String,
        env: Map<String, Expr>,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ): Expr {
        val t = op.trim()
        parseImm(t)?.let { return Expr.Const(it) }
        val norm = normalizeVar(t)
        env[norm]?.let { return it }
        if (t.startsWith("[") && t.endsWith("]")) {
            val inner = t.substring(1, t.length - 1)
            return Expr.Mem(inner)
        }
        return Expr.Var(norm)
    }

    private fun parseLeaExpr(op: String, env: Map<String, Expr>): Expr {
        val t = op.trim().removePrefix("[").removeSuffix("]").trim()
        val plusIdx = t.indexOf('+')
        if (plusIdx > 0) {
            val base = parseOperandExpr(t.substring(0, plusIdx), env, PeBinaryAnalyzer.PeBinaryInfo(false, true, false, 0, "", 0L, 0L, emptyList(), emptyList(), emptyList(), null, emptyList(), emptyMap(), false))
            val off = parseImm(t.substring(plusIdx + 1))
            if (off != null) return Expr.Bin(BinOp.ADD, base, Expr.Const(off))
        }
        return Expr.Var("&$t")
    }
}
