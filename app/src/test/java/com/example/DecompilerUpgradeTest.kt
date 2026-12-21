package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.android.tools.smali.dexlib2.AccessFlags
import com.android.tools.smali.dexlib2.Opcode
import com.android.tools.smali.dexlib2.builder.MutableMethodImplementation
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction11x
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction21c
import com.android.tools.smali.dexlib2.builder.instruction.BuilderInstruction35c
import com.android.tools.smali.dexlib2.immutable.ImmutableClassDef
import com.android.tools.smali.dexlib2.immutable.ImmutableMethod
import com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference
import com.android.tools.smali.dexlib2.immutable.reference.ImmutableStringReference
import com.example.core.engine.ArchiveEntryMeta
import com.example.core.engine.BackendType
import com.example.core.engine.DexClassSummary
import com.example.core.engine.FrameworkDetectionResult
import com.example.core.engine.NodeKind
import com.example.core.engine.ProjectStructureReconstructor
import com.example.core.engine.ReferenceCorpusManager
import com.example.core.engine.SourceMetadataAnalyzer
import com.example.core.engine.SourceProvenance
import com.example.core.engine.backends.DexPseudocodeDecompiler
import com.example.data.ProjectEntity
import com.example.ui.screens.ExplorerScreen
import com.example.ui.theme.ByteLabTheme
import com.example.ui.viewmodel.ExplorerFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DecompilerUpgradeTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun `dex pseudocode decompiler reconstructs strings invocations and returns`() {
        val impl = MutableMethodImplementation(3)
        impl.addInstruction(
            BuilderInstruction21c(
                Opcode.CONST_STRING,
                0,
                ImmutableStringReference("https://api.example.com/v2/profile")
            )
        )
        impl.addInstruction(
            BuilderInstruction35c(
                Opcode.INVOKE_STATIC,
                1,
                0, 0, 0, 0, 0,
                ImmutableMethodReference(
                    "Lcom/example/net/Client;",
                    "fetchUrl",
                    listOf("Ljava/lang/String;"),
                    "Ljava/lang/String;"
                )
            )
        )
        impl.addInstruction(BuilderInstruction11x(Opcode.MOVE_RESULT_OBJECT, 1))
        impl.addInstruction(BuilderInstruction11x(Opcode.RETURN_OBJECT, 1))

        val method = ImmutableMethod(
            "Lcom/example/ui/ProfileRepo;",
            "loadProfile",
            listOf(ImmutableMethodParameter("Ljava/lang/String;", null, "userId")),
            "Ljava/lang/String;",
            AccessFlags.PUBLIC.value or AccessFlags.STATIC.value,
            null,
            null,
            impl
        )

        val classDef = ImmutableClassDef(
            "Lcom/example/ui/ProfileRepo;",
            AccessFlags.PUBLIC.value,
            "Ljava/lang/Object;",
            emptyList(),
            "ProfileRepo.kt",
            emptyList(),
            emptyList(),
            listOf(method)
        )

        val code = DexPseudocodeDecompiler.reconstructClass(classDef, "com.example.ui.ProfileRepo")
        assertTrue(code.contains("package com.example.ui;"))
        assertTrue(code.contains("public class ProfileRepo"))
        assertTrue(code.contains("https://api.example.com/v2/profile"))
        assertTrue(code.contains("Client.fetchUrl("))
        assertTrue(code.contains("return v1;"))
    }

    @Test
    fun `project structure reconstructor flattens package chains and places manifest at root`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val corpus = ReferenceCorpusManager(ctx)
        val reconstructor = ProjectStructureReconstructor(corpus)
        val entries = listOf(
            ArchiveEntryMeta("AndroidManifest.xml", 120, 400, 0, 8, false),
            ArchiveEntryMeta("res/layout/activity_main.xml", 80, 200, 0, 8, false),
            ArchiveEntryMeta("lib/arm64-v8a/libnative.so", 500, 1200, 0, 8, false),
            ArchiveEntryMeta("assets/config.json", 40, 80, 0, 8, false)
        )
        val classes = listOf(
            DexClassSummary(
                descriptor = "Lcom/acme/player/audio/Decoder;",
                binaryName = "com.acme.player.audio.Decoder",
                packageName = "com.acme.player.audio",
                simpleName = "Decoder",
                dexEntryName = "classes2.dex",
                accessFlags = 1,
                superDescriptor = "Ljava/lang/Object;",
                interfaceCount = 0,
                fieldCount = 2,
                methodCount = 5,
                hasKotlinMetadata = true,
                isComposeGenerated = false,
                isFrameworkCode = false
            ),
            DexClassSummary(
                descriptor = "Landroidx/core/app/ComponentActivity;",
                binaryName = "androidx.core.app.ComponentActivity",
                packageName = "androidx.core.app",
                simpleName = "ComponentActivity",
                dexEntryName = "classes.dex",
                accessFlags = 1,
                superDescriptor = "Landroid/app/Activity;",
                interfaceCount = 0,
                fieldCount = 1,
                methodCount = 3,
                hasKotlinMetadata = false,
                isComposeGenerated = false,
                isFrameworkCode = true
            )
        )
        val signals = SourceMetadataAnalyzer().summarizeArchive(entries)
        val fw = FrameworkDetectionResult("Kotlin Android", listOf("Kotlin Android"), mapOf("Kotlin Android" to 0.9f), emptyList())
        val nodes = reconstructor.reconstruct("proj1", entries, classes, signals, fw)

        val manifest = nodes.firstOrNull { it.virtualPath == "AndroidManifest.xml" }
        assertEquals("", manifest?.parentPath)

        // Single-child package chain com -> acme -> player -> audio collapses cleanly into one folder!
        val collapsedFolder = nodes.firstOrNull {
            it.kind == NodeKind.FOLDER && it.displayName == "com.acme.player.audio"
        }
        assertEquals("App Source", collapsedFolder?.parentPath)
        assertTrue(collapsedFolder?.summary?.contains("1 file") == true)

        val report = corpus.validateProject("proj1", "Kotlin Android", nodes, dexClassCount = 2)
        assertEquals("kotlin-native", report.matchedTemplateId)
        assertTrue(report.overallScore > 0.85f)
    }

    @Test
    fun `explorer inline filter narrows visible files and exposes deep search jump`() {
        val project = ProjectEntity(
            projectId = "p1",
            displayName = "Sample.apk",
            packageName = "com.demo",
            versionName = "1.0",
            workspacePath = "/tmp/sample.apk",
            sha256 = "0000",
            fileSizeBytes = 1024L,
            primaryLanguage = "Kotlin",
            primaryFramework = "Jetpack Compose",
            detectedFrameworksCsv = "Jetpack Compose",
            dexCount = 2,
            classCount = 10,
            kotlinClassCount = 8,
            composeClassCount = 4,
            entryCount = 20,
            assetCount = 2,
            nativeLibCount = 1,
            originalCount = 2,
            decompiledCount = 6,
            metadataCount = 2,
            generatedCount = 1,
            overallConfidence = 0.88f,
            metadataJson = "{}",
            analyzedAtMs = 0L
        )
        val nodes = listOf(
            com.example.core.engine.ReconstructedNode("p1", "AndroidManifest.xml", "AndroidManifest.xml", "AndroidManifest.xml", "", NodeKind.MANIFEST, SourceProvenance.DECOMPILED_REPRESENTATION, BackendType.RAW_INFO, 300L, 0.9f, false),
            com.example.core.engine.ReconstructedNode("p1", "App Source", null, "App Source", "", NodeKind.FOLDER, SourceProvenance.RECONSTRUCTED_METADATA, BackendType.RAW_INFO, 0L, 0.9f, false, summary = "3 folders")
        )
        composeRule.setContent {
            ByteLabTheme {
                ExplorerScreen(
                    activeProject = project,
                    currentFolderPath = "",
                    activeFilter = ExplorerFilter.ALL,
                    nodes = nodes,
                    isLoading = false,
                    isExporting = false,
                    exportProgressText = "",
                    fileSizeUnit = "AUTO",
                    onFilterSelected = {},
                    onFolderClick = {},
                    onNavigateUp = { false },
                    onBackHome = {},
                    onFileClick = {},
                    onExportZipClick = {},
                    onOpenSearch = {},
                    onOpenSettings = {},
                    onOpenCorpusMemory = {}
                )
            }
        }
        composeRule.onNodeWithTag("explorer_inline_filter").assertIsDisplayed()
        composeRule.onNodeWithText("3 folders").assertIsDisplayed()
        composeRule.onNodeWithTag("explorer_inline_filter").performTextInput("Manifest")
        composeRule.onNodeWithTag("explorer_deep_search_button").assertIsDisplayed()
        composeRule.onNodeWithText("AndroidManifest.xml").assertIsDisplayed()
    }
}
