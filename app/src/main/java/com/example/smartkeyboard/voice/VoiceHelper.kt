package com.example.smartkeyboard.voice

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * الكتابة بالصوت عبر SpeechRecognizer المدمج (§1 / §3.11).
 * يعالج: عدم توفر خدمة التعرف، رفض الإذن، عدم مطابقة النتائج.
 */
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

    fun isAvailable(): Boolean =
        SpeechRecognizer.isRecognitionAvailable(context)

    fun startListening(languageTag: String) {
        if (!isAvailable()) {
            listener.onVoiceError("error_no_recognition")
            return
        }
        if (listening) return

        try {
            val r = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context).also {
                recognizer = it
            }
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            }
            r.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (recognizer !== r || !listening) return
                    listening = false
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val text = matches?.firstOrNull()?.trim().orEmpty()
                    if (text.isNotEmpty()) listener.onVoiceResult(text)
                    else listener.onVoiceError("no_match")
                }

                override fun onError(error: Int) {
                    if (recognizer !== r || !listening) return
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
            r.startListening(intent)
        } catch (e: Exception) {
            listening = false
            listener.onVoiceError("error_no_recognition")
        }
    }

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
        if (listening) recognizer?.stopListening()
    }

    fun destroy() {
        listening = false
        try {
            recognizer?.cancel()
            recognizer?.destroy()
        } catch (_: Exception) {
        }
        recognizer = null
        listening = false
    }
}
