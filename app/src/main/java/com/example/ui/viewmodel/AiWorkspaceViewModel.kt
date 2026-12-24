package com.example.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.ai.ByteLabAiRepository
import com.example.core.ai.LiveVoiceController
import com.example.core.engine.PromptCompactor
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

/**
 * Coordinates ByteLab's AI Prompt Compaction and Live Voice / Text conversation features.
 * Uses Firebase AI Logic (gemini-4-hydrogen + gemini-3.5-flash-lite fallback) with zero API keys.
 */
class AiWorkspaceViewModel(application: Application) : AndroidViewModel(application) {

    data class ChatMessage(
        val id: String = UUID.randomUUID().toString().take(8),
        val fromUser: Boolean,
        val viaVoice: Boolean,
        val text: String,
        val isStreaming: Boolean = false,
        val timestampMs: Long = System.currentTimeMillis()
    )

    sealed interface CompactionUiState {
        data object Idle : CompactionUiState
        data class Streaming(val partialText: String) : CompactionUiState
        data class Ready(val result: PromptCompactor.CompactionResult) : CompactionUiState
        data class Error(val message: String) : CompactionUiState
    }

    private val aiRepository = ByteLabAiRepository()

    val voiceController = LiveVoiceController(application.applicationContext) { finalTranscript ->
        sendUserMessage(text = finalTranscript, viaVoice = true)
    }

    private val _promptInput = MutableStateFlow("")
    val promptInput: StateFlow<String> = _promptInput.asStateFlow()

    private val _compactionMode = MutableStateFlow(PromptCompactor.CompactionMode.BALANCED)
    val compactionMode: StateFlow<PromptCompactor.CompactionMode> = _compactionMode.asStateFlow()

    private val _compactionState = MutableStateFlow<CompactionUiState>(CompactionUiState.Idle)
    val compactionState: StateFlow<CompactionUiState> = _compactionState.asStateFlow()

    private val _messages = MutableStateFlow<List<ChatMessage>>(emptyList())
    val messages: StateFlow<List<ChatMessage>> = _messages.asStateFlow()

    private val _chatError = MutableStateFlow<String?>(null)
    val chatError: StateFlow<String?> = _chatError.asStateFlow()

    private val _isChatStreaming = MutableStateFlow(false)
    val isChatStreaming: StateFlow<Boolean> = _isChatStreaming.asStateFlow()

    private var compactionJob: Job? = null
    private var chatJob: Job? = null
    private var cancelledResponseIds = HashSet<String>()

    fun updatePromptInput(text: String) {
        _promptInput.value = text
    }

    fun selectCompactionMode(mode: PromptCompactor.CompactionMode) {
        _compactionMode.value = mode
    }

    fun runCompaction() {
        val raw = _promptInput.value.trim()
        if (raw.isEmpty()) {
            _compactionState.value = CompactionUiState.Error("Enter or paste a prompt, documentation, or context first.")
            return
        }
        compactionJob?.cancel()
        val mode = _compactionMode.value
        if (mode != PromptCompactor.CompactionMode.GEMINI_SEMANTIC) {
            val res = PromptCompactor.compact(raw, mode)
            _compactionState.value = CompactionUiState.Ready(res)
            return
        }

        _compactionState.value = CompactionUiState.Streaming("")
        compactionJob = viewModelScope.launch {
            try {
                val res = aiRepository.compactWithGemini(
                    sourcePrompt = raw,
                    onPartialOutput = { partial ->
                        _compactionState.value = CompactionUiState.Streaming(partial)
                    }
                )
                _compactionState.value = CompactionUiState.Ready(res)
            } catch (ce: kotlinx.coroutines.CancellationException) {
                throw ce
            } catch (err: Exception) {
                val msg = err.message?.takeIf { it.isNotBlank() } ?: err::class.simpleName ?: "Gemini compaction failed."
                _compactionState.value = CompactionUiState.Error(
                    "Gemini AI Logic failed: $msg. You can switch to Balanced or Strict Technical for local compaction."
                )
            }
        }
    }

    fun cancelCompaction() {
        compactionJob?.cancel()
        _compactionState.value = CompactionUiState.Idle
    }

    fun sendUserMessage(text: String, viaVoice: Boolean) {
        val clean = text.trim()
        if (clean.isEmpty()) return

        // Interrupt any active response or TTS playback immediately when the user speaks/sends new input
        cancelActiveChatTurn(interruptVoice = true)
        _chatError.value = null

        val userMsg = ChatMessage(fromUser = true, viaVoice = viaVoice, text = clean)
        val assistantMsgId = UUID.randomUUID().toString().take(8)
        val historyForModel = _messages.value
            .filter { !it.isStreaming && it.text.isNotBlank() }
            .map { ByteLabAiRepository.ConversationItem(fromUser = it.fromUser, body = it.text) }

        _messages.update {
            it + userMsg + ChatMessage(
                id = assistantMsgId,
                fromUser = false,
                viaVoice = false,
                text = "",
                isStreaming = true
            )
        }
        _isChatStreaming.value = true
        voiceController.setRespondingState()

        chatJob = viewModelScope.launch {
            var latestText = ""
            try {
                aiRepository.streamChatReply(historyForModel, clean).collect { cumulative ->
                    latestText = cumulative
                    _messages.update { list ->
                        list.map { m ->
                            if (m.id == assistantMsgId) m.copy(text = cumulative, isStreaming = true) else m
                        }
                    }
                }
                _messages.update { list ->
                    list.map { m ->
                        if (m.id == assistantMsgId) m.copy(text = latestText, isStreaming = false) else m
                    }
                }
                _isChatStreaming.value = false
                if (!cancelledResponseIds.contains(assistantMsgId) &&
                    latestText.isNotBlank() &&
                    voiceController.uiState.value.isVoiceModeActive
                ) {
                    voiceController.speakResponseOnce(assistantMsgId, latestText)
                }
            } catch (ce: kotlinx.coroutines.CancellationException) {
                cancelledResponseIds.add(assistantMsgId)
                _messages.update { list ->
                    list.filterNot { it.id == assistantMsgId && it.text.isBlank() }
                        .map { if (it.id == assistantMsgId) it.copy(isStreaming = false) else it }
                }
                _isChatStreaming.value = false
                throw ce
            } catch (err: Exception) {
                val msg = err.message?.takeIf { it.isNotBlank() } ?: err::class.simpleName ?: "Request failed."
                _chatError.value = "Gemini error: $msg"
                _messages.update { list ->
                    list.filterNot { it.id == assistantMsgId && it.text.isBlank() }
                        .map { if (it.id == assistantMsgId) it.copy(isStreaming = false) else it }
                }
                _isChatStreaming.value = false
                if (voiceController.uiState.value.isVoiceModeActive) {
                    voiceController.interruptAndListen()
                }
            }
        }
    }

    fun cancelActiveChatTurn(interruptVoice: Boolean = true) {
        val activeStreaming = _messages.value.firstOrNull { it.isStreaming }
        if (activeStreaming != null) {
            cancelledResponseIds.add(activeStreaming.id)
        }
        chatJob?.cancel()
        chatJob = null
        _isChatStreaming.value = false
        if (interruptVoice) {
            voiceController.interruptAndListen()
        }
    }

    fun clearConversation() {
        cancelActiveChatTurn(interruptVoice = true)
        _messages.value = emptyList()
        _chatError.value = null
    }

    fun clearChatError() {
        _chatError.value = null
    }

    override fun onCleared() {
        super.onCleared()
        compactionJob?.cancel()
        chatJob?.cancel()
        voiceController.release()
    }
}
