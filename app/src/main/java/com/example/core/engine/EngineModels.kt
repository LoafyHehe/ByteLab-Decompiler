package com.example.core.engine

import kotlinx.serialization.Serializable

/**
 * Strictly distinguishes how a file or code view was obtained, enforcing ByteLab's
 * rule never to label reconstructed output as exact original source.
 */
@Serializable
enum class SourceProvenance(
    val shortLabel: String,
    val description: String
) {
    ORIGINAL_SOURCE(
        shortLabel = "ORIGINAL SOURCE",
        description = "Recovered verbatim from packaged plain-text resources or embedded source."
    ),
    DECOMPILED_REPRESENTATION(
        shortLabel = "DECOMPILED",
        description = "Reconstructed from compiled bytecode (DEX/Smali/JS bundle); comments and original formatting were stripped during compilation."
    ),
    RECONSTRUCTED_METADATA(
        shortLabel = "METADATA / INFERRED",
        description = "Derived from binary headers, Kotlin @Metadata annotations, manifests, resource tables, or reference corpus layout inference."
    ),
    GENERATED_APPROXIMATION(
        shortLabel = "BINARY / GENERATED",
        description = "Readable structural summary or symbol stub for compiled machine code / AOT snapshot where original source is unavailable."
    )
}

@Serializable
enum class BackendType(val id: String, val displayName: String, val fileExtension: String) {
    JAVA("java", "Java (JADX)", "java"),
    JVM_BYTECODE("jvm_bytecode", "Java (JVM/CFR)", "java"),
    KOTLIN("kotlin", "Kotlin View", "kt"),
    SMALI("smali", "Smali", "smali"),
    NATIVE_CPP("native_cpp", "Native C++ / ELF", "h"),
    CPP_DECOMPILER("cpp_pe", "C / C++ (Deobf)", "cpp"),
    CPP_RAW("cpp_raw", "Raw / ASM (PE)", "asm"),
    GO_BINARY("go_pe", "Go (PE)", "go"),
    RUST_BINARY("rust_pe", "Rust (PE)", "rs"),
    FLUTTER("flutter", "Flutter / Dart", "txt"),
    UNITY("unity", "Unity", "txt"),
    REACT_NATIVE("react_native", "React Native", "js"),
    GODOT("godot", "Godot", "gd"),
    DOTNET("dotnet", "C# / .NET IL", "cs"),
    FSHARP("fsharp", "F# (.NET IL)", "fs"),
    VISUAL_BASIC("vb", "Visual Basic (.NET)", "vb"),
    PYTHON("python", "Python", "py"),
    LUA("lua", "Lua", "lua"),
    FLASH("flash", "ActionScript (SWF)", "as"),
    ELECTRON("electron", "Electron (ASAR)", "js"),
    TAURI("tauri", "Tauri (Rust + Web)", "json"),
    WASM("wasm", "WebAssembly (WASM)", "wat"),
    IOS_MACH_O("ios_macho", "iOS / Mach-O", "swift"),
    RAW_INFO("raw", "Inspector / Hex", "txt")
}

@Serializable
enum class MemoryTier(val label: String, val maxConcurrency: Int, val cacheMultiplier: Float) {
    NORMAL("Normal", maxConcurrency = 2, cacheMultiplier = 1.0f),
    CONSTRAINED("Constrained (2 GB envelope)", maxConcurrency = 1, cacheMultiplier = 0.45f),
    CRITICAL("Critical Pressure", maxConcurrency = 1, cacheMultiplier = 0.10f)
}

@Serializable
enum class NodeKind(val label: String) {
    FOLDER("Folder"),
    DEX_CLASS("Class"),
    JVM_CLASS("Java Class"),
    PYTHON_MODULE("Python"),
    LUA_SCRIPT("Lua"),
    MANIFEST("Manifest"),
    RESOURCE_XML("XML Resource"),
    RESOURCE_TABLE("Resource Table"),
    NATIVE_LIB("Native SO"),
    ASSET("Asset"),
    SCRIPT_SOURCE("Script"),
    JS_BUNDLE("JS Bundle"),
    FLUTTER_AOT("Dart AOT"),
    UNITY_META("Unity Meta"),
    GODOT_PCK("Godot PCK"),
    GRADLE_META("Project Meta"),
    DOTNET_ASSEMBLY(".NET PE"),
    DOTNET_PROJECT("VS Project"),
    DOTNET_CLASS("C# Class"),
    DOTNET_FSHARP("F# Unit"),
    DOTNET_VB("VB Unit"),
    PE_NATIVE("Native PE"),
    CPP_UNIT("C/C++ Unit"),
    CPP_HEADER("C/C++ Header"),
    GO_PACKAGE("Go Package"),
    RUST_CRATE("Rust Crate"),
    FLASH_SWF("Flash SWF"),
    ACTIONSCRIPT("ActionScript"),
    ELECTRON_FILE("Electron File"),
    TAURI_FILE("Tauri Asset"),
    TAURI_CONFIG("Tauri Config"),
    WASM_MODULE("WASM Module"),
    IOS_BINARY("Mach-O Binary"),
    IOS_SYMBOL("iOS Class"),
    PLIST("Info.plist"),
    UNKNOWN("Binary")
}

@Serializable
data class MemorySnapshot(
    val jvmUsedMb: Long,
    val jvmMaxMb: Long,
    val jvmFreeMb: Long,
    val systemAvailableMb: Long,
    val systemTotalMb: Long,
    val isLowMemory: Boolean,
    val tier: MemoryTier,
    val maxConcurrency: Int,
    val cacheUsedKb: Int,
    val cacheLimitKb: Int,
    val lastTrimLevel: Int = 0,
    val totalPssMb: Long = 0L,
    val nativePssMb: Long = 0L,
    val dalvikPssMb: Long = 0L,
    val cacheHits: Long = 0L,
    val cacheMisses: Long = 0L
)

@Serializable
data class ArchiveEntryMeta(
    val path: String,
    val compressedSize: Long,
    val uncompressedSize: Long,
    val crc32: Long,
    val method: Int,
    val isDirectory: Boolean
)

@Serializable
data class DexClassSummary(
    val descriptor: String,
    val binaryName: String,
    val packageName: String,
    val simpleName: String,
    val dexEntryName: String,
    val accessFlags: Int,
    val superDescriptor: String?,
    val interfaceCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val hasKotlinMetadata: Boolean,
    val isComposeGenerated: Boolean,
    val isFrameworkCode: Boolean
)

@Serializable
data class DexIndexSummary(
    val dexEntryName: String,
    val version: String,
    val fileSizeBytes: Int,
    val stringCount: Int,
    val typeCount: Int,
    val protoCount: Int,
    val fieldCount: Int,
    val methodCount: Int,
    val classCount: Int,
    val kotlinAnnotatedCount: Int,
    val composeClassCount: Int
)

@Serializable
data class LanguageDetectionResult(
    val primaryLanguage: String,
    val scores: Map<String, Float>,
    val evidence: List<String>
)

@Serializable
data class FrameworkDetectionResult(
    val primaryFramework: String,
    val detectedFrameworks: List<String>,
    val confidenceByFramework: Map<String, Float>,
    val evidence: List<String>,
    val isIl2Cpp: Boolean? = null
)

@Serializable
data class ConfidenceReport(
    val overallScore: Float,
    val packageHierarchyScore: Float,
    val frameworkMatchScore: Float,
    val sourceRecoveryScore: Float,
    val resourceClassificationScore: Float,
    val assetExtractionScore: Float,
    val notes: List<String>
)

@Serializable
data class ReconstructedNode(
    val projectId: String,
    val virtualPath: String,
    val rawArchivePath: String?,
    val displayName: String,
    val parentPath: String,
    val kind: NodeKind,
    val provenance: SourceProvenance,
    val recommendedBackend: BackendType,
    val sizeBytes: Long,
    val confidence: Float,
    val isFrameworkGenerated: Boolean,
    val summary: String = ""
)

@Serializable
data class ReconstructionOutput(
    val backend: BackendType,
    val title: String,
    val virtualPath: String,
    val content: String,
    val provenance: SourceProvenance,
    val confidence: Float,
    val isTruncated: Boolean = false,
    val truncationNote: String? = null,
    val metadataNotes: List<String> = emptyList(),
    val availableBackends: List<BackendType> = emptyList(),
    val durationMs: Long = 0L,
    val peakDeltaKb: Long = 0L,
    val isFallbackStub: Boolean = false
)

@Serializable
data class ElfInspection(
    val architecture: String,
    val abiName: String,
    val elfClass: String,
    val endianness: String,
    val fileType: String,
    val programHeaderCount: Int,
    val sectionHeaderCount: Int,
    val soname: String?,
    val neededLibraries: List<String>,
    val jniEntrypoints: List<String>,
    val exportedSymbols: List<String>,
    val importedSymbols: List<String>,
    val hasDebugSymbols: Boolean,
    val sections: List<String>,
    val isStructuredParse: Boolean
)

@Serializable
data class BenchmarkResult(
    val timestampMs: Long,
    val idleHeapMb: Double,
    val archiveInspectionDeltaMb: Double,
    val dexIndexingDeltaMb: Double,
    val classDecompilationDeltaMb: Double,
    val nativeInspectionDeltaMb: Double = 0.0,
    val exportStreamDeltaMb: Double,
    val totalPssMb: Double = 0.0,
    val postOperationRecoveredMb: Double,
    val durationMs: Long,
    val notes: String
)

@Serializable
data class CorpusValidationReport(
    val projectId: String,
    val matchedTemplateId: String,
    val corpusVersion: String,
    val packageHierarchyAccuracy: Float,
    val classIdentificationAccuracy: Float,
    val resourceIdentificationAccuracy: Float,
    val assetExtractionAccuracy: Float,
    val frameworkIdentificationAccuracy: Float,
    val folderStructureAccuracy: Float,
    val overallScore: Float,
    val matchedSignals: List<String>,
    val missingSignals: List<String>
)

sealed interface AnalysisProgress {
    data object Idle : AnalysisProgress
    data class Working(val stage: String, val detail: String, val fraction: Float) : AnalysisProgress
    data class Error(val message: String) : AnalysisProgress
    data class Completed(val projectId: String, val projectName: String) : AnalysisProgress
}
