package com.example.core.engine

import com.android.tools.smali.dexlib2.iface.ClassDef
import com.android.tools.smali.dexlib2.iface.value.ArrayEncodedValue
import com.android.tools.smali.dexlib2.iface.value.IntEncodedValue
import com.android.tools.smali.dexlib2.iface.value.StringEncodedValue

/**
 * Extracts structured Kotlin @Metadata, Jetpack Compose, coroutine, and framework
 * markers directly from DEX class annotations and archive entries.
 */
class SourceMetadataAnalyzer {

    data class KotlinClassMetadata(
        val kind: Int,
        val kindLabel: String,
        val metadataVersion: String,
        val data1Count: Int,
        val data2Sample: List<String>,
        val hasCoroutines: Boolean,
        val isDataClassCandidate: Boolean,
        val hasCompanionObject: Boolean,
        val hasExtensionHint: Boolean,
        val isComposeAnnotated: Boolean
    )

    fun extractKotlinMetadata(classDef: ClassDef): KotlinClassMetadata? {
        val metaAnn = classDef.annotations.firstOrNull { it.type == "Lkotlin/Metadata;" } ?: return null
        var kind = 1
        var mv = listOf(1, 0, 0)
        var d1Count = 0
        val d2Sample = ArrayList<String>(48)

        for (elem in metaAnn.elements) {
            when (elem.name) {
                "k" -> (elem.value as? IntEncodedValue)?.let { kind = it.value }
                "mv" -> (elem.value as? ArrayEncodedValue)?.let { arr ->
                    mv = arr.value.mapNotNull { (it as? IntEncodedValue)?.value }
                }
                "d1" -> (elem.value as? ArrayEncodedValue)?.let { arr ->
                    d1Count = arr.value.size
                }
                "d2" -> (elem.value as? ArrayEncodedValue)?.let { arr ->
                    arr.value.take(64).forEach { v ->
                        val s = (v as? StringEncodedValue)?.value
                        if (!s.isNullOrEmpty() && !s.startsWith("\u0000")) {
                            d2Sample.add(s)
                        }
                    }
                }
            }
        }

        val kindLabel = when (kind) {
            1 -> "Class / Object / Interface"
            2 -> "File Facade (top-level functions/properties)"
            3 -> "Synthetic Class (lambda / coroutine / suspend)"
            4 -> "Multi-file Class Facade"
            5 -> "Multi-file Class Part"
            else -> "Unknown Kotlin Metadata (k=$kind)"
        }

        val methodNames = classDef.methods.map { it.name }.toSet()
        val isDataClass = methodNames.contains("component1") &&
            methodNames.any { it.startsWith("copy") } &&
            methodNames.contains("equals") &&
            methodNames.contains("hashCode")

        val hasCompanion = classDef.fields.any { it.name == "Companion" } ||
            d2Sample.any { it == "Companion" }

        val hasCoroutines = classDef.methods.any { m ->
            m.parameterTypes.any { it.toString().contains("kotlin/coroutines/Continuation") }
        } || d2Sample.any { it.contains("Continuation") || it.contains("Coroutine") }

        val hasExtension = kind == 2 || classDef.methods.any { m ->
            m.parameters.isNotEmpty() && (m.accessFlags and 0x0008) != 0 &&
                !m.name.startsWith("<") &&
                (m.name.startsWith("to") || m.name.startsWith("as") || d2Sample.contains(m.name))
        }

        val isCompose = classDef.annotations.any {
            it.type.contains("StabilityInferred") || it.type.contains("Composable")
        } || classDef.methods.any { m ->
            m.annotations.any { it.type == "Landroidx/compose/runtime/Composable;" }
        }

        return KotlinClassMetadata(
            kind = kind,
            kindLabel = kindLabel,
            metadataVersion = mv.joinToString("."),
            data1Count = d1Count,
            data2Sample = d2Sample,
            hasCoroutines = hasCoroutines,
            isDataClassCandidate = isDataClass,
            hasCompanionObject = hasCompanion,
            hasExtensionHint = hasExtension,
            isComposeAnnotated = isCompose
        )
    }

    /**
     * Collects structural summary indicators from an archive's entry table.
     */
    fun summarizeArchive(entries: List<ArchiveEntryMeta>): ArchiveSignals {
        // Matches root classes.dex (APK), base/dex/classes.dex (AAB), feature/dex/classes.dex
        val dexEntries = entries.filter {
            !it.isDirectory && it.path.matches(Regex("""^(?:.*/)?classes\d*\.dex$"""))
        }
        val nestedApkEntries = entries.filter {
            !it.isDirectory && it.path.endsWith(".apk", ignoreCase = true)
        }
        val nestedJarEntries = entries.filter {
            !it.isDirectory && it.path.endsWith(".jar", ignoreCase = true)
        }
        val jvmClassEntries = entries.filter {
            !it.isDirectory && it.path.endsWith(".class", ignoreCase = true)
        }
        val pythonEntries = entries.filter {
            !it.isDirectory && (it.path.endsWith(".py", ignoreCase = true) ||
                it.path.endsWith(".pyc", ignoreCase = true) ||
                it.path.endsWith(".pyo", ignoreCase = true))
        }
        val luaEntries = entries.filter {
            !it.isDirectory && (it.path.endsWith(".lua", ignoreCase = true) ||
                it.path.endsWith(".luau", ignoreCase = true) ||
                it.path.endsWith(".luac", ignoreCase = true) ||
                it.path.endsWith(".lub", ignoreCase = true))
        }
        val fsharpSources = entries.filter {
            !it.isDirectory && (it.path.endsWith(".fs", ignoreCase = true) ||
                it.path.endsWith(".fsi", ignoreCase = true) ||
                it.path.endsWith(".fsx", ignoreCase = true))
        }
        val vbSources = entries.filter {
            !it.isDirectory && it.path.endsWith(".vb", ignoreCase = true)
        }
        val swfEntries = entries.filter {
            !it.isDirectory && it.path.endsWith(".swf", ignoreCase = true)
        }
        val isAar = entries.any { it.path == "classes.jar" } && entries.any { it.path == "AndroidManifest.xml" }
        val isAab = entries.any { it.path.startsWith("base/dex/") || it.path == "BundleConfig.pb" }
        val isWar = entries.any { it.path.startsWith("WEB-INF/") }
        val isEar = entries.any { it.path.startsWith("META-INF/application.xml") }

        val nativeLibs = entries.filter { !it.isDirectory && it.path.endsWith(".so", ignoreCase = true) }
        val xmlRes = entries.filter {
            !it.isDirectory && (it.path.startsWith("res/") || it.path.contains("/res/")) && it.path.endsWith(".xml", ignoreCase = true)
        }
        val assets = entries.filter { !it.isDirectory && (it.path.startsWith("assets/") || it.path.contains("/assets/")) }
        val originalTextSources = entries.filter { !it.isDirectory && isLikelyOriginalSource(it.path) }
        val hasManifest = entries.any { it.path == "AndroidManifest.xml" || it.path.endsWith("/AndroidManifest.xml") }
        val hasArsc = entries.any { it.path == "resources.arsc" || it.path.endsWith("/resources.arsc") || it.path.endsWith(".pb") }
        val hasFlutterAot = entries.any {
            it.path.contains("libflutter.so") ||
                it.path.contains("libapp.so") ||
                it.path.contains("flutter_assets/") ||
                it.path.contains("Flutter.framework/") ||
                it.path.contains("App.framework/")
        }
        val hasUnityIl2Cpp = entries.any {
            it.path.contains("libil2cpp.so") ||
                it.path.contains("global-metadata.dat") ||
                it.path.contains("UnityFramework.framework/")
        }
        val hasUnityMono = entries.any { it.path.contains("libmono") || it.path.contains("assets/bin/Data/Managed/") }
        val hasReactNative = entries.any {
            val p = it.path.lowercase()
            p.contains("index.android.bundle") ||
                p.contains("main.jsbundle") ||
                p.endsWith(".hbc") ||
                p.endsWith(".jsbundle") ||
                p.endsWith(".bundle.js") ||
                p.contains("libhermes.so") ||
                p.contains("libreactnative") ||
                p.contains("libjsc.so") ||
                p.contains("hermes.framework/")
        }
        val hasGodot = entries.any {
            it.path.contains("libgodot_android.so") ||
                it.path.endsWith(".pck", ignoreCase = true) ||
                it.path.contains("project.godot")
        }
        val hasHermes = entries.any {
            val p = it.path.lowercase()
            p.contains("libhermes.so") || p.contains("hermes.framework/") || p.endsWith(".hbc") || p.endsWith(".hermes")
        }
        val jsBundles = entries.filter {
            !it.isDirectory && (it.path.endsWith(".bundle", ignoreCase = true) ||
                it.path.endsWith(".js", ignoreCase = true) ||
                it.path.endsWith(".cjs", ignoreCase = true) ||
                it.path.endsWith(".mjs", ignoreCase = true) ||
                it.path.endsWith(".jsbundle", ignoreCase = true) ||
                it.path.endsWith(".hbc", ignoreCase = true) ||
                it.path.endsWith(".hermes", ignoreCase = true))
        }
        val pckFiles = entries.filter { !it.isDirectory && it.path.endsWith(".pck", ignoreCase = true) }
        val peAssemblies = entries.filter {
            !it.isDirectory && (it.path.endsWith(".dll", ignoreCase = true) || it.path.endsWith(".exe", ignoreCase = true))
        }

        // iOS IPA bundle signals: Payload/<AppName>.app/...
        val appDirPrefix = entries.firstNotNullOfOrNull { entry ->
            val match = Regex("""^(Payload/[^/]+\.app/)""").find(entry.path)
            match?.groupValues?.get(1)
        }
        val isIosIpa = appDirPrefix != null ||
            entries.any { it.path.endsWith(".mobileprovision", ignoreCase = true) || it.path.contains(".framework/") }
        val plistEntries = entries.filter { !it.isDirectory && it.path.endsWith(".plist", ignoreCase = true) }
        val mobileProvisionEntries = entries.filter { !it.isDirectory && it.path.endsWith(".mobileprovision", ignoreCase = true) }
        val iosFrameworks = entries.mapNotNull { entry ->
            val m = Regex("""Frameworks/([^/]+\.framework)/""").find(entry.path)
            m?.groupValues?.get(1)
        }.distinct().sorted()

        val abis = nativeLibs.mapNotNull { path ->
            val match = Regex("""lib/([^/]+)/""").find(path.path)
            match?.groupValues?.get(1)
        }.distinct().sorted()

        return ArchiveSignals(
            dexEntries = dexEntries,
            nativeLibs = nativeLibs,
            xmlResources = xmlRes,
            assets = assets,
            originalTextSources = originalTextSources,
            hasManifest = hasManifest,
            hasArsc = hasArsc,
            hasFlutterAot = hasFlutterAot,
            hasUnityIl2Cpp = hasUnityIl2Cpp,
            hasUnityMono = hasUnityMono,
            hasReactNative = hasReactNative,
            hasGodot = hasGodot,
            hasHermes = hasHermes,
            jsBundles = jsBundles,
            pckFiles = pckFiles,
            abis = abis,
            peAssemblies = peAssemblies,
            isIosIpa = isIosIpa,
            ipaAppDir = appDirPrefix,
            plistEntries = plistEntries,
            iosFrameworks = iosFrameworks,
            mobileProvisionEntries = mobileProvisionEntries,
            nestedApkEntries = nestedApkEntries,
            nestedJarEntries = nestedJarEntries,
            jvmClassEntries = jvmClassEntries,
            pythonEntries = pythonEntries,
            luaEntries = luaEntries,
            fsharpSources = fsharpSources,
            vbSources = vbSources,
            swfEntries = swfEntries,
            isAar = isAar,
            isAab = isAab,
            isWar = isWar,
            isEar = isEar
        )
    }

    data class ArchiveSignals(
        val dexEntries: List<ArchiveEntryMeta>,
        val nativeLibs: List<ArchiveEntryMeta>,
        val xmlResources: List<ArchiveEntryMeta>,
        val assets: List<ArchiveEntryMeta>,
        val originalTextSources: List<ArchiveEntryMeta>,
        val hasManifest: Boolean,
        val hasArsc: Boolean,
        val hasFlutterAot: Boolean,
        val hasUnityIl2Cpp: Boolean,
        val hasUnityMono: Boolean,
        val hasReactNative: Boolean,
        val hasGodot: Boolean,
        val hasHermes: Boolean,
        val jsBundles: List<ArchiveEntryMeta>,
        val pckFiles: List<ArchiveEntryMeta>,
        val abis: List<String>,
        val peAssemblies: List<ArchiveEntryMeta> = emptyList(),
        val isIosIpa: Boolean = false,
        val ipaAppDir: String? = null,
        val plistEntries: List<ArchiveEntryMeta> = emptyList(),
        val iosFrameworks: List<String> = emptyList(),
        val mobileProvisionEntries: List<ArchiveEntryMeta> = emptyList(),
        val nestedApkEntries: List<ArchiveEntryMeta> = emptyList(),
        val nestedJarEntries: List<ArchiveEntryMeta> = emptyList(),
        val jvmClassEntries: List<ArchiveEntryMeta> = emptyList(),
        val pythonEntries: List<ArchiveEntryMeta> = emptyList(),
        val luaEntries: List<ArchiveEntryMeta> = emptyList(),
        val fsharpSources: List<ArchiveEntryMeta> = emptyList(),
        val vbSources: List<ArchiveEntryMeta> = emptyList(),
        val swfEntries: List<ArchiveEntryMeta> = emptyList(),
        val isAar: Boolean = false,
        val isAab: Boolean = false,
        val isWar: Boolean = false,
        val isEar: Boolean = false
    )

    companion object {
        private val originalSourceExts = setOf(
            ".kt", ".java", ".kts", ".dart", ".ts", ".tsx", ".js", ".mjs", ".cjs", ".html", ".htm", ".css", ".json",
            ".cs", ".fs", ".fsi", ".fsx", ".vb", ".py", ".lua", ".as", ".swift", ".m", ".mm",
            ".gd", ".cpp", ".cc", ".hpp", ".h", ".c", ".rs", ".go", ".glsl", ".gdshader", ".md", ".pro", ".properties", ".yaml", ".yml"
        )

        fun isLikelyOriginalSource(path: String): Boolean {
            val lower = path.lowercase()
            return originalSourceExts.any { lower.endsWith(it) } &&
                !lower.contains(".min.") &&
                !lower.contains("bundle")
        }
    }
}
