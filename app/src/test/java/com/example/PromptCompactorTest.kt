package com.example

import com.example.core.engine.PromptCompactor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PromptCompactorTest {

    @Test
    fun `compaction reduces filler and duplicates while preserving technical invariants and code blocks`() {
        val verbosePrompt = """
            Hello assistant, basically I would like you to carefully refactor `src/core/PaymentService.kt` in order to prevent duplicate charges.
            Basically, I would like you to carefully refactor `src/core/PaymentService.kt` in order to prevent duplicate charges.
            Please note that you are not allowed to exceed 250ms per transaction.
            In order to clarify, the function validateToken(userId, nonce) must stay backward compatible.
            Always check https://api.example.com/v2/verify before committing.

            ```kotlin
            fun keepExactCode(): Int {
                return 42
            }
            ```
        """.trimIndent()

        val result = PromptCompactor.compact(verbosePrompt, PromptCompactor.CompactionMode.BALANCED)

        assertTrue("Expected compacted tokens (${result.compactedTokens}) < original (${result.originalTokens})", result.compactedTokens < result.originalTokens)
        assertTrue(result.tokensSaved > 0)
        assertTrue(result.reductionPercent > 0f)
        assertTrue(result.removedDuplicateLines >= 1)
        assertTrue(result.compactedText.contains("src/core/PaymentService.kt"))
        assertTrue(result.compactedText.contains("validateToken(userId, nonce)"))
        assertTrue(result.compactedText.contains("250ms"))
        assertTrue(result.compactedText.contains("https://api.example.com/v2/verify"))
        assertTrue(result.compactedText.contains("fun keepExactCode(): Int"))
        assertEquals(result.totalInvariantCount, result.preservedCount)
    }

    @Test
    fun `external compaction evaluator measures token reduction accurately`() {
        val orig = "Please note that `app/build.gradle.kts` MUST keep minSdk 26 at all times. Please note that `app/build.gradle.kts` MUST keep minSdk 26 at all times."
        val compacted = "MUST: `app/build.gradle.kts` keep minSdk 26."
        val evaluated = PromptCompactor.evaluateExternalCompaction(orig, compacted, "Gemini")

        assertTrue(evaluated.tokensSaved > 0)
        assertTrue(evaluated.compactedText.contains("app/build.gradle.kts"))
        assertTrue(evaluated.invariants.any { it.token.contains("app/build.gradle.kts") && it.preserved })
    }
}
