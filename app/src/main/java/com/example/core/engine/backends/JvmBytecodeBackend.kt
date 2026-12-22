package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.JvmClassIndexer
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import org.benf.cfr.reader.api.CfrDriver
import org.benf.cfr.reader.api.ClassFileSource
import org.benf.cfr.reader.api.OutputSinkFactory
import org.benf.cfr.reader.api.SinkReturns
import org.benf.cfr.reader.bytecode.analysis.parse.utils.Pair as CfrPair
import java.io.File
import java.io.IOException

/**
 * Real JVM bytecode decompiler backend using CFR 0.152 for standalone `.class` files,
 * `.jar`, `.war`, `.ear`, and Android `.aar` (`classes.jar`) libraries.
 */
class JvmBytecodeBackend(
    private val archiveReader: StreamingArchiveReader
) : ReconstructionBackend {

    override val type: BackendType = BackendType.JVM_BYTECODE

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.JVM_CLASS ||
            node.rawArchivePath?.endsWith(".class", ignoreCase = true) == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: workspaceArchive.name
        val classBytes = JvmClassIndexer.readClassBytes(workspaceArchive, rawPath, archiveReader)

        if (classBytes == null || !JvmClassIndexer.isClassFile(classBytes)) {
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = "// Unable to read valid JVM .class bytecode at $rawPath",
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.25f,
                availableBackends = listOf(BackendType.JVM_BYTECODE, BackendType.RAW_INFO),
                isFallbackStub = true,
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val info = JvmClassIndexer.parseClassMetadata(classBytes, rawPath)
        val internalPath = (info?.internalName ?: rawPath.substringAfterLast("!/").removeSuffix(".class")) + ".class"
        val jarPrefix = if (rawPath.contains("!/")) rawPath.substringBefore("!/") + "!/" else ""
        val webPrefix = if (!rawPath.contains("!/") && rawPath.startsWith("WEB-INF/classes/")) "WEB-INF/classes/" else ""

        var decompiledJava: String? = null
        var cfrError: String? = null

        runCatching {
            val captured = StringBuilder()
            val classSource = object : ClassFileSource {
                override fun informAnalysisRelativePathDetail(usePath: String?, classFilePath: String?) = Unit
                override fun addJar(jarPath: String): Collection<String> = emptyList()
                override fun getPossiblyRenamedPath(path: String): String = path

                @Throws(IOException::class)
                override fun getClassFileContent(path: String): CfrPair<ByteArray, String> {
                    val clean = path.replace('\\', '/').trimStart('/')
                    if (clean == internalPath) {
                        return CfrPair.make(classBytes, clean)
                    }
                    val candidateRaw = jarPrefix + webPrefix + clean
                    val extra = JvmClassIndexer.readClassBytes(workspaceArchive, candidateRaw, archiveReader)
                        ?: throw IOException("Class not present in container: $clean")
                    return CfrPair.make(extra, clean)
                }
            }

            val sinkFactory = object : OutputSinkFactory {
                override fun getSupportedSinks(
                    sinkType: OutputSinkFactory.SinkType,
                    available: Collection<OutputSinkFactory.SinkClass>
                ): List<OutputSinkFactory.SinkClass> {
                    return if (sinkType == OutputSinkFactory.SinkType.JAVA) {
                        listOf(OutputSinkFactory.SinkClass.DECOMPILED, OutputSinkFactory.SinkClass.STRING)
                    } else {
                        listOf(OutputSinkFactory.SinkClass.STRING)
                    }
                }

                override fun <T> getSink(
                    sinkType: OutputSinkFactory.SinkType,
                    sinkClass: OutputSinkFactory.SinkClass
                ): OutputSinkFactory.Sink<T> {
                    @Suppress("UNCHECKED_CAST")
                    return OutputSinkFactory.Sink<T> { value ->
                        if (sinkType == OutputSinkFactory.SinkType.JAVA) {
                            when (value) {
                                is SinkReturns.Decompiled -> captured.append(value.java)
                                is String -> captured.append(value)
                            }
                        }
                    }
                }
            }

            val options = mapOf(
                "showversion" to "false",
                "comments" to "false",
                "decodeenumswitch" to "true",
                "decodestringswitch" to "true",
                "decodelambdas" to "true",
                "sugarenums" to "true",
                "hideutf" to "false"
            )
            val driver = CfrDriver.Builder()
                .withClassFileSource(classSource)
                .withOutputSink(sinkFactory)
                .withOptions(options)
                .build()
            driver.analyse(listOf(internalPath))
            val out = captured.toString().trim()
            if (out.isNotBlank() && !out.startsWith("/*\n * Could not load")) {
                decompiledJava = out
            }
        }.onFailure { err ->
            cfrError = err.message ?: err::class.simpleName
        }

        val finalContent = if (decompiledJava != null) {
            buildString {
                appendLine("// Decompiled by ByteLab JVM Bytecode Engine (CFR)")
                info?.let {
                    appendLine("// Classfile: ${it.javaVersionLabel} (${it.majorVersion}.${it.minorVersion}) • Methods: ${it.methodCount} • Fields: ${it.fieldCount}")
                }
                appendLine()
                append(decompiledJava)
            }
        } else {
            buildFallbackDisassembly(info, classBytes, cfrError)
        }

        val isFallback = decompiledJava == null
        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = finalContent,
            provenance = if (isFallback) SourceProvenance.RECONSTRUCTED_METADATA else SourceProvenance.DECOMPILED_REPRESENTATION,
            confidence = if (isFallback) 0.65f else 0.91f,
            metadataNotes = listOfNotNull(
                info?.let { "JVM ${it.javaVersionLabel} classfile (${it.methodCount} methods, ${it.fieldCount} fields)." },
                if (isFallback) "CFR could not recover full AST; showing structural classfile summary." else "Decompiled directly from JVM .class bytecode using CFR."
            ),
            availableBackends = listOf(BackendType.JVM_BYTECODE, BackendType.RAW_INFO),
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L),
            isFallbackStub = isFallback
        )
    }

    private fun buildFallbackDisassembly(
        info: JvmClassIndexer.JvmClassInfo?,
        bytes: ByteArray,
        cfrError: String?
    ): String = buildString {
        appendLine("// ByteLab JVM Classfile Structural Summary")
        if (cfrError != null) appendLine("// CFR Notice: $cfrError")
        if (info != null) {
            appendLine("// Binary Name : ${info.binaryName}")
            appendLine("// Bytecode    : ${info.javaVersionLabel} (v${info.majorVersion}.${info.minorVersion})")
            appendLine("// Superclass  : ${info.superName ?: "java.lang.Object"}")
            if (info.interfaceNames.isNotEmpty()) {
                appendLine("// Implements  : ${info.interfaceNames.joinToString(", ")}")
            }
            appendLine("// Counts      : ${info.fieldCount} field(s), ${info.methodCount} method(s)")
            appendLine("// Size        : ${bytes.size} bytes")
            appendLine()
            if (info.packageName.isNotBlank()) appendLine("package ${info.packageName};")
            appendLine()
            append("public class ${info.simpleName}")
            info.superName?.takeIf { it != "java.lang.Object" }?.let { append(" extends $it") }
            if (info.interfaceNames.isNotEmpty()) append(" implements ${info.interfaceNames.joinToString(", ")}")
            appendLine(" {")
            appendLine("    // ${info.fieldCount} field(s), ${info.methodCount} method(s) defined in classfile")
            appendLine("}")
        } else {
            appendLine("// Unparsed .class payload (${bytes.size} bytes)")
        }
    }
}
