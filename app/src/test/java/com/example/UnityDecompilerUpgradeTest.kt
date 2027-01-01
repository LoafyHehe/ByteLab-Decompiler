package com.example

import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.BackendType
import com.example.core.engine.FrameworkDetectionResult
import com.example.core.engine.Il2CppMetadataRestorer
import com.example.core.engine.NodeKind
import com.example.core.engine.ProjectStructureReconstructor
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.SourceMetadataAnalyzer
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.StreamingProjectExporter
import com.example.core.engine.UnityAssetBundleParser
import com.example.core.engine.UnityScriptOrganizer
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.backends.ReactNativeBackend
import com.example.core.engine.backends.UnityBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UnityDecompilerUpgradeTest {

    @Test
    fun il2cppV29RealLayoutRestoresFieldsMethodsParamsLiteralsAndMovementIndex() {
        val metadata = buildRealisticIl2CppV29Metadata()
        val report = Il2CppMetadataRestorer.restore(metadata, "assets/bin/Data/Managed/Metadata/global-metadata.dat")
        assertTrue("Expected valid IL2CPP parse: ${report.error}", report.ok)
        assertEquals(29, report.version)
        assertEquals(2, report.typeCount)
        assertTrue(report.imageNames.contains("Assembly-CSharp.dll"))
        assertTrue("Expected string literal URL", report.stringLiterals.contains("https://api.gilla-game.example/movement"))

        val player = report.restoredTypes.firstOrNull { it.name == "GTPlayer" }
        assertTrue("Expected GTPlayer type restored from real v29 layout", player != null)
        assertEquals("Assembly-CSharp.dll", player!!.assemblyName)
        assertEquals("GorillaLocomotion", player.namespace)
        assertTrue("Expected jumpMultiplier field", player.fields.any { it.name == "jumpMultiplier" })
        assertTrue("Expected FixedUpdate method", player.methods.any { it.name == "FixedUpdate" })
        val applyMethod = player.methods.firstOrNull { it.name == "ApplyVelocity" }
        assertTrue("Expected ApplyVelocity method", applyMethod != null)
        assertTrue("Expected real parameter names: ${applyMethod!!.params}", applyMethod.params.contains("direction") && applyMethod.params.contains("speed"))

        val md = UnityScriptOrganizer.buildMovementIndexMarkdown(report)
        assertTrue("Expected GTPlayer in MOVEMENT_INDEX.md:\n$md", md.contains("GorillaLocomotion.GTPlayer"))
        assertTrue("Expected jumpMultiplier field in index:\n$md", md.contains("jumpMultiplier"))
        assertTrue("Expected ApplyVelocity method in index:\n$md", md.contains("ApplyVelocity(direction, speed)"))

        // Verify dump.cs prioritizes Movement & Locomotion ahead of Engine/Third-Party
        val movePos = report.dumpCsText.indexOf("class GTPlayer")
        val engPos = report.dumpCsText.indexOf("class Transform")
        assertTrue("Expected GTPlayer ($movePos) before UnityEngine.Transform ($engPos)", movePos in 0 until engPos)
    }

    @Test
    fun unityScriptOrganizerClassifiesGameFoldersCleanly() {
        assertEquals(
            UnityScriptOrganizer.ScriptCategory.MOVEMENT,
            UnityScriptOrganizer.classifyType("GorillaLocomotion", "GTPlayer", "Assembly-CSharp.dll")
        )
        assertEquals(
            UnityScriptOrganizer.ScriptCategory.MOVEMENT,
            UnityScriptOrganizer.classifyType(
                "Game", "CustomRig", "Assembly-CSharp.dll",
                methodNames = listOf("FixedUpdate", "ApplyImpulse"),
                fieldNames = listOf("maxJumpSpeed", "currentVelocity")
            )
        )
        assertEquals(
            UnityScriptOrganizer.ScriptCategory.NETWORKING,
            UnityScriptOrganizer.classifyType("Game.Net", "PhotonRoomSync", "Assembly-CSharp.dll")
        )
        assertEquals(
            UnityScriptOrganizer.ScriptCategory.UI_MENUS,
            UnityScriptOrganizer.classifyType("Game.UI", "ScoreboardPanel", "Assembly-CSharp.dll")
        )
        assertEquals(
            UnityScriptOrganizer.ScriptCategory.GAMEPLAY,
            UnityScriptOrganizer.classifyType("Game.Modes", "TagGameManager", "Assembly-CSharp.dll")
        )
        assertEquals(
            UnityScriptOrganizer.ScriptCategory.ENGINE_THIRD_PARTY,
            UnityScriptOrganizer.classifyType("UnityEngine", "Transform", "UnityEngine.CoreModule.dll")
        )
    }

    @Test
    fun unityFsAssetBundleParserDecompressesLz4DirectoryAndExposesCabAndScripts() {
        val bundleBytes = buildSyntheticLz4UnityFsBundle()
        assertTrue(UnityAssetBundleParser.isUnityBundleMagic(bundleBytes))

        val report = UnityAssetBundleParser.parseAndFormat("assets/aa/Android/player_locomotion.bundle", bundleBytes, bundleBytes.size.toLong())
        assertTrue("Expected valid UnityFS parse", report.ok)
        assertEquals("UnityFS", report.signature)
        assertEquals(7, report.formatVersion)
        assertEquals("2022.3.18f1", report.engineVersion)
        assertTrue("Expected internal CAB file decoded", report.directoryEntries.any { it.path == "CAB-gilla-locomotion" })
        assertTrue("Expected script hint in report:\n${report.formattedReport}", report.formattedReport.contains("GTPlayer.cs"))
        assertTrue("Expected asset name in report:\n${report.formattedReport}", report.formattedReport.contains("CAB-gilla-locomotion"))
    }

    @Test
    fun unityBundleRoutesToUnityBackendAndGeneratesOrganizedTreeAndIndividualCsFiles() = runBlocking {
        val tmpDir = Files.createTempDirectory("bytelab_unity_test").toFile()
        try {
            val metadata = buildRealisticIl2CppV29Metadata()
            val bundleBytes = buildSyntheticLz4UnityFsBundle()
            val apk = File(tmpDir, "gilla.apk")
            ZipOutputStream(apk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/bin/Data/Managed/Metadata/global-metadata.dat"))
                zos.write(metadata)
                zos.closeEntry()
                zos.putNextEntry(ZipEntry("assets/aa/Android/locomotion.bundle"))
                zos.write(bundleBytes)
                zos.closeEntry()
            }

            val entries = listOf(
                ArchiveEntryMeta("assets/bin/Data/Managed/Metadata/global-metadata.dat", metadata.size.toLong(), metadata.size.toLong(), 0, 0, false),
                ArchiveEntryMeta("assets/aa/Android/locomotion.bundle", bundleBytes.size.toLong(), bundleBytes.size.toLong(), 0, 0, false)
            )
            val signals = SourceMetadataAnalyzer().summarizeArchive(entries)
            val restored = Il2CppMetadataRestorer.restore(metadata, "assets/bin/Data/Managed/Metadata/global-metadata.dat")
            val nodes = ProjectStructureReconstructor(ReferenceCorpusManager()).reconstruct(
                projectId = "p_gilla",
                entries = entries,
                dexClasses = emptyList(),
                signals = signals,
                framework = FrameworkDetectionResult(
                    primaryFramework = "Unity (IL2CPP)",
                    detectedFrameworks = listOf("Unity (IL2CPP)"),
                    confidenceByFramework = mapOf("Unity (IL2CPP)" to 0.98f),
                    evidence = listOf("global-metadata.dat")
                ),
                unityIl2CppInput = ProjectStructureReconstructor.UnityIl2CppTreeInput(
                    metadataArchivePath = "assets/bin/Data/Managed/Metadata/global-metadata.dat",
                    metadataSizeBytes = metadata.size.toLong(),
                    report = restored
                )
            )

            val paths = nodes.associateBy { it.virtualPath }
            assertTrue("Expected Unity AssetBundle node in Unity Assets/AssetBundles/: ${paths.keys}", paths.containsKey("Unity Assets/AssetBundles/aa/Android/locomotion.bundle"))
            assertEquals(BackendType.UNITY, paths["Unity Assets/AssetBundles/aa/Android/locomotion.bundle"]!!.recommendedBackend)
            assertFalse("Unity .bundle must NOT be routed to App Source (JS)", paths.keys.any { it.startsWith("App Source (JS)/") })
            assertTrue("Expected MOVEMENT_INDEX.md", paths.containsKey("Unity Scripts/MOVEMENT_INDEX.md"))
            assertTrue("Expected GTPlayer.cs in Movement & Locomotion", paths.containsKey("Unity Scripts/Movement & Locomotion/GorillaLocomotion/GTPlayer.cs"))
            assertTrue("Expected UnityEngine.Transform in Engine & Third-Party", paths.containsKey("Unity Scripts/Engine & Third-Party/UnityEngine/Transform.cs"))

            // Verify exporter prioritizes MOVEMENT_INDEX.md and Movement & Locomotion ahead of engine classes
            val ordered = StreamingProjectExporter.prioritizeExportNodes(nodes, """{"packageName":"com.gilla.game"}""")
            val idxPos = ordered.indexOfFirst { it.virtualPath == "Unity Scripts/MOVEMENT_INDEX.md" }
            val playerPos = ordered.indexOfFirst { it.displayName == "GTPlayer.cs" }
            val engPos = ordered.indexOfFirst { it.displayName == "Transform.cs" }
            assertTrue("MOVEMENT_INDEX ($idxPos) < GTPlayer ($playerPos) < Transform ($engPos)", idxPos in 0 until playerPos && playerPos < engPos)

            // Verify UnityBackend renders individual GTPlayer.cs, MOVEMENT_INDEX.md, and locomotion.bundle cleanly
            val archiveReader = StreamingArchiveReader()
            val unityBackend = UnityBackend(archiveReader, NativeCppBackend(archiveReader))
            val csOut = unityBackend.reconstruct(apk, tmpDir, paths["Unity Scripts/Movement & Locomotion/GorillaLocomotion/GTPlayer.cs"]!!, null)
            assertTrue("Expected namespace GorillaLocomotion:\n${csOut.content}", csOut.content.contains("namespace GorillaLocomotion"))
            assertTrue("Expected ApplyVelocity signature:\n${csOut.content}", csOut.content.contains("ApplyVelocity(object direction, object speed)"))
            assertTrue("Expected jumpMultiplier field:\n${csOut.content}", csOut.content.contains("jumpMultiplier"))

            val idxOut = unityBackend.reconstruct(apk, tmpDir, paths["Unity Scripts/MOVEMENT_INDEX.md"]!!, null)
            assertTrue(idxOut.content.contains("GorillaLocomotion.GTPlayer"))

            val bundleOut = unityBackend.reconstruct(apk, tmpDir, paths["Unity Assets/AssetBundles/aa/Android/locomotion.bundle"]!!, null)
            assertTrue(bundleOut.content.contains("CAB-gilla-locomotion"))
            assertTrue(bundleOut.content.contains("UnityFS"))

            // Verify ReactNativeBackend safety net also decodes standalone UnityFS .bundle cleanly
            val standaloneBundle = File(tmpDir, "standalone.bundle").apply { writeBytes(bundleBytes) }
            val rnBackend = ReactNativeBackend(archiveReader)
            val fallbackNode = ReconstructedNode(
                projectId = "p_standalone",
                virtualPath = "App Source (JS)/standalone.bundle",
                rawArchivePath = "standalone.bundle",
                displayName = "standalone.bundle",
                parentPath = "App Source (JS)",
                kind = NodeKind.JS_BUNDLE,
                provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                recommendedBackend = BackendType.REACT_NATIVE,
                sizeBytes = bundleBytes.size.toLong(),
                confidence = 0.86f,
                isFrameworkGenerated = false
            )
            val rnOut = rnBackend.reconstruct(standaloneBundle, tmpDir, fallbackNode, null)
            assertEquals(BackendType.UNITY, rnOut.backend)
            assertTrue(rnOut.content.contains("CAB-gilla-locomotion"))
        } finally {
            Il2CppMetadataRestorer.clearCache()
            tmpDir.deleteRecursively()
        }
    }

    private fun buildRealisticIl2CppV29Metadata(): ByteArray {
        val strBuf = ByteArrayOutputStream()
        val strOffsets = LinkedHashMap<String, Int>()
        fun addStr(s: String): Int = strOffsets.getOrPut(s) {
            val off = strBuf.size()
            strBuf.write(s.toByteArray(Charsets.UTF_8))
            strBuf.write(0)
            off
        }

        val imgApp = addStr("Assembly-CSharp.dll")
        val imgUnity = addStr("UnityEngine.CoreModule.dll")
        val nsGorilla = addStr("GorillaLocomotion")
        val nsUnity = addStr("UnityEngine")
        val clsPlayer = addStr("GTPlayer")
        val clsTransform = addStr("Transform")
        val fldJump = addStr("jumpMultiplier")
        val mFixed = addStr("FixedUpdate")
        val mApply = addStr("ApplyVelocity")
        val pDir = addStr("direction")
        val pSpd = addStr("speed")
        val stringBytes = strBuf.toByteArray()

        val literalText = "https://api.gilla-game.example/movement"
        val literalDataBytes = literalText.toByteArray(Charsets.UTF_8)

        // Header size = 256 bytes
        val litOff = 256
        val litSize = 8
        val litDataOff = litOff + litSize
        val litDataSize = literalDataBytes.size
        val stringOff = litDataOff + litDataSize
        val stringSize = stringBytes.size
        val paramsOff = align4(stringOff + stringSize)
        val paramsSize = 2 * 12 // direction, speed
        val fieldsOff = align4(paramsOff + paramsSize)
        val fieldsSize = 1 * 12 // jumpMultiplier
        val methodsOff = align4(fieldsOff + fieldsSize)
        val methodsSize = 2 * 32 // FixedUpdate, ApplyVelocity
        val typesOff = align4(methodsOff + methodsSize)
        val typesSize = 2 * 88 // GTPlayer, Transform
        val imagesOff = align4(typesOff + typesSize)
        val imagesSize = 2 * 40 // Assembly-CSharp.dll, UnityEngine.CoreModule.dll
        val totalSize = imagesOff + imagesSize

        val raw = ByteArray(totalSize)
        val bb = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        bb.putInt(0, Il2CppMetadataRestorer.IL2CPP_METADATA_MAGIC)
        bb.putInt(4, 29)

        fun setPair(idx: Int, off: Int, size: Int) {
            bb.putInt(8 + idx * 8, off)
            bb.putInt(8 + idx * 8 + 4, size)
        }
        setPair(0, litOff, litSize)
        setPair(1, litDataOff, litDataSize)
        setPair(2, stringOff, stringSize)
        setPair(5, methodsOff, methodsSize)
        setPair(10, paramsOff, paramsSize)
        setPair(11, fieldsOff, fieldsSize)
        setPair(19, typesOff, typesSize)
        setPair(20, imagesOff, imagesSize)

        // StringLiteral[0]
        bb.putInt(litOff, literalDataBytes.size)
        bb.putInt(litOff + 4, 0)
        System.arraycopy(literalDataBytes, 0, raw, litDataOff, literalDataBytes.size)
        System.arraycopy(stringBytes, 0, raw, stringOff, stringBytes.size)

        // ParameterDefinition[0..1]: nameIndex, token, typeIndex
        bb.putInt(paramsOff + 0, pDir); bb.putInt(paramsOff + 4, 0x08000001); bb.putInt(paramsOff + 8, 1)
        bb.putInt(paramsOff + 12, pSpd); bb.putInt(paramsOff + 16, 0x08000002); bb.putInt(paramsOff + 20, 2)

        // FieldDefinition[0]: jumpMultiplier
        bb.putInt(fieldsOff + 0, fldJump); bb.putInt(fieldsOff + 4, 5); bb.putInt(fieldsOff + 8, 0x04000001)

        // MethodDefinition[0]: FixedUpdate (0 params), [1]: ApplyVelocity (2 params at paramStart=0)
        bb.putInt(methodsOff + 0, mFixed); bb.putInt(methodsOff + 12, -1); bb.putInt(methodsOff + 20, 0x06000001); bb.putShort(methodsOff + 24, 0x0086); bb.putShort(methodsOff + 30, 0)
        bb.putInt(methodsOff + 32, mApply); bb.putInt(methodsOff + 32 + 12, 0); bb.putInt(methodsOff + 32 + 20, 0x06000002); bb.putShort(methodsOff + 32 + 24, 0x0086); bb.putShort(methodsOff + 32 + 30, 2)

        // TypeDefinition[0]: GorillaLocomotion.GTPlayer (real v27-v31 layout: flags@28, fieldStart@32, methodStart@36, methodCount@64, fieldCount@68, token@84)
        bb.putInt(typesOff + 0, clsPlayer)
        bb.putInt(typesOff + 4, nsGorilla)
        bb.putInt(typesOff + 28, 0x00100001) // public class
        bb.putInt(typesOff + 32, 0)          // fieldStart
        bb.putInt(typesOff + 36, 0)          // methodStart
        bb.putShort(typesOff + 64, 2)        // methodCount
        bb.putShort(typesOff + 68, 1)        // fieldCount
        bb.putInt(typesOff + 84, 0x02000001) // TypeDef token

        // TypeDefinition[1]: UnityEngine.Transform
        val t1 = typesOff + 88
        bb.putInt(t1 + 0, clsTransform)
        bb.putInt(t1 + 4, nsUnity)
        bb.putInt(t1 + 28, 0x00100001)
        bb.putInt(t1 + 32, -1)
        bb.putInt(t1 + 36, -1)
        bb.putShort(t1 + 64, 0)
        bb.putShort(t1 + 68, 0)
        bb.putInt(t1 + 84, 0x02000002)

        // ImageDefinition[0]: Assembly-CSharp.dll (typeStart=0, typeCount=1)
        bb.putInt(imagesOff + 0, imgApp)
        bb.putInt(imagesOff + 8, 0)
        bb.putInt(imagesOff + 12, 1)
        // ImageDefinition[1]: UnityEngine.CoreModule.dll (typeStart=1, typeCount=1)
        bb.putInt(imagesOff + 40, imgUnity)
        bb.putInt(imagesOff + 48, 1)
        bb.putInt(imagesOff + 52, 1)

        return raw
    }

    private fun buildSyntheticLz4UnityFsBundle(): ByteArray {
        val dataPayload = "SerializedAsset\u0000GTPlayer.cs\u0000GorillaLocomotion/MovementRig\u0000".toByteArray(Charsets.UTF_8)
        val infoOut = ByteArrayOutputStream()
        // 16-byte hash
        infoOut.write(ByteArray(16))
        val infoBuf = ByteBuffer.allocate(4 + 10 + 4 + 20).order(ByteOrder.BIG_ENDIAN)
        infoBuf.putInt(1) // 1 block
        infoBuf.putInt(dataPayload.size) // uncomp
        infoBuf.putInt(dataPayload.size) // comp
        infoBuf.putShort(0) // uncompressed data block
        infoBuf.putInt(1) // 1 directory entry
        infoBuf.putLong(0L)
        infoBuf.putLong(dataPayload.size.toLong())
        infoBuf.putInt(4) // SerializedFile flag
        infoOut.write(infoBuf.array())
        infoOut.write("CAB-gilla-locomotion\u0000".toByteArray(Charsets.UTF_8))
        val rawInfo = infoOut.toByteArray()

        // Encode rawInfo as a single LZ4 literal-only block (safe valid LZ4)
        val lz4Info = encodeLz4LiteralsOnly(rawInfo)

        val hdrOut = ByteArrayOutputStream()
        hdrOut.write("UnityFS\u0000".toByteArray(Charsets.US_ASCII))
        hdrOut.write(ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(7).array())
        hdrOut.write("5.x.x\u0000".toByteArray(Charsets.US_ASCII))
        hdrOut.write("2022.3.18f1\u0000".toByteArray(Charsets.US_ASCII))
        val sizePos = hdrOut.size()
        // fileSize (8) + compInfo (4) + uncompInfo (4) + flags (4: LZ4=2)
        hdrOut.write(ByteArray(20))
        // Align v7 header to 16 bytes
        while (hdrOut.size() % 16 != 0) hdrOut.write(0)
        hdrOut.write(lz4Info)
        hdrOut.write(dataPayload)

        val result = hdrOut.toByteArray()
        val patch = ByteBuffer.wrap(result).order(ByteOrder.BIG_ENDIAN)
        patch.putLong(sizePos, result.size.toLong())
        patch.putInt(sizePos + 8, lz4Info.size)
        patch.putInt(sizePos + 12, rawInfo.size)
        patch.putInt(sizePos + 16, 2) // LZ4 compression
        return result
    }

    private fun encodeLz4LiteralsOnly(src: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val len = src.size
        if (len < 15) {
            out.write(len shl 4)
        } else {
            out.write(0xF0)
            var rem = len - 15
            while (rem >= 255) {
                out.write(255)
                rem -= 255
            }
            out.write(rem)
        }
        out.write(src)
        return out.toByteArray()
    }

    private fun align4(v: Int): Int = (v + 3) and 3.inv()
}
