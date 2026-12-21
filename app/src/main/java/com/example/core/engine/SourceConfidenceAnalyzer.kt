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
        val origCount = fileNodes.count { it.provenance == SourceProvenance.ORIGINAL_SOURCE }
        val decompCount = fileNodes.count { it.provenance == SourceProvenance.DECOMPILED_REPRESENTATION }
        val metaCount = fileNodes.count { it.provenance == SourceProvenance.RECONSTRUCTED_METADATA }
        val genCount = fileNodes.count { it.provenance == SourceProvenance.GENERATED_APPROXIMATION }

        val packageScore = when {
            totalClasses > 0 -> 0.90f
            signals.originalTextSources.isNotEmpty() -> 0.98f
            signals.hasGodot || signals.hasReactNative -> 0.78f
            else -> 0.55f
        }

        val fwScore = framework.confidenceByFramework.values.maxOrNull() ?: 0.50f

        val sourceRecoveryScore = when {
            fileNodes.isEmpty() -> 0f
            origCount > 0 && origCount >= fileNodes.size / 2 -> 0.95f
            signals.hasFlutterAot && signals.originalTextSources.isEmpty() -> 0.25f
            signals.hasUnityIl2Cpp && signals.originalTextSources.isEmpty() -> 0.30f
            signals.hasReactNative && signals.jsBundles.isNotEmpty() -> 0.72f
            totalClasses > 0 -> (0.58f + (if (dexSummaries.sumOf { it.kotlinAnnotatedCount } > 0) 0.14f else 0.08f))
            else -> 0.40f
        }

        val resourceScore = when {
            signals.hasManifest && signals.hasArsc && signals.xmlResources.isNotEmpty() -> 0.88f
            signals.hasManifest && signals.xmlResources.isNotEmpty() -> 0.80f
            signals.hasManifest || signals.assets.isNotEmpty() -> 0.68f
            else -> 0.45f
        }

        val assetScore = when {
            signals.assets.isNotEmpty() -> 0.96f
            signals.nativeLibs.isNotEmpty() -> 0.88f
            else -> 0.70f
        }

        val overall = (packageScore * 0.20f + fwScore * 0.20f + sourceRecoveryScore * 0.28f +
            resourceScore * 0.18f + assetScore * 0.14f).coerceIn(0f, 1f)

        val notes = ArrayList<String>()
        notes.add("Original recovered: $origCount • Decompiled: $decompCount • Metadata: $metaCount • Binary/Generated: $genCount")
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
