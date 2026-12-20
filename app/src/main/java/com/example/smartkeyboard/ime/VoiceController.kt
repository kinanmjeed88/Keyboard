package com.example.smartkeyboard.ime

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.InputConnection
import android.widget.FrameLayout
import android.widget.TextView
import com.example.smartkeyboard.R
import com.example.smartkeyboard.keyboard.Layouts
import com.example.smartkeyboard.toolbar.PanelNavigation
import com.example.smartkeyboard.ui.PermissionProxyActivity
import com.example.smartkeyboard.voice.VoiceHelper

/** Encapsulates SpeechRecognizer dictation, live composing updates and the voice panel. */
internal class VoiceController(
    private val context: Context,
    private val container: () -> FrameLayout?,
    private val inputConnection: () -> InputConnection?,
    private val isInputActive: () -> Boolean,
    private val isSensitiveField: () -> Boolean,
    private val currentGeneration: () -> Long,
    private val currentLang: () -> String,
    private val onBeforeShow: () -> Unit,
    private val onVisibilityChanged: () -> Unit,
    private val onCommitFinalFallback: (String) -> Unit,
    private val onFinalCommitted: () -> Unit,
    private val onBackspace: () -> Unit,
    private val onMessage: (String, Boolean) -> Unit
) {
    private var panel: View? = null
    private var statusView: TextView? = null
    private var composingActive = false
    private val voiceHelper = VoiceHelper(context, object : VoiceHelper.Listener {
        override fun onVoicePartial(text: String) = showPartial(text)

        override fun onVoiceResult(text: String) {
            val handled = commitComposingFinal(text)
            close()
            if (handled) {
                onFinalCommitted()
            } else if (isInputActive() && !isSensitiveField()) {
                onCommitFinalFallback(text.trim())
            }
        }

        override fun onVoiceError(messageKey: String) {
            finishComposing()
            close()
            val msg = when (messageKey) {
                "error_mic_denied" -> context.getString(R.string.error_mic_denied)
                "no_match" -> context.getString(R.string.error_no_recognition)
                "network" -> "تعذر الاتصال بخدمة التعرف على الصوت."
                else -> context.getString(R.string.error_no_recognition)
            }
            onMessage(msg, true)
        }
    })

    val isOpen: Boolean
        get() = panel != null

    fun start() {
        if (!isInputActive()) return
        onBeforeShow()
        if (panel != null) {
            close()
            return
        }
        if (isSensitiveField()) {
            onMessage(context.getString(R.string.error_sensitive_field), true)
            return
        }
        val granted = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            val generation = currentGeneration()
            PermissionProxyActivity.request(context) request@{ ok ->
                if (generation != currentGeneration() || !isInputActive()) return@request
                if (ok) start()
                else onMessage(context.getString(R.string.error_mic_denied), true)
            }
            return
        }
        if (!voiceHelper.isAvailable()) {
            onMessage(context.getString(R.string.error_no_recognition), true)
            return
        }
        showPanel()
        voiceHelper.startListening(if (currentLang() == Layouts.LANG_AR) "ar" else "en-US")
    }

    fun close() {
        finishComposing()
        voiceHelper.destroy()
        panel?.let { container()?.removeView(it) }
        panel = null
        statusView = null
        onVisibilityChanged()
    }

    private fun showPanel() {
        val target = container() ?: return
        val inflated = LayoutInflater.from(target.context)
            .inflate(R.layout.voice_panel, target, false)
        PanelNavigation.bind(
            inflated,
            context.getString(R.string.voice_panel_title),
            onBack = { close() }
        )
        statusView = inflated.findViewById(R.id.voice_status)
        inflated.findViewById<View>(R.id.voice_stop).setOnClickListener { voiceHelper.stop() }
        inflated.findViewById<View>(R.id.voice_delete).setOnClickListener { onBackspace() }
        inflated.findViewById<View>(R.id.voice_options).setOnClickListener {
            close()
            context.startActivity(
                Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
        target.addView(inflated)
        panel = inflated
        onVisibilityChanged()
    }

    private fun showPartial(text: String) {
        if (!isInputActive() || isSensitiveField() || panel == null) return
        val partial = text.trim()
        if (partial.isEmpty()) return
        statusView?.text = partial
        val ic = inputConnection() ?: return
        if (ic.setComposingText(partial, 1)) composingActive = true
    }

    private fun commitComposingFinal(text: String): Boolean {
        if (!composingActive) return false
        composingActive = false
        val ic = inputConnection() ?: return false
        val finalText = text.trim()
        return try {
            if (finalText.isEmpty()) {
                ic.finishComposingText()
                true
            } else {
                ic.commitText(finalText, 1)
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun finishComposing() {
        if (!composingActive) return
        composingActive = false
        try {
            inputConnection()?.finishComposingText()
        } catch (_: Exception) {
        }
    }
}
