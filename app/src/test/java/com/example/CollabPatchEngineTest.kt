package com.example

import com.example.core.engine.CollabPatchEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CollabPatchEngineTest {

    @Test
    fun generatesValidRoomCode() {
        val code = CollabPatchEngine.generateRoomCode()
        assertTrue(Regex("^BL-[A-Z2-9]{4}-[A-Z2-9]{4}$").matches(code))
    }

    @Test
    fun rebasesNonOverlappingConcurrentPatch() {
        val base = "line1\nline2\nline3\nline4"
        // User A inserts 2 lines at the top
        val afterA = "hdr1\nhdr2\nline1\nline2\nline3\nline4"
        val patchA = CollabPatchEngine.computeLinePatch(base, afterA, "pA", "userA", baseRevision = 1L)!!

        // User B concurrently edits line4 based on revision 1
        val afterB = "line1\nline2\nline3\nline4_edited"
        val patchB = CollabPatchEngine.computeLinePatch(base, afterB, "pB", "userB", baseRevision = 1L)!!

        val merged = CollabPatchEngine.applyPatchWithRebase(
            currentContent = afterA,
            currentRevision = 2L,
            incoming = patchB,
            priorApplied = listOf(patchA)
        )

        assertFalse(merged.hadOverlapConflict)
        assertEquals(3L, merged.newRevision)
        assertEquals("hdr1\nhdr2\nline1\nline2\nline3\nline4_edited", merged.mergedContent)
    }

    @Test
    fun flagsOverlappingEditWithConflictMarkers() {
        val base = "a\nb\nc"
        val afterA = "a\nb_from_A\nc"
        val patchA = CollabPatchEngine.computeLinePatch(base, afterA, "pA", "userA", baseRevision = 1L)!!

        val afterB = "a\nb_from_B\nc"
        val patchB = CollabPatchEngine.computeLinePatch(base, afterB, "pB", "userB", baseRevision = 1L)!!

        val merged = CollabPatchEngine.applyPatchWithRebase(
            currentContent = afterA,
            currentRevision = 2L,
            incoming = patchB,
            priorApplied = listOf(patchA)
        )

        assertTrue(merged.hadOverlapConflict)
        assertNotNull(merged.conflictNote)
        assertTrue(merged.mergedContent.contains("<<<<<<< LOCAL"))
        assertTrue(merged.mergedContent.contains("b_from_A"))
        assertTrue(merged.mergedContent.contains("b_from_B"))
        assertTrue(merged.mergedContent.contains(">>>>>>> userB"))
    }
}
