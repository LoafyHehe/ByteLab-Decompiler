package com.example.core.engine

/**
 * Computes transparent reconstruction confidence metrics without overstating
 * what can be recovered from compiled/stripped binaries.
 */
class SourceConfidenceAnalyzer {

    fun evaluate(
        signals: SourceMetadataAnalyzer.ArchiveSignals,
        framework: FrameworkDetectionResult,
        dexSummaries: List<DexIndexSummary>,
        nodes: List<ReconstructedNode>
    ): ConfidenceReport {
        val totalClasses = dexSummaries.sumOf { it.classCount }
        val fileNodes = nodes.filter { it.kind != NodeKind.FOLDER }
        val jvmClasses = fileNodes.count { it.kind == NodeKind.JVM_CLASS }
        val dotNetClasses = fileNodes.count {
            it.kind == NodeKind.DOTNET_CLASS || it.kind == NodeKind.DOTNET_FSHARP || it.kind == NodeKind.DOTNET_VB
        }
        val scriptModules = fileNodes.count {
            it.kind == NodeKind.PYTHON_MODULE || it.kind == NodeKind.LUA_SCRIPT ||
                it.kind == NodeKind.ACTIONSCRIPT || it.kind == NodeKind.ELECTRON_FILE ||
                it.kind == NodeKind.TAURI_FILE
        }
        val tauriNodes = fileNodes.count { it.kind == NodeKind.TAURI_FILE || it.kind == NodeKind.TAURI_CONFIG }
        val recoveredNativeUnits = fileNodes.count {
            it.kind == NodeKind.CPP_UNIT || it.kind == NodeKind.GO_PACKAGE || it.kind == NodeKind.RUST_CRATE
        }
        val nativePeCount = fileNodes.count { it.kind == NodeKind.PE_NATIVE }
        val iosBinaryCount = fileNodes.count { it.kind == NodeKind.IOS_BINARY || it.kind == NodeKind.IOS_SYMBOL }
        val origCount = fileNodes.count { it.provenance == SourceProvenance.ORIGINAL_SOURCE }
        val decompCount = fileNodes.count { it.provenance == SourceProvenance.DECOMPILED_REPRESENTATION }
        val metaCount = fileNodes.count { it.provenance == SourceProvenance.RECONSTRUCTED_METADATA }
        val genCount = fileNodes.count { it.provenance == SourceProvenance.GENERATED_APPROXIMATION }

        val packageScore = when {
            totalClasses > 0 || dotNetClasses > 0 || jvmClasses > 0 -> 0.90f
            scriptModules > 0 -> 0.92f
            signals.isIosIpa -> 0.86f
            signals.originalTextSources.isNotEmpty() -> 0.98f
            signals.hasGodot || signals.hasReactNative -> 0.78f
            recoveredNativeUnits > 0 -> 0.76f
            else -> 0.55f
        }

        val fwScore = framework.confidenceByFramework.values.maxOrNull() ?: 0.50f

        val sourceRecoveryScore = when {
            fileNodes.isEmpty() -> 0f
            origCount > 0 && origCount >= fileNodes.size / 2 -> 0.95f
            jvmClasses > 0 -> 0.86f
            dotNetClasses > 0 -> 0.84f
            scriptModules > 0 -> 0.82f
            signals.hasFlutterAot && signals.originalTextSources.isEmpty() -> 0.25f
            signals.hasUnityIl2Cpp && signals.originalTextSources.isEmpty() -> 0.30f
            signals.hasReactNative && signals.jsBundles.isNotEmpty() -> 0.72f
            totalClasses > 0 -> (0.58f + (if (dexSummaries.sumOf { it.kotlinAnnotatedCount } > 0) 0.14f else 0.08f))
            recoveredNativeUnits > 0 -> if (decompCount > 0) 0.74f else 0.52f
            iosBinaryCount > 0 -> 0.48f
            nativePeCount > 0 -> 0.42f
            else -> 0.40f
        }

        val resourceScore = when {
            signals.hasManifest && signals.hasArsc && signals.xmlResources.isNotEmpty() -> 0.88f
            signals.isIosIpa && signals.plistEntries.isNotEmpty() -> 0.86f
            signals.hasManifest && signals.xmlResources.isNotEmpty() -> 0.80f
            signals.hasManifest || signals.assets.isNotEmpty() -> 0.68f
            else -> 0.45f
        }

        val assetScore = when {
            signals.assets.isNotEmpty() -> 0.96f
            signals.nativeLibs.isNotEmpty() || signals.peAssemblies.isNotEmpty() -> 0.88f
            else -> 0.70f
        }

        val overall = (packageScore * 0.20f + fwScore * 0.20f + sourceRecoveryScore * 0.28f +
            resourceScore * 0.18f + assetScore * 0.14f).coerceIn(0f, 1f)

        val notes = ArrayList<String>()
        notes.add("Original recovered: $origCount • Decompiled: $decompCount • Metadata: $metaCount • Binary/Generated: $genCount")
        if (jvmClasses > 0) {
            notes.add("Decompiled $jvmClasses JVM .class file(s) via CFR bytecode analyzer.")
        }
        if (dotNetClasses > 0) {
            notes.add("Reconstructed $dotNetClasses .NET type(s) from CLR BSJB metadata & CIL bytecode.")
        }
        if (scriptModules > 0) {
            notes.add("Analyzed $scriptModules script/bytecode/archive unit(s) (Python/Lua/ActionScript/Electron/Tauri).")
        }
        if (tauriNodes > 0) {
            notes.add("Tauri bundle detected ($tauriNodes node(s)): frontend assets & config are extracted verbatim where accessible; compiled Rust machine code cannot be automatically restored to original .rs source.")
        }
        if (recoveredNativeUnits > 0 || nativePeCount > 0) {
            notes.add("Windows PE native binary inspected via PE32+/PDB/RTTI/Go pclntab/Rust crates & x86/x64 CFG lifting (pseudocode marked honestly).")
        }
        if (iosBinaryCount > 0) {
            notes.add("iOS Mach-O / IPA parsed for Info.plist, linked frameworks, ObjC classes, and Swift symbols (arm64 machine code is not decompiled).")
        }
        if (signals.hasFlutterAot) {
            notes.add("Flutter AOT snapshots contain compiled machine code; original Dart source is unavailable unless packaged.")
        }
        if (signals.hasUnityIl2Cpp) {
            notes.add("Unity IL2CPP strips C# IL bodies into native machine code; metadata headers only.")
        }
        if (signals.nativeLibs.isNotEmpty()) {
            notes.add("Native .so ELF symbols and JNI entrypoints are inspected honestly without fabricating C++ bodies.")
        }
        if (totalClasses > 0) {
            notes.add("Original comments, local variable names, and exact source formatting were stripped during compilation.")
        }

        return ConfidenceReport(
            overallScore = overall,
            packageHierarchyScore = packageScore,
            frameworkMatchScore = fwScore,
            sourceRecoveryScore = sourceRecoveryScore,
            resourceClassificationScore = resourceScore,
            assetExtractionScore = assetScore,
            notes = notes
        )
    }
}
