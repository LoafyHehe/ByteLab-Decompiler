package com.example

import com.example.core.engine.LuauBytecodeParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class LuauBytecodeTest {

    private fun buildMinimalLuauV5Chunk(): ByteArray {
        val out = ByteArrayOutputStream()
        fun writeU8(v: Int) = out.write(v and 0xFF)
        fun writeI32LE(v: Int) {
            out.write(ByteBuffer.allocate(4).order(ByteOrder.LITTLE_ENDIAN).putInt(v).array())
        }
        fun writeF64LE(v: Double) {
            out.write(ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putDouble(v).array())
        }
        fun writeStr(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            writeU8(b.size)
            out.write(b)
        }

        // Header: version 5, typesVersion 2
        writeU8(5)
        writeU8(2)

        // String table (2 strings)
        writeU8(2)
        writeStr("print")
        writeStr("hello_luau")

        // Proto count = 1
        writeU8(1)
        writeU8(4) // maxStackSize
        writeU8(1) // numParams
        writeU8(0) // numUpvalues
        writeU8(0) // isVararg
        writeU8(0) // flags (v4+)
        writeU8(0) // typeInfoSize (v4+)

        // Instructions:
        // 0: GETGLOBAL A=0, AUX=0 ("print")
        // 2: LOADK A=1, D=1 ("hello_luau")
        // 3: CALL A=0, B=2 (1 arg), C=1 (0 ret)
        // 4: RETURN A=0, B=1 (0 ret)
        writeU8(5)
        writeI32LE(7 or (0 shl 8))
        writeI32LE(0) // aux -> const 0 ("print")
        writeI32LE(5 or (1 shl 8) or (1 shl 16))
        writeI32LE(21 or (0 shl 8) or (2 shl 16) or (1 shl 24))
        writeI32LE(22 or (0 shl 8) or (1 shl 16))

        // Constants (2 string constants referencing string table 1-based)
        writeU8(2)
        writeU8(3); writeU8(1) // "print"
        writeU8(3); writeU8(2) // "hello_luau"

        // Child protos = 0, lineDefined = 1, debugNameIdx = 0, no lineinfo, no debuginfo
        writeU8(0)
        writeU8(1)
        writeU8(0)
        writeU8(0)
        writeU8(0)

        // Main proto id = 0
        writeU8(0)
        return out.toByteArray()
    }

    @Test
    fun parsesAndDecompilesMinimalLuauV5Bytecode() {
        val bytes = buildMinimalLuauV5Chunk()
        assertTrue(LuauBytecodeParser.isLuauBytecode(bytes))

        val parsed = LuauBytecodeParser.parseLuauBytecode(bytes)
        assertTrue(parsed.isValidLuauBytecode)
        assertEquals(5, parsed.version)
        assertEquals(2, parsed.typesVersion)
        assertEquals(listOf("print", "hello_luau"), parsed.stringTable)
        assertEquals(1, parsed.protos.size)
        assertEquals(0, parsed.mainProtoId)

        val proto = parsed.protos.first()
        assertEquals(1, proto.numParams)
        assertEquals(4, proto.instructions.size)
        assertEquals("GETGLOBAL", proto.instructions[0].mnemonic)
        assertEquals("LOADK", proto.instructions[1].mnemonic)
        assertEquals("CALL", proto.instructions[2].mnemonic)
        assertEquals("RETURN", proto.instructions[3].mnemonic)

        val out = LuauBytecodeParser.decompileLuau(parsed)
        assertTrue(out.contains("ByteLab Static Luau Decompiler"))
        assertTrue(out.contains("hello_luau"))
        assertTrue(out.contains("GETGLOBAL"))
    }

    @Test
    fun rejectsPlainTextAndStandardLuaHeader() {
        assertFalse(LuauBytecodeParser.isLuauBytecode("local x = 1\nprint(x)".toByteArray()))
        assertFalse(LuauBytecodeParser.isLuauBytecode(byteArrayOf(0x1B, 0x4C, 0x75, 0x61, 0x54, 0x00)))
        assertFalse(LuauBytecodeParser.isLuauBytecode(byteArrayOf(0x01, 0x02, 0x03, 0x04)))
    }
}
