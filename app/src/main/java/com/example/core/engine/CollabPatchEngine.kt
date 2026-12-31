package com.example.core.engine

import java.security.SecureRandom
import kotlin.math.max
import kotlin.math.min

/**
 * Data models and conflict-aware line patch engine for ByteLab's IP-private multiplayer code editor.
 *
 * Transport architecture:
 *   Instead of peer-to-peer WebRTC/TCP (which leaks collaborator IP addresses), clients publish
 *   versioned patches through a server relay (Firebase Firestore Spark free tier, behind Google Sign-In)
 *   so collaborators never see each other's IP addresses and no self-hosted server bill is required.
 */
data class CollabRoom(
    val roomCode: String,
    val projectName: String,
    val filePath: String,
    val baseRevision: Long,
    val content: String,
    val collaborators: List<CollabMember> = emptyList()
)

data class CollabMember(
    val uid: String,
    val displayName: String,
    val cursorLine: Int = 1,
    val cursorColumn: Int = 1
)

data class LineEditPatch(
    val patchId: String,
    val authorUid: String,
    val baseRevision: Long,
    val startLine: Int,
    val deleteLineCount: Int,
    val insertedLines: List<String>,
    val timestampMs: Long
)

data class PatchApplyResult(
    val mergedContent: String,
    val newRevision: Long,
    val hadOverlapConflict: Boolean,
    val conflictNote: String? = null
)

object CollabPatchEngine {

    private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

    /**
     * Generates a short shareable room code like `BL-8K4P-Q9TZ`.
     */
    fun generateRoomCode(random: SecureRandom = SecureRandom()): String {
        fun group(len: Int) = buildString(len) {
            repeat(len) { append(CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)]) }
        }
        return "BL-${group(4)}-${group(4)}"
    }

    /**
     * Computes a compact minimal-range line patch between [oldText] and [newText].
     */
    fun computeLinePatch(
        oldText: String,
        newText: String,
        patchId: String,
        authorUid: String,
        baseRevision: Long,
        timestampMs: Long = System.currentTimeMillis()
    ): LineEditPatch? {
        if (oldText == newText) return null
        val oldLines = if (oldText.isEmpty()) emptyList() else oldText.split('\n')
        val newLines = if (newText.isEmpty()) emptyList() else newText.split('\n')

        var prefix = 0
        val minLen = min(oldLines.size, newLines.size)
        while (prefix < minLen && oldLines[prefix] == newLines[prefix]) {
            prefix++
        }

        var oldSuffix = oldLines.size
        var newSuffix = newLines.size
        while (oldSuffix > prefix && newSuffix > prefix && oldLines[oldSuffix - 1] == newLines[newSuffix - 1]) {
            oldSuffix--
            newSuffix--
        }

        return LineEditPatch(
            patchId = patchId,
            authorUid = authorUid,
            baseRevision = baseRevision,
            startLine = prefix,
            deleteLineCount = (oldSuffix - prefix).coerceAtLeast(0),
            insertedLines = newLines.subList(prefix, newSuffix),
            timestampMs = timestampMs
        )
    }

    /**
     * Applies [incoming] onto [currentContent]. If [priorApplied] contains patches accepted
     * after [incoming.baseRevision], line offsets are shifted (lightweight OT rebase) and
     * overlapping edits on the same line are flagged with conflict markers instead of silently overwriting.
     */
    fun applyPatchWithRebase(
        currentContent: String,
        currentRevision: Long,
        incoming: LineEditPatch,
        priorApplied: List<LineEditPatch> = emptyList()
    ): PatchApplyResult {
        var adjustedStart = incoming.startLine
        var overlap = false

        val missed = priorApplied.filter { it.baseRevision >= incoming.baseRevision }
        for (p in missed) {
            val pEnd = p.startLine + p.deleteLineCount
            val incEnd = adjustedStart + incoming.deleteLineCount
            val delta = p.insertedLines.size - p.deleteLineCount

            when {
                pEnd <= adjustedStart -> adjustedStart = max(0, adjustedStart + delta)
                incEnd <= p.startLine -> Unit // strictly before prior patch; no shift needed
                else -> overlap = true
            }
        }

        val lines = if (currentContent.isEmpty()) mutableListOf() else currentContent.split('\n').toMutableList()
        val safeStart = adjustedStart.coerceIn(0, lines.size)
        val safeEnd = (safeStart + incoming.deleteLineCount).coerceIn(safeStart, lines.size)

        if (overlap) {
            val existingSlice = lines.subList(safeStart, safeEnd).toList()
            val marker = buildList {
                add("<<<<<<< LOCAL")
                addAll(existingSlice)
                add("=======")
                addAll(incoming.insertedLines)
                add(">>>>>>> ${incoming.authorUid}")
            }
            lines.subList(safeStart, safeEnd).clear()
            lines.addAll(safeStart, marker)
            return PatchApplyResult(
                mergedContent = lines.joinToString("\n"),
                newRevision = currentRevision + 1L,
                hadOverlapConflict = true,
                conflictNote = "Overlapping edit near line ${safeStart + 1}; conflict markers inserted."
            )
        }

        lines.subList(safeStart, safeEnd).clear()
        lines.addAll(safeStart, incoming.insertedLines)
        return PatchApplyResult(
            mergedContent = lines.joinToString("\n"),
            newRevision = currentRevision + 1L,
            hadOverlapConflict = false
        )
    }
}
