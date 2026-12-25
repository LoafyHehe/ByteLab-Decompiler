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
        iosObjcCount: Int = 0,
        jvmClassCount: Int = 0,
        pythonCount: Int = 0,
        pythonVersionLabel: String? = null,
        luaCount: Int = 0,
        luaVersionLabel: String? = null,
        dotNetDialectLabels: List<String> = emptyList(),
        flashScriptCount: Int = 0,
        isAsar: Boolean = false,
        goBinaryCount: Int = 0,
        rustBinaryCount: Int = 0,
        isTauri: Boolean = false,
        wasmCount: Int = 0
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

        if (jvmClassCount > 0) {
            scores["Java (JVM Bytecode)"] = 0.96f
            evidence.add("$jvmClassCount JVM .class file(s) parsed (CFR bytecode decompiler)")
        }

        if (pythonCount > 0) {
            val label = pythonVersionLabel?.let { "Python ($it)" } ?: "Python"
            scores[label] = 0.96f
            evidence.add("$pythonCount Python script/bytecode module(s) detected${pythonVersionLabel?.let { " ($it)" } ?: ""}")
        }

        if (luaCount > 0) {
            val label = luaVersionLabel?.let { "Lua ($it)" } ?: "Lua"
            scores[label] = 0.95f
            evidence.add("$luaCount Lua script/bytecode chunk(s) detected${luaVersionLabel?.let { " ($it)" } ?: ""}")
        }

        if (signals.fsharpSources.isNotEmpty() || dotNetDialectLabels.any { it.contains("F#", ignoreCase = true) }) {
            scores["F# (.NET)"] = 0.97f
            evidence.add("F# source or FSharp.Core .NET assembly detected")
        }
        if (signals.vbSources.isNotEmpty() || dotNetDialectLabels.any { it.contains("Visual Basic", ignoreCase = true) }) {
            scores["Visual Basic (.NET)"] = 0.97f
            evidence.add("Visual Basic source or Microsoft.VisualBasic .NET assembly detected")
        }

        if (managedDotNetCount > 0 &&
            dotNetDialectLabels.none { it.contains("F#") || it.contains("Visual Basic") }
        ) {
            scores["C# (.NET IL)"] = 0.97f
            evidence.add("$managedDotNetCount managed .NET CLR assembly / BSJB metadata table(s) parsed")
        }

        if (goBinaryCount > 0) {
            scores["Go (Windows PE)"] = 0.95f
            evidence.add("$goBinaryCount compiled Go PE binary with .gopclntab / buildinfo detected")
        }

        if (rustBinaryCount > 0) {
            scores["Rust (Windows PE)"] = 0.94f
            evidence.add("$rustBinaryCount compiled Rust PE binary with panic/crate/symbol metadata detected")
        }

        val pureCppPeCount = (nativePeCount - goBinaryCount - rustBinaryCount).coerceAtLeast(0)
        if (pureCppPeCount > 0) {
            scores["C / C++ (Windows PE)"] = if (managedDotNetCount > 0) 0.45f else 0.92f
            evidence.add("$pureCppPeCount unmanaged Windows PE binary (PE/PDB/RTTI/x86 CFG lifter)")
        }

        if (flashScriptCount > 0 || signals.swfEntries.isNotEmpty()) {
            scores["ActionScript (Flash SWF)"] = 0.96f
            evidence.add("Flash SWF container inspected ($flashScriptCount ActionScript / ABC tags)")
        }

        if (isAsar) {
            scores["JavaScript / TypeScript (Electron)"] = 0.95f
            evidence.add("Electron ASAR archive unpacked")
        }

        if (isTauri) {
            scores["Rust + Web (Tauri)"] = 0.96f
            evidence.add("Tauri v1/v2 desktop/web bundle or Rust+WRY runtime markers detected")
        }

        if (wasmCount > 0) {
            scores["WebAssembly (WASM)"] = 0.95f
            evidence.add("$wasmCount WebAssembly (.wasm) binary module(s) decoded")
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
            val firstLower = signals.originalTextSources.first().path.lowercase()
            val guessed = when {
                firstLower.endsWith(".rs") -> "Rust"
                firstLower.endsWith(".go") -> "Go"
                firstLower.endsWith(".cpp") || firstLower.endsWith(".c") || firstLower.endsWith(".hpp") || firstLower.endsWith(".h") -> "C / C++"
                firstLower.endsWith(".py") -> "Python"
                firstLower.endsWith(".lua") -> "Lua"
                firstLower.endsWith(".fs") || firstLower.endsWith(".fsx") -> "F#"
                firstLower.endsWith(".vb") -> "Visual Basic"
                else -> "Plain-text Source"
            }
            scores[guessed] = 0.95f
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
