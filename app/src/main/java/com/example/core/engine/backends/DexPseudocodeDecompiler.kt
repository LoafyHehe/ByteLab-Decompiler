package com.example.core.engine.backends

import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.Method
import com.android.tools.smali.dexlib2.iface.instruction.FiveRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.Instruction
import com.android.tools.smali.dexlib2.iface.instruction.NarrowLiteralInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OffsetInstruction
import com.android.tools.smali.dexlib2.iface.instruction.OneRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.ReferenceInstruction
import com.android.tools.smali.dexlib2.iface.instruction.RegisterRangeInstruction
import com.android.tools.smali.dexlib2.iface.instruction.TwoRegisterInstruction
import com.android.tools.smali.dexlib2.iface.instruction.WideLiteralInstruction
import com.android.tools.smali.dexlib2.iface.reference.FieldReference
import com.android.tools.smali.dexlib2.iface.reference.MethodReference
import com.android.tools.smali.dexlib2.iface.reference.StringReference
import com.android.tools.smali.dexlib2.iface.reference.TypeReference
import com.example.core.engine.DexBinaryParser
import java.lang.reflect.Modifier

/**
 * Lightweight, zero-bloat Dalvik opcode-to-pseudocode reconstructor used whenever JADX
 * cannot decompile an obfuscated, oversized, or synthetic method body.
 * Operates strictly on one ClassDef at a time with bounded register state.
 */
object DexPseudocodeDecompiler {

    fun reconstructClass(classDef: ClassDef, binaryName: String): String {
        val pkg = binaryName.substringBeforeLast('.', "")
        val simple = binaryName.substringAfterLast('.')
        return buildString {
            if (pkg.isNotEmpty()) appendLine("package $pkg;\n")
            val mods = formatAccess(classDef.accessFlags)
            val kind = when {
                (classDef.accessFlags and 0x200) != 0 -> "interface"
                (classDef.accessFlags and 0x4000) != 0 -> "enum"
                else -> "class"
            }
            val superCls = classDef.superclass
                ?.takeIf { it != "Ljava/lang/Object;" && kind == "class" }
                ?.let { " extends ${DexBinaryParser.descriptorToBinaryName(it)}" }
                .orEmpty()
            val ifaces = if (classDef.interfaces.isNotEmpty()) {
                " implements " + classDef.interfaces.joinToString(", ") {
                    DexBinaryParser.descriptorToBinaryName(it)
                }
            } else ""

            appendLine("$mods$kind $simple$superCls$ifaces {")
            if (classDef.fields.any()) {
                appendLine()
                classDef.fields.take(160).forEach { f ->
                    appendLine("    ${formatAccess(f.accessFlags)}${prettyType(f.type)} ${f.name};")
                }
            }
            if (classDef.methods.any()) {
                classDef.methods.take(200).forEach { m ->
                    appendLine()
                    val params = m.parameters.mapIndexed { idx, p ->
                        "${prettyType(p.type)} ${p.name ?: "p$idx"}"
                    }.joinToString(", ")
                    appendLine("    ${formatAccess(m.accessFlags)}${prettyType(m.returnType)} ${m.name}($params) {")
                    val bodyLines = decompileMethodBody(m)
                    if (bodyLines.isEmpty()) {
                        if ((m.accessFlags and Modifier.ABSTRACT) != 0 || (m.accessFlags and Modifier.NATIVE) != 0) {
                            appendLine("        // abstract / native declaration")
                        } else {
                            appendLine("        return;")
                        }
                    } else {
                        bodyLines.forEach { appendLine("        $it") }
                    }
                    appendLine("    }")
                }
            }
            appendLine("}")
        }
    }

    fun decompileMethodBody(method: Method, maxLines: Int = 90): List<String> {
        val impl = method.implementation ?: return emptyList()
        val regs = HashMap<Int, String>(24)
        val totalRegs = impl.registerCount
        val paramRegs = computeParamRegisters(method, totalRegs)
        paramRegs.forEach { (r, name) -> regs[r] = name }

        val lines = ArrayList<String>(32)
        var lastResult = "tmp"
        var opsCount = 0

        for (instr in impl.instructions) {
            if (lines.size >= maxLines) {
                lines.add("// ... (${impl.instructions.count() - opsCount} more Dalvik ops; see Smali tab)")
                break
            }
            opsCount++
            val op = instr.opcode
            val opName = op.name.uppercase().replace('-', '_')
            when {
                op == Opcode.CONST_STRING || op == Opcode.CONST_STRING_JUMBO -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val str = ((instr as? ReferenceInstruction)?.reference as? StringReference)?.string.orEmpty()
                    val escaped = str.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").take(140)
                    regs[reg] = "\"$escaped\""
                }

                op == Opcode.CONST || op == Opcode.CONST_4 || op == Opcode.CONST_16 || op == Opcode.CONST_HIGH16 -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val lit = (instr as? NarrowLiteralInstruction)?.narrowLiteral ?: 0
                    regs[reg] = lit.toString()
                }

                op == Opcode.CONST_WIDE || op == Opcode.CONST_WIDE_16 || op == Opcode.CONST_WIDE_32 || op == Opcode.CONST_WIDE_HIGH16 -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val lit = (instr as? WideLiteralInstruction)?.wideLiteral ?: 0L
                    regs[reg] = "${lit}L"
                }

                op == Opcode.CONST_CLASS -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val typeRef = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    regs[reg] = "${prettyType(typeRef)}.class"
                }

                opName.startsWith("MOVE_RESULT") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    regs[reg] = lastResult
                }

                opName.startsWith("MOVE") && instr is TwoRegisterInstruction -> {
                    regs[instr.registerA] = regs[instr.registerB] ?: regLabel(instr.registerB)
                }

                op == Opcode.NEW_INSTANCE -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val cls = ((instr as? ReferenceInstruction)?.reference as? TypeReference)?.type.orEmpty()
                    regs[reg] = "new ${prettyType(cls)}()"
                }

                opName.startsWith("SGET") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val owner = prettyType(field.definingClass)
                    regs[reg] = "$owner.${field.name}"
                }

                opName.startsWith("IGET") && instr is TwoRegisterInstruction -> {
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val obj = regs[instr.registerB] ?: regLabel(instr.registerB)
                    regs[instr.registerA] = "$obj.${field.name}"
                }

                opName.startsWith("SPUT") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA ?: continue
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val owner = prettyType(field.definingClass)
                    val value = regs[reg] ?: regLabel(reg)
                    lines.add("$owner.${field.name} = $value;")
                }

                opName.startsWith("IPUT") && instr is TwoRegisterInstruction -> {
                    val field = (instr as? ReferenceInstruction)?.reference as? FieldReference ?: continue
                    val obj = regs[instr.registerB] ?: regLabel(instr.registerB)
                    val value = regs[instr.registerA] ?: regLabel(instr.registerA)
                    lines.add("$obj.${field.name} = $value;")
                }

                opName.startsWith("INVOKE_") -> {
                    val mRef = (instr as? ReferenceInstruction)?.reference as? MethodReference ?: continue
                    val argRegs = collectInvokeRegisters(instr)
                    val isStatic = opName.contains("STATIC")
                    val argsText: String
                    val prefix: String
                    if (isStatic) {
                        prefix = "${prettyType(mRef.definingClass)}."
                        argsText = argRegs.joinToString(", ") { regs[it] ?: regLabel(it) }
                    } else {
                        val recvReg = argRegs.firstOrNull()
                        val recv = recvReg?.let { regs[it] ?: regLabel(it) } ?: "this"
                        prefix = if (mRef.name == "<init>") {
                            val initExpr = "new ${prettyType(mRef.definingClass)}"
                            if (recvReg != null) regs[recvReg] = initExpr
                            ""
                        } else {
                            "$recv."
                        }
                        argsText = argRegs.drop(1).joinToString(", ") { regs[it] ?: regLabel(it) }
                    }
                    val callExpr = if (mRef.name == "<init>") {
                        "new ${prettyType(mRef.definingClass)}($argsText)"
                    } else {
                        "$prefix${mRef.name}($argsText)"
                    }
                    if (mRef.returnType == "V") {
                        lines.add("$callExpr;")
                        lastResult = "void"
                    } else {
                        val vName = "v${lines.size + 1}"
                        lines.add("val $vName = $callExpr;")
                        lastResult = vName
                    }
                }

                opName.startsWith("IF_") -> {
                    val cond = when (instr) {
                        is TwoRegisterInstruction -> {
                            val a = regs[instr.registerA] ?: regLabel(instr.registerA)
                            val b = regs[instr.registerB] ?: regLabel(instr.registerB)
                            val cmp = when {
                                opName.contains("EQ") -> "=="
                                opName.contains("NE") -> "!="
                                opName.contains("LT") -> "<"
                                opName.contains("GE") -> ">="
                                opName.contains("GT") -> ">"
                                opName.contains("LE") -> "<="
                                else -> "?="
                            }
                            "$a $cmp $b"
                        }
                        is OneRegisterInstruction -> {
                            val a = regs[instr.registerA] ?: regLabel(instr.registerA)
                            val cmp = when {
                                opName.contains("EQZ") -> "== 0 / null"
                                opName.contains("NEZ") -> "!= 0 / null"
                                opName.contains("LTZ") -> "< 0"
                                opName.contains("GEZ") -> ">= 0"
                                opName.contains("GTZ") -> "> 0"
                                opName.contains("LEZ") -> "<= 0"
                                else -> "!= 0"
                            }
                            "$a $cmp"
                        }
                        else -> "cond"
                    }
                    val off = (instr as? OffsetInstruction)?.codeOffset ?: 0
                    lines.add("if ($cond) { /* jump ${if (off >= 0) "+$off" else "$off"} */ }")
                }

                op == Opcode.RETURN_VOID -> {
                    lines.add("return;")
                }

                opName.startsWith("RETURN") -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA
                    val valStr = reg?.let { regs[it] ?: regLabel(it) } ?: lastResult
                    lines.add("return $valStr;")
                }

                op == Opcode.THROW -> {
                    val reg = (instr as? OneRegisterInstruction)?.registerA
                    val valStr = reg?.let { regs[it] ?: regLabel(it) } ?: "ex"
                    lines.add("throw $valStr;")
                }
            }
        }
        return lines
    }

    private fun computeParamRegisters(method: Method, totalRegs: Int): Map<Int, String> {
        val isStatic = (method.accessFlags and Modifier.STATIC) != 0
        var slots = if (isStatic) 0 else 1
        for (p in method.parameters) {
            slots += if (p.type == "J" || p.type == "D") 2 else 1
        }
        var cursor = (totalRegs - slots).coerceAtLeast(0)
        val out = HashMap<Int, String>(method.parameters.size + 1)
        if (!isStatic) {
            out[cursor] = "this"
            cursor++
        }
        method.parameters.forEachIndexed { idx, p ->
            out[cursor] = p.name ?: "p$idx"
            cursor += if (p.type == "J" || p.type == "D") 2 else 1
        }
        return out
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

    private fun regLabel(reg: Int): String = "r$reg"

    private fun formatAccess(flags: Int): String {
        val parts = ArrayList<String>(4)
        if (Modifier.isPublic(flags)) parts.add("public")
        else if (Modifier.isPrivate(flags)) parts.add("private")
        else if (Modifier.isProtected(flags)) parts.add("protected")
        if (Modifier.isAbstract(flags) && (flags and 0x200) == 0) parts.add("abstract")
        if (Modifier.isStatic(flags)) parts.add("static")
        if (Modifier.isFinal(flags)) parts.add("final")
        return if (parts.isEmpty()) "" else parts.joinToString(" ") + " "
    }

    private fun prettyType(desc: String): String = when (desc) {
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
            desc.startsWith("[") -> prettyType(desc.substring(1)) + "[]"
            desc.startsWith("L") -> DexBinaryParser.descriptorToBinaryName(desc).substringAfterLast('.')
            else -> desc
        }
    }
}
