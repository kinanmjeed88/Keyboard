package com.example.smartkeyboard.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/** Writing-only SpeechRecognizer wrapper with stale-request suppression. */
class VoiceHelper(
    private val context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onVoiceResult(text: String)
        fun onVoiceError(message: String)
    }

    private var recognizer: SpeechRecognizer? = null
    private var listening = false
    private var requestGeneration = 0L

    fun isAvailable(): Boolean = SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(languageTag: String) {
        if (!isAvailable()) {
            listener.onVoiceError("error_no_recognition")
            return
        }
        if (listening) return
        val generation = ++requestGeneration
        try {
            val current = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
                recognizer = it
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            current.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (!isCurrent(current, generation)) return
                    listening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotEmpty()) listener.onVoiceResult(text)
                    else listener.onVoiceError("no_match")
                }

                override fun onError(error: Int) {
                    if (!isCurrent(current, generation)) return
                    listening = false
                    listener.onVoiceError(errorCode(error))
                }

                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onPartialResults(partialResults: Bundle?) {}
            })
            listening = true
            current.startListening(intent)
        } catch (_: Exception) {
            if (generation == requestGeneration) {
                listening = false
                listener.onVoiceError("error_no_recognition")
            }
        }
    }

    private fun isCurrent(current: SpeechRecognizer, generation: Long): Boolean =
        recognizer === current && listening && generation == requestGeneration

    private fun errorCode(code: Int): String = when (code) {
        SpeechRecognizer.ERROR_NO_MATCH,
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "no_match"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "error_mic_denied"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "busy"
        SpeechRecognizer.ERROR_NETWORK,
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network"
        else -> "error_no_recognition"
    }

    fun stop() {
        requestGeneration++
        listening = false
        try {
            recognizer?.stopListening()
        } catch (_: Exception) {
        }
    }

    fun destroy() {
        requestGeneration++
        listening = false
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
    }
}
