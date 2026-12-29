package com.example

import com.example.core.engine.BackendType
import com.example.core.engine.DotNetPeParser
import com.example.core.engine.NodeKind
import com.example.core.engine.ReconstructedNode
import com.example.core.engine.SourceProvenance
import com.example.core.engine.StreamingArchiveReader
import com.example.core.engine.backends.DotNetBackend
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DotNetLargePeTest {

    private lateinit var tempDir: File

    @Before
    fun setup() {
        tempDir = File(System.getProperty("java.io.tmpdir"), "bytelab_dotnet_large_${System.nanoTime()}").apply {
            mkdirs()
        }
        DotNetBackend.clearAssemblyCache()
    }

    @After
    fun teardown() {
        DotNetBackend.clearAssemblyCache()
        tempDir.deleteRecursively()
    }

    @Test
    fun `dotnet parser and backend decompile classes from gt 9_5mb pe32plus dll past 8mb boundary`() = runTest {
        val dllBytes = buildLargeManagedPe32PlusDll()
        assertTrue("Expected test PE larger than 8 MB", dllBytes.size > 9_000_000)

        val dllFile = File(tempDir, "QuorumAPI.dll").apply { writeBytes(dllBytes) }
        val parser = DotNetPeParser()

        val parsed = parser.parseBoundedFile(dllFile)
        assertTrue(parsed.isValidPe)
        assertTrue(parsed.isPe32Plus)
        assertTrue(parsed.isDll)
        assertTrue(parsed.isManagedDotNet)
        assertTrue(parsed.hasCliDirectory)
        assertEquals("QuorumAPI", parsed.assemblyName)
        assertTrue(parsed.types.any { it.fullName == "QuorumAPI.APIstruct" })
        assertTrue(parsed.types.any { it.fullName == "QuorumAPI.ClientInfo" })

        val archiveReader = StreamingArchiveReader()
        val csharpBackend = DotNetBackend(archiveReader, type = BackendType.DOTNET)
        val fsBackend = DotNetBackend(archiveReader, type = BackendType.FSHARP)
        val vbBackend = DotNetBackend(archiveReader, type = BackendType.VISUAL_BASIC)

        val apiNode = ReconstructedNode(
            projectId = "quorum_test",
            virtualPath = "App Source (C#)/QuorumAPI/APIstruct.cs",
            rawArchivePath = "QuorumAPI.dll",
            displayName = "APIstruct.cs",
            parentPath = "App Source (C#)/QuorumAPI",
            kind = NodeKind.DOTNET_CLASS,
            provenance = SourceProvenance.DECOMPILED_REPRESENTATION,
            recommendedBackend = BackendType.DOTNET,
            sizeBytes = dllBytes.size.toLong(),
            confidence = 0.88f,
            isFrameworkGenerated = false,
            summary = "QuorumAPI.APIstruct • 1m 1f"
        )
        val clientNode = apiNode.copy(
            virtualPath = "App Source (C#)/QuorumAPI/ClientInfo.cs",
            displayName = "ClientInfo.cs",
            summary = "QuorumAPI.ClientInfo • 1m 0f"
        )

        val apiOut = csharpBackend.reconstruct(dllFile, tempDir, apiNode, null)
        assertFalse(apiOut.isFallbackStub)
        assertEquals(SourceProvenance.DECOMPILED_REPRESENTATION, apiOut.provenance)
        assertFalse(apiOut.content.contains("Unmanaged DLL"))
        assertFalse(apiOut.content.contains("(unknown type:"))
        assertTrue(apiOut.content, apiOut.content.contains("namespace QuorumAPI"))
        assertTrue(apiOut.content, apiOut.content.contains("public class APIstruct"))
        assertTrue(apiOut.content, apiOut.content.contains("\"QuorumReady\""))

        val clientOut = csharpBackend.reconstruct(dllFile, tempDir, clientNode, null)
        assertFalse(clientOut.isFallbackStub)
        assertTrue(clientOut.content, clientOut.content.contains("public class ClientInfo"))
        assertTrue(clientOut.content, clientOut.content.contains("\"QuorumClient\""))

        // Also test F# and VB dialects hitting the shared cache
        val fsOut = fsBackend.reconstruct(dllFile, tempDir, apiNode, null)
        assertFalse(fsOut.isFallbackStub)
        assertTrue(fsOut.content, fsOut.content.contains("type APIstruct()"))

        val vbOut = vbBackend.reconstruct(dllFile, tempDir, clientNode, null)
        assertFalse(vbOut.isFallbackStub)
        assertTrue(vbOut.content, vbOut.content.contains("Public Class ClientInfo"))

        // Also verify when QuorumAPI.dll sits inside a ZIP archive
        val zipFile = File(tempDir, "bundle.zip")
        ZipOutputStream(zipFile.outputStream().buffered()).use { zos ->
            zos.putNextEntry(ZipEntry("bin/QuorumAPI.dll"))
            zos.write(dllBytes)
            zos.closeEntry()
        }
        val zippedNode = apiNode.copy(rawArchivePath = "bin/QuorumAPI.dll")
        val zippedOut = csharpBackend.reconstruct(zipFile, tempDir, zippedNode, null)
        assertFalse(zippedOut.isFallbackStub)
        assertTrue(zippedOut.content, zippedOut.content.contains("public class APIstruct"))
        assertTrue(zippedOut.content, zippedOut.content.contains("\"QuorumReady\""))
    }

    @Test
    fun `truncated clr pe slice reports clr metadata incomplete instead of unmanaged dll`() {
        val fullDll = buildLargeManagedPe32PlusDll()
        val truncatedSlice = fullDll.copyOf(4096)

        val parser = DotNetPeParser()
        val parsed = parser.parseBytes(truncatedSlice)

        assertTrue(parsed.isValidPe)
        assertFalse(parsed.isManagedDotNet)
        assertTrue(parsed.hasCliDirectory)
        assertTrue(parsed.diagnostics.any { it.contains("CLR DataDirectory[14]") })

        val overview = parser.renderPeOverview(truncatedSlice, parsed, "QuorumAPI.dll")
        assertTrue(overview, overview.contains("CLR Metadata Incomplete"))
        assertFalse(overview, overview.contains("Unmanaged DLL"))
        assertFalse(overview, overview.contains("No .NET CLR (BSJB) metadata header present"))
    }

    /**
     * Synthesizes a PE32+ (AMD64) DLL matching the exact 8MB+ layout reported by the user:
     * `.text` RawOff=0x200, RawSize=9_749_504, VA=0x2000, with CLR + BSJB metadata placed past 9.4 MB.
     */
    private fun buildLargeManagedPe32PlusDll(): ByteArray {
        val textRawOff = 0x200
        val textRawSize = 9_749_504
        val textVa = 0x2000
        val totalSize = textRawOff + textRawSize + 0x400
        val raw = ByteArray(totalSize)
        val buf = ByteBuffer.wrap(raw).order(ByteOrder.LITTLE_ENDIAN)

        // DOS MZ + PE offset
        raw[0] = 'M'.code.toByte()
        raw[1] = 'Z'.code.toByte()
        buf.putInt(0x3C, 0x80)

        // PE32+ (0x20B) AMD64 (0x8664) DLL (0x2000)
        val pe = 0x80
        raw[pe] = 'P'.code.toByte()
        raw[pe + 1] = 'E'.code.toByte()
        buf.putShort(pe + 4, 0x8664.toShort())
        buf.putShort(pe + 6, 1)
        buf.putShort(pe + 20, 0x00F0)
        buf.putShort(pe + 22, 0x2022)

        val opt = pe + 24
        buf.putShort(opt, 0x020B) // PE32+
        buf.putShort(opt + 68, 3) // Windows Console
        buf.putInt(opt + 108, 16) // NumberOfRvaAndSizes

        // Place CLI Header past 9.4 MB inside .text
        val cliFileOff = 9_450_000
        val cliRva = textVa + (cliFileOff - textRawOff)
        val bsjbFileOff = 9_452_000
        val bsjbRva = textVa + (bsjbFileOff - textRawOff)
        val method1FileOff = 9_450_200
        val method1Rva = textVa + (method1FileOff - textRawOff)
        val method2FileOff = 9_450_240
        val method2Rva = textVa + (method2FileOff - textRawOff)

        // CLI DataDirectory[14] at opt + 112 + 14 * 8
        buf.putInt(opt + 112 + 14 * 8, cliRva)
        buf.putInt(opt + 112 + 14 * 8 + 4, 0x48)

        // Section[0] .text
        val sec = opt + 0x00F0
        ".text".toByteArray(Charsets.US_ASCII).copyInto(raw, sec)
        buf.putInt(sec + 8, textRawSize)
        buf.putInt(sec + 12, textVa)
        buf.putInt(sec + 16, textRawSize)
        buf.putInt(sec + 20, textRawOff)

        // CLI Header
        buf.putInt(cliFileOff, 0x48)
        buf.putInt(cliFileOff + 8, bsjbRva)
        buf.putInt(cliFileOff + 12, 0x1000)

        // Fill .text body prior to CLI header with realistic varied IL padding bytes (avoiding BSJB magic)
        var rng = 0x13572468
        for (idx in textRawOff until cliFileOff) {
            rng = rng * 1664525 + 1013904223
            raw[idx] = ((rng ushr 24) and 0x7F).toByte()
        }

        // Two Tiny CIL methods returning user strings #1 and #2
        // Method 1: ldstr 0x70000001; ret
        val il1 = byteArrayOf(0x72, 0x01, 0x00, 0x00, 0x70, 0x2A)
        raw[method1FileOff] = ((il1.size shl 2) or 0x02).toByte()
        il1.copyInto(raw, method1FileOff + 1)

        // Compute offset of 2nd #US string after writing #US
        val usOut = ByteArrayOutputStream().apply { write(0) }
        val s1 = "QuorumReady".toByteArray(Charsets.UTF_16LE)
        val tok1 = 0x70000000 or usOut.size()
        usOut.write(s1.size + 1)
        usOut.write(s1)
        usOut.write(0)
        val s2 = "QuorumClient".toByteArray(Charsets.UTF_16LE)
        val tok2 = 0x70000000 or usOut.size()
        usOut.write(s2.size + 1)
        usOut.write(s2)
        usOut.write(0)
        assertEquals(0x70000001, tok1)

        val il2 = byteArrayOf(
            0x72,
            (tok2 and 0xFF).toByte(),
            ((tok2 ushr 8) and 0xFF).toByte(),
            ((tok2 ushr 16) and 0xFF).toByte(),
            0x70,
            0x2A
        )
        raw[method2FileOff] = ((il2.size shl 2) or 0x02).toByte()
        il2.copyInto(raw, method2FileOff + 1)

        // #Strings
        val stringsOut = ByteArrayOutputStream().apply { write(0) }
        fun addStr(s: String): Int {
            val idx = stringsOut.size()
            stringsOut.write(s.toByteArray(Charsets.UTF_8))
            stringsOut.write(0)
            return idx
        }
        val idxModule = addStr("<Module>")
        val idxApiStruct = addStr("APIstruct")
        val idxClientInfo = addStr("ClientInfo")
        val idxNs = addStr("QuorumAPI")
        val idxObj = addStr("Object")
        val idxSys = addStr("System")
        val idxField = addStr("Port")
        val idxMethod1 = addStr("GetStatus")
        val idxMethod2 = addStr("GetClientName")
        val idxAsm = addStr("QuorumAPI")
        val idxMsCorLib = addStr("mscorlib")

        // #Blob
        val blobOut = ByteArrayOutputStream().apply { write(0) }
        val sigFieldInt = blobOut.size()
        blobOut.write(byteArrayOf(2, 0x06, 0x08))
        val sigMethodString = blobOut.size()
        blobOut.write(byteArrayOf(3, 0x20, 0x00, 0x0E))

        // #~ tables: TypeRef(1), TypeDef(2), Field(4), MethodDef(6), Assembly(32), AssemblyRef(35)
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
        writeU32(1) // TypeRef
        writeU32(3) // TypeDef (<Module>, APIstruct, ClientInfo)
        writeU32(1) // Field (Port)
        writeU32(2) // MethodDef (GetStatus, GetClientName)
        writeU32(1) // Assembly
        writeU32(1) // AssemblyRef

        // TypeRef[1]: System.Object
        writeU16(7); writeU16(idxObj); writeU16(idxSys)
        // TypeDef[1] <Module>
        writeU32(0); writeU16(idxModule); writeU16(0); writeU16(0); writeU16(1); writeU16(1)
        // TypeDef[2] APIstruct: field 1..1, method 1..1
        writeU32(0x00100001); writeU16(idxApiStruct); writeU16(idxNs); writeU16(5); writeU16(1); writeU16(1)
        // TypeDef[3] ClientInfo: field 2..1 (none), method 2..2
        writeU32(0x00100001); writeU16(idxClientInfo); writeU16(idxNs); writeU16(5); writeU16(2); writeU16(2)
        // Field[1]: private int Port
        writeU16(0x0001); writeU16(idxField); writeU16(sigFieldInt)
        // MethodDef[1]: GetStatus
        writeU32(method1Rva); writeU16(0); writeU16(0x0086); writeU16(idxMethod1); writeU16(sigMethodString); writeU16(1)
        // MethodDef[2]: GetClientName
        writeU32(method2Rva); writeU16(0); writeU16(0x0086); writeU16(idxMethod2); writeU16(sigMethodString); writeU16(1)
        // Assembly[1]: QuorumAPI v1.0.0.0
        writeU32(0x8004); writeU16(1); writeU16(0); writeU16(0); writeU16(0); writeU32(0); writeU16(0); writeU16(idxAsm); writeU16(0)
        // AssemblyRef[1]: mscorlib
        writeU16(4); writeU16(0); writeU16(0); writeU16(0); writeU32(0); writeU16(0); writeU16(idxMsCorLib); writeU16(0); writeU16(0)

        fun pad4(b: ByteArray): ByteArray = if (b.size % 4 == 0) b else b + ByteArray(4 - (b.size % 4))
        val tablesBytes = pad4(tStream.toByteArray())
        val strBytes = pad4(stringsOut.toByteArray())
        val usBytes = pad4(usOut.toByteArray())
        val blobBytes = pad4(blobOut.toByteArray())

        // Write BSJB header at bsjbFileOff
        "BSJB".toByteArray(Charsets.US_ASCII).copyInto(raw, bsjbFileOff)
        buf.putShort(bsjbFileOff + 4, 1); buf.putShort(bsjbFileOff + 6, 1)
        val clrVer = "v4.0.30319\u0000\u0000".toByteArray(Charsets.US_ASCII)
        buf.putInt(bsjbFileOff + 12, clrVer.size)
        clrVer.copyInto(raw, bsjbFileOff + 16)

        var hdrCursor = bsjbFileOff + 16 + clrVer.size
        buf.putShort(hdrCursor + 2, 4)
        hdrCursor += 4

        val streamPayloads = listOf(
            "#~" to tablesBytes,
            "#Strings" to strBytes,
            "#US" to usBytes,
            "#Blob" to blobBytes
        )
        var dataCursor = bsjbFileOff + 0x100
        for ((sName, payload) in streamPayloads) {
            buf.putInt(hdrCursor, dataCursor - bsjbFileOff)
            buf.putInt(hdrCursor + 4, payload.size)
            hdrCursor += 8
            val nameBytes = (sName + "\u0000").toByteArray(Charsets.US_ASCII)
            nameBytes.copyInto(raw, hdrCursor)
            hdrCursor += nameBytes.size
            while ((hdrCursor - bsjbFileOff) % 4 != 0) hdrCursor++
            payload.copyInto(raw, dataCursor)
            dataCursor += payload.size
        }

        return raw
    }
}
