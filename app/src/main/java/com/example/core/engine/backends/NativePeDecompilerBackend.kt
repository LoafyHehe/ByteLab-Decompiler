package com.example.core.engine.backends

import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.pe.CppControlFlowLifter
import com.example.core.engine.pe.CppSymbolDemangler
import com.example.core.engine.pe.GoAndRustPeAnalyzer
import com.example.core.engine.pe.PdbReader
import com.example.core.engine.pe.PeBinaryAnalyzer
import java.io.File

/**
 * Unmanaged Windows PE (`.exe` / `.dll`) native decompilation & inspection backend
 * serving [BackendType.CPP_DECOMPILER], [BackendType.GO_BINARY], and [BackendType.RUST_BINARY].
 * Supports C/C++ (MSVC/MinGW + companion PDB + RTTI + CFG pseudocode), Go (.gopclntab), and Rust crates.
 */
class NativePeDecompilerBackend(
    private val archiveReader: StreamingArchiveReader,
    override val type: BackendType = BackendType.CPP_DECOMPILER
) : ReconstructionBackend {

    override fun supports(node: ReconstructedNode): Boolean =
        node.kind == NodeKind.CPP_UNIT ||
            node.kind == NodeKind.CPP_HEADER ||
            node.kind == NodeKind.GO_PACKAGE ||
            node.kind == NodeKind.RUST_CRATE ||
            node.kind == NodeKind.PE_NATIVE ||
            node.rawArchivePath?.endsWith(".cpp", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".c", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".h", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".hpp", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".rs", ignoreCase = true) == true ||
            node.rawArchivePath?.endsWith(".go", ignoreCase = true) == true

    override suspend fun reconstruct(
        workspaceArchive: File,
        tempDexDir: File,
        node: ReconstructedNode,
        classSummary: DexClassSummary?
    ): ReconstructionOutput {
        val startMs = System.currentTimeMillis()
        val beforeKb = ResourceManager.measureUsedHeapKb()
        val rawPath = node.rawArchivePath ?: workspaceArchive.name

        // Embedded original text source files (.c, .cpp, .h, .hpp, .rs, .go) inside archives
        if (isOriginalNativeSourcePath(rawPath)) {
            val bytes = readPeOrEntryBytes(workspaceArchive, rawPath)
            val content = if (bytes.isNotEmpty()) String(bytes, Charsets.UTF_8) else "// Unable to read $rawPath"
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = content,
                provenance = SourceProvenance.ORIGINAL_SOURCE,
                confidence = 0.99f,
                metadataNotes = listOf("Original source file found in archive."),
                availableBackends = listOf(type, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Companion binary path (may live in summary or rawArchivePath)
        val peBytes = readPeOrEntryBytes(workspaceArchive, rawPath)
        val pe = PeBinaryAnalyzer.analyze(peBytes)
        if (pe == null) {
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = "// Unable to parse PE32/PE32+ header from $rawPath",
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                confidence = 0.25f,
                isFallbackStub = true,
                availableBackends = listOf(type, BackendType.RAW_INFO),
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val pdb = loadCompanionPdb(workspaceArchive, rawPath, pe)
        val rttiClasses = CppSymbolDemangler.recoverRttiClasses(peBytes, pe)
        val goAnalysis = GoAndRustPeAnalyzer.analyzeGo(peBytes, pe)
        val rustAnalysis = GoAndRustPeAnalyzer.analyzeRust(pe, pdb)

        val targetLang = when {
            type == BackendType.GO_BINARY || node.kind == NodeKind.GO_PACKAGE -> CppControlFlowLifter.TargetLanguage.GO
            type == BackendType.RUST_BINARY || node.kind == NodeKind.RUST_CRATE -> CppControlFlowLifter.TargetLanguage.RUST
            goAnalysis.isGoBinary && type == BackendType.CPP_DECOMPILER && node.kind == NodeKind.PE_NATIVE ->
                CppControlFlowLifter.TargetLanguage.GO
            rustAnalysis.isRustBinary && type == BackendType.CPP_DECOMPILER && node.kind == NodeKind.PE_NATIVE ->
                CppControlFlowLifter.TargetLanguage.RUST
            else -> CppControlFlowLifter.TargetLanguage.CPP
        }

        val functions = CppControlFlowLifter.discoverFunctions(peBytes, pe, pdb, goAnalysis)
        val available = listOf(
            BackendType.CPP_DECOMPILER,
            BackendType.CPP_RAW,
            BackendType.GO_BINARY,
            BackendType.RUST_BINARY,
            BackendType.NATIVE_CPP,
            BackendType.RAW_INFO
        ).distinct()

        if (node.kind == NodeKind.CPP_HEADER) {
            val header = CppControlFlowLifter.renderHeaderFile(
                binaryName = rawPath.substringAfterLast('/'),
                pe = pe,
                pdb = pdb,
                rttiClasses = rttiClasses,
                functions = functions
            )
            return ReconstructionOutput(
                backend = type,
                title = node.displayName,
                virtualPath = node.virtualPath,
                content = header,
                provenance = if (pdb != null) SourceProvenance.DECOMPILED_REPRESENTATION else SourceProvenance.RECONSTRUCTED_METADATA,
                confidence = if (pdb != null) 0.90f else 0.72f,
                metadataNotes = listOf("Header synthesized from ${pdb?.types?.size ?: 0} PDB TPI records, ${rttiClasses.size} RTTI classes, and ${functions.size} functions."),
                availableBackends = available,
                durationMs = System.currentTimeMillis() - startMs,
                peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
            )
        }

        // Default or deobfuscated pseudocode view vs CPP_RAW / NATIVE_CPP disassembly view
        val isDisasmOnly = type == BackendType.NATIVE_CPP
        val isRawUnsimplified = type == BackendType.CPP_RAW
        val content = if (isDisasmOnly) {
            CppControlFlowLifter.renderDisassembly(rawPath.substringAfterLast('/'), peBytes, pe, pdb, goAnalysis)
        } else {
            val lifted = CppControlFlowLifter.liftBinaryToSource(
                binaryName = rawPath.substringAfterLast('/'),
                bytes = peBytes,
                pe = pe,
                pdb = pdb,
                rttiClasses = rttiClasses,
                go = goAnalysis,
                rust = rustAnalysis,
                targetLanguage = targetLang,
                deobfuscate = !isRawUnsimplified
            )
            val footerDisasm = CppControlFlowLifter.renderDisassembly(rawPath.substringAfterLast('/'), peBytes, pe, pdb, goAnalysis)
            "$lifted\n/* === x86/x64 Annotated Disassembly Excerpt ===\n$footerDisasm\n*/"
        }

        val hints = pe.protectionHints
        val isPackedOrVirtualized = hints != null && (hints.hasHighEntropySections || hints.suspectedProtectors.isNotEmpty())
        val hasStrongSymbols = pdb != null || (targetLang == CppControlFlowLifter.TargetLanguage.GO && goAnalysis.functions.isNotEmpty())
        val provenance = if (hasStrongSymbols && !isDisasmOnly && !isPackedOrVirtualized) {
            SourceProvenance.DECOMPILED_REPRESENTATION
        } else {
            SourceProvenance.GENERATED_APPROXIMATION
        }

        return ReconstructionOutput(
            backend = type,
            title = node.displayName,
            virtualPath = node.virtualPath,
            content = content,
            provenance = provenance,
            confidence = when {
                isPackedOrVirtualized -> 0.42f
                pdb != null -> 0.87f
                goAnalysis.functions.isNotEmpty() -> 0.84f
                rustAnalysis.isRustBinary -> 0.76f
                rttiClasses.isNotEmpty() || pe.exports.isNotEmpty() -> 0.68f
                else -> 0.54f
            },
            metadataNotes = buildList {
                val modeStr = if (isRawUnsimplified) "Raw un-simplified CFG + ASM" else "Deobfuscated CFG (CFF/BCF/MBA/xorstr/API-hash)"
                add("${targetLang.label} PE analysis ($modeStr) • ${pe.machineLabel} • ${functions.size} functions")
                if (pdb != null) add("Matched companion PDB (${pdb.symbols.size} symbols, ${pdb.sourceFiles.size} source paths).")
                if (rttiClasses.isNotEmpty()) add("Recovered ${rttiClasses.size} C++ RTTI class/vtable records.")
                if (goAnalysis.isGoBinary) add("Go binary (${goAnalysis.goVersion ?: "version unknown"}) • ${goAnalysis.functions.size} pclntab functions.")
                if (rustAnalysis.isRustBinary) add("Rust binary • ${rustAnalysis.crates.size} crate paths • ${rustAnalysis.recoveredSymbols.size} demangled symbols.")
                if (hints != null && hints.suspectedProtectors.isNotEmpty()) {
                    add("Protectors/Packers flagged: ${hints.suspectedProtectors.joinToString(", ")} (max code entropy ${"%.2f".format(hints.maxCodeEntropy)}).")
                } else if (hints != null && hints.hasHighEntropySections) {
                    add("High-entropy executable section (${"%.2f".format(hints.maxCodeEntropy)} bits/byte) suggests packing or code encryption.")
                }
                if (!hasStrongSymbols) add("Stripped native PE: pseudocode is statically deobfuscated & lifted from CFG/IAT/RTTI.")
            },
            availableBackends = available,
            durationMs = System.currentTimeMillis() - startMs,
            peakDeltaKb = (ResourceManager.measureUsedHeapKb() - beforeKb).coerceAtLeast(0L)
        )
    }

    private fun loadCompanionPdb(
        workspaceArchive: File,
        rawPath: String,
        pe: PeBinaryAnalyzer.PeBinaryInfo
    ): PdbReader.PdbInfo? {
        val candidateNames = buildList {
            pe.debugPdb?.pdbPath?.takeIf { it.isNotBlank() }?.let { path ->
                add(path.replace('\\', '/').substringAfterLast('/'))
            }
            val baseName = rawPath.substringBeforeLast('.').substringAfterLast('/')
            add("$baseName.pdb")
        }.distinct()

        if (archiveReader.isZipArchive(workspaceArchive)) {
            val entries = archiveReader.listEntriesLazily(workspaceArchive)
            val pdbEntry = entries.firstOrNull { entry ->
                !entry.isDirectory && entry.path.endsWith(".pdb", ignoreCase = true) &&
                    candidateNames.any { cand -> entry.path.endsWith(cand, ignoreCase = true) }
            } ?: entries.firstOrNull { !it.isDirectory && it.path.endsWith(".pdb", ignoreCase = true) }

            if (pdbEntry != null) {
                val read = archiveReader.readEntryBounded(workspaceArchive, pdbEntry.path, 12 * 1024 * 1024)
                return PdbReader.parse(read.bytes, pe)
            }
        } else if (workspaceArchive.parentFile != null) {
            val parent = workspaceArchive.parentFile!!
            val pdbFile = candidateNames.firstNotNullOfOrNull { name ->
                File(parent, name).takeIf { it.exists() && it.isFile && it.length() <= 16L * 1024 * 1024 }
            }
            if (pdbFile != null) {
                return PdbReader.parse(pdbFile.readBytes(), pe)
            }
        }
        return null
    }

    private fun readPeOrEntryBytes(workspaceArchive: File, rawPath: String): ByteArray {
        return if (archiveReader.isZipArchive(workspaceArchive)) {
            archiveReader.readEntryBounded(workspaceArchive, rawPath, DotNetPeParser.MAX_PE_INSPECT_BYTES).bytes
        } else if (workspaceArchive.exists() && workspaceArchive.isFile) {
            val len = workspaceArchive.length().coerceAtMost(DotNetPeParser.MAX_PE_INSPECT_BYTES.toLong()).toInt()
            val buf = ByteArray(len)
            workspaceArchive.inputStream().use { input ->
                var off = 0
                while (off < len) {
                    val r = input.read(buf, off, len - off)
                    if (r <= 0) break
                    off += r
                }
                if (off == len) buf else buf.copyOf(off)
            }
        } else {
            ByteArray(0)
        }
    }

    private fun isOriginalNativeSourcePath(path: String): Boolean {
        val lower = path.lowercase()
        return lower.endsWith(".c") || lower.endsWith(".cpp") || lower.endsWith(".cc") ||
            lower.endsWith(".h") || lower.endsWith(".hpp") || lower.endsWith(".rs") || lower.endsWith(".go")
    }
}
