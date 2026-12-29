package com.example.desktop

import com.example.core.engine.BackendType
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.StreamingProjectExporter
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamingProjectExporterTest {

    private fun node(
        virtualPath: String,
        kind: NodeKind = NodeKind.DEX_CLASS,
        provenance: SourceProvenance = SourceProvenance.DECOMPILED_REPRESENTATION,
        backend: BackendType = BackendType.JAVA,
        isFramework: Boolean = false
    ): ReconstructedNode = ReconstructedNode(
        projectId = "cx",
        virtualPath = virtualPath,
        rawArchivePath = "classes.dex",
        displayName = virtualPath.substringAfterLast('/'),
        parentPath = virtualPath.substringBeforeLast('/', ""),
        kind = kind,
        provenance = provenance,
        recommendedBackend = backend,
        sizeBytes = 512L,
        confidence = 0.85f,
        isFrameworkGenerated = isFramework
    )

    @Test
    fun resolveExportPathNeverLeavesSmaliInsideJavaOrKotlinFiles() {
        val smaliOutput = ReconstructionOutput(
            backend = BackendType.SMALI,
            title = "MainActivity.smali",
            virtualPath = "App Source/com/example/MainActivity.java",
            content = "# ByteLab SmaliBackend — Dalvik bytecode disassembly (baksmali 3.0.10)\n.class public LMainActivity;",
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            confidence = 0.96f
        )
        assertEquals(
            "App Source/com/example/MainActivity.smali",
            StreamingProjectExporter.resolveExportPath("App Source/com/example/MainActivity.java", smaliOutput)
        )
        assertEquals(
            "App Source/com/example/MainKt.smali",
            StreamingProjectExporter.resolveExportPath("App Source/com/example/MainKt.kt.meta", smaliOutput)
        )

        // Even if backend tag is wrongly JAVA, Smali header still forces .smali extension
        val mislabeledSmali = smaliOutput.copy(backend = BackendType.JAVA)
        assertEquals(
            "App Source/ax/a/a.smali",
            StreamingProjectExporter.resolveExportPath("App Source/ax/a/a.java", mislabeledSmali)
        )

        // Normal Java output keeps .java extension
        val javaOutput = smaliOutput.copy(
            backend = BackendType.JAVA,
            title = "MainActivity.java",
            content = "// ByteLab JavaBackend\npublic class MainActivity {}"
        )
        assertEquals(
            "App Source/com/example/MainActivity.java",
            StreamingProjectExporter.resolveExportPath("App Source/com/example/MainActivity.java", javaOutput)
        )
    }

    @Test
    fun exportPrioritizesAppPackageOverObfuscatedShortPackagesAndReportsTruncation() = runBlocking {
        val exporter = StreamingProjectExporter(StreamingArchiveReader())
        val meta = """{"packageName":"com.alphainventor.filemanager","versionName":"2.8.3"}"""
        val nodes = listOf(
            node("App Source/ax/a/a.java"),
            node("App Source/ax/a/b.java"),
            node("Libraries & Framework/androidx/core/ViewCompat.java", isFramework = true),
            node("App Source/com/alphainventor/filemanager/MainActivity.java"),
            node("App Source/org/apache/commons/IOUtils.java"),
            node("res/values/strings.xml", kind = NodeKind.RESOURCE_XML, provenance = SourceProvenance.ORIGINAL_SOURCE, backend = BackendType.RAW_INFO),
            node("AndroidManifest.xml", kind = NodeKind.MANIFEST, provenance = SourceProvenance.DECOMPILED_REPRESENTATION, backend = BackendType.RAW_INFO)
        )

        val baos = ByteArrayOutputStream()
        val summary = exporter.exportProjectZip(
            sourceFile = File("nonexistent.apk"),
            projectName = "CX Test",
            nodes = nodes,
            metadataJson = meta,
            outputStream = baos,
            renderNodeContent = { n ->
                when (n.virtualPath) {
                    "App Source/ax/a/a.java" -> ReconstructionOutput(
                        backend = BackendType.SMALI,
                        title = "a.smali",
                        virtualPath = n.virtualPath,
                        content = "# ByteLab SmaliBackend — Dalvik bytecode disassembly\n.class Lax/a/a;",
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        confidence = 0.9f
                    )
                    else -> ReconstructionOutput(
                        backend = n.recommendedBackend,
                        title = n.displayName,
                        virtualPath = n.virtualPath,
                        content = "// Decompiled ${n.displayName}",
                        provenance = n.provenance,
                        confidence = 0.85f
                    )
                }
            },
            onProgress = { _, _, _ -> },
            maxEntries = 4
        )

        assertTrue(summary.wasTruncated)
        assertEquals(7, summary.totalCandidates)
        assertEquals(6, summary.exportedFiles) // 2 metadata + 4 prioritized entries

        val entries = LinkedHashMap<String, String>()
        ZipInputStream(baos.toByteArray().inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                entries[e.name] = zis.readBytes().toString(Charsets.UTF_8)
                zis.closeEntry()
            }
        }

        // Manifest, original resource, app package, and named package beat ax/a/* and androidx/*
        assertNotNull(entries["AndroidManifest.xml"])
        assertNotNull(entries["res/values/strings.xml"])
        assertNotNull(entries["App Source/com/alphainventor/filemanager/MainActivity.java"])
        assertNotNull(entries["App Source/org/apache/commons/IOUtils.java"])
        assertNull(entries["App Source/ax/a/a.java"])
        assertNull(entries["Libraries & Framework/androidx/core/ViewCompat.java"])

        val report = entries["BYTELAB_RECONSTRUCTION_REPORT.md"].orEmpty()
        assertTrue(report.contains("Exported **4** of **7**"))
        assertTrue(report.contains("prioritized ahead of obfuscated short packages"))

        // Second pass with full cap verifies Smali output is rewritten to .smali
        val fullBaos = ByteArrayOutputStream()
        val fullSummary = exporter.exportProjectZip(
            sourceFile = File("nonexistent.apk"),
            projectName = "CX Full",
            nodes = nodes,
            metadataJson = meta,
            outputStream = fullBaos,
            renderNodeContent = { n ->
                if (n.virtualPath == "App Source/ax/a/a.java") {
                    ReconstructionOutput(
                        backend = BackendType.SMALI,
                        title = "a.smali",
                        virtualPath = n.virtualPath,
                        content = "# ByteLab SmaliBackend — Dalvik bytecode disassembly\n.class Lax/a/a;",
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        confidence = 0.9f
                    )
                } else {
                    ReconstructionOutput(
                        backend = n.recommendedBackend,
                        title = n.displayName,
                        virtualPath = n.virtualPath,
                        content = "// Decompiled ${n.displayName}",
                        provenance = n.provenance,
                        confidence = 0.85f
                    )
                }
            },
            onProgress = { _, _, _ -> },
            maxEntries = 100
        )
        assertFalse(fullSummary.wasTruncated)

        val fullEntries = HashSet<String>()
        ZipInputStream(fullBaos.toByteArray().inputStream()).use { zis ->
            while (true) {
                val e = zis.nextEntry ?: break
                fullEntries.add(e.name)
                zis.closeEntry()
            }
        }
        assertTrue("App Source/ax/a/a.smali" in fullEntries)
        assertFalse("App Source/ax/a/a.java" in fullEntries)
    }

    @Test
    fun projectReconstructorKeepsNamedAppPackageAheadOfFlattenedObfuscatedPackages() {
        val reconstructor = com.example.core.engine.ProjectStructureReconstructor(
            com.example.core.engine.ReferenceCorpusManager()
        )
        val obfuscated = (1..6050).map { i ->
            com.example.core.engine.DexClassSummary(
                dexEntryName = "classes.dex",
                descriptor = "Lax/a$i/C$i;",
                binaryName = "ax.a$i.C$i",
                packageName = "ax.a",
                simpleName = "C$i",
                superDescriptor = "Ljava/lang/Object;",
                accessFlags = 1,
                methodCount = 1,
                fieldCount = 0,
                interfaceCount = 0,
                hasKotlinMetadata = false,
                isComposeGenerated = false,
                isFrameworkCode = false
            )
        }
        val appMain = com.example.core.engine.DexClassSummary(
            dexEntryName = "classes.dex",
            descriptor = "Lcom/alphainventor/filemanager/MainActivity;",
            binaryName = "com.alphainventor.filemanager.MainActivity",
            packageName = "com.alphainventor.filemanager",
            simpleName = "MainActivity",
            superDescriptor = "Landroid/app/Activity;",
            accessFlags = 1,
            methodCount = 4,
            fieldCount = 1,
            interfaceCount = 0,
            hasKotlinMetadata = false,
            isComposeGenerated = false,
            isFrameworkCode = false
        )

        val nodes = reconstructor.reconstruct(
            projectId = "cx",
            entries = emptyList(),
            dexClasses = obfuscated + appMain,
            signals = com.example.core.engine.SourceMetadataAnalyzer().summarizeArchive(emptyList()),
            framework = com.example.core.engine.FrameworkDetectionResult(
                primaryFramework = "Java Android",
                detectedFrameworks = listOf("Java Android"),
                confidenceByFramework = mapOf("Java Android" to 0.9f),
                evidence = emptyList()
            )
        )

        assertTrue(nodes.any { it.displayName == "MainActivity.java" })
    }

    @Test
    fun fastJavaDecompilerLiftsSuperCallCtorBindingAndArrayIndex() {
        val initInstrs = listOf(
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_DIRECT,
                1,
                2, 0, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Ljava/lang/Object;", "<init>", emptyList(), "V"
                )
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x(
                com.android.tools.smali.dexlib2.Opcode.RETURN_VOID
            )
        )
        val initMethod = com.android.tools.smali.dexlib2.immutable.ImmutableMethod(
            "Lax/a/Test;",
            "<init>",
            emptyList(),
            "V",
            0x10001,
            emptySet(),
            emptySet(),
            com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation(3, initInstrs, emptyList(), emptyList())
        )

        val helperInstrs = listOf(
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n(
                com.android.tools.smali.dexlib2.Opcode.CONST_4, 0, 1
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction23x(
                com.android.tools.smali.dexlib2.Opcode.AGET_OBJECT, 1, 3, 0
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21c(
                com.android.tools.smali.dexlib2.Opcode.NEW_INSTANCE, 2,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableTypeReference("Ljava/lang/StringBuilder;")
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_DIRECT,
                1,
                2, 0, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Ljava/lang/StringBuilder;", "<init>", emptyList(), "V"
                )
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_VIRTUAL,
                2,
                2, 1, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Ljava/lang/StringBuilder;", "append", listOf("Ljava/lang/String;"), "Ljava/lang/StringBuilder;"
                )
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x(
                com.android.tools.smali.dexlib2.Opcode.RETURN_OBJECT, 2
            )
        )
        val helperMethod = com.android.tools.smali.dexlib2.immutable.ImmutableMethod(
            "Lax/a/Test;",
            "build",
            listOf(com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter("[Ljava/lang/String;", emptySet(), "items")),
            "Ljava/lang/Object;",
            0x9,
            emptySet(),
            emptySet(),
            com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation(4, helperInstrs, emptyList(), emptyList())
        )

        val classDef = com.android.tools.smali.dexlib2.immutable.ImmutableClassDef(
            "Lax/a/Test;",
            0x11,
            "Ljava/lang/Object;",
            emptyList(),
            "Test.java",
            emptySet(),
            emptyList(),
            listOf(initMethod, helperMethod)
        )

        val java = com.example.core.engine.backends.FastJavaDecompiler.decompileClass(classDef, "ax.a.Test")
        assertTrue("Expected super() in constructor, got:\n$java", java.contains("super();"))
        assertFalse("Should not emit new Object() in constructor:\n$java", java.contains("new Object();"))
        assertTrue("Expected real index [1] instead of [idx], got:\n$java", java.contains("items[1]"))
        assertFalse("Should not emit literal [idx]:\n$java", java.contains("[idx]"))
        assertTrue("Expected StringBuilder var binding, got:\n$java", java.contains("StringBuilder var1 = new StringBuilder();"))
        assertTrue("Expected var1.append(items[1]), got:\n$java", java.contains("var1.append(items[1])"))
    }

    @Test
    fun dexBinaryParserMatchesMultipleClassesInSinglePass() {
        val tempDex = File.createTempFile("bytelab_single_pass_", ".dex")
        try {
            val classes = listOf("Lax/a/Alpha;", "Lax/a/Beta;", "Lax/a/Gamma;").map { desc ->
                com.android.tools.smali.dexlib2.immutable.ImmutableClassDef(
                    desc,
                    0x11,
                    "Ljava/lang/Object;",
                    emptyList(),
                    "Src.java",
                    emptySet(),
                    emptyList(),
                    emptyList()
                )
            }
            val opcodes = com.android.tools.smali.dexlib2.Opcodes.getDefault()
            com.android.tools.smali.dexlib2.DexFileFactory.writeDexFile(
                tempDex.absolutePath,
                com.android.tools.smali.dexlib2.immutable.ImmutableDexFile(opcodes, classes)
            )

            val matched = mutableListOf<String>()
            val count = com.example.core.engine.DexBinaryParser().forEachMatchingClass(
                tempDex,
                setOf("Lax/a/Alpha;", "Lax/a/Gamma;", "Lax/a/Missing;")
            ) { classDef ->
                matched.add(classDef.type)
            }

            assertEquals(2, count)
            assertEquals(setOf("Lax/a/Alpha;", "Lax/a/Gamma;"), matched.toSet())
        } finally {
            tempDex.delete()
        }
    }

    @Test
    fun exportThrottlesProgressCallbacksAndAlwaysReportsFirstAndFinalItem() = runBlocking {
        val exporter = StreamingProjectExporter(StreamingArchiveReader())
        val nodes = (1..120).map { i ->
            node("App Source/com/example/Class$i.java")
        }
        val progressSteps = mutableListOf<Int>()
        val baos = ByteArrayOutputStream()

        val summary = exporter.exportProjectZip(
            sourceFile = File("nonexistent.apk"),
            projectName = "Throttle Test",
            nodes = nodes,
            metadataJson = """{"packageName":"com.example"}""",
            outputStream = baos,
            renderNodeContent = { n ->
                ReconstructionOutput(
                    backend = BackendType.JAVA,
                    title = n.displayName,
                    virtualPath = n.virtualPath,
                    content = "class C {}",
                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                    confidence = 0.8f
                )
            },
            onProgress = { step, _, _ -> progressSteps.add(step) }
        )

        assertEquals(122, summary.exportedFiles)
        assertTrue("Expected throttled progress (< 120 calls), got ${progressSteps.size}", progressSteps.size < 120)
        assertEquals(1, progressSteps.first())
        assertEquals(120, progressSteps.last())
    }

    @Test
    fun dexClassLookupMatchesByBinaryNameAndFallsBackToSimpleName() {
        val alpha = com.example.core.engine.DexClassSummary(
            dexEntryName = "classes.dex",
            descriptor = "Lcom/alphainventor/filemanager/FileManagerApp;",
            binaryName = "com.alphainventor.filemanager.FileManagerApp",
            packageName = "com.alphainventor.filemanager",
            simpleName = "FileManagerApp",
            superDescriptor = "Landroid/app/Application;",
            accessFlags = 1,
            methodCount = 3,
            fieldCount = 1,
            interfaceCount = 0,
            hasKotlinMetadata = false,
            isComposeGenerated = false,
            isFrameworkCode = false
        )
        val lookup = StreamingProjectExporter.buildDexClassLookup(listOf(alpha))

        val exactNode = node("App Source/com/alphainventor/filemanager/FileManagerApp.kt.meta")
        assertEquals(alpha, lookup.findForNode(exactNode))

        val fallbackNode = node("CustomDir/FileManagerApp.java")
        assertEquals(alpha, lookup.findForNode(fallbackNode))

        val nonDexNode = node("res/layout/main.xml", kind = NodeKind.RESOURCE_XML)
        assertNull(lookup.findForNode(nonDexNode))
    }

    @Test
    fun fastJavaDecompilerFixesCxExportBugs() {
        // Reproduces CX File Explorer's OneDriveFileHelper$a.d + MainActivity colliding imports + boolean branch
        val dInstrs = listOf(
            // if-nez p0 (reg 1), +8 (codeUnits: 2+2+1+2+1 = 8)
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t(
                com.android.tools.smali.dexlib2.Opcode.IF_NEZ, 1, 8
            ),
            // Inside early-return branch: reuse reg 1 with an unrelated logger call result
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_STATIC, 0, 0, 0, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Lax/c7/b;", "h", emptyList(), "Lax/c7/b;"
                )
            ), // 3 units (total 5)
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x(
                com.android.tools.smali.dexlib2.Opcode.MOVE_RESULT_OBJECT, 1
            ), // 1 unit (total 6)
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_VIRTUAL, 1, 1, 0, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Lax/c7/b;", "log", emptyList(), "V"
                )
            ), // 3 units (total 9) -> wait, adjust offset to 10!
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x(
                com.android.tools.smali.dexlib2.Opcode.RETURN_VOID
            ), // 1 unit (total 10)
            // After branch target (offset 10): p0 (reg 1) MUST still be 'user', NOT poisoned var1!
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22c(
                com.android.tools.smali.dexlib2.Opcode.IGET_BOOLEAN, 0, 1,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableFieldReference(
                    "Lcom/example/User;", "active", "Z"
                )
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t(
                com.android.tools.smali.dexlib2.Opcode.IF_EQZ, 0, 3
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x(
                com.android.tools.smali.dexlib2.Opcode.RETURN_VOID
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x(
                com.android.tools.smali.dexlib2.Opcode.RETURN_VOID
            )
        )
        // Compute exact target offset for first IF_NEZ (sum of codeUnits of instructions 1..4)
        val firstJumpOffset = dInstrs.subList(0, 5).sumOf { it.codeUnits }
        val fixedInstrs = dInstrs.toMutableList().also {
            it[0] = com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t(
                com.android.tools.smali.dexlib2.Opcode.IF_NEZ, 1, firstJumpOffset
            )
        }

        val methodD = com.android.tools.smali.dexlib2.immutable.ImmutableMethod(
            "Lcom/example/Service;",
            "onUser",
            listOf(com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter("Lcom/example/User;", emptySet(), "user")),
            "V",
            0x1,
            emptySet(),
            emptySet(),
            com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation(2, fixedInstrs, emptyList(), emptyList())
        )

        val classDef = com.android.tools.smali.dexlib2.immutable.ImmutableClassDef(
            "Lcom/example/Service;",
            0x1,
            "Ljava/lang/Object;",
            emptyList(),
            "Service.java",
            emptySet(),
            listOf(
                com.android.tools.smali.dexlib2.immutable.ImmutableField("Lcom/example/Service;", "first", "Lax/c7/b;", 0x2, null, emptySet(), emptySet()),
                com.android.tools.smali.dexlib2.immutable.ImmutableField("Lcom/example/Service;", "second", "Lax/q0/b;", 0x2, null, emptySet(), emptySet())
            ),
            listOf(methodD)
        )

        val java = com.example.core.engine.backends.FastJavaDecompiler.decompileClass(classDef, "com.example.Service")

        // 1. No colliding imports for 'b'
        assertFalse("Should not emit colliding import ax.c7.b:\n$java", java.contains("import ax.c7.b;"))
        assertFalse("Should not emit colliding import ax.q0.b:\n$java", java.contains("import ax.q0.b;"))
        assertTrue("Should qualify colliding field type ax.c7.b:\n$java", java.contains("private ax.c7.b first;"))
        assertTrue("Should qualify colliding field type ax.q0.b:\n$java", java.contains("private ax.q0.b second;"))

        // 2. Typed object & boolean conditions without '== null || ... == 0'
        assertTrue("Expected structured null check 'if (user == null) {':\n$java", java.contains("if (user == null) {"))
        assertTrue("Expected typed boolean check 'if (user.active) {':\n$java", java.contains("if (user.active) {"))
        assertFalse("Should not emit '// jump to target':\n$java", java.contains("// jump to target"))
        assertFalse("Should not emit '== null ||':\n$java", java.contains("== null ||"))
        assertFalse("Should not emit '!= null &&':\n$java", java.contains("!= null &&"))

        // 3. Branch-safe register restoration: user MUST NOT be clobbered by var1
        assertFalse("Early-return branch clobbered 'user' into var1.active:\n$java", java.contains("var1.active"))
    }

    @Test
    fun fastJavaDecompilerHandlesWideArgsEmptyElseAndConstZero() {
        val instrs = listOf(
            // long arg pair in regs 0,1 passed to Long.valueOf(J)
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21s(
                com.android.tools.smali.dexlib2.Opcode.CONST_WIDE_16, 0, 1000
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_STATIC, 2, 0, 1, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Ljava/lang/Long;", "valueOf", listOf("J"), "Ljava/lang/Long;"
                )
            ),
            // double arg pair in regs 2,3 + int arg in reg 4 -> Math.scalb(DI)D
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21s(
                com.android.tools.smali.dexlib2.Opcode.CONST_WIDE_16, 2, 42
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n(
                com.android.tools.smali.dexlib2.Opcode.CONST_4, 4, 2
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_STATIC, 3, 2, 3, 4, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Ljava/lang/Math;", "scalb", listOf("D", "I"), "D"
                )
            ),
            // Empty else block + constant 0 condition:
            // if-eqz r5 (0), +3 (skips goto) -> else ends immediately at return
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11n(
                com.android.tools.smali.dexlib2.Opcode.CONST_4, 5, 0
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction21t(
                com.android.tools.smali.dexlib2.Opcode.IF_EQZ, 5, 3
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10t(
                com.android.tools.smali.dexlib2.Opcode.GOTO, 1
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10x(
                com.android.tools.smali.dexlib2.Opcode.RETURN_VOID
            )
        )
        val method = com.android.tools.smali.dexlib2.immutable.ImmutableMethod(
            "Lcom/example/WideTest;",
            "run",
            emptyList(),
            "V",
            0x9,
            emptySet(),
            emptySet(),
            com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation(6, instrs, emptyList(), emptyList())
        )
        val classDef = com.android.tools.smali.dexlib2.immutable.ImmutableClassDef(
            "Lcom/example/WideTest;",
            0x1,
            "Ljava/lang/Object;",
            emptyList(),
            "WideTest.java",
            emptySet(),
            emptyList(),
            listOf(method)
        )

        val java = com.example.core.engine.backends.FastJavaDecompiler.decompileClass(classDef, "com.example.WideTest")
        assertTrue("Expected single long arg Long.valueOf(1000L):\n$java", java.contains("Long.valueOf(1000L);"))
        assertFalse("Should not leak high-word register r1:\n$java", java.contains("Long.valueOf(1000L,"))
        assertTrue("Expected Math.scalb(42L, 2) without high-word reg:\n$java", java.contains("Math.scalb(42L, 2);"))
        assertFalse("Should not emit empty else block:\n$java", java.contains("} else {"))
        assertFalse("Should not emit '0 != 0':\n$java", java.contains("0 != 0"))
        assertTrue("Expected simplified 'if (false)':\n$java", java.contains("if (false) {"))
    }

    @Test
    fun fastJavaDecompilerLiftsCastsComparesLitOpsAndEmptyIfElse() {
        val instrs = listOf(
            // Static method with 5 regs & 1 int param: 'secs' is in reg 4
            // int-to-long v1, p0 (reg 4)
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction12x(
                com.android.tools.smali.dexlib2.Opcode.INT_TO_LONG, 1, 4
            ),
            // cmp-long v3, v1, v1
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction23x(
                com.android.tools.smali.dexlib2.Opcode.CMP_LONG, 3, 1, 1
            ),
            // xor-int/lit8 v0, p0 (reg 4), 3
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22b(
                com.android.tools.smali.dexlib2.Opcode.XOR_INT_LIT8, 0, 4, 3
            ),
            // DateUtils.formatElapsedTime(v1)
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction35c(
                com.android.tools.smali.dexlib2.Opcode.INVOKE_STATIC, 2, 1, 2, 0, 0, 0,
                com.android.tools.smali.dexlib2.immutable.reference.ImmutableMethodReference(
                    "Landroid/text/format/DateUtils;", "formatElapsedTime", listOf("J"), "Ljava/lang/String;"
                )
            ),
            // if-ne v3, v0, +3 -> goto +2 -> return v0
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction22t(
                com.android.tools.smali.dexlib2.Opcode.IF_NE, 3, 0, 3
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction10t(
                com.android.tools.smali.dexlib2.Opcode.GOTO, 2
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x(
                com.android.tools.smali.dexlib2.Opcode.RETURN, 0
            ),
            com.android.tools.smali.dexlib2.immutable.instruction.ImmutableInstruction11x(
                com.android.tools.smali.dexlib2.Opcode.RETURN, 4
            )
        )
        val method = com.android.tools.smali.dexlib2.immutable.ImmutableMethod(
            "Lcom/example/CastTest;",
            "compute",
            listOf(com.android.tools.smali.dexlib2.immutable.ImmutableMethodParameter("I", emptySet(), "secs")),
            "I",
            0x9,
            emptySet(),
            emptySet(),
            com.android.tools.smali.dexlib2.immutable.ImmutableMethodImplementation(5, instrs, emptyList(), emptyList())
        )
        val classDef = com.android.tools.smali.dexlib2.immutable.ImmutableClassDef(
            "Lcom/example/CastTest;",
            0x1,
            "Ljava/lang/Object;",
            emptyList(),
            "CastTest.java",
            emptySet(),
            emptyList(),
            listOf(method)
        )

        val java = com.example.core.engine.backends.FastJavaDecompiler.decompileClass(classDef, "com.example.CastTest")
        assertTrue("Expected int-to-long cast:\n$java", java.contains("((long) secs)"))
        assertFalse("Should not leak r1 in formatElapsedTime:\n$java", java.contains("formatElapsedTime(r1)"))
        assertTrue("Expected Long.compare lifting:\n$java", java.contains("Long.compare("))
        assertTrue("Expected xor-int/lit8 lifting:\n$java", java.contains("(secs ^ 3)"))
        assertTrue("Expected empty if-else folded to !=:\n$java", java.contains("!= (secs ^ 3)) {"))
        assertFalse("Should not leave empty '} else {':\n$java", java.contains("} else {"))
    }

    @Test
    fun fastStreamingExportAndSinglePassBatchExtractorWork() = runBlocking {
        val dir = java.nio.file.Files.createTempDirectory("bytelab_fast_export_test").toFile()
        try {
            val apk = File(dir, "sample.apk")
            val pngBytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4)
            java.util.zip.ZipOutputStream(apk.outputStream()).use { zos ->
                zos.putNextEntry(java.util.zip.ZipEntry("res/hero.png.import"))
                zos.write(pngBytes)
                zos.closeEntry()
                zos.putNextEntry(java.util.zip.ZipEntry("assets/note.txt"))
                zos.write("hello".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val reader = StreamingArchiveReader()
            reader.openZipSession(apk).use { session ->
                assertTrue(session.hasEntry("res/hero.png.import"))
                val baos = ByteArrayOutputStream()
                val copied = session.copyEntryToStreamBounded("res/hero.png.import", baos)
                assertEquals(pngBytes.size.toLong(), copied)
                assertTrue(baos.toByteArray().contentEquals(pngBytes))
            }

            val outZip = File(dir, "exported.zip")
            val nodes = listOf(
                node("Assets/hero.png", kind = NodeKind.ASSET).copy(
                    rawArchivePath = "res/hero.png.import",
                    sizeBytes = pngBytes.size.toLong()
                ),
                node("App Source/com/example/Main.java", kind = NodeKind.DEX_CLASS)
            )
            val summary = StreamingProjectExporter(reader).exportProjectZipFastToFile(
                sourceFile = apk,
                targetZipFile = outZip,
                projectName = "FastTest",
                nodes = nodes,
                metadataJson = """{"packageName":"com.example"}""",
                renderNodeContent = { n ->
                    ReconstructionOutput(
                        backend = BackendType.JAVA,
                        title = n.displayName,
                        virtualPath = n.virtualPath,
                        content = "class Main {}",
                        provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                        confidence = 0.85f
                    )
                },
                onProgress = { _, _, _ -> }
            )
            assertEquals(4, summary.exportedFiles)
            assertTrue(outZip.exists() && outZip.length() > 0L)

            val batchDir = File(dir, "media_out")
            val batchRes = com.example.core.engine.BatchAssetExtractor.extractFromArchive(
                archiveFile = apk,
                outputDir = batchDir,
                filter = com.example.core.engine.BatchAssetExtractor.ExtractFilter.IMAGES
            )
            assertEquals(1, batchRes.extractedCount)
            assertTrue(batchDir.walkTopDown().any { it.isFile && it.name == "hero.png" })
        } finally {
            dir.deleteRecursively()
        }
    }
}
