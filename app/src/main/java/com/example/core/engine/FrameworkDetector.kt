package com.example.core.engine

/**
 * Identifies Android frameworks and game engines deterministically using binary evidence
 * and versioned ReferenceCorpusManager fingerprints.
 */
class FrameworkDetector(
    private val corpusManager: ReferenceCorpusManager
) {
    fun detect(
        signals: SourceMetadataAnalyzer.ArchiveSignals,
        dexSummaries: List<DexIndexSummary>,
        stringSamples: List<String>,
        managedDotNetCount: Int = 0,
        nativePeCount: Int = 0,
        iosLinkedDylibs: List<String> = emptyList(),
        isIosMachO: Boolean = false
    ): FrameworkDetectionResult {
        val scores = LinkedHashMap<String, Float>()
        val evidence = ArrayList<String>()
        var isIl2Cpp: Boolean? = null

        val composeClasses = dexSummaries.sumOf { it.composeClassCount }
        val kotlinClasses = dexSummaries.sumOf { it.kotlinAnnotatedCount }
        val hasComposeString = stringSamples.any { it.contains("androidx.compose") || it.contains("androidx/compose") }

        if (managedDotNetCount > 0 && dexSummaries.isEmpty()) {
            scores[".NET / C# Assembly"] = 0.98f
            evidence.add("Managed CLI/.NET BSJB metadata header verified")
        } else if (nativePeCount > 0 && dexSummaries.isEmpty()) {
            scores["Native Windows PE (C/C++)"] = 0.94f
            evidence.add("Unmanaged PE32/PE32+ binary without .NET CLR header")
        }

        if (signals.isIosIpa || isIosMachO) {
            val hasSwiftUi = iosLinkedDylibs.any { it.contains("SwiftUI") } || stringSamples.any { it.contains("SwiftUI") }
            val hasUiKit = iosLinkedDylibs.any { it.contains("UIKit") }
            when {
                hasSwiftUi -> {
                    scores["iOS SwiftUI"] = 0.95f
                    evidence.add("Linked SwiftUI framework in Mach-O load commands")
                }
                hasUiKit -> {
                    scores["iOS UIKit (Mach-O)"] = 0.93f
                    evidence.add("Linked UIKit framework in Mach-O load commands")
                }
                else -> {
                    scores["iOS Native (Mach-O)"] = 0.91f
                    evidence.add("iOS IPA / Mach-O binary inspected")
                }
            }
        }

        if (signals.hasFlutterAot) {
            scores["Flutter"] = 0.97f
            evidence.add("Flutter binary / assets bundle detected")
        }

        if (signals.hasUnityIl2Cpp) {
            scores["Unity (IL2CPP)"] = 0.98f
            isIl2Cpp = true
            evidence.add("IL2CPP binary / global-metadata.dat detected")
        } else if (signals.hasUnityMono) {
            scores["Unity (Mono)"] = 0.96f
            isIl2Cpp = false
            evidence.add("Unity Mono runtime / Managed DLL assemblies detected")
        }

        if (signals.hasReactNative) {
            val label = if (signals.hasHermes) "React Native (Hermes)" else "React Native"
            scores[label] = 0.96f
            evidence.add("React Native JS/Hermes bundle artifacts detected")
        }

        if (signals.hasGodot) {
            scores["Godot Engine"] = 0.96f
            evidence.add("Godot native runtime or .pck pack detected")
        }

        if (composeClasses > 0 || hasComposeString) {
            val conf = (0.72f + (minOf(composeClasses, 40) / 40f) * 0.25f).coerceAtMost(0.97f)
            scores["Jetpack Compose"] = conf
            evidence.add("$composeClasses Compose-annotated/generated class(es) detected")
        }

        if (kotlinClasses > 0) {
            scores["Kotlin Android"] = (0.60f + minOf(kotlinClasses, 50) * 0.006f).coerceAtMost(0.92f)
            evidence.add("$kotlinClasses Kotlin @Metadata classes present")
        }

        if (signals.dexEntries.isNotEmpty() && kotlinClasses == 0 && scores.isEmpty()) {
            scores["Java Android"] = 0.85f
            evidence.add("Standard Dalvik bytecode without Kotlin @Metadata")
        }

        if (signals.nativeLibs.isNotEmpty() && signals.dexEntries.isEmpty()) {
            scores["Native C++ (NDK)"] = 0.90f
            evidence.add("Standalone ELF shared library artifacts detected")
        }

        // Reinforce using compact Reference Corpus fingerprints (deterministic rules, not ML)
        val corpus = corpusManager.loadCorpusIfNeeded()
        val entryPaths = (signals.nativeLibs + signals.assets + signals.jsBundles + signals.pckFiles + signals.peAssemblies).map { it.path }
        for (fp in corpus.fingerprints) {
            val pathHits = fp.pathMarkers.count { marker -> entryPaths.any { it.contains(marker, ignoreCase = true) } }
            val classHits = fp.classMarkers.count { marker -> stringSamples.any { it.contains(marker, ignoreCase = true) } }
            if (pathHits + classHits > 0) {
                val boost = minOf((pathHits * 0.12f) + (classHits * 0.10f), 0.25f)
                val existing = scores[fp.framework] ?: 0.55f
                scores[fp.framework] = (existing + boost).coerceAtMost(0.99f)
                evidence.add("Corpus match [${fp.id}]: $pathHits path / $classHits symbol marker(s)")
            }
        }

        val sorted = scores.entries.sortedByDescending { it.value }
        val primary = sorted.firstOrNull()?.key ?: "Generic Binary / Archive"
        return FrameworkDetectionResult(
            primaryFramework = primary,
            detectedFrameworks = sorted.map { it.key },
            confidenceByFramework = sorted.associate { it.key to it.value },
            evidence = evidence.distinct(),
            isIl2Cpp = isIl2Cpp
        )
    }
}
