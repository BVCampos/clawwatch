package com.clawwatch.voice

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger

class VoiceOutput(context: Context) {

    private val _isSpeaking = MutableStateFlow(false)
    val isSpeaking: StateFlow<Boolean> = _isSpeaking

    private var ttsReady = false
    private lateinit var tts: TextToSpeech

    private val pendingUtterances = AtomicInteger(0)
    @Volatile private var streaming = false
    @Volatile private var languageDetected = false

    init {
        tts = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true
                tts.language = Locale.US
                tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {
                        _isSpeaking.value = true
                    }

                    override fun onDone(utteranceId: String?) {
                        if (pendingUtterances.decrementAndGet() <= 0 && !streaming) {
                            _isSpeaking.value = false
                        }
                    }

                    @Deprecated("Deprecated in API")
                    override fun onError(utteranceId: String?) {
                        if (pendingUtterances.decrementAndGet() <= 0 && !streaming) {
                            _isSpeaking.value = false
                        }
                    }

                    override fun onError(utteranceId: String?, errorCode: Int) {
                        if (pendingUtterances.decrementAndGet() <= 0 && !streaming) {
                            _isSpeaking.value = false
                        }
                    }
                })
            }
        }
    }

    /** Start a streaming TTS session. Flushes any previous speech. */
    fun beginStream() {
        if (!ttsReady) return
        tts.stop()
        pendingUtterances.set(0)
        streaming = true
        languageDetected = false
        _isSpeaking.value = true
    }

    /** Queue a chunk of text to speak. Call between [beginStream] and [endStream]. */
    fun queueChunk(text: String) {
        if (!ttsReady || text.isBlank()) return
        if (!languageDetected) {
            tts.language = detectLanguage(text)
            languageDetected = true
        }
        pendingUtterances.incrementAndGet()
        val utteranceId = UUID.randomUUID().toString()
        tts.speak(text, TextToSpeech.QUEUE_ADD, null, utteranceId)
    }

    /** Signal that no more chunks are coming. TTS finishes remaining queue. */
    fun endStream() {
        streaming = false
        if (pendingUtterances.get() <= 0) {
            _isSpeaking.value = false
        }
    }

    /** Speak text immediately, flushing any queued speech. */
    fun speak(text: String) {
        if (!ttsReady || text.isBlank()) return
        streaming = false
        tts.language = detectLanguage(text)
        pendingUtterances.set(1)
        val utteranceId = UUID.randomUUID().toString()
        tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
    }

    fun stop() {
        streaming = false
        pendingUtterances.set(0)
        tts.stop()
        _isSpeaking.value = false
    }

    fun shutdown() {
        streaming = false
        pendingUtterances.set(0)
        tts.stop()
        tts.shutdown()
        _isSpeaking.value = false
    }

    private fun detectLanguage(text: String): Locale {
        val lower = text.lowercase()
        // Portuguese-specific characters
        if (lower.any { it in "ãõç" }) return LOCALE_PT_BR
        // Common Portuguese words that don't appear in English
        val ptWords = listOf(" não ", " está ", " você ", " são ", " também ", " até ",
            " é ", " já ", " aqui ", " isso ", " esse ", " essa ", " tá ", " pra ")
        val padded = " $lower "
        if (ptWords.any { it in padded }) return LOCALE_PT_BR
        // Portuguese accented patterns common in responses
        if (lower.count { it in "áàâéêíóôú" } > text.length / 20) return LOCALE_PT_BR
        return Locale.US
    }

    companion object {
        private val LOCALE_PT_BR = Locale("pt", "BR")
    }
}
