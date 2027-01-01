package com.example.core.engine.backends

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.Annotation
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ThreeRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.formats.ArrayPayload
import com.android.tools.smali.dexlib2.iface.instruction.formats.PackedSwitchPayload
import com.android.tools.smali.dexlib2.iface.instruction.formats.SparseSwitchPayload
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.EncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
import com.example.core.engine.DexBinaryParser
import java.lang.reflect.Modifier
import java.util.EnumMap
import java.util.TreeSet

/**
 * High-speed, zero-JADX direct DEX-to-Java source reconstructor.
 * - Parses dexlib2 ClassDef in < 0.5ms with zero AST memory bloat.
 * - Recovers package, collision-free imports, class/interface/enum headers, annotations,
 *   fields, constructors, typed branch conditions, structured if/else blocks, and
 *   branch-safe register tracking directly from Dalvik bytecode.
 */
object FastJavaDecompiler {

    private data class RegSnapshot(
        val names: HashMap<Int, String>,
        val types: HashMap<Int, String>
    )

    private sealed class BlockFrame(val endOffset: Int) {
        class IfBlock(endOffset: Int) : BlockFrame(endOffset)
        class ElseBlock(endOffset: Int) : BlockFrame(endOffset)
    }

    fun decompileClass(classDef: ClassDef, binaryName: String): String {
        val pkg = binaryName.substringBeforeLast('.', "")
        val simpleName = binaryName.substringAfterLast('.')
        val rawImports = TreeSet<String>()

        // 1. Collect candidate imports across class signatures, fields, and methods
        collectImports(classDef, rawImports)

        // Exclude java.lang, self, and same-package classes from explicit imports
        val filteredImports = rawImports.filterNot {
            it.startsWith("java.lang.") || it == binaryName || it.substringBeforeLast('.', "") == pkg
        }

        // Detect colliding simple names (common in R8-obfuscated code like ax.c7.b vs ax.q0.b)
        val simpleCounts = HashMap<String, Int>(filteredImports.size * 2)
        for (imp in filteredImports) {
            val s = imp.substringAfterLast('.')
            simpleCounts[s] = (simpleCounts[s] ?: 0) + 1
        }
        val collidingSimpleNames = simpleCounts.filterValues { it > 1 }.keys
        val appImports = filteredImports.filterNot { it.substringAfterLast('.') in collidingSimpleNames }

        val typeFormatter: (String) -> String = { desc ->
            cleanType(desc, collidingSimpleNames, pkg)
        }

        val sb = StringBuilder(2048)
        sb.appendLine("// ByteLab Fast Java Decompiler (Zero-JADX High-Speed Engine)")
        sb.appendLine("// Source: Dalvik bytecode directly reconstructed into clean Java")
        sb.appendLine()

        if (pkg.isNotEmpty()) {
            sb.appendLine("package $pkg;")
            sb.appendLine()
        }

        if (appImports.isNotEmpty()) {
            appImports.forEach { imp -> sb.appendLine("import $imp;") }
            sb.appendLine()
        }

        // 2. Class Annotations
        renderAnnotations(classDef.annotations, sb, indent = "", typeFormatter = typeFormatter)

        // 3. Class Header
        val flags = classDef.accessFlags
        val isInterface = (flags and 0x200) != 0
        val isEnum = (flags and 0x4000) != 0
        val isAnnotation = (flags and 0x2000) != 0

        val accessStr = formatAccess(flags)
        val kindStr = when {
            isAnnotation -> "@interface"
            isInterface -> "interface"
            isEnum -> "enum"
            else -> "class"
        }

        val superType = classDef.superclass
        val extendsStr = if (superType != null && superType != "Ljava/lang/Object;" && !isEnum && !isInterface && !isAnnotation) {
            " extends ${typeFormatter(superType)}"
        } else ""

        val ifaces = classDef.interfaces.filterNot { isEnum && it == "Ljava/lang/Comparable;" }
        val implementsStr = if (ifaces.isNotEmpty() && !isAnnotation) {
            val keyword = if (isInterface) "extends" else "implements"
            " $keyword " + ifaces.joinToString(", ") { typeFormatter(it) }
        } else ""

        sb.appendLine("$accessStr$kindStr $simpleName$extendsStr$implementsStr {")

        // 4. Fields
        val fields = classDef.fields.toList()
        if (fields.isNotEmpty()) {
            sb.appendLine()
            for (f in fields.take(2500)) {
                renderAnnotations(f.annotations, sb, indent = "    ", typeFormatter = typeFormatter)
                val fAccess = formatAccess(f.accessFlags)
                val fType = typeFormatter(f.type)
                val initialVal = formatInitialValue(f.initialValue, typeFormatter)
                val initStr = if (initialVal != null) " = $initialVal" else ""
                sb.appendLine("    $fAccess$fType ${f.name}$initStr;")
            }
            if (fields.size > 2500) {
                sb.appendLine("    // ... ${fields.size - 2500} additional field(s)")
            }
        }

        // 5. Methods & Constructors
        val methods = classDef.methods.toList()
        if (methods.isNotEmpty()) {
            for (m in methods.take(2500)) {
                sb.appendLine()
                renderMethod(m, simpleName, isInterface || isAnnotation, typeFormatter, sb)
            }
            if (methods.size > 2500) {
                sb.appendLine()
                sb.appendLine("    // ... ${methods.size - 2500} additional method(s)")
            }
        }

        sb.appendLine("}")
        return sb.toString()
    }

    private fun renderMethod(
        method: Method,
        enclosingClassSimpleName: String,
        isInterface: Boolean,
        typeFormatter: (String) -> String,
        sb: StringBuilder
    ) {
        val flags = method.accessFlags
        val isConstructor = method.name == "<init>"
        val isStaticInit = method.name == "<clinit>"
        val isAbstract = (flags and Modifier.ABSTRACT) != 0 || isInterface
        val isNative = (flags and Modifier.NATIVE) != 0

        if (isStaticInit) {
            sb.appendLine("    static {")
            val body = decompileMethodBody(method, typeFormatter)
            if (body.isEmpty()) {
                sb.appendLine("        // static initializer")
            } else {
                body.forEach { line -> sb.appendLine("        $line") }
            }
            sb.appendLine("    }")
            return
        }

        renderAnnotations(method.annotations, sb, indent = "    ", typeFormatter = typeFormatter)

        val accessStr = formatAccess(flags)
        val returnTypeStr = if (isConstructor) "" else "${typeFormatter(method.returnType)} "
        val methodName = if (isConstructor) enclosingClassSimpleName else method.name

        val params = method.parameters.mapIndexed { idx, p ->
            val pType = typeFormatter(p.type)
            val pName = p.name ?: "p$idx"
            "$pType $pName"
        }.joinToString(", ")

        val throwsList = extractThrows(method.annotations)
        val throwsStr = if (throwsList.isNotEmpty()) " throws " + throwsList.joinToString(", ") { typeFormatter(it) } else ""

        if (isAbstract || isNative) {
            val suffix = if (isNative) " /* native */;" else ";"
            sb.appendLine("    $accessStr$returnTypeStr$methodName($params)$throwsStr$suffix")
            return
        }

        sb.appendLine("    $accessStr$returnTypeStr$methodName($params)$throwsStr {")
        val bodyLines = decompileMethodBody(method, typeFormatter)
        if (bodyLines.isEmpty()) {
            if (isConstructor) {
                sb.appendLine("        super();")
            } else if (method.returnType == "V") {
                sb.appendLine("        return;")
            } else {
                sb.appendLine("        return ${defaultReturnValue(method.returnType)};")
            }
        } else {
            bodyLines.forEach { line -> sb.appendLine("        $line") }
        }
        sb.appendLine("    }")
    }

    private fun decompileMethodBody(
        method: Method,
        typeFormatter: (String) -> String,
        maxLines: Int = 4000
    ): List<String> {
        val impl = method.implementation ?: return emptyList()
        val instrs = impl.instructions.toList()
        if (instrs.isEmpty()) return emptyList()

        // Compute code-unit offset for every instruction & index payloads (switch tables, fill-array-data)
        val offsets = IntArray(instrs.size)
        var cursorOffset = 0
        val packedPayloads = HashMap<Int, PackedSwitchPayload>()
        val sparsePayloads = HashMap<Int, SparseSwitchPayload>()
        val arrayPayloads = HashMap<Int, ArrayPayload>()
        for (i in instrs.indices) {
            offsets[i] = cursorOffset
            when (val ins = instrs[i]) {
                is PackedSwitchPayload -> packedPayloads[cursorOffset] = ins
                is SparseSwitchPayload -> sparsePayloads[cursorOffset] = ins
                is ArrayPayload -> arrayPayloads[cursorOffset] = ins
            }
            cursorOffset += instrs[i].codeUnits
        }
        val totalCodeUnits = cursorOffset
        val offsetToIndex = HashMap<Int, Int>(instrs.size * 2)
        for (i in instrs.indices) {
            offsetToIndex[offsets[i]] = i
        }

        // Index try/catch handlers so encrypted control-flow blocks stay annotated and recover registers
        val tryStartMap = HashMap<Int, MutableList<Pair<Int, String>>>()
        val catchHandlerMap = HashMap<Int, MutableList<String>>()
        for (tb in impl.tryBlocks) {
            val tryEnd = tb.startCodeAddress + tb.codeUnitCount
            val labels = tb.exceptionHandlers.map { h ->
                val exName = h.exceptionType?.let(typeFormatter) ?: "Throwable"
                catchHandlerMap.getOrPut(h.handlerCodeAddress) { ArrayList() }.add(exName)
                exName
            }.distinct()
            tryStartMap.getOrPut(tb.startCodeAddress) { ArrayList() }
                .add(tryEnd to labels.joinToString(" | "))
        }

        val regs = HashMap<Int, String>(32)
        val regTypes = HashMap<Int, String>(32)
        val totalRegs = impl.registerCount
        initParamRegisters(method, totalRegs, regs, regTypes)

        // Snapshots taken at branch targets so dead early-return branches never clobber live registers
        val snapshots = HashMap<Int, RegSnapshot>(16)
        val openBlocks = ArrayDeque<BlockFrame>()
        val lines = ArrayList<String>(48)

        var lastResult = "tmp"
        var lastResultType = ""
        var varCounter = 0
        var justTerminated = false

        fun indent(): String = "    ".repeat(openBlocks.size)

        fun emitLine(text: String) {
            lines.add(indent() + text)
        }

        fun nextVar(): String {
            varCounter++
            return "var$varCounter"
        }

        fun saveSnapshot(targetOffset: Int) {
            if (targetOffset !in snapshots) {
                snapshots[targetOffset] = RegSnapshot(HashMap(regs), HashMap(regTypes))
            }
        }

        for (tb in impl.tryBlocks) {
            for (h in tb.exceptionHandlers) {
                if (h.handlerCodeAddress == 0) continue
                snapshots.putIfAbsent(h.handlerCodeAddress, RegSnapshot(HashMap(regs), HashMap(regTypes)))
            }
        }

        for (i in instrs.indices) {
            if (lines.size >= maxLines) {
                while (openBlocks.isNotEmpty()) {
                    openBlocks.removeLast()
                    emitLine("}")
                }
                emitLine("// ... (${instrs.size - i} additional opcodes)")
                break
            }

            val curOffset = offsets[i]
            val instr = instrs[i]
            val op = instr.opcode
            val opName = OPCODE_NORMALIZED_NAMES[op] ?: op.name.uppercase().replace('-', '_').replace('/', '_')

            // Restore pre-branch register state when entering a branch target after return/throw/goto
            val snap = snapshots[curOffset]
            if (snap != null && justTerminated) {
                regs.clear()
                regs.putAll(snap.names)
                regTypes.clear()
                regTypes.putAll(snap.types)
            }
            if (snap != null) {
                justTerminated = false
            }

            // Annotate try/catch boundaries and save snapshots at try entry
            tryStartMap[curOffset]?.forEach { (tryEnd, exNames) ->
                for (tb in impl.tryBlocks) {
                    if (tb.startCodeAddress == curOffset) {
                        tb.exceptionHandlers.forEach { h -> saveSnapshot(h.handlerCodeAddress) }
                    }
                }
                emitLine("// try (@0x${curOffset.toString(16)}..@0x${tryEnd.toString(16)}) -> catch ($exNames)")
            }
            catchHandlerMap[curOffset]?.let { exNames ->
                emitLine("// catch (${exNames.joinToString(" | ")}) @0x${curOffset.toString(16)}")
                justTerminated = false
            }

            // Close any structured if/else blocks whose end offset has been reached
            while (openBlocks.isNotEmpty() && openBlocks.last().endOffset <= curOffset) {
                openBlocks.removeLast()
                emitLine("}")
            }

            when {
                op == Opcode.NOP ||
                    op == Opcode.PACKED_SWITCH_PAYLOAD ||
                    op == Opcode.SPARSE_SWITCH_PAYLOAD ||
                    op == Opcode.ARRAY_PAYLOAD -> Unit

                op == Opcode.CONST_STRING || op == Opcode.CONST_STRING_JUMBO -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val str = ((instr as? ReferenceInstruction)?.reference as? StringReference)?.string.orEmpty()
                    val escaped = str.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r").take(4096)
                    regs[reg] = "\"$escaped\""
                    regTypes[reg] = "Ljava/lang/String;"
                }

                op == Opcode.CONST_4 || op == Opcode.CONST_16 || op == Opcode.CONST || op == Opcode.CONST_HIGH16 -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[reg] = if (lit == 0) "0" else lit.toString()
                    regTypes[reg] = "I"
                }

                op == Opcode.CONST_WIDE || op == Opcode.CONST_WIDE_16 || op == Opcode.CONST_WIDE_32 || op == Opcode.CONST_WIDE_HIGH16 -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val lit = (instr as? WideLiteralInstruction)?.wideLiteral ?: 0L
                    regs[reg] = "${lit}L"
                    regTypes[reg] = "J"
                }

                op == Opcode.CONST_CLASS -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val typeRef = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    regs[reg] = "${typeFormatter(typeRef)}.class"
                    regTypes[reg] = "Ljava/lang/Class;"
                }

                opName.startsWith("MOVE_RESULT") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    regs[reg] = lastResult
                    if (lastResultType.isNotEmpty()) regTypes[reg] = lastResultType else regTypes.remove(reg)
                }

                opName.startsWith("MOVE_EXCEPTION") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val exVar = nextVar()
                    regs[reg] = exVar
                    regTypes[reg] = "Ljava/lang/Throwable;"
                }

                opName.startsWith("MOVE") && instr is TwoRegisterInstruction -> {
                    regs[instr.registerA] = regs[instr.registerB] ?: "r${instr.registerB}"
                    val t = regTypes[instr.registerB]
                    if (t != null) regTypes[instr.registerA] = t else regTypes.remove(instr.registerA)
                }

                op == Opcode.NEW_INSTANCE -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val cls = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    regs[reg] = "new ${typeFormatter(cls)}()"
                    regTypes[reg] = cls
                }

                opName.startsWith("NEW_ARRAY") && instr is TwoRegisterInstruction -> {
                    val typeRef = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    val size = regs[instr.registerB] ?: "r${instr.registerB}"
                    val elemType = typeFormatter(typeRef).removeSuffix("[]")
                    regs[instr.registerA] = "new $elemType[$size]"
                    regTypes[instr.registerA] = typeRef
                }

                op == Opcode.FILLED_NEW_ARRAY || op == Opcode.FILLED_NEW_ARRAY_RANGE -> {
                    val typeRef = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    val elemType = typeFormatter(typeRef).removeSuffix("[]")
                    val argRegs = collectInvokeRegisters(instr)
                    val elems = argRegs.joinToString(", ") { r -> regs[r] ?: "r$r" }
                    lastResult = "new $elemType[] { $elems }"
                    lastResultType = typeRef
                }

                op == Opcode.FILL_ARRAY_DATA -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val delta = (instr as? OffsetInstruction)?.codeOffset ?: 0
                    val payload = arrayPayloads[curOffset + delta]
                    val arrName = regs[reg] ?: "r$reg"
                    if (payload != null) {
                        val elems = payload.arrayElements
                        val width = payload.elementWidth
                        val maxShow = 128
                        val preview = elems.take(maxShow).joinToString(", ") { num ->
                            if (width == 8) "${num.toLong()}L" else num.toString()
                        } + if (elems.size > maxShow) ", /* +${elems.size - maxShow} more */" else ""
                        val asciiHint = if (width == 1 && elems.isNotEmpty()) {
                            val ascii = elems.take(96).map { (it.toInt() and 0xFF) }.takeWhile { it in 32..126 }
                            if (ascii.size >= 4 && ascii.size == minOf(elems.size, 96)) {
                                " /* ascii: \"${ascii.map { it.toChar() }.joinToString("").replace("*/", "* /")}\" */"
                            } else ""
                        } else ""
                        val typePrefix = when (width) {
                            1 -> "byte[]"
                            2 -> "short[]"
                            8 -> "long[]"
                            else -> "int[]"
                        }
                        val targetExpr = if (arrName.startsWith("new ")) {
                            val varName = nextVar()
                            emitLine("$typePrefix $varName = { $preview };$asciiHint")
                            regs[reg] = varName
                            regTypes[reg] = "[${when (width) { 1 -> "B"; 2 -> "S"; 8 -> "J"; else -> "I" }}"
                            varName
                        } else {
                            emitLine("$arrName = new ${typePrefix.removeSuffix("[]")}[] { $preview };$asciiHint")
                            arrName
                        }
                        lastResult = targetExpr
                    } else {
                        emitLine("// fill-array-data($arrName, @0x${(curOffset + delta).toString(16)})")
                    }
                }

                op == Opcode.ARRAY_LENGTH && instr is TwoRegisterInstruction -> {
                    val arr = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "$arr.length"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("SGET") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val owner = typeFormatter(field.definingClass)
                    regs[reg] = "$owner.${field.name}"
                    regTypes[reg] = field.type
                }

                opName.startsWith("IGET") && instr is TwoRegisterInstruction -> {
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val obj = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "$obj.${field.name}"
                    regTypes[instr.registerA] = field.type
                }

                opName.startsWith("SPUT") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val owner = typeFormatter(field.definingClass)
                    val value = formatTypedValue(regs[reg] ?: "r$reg", field.type)
                    emitLine("$owner.${field.name} = $value;")
                }

                opName.startsWith("IPUT") && instr is TwoRegisterInstruction -> {
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val obj = regs[instr.registerB] ?: "r${instr.registerB}"
                    val value = formatTypedValue(regs[instr.registerA] ?: "r${instr.registerA}", field.type)
                    emitLine("$obj.${field.name} = $value;")
                }

                opName.startsWith("AGET") && instr is ThreeRegisterInstruction -> {
                    val arr = regs[instr.registerB] ?: "r${instr.registerB}"
                    val idx = regs[instr.registerC] ?: "r${instr.registerC}"
                    regs[instr.registerA] = "$arr[$idx]"
                    val arrType = regTypes[instr.registerB]
                    if (arrType != null && arrType.startsWith("[")) {
                        regTypes[instr.registerA] = arrType.substring(1)
                    } else {
                        regTypes.remove(instr.registerA)
                    }
                }

                opName.startsWith("AGET") && instr is TwoRegisterInstruction -> {
                    val arr = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "$arr[0]"
                    regTypes.remove(instr.registerA)
                }

                opName.startsWith("APUT") && instr is ThreeRegisterInstruction -> {
                    val valStr = regs[instr.registerA] ?: "r${instr.registerA}"
                    val arr = regs[instr.registerB] ?: "r${instr.registerB}"
                    val idx = regs[instr.registerC] ?: "r${instr.registerC}"
                    emitLine("$arr[$idx] = $valStr;")
                }

                opName.startsWith("ADD_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src + $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("RSUB_INT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($lit - $src)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("MUL_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src * $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("DIV_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 1
                    regs[instr.registerA] = "($src / $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("AND_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src & $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("OR_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src | $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("REM_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 1
                    regs[instr.registerA] = "($src % $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("XOR_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    if (lit == 1 && regTypes[instr.registerB] == "Z") {
                        regs[instr.registerA] = "(!$src)"
                        regTypes[instr.registerA] = "Z"
                    } else {
                        regs[instr.registerA] = "($src ^ $lit)"
                        regTypes[instr.registerA] = "I"
                    }
                }

                opName.startsWith("SHL_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src << $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("USHR_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src >>> $lit)"
                    regTypes[instr.registerA] = "I"
                }

                opName.startsWith("SHR_INT_LIT") && instr is TwoRegisterInstruction -> {
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[instr.registerA] = "($src >> $lit)"
                    regTypes[instr.registerA] = "I"
                }

                castResultType(opName) != null && instr is TwoRegisterInstruction -> {
                    val targetDesc = castResultType(opName)!!
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "((${typeFormatter(targetDesc)}) $src)"
                    regTypes[instr.registerA] = targetDesc
                }

                opName.startsWith("CMP") && instr is ThreeRegisterInstruction -> {
                    val b = regs[instr.registerB] ?: "r${instr.registerB}"
                    val c = regs[instr.registerC] ?: "r${instr.registerC}"
                    val fn = when {
                        opName == "CMP_LONG" -> "Long.compare"
                        opName.contains("DOUBLE") -> "Double.compare"
                        else -> "Float.compare"
                    }
                    regs[instr.registerA] = "$fn($b, $c)"
                    regTypes[instr.registerA] = "I"
                }

                isBinaryOp(opName) -> {
                    val symbol = binaryOpSymbol(opName)
                    val outType = binaryOpResultType(opName)
                    if (instr is ThreeRegisterInstruction) {
                        val b = regs[instr.registerB] ?: "r${instr.registerB}"
                        val c = regs[instr.registerC] ?: "r${instr.registerC}"
                        regs[instr.registerA] = "($b $symbol $c)"
                        regTypes[instr.registerA] = outType
                    } else if (instr is TwoRegisterInstruction) {
                        val a = regs[instr.registerA] ?: "r${instr.registerA}"
                        val b = regs[instr.registerB] ?: "r${instr.registerB}"
                        regs[instr.registerA] = "($a $symbol $b)"
                        regTypes[instr.registerA] = outType
                    }
                }

                opName.startsWith("NEG_") && instr is TwoRegisterInstruction -> {
                    val b = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "(-$b)"
                    regTypes[instr.registerA] = regTypes[instr.registerB] ?: "I"
                }

                opName.startsWith("NOT_") && instr is TwoRegisterInstruction -> {
                    val b = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "(~$b)"
                    regTypes[instr.registerA] = regTypes[instr.registerB] ?: "I"
                }

                opName.startsWith("INVOKE_") -> {
                    val mRef = (instr as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    val argRegs = collectInvokeRegisters(instr)
                    val isStatic = opName.contains("STATIC")
                    val isSuper = opName.contains("SUPER")

                    var handledDirectly = false
                    val callExpr: String
                    if (isStatic) {
                        val owner = typeFormatter(mRef.definingClass)
                        val argsText = formatArgList(argRegs, mRef.parameterTypes, regs)
                        callExpr = "$owner.${mRef.name}($argsText)"
                    } else if (isSuper) {
                        val argsText = formatArgList(argRegs.drop(1), mRef.parameterTypes, regs)
                        callExpr = if (mRef.name == "<init>") "super($argsText)" else "super.${mRef.name}($argsText)"
                    } else {
                        val recvReg = argRegs.firstOrNull()
                        val recv = recvReg?.let { regs[it] ?: "r$it" } ?: "this"
                        val argsText = formatArgList(argRegs.drop(1), mRef.parameterTypes, regs)
                        when {
                            mRef.name == "<init>" && recv == "this" && method.name == "<init>" -> {
                                callExpr = if (mRef.definingClass == method.definingClass) {
                                    "this($argsText)"
                                } else {
                                    "super($argsText)"
                                }
                            }
                            mRef.name == "<init>" && recvReg != null -> {
                                val ctorType = typeFormatter(mRef.definingClass)
                                val varName = nextVar()
                                emitLine("$ctorType $varName = new $ctorType($argsText);")
                                regs[recvReg] = varName
                                regTypes[recvReg] = mRef.definingClass
                                lastResult = varName
                                lastResultType = mRef.definingClass
                                handledDirectly = true
                                callExpr = varName
                            }
                            mRef.name == "<init>" -> {
                                val ctorType = typeFormatter(mRef.definingClass)
                                callExpr = "new $ctorType($argsText)"
                            }
                            isFluentAppend(mRef) -> {
                                // Emit fluent StringBuilder/StringBuffer append without useless temp aliases
                                emitLine("$recv.${mRef.name}($argsText);")
                                lastResult = recv
                                lastResultType = mRef.returnType
                                handledDirectly = true
                                callExpr = recv
                            }
                            else -> {
                                callExpr = "$recv.${mRef.name}($argsText)"
                            }
                        }
                    }

                    if (!handledDirectly) {
                        if (mRef.returnType == "V") {
                            emitLine("$callExpr;")
                            lastResult = "void"
                            lastResultType = ""
                        } else {
                            val varName = nextVar()
                            val retType = typeFormatter(mRef.returnType)
                            emitLine("$retType $varName = $callExpr;")
                            lastResult = varName
                            lastResultType = mRef.returnType
                        }
                    }
                }

                opName.startsWith("CHECK_CAST") && instr is TwoRegisterInstruction -> {
                    val typeRef = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    val src = regs[instr.registerA] ?: "r${instr.registerA}"
                    regs[instr.registerA] = "(${typeFormatter(typeRef)}) $src"
                    regTypes[instr.registerA] = typeRef
                }

                opName.startsWith("INSTANCE_OF") && instr is TwoRegisterInstruction -> {
                    val typeRef = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    val src = regs[instr.registerB] ?: "r${instr.registerB}"
                    regs[instr.registerA] = "($src instanceof ${typeFormatter(typeRef)})"
                    regTypes[instr.registerA] = "Z"
                }

                opName.startsWith("IF_") -> {
                    val delta = (instr as? OffsetInstruction)?.codeOffset ?: 0
                    val targetOffset = curOffset + delta
                    saveSnapshot(targetOffset)

                    val isForwardStructured = delta > 0 &&
                        targetOffset <= totalCodeUnits &&
                        targetOffset in offsetToIndex &&
                        openBlocks.size < MAX_NESTED_BLOCKS &&
                        (openBlocks.isEmpty() || targetOffset <= openBlocks.last().endOffset)

                    val cond = buildBranchCondition(opName, instr, regs, regTypes, invert = isForwardStructured)
                    if (isForwardStructured) {
                        emitLine("if ($cond) {")
                        openBlocks.addLast(BlockFrame.IfBlock(targetOffset))
                    } else {
                        val rawCond = buildBranchCondition(opName, instr, regs, regTypes, invert = false)
                        if (delta < 0) {
                            emitLine("if ($rawCond) { continue; }")
                        } else {
                            emitLine("if ($rawCond) { break; }")
                        }
                    }
                }

                op == Opcode.GOTO || op == Opcode.GOTO_16 || op == Opcode.GOTO_32 -> {
                    val delta = (instr as? OffsetInstruction)?.codeOffset ?: 0
                    val targetOffset = curOffset + delta
                    saveSnapshot(targetOffset)

                    val closingIf = openBlocks.lastOrNull()
                    if (closingIf is BlockFrame.IfBlock &&
                        delta > 0 &&
                        targetOffset > closingIf.endOffset &&
                        targetOffset <= totalCodeUnits &&
                        curOffset + instr.codeUnits == closingIf.endOffset
                    ) {
                        openBlocks.removeLast()
                        emitLine("} else {")
                        openBlocks.addLast(BlockFrame.ElseBlock(targetOffset))
                        // Restore pre-if register snapshot for the else branch
                        snapshots[closingIf.endOffset]?.let { elseSnap ->
                            regs.clear()
                            regs.putAll(elseSnap.names)
                            regTypes.clear()
                            regTypes.putAll(elseSnap.types)
                        }
                    } else if (delta < 0) {
                        emitLine("continue;")
                        justTerminated = true
                    } else {
                        justTerminated = true
                    }
                }

                op == Opcode.PACKED_SWITCH || op == Opcode.SPARSE_SWITCH -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA
                    val expr = reg?.let { regs[it] ?: "r$it" } ?: "value"
                    val delta = (instr as? OffsetInstruction)?.codeOffset ?: 0
                    val payloadOff = curOffset + delta
                    val elements = when (op) {
                        Opcode.PACKED_SWITCH -> packedPayloads[payloadOff]?.switchElements
                        else -> sparsePayloads[payloadOff]?.switchElements
                    }
                    if (elements.isNullOrEmpty()) {
                        emitLine("switch ($expr) { /* payload @0x${payloadOff.toString(16)} */ }")
                    } else {
                        emitLine("switch ($expr) {")
                        for (el in elements.take(128)) {
                            val targetOff = curOffset + el.offset
                            saveSnapshot(targetOff)
                            emitLine("    case ${el.key}: /* -> @0x${targetOff.toString(16)} */ break;")
                        }
                        if (elements.size > 128) {
                            emitLine("    // ... +${elements.size - 128} additional switch cases")
                        }
                        saveSnapshot(curOffset + instr.codeUnits)
                        emitLine("    default: break;")
                        emitLine("}")
                    }
                }

                op == Opcode.RETURN_VOID -> {
                    emitLine("return;")
                    justTerminated = true
                }

                opName.startsWith("RETURN") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA
                    val rawVal = reg?.let { regs[it] ?: "r$it" } ?: lastResult
                    val valStr = formatTypedValue(rawVal, method.returnType)
                    emitLine("return $valStr;")
                    justTerminated = true
                }

                op == Opcode.THROW -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA
                    val valStr = reg?.let { regs[it] ?: "r$it" } ?: "ex"
                    emitLine("throw $valStr;")
                    justTerminated = true
                }
            }
        }

        while (openBlocks.isNotEmpty()) {
            openBlocks.removeLast()
            emitLine("}")
        }
        return pruneEmptyElseBlocks(lines)
    }

    private fun pruneEmptyElseBlocks(lines: List<String>): List<String> {
        if (lines.size < 2) return lines
        val out = ArrayList<String>(lines.size)
        var i = 0
        while (i < lines.size) {
            val cur = lines[i]
            val next = lines.getOrNull(i + 1)
            if (next != null && cur.trim() == "} else {" && next.trim() == "}") {
                val indent = cur.substringBefore("}")
                out.add("$indent}")
                i += 2
            } else if (next != null && cur.trimStart().startsWith("if (") && cur.trimEnd().endsWith(") {") && next.trim() == "} else {") {
                val indent = cur.substringBefore("if (")
                val cond = cur.trim().removePrefix("if (").removeSuffix(") {")
                val negated = negateSimpleCondition(cond)
                out.add("${indent}if ($negated) {")
                i += 2
            } else {
                out.add(cur)
                i++
            }
        }
        return out
    }

    private fun negateSimpleCondition(cond: String): String = when {
        " == " in cond -> cond.replaceFirst(" == ", " != ")
        " != " in cond -> cond.replaceFirst(" != ", " == ")
        " < " in cond -> cond.replaceFirst(" < ", " >= ")
        " >= " in cond -> cond.replaceFirst(" >= ", " < ")
        " > " in cond -> cond.replaceFirst(" > ", " <= ")
        " <= " in cond -> cond.replaceFirst(" <= ", " > ")
        cond.startsWith("!") -> cond.removePrefix("!")
        else -> "!($cond)"
    }

    private fun castResultType(opName: String): String? = when (opName) {
        "INT_TO_LONG", "FLOAT_TO_LONG", "DOUBLE_TO_LONG" -> "J"
        "INT_TO_FLOAT", "LONG_TO_FLOAT", "DOUBLE_TO_FLOAT" -> "F"
        "INT_TO_DOUBLE", "LONG_TO_DOUBLE", "FLOAT_TO_DOUBLE" -> "D"
        "LONG_TO_INT", "FLOAT_TO_INT", "DOUBLE_TO_INT" -> "I"
        "INT_TO_BYTE" -> "B"
        "INT_TO_CHAR" -> "C"
        "INT_TO_SHORT" -> "S"
        else -> null
    }

    private fun isFluentAppend(mRef: MethodReference): Boolean =
        mRef.name == "append" &&
            mRef.returnType == mRef.definingClass &&
            (mRef.definingClass == "Ljava/lang/StringBuilder;" || mRef.definingClass == "Ljava/lang/StringBuffer;")

    private fun buildBranchCondition(
        opName: String,
        instr: Instruction,
        regs: Map<Int, String>,
        regTypes: Map<Int, String>,
        invert: Boolean
    ): String {
        return when (instr) {
            is TwoRegisterInstruction -> {
                val a = regs[instr.registerA] ?: "r${instr.registerA}"
                val b = regs[instr.registerB] ?: "r${instr.registerB}"
                val cmp = when {
                    opName.contains("EQ") -> if (invert) "!=" else "=="
                    opName.contains("NE") -> if (invert) "==" else "!="
                    opName.contains("LT") -> if (invert) ">=" else "<"
                    opName.contains("GE") -> if (invert) "<" else ">="
                    opName.contains("GT") -> if (invert) "<=" else ">"
                    opName.contains("LE") -> if (invert) ">" else "<="
                    else -> if (invert) "!=" else "=="
                }
                "$a $cmp $b"
            }
            is OneRegisterInstruction -> {
                val a = regs[instr.registerA] ?: "r${instr.registerA}"
                val type = regTypes[instr.registerA].orEmpty()
                val isBool = type == "Z"
                val isRef = type.startsWith("L") || type.startsWith("[")
                val isPrimitiveNum = type in PRIMITIVE_NUM_TYPES
                when {
                    opName.contains("EQZ") -> when {
                        a == "0" -> if (invert) "false" else "true"
                        a == "1" && (isBool || isPrimitiveNum) -> if (invert) "true" else "false"
                        isBool -> if (invert) a else "!$a"
                        isRef -> if (invert) "$a != null" else "$a == null"
                        isPrimitiveNum -> if (invert) "$a != 0" else "$a == 0"
                        else -> if (invert) "$a != 0" else "$a == 0"
                    }
                    opName.contains("NEZ") -> when {
                        a == "0" -> if (invert) "true" else "false"
                        a == "1" && (isBool || isPrimitiveNum) -> if (invert) "false" else "true"
                        isBool -> if (invert) "!$a" else a
                        isRef -> if (invert) "$a == null" else "$a != null"
                        isPrimitiveNum -> if (invert) "$a == 0" else "$a != 0"
                        else -> if (invert) "$a == 0" else "$a != 0"
                    }
                    opName.contains("LTZ") -> if (invert) "$a >= 0" else "$a < 0"
                    opName.contains("GEZ") -> if (invert) "$a < 0" else "$a >= 0"
                    opName.contains("GTZ") -> if (invert) "$a <= 0" else "$a > 0"
                    opName.contains("LEZ") -> if (invert) "$a > 0" else "$a <= 0"
                    else -> if (invert) "$a == 0" else "$a != 0"
                }
            }
            else -> if (invert) "!condition" else "condition"
        }
    }

    private fun formatArgList(
        argRegs: List<Int>,
        paramTypes: List<CharSequence>,
        regs: Map<Int, String>
    ): String {
        if (paramTypes.isEmpty()) return ""
        val formatted = ArrayList<String>(paramTypes.size)
        var regCursor = 0
        for (p in paramTypes) {
            val pType = p.toString()
            val reg = argRegs.getOrNull(regCursor) ?: break
            val raw = regs[reg] ?: "r$reg"
            formatted.add(formatTypedValue(raw, pType))
            regCursor += if (pType == "J" || pType == "D") 2 else 1
        }
        return formatted.joinToString(", ")
    }

    private fun formatTypedValue(raw: String, typeDesc: String): String {
        return when {
            typeDesc == "Z" && raw == "0" -> "false"
            typeDesc == "Z" && raw == "1" -> "true"
            (typeDesc.startsWith("L") || typeDesc.startsWith("[")) && raw == "0" -> "null"
            else -> raw
        }
    }

    private fun isBinaryOp(opName: String): Boolean =
        opName.startsWith("ADD_") || opName.startsWith("SUB_") || opName.startsWith("MUL_") ||
            opName.startsWith("DIV_") || opName.startsWith("REM_") || opName.startsWith("AND_") ||
            opName.startsWith("OR_") || opName.startsWith("XOR_") || opName.startsWith("SHL_") ||
            opName.startsWith("SHR_") || opName.startsWith("USHR_")

    private fun binaryOpSymbol(opName: String): String = when {
        opName.startsWith("ADD_") -> "+"
        opName.startsWith("SUB_") -> "-"
        opName.startsWith("MUL_") -> "*"
        opName.startsWith("DIV_") -> "/"
        opName.startsWith("REM_") -> "%"
        opName.startsWith("AND_") -> "&"
        opName.startsWith("OR_") -> "|"
        opName.startsWith("XOR_") -> "^"
        opName.startsWith("SHL_") -> "<<"
        opName.startsWith("USHR_") -> ">>>"
        opName.startsWith("SHR_") -> ">>"
        else -> "+"
    }

    private fun binaryOpResultType(opName: String): String = when {
        opName.contains("DOUBLE") -> "D"
        opName.contains("FLOAT") -> "F"
        opName.contains("LONG") -> "J"
        else -> "I"
    }

    private fun collectImports(classDef: ClassDef, out: MutableSet<String>) {
        fun addDesc(desc: String) {
            var d = desc
            while (d.startsWith("[")) d = d.substring(1)
            if (d.startsWith("L") && d.endsWith(";")) {
                val full = DexBinaryParser.descriptorToBinaryName(d)
                if (!full.startsWith("java.lang.") && !full.contains('$')) {
                    out.add(full)
                }
            }
        }

        classDef.superclass?.let { addDesc(it) }
        classDef.interfaces.forEach { addDesc(it) }
        classDef.fields.forEach { addDesc(it.type) }
        classDef.methods.forEach { m ->
            addDesc(m.returnType)
            m.parameters.forEach { addDesc(it.type) }
        }
    }

    private fun renderAnnotations(
        annotations: Set<Annotation>,
        sb: StringBuilder,
        indent: String,
        typeFormatter: (String) -> String
    ) {
        for (a in annotations) {
            val type = a.type
            if (type.startsWith("Ldalvik/annotation/")) continue
            val clean = typeFormatter(type)
            if (a.elements.isEmpty()) {
                sb.appendLine("$indent@$clean")
            } else {
                val elems = a.elements.joinToString(", ") { "${it.name} = ${formatEncodedValue(it.value, typeFormatter)}" }
                sb.appendLine("$indent@$clean($elems)")
            }
        }
    }

    private fun formatEncodedValue(v: EncodedValue, typeFormatter: (String) -> String): String {
        return when (v) {
            is StringEncodedValue -> "\"${v.value.replace("\\", "\\\\").replace("\"", "\\\"")}\""
            is ArrayEncodedValue -> "{" + v.value.joinToString(", ") { formatEncodedValue(it, typeFormatter) } + "}"
            is com.android.tools.smali.dexlib2.iface.value.IntEncodedValue -> v.value.toString()
            is com.android.tools.smali.dexlib2.iface.value.LongEncodedValue -> "${v.value}L"
            is com.android.tools.smali.dexlib2.iface.value.BooleanEncodedValue -> v.value.toString()
            is com.android.tools.smali.dexlib2.iface.value.FloatEncodedValue -> "${v.value}f"
            is com.android.tools.smali.dexlib2.iface.value.DoubleEncodedValue -> "${v.value}d"
            is com.android.tools.smali.dexlib2.iface.value.ShortEncodedValue -> v.value.toString()
            is com.android.tools.smali.dexlib2.iface.value.ByteEncodedValue -> v.value.toString()
            is com.android.tools.smali.dexlib2.iface.value.CharEncodedValue -> "'${v.value}'"
            is com.android.tools.smali.dexlib2.iface.value.NullEncodedValue -> "null"
            is com.android.tools.smali.dexlib2.iface.value.TypeEncodedValue -> "${typeFormatter(v.value)}.class"
            else -> v.toString()
        }
    }

    private fun formatInitialValue(v: EncodedValue?, typeFormatter: (String) -> String): String? {
        if (v == null) return null
        return formatEncodedValue(v, typeFormatter)
    }

    private fun extractThrows(annotations: Set<Annotation>): List<String> {
        val throwsAnn = annotations.firstOrNull { it.type == "Ldalvik/annotation/Throws;" } ?: return emptyList()
        val elem = throwsAnn.elements.firstOrNull { it.name == "value" } ?: return emptyList()
        val arr = elem.value as? ArrayEncodedValue ?: return emptyList()
        return arr.value.mapNotNull { (it as? TypeReference)?.type }
    }

    private fun initParamRegisters(
        method: Method,
        totalRegs: Int,
        regs: MutableMap<Int, String>,
        regTypes: MutableMap<Int, String>
    ) {
        val isStatic = (method.accessFlags and Modifier.STATIC) != 0
        var slots = if (isStatic) 0 else 1
        for (p in method.parameters) {
            slots += if (p.type == "J" || p.type == "D") 2 else 1
        }
        var cursor = (totalRegs - slots).coerceAtLeast(0)
        if (!isStatic) {
            regs[cursor] = "this"
            regTypes[cursor] = method.definingClass
            cursor++
        }
        method.parameters.forEachIndexed { idx, p ->
            regs[cursor] = p.name ?: "p$idx"
            regTypes[cursor] = p.type
            cursor += if (p.type == "J" || p.type == "D") 2 else 1
        }
    }

    private fun collectInvokeRegisters(instr: Instruction): List<Int> {
        return when (instr) {
            is FiveRegisterInstruction -> {
                val c = instr.registerCount
                buildList(c) {
                    if (c >= 1) add(instr.registerC)
                    if (c >= 2) add(instr.registerD)
                    if (c >= 3) add(instr.registerE)
                    if (c >= 4) add(instr.registerF)
                    if (c >= 5) add(instr.registerG)
                }
            }
            is RegisterRangeInstruction -> {
                (0 until instr.registerCount).map { instr.startRegister + it }
            }
            else -> emptyList()
        }
    }

    private fun formatAccess(flags: Int): String {
        val parts = ArrayList<String>(4)
        if (Modifier.isPublic(flags)) parts.add("public")
        else if (Modifier.isPrivate(flags)) parts.add("private")
        else if (Modifier.isProtected(flags)) parts.add("protected")

        if (Modifier.isAbstract(flags) && (flags and 0x200) == 0 && (flags and 0x2000) == 0) parts.add("abstract")
        if (Modifier.isStatic(flags)) parts.add("static")
        if (Modifier.isFinal(flags) && (flags and 0x4000) == 0) parts.add("final")
        return if (parts.isEmpty()) "" else parts.joinToString(" ") + " "
    }

    private fun cleanType(
        desc: String,
        collidingSimpleNames: Set<String> = emptySet(),
        currentPkg: String = ""
    ): String = when (desc) {
        "V" -> "void"
        "Z" -> "boolean"
        "B" -> "byte"
        "S" -> "short"
        "C" -> "char"
        "I" -> "int"
        "J" -> "long"
        "F" -> "float"
        "D" -> "double"
        else -> when {
            desc.startsWith("[") -> cleanType(desc.substring(1), collidingSimpleNames, currentPkg) + "[]"
            desc.startsWith("L") && desc.endsWith(";") -> {
                val binary = DexBinaryParser.descriptorToBinaryName(desc)
                val simple = binary.substringAfterLast('.')
                val pkg = binary.substringBeforeLast('.', "")
                if (simple in collidingSimpleNames && pkg != currentPkg && pkg != "java.lang") {
                    binary
                } else {
                    simple
                }
            }
            else -> desc.substringAfterLast('.')
        }
    }

    private fun defaultReturnValue(desc: String): String = when (desc) {
        "Z" -> "false"
        "B", "S", "C", "I" -> "0"
        "J" -> "0L"
        "F" -> "0.0f"
        "D" -> "0.0d"
        "V" -> ""
        else -> "null"
    }

    private const val MAX_NESTED_BLOCKS = 6
    private val PRIMITIVE_NUM_TYPES = setOf("B", "S", "C", "I", "J", "F", "D")
    private val OPCODE_NORMALIZED_NAMES: EnumMap<Opcode, String> = EnumMap<Opcode, String>(Opcode::class.java).apply {
        for (op in Opcode.entries) {
            put(op, op.name.uppercase().replace('-', '_').replace('/', '_'))
        }
    }
}
