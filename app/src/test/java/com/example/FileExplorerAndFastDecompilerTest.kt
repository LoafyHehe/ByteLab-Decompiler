package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.AnnotationVisibility
import com.android.tools.smali.dexlib2.immutable.ImmutableAnnotation
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableField
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.android.tools.smali.dexlib2.immutable.value.ImmutableIntEncodedValue
import com.example.core.engine.BackendManager
import com.example.core.engine.BackendType
import com.example.core.engine.CacheManager
import com.example.core.engine.DeviceCategoryFilter
import com.example.core.engine.DeviceFileBrowser
import com.example.core.engine.DotNetDialectReconstructor
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.DotNetProjectGenerator
import com.example.core.engine.FileCategory
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.ResourceManager
import com.example.core.engine.SourceProvenance
import com.example.core.engine.backends.FastJavaDecompiler
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.lang.reflect.Modifier
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class FileExplorerAndFastDecompilerTest {

    private lateinit var ctx: Context
    private lateinit var tempDir: File

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_explorer_fast_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    @Test
    fun `file browser classifies all extensions and badges accurately`() {
        assertEquals(FileCategory.ARCHIVES, DeviceFileBrowser.classifyCategory("backup.zip", "zip"))
        assertEquals(FileCategory.ARCHIVES, DeviceFileBrowser.classifyCategory("lib.7z", "7z"))
        assertEquals(FileCategory.ARCHIVES, DeviceFileBrowser.classifyCategory("src.tar", "tar"))
        assertEquals(FileCategory.DOCUMENTS, DeviceFileBrowser.classifyCategory("report.pdf", "pdf"))
        assertEquals(FileCategory.DOCUMENTS, DeviceFileBrowser.classifyCategory("notes.md", "md"))
        assertEquals(FileCategory.MEDIA, DeviceFileBrowser.classifyCategory("photo.png", "png"))
        assertEquals(FileCategory.MEDIA, DeviceFileBrowser.classifyCategory("clip.mp4", "mp4"))
        assertEquals(FileCategory.AUDIO, DeviceFileBrowser.classifyCategory("track.mp3", "mp3"))
        assertEquals(FileCategory.CODE, DeviceFileBrowser.classifyCategory("Main.kt", "kt"))
        assertEquals(FileCategory.CODE, DeviceFileBrowser.classifyCategory("config.json", "json"))
        assertEquals(FileCategory.APKS, DeviceFileBrowser.classifyCategory("app.apk", "apk"))
        assertEquals(FileCategory.DOTNET_PE, DeviceFileBrowser.classifyCategory("Core.dll", "dll"))

        assertTrue(DeviceFileBrowser.isArchiveFile("bundle.zip"))
        assertTrue(DeviceFileBrowser.isArchiveFile("app.apk"))
        assertFalse(DeviceFileBrowser.isArchiveFile("notes.txt"))

        assertTrue(DeviceFileBrowser.matchesCategory("photo.jpg", "jpg", DeviceCategoryFilter.MEDIA))
        assertTrue(DeviceFileBrowser.matchesCategory("song.flac", "flac", DeviceCategoryFilter.AUDIO))
        assertTrue(DeviceFileBrowser.matchesCategory("doc.docx", "docx", DeviceCategoryFilter.DOCUMENTS))
        assertTrue(DeviceFileBrowser.matchesCategory("script.py", "py", DeviceCategoryFilter.CODE))
        assertTrue(DeviceFileBrowser.matchesCategory("pack.rar", "rar", DeviceCategoryFilter.ARCHIVES))
        assertEquals("PDF", DeviceFileBrowser.categoryBadgeFor("guide.pdf"))
        assertEquals("IMG", DeviceFileBrowser.categoryBadgeFor("banner.webp"))
        assertEquals("VIDEO", DeviceFileBrowser.categoryBadgeFor("demo.mkv"))
        assertEquals("AUDIO", DeviceFileBrowser.categoryBadgeFor("bgm.ogg"))
    }

    @Test
    fun `file browser lists nested zip hierarchy and safely extracts entries`() {
        val zipFile = File(tempDir, "sample.zip")
        ZipOutputStream(zipFile.outputStream()).use { zos ->
            zos.putNextEntry(ZipEntry("docs/readme.txt"))
            zos.write("hello bytelab".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("docs/sub/spec.json"))
            zos.write("{\"ok\":true}".toByteArray())
            zos.closeEntry()
            zos.putNextEntry(ZipEntry("top.png"))
            zos.write(byteArrayOf(1, 2, 3, 4))
            zos.closeEntry()
            // Malicious Zip Slip entry must be skipped on extract
            zos.putNextEntry(ZipEntry("../evil.txt"))
            zos.write("bad".toByteArray())
            zos.closeEntry()
        }

        val browser = DeviceFileBrowser(ctx)
        val rootListing = browser.listZipArchive(zipFile, "")
        assertTrue(rootListing.entries.any { it.isDirectory && it.name == "docs" && it.subtitleHint == "2 items" })
        assertTrue(rootListing.entries.any { !it.isDirectory && it.name == "top.png" && it.category == FileCategory.MEDIA })

        val docsListing = browser.listZipArchive(zipFile, "docs")
        assertEquals(2, docsListing.breadcrumbs.size)
        assertTrue(docsListing.entries.any { it.isDirectory && it.name == "sub" })
        assertTrue(docsListing.entries.any { !it.isDirectory && it.name == "readme.txt" })

        val extractDir = File(tempDir, "out")
        val extracted = browser.extractZipArchive(zipFile, extractDir)
        assertEquals(3, extracted)
        assertEquals("hello bytelab", File(extractDir, "docs/readme.txt").readText())
        assertEquals("{\"ok\":true}", File(extractDir, "docs/sub/spec.json").readText())
        assertFalse("Zip Slip target must never be created", File(tempDir, "evil.txt").exists())

        val singleOut = File(tempDir, "single_readme.txt")
        assertTrue(browser.extractSingleZipEntry(zipFile, "docs/readme.txt", singleOut))
        assertEquals("hello bytelab", singleOut.readText())
    }

    @Test
    fun `fast java decompiler reconstructs class without jadx`() {
        val impl = MutableMethodImplementation(3)
        impl.addInstruction(
            BuilderInstruction21c(
                Opcode.CONST_STRING,
                0,
                ImmutableStringReference("ByteLab Fast")
            )
        )
        impl.addInstruction(
            BuilderInstruction35c(
                Opcode.INVOKE_VIRTUAL,
                1,
                0, 0, 0, 0, 0,
                ImmutableMethodReference("Ljava/lang/String;", "trim", emptyList(), "Ljava/lang/String;")
            )
        )
        impl.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1))
        impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 1))

        val classDef = ImmutableClassDef(
            "Lcom/demo/Greeter;",
            Modifier.PUBLIC,
            "Ljava/lang/Object;",
            listOf("Ljava/io/Serializable;"),
            "Greeter.java",
            setOf(
                ImmutableAnnotation(
                    AnnotationVisibility.RUNTIME,
                    "Lcom/demo/Tag;",
                    emptySet()
                )
            ),
            listOf(
                ImmutableField(
                    "Lcom/demo/Greeter;",
                    "version",
                    "I",
                    Modifier.PUBLIC or Modifier.STATIC or Modifier.FINAL,
                    ImmutableIntEncodedValue(7),
                    emptySet(),
                    emptySet()
                )
            ),
            listOf(
                ImmutableMethod(
                    "Lcom/demo/Greeter;",
                    "greet",
                    listOf(ImmutableMethodParameter("Ljava/lang/String;", emptySet(), "user")),
                    "Ljava/lang/String;",
                    Modifier.PUBLIC,
                    emptySet(),
                    emptySet(),
                    impl
                )
            )
        )

        val code = FastJavaDecompiler.decompileClass(classDef, "com.demo.Greeter")
        assertTrue(code, code.contains("package com.demo;"))
        assertTrue(code, code.contains("import java.io.Serializable;"))
        assertTrue(code, code.contains("@Tag"))
        assertTrue(code, code.contains("public class Greeter implements Serializable"))
        assertTrue(code, code.contains("public static final int version = 7;"))
        assertTrue(code, code.contains("public String greet(String user)"))
        assertTrue(code, code.contains("\"ByteLab Fast\".trim()"))
        assertTrue(code, code.contains("return var1;"))
    }

    @Test
    fun `java backend and backend manager serve preloaded disk sources without heap bloat`() = runTest {
        val projectDir = File(tempDir, "proj").apply { mkdirs() }
        val tempDexDir = File(projectDir, "dex_cache").apply { mkdirs() }
        val pkgDir = File(projectDir, "sources/com/demo").apply { mkdirs() }
        File(pkgDir, "Preloaded.java").writeText(
            "package com.demo;\npublic class Preloaded { public int ok() { return 42; } }\n"
        )
        val combinedTxt = File(projectDir, "decompiled_sources.txt").apply {
            writeText("// ByteLab Pre-Loaded Java Sources\n// CLASS: com.demo.Preloaded\n")
        }

        val cache = CacheManager(null)
        val backendManager = BackendManager(
            archiveReader = com.example.core.engine.StreamingArchiveReader(),
            dexParser = com.example.core.engine.DexBinaryParser(),
            metadataAnalyzer = com.example.core.engine.SourceMetadataAnalyzer(),
            resourceManager = ResourceManager(ctx, cache),
            cacheManager = cache
        )

        val dummyArchive = File(projectDir, "app.apk").apply { writeBytes(byteArrayOf(0)) }
        val classNode = ReconstructedNode(
            projectId = "p1",
            virtualPath = "App Source (Java)/com.demo/Preloaded.java",
            rawArchivePath = "classes.dex",
            displayName = "Preloaded.java",
            parentPath = "App Source (Java)/com.demo",
            kind = NodeKind.DEX_CLASS,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            recommendedBackend = BackendType.JAVA,
            sizeBytes = 128L,
            confidence = 0.88f,
            isFrameworkGenerated = false,
            summary = "classes.dex • 1m 0f"
        )
        val output = backendManager.reconstructNode(
            workspaceArchive = dummyArchive,
            tempDexDir = tempDexDir,
            node = classNode,
            classSummary = null,
            requestedBackend = BackendType.JAVA,
            projectMetaJson = null
        )
        assertTrue(output.content, output.content.contains("PRE-LOADED DISK STREAM"))
        assertTrue(output.content, output.content.contains("return 42;"))
        assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, output.provenance)

        val txtNode = ReconstructedNode(
            projectId = "p1",
            virtualPath = "decompiled_sources.txt",
            rawArchivePath = "decompiled_sources.txt",
            displayName = "decompiled_sources.txt",
            parentPath = "",
            kind = NodeKind.SCRIPT_SOURCE,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            recommendedBackend = BackendType.RAW_INFO,
            sizeBytes = combinedTxt.length(),
            confidence = 0.90f,
            isFrameworkGenerated = false,
            summary = "Pre-loaded"
        )
        val txtOut = backendManager.reconstructNode(
            workspaceArchive = dummyArchive,
            tempDexDir = tempDexDir,
            node = txtNode,
            classSummary = null,
            requestedBackend = BackendType.RAW_INFO,
            projectMetaJson = null
        )
        assertTrue(txtOut.content.contains("CLASS: com.demo.Preloaded"))
    }

    @Test
    fun `dotnet project generator emits valid sln and sdk-style csproj and fsproj`() {
        val inspection = DotNetPeParser.PeInspectionResult(
            isValidPe = true,
            isPe32Plus = false,
            isDll = true,
            machineLabel = "x86",
            subsystemLabel = "Windows CUI",
            sections = emptyList(),
            importedDlls = emptyList(),
            exportedSymbols = emptyList(),
            isManagedDotNet = true,
            clrVersion = "v4.0.30319",
            assemblyName = "GameCore",
            assemblyVersion = "2.1.0.0",
            entryPointToken = 0,
            streamNames = listOf("#~", "#Strings"),
            referencedAssemblies = listOf("mscorlib", "System.Runtime", "Newtonsoft.Json"),
            types = listOf(
                DotNetPeParser.DotNetTypeInfo(
                    rowIndex = 1,
                    token = 0x02000001,
                    flags = 1,
                    namespace = "Acme.Game",
                    name = "Player",
                    fullName = "Acme.Game.Player",
                    baseTypeName = "System.Object",
                    isInterface = false,
                    isEnum = false,
                    isValueType = false,
                    fields = emptyList(),
                    methods = emptyList()
                )
            ),
            printableStrings = emptyList(),
            diagnostics = emptyList()
        )

        val csProj = DotNetProjectGenerator.generate(inspection, DotNetDialectReconstructor.DotNetLanguage.CSHARP)
        assertEquals("GameCore.sln", csProj.solutionFileName)
        assertEquals("GameCore.csproj", csProj.projectFileName)
        assertEquals("src/GameCore/GameCore.csproj", csProj.projectRelativePath)
        assertTrue(csProj.solutionContent.contains("Microsoft Visual Studio Solution File, Format Version 12.00"))
        assertTrue(csProj.solutionContent.contains("src\\GameCore\\GameCore.csproj"))
        assertTrue(csProj.projectContent.contains("<Project Sdk=\"Microsoft.NET.Sdk\">"))
        assertTrue(csProj.projectContent.contains("<OutputType>Library</OutputType>"))
        assertTrue(csProj.projectContent.contains("<TargetFramework>net8.0</TargetFramework>"))
        assertTrue(csProj.projectContent.contains("<PackageReference Include=\"Newtonsoft.Json\" Version=\"*\" />"))
        assertFalse(csProj.projectContent.contains("Include=\"mscorlib\""))

        val fsProj = DotNetProjectGenerator.generate(
            inspection.copy(isDll = false, clrVersion = "v4.0.30319", referencedAssemblies = listOf("FSharp.Core")),
            DotNetDialectReconstructor.DotNetLanguage.FSHARP
        )
        assertEquals("GameCore.fsproj", fsProj.projectFileName)
        assertTrue(fsProj.projectContent.contains("<OutputType>Exe</OutputType>"))
        assertTrue(fsProj.projectContent.contains("<Compile Include=\"Acme.Game\\Player.fs\" />"))
    }
}
