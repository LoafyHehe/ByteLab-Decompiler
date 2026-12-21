package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexBinaryParser
import com.example.core.engine.DexClassSummary
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceMetadataAnalyzer
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import java.io.File

/**
 * Kotlin-aware reconstruction backend.
 * Reads @kotlin.Metadata, coroutine Continuations, companion objects, data class markers,
 * extension hints, and Jetpack Compose annotations — never just renames Java output to .kt.
 */
class KotlinBackend(
    private val archiveReader: StreamingArchiveReader,
    private val dexParser: DexBinaryParser,
    private val metadataAnalyzer: SourceMetadataAnalyzer
) : ReconstructionBackend {

    override val type: BackendType = BackendType.KOTLIN

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.DEX_CLASS || node.rawArchivePath?.endsWith(".kt") == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()

        if (node.provenance == SourceProvenance.ORIGINAL_SOURCE && node.rawArchivePath != null &&
            archiveReader.isZipArchive(workspaceArchive)
        ) {
            val read = archiveReader.readEntryBounded(workspaceArchive, node.rawArchivePath)
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = String(read.bytes, Charsets.UTF_8),
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 1.0f,
                isTruncated = read.isTruncated,
                metadataNotes = listOf("Recovered verbatim from packaged .kt source file."),
                availableBackends = listOf(BackendType.KOTLIN, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        val dexName = classSummary?.dexEntryName ?: node.rawArchivePath ?: "classes.dex"
        val dexFile = File(tempDexDir, dexName.replace('/', '_'))
        if (!dexFile.exists() && archiveReader.isZipArchive(workspaceArchive)) {
            runCatching { archiveReader.extractEntryToFileBounded(workspaceArchive, dexName, dexFile) }
        }

        val descriptor = classSummary?.descriptor
            ?: DexBinaryParser.binaryNameToDescriptor(
                node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
            )
        val classDef = dexParser.findSingleClass(dexFile, descriptor)
        val binaryName = DexBinaryParser.descriptorToBinaryName(descriptor)
        val pkg = binaryName.substringBeforeLast('.', "")
        val simple = binaryName.substringAfterLast('.')

        if (classDef == null) {
            return ReconstructionOutput(
                backend = type,
                title = "$simple.kt.meta",
                virtualPath = node.virtualPath,
                content = "// Unable to load $descriptor from $dexName\n// Switch to Smali or Java (JADX) backend.",
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.25f,
                availableBackends = listOf(BackendType.JAVA, BackendType.SMALI, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val km = metadataAnalyzer.extractKotlinMetadata(classDef)
        val notes = ArrayList<String>()
        if (km != null) {
            notes.add("@kotlin.Metadata present (v${km.metadataVersion}, kind=${km.kindLabel})")
            if (km.isComposeAnnotated) notes.add("Jetpack Compose markers detected (@Composable / @StabilityInferred)")
            if (km.hasCoroutines) notes.add("Coroutine Continuation / suspend signature detected")
            if (km.isDataClassCandidate) notes.add("Data class pattern detected (component1 + copy + equals + hashCode)")
            if (km.hasCompanionObject) notes.add("Companion object reference detected")
            if (km.hasExtensionHint) notes.add("Top-level / extension function facade hint detected")
        } else {
            notes.add("No @kotlin.Metadata annotation on this class. Showing Kotlin-oriented signature outline; inspect Java (JADX) or Smali for bytecode logic.")
        }

        val content = buildString {
            appendLine("// ====================================================================")
            appendLine("// ByteLab KotlinBackend — METADATA-ORIENTED REPRESENTATION")
            appendLine("// NOT exact original .kt source. Never renames Java output to .kt.")
            appendLine("// For method bodies, switch to 'Java (JADX)' or 'Smali'.")
            appendLine("// ====================================================================")
            if (km != null) {
                appendLine("// @kotlin.Metadata(mv=[${km.metadataVersion}], k=${km.kind} /* ${km.kindLabel} */, d1Len=${km.data1Count})")
                if (km.isDataClassCandidate) appendLine("// Inferred pattern : data class")
                if (km.hasCompanionObject) appendLine("// Inferred pattern : companion object")
                if (km.hasCoroutines) appendLine("// Inferred pattern : suspend / coroutine state machine")
                if (km.isComposeAnnotated) appendLine("// Inferred pattern : Jetpack Compose UI/compiler metadata")
            }
            appendLine()
            if (pkg.isNotEmpty()) {
                appendLine("package $pkg")
                appendLine()
            }

            val classMod = buildString {
                if (km?.isDataClassCandidate == true) append("data ")
                val isIface = (classDef.accessFlags and 0x200) != 0
                val isEnum = (classDef.accessFlags and 0x4000) != 0
                val isFinal = (classDef.accessFlags and 0x10) != 0
                if (!isIface && !isEnum && !isFinal) append("open ")
                append(when {
                    isIface -> "interface"
                    isEnum -> "enum class"
                    km?.kind == 2 -> "/* file facade */ object"
                    else -> "class"
                })
            }

            val superKt = classDef.superclass
                ?.takeIf { it != "Ljava/lang/Object;" }
                ?.let { " : ${prettyKotlinType(it)}" }
                .orEmpty()
            val ifacesKt = if (classDef.interfaces.isNotEmpty()) {
                val sep = if (superKt.isEmpty()) " : " else ", "
                sep + classDef.interfaces.joinToString(", ") { prettyKotlinType(it) }
            } else ""

            appendLine("$classMod $simple$superKt$ifacesKt {")

            // Fields / properties
            val fields = classDef.fields.toList().take(100)
            if (fields.isNotEmpty()) {
                appendLine()
                appendLine("    // --- Indexed Fields / Backing Properties (${fields.size}) ---")
                fields.forEach { f ->
                    val isFinal = (f.accessFlags and 0x10) != 0
                    val kw = if (isFinal) "val" else "var"
                    val isStatic = (f.accessFlags and 0x08) != 0
                    val prefix = if (isStatic) "/* static */ " else ""
                    appendLine("    ${prefix}$kw ${f.name}: ${prettyKotlinType(f.type)}")
                }
            }

            // Methods / functions
            val methods = classDef.methods.toList().take(160)
            if (methods.isNotEmpty()) {
                appendLine()
                appendLine("    // --- Declared Methods / Functions (${methods.size}) ---")
                methods.forEach { m ->
                    val isComposable = m.annotations.any { it.type == "Landroidx/compose/runtime/Composable;" }
                    val isSuspend = m.parameterTypes.any { it.toString().contains("kotlin/coroutines/Continuation") }
                    val annLine = if (isComposable) "    @Composable\n" else ""
                    val suspendPrefix = if (isSuspend) "suspend " else ""
                    val params = m.parameters
                        .filterNot { it.type.contains("Continuation") }
                        .mapIndexed { idx, p -> "${p.name ?: "p$idx"}: ${prettyKotlinType(p.type)}" }
                        .joinToString(", ")
                    val ret = if (m.returnType == "V") "" else ": ${prettyKotlinType(m.returnType)}"
                    val instrCount = m.implementation?.instructions?.count() ?: 0
                    appendLine("${annLine}    ${suspendPrefix}fun ${m.name}($params)$ret  /* $instrCount ops */")
                }
            }

            if (km != null && km.data2Sample.isNotEmpty()) {
                appendLine()
                appendLine("    // --- @Metadata(d2) Symbol Sample ---")
                appendLine("    /*")
                km.data2Sample.take(36).chunked(4).forEach { row ->
                    appendLine("     * ${row.joinToString(" | ")}")
                }
                appendLine("     */")
            }

            appendLine("}")
        }

        return ReconstructionOutput(
            backend = type,
            title = "$simple.kt.meta",
            virtualPath = node.virtualPath,
            content = content,
            provenance = SourceProvenance.RECONSTRUCTED_METADATA,
            confidence = if (km != null) 0.85f else 0.62f,
            metadataNotes = notes,
            availableBackends = listOf(BackendType.KOTLIN, BackendType.JAVA, BackendType.SMALI, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun prettyKotlinType(desc: String): String = when (desc) {
        "V" -> "Unit"
        "Z" -> "Boolean"
        "B" -> "Byte"
        "S" -> "Short"
        "C" -> "Char"
        "I" -> "Int"
        "J" -> "Long"
        "F" -> "Float"
        "D" -> "Double"
        "Ljava/lang/Object;" -> "Any?"
        "Ljava/lang/String;" -> "String?"
        else -> when {
            desc.startsWith("[") -> "Array<${prettyKotlinType(desc.substring(1))}>"
            desc.startsWith("L") -> DexBinaryParser.descriptorToBinaryName(desc).substringAfterLast('.')
            else -> desc
        }
    }
}
