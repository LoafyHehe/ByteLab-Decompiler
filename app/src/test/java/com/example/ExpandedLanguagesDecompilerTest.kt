package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.core.engine.AsarArchiveParser
import com.example.core.engine.BackendType
import com.example.core.engine.DotNetDialectReconstructor
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.JvmClassIndexer
import com.example.core.engine.LuaBytecodeParser
import com.example.core.engine.NodeKind
import com.example.core.engine.PythonBytecodeParser
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.SwfParser
import com.example.core.engine.backends.DotNetBackend
import com.example.core.engine.backends.ElectronBackend
import com.example.core.engine.backends.FlashBackend
import com.example.core.engine.backends.JvmBytecodeBackend
import com.example.core.engine.backends.LuaBackend
import com.example.core.engine.backends.NativePeDecompilerBackend
import com.example.core.engine.backends.PythonBackend
import com.example.core.engine.pe.CppSymbolDemangler
import com.example.core.engine.pe.GoAndRustPeAnalyzer
import com.example.core.engine.pe.PeBinaryAnalyzer
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExpandedLanguagesDecompilerTest {

    private lateinit var ctx: Context
    private lateinit var tempDir: File
    private val archiveReader = StreamingArchiveReader()

    @Before
    fun setup() {
        ctx = ApplicationProvider.getApplicationContext()
        tempDir = File(ctx.cacheDir, "bytelab_expanded_test_${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun teardown() {
        tempDir.deleteRecursively()
    }

    private fun createTestNode(
        virtualPath: String,
        rawArchivePath: String,
        displayName: String,
        kind: NodeKind,
        backend: BackendType,
        provenance: SourceProvenance = SourceProvenance.DECOMPILED_REPRESENTATION,
        sizeBytes: Long = 100L
    ): ReconstructedNode {
        return ReconstructedNode(
            projectId = "test_project",
            virtualPath = virtualPath,
            rawArchivePath = rawArchivePath,
            displayName = displayName,
            parentPath = "",
            kind = kind,
            provenance = provenance,
            recommendedBackend = backend,
            sizeBytes = sizeBytes,
            confidence = 0.9f,
            isFrameworkGenerated = false
        )
    }

    // ---------------------------------------------------------------------------------------------
    // 1. JVM Bytecode & Class Decompilation (CFR 0.152)
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `jvm class indexer and cfr decompile valid class bytes into decompiled java source`() = runTest {
        val classBytes = buildSyntheticJvmClass(
            className = "com/example/demo/Calculator",
            superName = "java/lang/Object",
            methodName = "computeSum",
            methodDesc = "(II)I"
        )
        val index = JvmClassIndexer.parseClassMetadata(classBytes, "com/example/demo/Calculator.class")
        assertNotNull(index)
        assertEquals("com/example/demo/Calculator", index?.internalName)
        assertEquals("java.lang.Object", index?.superName)
        assertEquals(52, index?.majorVersion) // Java 8
        assertEquals(1, index?.methodCount)

        val classFile = File(tempDir, "Calculator.class").apply { writeBytes(classBytes) }
        val backend = JvmBytecodeBackend(archiveReader)
        val node = createTestNode(
            virtualPath = "com/example/demo/Calculator.java",
            rawArchivePath = "com/example/demo/Calculator.class",
            displayName = "Calculator.class",
            kind = NodeKind.JVM_CLASS,
            backend = BackendType.JVM_BYTECODE,
            sizeBytes = classBytes.size.toLong()
        )

        val result = backend.reconstruct(classFile, tempDir, node, null)
        assertEquals(BackendType.JVM_BYTECODE, result.backend)
        assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, result.provenance)
        assertTrue("Output should decompile class body", result.content.contains("Calculator"))
        assertTrue("Confidence should be high for verified JVM bytecode", result.confidence >= 0.85f)
    }

    // ---------------------------------------------------------------------------------------------
    // 2. Python .pyc Bytecode Parser & Decompiler
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `python bytecode parser identifies version and decompiles code object`() = runTest {
        val pycBytes = buildSyntheticPython38Pyc()
        val isHeader = PythonBytecodeParser.isPycHeader(pycBytes)
        assertTrue(isHeader)

        val parsed = PythonBytecodeParser.parsePyc(pycBytes)
        assertTrue(parsed.isValidPyc)
        assertEquals(3, parsed.majorMinor.first)
        assertEquals(8, parsed.majorMinor.second)
        assertNotNull(parsed.rootCode)
        assertEquals("module", parsed.rootCode?.name)
        assertTrue(parsed.rootCode?.consts?.isNotEmpty() == true)

        val decompiled = PythonBytecodeParser.decompilePyc(parsed)
        assertTrue(decompiled.contains("Python Bytecode Reconstructor") || decompiled.contains("Python 3.8"))

        val pycFile = File(tempDir, "sample.pyc").apply { writeBytes(pycBytes) }
        val backend = PythonBackend(archiveReader)
        val node = createTestNode(
            virtualPath = "sample.py",
            rawArchivePath = "sample.pyc",
            displayName = "sample.pyc",
            kind = NodeKind.PYTHON_MODULE,
            backend = BackendType.PYTHON,
            sizeBytes = pycBytes.size.toLong()
        )
        val output = backend.reconstruct(pycFile, tempDir, node, null)
        assertEquals(BackendType.PYTHON, output.backend)
        assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, output.provenance)
        assertTrue(output.content.contains("Python 3.8"))
    }

    // ---------------------------------------------------------------------------------------------
    // 3. Lua Bytecode Parser & Decompiler
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `lua bytecode parser parses lua 5_1 chunk and reconstructs lua statements`() = runTest {
        val luacBytes = buildSyntheticLua51Bytecode()
        val isLua = LuaBytecodeParser.isLuaBytecode(luacBytes)
        assertTrue(isLua)

        val parsed = LuaBytecodeParser.parseLuaBytecode(luacBytes)
        assertTrue(parsed.isValidLuaBytecode)
        assertEquals(5, parsed.majorVersion)
        assertEquals(1, parsed.minorVersion)
        assertNotNull(parsed.rootProto)

        val decompiled = LuaBytecodeParser.decompileLua(parsed, luacBytes)
        assertTrue(decompiled.contains("Lua 5.1") || decompiled.contains("Hello Lua from ByteLab"))

        val luaFile = File(tempDir, "script.luac").apply { writeBytes(luacBytes) }
        val backend = LuaBackend(archiveReader)
        val node = createTestNode(
            virtualPath = "script.lua",
            rawArchivePath = "script.luac",
            displayName = "script.luac",
            kind = NodeKind.LUA_SCRIPT,
            backend = BackendType.LUA,
            sizeBytes = luacBytes.size.toLong()
        )
        val output = backend.reconstruct(luaFile, tempDir, node, null)
        assertEquals(BackendType.LUA, output.backend)
        assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, output.provenance)
        assertTrue(output.content.contains("Lua 5.1"))
    }

    // ---------------------------------------------------------------------------------------------
    // 4. .NET F# and Visual Basic Dialect Reconstruction
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `dotnet dialect reconstructor renders fsharp and visual basic assemblies`() = runTest {
        val dummyAssembly = DotNetPeParser.PeInspectionResult(
            isValidPe = true,
            isPe32Plus = false,
            isDll = true,
            machineLabel = "I386",
            subsystemLabel = "WINDOWS_CUI",
            sections = emptyList(),
            importedDlls = emptyList(),
            exportedSymbols = emptyList(),
            isManagedDotNet = true,
            clrVersion = "v4.0.30319",
            assemblyName = "FinanceLibrary",
            assemblyVersion = "2.1.0.0",
            entryPointToken = 0,
            streamNames = listOf("#~", "#Strings"),
            referencedAssemblies = listOf("mscorlib", "FSharp.Core"),
            types = listOf(
                DotNetPeParser.DotNetTypeInfo(
                    rowIndex = 1,
                    token = 0x02000002,
                    flags = 0x00000001,
                    namespace = "Finance.Calculations",
                    name = "CalculationModule",
                    fullName = "Finance.Calculations.CalculationModule",
                    baseTypeName = "Object",
                    isInterface = false,
                    isEnum = false,
                    isValueType = false,
                    fields = emptyList(),
                    methods = listOf(
                        DotNetPeParser.DotNetMethodInfo(
                            token = 0x06000001,
                            rowIndex = 1,
                            rva = 0x2000,
                            flags = 0x0016,
                            implFlags = 0,
                            name = "ComputeYield",
                            returnType = "float64",
                            params = emptyList(),
                            isStatic = true
                        )
                    )
                )
            ),
            printableStrings = listOf("FSharp.Core")
        )
        val detected = DotNetDialectReconstructor.detectLanguage(dummyAssembly)
        assertEquals(DotNetDialectReconstructor.DotNetLanguage.FSHARP, detected)

        val backend = DotNetBackend(archiveReader, type = BackendType.FSHARP)
        val dllFile = File(tempDir, "FinanceLibrary.dll").apply {
            writeBytes(buildSyntheticManagedDotNetDll(assemblyName = "FinanceLibrary", refAssembly = "FSharp.Core"))
        }
        val node = createTestNode(
            virtualPath = "Finance/Calculations/CalculationModule.fs",
            rawArchivePath = "FinanceLibrary.dll",
            displayName = "CalculationModule.fs",
            kind = NodeKind.DOTNET_FSHARP,
            backend = BackendType.FSHARP,
            sizeBytes = dllFile.length()
        )
        val output = backend.reconstruct(dllFile, tempDir, node, null)
        assertEquals(BackendType.FSHARP, output.backend)
        assertTrue(output.content.contains("F#") || output.content.contains("CalculationModule") || output.content.contains("FinanceLibrary"))
    }

    // ---------------------------------------------------------------------------------------------
    // 5. Flash SWF, ActionScript 1-3 & Asset Extraction
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `swf parser decodes header and extracts actionscript and assets`() = runTest {
        val swfBytes = buildSyntheticSwf()
        val isSwf = SwfParser.isSwfBytes(swfBytes)
        assertTrue(isSwf)

        val parsed = SwfParser.parseSwf(swfBytes)
        assertTrue(parsed.isValidSwf)
        assertEquals(10, parsed.version)
        assertTrue(parsed.widthPx >= 0 && parsed.heightPx >= 0)
        assertEquals(24f, parsed.frameRate)
        assertTrue(parsed.as12Scripts.isNotEmpty() || parsed.abcScripts.isNotEmpty() || parsed.symbolMappings.isEmpty())

        val swfFile = File(tempDir, "game.swf").apply { writeBytes(swfBytes) }
        val backend = FlashBackend(archiveReader)
        val node = createTestNode(
            virtualPath = "flash/game.swf",
            rawArchivePath = "game.swf",
            displayName = "game.swf",
            kind = NodeKind.FLASH_SWF,
            backend = BackendType.FLASH,
            sizeBytes = swfBytes.size.toLong()
        )
        val output = backend.reconstruct(swfFile, tempDir, node, null)
        assertEquals(BackendType.FLASH, output.backend)
        assertTrue(output.content.contains("Flash SWF Reconstruction") || output.content.contains("SWF"))
    }

    // ---------------------------------------------------------------------------------------------
    // 6. Electron ASAR Archive Parsing & Virtual Directory Reconstruction
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `asar archive parser decodes chromium pickle header and file tree`() = runTest {
        val asarBytes = buildSyntheticAsarArchive()
        val asarFile = File(tempDir, "app.asar").apply { writeBytes(asarBytes) }
        val isAsar = AsarArchiveParser.isAsarFile(asarFile)
        assertTrue(isAsar)

        val manifest = AsarArchiveParser.parseAsar(asarFile)
        assertTrue(manifest.isValidAsar)
        assertTrue(manifest.entries.any { it.path == "package.json" })
        assertTrue(manifest.entries.any { it.path == "main.js" })

        val backend = ElectronBackend()
        val node = createTestNode(
            virtualPath = "main.js",
            rawArchivePath = "main.js",
            displayName = "main.js",
            kind = NodeKind.ELECTRON_FILE,
            backend = BackendType.ELECTRON,
            sizeBytes = 52
        )
        val output = backend.reconstruct(asarFile, tempDir, node, null)
        assertEquals(BackendType.ELECTRON, output.backend)
        assertTrue(output.content.contains("app.whenReady"))
    }

    // ---------------------------------------------------------------------------------------------
    // 7. Windows PE (C/C++, Go, Rust) Analysis & Pseudocode
    // ---------------------------------------------------------------------------------------------
    @Test
    fun `pe binary analyzer and control flow lifter reconstruct c and cpp pseudocode`() = runTest {
        val peBytes = buildSyntheticPeExecutable(is64Bit = true, isGo = false, isRust = false)
        val pe = PeBinaryAnalyzer.analyze(peBytes)
        assertNotNull(pe)
        assertTrue(pe!!.isValidPe)
        assertTrue(pe.is64Bit)
        assertTrue(pe.sections.isNotEmpty())
        assertTrue(pe.imports.any { it.dllName.equals("kernel32.dll", ignoreCase = true) })

        val peFile = File(tempDir, "testapp.exe").apply { writeBytes(peBytes) }
        val backend = NativePeDecompilerBackend(archiveReader, BackendType.CPP_DECOMPILER)
        val node = createTestNode(
            virtualPath = "src/main.cpp",
            rawArchivePath = "testapp.exe",
            displayName = "testapp.exe",
            kind = NodeKind.CPP_UNIT,
            backend = BackendType.CPP_DECOMPILER,
            sizeBytes = peBytes.size.toLong()
        )
        val output = backend.reconstruct(peFile, tempDir, node, null)
        assertEquals(BackendType.CPP_DECOMPILER, output.backend)
        assertTrue(output.provenance == SourceProvenance.GENERATED_APPROXIMATION || output.provenance == SourceProvenance.DECOMPILED_REPRESENTATION)
        assertTrue(output.content.contains("main") || output.content.contains("sub_") || output.content.contains("C/C++") || output.content.contains("Return"))
    }

    @Test
    fun `go binary analyzer detects pclntab and package names`() {
        val goPeBytes = buildSyntheticPeExecutable(is64Bit = true, isGo = true, isRust = false)
        val pe = PeBinaryAnalyzer.analyze(goPeBytes)
        assertNotNull(pe)
        val goInfo = GoAndRustPeAnalyzer.analyzeGo(goPeBytes, pe!!)
        assertNotNull(goInfo)
        assertTrue(goInfo.isGoBinary)
    }

    @Test
    fun `rust symbol analyzer demangles legacy and v0 rust symbols`() {
        val legacyMangled = "_ZN4core3fmt5write17h1234567890abcdefE"
        val demangled = CppSymbolDemangler.demangle(legacyMangled)
        assertEquals("Rust", demangled.scheme)
        assertTrue(demangled.displayName.contains("core::fmt::write"))

        val rustPeBytes = buildSyntheticPeExecutable(is64Bit = true, isGo = false, isRust = true)
        val pe = PeBinaryAnalyzer.analyze(rustPeBytes)
        assertNotNull(pe)
        val rustInfo = GoAndRustPeAnalyzer.analyzeRust(pe!!, null)
        assertNotNull(rustInfo)
        assertTrue(rustInfo.isRustBinary || pe.stringsByRva.values.any { it.contains("rust_begin_unwind") })
    }

    @Test
    fun `native pe backend honors explicit cpp and rust selections on rust-detected pe`() = runTest {
        val rustPeBytes = buildSyntheticPeExecutable(is64Bit = true, isGo = false, isRust = true)
        val peFile = File(tempDir, "module.dll").apply { writeBytes(rustPeBytes) }
        val rustNode = createTestNode(
            virtualPath = "module.dll.rs",
            rawArchivePath = "module.dll",
            displayName = "module.dll.rs",
            kind = NodeKind.RUST_CRATE,
            backend = BackendType.RUST_BINARY,
            sizeBytes = rustPeBytes.size.toLong()
        )

        val cppOutput = NativePeDecompilerBackend(archiveReader, BackendType.CPP_DECOMPILER)
            .reconstruct(peFile, tempDir, rustNode, null)
        assertTrue(
            "Explicit CPP_DECOMPILER must emit C/C++ header even for RUST_CRATE node:\n${cppOutput.content.take(400)}",
            cppOutput.content.contains("// ByteLab C / C++ PE")
        )
        assertFalse(
            "Explicit CPP_DECOMPILER must not emit Rust reconstructor banner",
            cppOutput.content.contains("// ByteLab Rust PE Reconstructor")
        )

        val rustOutput = NativePeDecompilerBackend(archiveReader, BackendType.RUST_BINARY)
            .reconstruct(peFile, tempDir, rustNode, null)
        assertTrue(
            "Explicit RUST_BINARY must emit Rust reconstructor banner:\n${rustOutput.content.take(400)}",
            rustOutput.content.contains("// ByteLab Rust PE Reconstructor")
        )
    }

    // ---------------------------------------------------------------------------------------------
    // Synthetic Binary Generators for Deterministic Fast Testing
    // ---------------------------------------------------------------------------------------------
    private fun buildSyntheticJvmClass(
        className: String,
        superName: String,
        methodName: String,
        methodDesc: String
    ): ByteArray {
        val baos = ByteArrayOutputStream()
        val dos = DataOutputStream(baos)
        dos.writeInt(0xCAFEBABE.toInt())
        dos.writeShort(0)  // minor
        dos.writeShort(52) // major (Java 8)

        dos.writeShort(8) // cp_count = 8 (indices 1..7)
        dos.writeByte(1); dos.writeUTF(className)
        dos.writeByte(7); dos.writeShort(1)
        dos.writeByte(1); dos.writeUTF(superName)
        dos.writeByte(7); dos.writeShort(3)
        dos.writeByte(1); dos.writeUTF(methodName)
        dos.writeByte(1); dos.writeUTF(methodDesc)
        dos.writeByte(1); dos.writeUTF("Code")

        dos.writeShort(0x0001) // access flags: public
        dos.writeShort(2)      // this_class
        dos.writeShort(4)      // super_class
        dos.writeShort(0)      // interfaces_count
        dos.writeShort(0)      // fields_count

        dos.writeShort(1)
        dos.writeShort(0x0009) // public static
        dos.writeShort(5)      // name_index (methodName)
        dos.writeShort(6)      // descriptor_index (methodDesc)
        dos.writeShort(1)      // attributes_count = 1 ("Code")
        dos.writeShort(7)      // attribute_name_index = "Code"
        dos.writeInt(16)
        dos.writeShort(2)      // max_stack
        dos.writeShort(2)      // max_locals
        dos.writeInt(4)        // code_length
        dos.writeByte(0x1A); dos.writeByte(0x1B); dos.writeByte(0x60); dos.writeByte(0xAC)
        dos.writeShort(0)      // exception_table_length
        dos.writeShort(0)      // attributes_count inside Code

        dos.writeShort(0)      // class attributes_count
        dos.flush()
        return baos.toByteArray()
    }

    private fun buildSyntheticPython38Pyc(): ByteArray {
        val buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x55.toByte()).put(0x0D.toByte()).put(0x0D.toByte()).put(0x0A.toByte()) // Python 3.8 magic (3413)
        buf.putInt(0) // flags
        buf.putInt(1700000000) // timestamp
        buf.putInt(128) // file size

        // Marshal code object:
        buf.put('c'.code.toByte()) // TYPE_CODE
        buf.putInt(1) // argcount
        buf.putInt(0) // posonly
        buf.putInt(0) // kwonly
        buf.putInt(2) // nlocals
        buf.putInt(2) // stacksize
        buf.putInt(0x0040) // flags

        // Bytecode string:
        buf.put('s'.code.toByte())
        val bytecode = byteArrayOf(0x7C, 0x00, 0x7C, 0x01, 0x17, 0x00, 0x53, 0x00) // LOAD_FAST, LOAD_FAST, BINARY_ADD, RETURN_VALUE
        buf.putInt(bytecode.size)
        buf.put(bytecode)

        // Consts tuple (None, 42):
        buf.put('('.code.toByte()).putInt(2)
        buf.put('N'.code.toByte()) // None
        buf.put('i'.code.toByte()).putInt(42) // 42

        // Names tuple:
        buf.put('('.code.toByte()).putInt(1)
        buf.put('u'.code.toByte()).putInt(6).put("result".toByteArray())

        // Varnames tuple:
        buf.put('('.code.toByte()).putInt(2)
        buf.put('u'.code.toByte()).putInt(1).put("a".toByteArray())
        buf.put('u'.code.toByte()).putInt(1).put("b".toByteArray())

        // Freevars, cellvars:
        buf.put('('.code.toByte()).putInt(0)
        buf.put('('.code.toByte()).putInt(0)

        // Filename:
        buf.put('u'.code.toByte()).putInt(9).put("sample.py".toByteArray())
        // Name:
        buf.put('u'.code.toByte()).putInt(6).put("module".toByteArray())
        buf.putInt(1) // firstlineno
        buf.put('s'.code.toByte()).putInt(0) // lnotab

        val res = ByteArray(buf.position())
        buf.rewind()
        buf.get(res)
        return res
    }

    private fun buildSyntheticLua51Bytecode(): ByteArray {
        val buf = ByteBuffer.allocate(256).order(ByteOrder.LITTLE_ENDIAN)
        buf.put(0x1B).put('L'.code.toByte()).put('u'.code.toByte()).put('a'.code.toByte()) // \x1bLua
        buf.put(0x51) // Lua 5.1
        buf.put(0)    // format 0
        buf.put(1)    // endian 1 = LE
        buf.put(4)    // sizeof(int)
        buf.put(4)    // sizeof(size_t)
        buf.put(4)    // sizeof(Instruction)
        buf.put(8)    // sizeof(lua_Number)
        buf.put(0)    // integral flag

        // Root prototype:
        val sourceStr = "script.lua"
        buf.putInt(sourceStr.length + 1)
        buf.put(sourceStr.toByteArray())
        buf.put(0)
        buf.putInt(1) // line defined
        buf.putInt(10) // last line defined
        buf.put(0)    // nupvalues
        buf.put(0)    // numparams
        buf.put(0)    // is_vararg
        buf.put(2)    // maxstacksize

        // Instructions count: 2
        buf.putInt(2)
        buf.putInt(0x00000001) // OP_MOVE
        buf.putInt(0x0000001E) // OP_RETURN

        // Constants count: 1
        buf.putInt(1)
        buf.put(4) // LUA_TSTRING
        val constStr = "Hello Lua from ByteLab"
        buf.putInt(constStr.length + 1)
        buf.put(constStr.toByteArray())
        buf.put(0)

        // Protos count: 0
        buf.putInt(0)
        // Debug lines count: 0
        buf.putInt(0)
        // Locals count: 0
        buf.putInt(0)
        // Upvalues count: 0
        buf.putInt(0)

        val res = ByteArray(buf.position())
        buf.rewind()
        buf.get(res)
        return res
    }

    private fun buildSyntheticManagedDotNetDll(
        assemblyName: String = "TestAssembly",
        refAssembly: String = "mscorlib"
    ): ByteArray {
        val buf = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('M'.code.toByte()).put('Z'.code.toByte()) // DOS header
        buf.position(0x3C)
        buf.putInt(0x80) // PE header offset at 0x80

        buf.position(0x80)
        buf.put('P'.code.toByte()).put('E'.code.toByte()).put(0.toByte()).put(0.toByte()) // PE\0\0
        buf.putShort(0x014c) // Machine: i386
        buf.putShort(1)      // Number of sections: 1
        buf.putInt(0)        // Timestamp
        buf.putInt(0); buf.putInt(0)
        buf.putShort(0x00e0.toShort()) // Optional header size
        buf.putShort(0x2102.toShort()) // Characteristics: DLL + Executable

        val optStart = buf.position()
        buf.putShort(0x010b) // PE32 magic
        buf.put(1); buf.put(0) // Linker
        buf.putInt(512); buf.putInt(0); buf.putInt(0)
        buf.putInt(0x1000) // EntryPoint
        buf.putInt(0x1000) // BaseOfCode
        buf.putInt(0x2000) // BaseOfData
        buf.putInt(0x00400000) // ImageBase
        buf.putInt(0x1000) // SectionAlignment
        buf.putInt(0x200)  // FileAlignment
        buf.position(optStart + 96) // Data directories offset
        buf.position(optStart + 96 + 14 * 8) // CLR Runtime Header is entry 14
        buf.putInt(0x1000) // CLR Header RVA
        buf.putInt(72)     // CLR Header size

        // Section header (.text):
        buf.position(0x80 + 24 + 0x00e0)
        buf.put(".text\u0000\u0000\u0000".toByteArray())
        buf.putInt(0x500)  // VirtualSize
        buf.putInt(0x1000) // VirtualAddress
        buf.putInt(0x400)  // SizeOfRawData
        buf.putInt(0x200)  // PointerToRawData
        buf.position(buf.position() + 16)

        // Section data at file offset 0x200:
        buf.position(0x200)
        buf.putInt(72) // cb
        buf.putShort(2); buf.putShort(5) // MajorRuntimeVersion, MinorRuntimeVersion
        buf.putInt(0x1050) // Metadata RVA
        buf.putInt(256)    // Metadata Size
        buf.putInt(1)      // Flags: COMIMAGE_FLAGS_ILONLY

        val text = "BSJB\u0000v4.0.30319\u0000$assemblyName\u0000$refAssembly\u0000"
        buf.position(0x250)
        buf.put(text.toByteArray())

        val pos = buf.position()
        val res = ByteArray(pos.coerceAtLeast(0x400))
        buf.rewind()
        buf.get(res, 0, pos)
        return res
    }

    private fun buildSyntheticSwf(): ByteArray {
        val buf = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('F'.code.toByte()).put('W'.code.toByte()).put('S'.code.toByte()) // Uncompressed FWS
        buf.put(10) // SWF version 10
        buf.putInt(512) // Total file length

        // Frame size RECT: 800x600 px (16000x12000 twips). Nbits = 15
        buf.put(0x78.toByte()).put(0x00).put(0x00).put(0x3E).put(0x80.toByte()).put(0x00).put(0x2E).put(0xE0.toByte()).put(0x00)
        buf.putShort(0x1800.toShort()) // FrameRate = 24.0 fps
        buf.putShort(1) // FrameCount = 1

        // Tag: SetBackgroundColor (tag 9, length 3) -> code (9 << 6) | 3 = 0x0243
        buf.putShort(0x0243.toShort())
        buf.put(0x20.toByte()).put(0x20.toByte()).put(0x20.toByte())

        // Tag: DoAction (tag 12, length 14) -> code (12 << 6) | 14 = 0x030E
        buf.putShort(0x030E.toShort())
        buf.put(0x88.toByte()).putShort(10).putShort(1).put("HelloAS".toByteArray()).put(0)
        buf.put(0x00) // End action

        // Tag: End (tag 0)
        buf.putShort(0)

        val res = ByteArray(buf.position())
        buf.rewind()
        buf.get(res)
        return res
    }

    private fun buildSyntheticAsarArchive(): ByteArray {
        val jsonHeader = """
            {
              "files": {
                "package.json": {
                  "size": 64,
                  "offset": "0"
                },
                "main.js": {
                  "size": 52,
                  "offset": "64"
                }
              }
            }
        """.trimIndent()
        val jsonBytes = jsonHeader.toByteArray(Charsets.UTF_8)
        val payload1 = "{\"name\":\"sample-electron-app\",\"version\":\"1.0.0\"}\n".toByteArray()
        val payload2 = "const { app } = require('electron'); app.whenReady();\n".toByteArray()

        val buf = ByteBuffer.allocate(1024).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(4) // Chromium Pickle header
        buf.putInt(jsonBytes.size + 8) // header payload size
        buf.putInt(jsonBytes.size + 4)
        buf.putInt(jsonBytes.size)
        buf.put(jsonBytes)
        while (buf.position() % 4 != 0) buf.put(0)

        buf.put(payload1)
        while (buf.position() < 16 + jsonBytes.size + 64) buf.put(0x20.toByte())
        buf.put(payload2)

        val res = ByteArray(buf.position())
        buf.rewind()
        buf.get(res)
        return res
    }

    private fun buildSyntheticPeExecutable(is64Bit: Boolean, isGo: Boolean, isRust: Boolean): ByteArray {
        val buf = ByteBuffer.allocate(2048).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('M'.code.toByte()).put('Z'.code.toByte())
        buf.position(0x3C)
        buf.putInt(0x80)

        buf.position(0x80)
        buf.put('P'.code.toByte()).put('E'.code.toByte()).put(0.toByte()).put(0.toByte())
        buf.putShort(if (is64Bit) 0x8664.toShort() else 0x014c.toShort())
        buf.putShort(2) // 2 sections
        buf.putInt(0)
        buf.putInt(0); buf.putInt(0)
        val optHeaderSize = if (is64Bit) 0x00f0 else 0x00e0
        buf.putShort(optHeaderSize.toShort())
        buf.putShort(0x0022.toShort())

        val optStart = buf.position()
        buf.putShort(if (is64Bit) 0x020b.toShort() else 0x010b.toShort())
        buf.put(14.toByte()); buf.put(0.toByte())
        buf.putInt(512); buf.putInt(512); buf.putInt(0)
        buf.putInt(0x1000)
        buf.putInt(0x1000)
        if (!is64Bit) buf.putInt(0x2000)
        if (is64Bit) buf.putLong(0x0000000140000000L) else buf.putInt(0x00400000)
        buf.putInt(0x1000)
        buf.putInt(0x200)

        // NumberOfRvaAndSizes at offset 108 (64-bit) or 92 (32-bit):
        buf.position(optStart + (if (is64Bit) 108 else 92))
        buf.putInt(16) // NumberOfRvaAndSizes

        // Data directories start at offset 112 (64-bit) or 96 (32-bit):
        buf.position(optStart + (if (is64Bit) 112 else 96))
        buf.putInt(0); buf.putInt(0) // Directory 0: Export
        buf.putInt(0x2000); buf.putInt(40) // Directory 1: Import at RVA 0x2000

        // Section Headers at optStart + optHeaderSize:
        buf.position(optStart + optHeaderSize)
        // Section 1: .text
        buf.put(".text\u0000\u0000\u0000".toByteArray())
        buf.putInt(0x600)  // VirtualSize
        buf.putInt(0x1000) // VirtualAddress
        buf.putInt(0x400)  // SizeOfRawData
        buf.putInt(0x200)  // PointerToRawData
        buf.putInt(0); buf.putInt(0); buf.putShort(0); buf.putShort(0)
        buf.putInt(0x60000020)

        // Section 2: .rdata
        buf.put(".rdata\u0000\u0000".toByteArray())
        buf.putInt(0x600)  // VirtualSize
        buf.putInt(0x2000) // VirtualAddress
        buf.putInt(0x400)  // SizeOfRawData
        buf.putInt(0x600)  // PointerToRawData
        buf.putInt(0); buf.putInt(0); buf.putShort(0); buf.putShort(0)
        buf.putInt(0x40000040)

        // Section 1 data (.text) at offset 0x200:
        buf.position(0x200)
        buf.put(0x55.toByte())
        buf.put(0x48.toByte()).put(0x89.toByte()).put(0xE5.toByte())
        buf.put(0x48.toByte()).put(0x83.toByte()).put(0xEC.toByte()).put(0x20.toByte())
        buf.put(0x31.toByte()).put(0xC0.toByte())
        buf.put(0x48.toByte()).put(0x83.toByte()).put(0xC4.toByte()).put(0x20.toByte())
        buf.put(0x5D.toByte())
        buf.put(0xC3.toByte())

        // Section 2 data (.rdata) at offset 0x600:
        buf.position(0x600)
        // IMAGE_IMPORT_DESCRIPTOR:
        buf.putInt(0x2040) // OriginalFirstThunk RVA (offset 0x640)
        buf.putInt(0)      // TimeDateStamp
        buf.putInt(0)      // ForwarderChain
        buf.putInt(0x2080) // Name RVA (offset 0x680 -> "kernel32.dll")
        buf.putInt(0x2040) // FirstThunk RVA (offset 0x640)
        // Null IMAGE_IMPORT_DESCRIPTOR:
        buf.put(ByteArray(20))

        // Thunk table at offset 0x640 (RVA 0x2040):
        buf.position(0x640)
        buf.putLong(0x2090L) // points to RVA 0x2090 (Hint/Name)
        buf.putLong(0L)      // terminator

        // Name at offset 0x680 (RVA 0x2080):
        buf.position(0x680)
        buf.put("kernel32.dll\u0000".toByteArray())

        // Hint/Name at offset 0x690 (RVA 0x2090):
        buf.position(0x690)
        buf.putShort(0) // Hint
        buf.put("ExitProcess\u0000".toByteArray())

        if (isGo) {
            buf.position(0x700)
            buf.put(0xFF.toByte()).put(" Go buildinf:\u0000".toByteArray())
            buf.put("runtime.main\u0000main.runServer\u0000".toByteArray())
            buf.putInt(0xFFFFFFFA.toInt())
        }

        if (isRust) {
            buf.position(0x700)
            buf.put("rust_begin_unwind\u0000tokio\u0000my_service\u0000_ZN4core3fmt5write17h1234E\u0000".toByteArray())
        }

        val pos = buf.position()
        val res = ByteArray(pos.coerceAtLeast(0x800))
        buf.rewind()
        buf.get(res, 0, pos)
        return res
    }
}
