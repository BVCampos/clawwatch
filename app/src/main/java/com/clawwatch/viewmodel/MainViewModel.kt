package com.clawwatch.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.clawwatch.ClawWatchApp
import com.clawwatch.data.ChatResponseEvent
import com.clawwatch.data.ConnectionState
import com.clawwatch.data.OpenClawClient
import com.clawwatch.data.SettingsStore
import com.clawwatch.voice.ListeningState
import com.clawwatch.voice.VoiceInput
import com.clawwatch.voice.VoiceOutput
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class UiPhase { IDLE, LISTENING, THINKING, SPEAKING }

class MainViewModel(
    application: Application,
    private val settingsStore: SettingsStore,
    private val openClawClient: OpenClawClient,
    private val voiceOutput: VoiceOutput,
) : AndroidViewModel(application) {

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as ClawWatchApp
                MainViewModel(
                    application = app,
                    settingsStore = app.settingsStore,
                    openClawClient = app.openClawClient,
                    voiceOutput = app.voiceOutput,
                )
            }
        }
    }

    private val voiceInput = VoiceInput(application)

    val connectionState: StateFlow<ConnectionState> = openClawClient.connectionState
    val listeningState: StateFlow<ListeningState> = voiceInput.state

    private val _responseText = MutableStateFlow("")
    val responseText: StateFlow<String> = _responseText

    private val _uiPhase = MutableStateFlow(UiPhase.IDLE)
    val uiPhase: StateFlow<UiPhase> = _uiPhase

    private val _voiceMuted = MutableStateFlow(false)
    val voiceMuted: StateFlow<Boolean> = _voiceMuted

    /** Tracks how far into the response text we've already queued to TTS. */
    private var spokenUpTo = 0

    val gatewayUrl: StateFlow<String> = settingsStore.gatewayUrl
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    val authToken: StateFlow<String> = settingsStore.authToken
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "")

    init {
        viewModelScope.launch {
            settingsStore.voiceMute.collect { _voiceMuted.value = it }
        }
        observeSettingsAndConnect()
        observeVoiceTranscript()
        observeSpeakingState()
        observeChatResponses()
    }

    fun toggleMute() {
        val newValue = !_voiceMuted.value
        _voiceMuted.value = newValue
        viewModelScope.launch { settingsStore.setVoiceMute(newValue) }
    }

    private fun observeSettingsAndConnect() {
        viewModelScope.launch {
            combine(gatewayUrl, authToken) { url, token ->
                url to token
            }.distinctUntilChanged().collect { (url, token) ->
                if (url.isNotBlank() && token.isNotBlank()) {
                    openClawClient.connect(url, token)
                } else {
                    openClawClient.disconnect()
                }
            }
        }
    }

    private fun observeVoiceTranscript() {
        viewModelScope.launch {
            combine(voiceInput.transcript, voiceInput.state) { transcript, state ->
                transcript to state
            }.collect { (transcript, state) ->
                when (state) {
                    ListeningState.LISTENING -> _uiPhase.value = UiPhase.LISTENING
                    ListeningState.PROCESSING -> _uiPhase.value = UiPhase.THINKING
                    ListeningState.IDLE -> {
                        if (transcript.isNotBlank() && _uiPhase.value != UiPhase.IDLE) {
                            sendMessage(transcript)
                        } else if (_uiPhase.value == UiPhase.LISTENING ||
                            _uiPhase.value == UiPhase.THINKING
                        ) {
                            _uiPhase.value = UiPhase.IDLE
                        }
                    }
                }
            }
        }
    }

    private fun observeSpeakingState() {
        viewModelScope.launch {
            voiceOutput.isSpeaking.collect { speaking ->
                if (!speaking && _uiPhase.value == UiPhase.SPEAKING) {
                    _uiPhase.value = UiPhase.IDLE
                }
            }
        }
    }

    private fun observeChatResponses() {
        viewModelScope.launch {
            openClawClient.chatResponse.collect { event ->
                when (event) {
                    is ChatResponseEvent.Delta -> {
                        _responseText.value = event.fullText
                        val muted = _voiceMuted.value
                        if (_uiPhase.value == UiPhase.THINKING) {
                            _uiPhase.value = UiPhase.SPEAKING
                            spokenUpTo = 0
                            if (!muted) voiceOutput.beginStream()
                        }
                        if (_uiPhase.value == UiPhase.SPEAKING && !muted) {
                            queueCompleteSentences(event.fullText)
                        }
                    }
                    is ChatResponseEvent.Final -> {
                        _responseText.value = event.fullText
                        val muted = _voiceMuted.value
                        if (_uiPhase.value == UiPhase.THINKING) {
                            _uiPhase.value = UiPhase.SPEAKING
                            spokenUpTo = 0
                            if (!muted) voiceOutput.beginStream()
                        }
                        if (_uiPhase.value == UiPhase.SPEAKING) {
                            if (!muted) {
                                val remaining = event.fullText
                                    .substring(spokenUpTo.coerceAtMost(event.fullText.length))
                                    .trim()
                                if (remaining.isNotBlank()) {
                                    voiceOutput.queueChunk(remaining)
                                }
                                voiceOutput.endStream()
                            } else {
                                _uiPhase.value = UiPhase.IDLE
                            }
                        }
                    }
                }
            }
        }
    }

    private fun queueCompleteSentences(fullText: String) {
        if (spokenUpTo >= fullText.length) return
        val unspoken = fullText.substring(spokenUpTo)
        val sentenceEnd = unspoken.indexOfLast { it == '.' || it == '!' || it == '?' || it == '\n' }
        if (sentenceEnd < 0) return
        val chunk = unspoken.substring(0, sentenceEnd + 1).trim()
        if (chunk.isNotBlank()) {
            voiceOutput.queueChunk(chunk)
            spokenUpTo += sentenceEnd + 1
        }
    }

    fun onMicTapped() {
        when (listeningState.value) {
            ListeningState.LISTENING -> {
                voiceInput.stopListening()
            }
            ListeningState.IDLE -> {
                if (!_voiceMuted.value) voiceOutput.stop()
                voiceInput.startListening()
            }
            ListeningState.PROCESSING -> { /* ignore while processing */ }
        }
    }

    fun setGatewayUrl(url: String) {
        viewModelScope.launch { settingsStore.setGatewayUrl(url) }
    }

    fun setAuthToken(token: String) {
        viewModelScope.launch { settingsStore.setAuthToken(token) }
    }

    private fun sendMessage(text: String) {
        _uiPhase.value = UiPhase.THINKING
        _responseText.value = ""
        spokenUpTo = 0
        viewModelScope.launch {
            val result = openClawClient.sendChat(text)
            result.onFailure { error ->
                _responseText.value = "Error: ${error.message}"
                _uiPhase.value = UiPhase.IDLE
            }
            // On success, response text arrives via chatResponse flow (streaming)
        }
    }

    override fun onCleared() {
        super.onCleared()
        voiceInput.destroy()
        openClawClient.disconnect()
        voiceOutput.shutdown()
    }
}
