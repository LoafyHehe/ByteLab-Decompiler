package com.example

import com.example.core.engine.BackendType
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.ReconstructionOutput
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.StreamingProjectExporter
import com.example.core.engine.ElfCppLifter
import com.example.core.engine.backends.NativeCppBackend
import com.example.core.engine.pe.CppControlFlowLifter
import com.example.core.engine.pe.CppDeobfuscator
import com.example.core.engine.pe.CppSymbolDemangler
import com.example.core.engine.pe.PeBinaryAnalyzer
import com.example.core.engine.pe.X86Disassembler
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class V004CppAndPreloadTest {

    private fun findRepoFile(relativePath: String): File {
        var dir: File? = File(System.getProperty("user.dir") ?: ".").absoluteFile
        repeat(4) {
            val cur = dir ?: return@repeat
            val cand = File(cur, relativePath)
            if (cand.exists()) return cand
            dir = cur.parentFile
        }
        return File(relativePath)
    }

    @Test
    fun licenseReadmeAndDocsAreGplV3Year2027AndVersion004() {
        val licenseFile = findRepoFile("LICENSE")
        assertTrue("LICENSE should exist at repo root", licenseFile.exists())
        val licenseText = licenseFile.readText()
        assertTrue("LICENSE must be GNU GPL v3", licenseText.contains("GNU GENERAL PUBLIC LICENSE"))
        assertTrue("LICENSE must specify Version 3", licenseText.contains("Version 3, 29 June 2007"))
        assertFalse("LICENSE must not be MIT", licenseText.contains("MIT License"))

        val noticeFile = findRepoFile("NOTICE.md")
        if (noticeFile.exists()) {
            val notice = noticeFile.readText()
            assertTrue("NOTICE.md should reference GPL-3.0", notice.contains("GPL-3.0"))
            assertTrue("NOTICE.md should reference 2027", notice.contains("2027"))
            assertFalse("NOTICE.md should not mention MIT License", notice.contains("MIT License"))
        }

        val readmeFile = findRepoFile("README.md")
        assertTrue("README.md should exist", readmeFile.exists())
        val readme = readmeFile.readText()
        assertTrue("README.md should target v0.0.4", readme.contains("0.0.4"))
        assertTrue("README.md should state GPL-3.0", readme.contains("GPL-3.0"))

        val docsHtml = findRepoFile("docs/index.html")
        if (docsHtml.exists()) {
            val html = docsHtml.readText()
            assertTrue("docs/index.html should reference 0.0.4", html.contains("0.0.4"))
            assertTrue("docs/index.html should reference 2027", html.contains("2027"))
            assertTrue("docs/index.html should reference GPL-3.0", html.contains("GPL-3.0"))
        }
    }

    @Test
    fun cppSymbolDemanglerHandlesItaniumRttiTemplatesOperatorsAndMsvc() {
        val vtable = CppSymbolDemangler.demangle("_ZTV6Engine")
        assertEquals("Itanium", vtable.scheme)
        assertEquals("Engine", vtable.ownerClass)
        assertTrue("Expected vtable description, got ${vtable.displayName}", vtable.displayName.contains("vtable for Engine"))

        val typeinfo = CppSymbolDemangler.demangle("_ZTI6Engine")
        assertEquals("Engine", typeinfo.ownerClass)
        assertTrue(typeinfo.displayName.contains("typeinfo for Engine"))

        val typeinfoName = CppSymbolDemangler.demangle("_ZTS6Engine")
        assertEquals("Engine", typeinfoName.ownerClass)
        assertTrue(typeinfoName.displayName.contains("typeinfo name for Engine"))

        val opEq = CppSymbolDemangler.demangle("_ZN6EngineeqERKS_")
        assertEquals("Engine", opEq.ownerClass)
        assertTrue("Expected operator==, got ${opEq.displayName}", opEq.displayName.contains("operator=="))

        val stdVec = CppSymbolDemangler.demangle("_ZNSt6vectorIiE9push_backEi")
        assertTrue("Expected std::vector<int>::push_back, got ${stdVec.displayName}", stdVec.displayName.contains("std::vector") && stdVec.displayName.contains("push_back"))

        val msvcCtor = CppSymbolDemangler.demangle("??0Engine@@QEAA@XZ")
        assertEquals("MSVC", msvcCtor.scheme)
        assertEquals("Engine", msvcCtor.ownerClass)
        assertTrue(msvcCtor.displayName.contains("Engine::Engine"))

        val msvcVftable = CppSymbolDemangler.demangle("??_7Engine@@6B@")
        assertEquals("MSVC", msvcVftable.scheme)
        assertTrue(msvcVftable.displayName.contains("vftable"))

        val rustSym = CppSymbolDemangler.demangle("_ZN7bytelab6engine5decom17h0123456789abcdefE")
        assertEquals("Rust", rustSym.scheme)
        assertTrue(rustSym.displayName.contains("bytelab::engine::decom"))
    }

    @Test
    fun elfCppLifterAndNativeCppBackendRecoverRttiVtablesAndRodataStrings() {
        val elfBytes = buildSyntheticAarch64Elf()
        val report = ElfCppLifter.analyzeAndLift(elfBytes, maxFunctionsToLift = 12)
        assertTrue("Expected valid ELF64 lift report: ${report.error}", report.ok)
        assertTrue("Expected ARM64 arch, got ${report.arch}", report.arch.contains("ARM64"))
        assertTrue("Expected .rodata string index >= 1", report.rodataStringCount >= 1)

        val engineClass = report.recoveredClasses.firstOrNull { it.className == "Engine" }
        assertNotNull("Expected recovered Engine RTTI class, got ${report.recoveredClasses}", engineClass)
        assertTrue(
            "Expected virtual slot target Engine::tick in ${engineClass!!.slotTargets}",
            engineClass.slotTargets.any { it.contains("Engine::tick") }
        )

        val tickFn = report.recoveredFunctions.firstOrNull { it.displayName.contains("Engine::tick") }
        assertNotNull("Expected lifted Engine::tick function, got ${report.recoveredFunctions.map { it.displayName }}", tickFn)
        assertTrue(
            "Expected ADRP+ADD resolved string 'hello_bytelab', got ${tickFn!!.resolvedStrings}",
            tickFn.resolvedStrings.contains("hello_bytelab")
        )

        val rendered = report.renderCppSection()
        assertTrue("Expected class Engine vtable block:\n$rendered", rendered.contains("class Engine"))
        assertTrue("Expected return \"hello_bytelab\"; in lifted body:\n$rendered", rendered.contains("\"hello_bytelab\""))

        // Verify NativeCppBackend integrates ElfCppLifter end-to-end
        val tmpDir = Files.createTempDirectory("bytelab_elf_v004").toFile()
        try {
            val soFile = File(tmpDir, "libengine.so").apply { writeBytes(elfBytes) }
            val node = ReconstructedNode(
                projectId = "p_elf",
                virtualPath = "lib/arm64-v8a/libengine.so",
                rawArchivePath = null,
                displayName = "libengine.so",
                parentPath = "lib/arm64-v8a",
                kind = NodeKind.NATIVE_LIB,
                provenance = SourceProvenance.GENERATED_APPROXIMATION,
                recommendedBackend = BackendType.NATIVE_CPP,
                sizeBytes = elfBytes.size.toLong(),
                confidence = 0.9f,
                isFrameworkGenerated = false
            )
            val backend = NativeCppBackend(StreamingArchiveReader())
            val output = runBlocking { backend.reconstruct(soFile, tmpDir, node, null) }
            assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, output.provenance)
            assertTrue(output.content.contains("class Engine"))
            assertTrue(output.content.contains("\"hello_bytelab\""))
            assertTrue(output.content.contains("Java_com_example_Engine_nativeTick"))
        } finally {
            tmpDir.deleteRecursively()
        }
    }

    @Test
    fun peCppLifterRecoversVtableIndirectDispatchAndDeclaresStackLocals() {
        val pe = PeBinaryAnalyzer.PeBinaryInfo(
            isValidPe = true,
            is64Bit = true,
            isDll = false,
            machine = 0x8664,
            machineLabel = "x86_64",
            imageBase = 0x140000000L,
            entryPointRva = 0x1000L,
            sections = emptyList(),
            imports = emptyList(),
            exports = emptyList(),
            debugPdb = null,
            runtimeFunctions = emptyList(),
            stringsByRva = emptyMap(),
            hasClrHeader = false,
            protectionHints = null
        )

        val fn = CppControlFlowLifter.DiscoveredFunction(
            name = "Engine::dispatch",
            rawSymbol = "?dispatch@Engine@@QEAAXXZ",
            rva = 0x1000L,
            sizeBytes = 0x40
        )

        val insns = listOf(
            X86Disassembler.DecodedInstruction(0x1000L, 4, "48894c2418", "mov", "[rsp+0x18], rcx", X86Disassembler.FlowKind.SEQUENTIAL),
            X86Disassembler.DecodedInstruction(0x1004L, 3, "488b01", "mov", "rax, [rcx]", X86Disassembler.FlowKind.SEQUENTIAL),
            X86Disassembler.DecodedInstruction(0x1007L, 3, "ff5018", "call", "qword ptr [rax+0x18]", X86Disassembler.FlowKind.CALL, isIndirectBranch = true),
            X86Disassembler.DecodedInstruction(0x100AL, 1, "c3", "ret", "", X86Disassembler.FlowKind.RETURN)
        )

        val res = CppDeobfuscator.deobfuscateFunction(fn, insns, pe, emptyMap(), CppControlFlowLifter.TargetLanguage.CPP)
        val rendered = res.renderedLines.joinToString("\n")
        assertTrue("Expected stack local declaration `int64_t stack_18;`:\n$rendered", rendered.contains("int64_t stack_18;"))
        assertTrue("Expected recovered vtable slot dispatch:\n$rendered", rendered.contains("((VTable*)(rcx)->vptr)->slot_3("))

        val rttiHeader = CppControlFlowLifter.renderHeaderFile(
            binaryName = "engine.exe",
            pe = pe,
            pdb = null,
            rttiClasses = listOf(
                CppSymbolDemangler.RttiClassInfo(
                    className = "Engine",
                    vtableRva = 0x4000L,
                    slotCount = 2,
                    baseClasses = listOf("BaseObject"),
                    rttiScheme = "MSVC",
                    slotRvas = listOf(0x1000L, 0x1050L)
                )
            ),
            functions = listOf(fn)
        )
        assertTrue(rttiHeader.contains("class Engine : public BaseObject"))
        assertTrue(rttiHeader.contains("virtual void* slot_0(); // RVA 0x1000"))
        assertTrue(rttiHeader.contains("virtual void* slot_1(); // RVA 0x1050"))
    }

    @Test
    fun streamingProjectExporterExportsRawAssetsAndConcurrentRenderedSources() {
        val tempDir = Files.createTempDirectory("bytelab_export_v004").toFile()
        try {
            val sourceApk = File(tempDir, "sample.apk")
            val pngBytes = byteArrayOf(
                0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
                0x00, 0x00, 0x00, 0x0D, 0x49, 0x48, 0x44, 0x52
            )
            ZipOutputStream(sourceApk.outputStream()).use { zos ->
                zos.putNextEntry(ZipEntry("assets/logo.png"))
                zos.write(pngBytes)
                zos.closeEntry()
            }

            val nodes = listOf(
                ReconstructedNode(
                    projectId = "p_exp",
                    virtualPath = "res/assets/logo.png",
                    rawArchivePath = "assets/logo.png",
                    displayName = "logo.png",
                    parentPath = "res/assets",
                    kind = NodeKind.ASSET,
                    provenance = SourceProvenance.ORIGINAL_SOURCE,
                    recommendedBackend = BackendType.RAW_INFO,
                    sizeBytes = pngBytes.size.toLong(),
                    confidence = 1f,
                    isFrameworkGenerated = false
                ),
                ReconstructedNode(
                    projectId = "p_exp",
                    virtualPath = "src/MainActivity.kt",
                    rawArchivePath = null,
                    displayName = "MainActivity.kt",
                    parentPath = "src",
                    kind = NodeKind.DEX_CLASS,
                    provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                    recommendedBackend = BackendType.KOTLIN,
                    sizeBytes = 64L,
                    confidence = 0.95f,
                    isFrameworkGenerated = false
                )
            )

            val outZip = ByteArrayOutputStream()
            val exporter = StreamingProjectExporter(StreamingArchiveReader())
            val summary = runBlocking {
                exporter.exportProjectZip(
                    sourceFile = sourceApk,
                    projectName = "SampleApp",
                    nodes = nodes,
                    metadataJson = "{\"version\":\"0.0.4\"}",
                    outputStream = outZip,
                    renderNodeContent = { n ->
                        ReconstructionOutput(
                            backend = BackendType.KOTLIN,
                            title = n.displayName,
                            virtualPath = n.virtualPath,
                            content = "class MainActivity {}",
                            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
                            confidence = 0.95f
                        )
                    },
                    onProgress = { _, _, _ -> }
                )
            }

            assertEquals(4, summary.exportedFiles)
            val entries = HashMap<String, ByteArray>()
            ZipInputStream(outZip.toByteArray().inputStream()).use { zis ->
                var e = zis.nextEntry
                while (e != null) {
                    entries[e.name] = zis.readBytes()
                    e = zis.nextEntry
                }
            }
            assertTrue(entries.containsKey("BYTELAB_RECONSTRUCTION_REPORT.md"))
            assertTrue(entries.containsKey("bytelab_metadata.json"))
            assertTrue(entries["res/assets/logo.png"]?.contentEquals(pngBytes) == true)
            assertEquals("class MainActivity {}", entries["src/MainActivity.kt"]?.toString(Charsets.UTF_8))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun buildSyntheticAarch64Elf(): ByteArray {
        val totalSize = 0x3800
        val raw = ByteArray(totalSize)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

        // Section names in .shstrtab @ 0x200
        val shstrMap = LinkedHashMap<String, Int>()
        var strCur = 1 // offset 0 = '\0'
        fun addShStr(name: String): Int {
            shstrMap[name] = strCur
            val b = name.toByteArray(Charsets.US_ASCII)
            System.arraycopy(b, 0, raw, 0x200 + strCur, b.size)
            strCur += b.size + 1
            return shstrMap.getValue(name)
        }
        val shText = addShStr(".text")
        val shRodata = addShStr(".rodata")
        val shDataRelRo = addShStr(".data.rel.ro")
        val shDynstr = addShStr(".dynstr")
        val shDynsym = addShStr(".dynsym")
        val shShstrtab = addShStr(".shstrtab")

        // .rodata @ 0x2000: "hello_bytelab\0"
        val roStr = "hello_bytelab".toByteArray(Charsets.US_ASCII)
        System.arraycopy(roStr, 0, raw, 0x2000, roStr.size)

        // .text @ 0x1000:
        // 0x1000 (_ZN6Engine4tickEv):
        //   ADRP x0, #0x2000 (from PC=0x1000 -> page delta +1 -> imm=1, immlo=1 -> 0xB0000000)
        //   ADD  x0, x0, #0  (0x91000000)
        //   RET              (0xD65F03C0)
        //   NOP              (0xD503201F)
        // 0x1010 (Java_com_example_Engine_nativeTick):
        //   BL   0x1000      (delta -16B = -4 insns -> 0x94000000 | 0x03FFFFFC = 0x97FFFFFC)
        //   RET              (0xD65F03C0)
        buf.putInt(0x1000, 0xB0000000.toInt())
        buf.putInt(0x1004, 0x91000000.toInt())
        buf.putInt(0x1008, 0xD65F03C0.toInt())
        buf.putInt(0x100C, 0xD503201F.toInt())
        buf.putInt(0x1010, 0x97FFFFFC.toInt())
        buf.putInt(0x1014, 0xD65F03C0.toInt())

        // .data.rel.ro @ 0x3000: Itanium vtable for Engine (offset_to_top=0, typeinfo=0x2010, slot0=0x1000)
        buf.putLong(0x3000, 0L)
        buf.putLong(0x3008, 0x2010L)
        buf.putLong(0x3010, 0x1000L)

        // .dynstr @ 0x3100
        var dynCur = 1
        fun addDynStr(name: String): Int {
            val pos = dynCur
            val b = name.toByteArray(Charsets.US_ASCII)
            System.arraycopy(b, 0, raw, 0x3100 + pos, b.size)
            dynCur += b.size + 1
            return pos
        }
        val sTick = addDynStr("_ZN6Engine4tickEv")
        val sJni = addDynStr("Java_com_example_Engine_nativeTick")
        val sVtable = addDynStr("_ZTV6Engine")
        val sTypeinfo = addDynStr("_ZTI6Engine")
        val sTypeinfoName = addDynStr("_ZTS6Engine")

        // .dynsym @ 0x3200 (6 Elf64_Sym entries * 24B = 144B)
        fun writeSym(idx: Int, nameOff: Int, info: Int, shndx: Int, value: Long, size: Long) {
            val base = 0x3200 + idx * 24
            buf.putInt(base + 0, nameOff)
            buf.put(base + 4, info.toByte())
            buf.put(base + 5, 0)
            buf.putShort(base + 6, shndx.toShort())
            buf.putLong(base + 8, value)
            buf.putLong(base + 16, size)
        }
        writeSym(1, sTick, (1 shl 4) or 2, 1, 0x1000L, 12L)
        writeSym(2, sJni, (1 shl 4) or 2, 1, 0x1010L, 8L)
        writeSym(3, sVtable, (1 shl 4) or 1, 3, 0x3000L, 24L)
        writeSym(4, sTypeinfo, (1 shl 4) or 1, 2, 0x2010L, 16L)
        writeSym(5, sTypeinfoName, (1 shl 4) or 1, 2, 0x2020L, 10L)

        // Section Headers @ 0x3400 (7 * 64B)
        val shoff = 0x3400L
        fun writeShdr(idx: Int, name: Int, type: Int, flags: Long, addr: Long, offset: Long, size: Long, link: Int, info: Int, entSize: Long) {
            val b = shoff.toInt() + idx * 64
            buf.putInt(b + 0, name)
            buf.putInt(b + 4, type)
            buf.putLong(b + 8, flags)
            buf.putLong(b + 16, addr)
            buf.putLong(b + 24, offset)
            buf.putLong(b + 32, size)
            buf.putInt(b + 40, link)
            buf.putInt(b + 44, info)
            buf.putLong(b + 48, 8L)
            buf.putLong(b + 56, entSize)
        }
        writeShdr(0, 0, 0, 0L, 0L, 0L, 0L, 0, 0, 0L)
        writeShdr(1, shText, 1, 6L, 0x1000L, 0x1000L, 32L, 0, 0, 0L)
        writeShdr(2, shRodata, 1, 2L, 0x2000L, 0x2000L, 48L, 0, 0, 0L)
        writeShdr(3, shDataRelRo, 1, 3L, 0x3000L, 0x3000L, 24L, 0, 0, 0L)
        writeShdr(4, shDynstr, 3, 2L, 0x3100L, 0x3100L, 256L, 0, 0, 0L)
        writeShdr(5, shDynsym, 11, 2L, 0x3200L, 0x3200L, 6 * 24L, 4, 1, 24L)
        writeShdr(6, shShstrtab, 3, 0L, 0L, 0x200L, 128L, 0, 0, 0L)

        // ELF64 Header @ 0x0
        buf.put(0, 0x7F.toByte())
        buf.put(1, 'E'.code.toByte())
        buf.put(2, 'L'.code.toByte())
        buf.put(3, 'F'.code.toByte())
        buf.put(4, 2.toByte()) // ELF64
        buf.put(5, 1.toByte()) // LE
        buf.put(6, 1.toByte()) // EV_CURRENT
        buf.putShort(16, 3.toShort()) // ET_DYN
        buf.putShort(18, 183.toShort()) // EM_AARCH64
        buf.putInt(20, 1)
        buf.putLong(24, 0x1000L) // e_entry
        buf.putLong(40, shoff) // e_shoff
        buf.putShort(52, 64.toShort()) // e_ehsize
        buf.putShort(58, 64.toShort()) // e_shentsize
        buf.putShort(60, 7.toShort()) // e_shnum
        buf.putShort(62, 6.toShort()) // e_shstrndx

        return raw
    }
}
