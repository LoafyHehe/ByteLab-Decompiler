package com.example.core.engine

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import java.util.zip.ZipFile

/**
 * Pure-JVM Unity / Godot / Unreal / Game Asset Browser (Feature #9).
 * Catalogs bundled textures, audio clips, shaders, UnityFS bundles, global-metadata.dat,
 * and Godot .pck resources without requiring external native tools.
 */
object GameAssetInspector {

    enum class AssetKind(val label: String) {
        TEXTURE("Texture"),
        AUDIO("Audio"),
        SHADER("Shader"),
        UNITY_BUNDLE("Unity Bundle"),
        UNITY_METADATA("Unity IL2CPP Metadata"),
        GODOT_PACK("Godot PCK"),
        MESH_OR_DATA("Model / Data")
    }

    data class GameAssetEntry(
        val archivePath: String,
        val displayName: String,
        val kind: AssetKind,
        val sizeBytes: Long,
        val previewDetail: String
    )

    data class GameAssetCatalog(
        val engineLabel: String,
        val entries: List<GameAssetEntry>,
        val textureCount: Int,
        val audioCount: Int,
        val shaderCount: Int,
        val bundleCount: Int,
        val unityVersion: String? = null
    )

    fun inspectArchive(archiveFile: File): GameAssetCatalog {
        if (!archiveFile.exists() || !StreamingArchiveReader().isZipArchive(archiveFile)) {
            return GameAssetCatalog("Standalone Binary", emptyList(), 0, 0, 0, 0)
        }
        val items = ArrayList<GameAssetEntry>()
        var hasUnity = false
        var hasGodot = false
        var hasUnreal = false
        var detectedUnityVer: String? = null

        runCatching {
            ZipFile(archiveFile).use { zf ->
                val entries = zf.entries().asSequence().filter { !it.isDirectory }.toList()
                for (entry in entries) {
                    val path = entry.name
                    val lower = path.lowercase()
                    val name = path.substringAfterLast('/')

                    if (lower.contains("unity") || lower.endsWith(".assets") || lower.endsWith(".ress") || name == "global-metadata.dat") {
                        hasUnity = true
                    }
                    if (lower.endsWith(".pck") || lower.endsWith(".tscn") || lower.endsWith(".tres") || lower.endsWith(".res") || lower.endsWith(".ctex") || lower.endsWith(".stex")) {
                        hasGodot = true
                    }
                    if (lower.endsWith(".pak") && lower.contains("ue4")) hasUnreal = true

                    val effectiveName = MediaSignatureDetector.stripImportSuffix(name)
                    val effLower = effectiveName.lowercase()

                    val kind: AssetKind? = when {
                        name == "global-metadata.dat" -> AssetKind.UNITY_METADATA
                        effLower.endsWith(".assets") || effLower.endsWith(".unity3d") || effLower.endsWith(".bundle") || effLower.endsWith(".ress") -> AssetKind.UNITY_BUNDLE
                        effLower.endsWith(".pck") || effLower.endsWith(".tscn") || effLower.endsWith(".tres") || effLower.endsWith(".res") -> AssetKind.GODOT_PACK
                        effLower.endsWith(".png") || effLower.endsWith(".jpg") || effLower.endsWith(".jpeg") ||
                            effLower.endsWith(".webp") || effLower.endsWith(".ktx") || effLower.endsWith(".astc") ||
                            effLower.endsWith(".dds") || effLower.endsWith(".tga") || effLower.endsWith(".ctex") || effLower.endsWith(".stex") -> AssetKind.TEXTURE
                        effLower.endsWith(".ogg") || effLower.endsWith(".wav") || effLower.endsWith(".mp3") ||
                            effLower.endsWith(".aac") || effLower.endsWith(".flac") || effLower.endsWith(".bank") ||
                            effLower.endsWith(".ogv") || effLower.endsWith(".oggvorbisstr") -> AssetKind.AUDIO
                        effLower.endsWith(".shader") || effLower.endsWith(".glsl") || effLower.endsWith(".hlsl") ||
                            effLower.endsWith(".spv") || effLower.endsWith(".frag") || effLower.endsWith(".vert") -> AssetKind.SHADER
                        effLower.endsWith(".obj") || effLower.endsWith(".fbx") || effLower.endsWith(".glb") || effLower.endsWith(".gltf") -> AssetKind.MESH_OR_DATA
                        else -> null
                    }
                    if (kind == null) continue

                    val detail = when (kind) {
                        AssetKind.UNITY_METADATA -> {
                            val header = zf.getInputStream(entry).use { it.readNBytes(32) }
                            parseIl2CppHeaderSummary(header)
                        }
                        AssetKind.UNITY_BUNDLE -> {
                            val header = zf.getInputStream(entry).use { it.readNBytes(256) }
                            val uSummary = GodotAndUnityParser.parseUnityHeader(header, entry.size.coerceAtLeast(0L))
                            if (detectedUnityVer == null) detectedUnityVer = uSummary.unityVersion
                            uSummary.formatLabel + (uSummary.unityVersion?.let { " • Unity $it" } ?: "")
                        }
                        AssetKind.GODOT_PACK -> when {
                            effLower.endsWith(".tscn") || effLower.endsWith(".tres") -> {
                                val text = zf.getInputStream(entry).use { String(it.readNBytes(4096), StandardCharsets.UTF_8) }
                                val scene = GodotAndUnityParser.parseGodotTextResource(text)
                                "${scene.headerKind} • ${scene.nodes.size} nodes, ${scene.extResources.size} ext refs"
                            }
                            effLower.endsWith(".res") -> {
                                val header = zf.getInputStream(entry).use { it.readNBytes(64) }
                                GodotAndUnityParser.parseGodotBinaryResHeader(header).lineSequence().firstOrNull() ?: "Godot binary resource"
                            }
                            else -> {
                                val header = zf.getInputStream(entry).use { it.readNBytes(32) }
                                parseGodotPckHeader(header)
                            }
                        }
                        AssetKind.TEXTURE -> {
                            val header = zf.getInputStream(entry).use { it.readNBytes(32) }
                            val sig = MediaSignatureDetector.detectBytes(header, name, entry.size.coerceAtLeast(0L))
                            if (sig.extensionMismatch) "⚠ ${sig.mismatchNote}" else "${sig.displayName} (${sig.magicHex.take(11)})"
                        }
                        AssetKind.AUDIO -> {
                            val header = zf.getInputStream(entry).use { it.readNBytes(256) }
                            val sig = MediaSignatureDetector.detectBytes(header, name, entry.size.coerceAtLeast(0L))
                            if (sig.extensionMismatch) "⚠ ${sig.mismatchNote}" else sig.displayName
                        }
                        AssetKind.SHADER -> "${effectiveName.substringAfterLast('.').uppercase()} GPU shader"
                        AssetKind.MESH_OR_DATA -> "${effectiveName.substringAfterLast('.').uppercase()} 3D asset"
                    }
                    items.add(
                        GameAssetEntry(
                            archivePath = path,
                            displayName = name,
                            kind = kind,
                            sizeBytes = entry.size.coerceAtLeast(0L),
                            previewDetail = detail
                        )
                    )
                }
            }
        }

        val engineLabel = when {
            hasUnity -> if (detectedUnityVer != null) "Unity ($detectedUnityVer)" else "Unity Engine"
            hasGodot -> "Godot Engine"
            hasUnreal -> "Unreal Engine"
            else -> "App Assets & Media"
        }

        return GameAssetCatalog(
            engineLabel = engineLabel,
            entries = items.sortedBy { it.kind.ordinal },
            textureCount = items.count { it.kind == AssetKind.TEXTURE },
            audioCount = items.count { it.kind == AssetKind.AUDIO },
            shaderCount = items.count { it.kind == AssetKind.SHADER },
            bundleCount = items.count { it.kind == AssetKind.UNITY_BUNDLE || it.kind == AssetKind.UNITY_METADATA || it.kind == AssetKind.GODOT_PACK },
            unityVersion = detectedUnityVer
        )
    }

    private fun parseIl2CppHeaderSummary(header: ByteArray): String {
        if (header.size < 8) return "IL2CPP metadata"
        val buf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val sanity = buf.int
        val version = buf.int
        return if (sanity == -89056337 /* 0xFAB11BAF */) {
            "IL2CPP global-metadata v$version (valid sanity 0xFAB11BAF)"
        } else {
            "Metadata blob (${header.size}+ bytes)"
        }
    }

    private fun parseUnityFsHeader(header: ByteArray): Pair<String, String?> {
        val ascii = String(header, StandardCharsets.US_ASCII)
        return if (ascii.startsWith("UnityFS")) {
            val parts = ascii.split('\u0000').filter { it.isNotBlank() }
            val ver = parts.getOrNull(2)?.takeIf { it.any { c -> c.isDigit() } }
            "UnityFS bundle${ver?.let { " • Unity $it" } ?: ""}" to ver
        } else if (ascii.startsWith("UnityWeb") || ascii.startsWith("UnityRaw")) {
            "Legacy Unity asset archive" to null
        } else {
            "Unity serialized data / resource stream" to null
        }
    }

    private fun parseGodotPckHeader(header: ByteArray): String {
        if (header.size < 24) return "Godot PCK pack"
        val magic = String(header, 0, 4, StandardCharsets.US_ASCII)
        return if (magic == "GDPC") {
            val buf = ByteBuffer.wrap(header, 4, 20).order(ByteOrder.LITTLE_ENDIAN)
            val fmt = buf.int
            val maj = buf.int
            val min = buf.int
            val patch = buf.int
            "GDPC v$fmt (Godot $maj.$min.$patch)"
        } else {
            "Godot resource pack"
        }
    }
}
