package com.example.core.engine.backends

import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue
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
import kotlin.metadata.ClassKind
import kotlin.metadata.KmClassifier
import kotlin.metadata.KmType
import kotlin.metadata.Modality
import kotlin.metadata.isData
import kotlin.metadata.isInner
import kotlin.metadata.isNullable
import kotlin.metadata.isSuspend
import kotlin.metadata.isVar
import kotlin.metadata.jvm.KotlinClassMetadata
import kotlin.metadata.jvm.Metadata
import kotlin.metadata.kind
import kotlin.metadata.modality

/**
 * Upgraded Kotlin-aware backend using real kotlinx-metadata-jvm (`KotlinClassMetadata.readStrict`)
 * to decode actual class modifiers, properties (val/var + nullability), functions (suspend,
 * extension receivers, params, return types), and companion objects from @kotlin.Metadata.
 * Never renames Java output to .kt.
 */
class KotlinBackend(
    private val archiveReader: StreamingArchiveReader,
    private val dexParser: DexBinaryParser,
    private val metadataAnalyzer: SourceMetadataAnalyzer,
    private val javaBackend: JavaBackend? = null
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

        val targetBinaryName = classSummary?.binaryName
            ?: node.displayName.removeSuffix(".kt.meta").removeSuffix(".java")
        val descriptor = classSummary?.descriptor
            ?: DexBinaryParser.binaryNameToDescriptor(targetBinaryName)
        val classDef = dexParser.findSingleClass(dexFile, descriptor)
        val binaryName = DexBinaryParser.descriptorToBinaryName(descriptor)
        val pkg = binaryName.substringBeforeLast('.', "")
        val simple = binaryName.substringAfterLast('.')

        // Decompile actual bytecode bodies via JADX (or Dalvik pseudocode fallback)
        val jadxDecompiled = javaBackend?.decompileForCompanion(
            workspaceArchive = workspaceArchive,
            tempDexDir = tempDexDir,
            primaryDexName = dexName,
            targetBinaryName = binaryName
        )

        if (classDef == null && jadxDecompiled == null) {
            return ReconstructionOutput(
                backend = type,
                title = "$simple.kt.meta",
                virtualPath = node.virtualPath,
                content = "// Unable to load $descriptor from $dexName\n// Switch to Smali or Java (JADX) backend.",
                provenance = SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = 0.25f,
                availableBackends = listOf(BackendType.JAVA, BackendType.SMALI, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                isFallbackStub = true
            )
        }

        val parsedMeta = classDef?.let { decodeStrictKotlinMetadata(it) }
        val kmFallback = classDef?.let { metadataAnalyzer.extractKotlinMetadata(it) }
        val notes = ArrayList<String>()

        if (parsedMeta != null) {
            notes.add("Decoded @kotlin.Metadata via kotlinx-metadata-jvm (${parsedMeta.kindLabel}).")
        } else if (kmFallback != null) {
            notes.add("Extracted Kotlin metadata hints (v${kmFallback.metadataVersion}).")
        }
        if (kmFallback?.isComposeAnnotated == true) {
            notes.add("Jetpack Compose markers detected (@Composable / @StabilityInferred).")
        }
        if (jadxDecompiled != null) {
            notes.add("Included full JADX-decompiled bytecode logic below Kotlin declarations.")
        } else if (classDef != null) {
            notes.add("Included Dalvik opcode-reconstructed method bodies.")
        }

        val content = buildCombinedKotlinOutput(
            pkg = pkg,
            simple = simple,
            binaryName = binaryName,
            parsedMeta = parsedMeta,
            kmFallback = kmFallback,
            classDef = classDef,
            jadxCode = jadxDecompiled?.first,
            jadxDex = jadxDecompiled?.second
        )

        val maxChars = 190_000
        val truncated = content.length > maxChars

        return ReconstructionOutput(
            backend = type,
            title = "$simple.kt.meta",
            virtualPath = node.virtualPath,
            content = if (truncated) content.take(maxChars) + "\n// ... truncated to protect memory budget ..." else content,
            provenance = if (jadxDecompiled != null) {
                SourceProvenance.DECOMPILED_REPRESENTATION
            } else {
                SourceProvenance.RECONSTRUCTED_METADATA
            },
            confidence = when {
                parsedMeta != null && jadxDecompiled != null -> 0.92f
                parsedMeta != null -> 0.88f
                jadxDecompiled != null -> 0.82f
                else -> 0.68f
            },
            isTruncated = truncated,
            truncationNote = if (truncated) "Output capped at 190 KB chars for low-memory safety." else null,
            metadataNotes = notes,
            availableBackends = listOf(BackendType.KOTLIN, BackendType.JAVA, BackendType.SMALI, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
            isFallbackStub = false
        )
    }

    private data class DecodedKotlin(
        val kindLabel: String,
        val headerLine: String,
        val properties: List<String>,
        val functions: List<String>,
        val companionObject: String?,
        val supertypes: List<String>
    )

    private fun decodeStrictKotlinMetadata(classDef: ClassDef): DecodedKotlin? {
        val metaAnn = classDef.annotations.firstOrNull { it.type == "Lkotlin/Metadata;" } ?: return null
        var k = 1
        var mv = intArrayOf(1, 9, 0)
        var d1 = emptyArray<String>()
        var d2 = emptyArray<String>()
        var xs = ""
        var pn = ""
        var xi = 0

        for (elem in metaAnn.elements) {
            when (elem.name) {
                "k" -> (elem.value as? IntEncodedValue)?.let { k = it.value }
                "mv" -> (elem.value as? ArrayEncodedValue)?.let { arr ->
                    mv = arr.value.mapNotNull { (it as? IntEncodedValue)?.value }.toIntArray()
                }
                "d1" -> (elem.value as? ArrayEncodedValue)?.let { arr ->
                    d1 = arr.value.mapNotNull { (it as? StringEncodedValue)?.value }.toTypedArray()
                }
                "d2" -> (elem.value as? ArrayEncodedValue)?.let { arr ->
                    d2 = arr.value.mapNotNull { (it as? StringEncodedValue)?.value }.toTypedArray()
                }
                "xs" -> (elem.value as? StringEncodedValue)?.let { xs = it.value }
                "pn" -> (elem.value as? StringEncodedValue)?.let { pn = it.value }
                "xi" -> (elem.value as? IntEncodedValue)?.let { xi = it.value }
            }
        }

        val annotation = Metadata(
            kind = k,
            metadataVersion = mv,
            data1 = d1,
            data2 = d2,
            extraString = xs,
            packageName = pn,
            extraInt = xi
        )

        return runCatching {
            when (val meta = KotlinClassMetadata.readLenient(annotation)) {
                is KotlinClassMetadata.Class -> {
                    val km = meta.kmClass
                    val mods = buildList {
                        if (km.isData) add("data")
                        if (km.modality == Modality.SEALED) add("sealed")
                        if (km.isInner) add("inner")
                        add(
                            when (km.kind) {
                                ClassKind.INTERFACE -> "interface"
                                ClassKind.ENUM_CLASS -> "enum class"
                                ClassKind.OBJECT, ClassKind.COMPANION_OBJECT -> "object"
                                ClassKind.ANNOTATION_CLASS -> "annotation class"
                                else -> "class"
                            }
                        )
                    }.joinToString(" ")
                    val supertypes = km.supertypes.map { formatKmType(it) }.filterNot { it == "Any" }
                    val props = km.properties.take(150).map { p ->
                        val kw = if (p.isVar) "var" else "val"
                        val recv = p.receiverParameterType?.let { "${formatKmType(it)}." }.orEmpty()
                        "$kw $recv${p.name}: ${formatKmType(p.returnType)}"
                    }
                    val funcs = km.functions.take(220).map { f ->
                        val suspendKw = if (f.isSuspend) "suspend " else ""
                        val recv = f.receiverParameterType?.let { "${formatKmType(it)}." }.orEmpty()
                        val params = f.valueParameters.joinToString(", ") { vp ->
                            "${vp.name}: ${formatKmType(vp.type)}"
                        }
                        val ret = formatKmType(f.returnType)
                        val retSuffix = if (ret == "Unit") "" else ": $ret"
                        "${suspendKw}fun $recv${f.name}($params)$retSuffix"
                    }
                    DecodedKotlin(
                        kindLabel = "Class (mv=${mv.joinToString(".")})",
                        headerLine = "$mods ${km.name.substringAfterLast('/')}" +
                            if (supertypes.isNotEmpty()) " : ${supertypes.joinToString(", ")}" else "",
                        properties = props,
                        functions = funcs,
                        companionObject = km.companionObject,
                        supertypes = supertypes
                    )
                }

                is KotlinClassMetadata.FileFacade -> {
                    val km = meta.kmPackage
                    DecodedKotlin(
                        kindLabel = "File Facade (top-level declarations, mv=${mv.joinToString(".")})",
                        headerLine = "// Top-level Kotlin file facade",
                        properties = km.properties.take(150).map { p ->
                            val kw = if (p.isVar) "var" else "val"
                            val recv = p.receiverParameterType?.let { "${formatKmType(it)}." }.orEmpty()
                            "$kw $recv${p.name}: ${formatKmType(p.returnType)}"
                        },
                        functions = km.functions.take(220).map { f ->
                            val suspendKw = if (f.isSuspend) "suspend " else ""
                            val recv = f.receiverParameterType?.let { "${formatKmType(it)}." }.orEmpty()
                            val params = f.valueParameters.joinToString(", ") { vp ->
                                "${vp.name}: ${formatKmType(vp.type)}"
                            }
                            val ret = formatKmType(f.returnType)
                            "${suspendKw}fun $recv${f.name}($params): $ret"
                        },
                        companionObject = null,
                        supertypes = emptyList()
                    )
                }

                is KotlinClassMetadata.MultiFileClassPart -> {
                    val km = meta.kmPackage
                    DecodedKotlin(
                        kindLabel = "Multi-File Class Part (facade=${meta.facadeClassName})",
                        headerLine = "// Part of multi-file facade: ${meta.facadeClassName}",
                        properties = km.properties.take(150).map { p ->
                            "${if (p.isVar) "var" else "val"} ${p.name}: ${formatKmType(p.returnType)}"
                        },
                        functions = km.functions.take(220).map { f ->
                            val suspendKw = if (f.isSuspend) "suspend " else ""
                            val params = f.valueParameters.joinToString(", ") { "${it.name}: ${formatKmType(it.type)}" }
                            "${suspendKw}fun ${f.name}($params): ${formatKmType(f.returnType)}"
                        },
                        companionObject = null,
                        supertypes = emptyList()
                    )
                }

                is KotlinClassMetadata.SyntheticClass -> {
                    val lambda = meta.kmLambda
                    val funcs = if (lambda != null) {
                        val f = lambda.function
                        val params = f.valueParameters.joinToString(", ") { "${it.name}: ${formatKmType(it.type)}" }
                        listOf("${if (f.isSuspend) "suspend " else ""}fun ${f.name}($params): ${formatKmType(f.returnType)}")
                    } else {
                        emptyList()
                    }
                    DecodedKotlin(
                        kindLabel = "Synthetic Class (lambda / suspend state machine)",
                        headerLine = "// Synthetic compiler-generated Kotlin class",
                        properties = emptyList(),
                        functions = funcs,
                        companionObject = null,
                        supertypes = emptyList()
                    )
                }

                is KotlinClassMetadata.MultiFileClassFacade -> {
                    DecodedKotlin(
                        kindLabel = "Multi-File Class Facade",
                        headerLine = "// Facade combining parts: ${meta.partClassNames.joinToString()}",
                        properties = emptyList(),
                        functions = emptyList(),
                        companionObject = null,
                        supertypes = emptyList()
                    )
                }

                is KotlinClassMetadata.Unknown -> null
            }
        }.getOrNull()
    }

    private fun formatKmType(type: KmType): String {
        val base = when (val c = type.classifier) {
            is KmClassifier.Class -> c.name.substringAfterLast('/').replace('.', '$')
            is KmClassifier.TypeAlias -> c.name.substringAfterLast('/')
            is KmClassifier.TypeParameter -> "T${c.id}"
        }
        val args = if (type.arguments.isNotEmpty()) {
            val joined = type.arguments.joinToString(", ") { arg ->
                arg.type?.let { formatKmType(it) } ?: "*"
            }
            "<$joined>"
        } else ""
        val q = if (type.isNullable) "?" else ""
        return "$base$args$q"
    }

    private fun buildCombinedKotlinOutput(
        pkg: String,
        simple: String,
        binaryName: String,
        parsedMeta: DecodedKotlin?,
        kmFallback: SourceMetadataAnalyzer.KotlinClassMetadata?,
        classDef: ClassDef?,
        jadxCode: String?,
        jadxDex: String?
    ): String = buildString {
        appendLine("// =====================================================================")
        appendLine("// ByteLab KotlinBackend — @kotlin.Metadata SIGNATURES + DECOMPILED LOGIC")
        if (parsedMeta != null) {
            appendLine("// Metadata   : kotlinx-metadata-jvm (${parsedMeta.kindLabel})")
        }
        appendLine("// Bytecode   : ${if (jadxCode != null) "JADX 1.5.6 ($jadxDex)" else "Dalvik opcode pseudocode"}")
        appendLine("// Note       : Reconstructed from compiled DEX — not verbatim original .kt")
        appendLine("// =====================================================================")
        if (kmFallback?.isComposeAnnotated == true) {
            appendLine("// Compose    : @Composable / @StabilityInferred compiler markers present")
        }
        appendLine()

        if (parsedMeta != null) {
            if (pkg.isNotEmpty()) {
                appendLine("package $pkg")
                appendLine()
            }
            appendLine("${parsedMeta.headerLine} {")
            parsedMeta.companionObject?.let {
                appendLine("    companion object $it")
            }
            if (parsedMeta.properties.isNotEmpty()) {
                appendLine("    // Properties (${parsedMeta.properties.size})")
                parsedMeta.properties.forEach { appendLine("    $it") }
            }
            if (parsedMeta.functions.isNotEmpty()) {
                appendLine("    // Kotlin Functions (${parsedMeta.functions.size})")
                parsedMeta.functions.forEach { appendLine("    $it") }
            }
            appendLine("}")
        } else if (classDef != null) {
            append(buildDexOutlineSummary(pkg, simple, classDef, kmFallback))
        }

        appendLine()
        appendLine("// ---------------------------------------------------------------------")
        if (jadxCode != null) {
            appendLine("// DECOMPILED IMPLEMENTATION BODY (JADX 1.5.6)")
            appendLine("// ---------------------------------------------------------------------")
            appendLine(jadxCode)
        } else if (classDef != null) {
            appendLine("// DALVIK OPCODE-RECONSTRUCTED IMPLEMENTATION BODY")
            appendLine("// ---------------------------------------------------------------------")
            appendLine(DexPseudocodeDecompiler.reconstructClass(classDef, binaryName))
        }
    }

    private fun buildDexOutlineSummary(
        pkg: String,
        simple: String,
        classDef: ClassDef,
        km: SourceMetadataAnalyzer.KotlinClassMetadata?
    ): String = buildString {
        if (km != null) {
            appendLine("// @kotlin.Metadata(mv=[${km.metadataVersion}], k=${km.kind} /* ${km.kindLabel} */)")
        }
        if (pkg.isNotEmpty()) {
            appendLine("package $pkg\n")
        }
        val kind = when {
            (classDef.accessFlags and 0x200) != 0 -> "interface"
            (classDef.accessFlags and 0x4000) != 0 -> "enum class"
            km?.isDataClassCandidate == true -> "data class"
            else -> "class"
        }
        appendLine("$kind $simple {")
        classDef.fields.take(80).forEach { f ->
            val kw = if ((f.accessFlags and 0x10) != 0) "val" else "var"
            appendLine("    $kw ${f.name}: ${prettyKotlinType(f.type)}")
        }
        classDef.methods.take(120).forEach { m ->
            val isComposable = m.annotations.any { it.type == "Landroidx/compose/runtime/Composable;" }
            val isSuspend = m.parameterTypes.any { it.toString().contains("kotlin/coroutines/Continuation") }
            val ann = if (isComposable) "    @Composable\n" else ""
            val susp = if (isSuspend) "suspend " else ""
            val params = m.parameters
                .filterNot { it.type.contains("Continuation") }
                .mapIndexed { idx, p -> "${p.name ?: "p$idx"}: ${prettyKotlinType(p.type)}" }
                .joinToString(", ")
            appendLine("${ann}    ${susp}fun ${m.name}($params): ${prettyKotlinType(m.returnType)}")
        }
        appendLine("}")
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
