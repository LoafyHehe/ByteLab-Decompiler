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
        isIosMachO: Boolean = false,
        jvmClassCount: Int = 0,
        pythonCount: Int = 0,
        luaCount: Int = 0,
        dotNetDialectLabels: List<String> = emptyList(),
        isSwf: Boolean = false,
        isAsar: Boolean = false,
        electronVersion: String? = null,
        goBinaryCount: Int = 0,
        rustBinaryCount: Int = 0,
        fileExt: String = "",
        isTauri: Boolean = false,
        tauriVersionLabel: String? = null,
        wasmCount: Int = 0
    ): FrameworkDetectionResult {
        val scores = LinkedHashMap<String, Float>()
        val evidence = ArrayList<String>()
        var isIl2Cpp: Boolean? = null

        val composeClasses = dexSummaries.sumOf { it.composeClassCount }
        val kotlinClasses = dexSummaries.sumOf { it.kotlinAnnotatedCount }
        val hasComposeString = stringSamples.any { it.contains("androidx.compose") || it.contains("androidx/compose") }

        if (isAsar) {
            val label = if (!electronVersion.isNullOrBlank()) "Electron (v$electronVersion)" else "Electron App (.asar)"
            scores[label] = 0.98f
            evidence.add("Electron ASAR Chromium Pickle archive detected")
        }

        if (isTauri) {
            val label = tauriVersionLabel?.takeIf { it.isNotBlank() } ?: "Tauri (Rust + WebView)"
            scores[label] = 0.98f
            evidence.add("Tauri application structure / runtime markers verified")
        }

        if (wasmCount > 0) {
            scores["WebAssembly Module (WASM)"] = 0.95f
            evidence.add("$wasmCount .wasm binary module(s) detected for WAT/pseudocode lifting")
        }

        if (isSwf || signals.swfEntries.isNotEmpty()) {
            scores["Adobe Flash (SWF / ActionScript)"] = 0.97f
            evidence.add("Flash SWF container & ActionScript bytecode tags detected")
        }

        if (jvmClassCount > 0 && dexSummaries.isEmpty()) {
            val label = when {
                signals.isWar || fileExt == "war" -> "Java Web Archive (WAR)"
                signals.isEar || fileExt == "ear" -> "Java Enterprise (EAR)"
                signals.isAar || fileExt == "aar" -> "Android Library (AAR)"
                fileExt == "class" -> "JVM Class Bytecode"
                else -> "Java Archive (JAR)"
            }
            scores[label] = 0.97f
            evidence.add("$jvmClassCount JVM bytecode class(es) indexed for CFR decompilation")
        }

        if (signals.nestedApkEntries.isNotEmpty()) {
            scores["Split Android Bundle (${fileExt.uppercase().ifBlank { "XAPK" }})"] = 0.96f
            evidence.add("${signals.nestedApkEntries.size} split/base APK(s) discovered inside bundle")
        } else if (signals.isAab || fileExt == "aab") {
            scores["Android App Bundle (AAB)"] = 0.96f
            evidence.add("AAB module layout (base/dex/) detected")
        }

        if (pythonCount > 0) {
            scores["Python Runtime / Bytecode"] = 0.96f
            evidence.add("$pythonCount Python script/bytecode module(s) detected")
        }

        if (luaCount > 0) {
            scores["Lua VM / Bytecode"] = 0.95f
            evidence.add("$luaCount Lua script/chunk module(s) detected")
        }

        if (managedDotNetCount > 0 && dexSummaries.isEmpty()) {
            val label = when {
                dotNetDialectLabels.any { it.contains("F#") } -> ".NET / F# Assembly"
                dotNetDialectLabels.any { it.contains("Visual Basic") } -> ".NET / Visual Basic Assembly"
                else -> ".NET / C# Assembly"
            }
            scores[label] = 0.98f
            evidence.add("Managed CLI/.NET BSJB metadata header verified ($label)")
        } else if (goBinaryCount > 0 && dexSummaries.isEmpty()) {
            scores["Compiled Go Binary (PE)"] = 0.96f
            evidence.add("Go buildinfo / .gopclntab function table verified")
        } else if (rustBinaryCount > 0 && dexSummaries.isEmpty()) {
            scores["Compiled Rust Binary (PE)"] = 0.95f
            evidence.add("Rust panic / Cargo crate / symbol metadata verified")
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
