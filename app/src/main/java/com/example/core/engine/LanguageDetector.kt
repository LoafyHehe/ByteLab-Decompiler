package com.example.core.engine

/**
 * Deterministic multi-language detector combining DEX metadata counts,
 * native library signatures, asset bundles, and reference fingerprints.
 */
class LanguageDetector {

    fun detect(
        signals: SourceMetadataAnalyzer.ArchiveSignals,
        dexSummaries: List<DexIndexSummary>,
        stringSamples: List<String>,
        managedDotNetCount: Int = 0,
        nativePeCount: Int = 0,
        iosSwiftCount: Int = 0,
        iosObjcCount: Int = 0
    ): LanguageDetectionResult {
        val scores = LinkedHashMap<String, Float>()
        val evidence = ArrayList<String>()

        val totalClasses = dexSummaries.sumOf { it.classCount }.coerceAtLeast(0)
        val totalKotlin = dexSummaries.sumOf { it.kotlinAnnotatedCount }.coerceAtLeast(0)
        val hasKotlinStdlib = stringSamples.any { it.contains("kotlin/") || it.contains("kotlin.Metadata") }

        if (totalClasses > 0) {
            val kotlinRatio = totalKotlin.toFloat() / totalClasses.toFloat()
            val kotlinScore = ((kotlinRatio * 1.6f) + if (hasKotlinStdlib) 0.25f else 0f).coerceIn(0f, 1f)
            if (kotlinScore > 0.1f) {
                scores["Kotlin"] = kotlinScore
                evidence.add("$totalKotlin/$totalClasses DEX classes carry @kotlin.Metadata")
            }
            val javaScore = ((1f - kotlinRatio * 0.7f).coerceIn(0.15f, 0.95f))
            scores["Java / Dalvik"] = javaScore
            evidence.add("${dexSummaries.size} DEX file(s) with $totalClasses indexed class defs")
        }

        if (managedDotNetCount > 0) {
            scores["C# (.NET IL)"] = 0.97f
            evidence.add("$managedDotNetCount managed .NET CLR assembly / BSJB metadata table(s) parsed")
        }

        if (nativePeCount > 0) {
            scores["C / C++ (Windows PE)"] = if (managedDotNetCount > 0) 0.45f else 0.92f
            evidence.add("$nativePeCount unmanaged Windows PE binary (no CLR header — native machine code)")
        }

        if (signals.isIosIpa || iosSwiftCount > 0 || iosObjcCount > 0) {
            when {
                iosSwiftCount > iosObjcCount -> {
                    scores["Swift (Mach-O)"] = 0.94f
                    if (iosObjcCount > 0) scores["Objective-C (Mach-O)"] = 0.72f
                }
                iosObjcCount > 0 -> {
                    scores["Objective-C (Mach-O)"] = 0.92f
                }
                else -> {
                    scores["Swift / Objective-C (iOS)"] = 0.85f
                }
            }
            evidence.add("iOS Mach-O / IPA bundle (${iosSwiftCount} Swift, ${iosObjcCount} ObjC symbols)")
        }

        if (signals.hasFlutterAot) {
            scores["Dart (AOT)"] = 0.95f
            evidence.add("Detected Flutter/Dart AOT binary or flutter_assets bundle")
        }

        if (signals.hasReactNative) {
            scores["JavaScript / TypeScript"] = if (signals.hasHermes) 0.92f else 0.88f
            evidence.add("Detected React Native runtime (${if (signals.hasHermes) "Hermes bytecode" else "JS/JSC bundle"})")
        }

        if (signals.hasUnityIl2Cpp || signals.hasUnityMono) {
            scores["C# (Unity)"] = if (signals.hasUnityMono) 0.94f else 0.86f
            evidence.add(if (signals.hasUnityIl2Cpp) "Detected Unity IL2CPP metadata" else "Detected Unity Mono managed assemblies")
        }

        if (signals.hasGodot) {
            scores["GDScript (Godot)"] = 0.90f
            evidence.add("Detected Godot runtime or .pck resource pack")
        }

        if (signals.nativeLibs.isNotEmpty()) {
            val cppScore = (0.35f + minOf(signals.nativeLibs.size, 8) * 0.06f).coerceAtMost(0.85f)
            scores["C / C++ (ELF)"] = cppScore
            evidence.add("${signals.nativeLibs.size} native .so library(s) across ${signals.abis.joinToString().ifEmpty { "unknown ABI" }}")
        }

        if (scores.isEmpty() && signals.originalTextSources.isNotEmpty()) {
            scores["Plain-text Source"] = 0.95f
            evidence.add("${signals.originalTextSources.size} embedded source file(s)")
        }

        val sorted = scores.entries.sortedByDescending { it.value }
        val primary = sorted.firstOrNull()?.key ?: "Unknown Binary"
        return LanguageDetectionResult(
            primaryLanguage = primary,
            scores = sorted.associate { it.key to it.value },
            evidence = evidence
        )
    }
}
