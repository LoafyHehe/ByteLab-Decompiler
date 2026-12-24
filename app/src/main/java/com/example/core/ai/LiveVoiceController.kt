package com.example.core.ai

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.audiofx.AcousticEchoCanceler
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.speech.tts.Voice
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Interactive speech recognition + TTS playback manager for Android live voice conversation.
 *
 * Supports:
 * - Continuous SpeechRecognizer turn-taking with live partial transcripts
 * - Streaming-friendly sentence/response TTS playback with utterance ID deduplication
 * - Immediate interruption / barge-in cancellation
 * - Voice selection, speech rate, and pitch controls
 * - Hardware AcousticEchoCanceler capability detection (reported honestly)
 * - Clean lifecycle teardown
 */
class LiveVoiceController(
    private val context: Context,
    private val onUserUtteranceFinal: (String) -> Unit
) {
    enum class VoiceState(val label: String) {
        DISCONNECTED("Disconnected"),
        LISTENING("Listening"),
        PROCESSING("Processing"),
        RESPONDING("Responding"),
        SPEAKING("Speaking"),
        INTERRUPTED("Interrupted"),
        ERROR("Error")
    }

    data class VoiceOption(
        val id: String,
        val displayName: String,
        val localeTag: String
    )

    data class UiState(
        val state: VoiceState = VoiceState.DISCONNECTED,
        val isVoiceModeActive: Boolean = false,
        val isMuted: Boolean = false,
        val speechAvailable: Boolean = false,
        val ttsReady: Boolean = false,
        val aecAvailable: Boolean = false,
        val liveTranscript: String = "",
        val rmsDb: Float = 0f,
        val availableVoices: List<VoiceOption> = emptyList(),
        val selectedVoiceId: String? = null,
        val speechRate: Float = 1.0f,
        val pitch: Float = 1.0f,
        val lastError: String? = null
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val _uiState = MutableStateFlow(
        UiState(
            speechAvailable = runCatching { SpeechRecognizer.isRecognitionAvailable(context) }.getOrDefault(false),
            aecAvailable = runCatching { AcousticEchoCanceler.isAvailable() }.getOrDefault(false)
        )
    )
    val uiState: StateFlow<UiState> = _uiState.asStateFlow()

    private var speechRecognizer: SpeechRecognizer? = null
    private var tts: TextToSpeech? = null
    private var voiceMap: Map<String, Voice> = emptyMap()
    private val spokenResponseIds = LinkedHashSet<String>()
    private var activeUtteranceId: String? = null
    private var destroyed = false
    private var restartScheduled = false

    private val restartRunnable = Runnable {
        restartScheduled = false
        val snap = _uiState.value
        if (!destroyed && snap.isVoiceModeActive && !snap.isMuted && snap.state != VoiceState.SPEAKING) {
            beginListeningInternal()
        }
    }

    init {
        initTts()
    }

    private fun initTts() {
        runCatching {
            tts = TextToSpeech(context.applicationContext) { status ->
                if (destroyed) return@TextToSpeech
                if (status == TextToSpeech.SUCCESS) {
                    val engine = tts ?: return@TextToSpeech
                    engine.language = Locale.getDefault()
                    engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                        override fun onStart(utteranceId: String?) {
                            mainHandler.post {
                                if (!destroyed && utteranceId == activeUtteranceId) {
                                    _uiState.update { it.copy(state = VoiceState.SPEAKING, lastError = null) }
                                }
                            }
                        }

                        override fun onDone(utteranceId: String?) {
                            mainHandler.post {
                                if (!destroyed && utteranceId == activeUtteranceId) {
                                    activeUtteranceId = null
                                    val snap = _uiState.value
                                    if (snap.isVoiceModeActive && !snap.isMuted) {
                                        _uiState.update { it.copy(state = VoiceState.LISTENING) }
                                        scheduleRestart(220L)
                                    } else {
                                        _uiState.update {
                                            it.copy(state = if (snap.isVoiceModeActive) VoiceState.PROCESSING else VoiceState.DISCONNECTED)
                                        }
                                    }
                                }
                            }
                        }

                        @Deprecated("Deprecated in Android API")
                        override fun onError(utteranceId: String?) {
                            handleTtsError(utteranceId, "Audio playback error occurred.")
                        }

                        override fun onError(utteranceId: String?, errorCode: Int) {
                            handleTtsError(utteranceId, "TTS playback error (code $errorCode).")
                        }
                    })

                    val voices = runCatching {
                        engine.voices
                            ?.filter { !it.isNetworkConnectionRequired || it.locale.language == Locale.getDefault().language }
                            ?.sortedWith(compareBy({ it.locale.displayName }, { it.name }))
                            ?.take(24)
                            .orEmpty()
                    }.getOrDefault(emptyList())

                    voiceMap = voices.associateBy { it.name }
                    val options = voices.map { v ->
                        VoiceOption(
                            id = v.name,
                            displayName = "${v.locale.displayLanguage} (${v.locale.country.ifBlank { "default" }}) • ${v.name.takeLast(14)}",
                            localeTag = v.locale.toLanguageTag()
                        )
                    }
                    _uiState.update {
                        it.copy(
                            ttsReady = true,
                            availableVoices = options,
                            selectedVoiceId = it.selectedVoiceId ?: options.firstOrNull()?.id
                        )
                    }
                } else {
                    _uiState.update {
                        it.copy(
                            ttsReady = false,
                            lastError = "Device text-to-speech engine failed to initialize (status $status)."
                        )
                    }
                }
            }
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    ttsReady = false,
                    lastError = "TTS unavailable: ${err.message ?: err::class.simpleName}"
                )
            }
        }
    }

    private fun handleTtsError(utteranceId: String?, msg: String) {
        mainHandler.post {
            if (!destroyed && utteranceId == activeUtteranceId) {
                activeUtteranceId = null
                _uiState.update { it.copy(state = VoiceState.ERROR, lastError = msg) }
                if (_uiState.value.isVoiceModeActive && !_uiState.value.isMuted) {
                    scheduleRestart(600L)
                }
            }
        }
    }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    fun startVoiceMode() {
        mainHandler.post {
            if (destroyed) return@post
            if (!hasMicPermission()) {
                _uiState.update {
                    it.copy(
                        isVoiceModeActive = false,
                        state = VoiceState.ERROR,
                        lastError = "Microphone permission is required for live voice mode."
                    )
                }
                return@post
            }
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                _uiState.update {
                    it.copy(
                        speechAvailable = false,
                        isVoiceModeActive = false,
                        state = VoiceState.ERROR,
                        lastError = "No speech recognition service is available on this device. You can still use typed chat."
                    )
                }
                return@post
            }
            _uiState.update {
                it.copy(
                    isVoiceModeActive = true,
                    isMuted = false,
                    speechAvailable = true,
                    lastError = null,
                    liveTranscript = ""
                )
            }
            beginListeningInternal()
        }
    }

    fun stopVoiceMode() {
        mainHandler.post {
            cancelScheduledRestart()
            stopRecognitionInternal()
            stopSpeakingInternal(markInterrupted = false)
            _uiState.update {
                it.copy(
                    isVoiceModeActive = false,
                    isMuted = false,
                    state = VoiceState.DISCONNECTED,
                    liveTranscript = "",
                    rmsDb = 0f
                )
            }
        }
    }

    fun toggleMute() {
        mainHandler.post {
            val nowMuted = !_uiState.value.isMuted
            _uiState.update { it.copy(isMuted = nowMuted) }
            if (nowMuted) {
                cancelScheduledRestart()
                stopRecognitionInternal()
                if (_uiState.value.state == VoiceState.LISTENING) {
                    _uiState.update { it.copy(state = VoiceState.DISCONNECTED, rmsDb = 0f) }
                }
            } else if (_uiState.value.isVoiceModeActive && _uiState.value.state != VoiceState.SPEAKING) {
                beginListeningInternal()
            }
        }
    }

    fun setProcessingState() {
        mainHandler.post {
            if (!destroyed) {
                _uiState.update { it.copy(state = VoiceState.PROCESSING) }
            }
        }
    }

    fun setRespondingState() {
        mainHandler.post {
            if (!destroyed) {
                _uiState.update { it.copy(state = VoiceState.RESPONDING) }
            }
        }
    }

    /**
     * Immediately halts AI speech playback and returns to listening if voice mode is active.
     * Supports both explicit interrupt taps and barge-in speech starts.
     */
    fun interruptAndListen() {
        mainHandler.post {
            if (destroyed) return@post
            stopSpeakingInternal(markInterrupted = true)
            if (_uiState.value.isVoiceModeActive && !_uiState.value.isMuted) {
                scheduleRestart(120L)
            }
        }
    }

    /**
     * Speaks a completed AI response once, preventing duplicate reads of the same response ID
     * or playback of responses already cancelled.
     */
    fun speakResponseOnce(responseId: String, rawText: String) {
        mainHandler.post {
            if (destroyed) return@post
            if (!_uiState.value.ttsReady) return@post
            if (spokenResponseIds.contains(responseId)) return@post
            val cleaned = sanitizeForSpeech(rawText)
            if (cleaned.isBlank()) return@post

            spokenResponseIds.add(responseId)
            if (spokenResponseIds.size > 64) {
                val first = spokenResponseIds.firstOrNull()
                if (first != null) spokenResponseIds.remove(first)
            }

            cancelScheduledRestart()
            // Avoid acoustic self-echo when hardware AEC is unavailable by pausing mic while speaking
            if (!_uiState.value.aecAvailable) {
                stopRecognitionInternal()
            }

            val engine = tts ?: return@post
            val snap = _uiState.value
            engine.setSpeechRate(snap.speechRate.coerceIn(0.6f, 1.8f))
            engine.setPitch(snap.pitch.coerceIn(0.6f, 1.6f))
            snap.selectedVoiceId?.let { id ->
                voiceMap[id]?.let { voice -> runCatching { engine.voice = voice } }
            }

            activeUtteranceId = responseId
            _uiState.update { it.copy(state = VoiceState.SPEAKING, lastError = null) }
            val result = engine.speak(cleaned, TextToSpeech.QUEUE_FLUSH, null, responseId)
            if (result == TextToSpeech.ERROR) {
                activeUtteranceId = null
                _uiState.update { it.copy(state = VoiceState.ERROR, lastError = "Unable to start TTS playback.") }
            }
        }
    }

    fun selectVoice(voiceId: String) {
        _uiState.update { it.copy(selectedVoiceId = voiceId) }
    }

    fun setSpeechRate(rate: Float) {
        val clamped = rate.coerceIn(0.6f, 1.8f)
        _uiState.update { it.copy(speechRate = clamped) }
        runCatching { tts?.setSpeechRate(clamped) }
    }

    fun setPitch(pitch: Float) {
        val clamped = pitch.coerceIn(0.6f, 1.6f)
        _uiState.update { it.copy(pitch = clamped) }
        runCatching { tts?.setPitch(clamped) }
    }

    fun clearError() {
        _uiState.update { it.copy(lastError = null) }
    }

    fun release() {
        destroyed = true
        mainHandler.post {
            cancelScheduledRestart()
            stopRecognitionInternal()
            runCatching { speechRecognizer?.destroy() }
            speechRecognizer = null
            runCatching {
                tts?.stop()
                tts?.shutdown()
            }
            tts = null
        }
    }

    private fun beginListeningInternal() {
        if (destroyed || _uiState.value.isMuted || !hasMicPermission()) return
        cancelScheduledRestart()
        runCatching {
            if (speechRecognizer == null) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context).apply {
                    setRecognitionListener(buildListener())
                }
            } else {
                speechRecognizer?.cancel()
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1300L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1000L)
            }
            _uiState.update { it.copy(state = VoiceState.LISTENING, lastError = null) }
            speechRecognizer?.startListening(intent)
        }.onFailure { err ->
            _uiState.update {
                it.copy(
                    state = VoiceState.ERROR,
                    lastError = "Speech recognizer failed to start: ${err.message ?: err::class.simpleName}"
                )
            }
        }
    }

    private fun stopRecognitionInternal() {
        runCatching { speechRecognizer?.cancel() }
    }

    private fun stopSpeakingInternal(markInterrupted: Boolean) {
        activeUtteranceId = null
        runCatching { tts?.stop() }
        if (markInterrupted) {
            _uiState.update { it.copy(state = VoiceState.INTERRUPTED) }
        }
    }

    private fun scheduleRestart(delayMs: Long) {
        cancelScheduledRestart()
        restartScheduled = true
        mainHandler.postDelayed(restartRunnable, delayMs)
    }

    private fun cancelScheduledRestart() {
        if (restartScheduled) {
            mainHandler.removeCallbacks(restartRunnable)
            restartScheduled = false
        }
    }

    private fun buildListener(): RecognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (!destroyed && _uiState.value.state != VoiceState.SPEAKING) {
                _uiState.update { it.copy(state = VoiceState.LISTENING, lastError = null) }
            }
        }

        override fun onBeginningOfSpeech() {
            // Barge-in: if user begins talking while AI is speaking, immediately stop playback.
            if (!destroyed && activeUtteranceId != null) {
                stopSpeakingInternal(markInterrupted = true)
            }
        }

        override fun onRmsChanged(rmsdB: Float) {
            if (!destroyed) {
                _uiState.update { it.copy(rmsDb = rmsdB) }
            }
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            if (!destroyed && _uiState.value.isVoiceModeActive) {
                _uiState.update { it.copy(state = VoiceState.PROCESSING, rmsDb = 0f) }
            }
        }

        override fun onError(error: Int) {
            if (destroyed) return
            val snap = _uiState.value
            if (!snap.isVoiceModeActive || snap.isMuted) return

            val message = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    // Normal silence in continuous turn-taking: resume listening quietly
                    if (snap.state != VoiceState.SPEAKING) {
                        scheduleRestart(300L)
                    }
                    return
                }
                SpeechRecognizer.ERROR_AUDIO -> "Audio recording error. Check microphone availability."
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "Network interruption during speech recognition."
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "Microphone permission denied."
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "Speech recognizer busy; retrying shortly."
                SpeechRecognizer.ERROR_SERVER -> "Speech recognition service returned an error."
                else -> "Speech recognition error (code $error)."
            }

            if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                scheduleRestart(650L)
                return
            }

            _uiState.update { it.copy(state = VoiceState.ERROR, lastError = message, rmsDb = 0f) }
        }

        override fun onResults(results: Bundle?) {
            if (destroyed) return
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            _uiState.update { it.copy(liveTranscript = "", rmsDb = 0f) }
            if (text.isNotEmpty()) {
                _uiState.update { it.copy(state = VoiceState.PROCESSING) }
                onUserUtteranceFinal(text)
            } else if (_uiState.value.isVoiceModeActive && !_uiState.value.isMuted && activeUtteranceId == null) {
                scheduleRestart(280L)
            }
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (destroyed) return
            val partial = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
            if (partial.isNotBlank()) {
                if (activeUtteranceId != null) {
                    stopSpeakingInternal(markInterrupted = true)
                }
                _uiState.update { it.copy(liveTranscript = partial) }
            }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun sanitizeForSpeech(text: String): String =
        text.replace(Regex("""```[\s\S]*?```"""), " code block omitted. ")
            .replace(Regex("""`([^`]+)`"""), "$1")
            .replace(Regex("""[#*_~>]+"""), " ")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .take(1800)
}
