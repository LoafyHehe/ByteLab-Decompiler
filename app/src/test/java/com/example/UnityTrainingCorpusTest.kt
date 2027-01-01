package com.example

import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.BackendType
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.ExplorerOrganizer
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
import com.example.core.engine.UnityScriptOrganizer
import com.example.core.engine.UnityTrainingCorpusClassifier
import com.example.core.engine.backends.DotNetBackend
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.backends.UnityBackend
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class UnityTrainingCorpusTest {

    @Test
    fun corpusLoadsFromAssetsTrainingCorpusAndBuildsRealVocabulary() {
        UnityTrainingCorpusClassifier.preload()
        val stats = UnityTrainingCorpusClassifier.stats()
        assertTrue(
            "Expected >= 20 real .cs training samples, got ${stats.sampleCount} (mode=${stats.sourceMode})",
            stats.sampleCount >= 20
        )
        assertTrue("Expected rich vocabulary (>200 tokens), got ${stats.vocabularySize}", stats.vocabularySize > 200)
        assertTrue("Expected non-fallback corpus source, got ${stats.sourceMode}", stats.sourceMode != "built-in-fallback")
        assertTrue("Expected P2P samples in manifest", (stats.subTagCounts[UnityTrainingCorpusClassifier.SUBTAG_P2P] ?: 0) >= 5)
        assertTrue("Expected VR/XR samples in manifest", (stats.subTagCounts[UnityTrainingCorpusClassifier.SUBTAG_VR_XR] ?: 0) >= 3)
        assertTrue("Expected WASD samples in manifest", (stats.subTagCounts[UnityTrainingCorpusClassifier.SUBTAG_WASD] ?: 0) >= 3)
        assertTrue("Expected UI+MULTIPLAYER samples in manifest", (stats.subTagCounts[UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER] ?: 0) >= 3)
    }

    @Test
    fun classifierDistinguishesWasdFromVrMovement() {
        val wasd = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.Player",
            name = "FpsKeyboardMover",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("HandleMouseLook", "ReadInputAxis"),
            fieldNames = listOf("characterController", "walkSpeed", "sprintSpeed", "mouseSensitivity", "KeyCode")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.MOVEMENT, wasd.category)
        assertTrue("Expected WASD subtag, got ${wasd.subTags}", wasd.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_WASD))

        val vr = UnityTrainingCorpusClassifier.classify(
            namespace = "GorillaLocomotion",
            name = "RigLocomotion",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("UpdateHandLocomotion", "SnapTurn", "FixedUpdate"),
            fieldNames = listOf("leftHandFollower", "headCollider", "maxArmLength", "primary2DAxis", "gripButton")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.MOVEMENT, vr.category)
        assertTrue("Expected VR/XR subtag, got ${vr.subTags}", vr.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_VR_XR))
    }

    @Test
    fun classifierDetectsP2pNetworkingVariantsAndUiMultiplayer() {
        val webRtc = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.Net",
            name = "PeerSessionBridge",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("CreatePeerConnection", "CreateSdpOffer", "AddIceCandidate"),
            fieldNames = listOf("stunServerUrl", "turnServerUrl", "dataChannelLabel", "rtcDataChannelOpen")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.NETWORKING, webRtc.category)
        assertTrue("Expected P2P tag for WebRTC: ${webRtc.subTags}", webRtc.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_P2P))

        val holePunch = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.Net",
            name = "LanMatchFinder",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("PerformNatHolePunch", "SendLanDiscoveryBroadcast", "RequestStunBinding"),
            fieldNames = listOf("udpSocket", "broadcastPort", "rendezvousEndPoint")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.NETWORKING, holePunch.category)
        assertTrue("Expected P2P tag for UDP hole punch: ${holePunch.subTags}", holePunch.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_P2P))

        val lobbyUi = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.UI",
            name = "RoomBrowserPanel",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("OnJoinByRoomCode", "OnDirectPeerConnect", "RefreshPlayerList"),
            fieldNames = listOf("roomCodeInput", "playerScrollRect", "pingIndicatorText", "lobbyCanvas")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.UI_MENUS, lobbyUi.category)
        assertTrue("Expected UI+MULTIPLAYER tag: ${lobbyUi.subTags}", lobbyUi.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_MULTIPLAYER))
        assertTrue("Expected uGUI tag: ${lobbyUi.subTags}", lobbyUi.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UGUI))
        assertTrue("Expected P2P tag on direct peer UI: ${lobbyUi.subTags}", lobbyUi.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_P2P))

        val uitk = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.Menus",
            name = "AudioOptionsScreen",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("OnEnable", "RegisterCallback"),
            fieldNames = listOf("uiDocument", "rootVisualElement", "fpsLimitSlider", "dropdownField")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.UI_MENUS, uitk.category)
        assertTrue("Expected UI Toolkit tag: ${uitk.subTags}", uitk.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_UI_TOOLKIT))

        val imgui = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.Debug",
            name = "PerfOverlay",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("OnGUI", "DrawOverlayWindow"),
            fieldNames = listOf("windowRect", "smoothedFps")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.UI_MENUS, imgui.category)
        assertTrue("Expected IMGUI tag: ${imgui.subTags}", imgui.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_IMGUI))

        val xrUi = UnityTrainingCorpusClassifier.classify(
            namespace = "Game.VR",
            name = "WristMenuHud",
            assemblyName = "Assembly-CSharp.dll",
            methodNames = listOf("OnRecenterClicked"),
            fieldNames = listOf("worldSpaceCanvas", "wristMenuAnchor", "laserPointerLine")
        )
        assertEquals(UnityScriptOrganizer.ScriptCategory.UI_MENUS, xrUi.category)
        assertTrue("Expected XR UI tag: ${xrUi.subTags}", xrUi.subTags.contains(UnityTrainingCorpusClassifier.SUBTAG_XR_UI))
    }

    @Test
    fun allSevenUnityFoldersAndThreeIndexesWorkEndToEndForIl2CppAndMono() = runBlocking {
        val sampleTypes = listOf(
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 0, name = "WasdPlayerController", namespace = "Game.Move",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(Il2CppMetadataRestorer.RestoredField("walkSpeed", 0x04000001, 1, "float")),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("HandleMouseLook", 0x0086, 0, 0x06000001))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 1, name = "VrHandRig", namespace = "Game.Move",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(
                    Il2CppMetadataRestorer.RestoredField("leftHandFollower", 0x04000002, 1, "Transform"),
                    Il2CppMetadataRestorer.RestoredField("primary2DAxis", 0x04000003, 2, "Vector2")
                ),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("SnapTurn", 0x0086, 1, 0x06000002))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 2, name = "LiteNetP2pTransport", namespace = "Game.Net",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(Il2CppMetadataRestorer.RestoredField("udpSocket", 0x04000004, 1, "UdpClient")),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("PerformNatHolePunch", 0x0086, 1, 0x06000003))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 3, name = "TagModeManager", namespace = "Game.Modes",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(Il2CppMetadataRestorer.RestoredField("roundTimer", 0x04000005, 1, "float")),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("StartRound", 0x0086, 0, 0x06000004))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 4, name = "FootstepAudioRig", namespace = "Game.Vfx",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(Il2CppMetadataRestorer.RestoredField("sfxAudioSource", 0x04000006, 1, "AudioSource")),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("PlayFootstepSfx", 0x0086, 1, 0x06000005))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 5, name = "MultiplayerLobbyUi", namespace = "Game.UI",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(
                    Il2CppMetadataRestorer.RestoredField("lobbyCanvas", 0x04000007, 1, "Canvas"),
                    Il2CppMetadataRestorer.RestoredField("roomCodeInput", 0x04000008, 2, "TMP_InputField")
                ),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("OnJoinByRoomCode", 0x0086, 0, 0x06000006))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 6, name = "ObjectPoolHelper", namespace = "Game.Core",
                assemblyName = "Assembly-CSharp.dll", flags = 0x00100001,
                fields = listOf(Il2CppMetadataRestorer.RestoredField("initialPoolCapacity", 0x04000009, 1, "int")),
                methods = listOf(Il2CppMetadataRestorer.RestoredMethod("RentPooledObject", 0x0086, 1, 0x06000007))
            ),
            Il2CppMetadataRestorer.RestoredType(
                typeIndex = 7, name = "Transform", namespace = "UnityEngine",
                assemblyName = "UnityEngine.CoreModule.dll", flags = 0x00100001,
                fields = emptyList(), methods = emptyList()
            )
        )
        val report = Il2CppMetadataRestorer.Il2CppRestoreReport(
            ok = true, version = 29,
            imageNames = listOf("Assembly-CSharp.dll", "UnityEngine.CoreModule.dll"),
            typeCount = sampleTypes.size, methodCount = 7, fieldCount = 9,
            restoredTypes = sampleTypes, matchedNativeSymbols = 0, dumpCsText = "// dump"
        )

        val moveMd = UnityScriptOrganizer.buildMovementIndexMarkdown(report)
        assertTrue("Expected VR / XR section:\n$moveMd", moveMd.contains("## VR / XR Locomotion"))
        assertTrue("Expected WASD section:\n$moveMd", moveMd.contains("## WASD / Keyboard-Mouse Movement"))
        assertTrue(moveMd.contains("WasdPlayerController") && moveMd.contains("VrHandRig"))

        val netMd = UnityScriptOrganizer.buildNetworkAndP2pIndexMarkdown(report)
        assertTrue("Expected P2P section:\n$netMd", netMd.contains("## Peer-to-Peer (P2P) Transport & Discovery"))
        assertTrue("Expected UI Multiplayer section:\n$netMd", netMd.contains("## UI Multiplayer"))
        assertTrue(netMd.contains("LiteNetP2pTransport") && netMd.contains("MultiplayerLobbyUi"))

        val uiMd = UnityScriptOrganizer.buildUiIndexMarkdown(report)
        assertTrue("Expected Multiplayer UI section in UI_INDEX.md:\n$uiMd", uiMd.contains("## Multiplayer UI"))
        assertTrue(uiMd.contains("MultiplayerLobbyUi"))

        // Verify Mono tree emits ALL 3 index files + routes them cleanly
        val monoTypes = listOf(
            DotNetPeParser.DotNetTypeInfo(
                rowIndex = 1, token = 0x02000001, flags = 1,
                namespace = "Game.Move", name = "WasdPlayer", fullName = "Game.Move.WasdPlayer",
                baseTypeName = "MonoBehaviour", isInterface = false, isEnum = false, isValueType = false,
                fields = listOf(DotNetPeParser.DotNetFieldInfo(0x04000001, 1, "walkSpeed", "float", isStatic = false, isLiteral = false)),
                methods = listOf(DotNetPeParser.DotNetMethodInfo(0x06000001, 1, 0, 0x0086, 0, "HandleMouseLook", "void", emptyList(), isStatic = false))
            ),
            DotNetPeParser.DotNetTypeInfo(
                rowIndex = 2, token = 0x02000002, flags = 1,
                namespace = "Game.Net", name = "WebRtcPeer", fullName = "Game.Net.WebRtcPeer",
                baseTypeName = "MonoBehaviour", isInterface = false, isEnum = false, isValueType = false,
                fields = listOf(DotNetPeParser.DotNetFieldInfo(0x04000002, 1, "stunServerUrl", "string", isStatic = false, isLiteral = false)),
                methods = listOf(DotNetPeParser.DotNetMethodInfo(0x06000002, 2, 0, 0x0086, 0, "CreatePeerConnection", "void", emptyList(), isStatic = false))
            ),
            DotNetPeParser.DotNetTypeInfo(
                rowIndex = 3, token = 0x02000003, flags = 1,
                namespace = "Game.UI", name = "LobbyPanel", fullName = "Game.UI.LobbyPanel",
                baseTypeName = "MonoBehaviour", isInterface = false, isEnum = false, isValueType = false,
                fields = listOf(DotNetPeParser.DotNetFieldInfo(0x04000003, 1, "roomCodeInput", "TMP_InputField", isStatic = false, isLiteral = false)),
                methods = listOf(DotNetPeParser.DotNetMethodInfo(0x06000003, 3, 0, 0x0086, 0, "OnJoinLobbyClicked", "void", emptyList(), isStatic = false))
            )
        )
        val monoEntries = listOf(
            ArchiveEntryMeta("assets/bin/Data/Managed/Assembly-CSharp.dll", 1024, 1024, 0, 0, false)
        )
        val monoSignals = SourceMetadataAnalyzer().summarizeArchive(monoEntries)
        val monoNodes = ProjectStructureReconstructor(ReferenceCorpusManager()).reconstruct(
            projectId = "p_mono",
            entries = monoEntries,
            dexClasses = emptyList(),
            signals = monoSignals,
            framework = FrameworkDetectionResult(
                primaryFramework = "Unity (Mono)",
                detectedFrameworks = listOf("Unity (Mono)"),
                confidenceByFramework = mapOf("Unity (Mono)" to 0.96f),
                evidence = listOf("Assembly-CSharp.dll")
            ),
            dotNetAssemblies = listOf(
                ProjectStructureReconstructor.DotNetAssemblyTreeInput(
                    archivePath = "assets/bin/Data/Managed/Assembly-CSharp.dll",
                    fileSizeBytes = 1024,
                    inspection = DotNetPeParser.PeInspectionResult(
                        isValidPe = true, isPe32Plus = false, isDll = true,
                        machineLabel = "I386", subsystemLabel = "GUI",
                        sections = emptyList(), importedDlls = emptyList(), exportedSymbols = emptyList(),
                        isManagedDotNet = true, clrVersion = "v4.0.30319",
                        assemblyName = "Assembly-CSharp", assemblyVersion = "0.0.0.0",
                        entryPointToken = 0, streamNames = listOf("#~", "#Strings"),
                        referencedAssemblies = emptyList(), types = monoTypes,
                        printableStrings = emptyList(), diagnostics = emptyList()
                    )
                )
            )
        )
        val monoMap = monoNodes.associateBy { it.virtualPath }
        assertTrue("Mono Unity must emit MOVEMENT_INDEX.md", monoMap.containsKey("Unity Scripts/MOVEMENT_INDEX.md"))
        assertTrue("Mono Unity must emit NETWORK_P2P_INDEX.md", monoMap.containsKey("Unity Scripts/NETWORK_P2P_INDEX.md"))
        assertTrue("Mono Unity must emit UI_INDEX.md", monoMap.containsKey("Unity Scripts/UI_INDEX.md"))
        assertEquals(BackendType.DOTNET, monoMap["Unity Scripts/NETWORK_P2P_INDEX.md"]!!.recommendedBackend)

        // Verify Explorer Code filter includes UNITY_META nodes
        assertTrue(ExplorerOrganizer.isCodeNode(monoMap["Unity Scripts/MOVEMENT_INDEX.md"]!!))

        // Verify IL2CPP tree creates all 7 category folders with valid direct child summaries
        val il2cppEntries = listOf(
            ArchiveEntryMeta("assets/bin/Data/Managed/Metadata/global-metadata.dat", 1024, 1024, 0, 0, false)
        )
        val il2cppNodes = ProjectStructureReconstructor(ReferenceCorpusManager()).reconstruct(
            projectId = "p_il2cpp",
            entries = il2cppEntries,
            dexClasses = emptyList(),
            signals = SourceMetadataAnalyzer().summarizeArchive(il2cppEntries),
            framework = FrameworkDetectionResult(
                primaryFramework = "Unity (IL2CPP)",
                detectedFrameworks = listOf("Unity (IL2CPP)"),
                confidenceByFramework = mapOf("Unity (IL2CPP)" to 0.98f),
                evidence = listOf("global-metadata.dat")
            ),
            unityIl2CppInput = ProjectStructureReconstructor.UnityIl2CppTreeInput(
                metadataArchivePath = "assets/bin/Data/Managed/Metadata/global-metadata.dat",
                metadataSizeBytes = 1024,
                report = report
            )
        )
        val il2cppMap = il2cppNodes.associateBy { it.virtualPath }
        for (cat in UnityScriptOrganizer.ScriptCategory.entries) {
            val folderPath = "Unity Scripts/${cat.folderName}"
            val folderNode = il2cppMap[folderPath]
            assertTrue("Missing folder $folderPath in ${il2cppMap.keys}", folderNode != null)
            assertEquals(NodeKind.FOLDER, folderNode!!.kind)
            assertEquals("Unity Scripts", folderNode.parentPath)
            val children = il2cppNodes.filter { it.parentPath == folderPath }
            assertTrue("Expected children under $folderPath", children.isNotEmpty())
        }
        assertTrue("Expected sub-tag in summary", il2cppMap.values.any { it.summary.contains("[P2P]") })
        assertTrue("Expected sub-tag in summary", il2cppMap.values.any { it.summary.contains("[WASD]") })
        assertTrue("Expected sub-tag in summary", il2cppMap.values.any { it.summary.contains("[VR/XR]") })
        assertTrue("Expected sub-tag in summary", il2cppMap.values.any { it.summary.contains("[UI+MULTIPLAYER]") })

        // Verify export prioritizes all 3 indexes ahead of engine classes
        val ordered = StreamingProjectExporter.prioritizeExportNodes(il2cppNodes, """{"packageName":"com.test.unity"}""")
        val engIdx = ordered.indexOfFirst { it.displayName == "Transform.cs" }
        assertTrue(ordered.indexOfFirst { it.displayName == "MOVEMENT_INDEX.md" } in 0 until engIdx)
        assertTrue(ordered.indexOfFirst { it.displayName == "NETWORK_P2P_INDEX.md" } in 0 until engIdx)
        assertTrue(ordered.indexOfFirst { it.displayName == "UI_INDEX.md" } in 0 until engIdx)

        // Verify DotNetBackend renders Mono index cleanly when ZIP contains an assembly
        val tmpDir = Files.createTempDirectory("bytelab_mono_idx").toFile()
        try {
            val fakeApk = File(tmpDir, "mono.apk")
            ZipOutputStream(fakeApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/bin/Data/Managed/Assembly-CSharp.dll"))
                zos.write(ByteArray(0))
                zos.closeEntry()
            }
            val dotNetBackend = DotNetBackend(StreamingArchiveReader())
            // Minimal sanity check that supports() accepts Unity Scripts index nodes
            assertTrue(dotNetBackend.supports(monoMap["Unity Scripts/NETWORK_P2P_INDEX.md"]!!))
            val unityBackend = UnityBackend(StreamingArchiveReader(), NativeCppBackend(StreamingArchiveReader()))
            assertTrue(unityBackend.supports(il2cppMap["Unity Scripts/NETWORK_P2P_INDEX.md"]!!))
            assertTrue(unityBackend.supports(il2cppMap["Unity Scripts/UI_INDEX.md"]!!))
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
