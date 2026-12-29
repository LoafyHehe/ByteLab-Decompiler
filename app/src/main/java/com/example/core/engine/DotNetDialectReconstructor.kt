package com.example.core.engine

/**
 * Language classifier and F# / Visual Basic reconstructor for .NET CLR assemblies.
 */
object DotNetDialectReconstructor {

    enum class DotNetLanguage(val label: String, val extension: String) {
        CSHARP("C# (.NET IL)", "cs"),
        FSHARP("F# (.NET IL)", "fs"),
        VISUAL_BASIC("Visual Basic (.NET IL)", "vb")
    }

    fun detectLanguage(inspection: DotNetPeParser.PeInspectionResult): DotNetLanguage {
        if (!inspection.isManagedDotNet) return DotNetLanguage.CSHARP

        val hasFSharpRef = inspection.referencedAssemblies.any {
            it.contains("FSharp.Core", ignoreCase = true) || it.contains("FSharp.", ignoreCase = true)
        }
        val hasFSharpTypes = inspection.types.any {
            it.namespace.startsWith("Microsoft.FSharp", ignoreCase = true) ||
                it.name.startsWith("<StartupCode$") ||
                it.fullName.contains("CompilationMapping", ignoreCase = true) ||
                it.methods.any { m -> m.name.contains("@") && m.name.endsWith("Invoke") }
        } || inspection.printableStrings.any {
            it.contains("FSharp.Core") || it.contains("<StartupCode$") || it.contains("Microsoft.FSharp")
        }
        if (hasFSharpRef || hasFSharpTypes) return DotNetLanguage.FSHARP

        val hasVbRef = inspection.referencedAssemblies.any {
            it.contains("Microsoft.VisualBasic", ignoreCase = true)
        }
        val hasVbTypes = inspection.types.any {
            it.namespace.endsWith(".My", ignoreCase = true) ||
                it.name == "MyApplication" ||
                it.name == "MyComputer" ||
                it.name == "MyProject"
        } || inspection.printableStrings.any {
            it.contains("Microsoft.VisualBasic.CompilerServices") || it.contains("My.MyProject")
        }
        if (hasVbRef || hasVbTypes) return DotNetLanguage.VISUAL_BASIC

        return DotNetLanguage.CSHARP
    }

    fun renderTypeAsFSharp(
        peParser: DotNetPeParser,
        prepared: DotNetPeParser.PreparedAssembly,
        typeFullName: String
    ): String {
        val cs = peParser.decompileTypeToCSharp(prepared, typeFullName)
        return formatTypeAsFSharp(prepared.parsed, typeFullName, cs)
    }

    fun renderTypeAsFSharp(
        peParser: DotNetPeParser,
        bytes: ByteArray,
        parsed: DotNetPeParser.PeInspectionResult,
        typeFullName: String
    ): String {
        val cs = peParser.decompileTypeToCSharp(bytes, typeFullName)
        return formatTypeAsFSharp(parsed, typeFullName, cs)
    }

    private fun formatTypeAsFSharp(
        parsed: DotNetPeParser.PeInspectionResult,
        typeFullName: String,
        cs: String
    ): String {
        val type = parsed.types.firstOrNull { it.fullName == typeFullName }
            ?: parsed.types.firstOrNull { it.name == typeFullName }
            ?: return cs

        val csharpLines = cs.lines().filterNot { it.trimStart().startsWith("// ByteLab .NET CIL") }
        return buildString {
            appendLine("// ByteLab .NET CIL -> F# Reconstructor")
            appendLine("// Assembly   : ${parsed.assemblyName} (${parsed.assemblyVersion})")
            appendLine("// CLR        : ${parsed.clrVersion} • ${parsed.machineLabel}")
            appendLine("// Language   : F# (.NET IL)")
            appendLine()
            if (type.namespace.isNotBlank()) {
                appendLine("namespace ${type.namespace}")
                appendLine()
            }
            val isModuleLike = type.methods.all { it.isStatic } && type.fields.all { it.isStatic }
            if (isModuleLike) {
                appendLine("module ${type.name} =")
                for (f in type.fields) {
                    val fType = toFSharpType(f.typeName)
                    appendLine("    let mutable ${f.name} : $fType = Unchecked.defaultof<$fType>")
                }
                for (m in type.methods) {
                    val params = m.params.joinToString(" ") { (t, n) -> "($n: ${toFSharpType(t)})" }.ifBlank { "()" }
                    appendLine("    let ${m.name} $params : ${toFSharpType(m.returnType)} =")
                    val body = extractMethodSnippet(csharpLines, m.name)
                    if (body.isEmpty()) {
                        appendLine("        ()")
                    } else {
                        body.forEach { line -> appendLine("        ${convertStmtToFSharp(line)}") }
                    }
                    appendLine()
                }
            } else {
                appendLine("type ${type.name}() =")
                if (type.baseTypeName.isNotBlank() && type.baseTypeName != "System.Object") {
                    appendLine("    inherit ${type.baseTypeName.substringAfterLast('.')}()")
                }
                for (f in type.fields) {
                    appendLine("    val mutable ${f.name} : ${toFSharpType(f.typeName)}")
                }
                for (m in type.methods) {
                    if (m.name == ".ctor" || m.name == ".cctor") continue
                    val params = m.params.joinToString(", ") { (t, n) -> "$n: ${toFSharpType(t)}" }
                    val modifier = if (m.isStatic) "static member" else "member _."
                    val target = if (m.isStatic) " ${m.name}" else m.name
                    appendLine("    $modifier$target($params) : ${toFSharpType(m.returnType)} =")
                    val body = extractMethodSnippet(csharpLines, m.name)
                    if (body.isEmpty()) {
                        appendLine("        ()")
                    } else {
                        body.forEach { line -> appendLine("        ${convertStmtToFSharp(line)}") }
                    }
                }
            }
        }
    }

    fun renderTypeAsVisualBasic(
        peParser: DotNetPeParser,
        prepared: DotNetPeParser.PreparedAssembly,
        typeFullName: String
    ): String {
        val cs = peParser.decompileTypeToCSharp(prepared, typeFullName)
        return formatTypeAsVisualBasic(prepared.parsed, typeFullName, cs)
    }

    fun renderTypeAsVisualBasic(
        peParser: DotNetPeParser,
        bytes: ByteArray,
        parsed: DotNetPeParser.PeInspectionResult,
        typeFullName: String
    ): String {
        val cs = peParser.decompileTypeToCSharp(bytes, typeFullName)
        return formatTypeAsVisualBasic(parsed, typeFullName, cs)
    }

    private fun formatTypeAsVisualBasic(
        parsed: DotNetPeParser.PeInspectionResult,
        typeFullName: String,
        cs: String
    ): String {
        val type = parsed.types.firstOrNull { it.fullName == typeFullName }
            ?: parsed.types.firstOrNull { it.name == typeFullName }
            ?: return cs
        val csharpLines = cs.lines()

        return buildString {
            appendLine("' ByteLab .NET CIL -> Visual Basic Reconstructor")
            appendLine("' Assembly   : ${parsed.assemblyName} (${parsed.assemblyVersion})")
            appendLine("' CLR        : ${parsed.clrVersion} • ${parsed.machineLabel}")
            appendLine("' Language   : Visual Basic (.NET IL)")
            appendLine()
            appendLine("Imports System")
            appendLine()
            val hasNs = type.namespace.isNotBlank()
            val indent = if (hasNs) "    " else ""
            if (hasNs) {
                appendLine("Namespace ${type.namespace}")
            }
            val isModule = type.methods.isNotEmpty() && type.methods.all { it.isStatic }
            val containerKw = when {
                type.isInterface -> "Interface"
                type.isEnum -> "Enum"
                type.isValueType -> "Structure"
                isModule -> "Module"
                else -> "Class"
            }
            appendLine("${indent}Public $containerKw ${type.name}")
            if (type.baseTypeName.isNotBlank() && type.baseTypeName != "System.Object" &&
                type.baseTypeName != "System.ValueType" && type.baseTypeName != "System.Enum"
            ) {
                appendLine("${indent}    Inherits ${type.baseTypeName.substringAfterLast('.')}")
            }
            for (f in type.fields) {
                val mod = if (f.isStatic && !isModule) "Shared " else ""
                appendLine("${indent}    Private $mod${f.name} As ${toVbType(f.typeName)}")
            }
            if (type.fields.isNotEmpty()) appendLine()
            for (m in type.methods) {
                val mod = if (m.isStatic && !isModule) "Shared " else ""
                val params = m.params.joinToString(", ") { (t, n) -> "ByVal $n As ${toVbType(t)}" }
                val isSub = m.returnType == "void" || m.returnType == "System.Void" || m.name == ".ctor" || m.name == ".cctor"
                val procKw = if (isSub) "Sub" else "Function"
                val procName = if (m.name == ".ctor" || m.name == ".cctor") "New" else m.name
                val retSuffix = if (isSub) "" else " As ${toVbType(m.returnType)}"
                appendLine("${indent}    Public $mod$procKw $procName($params)$retSuffix")
                val body = extractMethodSnippet(csharpLines, m.name)
                body.forEach { line ->
                    appendLine("${indent}        ${convertStmtToVb(line)}")
                }
                appendLine("${indent}    End $procKw")
                appendLine()
            }
            appendLine("${indent}End $containerKw")
            if (hasNs) appendLine("End Namespace")
        }
    }

    private fun extractMethodSnippet(csLines: List<String>, methodName: String): List<String> {
        val idx = csLines.indexOfFirst { it.contains(" $methodName(") || it.trimStart().startsWith("$methodName(") }
        if (idx < 0) return emptyList()
        val braceIdx = (idx until minOf(idx + 3, csLines.size)).firstOrNull { csLines[it].trim() == "{" } ?: return emptyList()
        val out = ArrayList<String>()
        var depth = 0
        for (i in braceIdx until csLines.size) {
            val t = csLines[i].trim()
            depth += t.count { it == '{' }
            depth -= t.count { it == '}' }
            if (i > braceIdx && depth > 0) {
                out.add(t)
            }
            if (depth <= 0) break
        }
        return out
    }

    private fun convertStmtToFSharp(stmt: String): String {
        val s = stmt.trimEnd(';')
        return when {
            s.startsWith("return ") -> s.removePrefix("return ").trim()
            s == "return" -> "()"
            s.startsWith("//") -> s
            else -> s.replace("null", "None").replace("==", "=")
        }
    }

    private fun convertStmtToVb(stmt: String): String {
        val s = stmt.trimEnd(';')
        return when {
            s.startsWith("//") -> "' ${s.removePrefix("//").trimStart()}"
            s == "return" -> "Return"
            s.startsWith("return ") -> "Return ${s.removePrefix("return ").trim()}"
            s.startsWith("throw ") -> "Throw ${s.removePrefix("throw ").trim()}"
            else -> s.replace("null", "Nothing").replace("==", "=").replace("!=", "<>")
        }
    }

    private fun toFSharpType(t: String): String = when (t) {
        "void", "System.Void" -> "unit"
        "string", "System.String" -> "string"
        "int", "System.Int32" -> "int"
        "long", "System.Int64" -> "int64"
        "bool", "System.Boolean" -> "bool"
        "double", "System.Double" -> "float"
        "float", "System.Single" -> "float32"
        "object", "System.Object" -> "obj"
        else -> t.substringAfterLast('.')
    }

    private fun toVbType(t: String): String = when (t) {
        "void", "System.Void" -> "Void"
        "string", "System.String" -> "String"
        "int", "System.Int32" -> "Integer"
        "long", "System.Int64" -> "Long"
        "bool", "System.Boolean" -> "Boolean"
        "double", "System.Double" -> "Double"
        "float", "System.Single" -> "Single"
        "byte", "System.Byte" -> "Byte"
        "object", "System.Object" -> "Object"
        else -> t.substringAfterLast('.')
    }
}
