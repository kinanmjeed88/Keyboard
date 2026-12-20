package com.example.smartkeyboard.ime

import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.FrameLayout
import androidx.core.view.doOnLayout
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.emoji2.text.EmojiCompat

/**
 * Manages EmojiPickerView creation after EmojiCompat finishes loading (avoiding
 * the emoji2 1.5.0 InitCallback race) and refreshes cached cell sizes on layout.
 */
internal class EmojiController(
    private val onEmojiPicked: (String) -> Unit,
    private val onBeforeShow: () -> Unit,
    private val onVisibilityChanged: () -> Unit,
    private val keyboardView: () -> View?
) {
    internal var emojiPicker: EmojiPickerView? = null
        private set
    private var emojiPickerContainer: FrameLayout? = null
    private var emojiPanel: View? = null
    private var creationPending = false
    private var lastWidth = -1
    private var lastHeight = -1

    var isVisible: Boolean = false
        private set

    fun bind(container: FrameLayout, panel: View) {
        emojiPicker = null
        emojiPickerContainer = container
        emojiPanel = panel
        lastWidth = -1
        lastHeight = -1
        ensurePicker()
        setVisible(false)
    }

    fun setVisible(visible: Boolean) {
        if (visible) onBeforeShow()
        isVisible = visible
        keyboardView()?.visibility = if (visible) View.GONE else View.VISIBLE
        emojiPicker?.visibility = View.VISIBLE
        emojiPanel?.visibility = if (visible) View.VISIBLE else View.GONE
        onVisibilityChanged()
        if (visible) {
            ensurePicker()
            refreshGridAfterLayout()
        }
    }

    internal fun setTargetsForTest(container: FrameLayout, panel: View? = null) {
        emojiPicker = null
        emojiPickerContainer = container
        emojiPanel = panel
        lastWidth = -1
        lastHeight = -1
    }

    internal fun ensurePicker() {
        if (emojiPicker != null || creationPending) return
        val container = emojiPickerContainer ?: return
        val compatReady = !EmojiCompat.isConfigured() ||
            EmojiCompat.get().loadState == EmojiCompat.LOAD_STATE_SUCCEEDED
        if (compatReady) {
            createPickerIfNeeded(container)
            return
        }
        creationPending = true
        EmojiCompat.get().registerInitCallback(object : EmojiCompat.InitCallback() {
            override fun onInitialized() {
                Handler(Looper.getMainLooper()).post { onCompatReady(container) }
            }

            override fun onFailed(throwable: Throwable?) {
                Handler(Looper.getMainLooper()).post { onCompatReady(container) }
            }
        })
    }

    private fun onCompatReady(container: FrameLayout) {
        creationPending = false
        if (emojiPickerContainer === container) {
            createPickerIfNeeded(container)
            if (isVisible) refreshGridAfterLayout()
        } else {
            ensurePicker()
        }
    }

    private fun createPickerIfNeeded(container: FrameLayout) {
        if (emojiPicker != null) return
        val picker = EmojiPickerView(container.context).apply {
            emojiGridColumns = EMOJI_GRID_COLUMNS
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        picker.setRecentEmojiProvider(KeyboardRecentEmojiProvider(picker.context))
        picker.setOnEmojiPickedListener { item -> onEmojiPicked(item.emoji) }
        container.addView(picker)
        emojiPicker = picker
    }

    internal fun refreshGridAfterLayout() {
        val panel = emojiPanel ?: return
        val picker = emojiPicker ?: return
        panel.doOnLayout {
            val w = picker.width
            val h = picker.height
            if (w <= 0 || h <= 0) return@doOnLayout
            if (w == lastWidth && h == lastHeight) return@doOnLayout
            lastWidth = w
            lastHeight = h
            picker.post {
                if (picker.width == w && picker.height == h) {
                    picker.emojiGridColumns = picker.emojiGridColumns
                }
            }
        }
    }

    companion object {
        private const val EMOJI_GRID_COLUMNS = 8
    }
}
