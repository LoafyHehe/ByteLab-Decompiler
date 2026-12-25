package com.example.core.ai

import android.util.Log
import com.example.core.engine.PromptCompactor
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout

/**
 * Gemini streaming client backed by Firebase AI Logic and App Check attestation.
 * Primary model: gemini-4-hydrogen (LOW thinking).
 * Fallback model: gemini-3.5-flash-lite (MINIMAL thinking) for transient failures only.
 */
class ByteLabAiRepository {

    data class ConversationItem(
        val fromUser: Boolean,
        val body: String
    )

    private fun buildModel(
        id: String,
        thinking: ThinkingLevel,
        instructions: String,
        outputCap: Int
    ): GenerativeModel = Firebase.ai.generativeModel(
        modelName = id,
        generationConfig = generationConfig {
            thinkingConfig = thinkingConfig {
                thinkingLevel = thinking
            }
            maxOutputTokens = outputCap
        },
        systemInstruction = content { text(instructions) }
    )

    private val voiceSystemText =
        "You assist developers using ByteLab for binary inspection, decompilation, and architecture review. " +
            "Give clear, direct answers suited for both on-screen reading and spoken audio playback. " +
            "State technical limitations honestly without inventing capabilities."

    private val compactSystemText =
        "Rewrite the supplied prompt into a shorter, structured version optimized for AI context windows. " +
            "Retain every requirement, priority, dependency, constraint, path, identifier, URL, numeric bound, and code block. " +
            "Keep fenced code blocks intact. Return only the rewritten prompt."

    private val explainSystemText =
        "You are a senior reverse engineer inside ByteLab. Explain decompiled Java, Kotlin, Smali, C/C++, C#, WASM, or manifest code clearly. " +
            "Identify: (1) core purpose, (2) likely real names for obfuscated identifiers (a/b/c, o0O), (3) key APIs, network endpoints, file/crypto/IPC operations, and (4) security or behavioral notes. " +
            "Be concise, accurate, and grounded strictly in the provided snippet."

    private val chatPrimary by lazy {
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, voiceSystemText, 1024)
    }

    private val chatFallback by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, voiceSystemText, 1024)
    }

    private val compactPrimary by lazy {
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, compactSystemText, 4096)
    }

    private val compactFallback by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, compactSystemText, 4096)
    }

    private val explainPrimary by lazy {
        buildModel(PRIMARY_MODEL, ThinkingLevel.LOW, explainSystemText, 2048)
    }

    private val explainFallback by lazy {
        buildModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL, explainSystemText, 2048)
    }

    fun streamChatReply(
        history: List<ConversationItem>,
        prompt: String
    ): Flow<String> = flow {
        val turnPayload = ArrayList<Content>()
        history.takeLast(12).forEach { item ->
            turnPayload.add(
                content(role = if (item.fromUser) "user" else "model") {
                    text(item.body)
                }
            )
        }
        turnPayload.add(content(role = "user") { text(prompt) })

        val buffer = StringBuilder()
        var started = false

        try {
            withTimeout(PRIMARY_WAIT_MS) {
                chatPrimary.generateContentStream(turnPayload).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        started = true
                        buffer.append(delta)
                        emit(buffer.toString())
                    }
                }
            }
            return@flow
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            if (started) throw timeout
            Log.w(LOG_TAG, "Primary chat timed out; switching to fallback", timeout)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            if (started || !canRetryOnFallback(err)) {
                Log.e(LOG_TAG, "Chat request failed", err)
                throw err
            }
            Log.w(LOG_TAG, "Primary chat hit transient failure; switching to fallback", err)
        }

        buffer.clear()
        withTimeout(FALLBACK_WAIT_MS) {
            chatFallback.generateContentStream(turnPayload).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    emit(buffer.toString())
                }
            }
        }
    }

    suspend fun compactWithGemini(
        sourcePrompt: String,
        onPartialOutput: (String) -> Unit = {}
    ): PromptCompactor.CompactionResult {
        val protectedTokens = PromptCompactor.extractInvariants(sourcePrompt)
        val requestBody = buildString {
            appendLine("Shorten this prompt while keeping all requirements, order of priority, dependencies, and code blocks.")
            if (protectedTokens.isNotEmpty()) {
                appendLine("Tokens that must remain verbatim:")
                protectedTokens.take(30).forEach { (tok, kind) ->
                    appendLine("- ($kind) $tok")
                }
            }
            appendLine()
            appendLine(sourcePrompt)
        }

        val outputText = executeWithFailover(compactPrimary, compactFallback) { model ->
            val sb = StringBuilder()
            model.generateContentStream(requestBody).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                    onPartialOutput(sb.toString())
                }
            }
            sb.toString().trim()
        }

        return PromptCompactor.evaluateExternalCompaction(
            original = sourcePrompt,
            compacted = outputText.ifBlank { sourcePrompt },
            modeLabel = "Gemini Semantic (Firebase AI Logic)",
            actions = listOf(
                "Compacted with $PRIMARY_MODEL (fallback: $FALLBACK_MODEL)",
                "Checked ${protectedTokens.size} preserved technical token(s)"
            )
        )
    }

    suspend fun explainAndDeobfuscateCode(
        fileName: String,
        backendName: String,
        codeExcerpt: String,
        onPartialOutput: (String) -> Unit = {}
    ): String {
        val boundedCode = codeExcerpt.take(12_000)
        val prompt = buildString {
            appendLine("Analyze this decompiled artifact from ByteLab:")
            appendLine("File: $fileName | Backend: $backendName")
            appendLine("Provide:")
            appendLine("1. High-level summary of behavior")
            appendLine("2. Suggested meaningful names for any obfuscated classes/methods/fields found")
            appendLine("3. Notable API calls, network/file/crypto sinks, or risk signals")
            appendLine()
            appendLine("```")
            appendLine(boundedCode)
            appendLine("```")
        }
        return executeWithFailover(explainPrimary, explainFallback) { model ->
            val sb = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    sb.append(delta)
                    onPartialOutput(sb.toString())
                }
            }
            sb.toString().trim()
        }
    }

    private fun canRetryOnFallback(err: Exception): Boolean {
        if (err is RequestTimeoutException || err is QuotaExceededException) return true
        if (err is ServerException) {
            val detail = err.message.orEmpty().lowercase()
            if ("app check" in detail || HARD_ERROR_STATUS.containsMatchIn(detail)) {
                return false
            }
            return RETRY_STATUS.containsMatchIn(detail) ||
                RETRY_KEYWORDS.any { it in detail }
        }
        return false
    }

    private suspend fun <T> executeWithFailover(
        first: GenerativeModel,
        second: GenerativeModel,
        op: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_WAIT_MS) { op(first) }
        } catch (timeout: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(LOG_TAG, "Primary compaction timed out; using fallback", timeout)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (err: Exception) {
            if (!canRetryOnFallback(err)) {
                Log.e(LOG_TAG, "Compaction failed with non-transient error", err)
                throw err
            }
            Log.w(LOG_TAG, "Primary compaction transient error; using fallback", err)
        }
        return withTimeout(FALLBACK_WAIT_MS) { op(second) }
    }

    companion object {
        private const val LOG_TAG = "ByteLabAiRepo"
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_WAIT_MS = 25_000L
        private const val FALLBACK_WAIT_MS = 35_000L
        private val RETRY_STATUS = Regex("\\b(?:429|503|504)\\b")
        private val HARD_ERROR_STATUS = Regex("\\b(?:400|401|403)\\b")
        private val RETRY_KEYWORDS = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded"
        )
    }
}
