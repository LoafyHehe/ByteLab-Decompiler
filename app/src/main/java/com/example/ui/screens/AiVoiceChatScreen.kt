package com.example.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.ai.LiveVoiceController
import com.example.ui.theme.AlertRose
import com.example.ui.theme.SignalAmber
import com.example.ui.theme.ProvenanceEmerald
import com.example.ui.viewmodel.AiWorkspaceViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiVoiceChatScreen(
    viewModel: AiWorkspaceViewModel,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val voiceState by viewModel.voiceController.uiState.collectAsStateWithLifecycle()
    val messages by viewModel.messages.collectAsStateWithLifecycle()
    val chatError by viewModel.chatError.collectAsStateWithLifecycle()
    val isStreaming by viewModel.isChatStreaming.collectAsStateWithLifecycle()

    var typedText by remember { mutableStateOf("") }
    var showVoiceSettings by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            viewModel.voiceController.startVoiceMode()
        } else {
            viewModel.voiceController.clearError()
        }
    }

    LaunchedEffect(messages.size, messages.lastOrNull()?.text?.length) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.lastIndex)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            viewModel.voiceController.stopVoiceMode()
        }
    }

    if (showVoiceSettings) {
        AlertDialog(
            onDismissRequest = { showVoiceSettings = false },
            title = { Text("Voice Playback Settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (voiceState.aecAvailable) {
                            "Acoustic echo cancellation supported on this device (full barge-in enabled)."
                        } else {
                            "Hardware AEC unavailable: microphone pauses during TTS playback to prevent echo. Use Stop/Interrupt to barge in immediately."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text("Speech rate: ${"%.2f".format(voiceState.speechRate)}x", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = voiceState.speechRate,
                        onValueChange = { viewModel.voiceController.setSpeechRate(it) },
                        valueRange = 0.6f..1.8f
                    )
                    Text("Pitch: ${"%.2f".format(voiceState.pitch)}x", style = MaterialTheme.typography.labelMedium)
                    Slider(
                        value = voiceState.pitch,
                        onValueChange = { viewModel.voiceController.setPitch(it) },
                        valueRange = 0.6f..1.6f
                    )
                    if (voiceState.availableVoices.isNotEmpty()) {
                        Text("Voice", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        voiceState.availableVoices.take(6).forEach { v ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                RadioButton(
                                    selected = voiceState.selectedVoiceId == v.id,
                                    onClick = { viewModel.voiceController.selectVoice(v.id) }
                                )
                                Text(v.displayName, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    } else {
                        Text("No device TTS voices enumerated yet.", style = MaterialTheme.typography.labelSmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showVoiceSettings = false }) { Text("Done") }
            }
        )
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .imePadding(),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("AI Voice & Chat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            text = "Gemini Live Voice • ${voiceState.state.label}",
                            style = MaterialTheme.typography.labelSmall,
                            color = stateColorFor(voiceState.state)
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack, modifier = Modifier.testTag("voice_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = { showVoiceSettings = true }, modifier = Modifier.testTag("voice_settings_button")) {
                        Icon(Icons.Rounded.Tune, contentDescription = "Voice settings")
                    }
                    if (messages.isNotEmpty()) {
                        IconButton(onClick = { viewModel.clearConversation() }, modifier = Modifier.testTag("voice_clear_button")) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear history")
                        }
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Voice control deck
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = null,
                                tint = stateColorFor(voiceState.state)
                            )
                            Column {
                                Text(voiceState.state.label, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                Text(
                                    text = if (voiceState.isVoiceModeActive) {
                                        if (voiceState.aecAvailable) "Continuous voice • AEC barge-in active"
                                        else "Continuous voice • Tap Stop to interrupt"
                                    } else {
                                        "Voice standby • Type or start live voice"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        if (voiceState.isVoiceModeActive) {
                            Button(
                                onClick = { viewModel.voiceController.stopVoiceMode() },
                                colors = ButtonDefaults.buttonColors(containerColor = AlertRose),
                                modifier = Modifier.testTag("voice_stop_mode_button")
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Exit")
                            }
                        } else {
                            Button(
                                onClick = {
                                    if (viewModel.voiceController.hasMicPermission()) {
                                        viewModel.voiceController.startVoiceMode()
                                    } else {
                                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                    }
                                },
                                modifier = Modifier.testTag("voice_start_mode_button")
                            ) {
                                Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Start Voice")
                            }
                        }
                    }

                    if (voiceState.isVoiceModeActive) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { viewModel.voiceController.toggleMute() },
                                modifier = Modifier.testTag("voice_mute_button")
                            ) {
                                Icon(
                                    imageVector = if (voiceState.isMuted) Icons.Rounded.MicOff else Icons.Rounded.Mic,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (voiceState.isMuted) "Unmute" else "Mute")
                            }
                            if (voiceState.state == LiveVoiceController.VoiceState.SPEAKING || isStreaming) {
                                OutlinedButton(
                                    onClick = { viewModel.cancelActiveChatTurn(interruptVoice = true) },
                                    modifier = Modifier.testTag("voice_interrupt_button")
                                ) {
                                    Icon(Icons.Rounded.RecordVoiceOver, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Interrupt")
                                }
                            }
                        }
                    }

                    if (voiceState.liveTranscript.isNotBlank()) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "Listening: \"${voiceState.liveTranscript}\"",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }

            // Honest error / capability banners
            val activeErr = voiceState.lastError ?: chatError
            if (!activeErr.isNullOrBlank()) {
                Surface(
                    color = AlertRose.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = AlertRose, modifier = Modifier.size(18.dp))
                        Text(activeErr, style = MaterialTheme.typography.bodySmall, color = AlertRose, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            viewModel.voiceController.clearError()
                            viewModel.clearChatError()
                        }) { Text("Dismiss") }
                    }
                }
            }

            // Unified voice + text history
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (messages.isEmpty()) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 28.dp, horizontal = 16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text("Start speaking or type below", style = MaterialTheme.typography.titleSmall)
                            Text(
                                "Voice dictation and typed messages share this conversation history. Replies stream from Firebase AI Logic (Gemini) with spoken TTS playback.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                items(messages, key = { it.id }) { msg ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = if (msg.fromUser) Arrangement.End else Arrangement.Start
                    ) {
                        Surface(
                            color = if (msg.fromUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(
                                    text = buildString {
                                        append(if (msg.fromUser) "You" else "ByteLab AI")
                                        if (msg.viaVoice) append(" • Voice")
                                        if (msg.isStreaming) append(" • Responding…")
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = msg.text.ifBlank { "…" },
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                    }
                }
            }

            // Always-available typed input bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = typedText,
                    onValueChange = { typedText = it },
                    placeholder = { Text("Type a message anytime…") },
                    singleLine = false,
                    maxLines = 4,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("voice_text_input")
                )
                FilledTonalIconButton(
                    onClick = {
                        val toSend = typedText.trim()
                        if (toSend.isNotEmpty()) {
                            typedText = ""
                            viewModel.sendUserMessage(toSend, viaVoice = false)
                        }
                    },
                    modifier = Modifier.testTag("voice_send_button")
                ) {
                    Icon(Icons.AutoMirrored.Rounded.Send, contentDescription = "Send message")
                }
            }
        }
    }
}

@Composable
private fun stateColorFor(state: LiveVoiceController.VoiceState) = when (state) {
    LiveVoiceController.VoiceState.LISTENING -> ProvenanceEmerald
    LiveVoiceController.VoiceState.PROCESSING,
    LiveVoiceController.VoiceState.RESPONDING -> SignalAmber
    LiveVoiceController.VoiceState.SPEAKING -> MaterialTheme.colorScheme.primary
    LiveVoiceController.VoiceState.INTERRUPTED -> SignalAmber
    LiveVoiceController.VoiceState.ERROR -> AlertRose
    LiveVoiceController.VoiceState.DISCONNECTED -> MaterialTheme.colorScheme.onSurfaceVariant
}
