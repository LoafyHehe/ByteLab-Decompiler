package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DeviceSortMode
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.IosBinaryParser
import com.example.core.engine.NodeKind
import com.example.core.engine.PlistDecoder
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.SourceReconstructionEngine
import com.example.ui.screens.DeviceFileExplorerScreen
import com.example.ui.theme.ByteLabTheme
import com.example.ui.viewmodel.DeviceBrowseMode
import com.example.ui.viewmodel.DeviceBrowserUiState
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MultiPlatformEngineTest {

    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_multi_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `dotnet pe parser decompiles managed csharp assembly cil body and fields`() = runTest {
        val dllBytes = buildSyntheticManagedDotNetDll()
        val parser = DotNetPeParser()

        val parsed = parser.parseBytes(dllBytes)
        assertTrue(parsed.isValidPe)
        assertTrue(parsed.isManagedDotNet)
        assertTrue(parsed.isDll)
        assertEquals("GameCore", parsed.assemblyName)
        assertEquals("1.2.3.0", parsed.assemblyVersion)
        assertTrue(parsed.types.any { it.fullName == "Acme.Game.PlayerController" })

        val csCode = parser.decompileTypeToCSharp(dllBytes, "Acme.Game.PlayerController")
        assertTrue(csCode, csCode.contains("namespace Acme.Game"))
        assertTrue(csCode, csCode.contains("public class PlayerController"))
        assertTrue(csCode, csCode.contains("private int health;"))
        assertTrue(csCode, csCode.contains("public string GetBanner()"))
        assertTrue(csCode, csCode.contains("\"PlayerReady\""))

        // Also run full engine pipeline on .dll file
        val dllFile = File(tempDir, "GameCore.dll").apply { writeBytes(dllBytes) }
        val cache = CacheManager(null)
        val engine = SourceReconstructionEngine(
            context = ctx,
            cacheManager = cache,
            resourceManager = ResourceManager(ctx, cache),
            corpusManager = ReferenceCorpusManager(ctx)
        )
        val bundle = engine.analyzeLocalFile(
            projectId = "dotnet_test",
            displayName = "GameCore.dll",
            localFile = dllFile,
            projectDir = tempDir,
            onProgress = {}
        )
        assertTrue(bundle.primaryLanguage.contains("C#"))
        val classNode = bundle.nodes.firstOrNull { it.kind == NodeKind.DOTNET_CLASS && it.displayName == "PlayerController.cs" }
        assertNotNull("Expected reconstructed PlayerController.cs node", classNode)
        val reconstructed = engine.backendManager.reconstructNode(
            workspaceArchive = dllFile,
            tempDexDir = tempDir,
            node = classNode!!,
            classSummary = null,
            requestedBackend = BackendType.DOTNET,
            projectMetaJson = bundle.metadataJson
        )
        assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, reconstructed.provenance)
        assertTrue(reconstructed.content.contains("\"PlayerReady\""))

        val slnNode = bundle.nodes.firstOrNull { it.kind == NodeKind.DOTNET_PROJECT && it.displayName == "GameCore.sln" }
        val csprojNode = bundle.nodes.firstOrNull { it.kind == NodeKind.DOTNET_PROJECT && it.displayName == "GameCore.csproj" }
        assertNotNull("Expected generated GameCore.sln node", slnNode)
        assertNotNull("Expected generated GameCore.csproj node", csprojNode)
        val slnOut = engine.backendManager.reconstructNode(dllFile, tempDir, slnNode!!, null, BackendType.DOTNET, bundle.metadataJson)
        assertTrue(slnOut.content.contains("src\\GameCore\\GameCore.csproj"))
        val csprojOut = engine.backendManager.reconstructNode(dllFile, tempDir, csprojNode!!, null, BackendType.DOTNET, bundle.metadataJson)
        assertTrue(csprojOut.content.contains("<Project Sdk=\"Microsoft.NET.Sdk\">"))
        assertTrue(csprojOut.content.contains("<OutputType>Library</OutputType>"))
    }

    @Test
    fun `unmanaged native windows pe reports architecture and imports honestly without fabricating cpp`() = runTest {
        val exeBytes = buildSyntheticUnmanagedPe64Exe()
        val parser = DotNetPeParser()
        val parsed = parser.parseBytes(exeBytes)

        assertTrue(parsed.isValidPe)
        assertTrue(parsed.isPe32Plus)
        assertFalse(parsed.isManagedDotNet)
        assertFalse(parsed.isDll)
        assertTrue(parsed.machineLabel.contains("x86_64"))
        assertTrue(parsed.importedDlls.contains("KERNEL32.dll"))

        val overview = parser.renderPeOverview(exeBytes, parsed, "Launcher.exe")
        assertTrue(overview.contains("Unmanaged C/C++ Binary"))
        assertTrue(overview.contains("NOT fabricated into fake C++ source"))
        assertTrue(overview.contains("KERNEL32.dll"))

        val exeFile = File(tempDir, "Launcher.exe").apply { writeBytes(exeBytes) }
        val cache = CacheManager(null)
        val engine = SourceReconstructionEngine(
            context = ctx,
            cacheManager = cache,
            resourceManager = ResourceManager(ctx, cache),
            corpusManager = ReferenceCorpusManager(ctx)
        )
        val bundle = engine.analyzeLocalFile(
            projectId = "pe_native_test",
            displayName = "Launcher.exe",
            localFile = exeFile,
            projectDir = tempDir,
            onProgress = {}
        )
        assertTrue(bundle.nodes.any { it.kind == NodeKind.PE_NATIVE })
        assertTrue(bundle.nodes.none { it.kind == NodeKind.DOTNET_CLASS })
    }

    @Test
    fun `ios binary plist macho universal parser and ipa bundle reconstruction succeed`() = runTest {
        val bplistBytes = buildSimpleBinaryPlist(
            mapOf(
                "CFBundleIdentifier" to "com.acme.iosdemo",
                "CFBundleDisplayName" to "Acme iOS",
                "CFBundleExecutable" to "AcmeApp",
                "CFBundleShortVersionString" to "2.4.1"
            )
        )
        val decoded = PlistDecoder.decode(bplistBytes)
        assertEquals("com.acme.iosdemo", decoded.bundleId)
        assertEquals("Acme iOS", decoded.displayName)
        assertEquals("AcmeApp", decoded.executableName)
        assertEquals("2.4.1", decoded.shortVersion)
        assertTrue(decoded.formattedContent.contains("<key>CFBundleIdentifier</key>"))

        val machOBytes = buildSyntheticFatArm64MachO()
        val iosParser = IosBinaryParser()
        val machInfo = iosParser.parseBytes(machOBytes)
        assertTrue(machInfo.isValidMachO)
        assertTrue(machInfo.isFatUniversal)
        assertTrue(machInfo.activeArchitecture.contains("ARM64"))
        assertTrue(machInfo.linkedDylibs.any { it.contains("UIKit") })
        assertTrue(machInfo.objcClasses.contains("GameViewController"))
        assertTrue(machInfo.swiftSymbols.any { it.contains("GameScene") })
        assertFalse(machInfo.isEncryptedAppStore)

        // Package inside a real .ipa ZIP and analyze through SourceReconstructionEngine
        val ipaFile = File(tempDir, "AcmeApp.ipa")
        ZipOutputStream(ipaFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("Payload/AcmeApp.app/Info.plist"))
            zos.write(bplistBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("Payload/AcmeApp.app/AcmeApp"))
            zos.write(machOBytes)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("Payload/AcmeApp.app/Frameworks/CoreKit.framework/CoreKit"))
            zos.write(machOBytes)
            zos.closeEntry()
        }

        val cache = CacheManager(null)
        val engine = SourceReconstructionEngine(
            context = ctx,
            cacheManager = cache,
            resourceManager = ResourceManager(ctx, cache),
            corpusManager = ReferenceCorpusManager(ctx)
        )
        val bundle = engine.analyzeLocalFile(
            projectId = "ipa_test",
            displayName = "AcmeApp.ipa",
            localFile = ipaFile,
            projectDir = tempDir,
            onProgress = {}
        )
        assertEquals("com.acme.iosdemo", bundle.packageName)
        assertEquals("2.4.1", bundle.versionName)
        assertTrue(bundle.nodes.any { it.kind == NodeKind.PLIST })
        assertTrue(bundle.nodes.any { it.kind == NodeKind.IOS_BINARY })
        assertTrue(bundle.platformSymbols.any { it.name.contains("GameViewController") })
    }

    @Test
    fun `device file browser supports listing filtering sorting folder ops and compose screen`() {
        val sandbox = File(tempDir, "device_sandbox").apply { mkdirs() }
        File(sandbox, "SubFolder").mkdirs()
        File(sandbox, "DemoApp.apk").writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3, 4))
        File(sandbox, "GameLogic.dll").writeBytes(buildSyntheticManagedDotNetDll())
        File(sandbox, "Runner.ipa").writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 5, 6, 7, 8))
        File(sandbox, "notes.txt").writeText("hello bytelab explorer", Charsets.UTF_8)

        val browser = DeviceFileBrowser(ctx)
        val allListing = browser.listLocalDirectory(sandbox, DeviceCategoryFilter.ALL, DeviceSortMode.NAME_ASC)
        assertEquals(5, allListing.entries.size)
        assertTrue("Folders sort first", allListing.entries.first().isDirectory)

        val dllListing = browser.listLocalDirectory(sandbox, DeviceCategoryFilter.DOTNET_PE, DeviceSortMode.NAME_ASC)
        assertTrue(dllListing.entries.any { it.name == "GameLogic.dll" })
        assertFalse(dllListing.entries.any { it.name == "DemoApp.apk" })

        val preview = browser.readPreview(allListing.entries.first { it.name == "notes.txt" }).getOrThrow()
        assertTrue(preview.contains("hello bytelab explorer"))

        val created = browser.createLocalFolder(sandbox, "Extracted").getOrThrow()
        assertTrue(created.exists() && created.isDirectory)

        val dllEntry = dllListing.entries.first { it.name == "GameLogic.dll" }
        browser.renameEntry(dllEntry, "RenamedLogic.dll").getOrThrow()
        assertTrue(File(sandbox, "RenamedLogic.dll").exists())

        var inspectedName = ""
        val refreshed = browser.listLocalDirectory(sandbox)
        val uiState = DeviceBrowserUiState(
            mode = DeviceBrowseMode.LOCAL_DIR,
            listing = refreshed
        )

        composeRule.setContent {
            ByteLabTheme {
                DeviceFileExplorerScreen(
                    state = uiState,
                    fileSizeUnit = "AUTO",
                    onBackHome = {},
                    onNavigateUp = { false },
                    onOpenInternalRoot = {},
                    onOpenDownloads = {},
                    onOpenDocuments = {},
                    onOpenWorkspaces = {},
                    onOpenMountedTree = {},
                    onUnmountTree = {},
                    onMountFolderRequest = {},
                    onOpenSystemPicker = {},
                    onBreadcrumbClick = {},
                    onEntryClick = { if (!it.isDirectory) inspectedName = it.name },
                    onInspectEntry = { inspectedName = it.name },
                    onPreviewEntry = {},
                    onDismissPreview = {},
                    onCategorySelected = {},
                    onSortSelected = {},
                    onSearchQueryChanged = {},
                    onCreateFolder = {},
                    onRenameEntry = { _, _ -> },
                    onDeleteEntry = {},
                    onRefresh = {}
                )
            }
        }

        composeRule.onNodeWithTag("place_downloads").assertIsDisplayed()
        composeRule.onNodeWithTag("device_category_dotnet_pe").assertIsDisplayed()
        composeRule.onNodeWithTag("device_file_list").performScrollToNode(hasTestTag("device_entry_RenamedLogic.dll"))
        composeRule.onNodeWithTag("device_entry_RenamedLogic.dll").assertIsDisplayed()
        composeRule.onNodeWithTag("device_entry_RenamedLogic.dll").performClick()
        assertEquals("RenamedLogic.dll", inspectedName)
    }

    // -------------------------------------------------------------------------
    // Minimal specification-accurate synthetic binary builders for deterministic tests
    // -------------------------------------------------------------------------

    private fun buildSyntheticManagedDotNetDll(): ByteArray {
        val totalSize = 0x1000
        val raw = ByteArray(totalSize)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

        // DOS MZ Header + PE offset at 0x3C = 0x80
        raw[0] = 'M'.code.toByte()
        raw[1] = 'Z'.code.toByte()
        buf.putInt(0x3C, 0x80)

        // PE\0\0 + COFF Header (x86 0x014C, 1 section, optHdrSize=0xE0, DLL characteristic 0x2000)
        val pe = 0x80
        raw[pe] = 'P'.code.toByte(); raw[pe + 1] = 'E'.code.toByte()
        buf.putShort(pe + 4, 0x014C)
        buf.putShort(pe + 6, 1)
        buf.putShort(pe + 20, 0x00E0)
        buf.putShort(pe + 22, 0x2102)

        // Optional Header PE32 (0x10B), DataDirectories at optOff+96
        val opt = pe + 24
        buf.putShort(opt, 0x010B)
        buf.putShort(opt + 68, 3)
        buf.putInt(opt + 92, 16)
        // CLI Runtime Header DataDir[14] at RVA 0x2000, size 0x48
        buf.putInt(opt + 96 + 14 * 8, 0x2000)
        buf.putInt(opt + 96 + 14 * 8 + 4, 0x48)

        // Section[0] ".text" VA=0x2000, VSize=0xE00, RawPtr=0x200, RawSize=0xE00
        val sec = opt + 0x00E0
        ".text".toByteArray(Charsets.US_ASCII).copyInto(raw, sec)
        buf.putInt(sec + 8, 0x0E00)
        buf.putInt(sec + 12, 0x2000)
        buf.putInt(sec + 16, 0x0E00)
        buf.putInt(sec + 20, 0x0200)

        // CLI Header at file offset 0x200 (RVA 0x2000)
        buf.putInt(0x200, 0x48)
        buf.putInt(0x200 + 8, 0x2100) // Metadata RVA
        buf.putInt(0x200 + 12, 0x0400)

        // Method body at file offset 0x260 (RVA 0x2060):
        // Tiny CIL header: (codeSize << 2) | 0x02
        // Instructions: ldstr token 0x70000001 (72 01 00 00 70) + ret (2A) = 6 bytes
        val ilCode = byteArrayOf(0x72, 0x01, 0x00, 0x00, 0x70, 0x2A)
        raw[0x260] = ((ilCode.size shl 2) or 0x02).toByte()
        ilCode.copyInto(raw, 0x261)

        // Build #Strings, #US, #Blob first
        val stringsOut = ByteArrayOutputStream().apply { write(0) }
        fun addStr(s: String): Int {
            val idx = stringsOut.size()
            stringsOut.write(s.toByteArray(Charsets.UTF_8))
            stringsOut.write(0)
            return idx
        }
        val idxModule = addStr("<Module>")
        val idxName = addStr("PlayerController")
        val idxNs = addStr("Acme.Game")
        val idxObj = addStr("Object")
        val idxSys = addStr("System")
        val idxField = addStr("health")
        val idxMethod = addStr("GetBanner")
        val idxAsm = addStr("GameCore")
        val idxMsCorLib = addStr("mscorlib")

        val usOut = ByteArrayOutputStream().apply { write(0) } // offset 1 = "PlayerReady"
        val bannerUtf16 = "PlayerReady".toByteArray(Charsets.UTF_16LE)
        usOut.write(bannerUtf16.size + 1)
        usOut.write(bannerUtf16)
        usOut.write(0)

        val blobOut = ByteArrayOutputStream().apply { write(0) }
        val sigFieldInt = blobOut.size()
        blobOut.write(byteArrayOf(2, 0x06, 0x08)) // FIELD int
        val sigMethodString = blobOut.size()
        blobOut.write(byteArrayOf(3, 0x20, 0x00, 0x0E)) // HASTHIS, 0 params, string return

        // Build #~ tables stream
        // Tables present: TypeRef(1), TypeDef(2), Field(4), MethodDef(6), Assembly(32), AssemblyRef(35)
        val validMask = (1L shl 1) or (1L shl 2) or (1L shl 4) or (1L shl 6) or (1L shl 32) or (1L shl 35)
        val tStream = ByteArrayOutputStream()
        fun writeU16(v: Int) { tStream.write(v and 0xFF); tStream.write((v ushr 8) and 0xFF) }
        fun writeU32(v: Int) {
            tStream.write(v and 0xFF); tStream.write((v ushr 8) and 0xFF)
            tStream.write((v ushr 16) and 0xFF); tStream.write((v ushr 24) and 0xFF)
        }
        fun writeU64(v: Long) { writeU32(v.toInt()); writeU32((v ushr 32).toInt()) }

        writeU32(0); tStream.write(2); tStream.write(0); tStream.write(0); tStream.write(1)
        writeU64(validMask); writeU64(0L)
        // Row counts in table order: 1, 2, 4, 6, 32, 35
        writeU32(1) // TypeRef (System.Object)
        writeU32(2) // TypeDef (<Module>, Acme.Game.PlayerController)
        writeU32(1) // Field (health)
        writeU32(1) // MethodDef (GetBanner)
        writeU32(1) // Assembly (GameCore)
        writeU32(1) // AssemblyRef (mscorlib)

        // TypeRef[1]: scopeCoded=AssemblyRef[1] -> (1 shl 2)|3 = 7
        writeU16(7); writeU16(idxObj); writeU16(idxSys)
        // TypeDef[1] <Module>: extends=0, fieldList=1, methodList=1
        writeU32(0); writeU16(idxModule); writeU16(0); writeU16(0); writeU16(1); writeU16(1)
        // TypeDef[2] PlayerController: public(0x00100001), extends=TypeRef[1]->(1 shl 2)|1=5
        writeU32(0x00100001); writeU16(idxName); writeU16(idxNs); writeU16(5); writeU16(1); writeU16(1)
        // Field[1]: private(0x01)
        writeU16(0x0001); writeU16(idxField); writeU16(sigFieldInt)
        // MethodDef[1]: RVA=0x2060, impl=0, flags=0x0086(public hidebysig), paramList=1
        writeU32(0x2060); writeU16(0); writeU16(0x0086); writeU16(idxMethod); writeU16(sigMethodString); writeU16(1)
        // Assembly[1]: GameCore v1.2.3.0
        writeU32(0x8004); writeU16(1); writeU16(2); writeU16(3); writeU16(0); writeU32(0); writeU16(0); writeU16(idxAsm); writeU16(0)
        // AssemblyRef[1]: mscorlib
        writeU16(4); writeU16(0); writeU16(0); writeU16(0); writeU32(0); writeU16(0); writeU16(idxMsCorLib); writeU16(0); writeU16(0)

        fun pad4(b: ByteArray): ByteArray = if (b.size % 4 == 0) b else b + ByteArray(4 - (b.size % 4))
        val tablesBytes = pad4(tStream.toByteArray())
        val strBytes = pad4(stringsOut.toByteArray())
        val usBytes = pad4(usOut.toByteArray())
        val blobBytes = pad4(blobOut.toByteArray())

        // Write BSJB header at file offset 0x300 (RVA 0x2100)
        val bsjb = 0x300
        "BSJB".toByteArray(Charsets.US_ASCII).copyInto(raw, bsjb)
        buf.putShort(bsjb + 4, 1); buf.putShort(bsjb + 6, 1)
        val clrVer = "v4.0.30319\u0000\u0000".toByteArray(Charsets.US_ASCII) // 12 bytes (4-byte aligned)
        buf.putInt(bsjb + 12, clrVer.size)
        clrVer.copyInto(raw, bsjb + 16)

        var hdrCursor = bsjb + 16 + clrVer.size
        buf.putShort(hdrCursor + 2, 4) // 4 streams
        hdrCursor += 4

        val streamPayloads = listOf(
            "#~" to tablesBytes,
            "#Strings" to strBytes,
            "#US" to usBytes,
            "#Blob" to blobBytes
        )
        // Reserve 64 bytes per stream entry max -> start payloads at bsjb + 0x100
        var dataCursor = bsjb + 0x100
        for ((sName, payload) in streamPayloads) {
            buf.putInt(hdrCursor, dataCursor - bsjb)
            buf.putInt(hdrCursor + 4, payload.size)
            hdrCursor += 8
            val nameBytes = (sName + "\u0000").toByteArray(Charsets.US_ASCII)
            nameBytes.copyInto(raw, hdrCursor)
            hdrCursor += nameBytes.size
            while ((hdrCursor - bsjb) % 4 != 0) hdrCursor++
            payload.copyInto(raw, dataCursor)
            dataCursor += payload.size
        }

        return raw
    }

    private fun buildSyntheticUnmanagedPe64Exe(): ByteArray {
        val raw = ByteArray(0x600)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)
        raw[0] = 'M'.code.toByte(); raw[1] = 'Z'.code.toByte()
        buf.putInt(0x3C, 0x80)
        val pe = 0x80
        raw[pe] = 'P'.code.toByte(); raw[pe + 1] = 'E'.code.toByte()
        buf.putShort(pe + 4, 0x8664.toShort()) // AMD64
        buf.putShort(pe + 6, 1)
        buf.putShort(pe + 20, 0x00F0)
        buf.putShort(pe + 22, 0x0022) // EXE, not DLL

        val opt = pe + 24
        buf.putShort(opt, 0x020B) // PE32+
        buf.putShort(opt + 68, 3) // Windows Console
        buf.putInt(opt + 108, 16)
        // Import DataDir[1] at opt+112+8 -> RVA 0x2000, size 40
        buf.putInt(opt + 112 + 8, 0x2000)
        buf.putInt(opt + 112 + 12, 40)

        val sec = opt + 0x00F0
        ".rdata".toByteArray(Charsets.US_ASCII).copyInto(raw, sec)
        buf.putInt(sec + 8, 0x400)
        buf.putInt(sec + 12, 0x2000)
        buf.putInt(sec + 16, 0x400)
        buf.putInt(sec + 20, 0x200)

        // Import Descriptor at file offset 0x200 (RVA 0x2000): NameRVA = 0x2040 ("KERNEL32.dll")
        buf.putInt(0x200 + 12, 0x2040)
        "KERNEL32.dll\u0000".toByteArray(Charsets.US_ASCII).copyInto(raw, 0x240)
        return raw
    }

    private fun buildSyntheticFatArm64MachO(): ByteArray {
        val machSliceSize = 0x400
        val sliceOffset = 0x40
        val total = ByteArray(sliceOffset + machSliceSize)
        val be = ByteBuffer.wrap(total).order(ByteOrder.BIG_ENDIAN)
        // Universal Fat Magic 0xCAFEBABE, 1 arch = ARM64 (0x0100000C)
        be.putInt(0, 0xCAFEBABEL.toInt())
        be.putInt(4, 1)
        be.putInt(8, 0x0100000C) // CPU_TYPE_ARM64
        be.putInt(16, sliceOffset)
        be.putInt(20, machSliceSize)

        val le = ByteBuffer.wrap(total, sliceOffset, machSliceSize).slice().order(ByteOrder.LITTLE_ENDIAN)
        // Mach-O 64 LE: MH_MAGIC_64 in little-endian memory bytes is CF FA ED FE -> 0xFEEDFACF
        le.putInt(0, 0xFEEDFACFL.toInt())
        le.putInt(4, 0x0100000C) // CPU_TYPE_ARM64
        le.putInt(12, 2) // MH_EXECUTE
        le.putInt(16, 2) // ncmds = 2 (LC_LOAD_DYLIB + LC_SYMTAB)

        val lc1Off = 32 // sizeof(mach_header_64)
        val dylibPath = "/System/Library/Frameworks/UIKit.framework/UIKit\u0000".toByteArray(Charsets.US_ASCII)
        val cmd1Size = (24 + dylibPath.size + 7) and 7.inv()
        le.putInt(lc1Off, 0x0C) // LC_LOAD_DYLIB
        le.putInt(lc1Off + 4, cmd1Size)
        le.putInt(lc1Off + 8, 24) // str offset
        dylibPath.copyInto(total, sliceOffset + lc1Off + 24)

        val symTableOff = 0x180
        val strTableOff = 0x200
        val sym1 = "_OBJC_CLASS_\$_GameViewController\u0000".toByteArray(Charsets.US_ASCII)
        val sym2 = "_\$s7MyApp12GameSceneC\u0000".toByteArray(Charsets.US_ASCII)
        val strTail = "HelloiOSWorld\u0000".toByteArray(Charsets.US_ASCII)
        // strTable[0] = '\0', strTable[1] = sym1, strTable[1 + sym1.size] = sym2
        total[sliceOffset + strTableOff] = 0
        sym1.copyInto(total, sliceOffset + strTableOff + 1)
        val sym2Idx = 1 + sym1.size
        sym2.copyInto(total, sliceOffset + strTableOff + sym2Idx)
        val strTotalSize = sym2Idx + sym2.size + strTail.size
        strTail.copyInto(total, sliceOffset + strTableOff + sym2Idx + sym2.size)

        // nlist_64[0] & nlist_64[1] (each 16 bytes)
        le.putInt(symTableOff, 1) // n_un.n_strx -> sym1
        le.putInt(symTableOff + 16, sym2Idx) // n_un.n_strx -> sym2

        val lc2Off = lc1Off + cmd1Size
        val cmd2Size = 24
        le.putInt(lc2Off, 0x02) // LC_SYMTAB
        le.putInt(lc2Off + 4, cmd2Size)
        le.putInt(lc2Off + 8, symTableOff) // symoff
        le.putInt(lc2Off + 12, 2) // nsyms
        le.putInt(lc2Off + 16, strTableOff) // stroff
        le.putInt(lc2Off + 20, strTotalSize) // strsize

        le.putInt(20, cmd1Size + cmd2Size) // sizeofcmds
        return total
    }

    private fun buildSimpleBinaryPlist(entries: Map<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write("bplist00".toByteArray(Charsets.US_ASCII))
        val offsets = ArrayList<Int>()
        // Obj 0: root dict
        offsets.add(out.size())
        val n = entries.size
        out.write(0xD0 or n)
        // key refs 1..n, val refs n+1..2n
        for (i in 1..n) out.write(i)
        for (i in (n + 1)..(2 * n)) out.write(i)

        fun writeAsciiObj(s: String) {
            offsets.add(out.size())
            val b = s.toByteArray(Charsets.US_ASCII)
            if (b.size < 15) {
                out.write(0x50 or b.size)
            } else {
                out.write(0x5F)
                out.write(0x10)
                out.write(b.size)
            }
            out.write(b)
        }
        entries.keys.forEach(::writeAsciiObj)
        entries.values.forEach(::writeAsciiObj)

        val offsetTableOffset = out.size().toLong()
        offsets.forEach { off ->
            out.write((off ushr 8) and 0xFF)
            out.write(off and 0xFF)
        }
        // 32-byte trailer
        val trailer = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN)
        trailer.put(6, 2.toByte()) // offsetIntSize = 2
        trailer.put(7, 1.toByte()) // objectRefSize = 1
        trailer.putLong(8, offsets.size.toLong())
        trailer.putLong(16, 0L) // topObject = 0
        trailer.putLong(24, offsetTableOffset)
        out.write(trailer.array())
        return out.toByteArray()
    }
}
