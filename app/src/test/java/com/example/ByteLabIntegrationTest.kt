package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.AxmlDecoder
import com.example.core.engine.BackendManager
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.DexBinaryParser
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceMetadataAnalyzer
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.backends.FlutterBackend
import com.example.core.engine.backends.GodotBackend
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.backends.ReactNativeBackend
import com.example.core.engine.backends.UnityBackend
import com.example.core.integration.ByteLabShizukuUserService
import com.example.core.integration.ShizukuAccessManager
import com.example.core.nativecore.NativeBridge
import com.example.core.security.DebugDetector
import com.example.core.security.IntegrityChecker
import com.example.core.security.SecurityManager
import com.example.core.security.SignatureVerifier
import com.example.core.security.TamperDetector
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ByteLabIntegrationTest {

    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_int_test_${System.nanoTime()}").apply { mkdirs() }
        NativeBridge.clearTelemetry()
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
        NativeBridge.clearTelemetry()
    }

    @Test
    fun `native bridge reports honest fallback telemetry when shared library is absent`() {
        if (!NativeBridge.isAvailable) {
            assertNull(NativeBridge.diagnosticsJson())
            assertNull(NativeBridge.sha256File(tempDir.absolutePath))
            assertNull(NativeBridge.inspectArchiveEntriesJson(tempDir.absolutePath))
            assertNull(NativeBridge.inspectDexHeaderJson(tempDir.absolutePath))
            assertNull(NativeBridge.inspectAxmlHeaderJson(ByteArray(16)))
            assertNull(NativeBridge.inspectArscHeaderJson(ByteArray(16)))
            assertNull(NativeBridge.scanFileForSentinel(tempDir.absolutePath, "BYTELAB_TEST_MARKER"))
            assertTrue(
                "Must never claim native ops executed when libbytelab_core.so is not loaded",
                NativeBridge.executedNativeOperations().isEmpty()
            )
        } else {
            assertNotNull(NativeBridge.diagnosticsJson())
        }
    }

    @Test
    fun `arsc inspector axml decoder and dex header parser enforce safe Kotlin fallbacks`() {
        val archiveReader = StreamingArchiveReader()
        val dexParser = DexBinaryParser()
        val cache = CacheManager(spillDir = null)
        val resMgr = ResourceManager(ctx, cache)
        val backendMgr = BackendManager(
            archiveReader = archiveReader,
            dexParser = dexParser,
            metadataAnalyzer = SourceMetadataAnalyzer(),
            resourceManager = resMgr,
            cacheManager = cache
        )

        // Valid ARSC header (RES_TABLE_TYPE = 0x0002, headerSize=12, fileSize=64, pkgCount=1)
        val arsc = ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN)
        arsc.putShort(0, 0x0002)
        arsc.putShort(2, 12)
        arsc.putInt(4, 64)
        arsc.putInt(8, 1)
        val arscReport = backendMgr.inspectArscTable("resources.arsc", arsc.array(), 64L)
        assertTrue(arscReport.contains("Valid ARSC    : true"))
        assertTrue(arscReport.contains("Package Count : 1"))

        // Truncated ARSC rejected safely
        val badArsc = backendMgr.inspectArscTable("bad.arsc", ByteArray(4), 4L)
        assertTrue(badArsc.contains("Malformed or truncated"))

        // Invalid AXML falls back cleanly
        val notXml = "<plain/>".toByteArray(Charsets.UTF_8)
        assertFalse(AxmlDecoder.isBinaryXml(notXml))
        assertEquals("<plain/>", AxmlDecoder.decode(notXml))

        // Invalid DEX fileSize > actual length must be rejected
        val badDex = File(tempDir, "bad.dex")
        val dexBuf = ByteBuffer.allocate(112).order(ByteOrder.LITTLE_ENDIAN)
        dexBuf.put("dex\n039\u0000".toByteArray(Charsets.US_ASCII))
        dexBuf.position(32)
        dexBuf.putInt(999_999) // Declared size larger than 112-byte file
        dexBuf.putInt(112)
        dexBuf.putInt(0x12345678)
        badDex.writeBytes(dexBuf.array())
        assertNull(dexParser.readHeader(badDex))

        // Valid DEX header accepted
        val goodDex = File(tempDir, "good.dex")
        dexBuf.putInt(32, 112)
        goodDex.writeBytes(dexBuf.array())
        val parsed = dexParser.readHeader(goodDex)
        assertNotNull(parsed)
        assertEquals("039", parsed!!.version)
        assertEquals(112, parsed.fileSize)
    }

    @Test
    fun `release certificate pin parser and status evaluation cover all rotation cases`() {
        val pinA = "aa".repeat(32)
        val pinB = "BB:".repeat(31) + "BB"
        val parsed = SignatureVerifier.parseCertDigestPins("$pinA, $pinB, invalid-short")
        assertEquals(setOf("aa".repeat(32), "bb".repeat(32)), parsed)

        // Release build without pin -> explicit RELEASE PIN NOT CONFIGURED
        val unpinnedRelease = SignatureVerifier(emptySet()).evaluateDigests(
            packageName = "com.aistudio.bytelab.kqrmzx",
            isDebugBuild = false,
            installedDigests = listOf(pinA)
        )
        assertEquals(SignatureVerifier.PinStatus.RELEASE_PIN_NOT_CONFIGURED, unpinnedRelease.pinStatus)
        assertNull(unpinnedRelease.matchesExpectedRelease)
        assertTrue(unpinnedRelease.notes.any { it.contains("RELEASE PIN NOT CONFIGURED") })

        // Debug build without pin -> DEBUG_UNPINNED
        val unpinnedDebug = SignatureVerifier(emptySet()).evaluateDigests(
            packageName = "com.aistudio.bytelab.kqrmzx",
            isDebugBuild = true,
            installedDigests = listOf(pinA)
        )
        assertEquals(SignatureVerifier.PinStatus.DEBUG_UNPINNED, unpinnedDebug.pinStatus)

        // Rotation pin matches second digest -> RELEASE_PIN_VERIFIED
        val verified = SignatureVerifier(parsed).evaluateDigests(
            packageName = "com.aistudio.bytelab.kqrmzx",
            isDebugBuild = false,
            installedDigests = listOf("bb".repeat(32))
        )
        assertEquals(SignatureVerifier.PinStatus.RELEASE_PIN_VERIFIED, verified.pinStatus)
        assertEquals(true, verified.matchesExpectedRelease)

        // Wrong signer -> RELEASE_PIN_MISMATCH
        val mismatched = SignatureVerifier(parsed).evaluateDigests(
            packageName = "com.aistudio.bytelab.kqrmzx",
            isDebugBuild = false,
            installedDigests = listOf("cc".repeat(32))
        )
        assertEquals(SignatureVerifier.PinStatus.RELEASE_PIN_MISMATCH, mismatched.pinStatus)
        assertEquals(false, mismatched.matchesExpectedRelease)
    }

    @Test
    fun `integrity manifest verification detects modified missing assets and ABI native lib status`() {
        val manifestJson = """
            {
              "schemaVersion": 1,
              "assets": {
                "bytelab_sentinel.marker": "${"11".repeat(32)}",
                "reference-corpus/corpus-index.json": "${"22".repeat(32)}"
              },
              "optionalNativeLibs": ["libbytelab_core.so"]
            }
        """.trimIndent()
        val parsed = IntegrityChecker.parseManifest(manifestJson)
        assertNotNull(parsed)
        assertEquals(2, parsed!!.assets.size)

        val results = IntegrityChecker.verifyManifestAssets(
            expectedHashes = parsed.assets,
            actualHashes = mapOf(
                "bytelab_sentinel.marker" to "99".repeat(32), // modified
                "reference-corpus/corpus-index.json" to null   // missing
            )
        )
        val byPath = results.associateBy { it.assetPath }
        assertEquals(IntegrityChecker.AssetStatus.MODIFIED, byPath["bytelab_sentinel.marker"]?.status)
        assertEquals(IntegrityChecker.AssetStatus.MISSING, byPath["reference-corpus/corpus-index.json"]?.status)

        // TamperDetector escalates modified/missing manifest assets to HIGH
        val fakeSig = SignatureVerifier.SignatureReport(
            packageName = ctx.packageName,
            isDebugBuild = true,
            certSha256Digests = emptyList(),
            hasMultipleSigners = false,
            matchesExpectedRelease = null,
            notes = emptyList(),
            pinStatus = SignatureVerifier.PinStatus.DEBUG_UNPINNED
        )
        val integrityReport = IntegrityChecker.IntegrityReport(
            signatureReport = fakeSig,
            sourceApkReadable = true,
            sourceApkSizeBytes = 1000L,
            corpusAssetPresent = true,
            corpusAssetSha256 = "22".repeat(32),
            sentinelAssetPresent = true,
            nativeLibsChecked = 0,
            nativeCoreLoaded = false,
            issues = emptyList(),
            isIntact = false,
            manifestPresent = true,
            manifestAssetResults = results,
            nativeLibAbiStatus = IntegrityChecker.NativeLibAbiStatus.OPTIONAL_UNAVAILABLE
        )
        val tamper = TamperDetector().evaluate(ctx, integrityReport, DebugDetector().inspect(ctx))
        assertEquals(TamperDetector.Severity.HIGH, tamper.severity)
        assertTrue(tamper.suspiciousSignals.any { it.contains("bytelab_sentinel.marker") })
        assertTrue(tamper.suspiciousSignals.any { it.contains("corpus-index.json") })

        // ABI native library presence checks
        val optional = IntegrityChecker.verifyNativeLibPresence(
            zipEntryNames = listOf("classes.dex", "lib/arm64-v8a/libandroidx.graphics.path.so"),
            supportedAbis = arrayOf("arm64-v8a", "x86_64")
        )
        assertEquals(IntegrityChecker.NativeLibAbiStatus.OPTIONAL_UNAVAILABLE, optional.status)

        val mismatchAbi = IntegrityChecker.verifyNativeLibPresence(
            zipEntryNames = listOf("lib/armeabi-v7a/libbytelab_core.so"),
            supportedAbis = arrayOf("arm64-v8a")
        )
        assertEquals(IntegrityChecker.NativeLibAbiStatus.MISSING_FOR_RUNNING_ABI, mismatchAbi.status)

        val verifiedAbi = IntegrityChecker.verifyNativeLibPresence(
            zipEntryNames = listOf("lib/arm64-v8a/libbytelab_core.so", "lib/x86_64/libbytelab_core.so"),
            supportedAbis = arrayOf("arm64-v8a")
        )
        assertEquals(IntegrityChecker.NativeLibAbiStatus.VERIFIED, verifiedAbi.status)
        assertEquals(listOf("arm64-v8a"), verifiedAbi.matchedAbis)
    }

    @Test
    fun `shizuku lifecycle transitions distinguish all states and keep SAF fallback active`() {
        assertEquals(
            ShizukuAccessManager.Status.NOT_INSTALLED,
            ShizukuAccessManager.computeStatus(installed = false, binderAlive = false, preV11 = false, permissionGranted = false, serviceConnected = false)
        )
        assertEquals(
            ShizukuAccessManager.Status.INSTALLED_NOT_RUNNING,
            ShizukuAccessManager.computeStatus(installed = true, binderAlive = false, preV11 = false, permissionGranted = false, serviceConnected = false)
        )
        assertEquals(
            ShizukuAccessManager.Status.RUNNING_PERMISSION_REQUIRED,
            ShizukuAccessManager.computeStatus(installed = true, binderAlive = true, preV11 = false, permissionGranted = false, serviceConnected = false)
        )
        assertEquals(
            ShizukuAccessManager.Status.PERMISSION_GRANTED_DISCONNECTED,
            ShizukuAccessManager.computeStatus(installed = true, binderAlive = true, preV11 = false, permissionGranted = true, serviceConnected = false)
        )
        assertEquals(
            ShizukuAccessManager.Status.SERVICE_CONNECTED,
            ShizukuAccessManager.computeStatus(installed = true, binderAlive = true, preV11 = false, permissionGranted = true, serviceConnected = true)
        )

        // Live instance on Robolectric falls back cleanly to SAF without root or Shizuku
        val mgr = ShizukuAccessManager(ctx)
        val status = mgr.refreshStatus()
        assertEquals(ShizukuAccessManager.Status.NOT_INSTALLED, status)
        assertTrue(mgr.snapshot.value.isSafFallbackActive)
        assertFalse(mgr.requestPermission())
    }

    @Test
    fun `shizuku user service blocks sensitive roots and security report distinguishes four layers`() {
        val blockedPaths = listOf(
            "",
            "relative/path.apk",
            "/data/app/evil\u0000.apk",
            "/proc/self/mem",
            "/sys/kernel/debug",
            "/dev/kmsg",
            "/data/adb/magisk",
            "/data/system/locksettings.db",
            "/data/misc/wifi/WifiConfigStore.xml",
            "/data/app/../system/packages.xml",
            "/efs/imei",
            "/data/user_de/0/com.android.systemui"
        )
        blockedPaths.forEach { bad ->
            assertNull("Expected blocked path: $bad", ByteLabShizukuUserService.validatePath(bad))
        }
        assertNotNull(ByteLabShizukuUserService.validatePath("/data/app/com.demo.sample/base.apk"))
        assertNotNull(ByteLabShizukuUserService.validatePath("/storage/emulated/0/Download/sample.apk"))

        val secReport = SecurityManager(ctx).refresh(force = true)
        assertTrue(secReport.assetHashSummary.isNotBlank())
        assertTrue(secReport.releaseCertSummary.isNotBlank())
        assertTrue(secReport.nativeLibSummary.isNotBlank())
        assertTrue(secReport.runtimeIndicatorSummary.isNotBlank())
        assertTrue(secReport.disclaimer.contains("same APK"))
        assertTrue(secReport.disclaimer.contains("accidental modification"))
    }

    @Test
    fun `streaming archive copy removes partial temp file on cancellation`() {
        val src = File(tempDir, "cancel_src.apk")
        src.writeBytes(ByteArray(32 * 1024) { it.toByte() })
        val dst = File(tempDir, "cancel_dst.apk")
        val reader = StreamingArchiveReader()
        var thrown = false
        try {
            reader.copyUriToWorkspaceStreaming(
                context = ctx,
                uri = Uri.fromFile(src),
                destinationFile = dst,
                isCancelled = { true }
            )
        } catch (_: CancellationException) {
            thrown = true
        }
        assertTrue("Expected CancellationException", thrown)
        assertFalse("Partial temp file must be deleted on cancel", File(tempDir, "cancel_dst.apk.part").exists())
        assertFalse("Destination file must not remain on cancel", dst.exists())
    }

    @Test
    fun `reference corpus fixtures pass through corresponding ByteLab backends honestly`() = runTest {
        val corpusRoot = findCorpusRoot()
        assertNotNull("Expected reference-corpus directory in repo", corpusRoot)

        val corpusMgr = ReferenceCorpusManager(ctx)
        val index = corpusMgr.loadCorpusIfNeeded()
        assertTrue("Expected at least 8 corpus templates", index.templates.size >= 8)

        // Package real fixture source files from /reference-corpus into a temporary test archive
        val fixtureZip = File(tempDir, "corpus_fixtures.zip")
        val fileMap = mapOf(
            "flutter/lib/main.dart" to File(corpusRoot, "flutter/lib/main.dart"),
            "flutter/pubspec.yaml" to File(corpusRoot, "flutter/pubspec.yaml"),
            "godot/project.godot" to File(corpusRoot, "godot/project.godot"),
            "godot/scripts/mover.gd" to File(corpusRoot, "godot/scripts/mover.gd"),
            "java-native/src/main/java/org/sample/java/app/MessageService.java" to
                File(corpusRoot, "java-native/src/main/java/org/sample/java/app/MessageService.java"),
            "kotlin-native/src/main/kotlin/org/sample/kotlin/data/NoteRepository.kt" to
                File(corpusRoot, "kotlin-native/src/main/kotlin/org/sample/kotlin/data/NoteRepository.kt"),
            "jetpack-compose/src/main/kotlin/org/sample/compose/CounterScreen.kt" to
                File(corpusRoot, "jetpack-compose/src/main/kotlin/org/sample/compose/CounterScreen.kt"),
            "native-cpp/src/native_bridge.cpp" to File(corpusRoot, "native-cpp/src/native_bridge.cpp"),
            "react-native/src/App.tsx" to File(corpusRoot, "react-native/src/App.tsx"),
            "unity/Assets/Scripts/PlayerSpinner.cs" to File(corpusRoot, "unity/Assets/Scripts/PlayerSpinner.cs")
        )
        fileMap.forEach { (name, f) ->
            assertTrue("Missing corpus fixture file: $name (${f.absolutePath})", f.exists())
        }

        ZipOutputStream(fixtureZip.outputStream()).use { zos ->
            fileMap.forEach { (entryName, file) ->
                zos.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }

        val archiveReader = StreamingArchiveReader()
        val nativeCpp = NativeCppBackend(archiveReader)
        val flutter = FlutterBackend(archiveReader, nativeCpp)
        val unity = UnityBackend(archiveReader, nativeCpp)
        val rn = ReactNativeBackend(archiveReader)
        val godot = GodotBackend(archiveReader)

        // Verify source-recovering backends read verbatim fixture files with ORIGINAL_SOURCE provenance
        val flutterOut = flutter.reconstruct(
            fixtureZip, tempDir,
            node("flutter/lib/main.dart", NodeKind.FLUTTER_AOT, BackendType.FLUTTER), null
        )
        assertEquals(SourceProvenance.ORIGINAL_SOURCE, flutterOut.provenance)
        assertTrue(flutterOut.content.isNotBlank())

        val unityOut = unity.reconstruct(
            fixtureZip, tempDir,
            node("unity/Assets/Scripts/PlayerSpinner.cs", NodeKind.UNITY_META, BackendType.UNITY), null
        )
        assertEquals(SourceProvenance.ORIGINAL_SOURCE, unityOut.provenance)
        assertTrue(unityOut.content.contains("PlayerSpinner"))

        val rnOut = rn.reconstruct(
            fixtureZip, tempDir,
            node("react-native/src/App.tsx", NodeKind.JS_BUNDLE, BackendType.REACT_NATIVE), null
        )
        assertEquals(SourceProvenance.ORIGINAL_SOURCE, rnOut.provenance)
        assertTrue(rnOut.content.isNotBlank())

        val godotOut = godot.reconstruct(
            fixtureZip, tempDir,
            node("godot/scripts/mover.gd", NodeKind.GODOT_PCK, BackendType.GODOT), null
        )
        assertEquals(SourceProvenance.ORIGINAL_SOURCE, godotOut.provenance)
        assertTrue(godotOut.content.isNotBlank())

        val cppOut = nativeCpp.reconstruct(
            fixtureZip, tempDir,
            node("native-cpp/src/native_bridge.cpp", NodeKind.NATIVE_LIB, BackendType.NATIVE_CPP), null
        )
        assertTrue(cppOut.content.isNotBlank())

        // Verify all 8 templates validate cleanly without crashing & carry honest compile status
        index.templates.forEach { tpl ->
            val nodes = tpl.expectedDirectories.map { dir ->
                ReconstructedNode(
                    projectId = "corpus_check",
                    virtualPath = "$dir/fixture_marker",
                    rawArchivePath = "$dir/fixture_marker",
                    displayName = "fixture_marker",
                    parentPath = dir,
                    kind = NodeKind.ASSET,
                    provenance = SourceProvenance.ORIGINAL_SOURCE,
                    recommendedBackend = BackendType.RAW_INFO,
                    sizeBytes = 64L,
                    confidence = 0.9f,
                    isFrameworkGenerated = false
                )
            }
            val valReport = corpusMgr.validateProject(
                projectId = "corpus_check",
                detectedFramework = tpl.frameworkHint,
                nodes = nodes,
                dexClassCount = if (tpl.language in listOf("Kotlin", "Java")) 2 else 0
            )
            assertTrue("Expected positive score for ${tpl.id}", valReport.overallScore > 0.5f)
            assertTrue("Expected non-blank compileStatus for ${tpl.id}", tpl.compileStatus.isNotBlank())
        }
    }

    private fun node(path: String, kind: NodeKind, backend: BackendType) = ReconstructedNode(
        projectId = "corpus",
        virtualPath = path,
        rawArchivePath = path,
        displayName = path.substringAfterLast('/'),
        parentPath = path.substringBeforeLast('/'),
        kind = kind,
        provenance = SourceProvenance.ORIGINAL_SOURCE,
        recommendedBackend = backend,
        sizeBytes = 256L,
        confidence = 0.95f,
        isFrameworkGenerated = false
    )

    private fun findCorpusRoot(): File? {
        val candidates = listOf(
            File("reference-corpus"),
            File("../reference-corpus"),
            File("/app/applet/reference-corpus")
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory }
    }
}
