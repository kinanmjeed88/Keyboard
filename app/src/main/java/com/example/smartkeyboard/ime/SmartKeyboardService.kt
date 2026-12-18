package com.example.smartkeyboard.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import androidx.emoji2.emojipicker.EmojiPickerView
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.AiProvider
import com.example.smartkeyboard.ai.AiTask
import com.example.smartkeyboard.ai.AiTool
import com.example.smartkeyboard.ai.TRANSLATE_LANGUAGES
import com.example.smartkeyboard.toolbar.ToolPanel
import com.example.smartkeyboard.toolbar.ToolPanel.Action
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.dictionary.LocalPredictor
import com.example.smartkeyboard.keyboard.KeyboardAction
import com.example.smartkeyboard.keyboard.KeyboardView
import com.example.smartkeyboard.keyboard.Layouts
import com.example.smartkeyboard.toolbar.AiPreviewCard
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import com.example.smartkeyboard.ui.PermissionProxyActivity
import com.example.smartkeyboard.voice.VoiceHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.max
import kotlin.math.min

/**
 * خدمة لوحة المفاتيح الذكية — دورة حياة IME وربط كل المكونات.
 *
 * تطبيق المتطلبات: §3.1 تدقيق + معاينة/تراجع، §3.2 رد من الحافظة بضغط صريح،
 * §3.5 تنبؤ محلي، §3.7 الارتفاع، §3.10 الشريط الثابت، §3.11 الصوت،
 * §3.13 تبديل اللغة، مع ضوابط §5 (لا إرسال إلا بإجراء صريح، عزل الحقول الحساسة،
 * لا تسجيل للنصوص أو المفاتيح) وملاحظات §9 (نطاق Undo محفوظ، فاصل سياق، HTTPS).
 */
class SmartKeyboardService : InputMethodService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var history: ClipHistory
    private var tools: ToolPanel? = null
    private var clipPanel: ClipPanel? = null
    private val clipboard by lazy { getSystemService(ClipboardManager::class.java)!! }
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { captureClip() }
    private lateinit var prefs: SecurePrefs
    private lateinit var appSettings: AppSettings
    private lateinit var aiProvider: AiProvider
    private lateinit var predictor: LocalPredictor
    private var voicePanel: View? = null
    private var voiceHelper: VoiceHelper? = null

    private var toolbar: SuggestionToolbar? = null
    private var keyboard: KeyboardView? = null
    private var keyboardContainer: FrameLayout? = null
    private var emojiPicker: EmojiPickerView? = null
    private var previewCard: AiPreviewCard? = null

    private var isSensitiveField = false
    private var currentLang: String = Layouts.LANG_AR
    private var emojiVisible = false
    private var lastLearnAt = 0L
    private var suggestionJob: Job? = null
    private var aiJob: Job? = null

    /**
     * موضع التحديد/المؤشر المتتبَّع من onUpdateSelection وEditorInfo —
     * لأن واجهة InputConnection لا توفّر getSelectionStart/End مباشرة.
     */
    private var selStart = 0
    private var selEnd = 0

    /**
     * النص الأصلي ونطاقه قبل الاستبدال — أساس Undo الموثوق (§9).
     * @param aiInput النص المُرسل للنموذج دون تغيير موضع المؤشر
     * @param fieldText النص الأصلي الموجود فعلياً في النطاق (للتطبيق والتراجع)
     */
    private data class AiTarget(
        val aiInput: String,
        val fieldText: String,
        val start: Int,
        val end: Int,
        val hadSelection: Boolean
    )

    private data class PendingUndo(
        val original: String,
        val start: Int,
        val inserted: String
    )

    private var currentTarget: AiTarget? = null
    private var currentTask: AiTask? = null
    private var pendingUndo: PendingUndo? = null
    private var lastAiResult: String? = null

    private val settingsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "h_port", "h_land" -> applyKeyboardHeight(prefs.getKeyboardHeightDp(resources.configuration.orientation), false)
            "haptics" -> keyboard?.isHapticFeedbackEnabled = appSettings.haptics
            "show_number_row" -> keyboard?.showNumberRow = appSettings.showNumberRow
            "arabic_numerals" -> keyboard?.arabicNumerals = appSettings.arabicNumerals
            "theme_mode" -> if (keyboard != null) setInputView(onCreateInputView())
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = SecurePrefs(this)
        history = ClipHistory(serviceScope, prefs)
        history.onChange = { clipPanel?.render() }
        clipboard.addPrimaryClipChangedListener(clipListener)
        appSettings = AppSettings(this)
        appSettings.observe(settingsListener)
        prefs.observeHeight(settingsListener)
        aiProvider = AiProvider(prefs)
        predictor = LocalPredictor(this)
        voiceHelper = VoiceHelper(this, object : VoiceHelper.Listener {
            override fun onVoiceResult(text: String) {
                closeVoice()
                if (!isSensitiveField) currentInputConnection?.commitText(text, 1)
            }

            override fun onVoiceError(messageKey: String) {
                closeVoice()
                val msg = when (messageKey) {
                    "error_mic_denied" -> getString(R.string.error_mic_denied)
                    "no_match" -> getString(R.string.error_no_recognition)
                    "network" -> "تعذر الاتصال بخدمة التعرف على الصوت."
                    else -> getString(R.string.error_no_recognition)
                }
                toolbar?.showMessage(msg, isError = true)
            }
        })
    }

    // ————————————————— بناء الواجهة —————————————————

    override fun onCreateInputView(): View {
        val themed = themedContext()
        val view = android.view.LayoutInflater.from(themed).inflate(R.layout.ime_layout, null)

        val tb: SuggestionToolbar = view.findViewById(R.id.suggestion_toolbar)
        val kv: KeyboardView = view.findViewById(R.id.keyboard_view)
        val cont: FrameLayout = view.findViewById(R.id.keyboard_container)
        val emoji: EmojiPickerView = view.findViewById(R.id.emoji_picker)
        val card: AiPreviewCard = view.findViewById(R.id.preview_card)

        closeTools()
        closeClips()
        closeVoice()
        toolbar = tb
        keyboard = kv
        keyboardContainer = cont
        emojiPicker = emoji
        previewCard = card

        kv.isHapticFeedbackEnabled = appSettings.haptics
        kv.language = currentLang
        kv.showNumberRow = appSettings.showNumberRow
        kv.arabicNumerals = appSettings.arabicNumerals
        kv.refreshTheme(themed)

        kv.onKeyOutput = { out ->
            currentInputConnection?.commitText(out, 1)
        }
        kv.onAction = { action -> handleKeyboardAction(action) }
        kv.onHeightDrag = ::applyKeyboardHeight

        bindTools(tb)
        tb.onSuggestionSelected = { s -> commitSuggestion(s) }
        tb.onOpenAi = { showAiTools() }
        tb.findViewById<View>(R.id.tool_language).setOnLongClickListener {
            showLanguages()
            true
        }
        tb.onClipboardAction = { startAiTask(AiTask.ReplyToClipboard) }

        card.onApply = { applyAiResult() }
        card.onUndo = { undoAiReplacement() }
        card.onCancel = { dismissPreview() }
        card.onCopy = { lastAiResult?.let { copyText(it) } }
        card.onRegenerate = { currentTask?.let { startAiTask(it, currentTarget) } }

        emoji.setOnEmojiPickedListener { item ->
            currentInputConnection?.commitText(item.emoji, 1)
        }

        applyKeyboardHeight(
            prefs.getKeyboardHeightDp(resources.configuration.orientation),
            persist = false
        )
        setEmojiVisible(false)
        return view
    }

    private fun copyText(text: String?) {
        if (isSensitiveField || text.isNullOrEmpty()) {
            toolbar?.showMessage(if (isSensitiveField) getString(R.string.error_sensitive_field) else "حدّد نصاً لنسخه.", true)
            return
        }
        try {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("text", text))
            toolbar?.showMessage("تم النسخ")
        } catch (_: RuntimeException) {
            toolbar?.showMessage("تعذر النسخ إلى حافظة النظام.", true)
        }
    }

    private fun closeTools() {
        tools?.let { keyboardContainer?.removeView(it) }
        tools = null
    }

    private fun showPanel(title: String, columns: Int, actions: List<Action>) {
        val container = keyboardContainer ?: return
        setEmojiVisible(false)
        val items = actions.map { action ->
            Action(action.symbol, action.label) { closeTools(); action.run() }
        }
        val panel = ToolPanel(container.context, title, columns, items, ::closeTools)
        tools = panel
        container.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }

    private fun showAiTools() {
        showPanel("أدوات الذكاء الاصطناعي", 3, AiTool.entries.map { tool ->
            val icon = when (tool) {
                AiTool.TRANSLATE -> "文"
                AiTool.REPLY -> "↩"
                AiTool.PROOFREAD -> "✓"
                AiTool.SHORTEN -> "≡"
                AiTool.ENRICH -> "✦"
            }
            Action(icon, tool.title) {
                if (tool == AiTool.TRANSLATE) showLanguages() else startAiTask(tool.toTask())
            }
        })
    }

    private fun showLanguages() {
        showPanel("اختر لغة الترجمة", 3, TRANSLATE_LANGUAGES.map { (code, language) ->
            Action(code, language) { startAiTask(AiTask.Translate(language)) }
        })
    }

    private fun bindTools(bar: SuggestionToolbar) {
        fun edit(action: Int) {
            if (isSensitiveField && action != android.R.id.paste) {
                bar.showMessage(getString(R.string.error_sensitive_field), isError = true)
                return
            }
            if (currentInputConnection?.performContextMenuAction(action) != true) {
                bar.showMessage("المحرّر لا يدعم هذا الإجراء", isError = true)
            }
        }
        fun openTools() {
            fun state(enabled: Boolean) = if (enabled) "✓" else "○"
            showPanel("أدوات لوحة المفاتيح", 4, listOf(
                Action("文", "ترجمة", ::showLanguages),
                Action("AI", "ذكاء اصطناعي", ::showAiTools),
                Action("✓", "تدقيق") { startAiTask(AiTask.Proofread) },
                Action("⚙", "الإعدادات") {
                    startActivity(Intent(this, com.example.smartkeyboard.ui.SettingsActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                },
                Action("▣", "تحديد الكل") { edit(android.R.id.selectAll) },
                Action("✂", "قص") { edit(android.R.id.cut) },
                Action("▤", "الحافظة") { openClips() },
                Action("⌕", "بحث بالتحديد") {
                    if (!isSensitiveField) openClips(currentInputConnection?.getSelectedText(0)?.toString().orEmpty())
                    else bar.showMessage(getString(R.string.error_sensitive_field), true)
                },
                Action("↶", "تراجع") { edit(android.R.id.undo) },
                Action("↷", "إعادة") { edit(android.R.id.redo) },
                Action("☺", "رموز تعبيرية") { setEmojiVisible(true) },
                Action("◉", "إملاء صوتي", ::startVoiceInput),
                Action(state(appSettings.showNumberRow), "صف الأرقام") {
                    appSettings.showNumberRow = !appSettings.showNumberRow
                },
                Action(if (appSettings.arabicNumerals) "١٢٣" else "123", "نسق الأرقام") {
                    appSettings.arabicNumerals = !appSettings.arabicNumerals
                },
                Action(state(appSettings.haptics), "اهتزاز") { appSettings.haptics = !appSettings.haptics },
                Action("ع", "تبديل اللغة") { handleKeyboardAction(KeyboardAction.SWITCH_LANGUAGE) }
            ))
        }
        bar.findViewById<View>(R.id.tool_edit).setOnClickListener {
            if (tools == null) openTools() else closeTools()
        }
        bar.findViewById<View>(R.id.tool_copy).setOnClickListener {
            if (isSensitiveField) return@setOnClickListener copyText(null)
            val ic = currentInputConnection ?: return@setOnClickListener
            val text = ic.getSelectedText(0)?.toString()
            if (!text.isNullOrEmpty()) copyText(text)
            else if (selStart != selEnd) edit(android.R.id.copy)
            else copyText(ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString())
        }
        bar.findViewById<View>(R.id.tool_paste).apply {
            setOnClickListener { if (clipPanel == null) openClips() else closeClips() }
            setOnLongClickListener { edit(android.R.id.paste); true }
        }
        bar.findViewById<View>(R.id.tool_language).setOnClickListener {
            handleKeyboardAction(KeyboardAction.SWITCH_LANGUAGE)
        }
        bar.findViewById<View>(R.id.tool_emoji).setOnClickListener { setEmojiVisible(!emojiVisible) }
        bar.findViewById<View>(R.id.tool_voice).setOnClickListener { startVoiceInput() }
        bar.findViewById<View>(R.id.tool_proof).setOnClickListener { startAiTask(AiTask.Proofread) }
    }

    private fun themedContext(): Context {
        val cfg = Configuration(resources.configuration)
        when (appSettings.themeMode) {
            "dark" -> cfg.uiMode =
                (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_YES
            "light" -> cfg.uiMode =
                (cfg.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or Configuration.UI_MODE_NIGHT_NO
        }
        return createConfigurationContext(cfg)
    }

    private fun applyKeyboardHeight(dp: Int, persist: Boolean) {
        val container = keyboardContainer ?: return
        val density = resources.displayMetrics.density
        val lp = container.layoutParams ?: return
        lp.height = (dp * density).toInt().coerceAtLeast(1)
        container.layoutParams = lp
        container.requestLayout()
        if (persist) {
            prefs.setKeyboardHeightDp(resources.configuration.orientation, dp)
        }
    }

    // ————————————————— دورة الحياة —————————————————

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        applyKeyboardHeight(prefs.getKeyboardHeightDp(resources.configuration.orientation), false)
        aiJob?.cancel()

        isSensitiveField = InputHelper.isSensitiveField(info)
        predictor.setLearningEnabled(!isSensitiveField)

        // اتجاه اللغة يتبع subtype الإدخال المختار في النظام (عند بدء جلسة جديدة)
        if (!restarting) {
            @Suppress("DEPRECATION")
            val subtypeLocale = (getSystemService(INPUT_METHOD_SERVICE)
                    as? InputMethodManager)?.currentInputMethodSubtype?.locale
            if (subtypeLocale != null) {
                val lang =
                    if (subtypeLocale.startsWith("ar")) Layouts.LANG_AR else Layouts.LANG_EN
                if (lang != currentLang) {
                    currentLang = lang
                    keyboard?.language = lang
                }
            }
        }

        keyboard?.showNumberRow = appSettings.showNumberRow
        keyboard?.arabicNumerals = appSettings.arabicNumerals
        keyboard?.refreshTheme(themedContext())
        setEmojiVisible(false)
        previewCard?.hideCard()
        toolbar?.clearMessage()

        if (isSensitiveField) {
            // §5/§3.5: لا اقتراحات ولا تعلم ولا قراءة حافظة في الحقول الحساسة
            toolbar?.setSuggestions(emptyList())
            toolbar?.setClipboardActionVisible(false)
        } else {
            serviceScope.launch { predictor.ensureLoaded() }
            // §3.2: قراءة الحافظة محلياً عند ظهور لوحة المفاتيح لعرض إجراء «رد ذكي»
            toolbar?.setClipboardActionVisible(getClipboardText().isNotBlank())
            val before = currentInputConnection
                ?.getTextBeforeCursor(60, 0)?.toString().orEmpty()
            updateSuggestions(before)
        }
    }

    override fun onStartInput(info: EditorInfo?, restarting: Boolean) {
        super.onStartInput(info, restarting)
        aiJob?.cancel()
        dismissPreview()
        closeTools()
        closeClips()
        closeVoice()
        isSensitiveField = InputHelper.isSensitiveField(info)
        pendingUndo = null
        currentTarget = null
        currentTask = null
        lastAiResult = null
        // تتبّع موضع المؤشر الأولي من معلومات الحقل
        if (info != null && info.initialSelStart >= 0 && info.initialSelEnd >= 0) {
            selStart = info.initialSelStart
            selEnd = info.initialSelEnd
        } else {
            selStart = 0
            selEnd = 0
        }
    }

    override fun onUpdateSelection(
        oldStart: Int, oldEnd: Int,
        newStart: Int, newEnd: Int,
        composingStart: Int, composingEnd: Int
    ) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, composingStart, composingEnd)
        // التتبّع دائماً وبغض النظر عن الحساسية (أساس القراءة_RANGE والتطبيق)
        selStart = newStart
        selEnd = newEnd
        if (isSensitiveField) return
        if (composingStart >= 0) return

        val textBefore = currentInputConnection
            ?.getTextBeforeCursor(60, 0)?.toString() ?: return

        // التعلم المحلي عند التزام كلمة بفاصل (§3.5)
        if (newEnd > oldEnd) {
            val lastChar = textBefore.lastOrNull()
            if (lastChar != null &&
                (lastChar.isWhitespace() || lastChar in ".,!?،؛؟…\n")
            ) {
                val words = textBefore.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
                val completed = words.lastOrNull { w -> w.any { it.isLetter() } }
                if (completed != null && System.currentTimeMillis() - lastLearnAt > 400) {
                    lastLearnAt = System.currentTimeMillis()
                    val prev = words.getOrNull(words.size - 2)
                    serviceScope.launch { predictor.learnCommitted(completed, prev) }
                }
            }
        }
        updateSuggestions(textBefore)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyKeyboardHeight(prefs.getKeyboardHeightDp(newConfig.orientation), persist = false)
        keyboard?.refreshTheme(themedContext())
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        aiJob?.cancel()
        dismissPreview()
        closeTools()
        closeClips()
        closeVoice()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        closeTools()
        closeClips()
        super.onWindowHidden()
        closeVoice()
    }

    override fun onDestroy() {
        appSettings.stopObserving(settingsListener)
        prefs.stopObservingHeight(settingsListener)
        clipboard.removePrimaryClipChangedListener(clipListener)
        serviceScope.cancel()
        closeVoice()
        super.onDestroy()
    }

    // ————————————————— الاقتراحات —————————————————

    private fun updateSuggestions(textBefore: String) {
        val start = InputHelper.wordStartBefore(textBefore)
        val currentWord = textBefore.substring(start)
        val prevWord = textBefore.substring(0, start)
            .trim().split(Regex("\\s+")).lastOrNull { it.isNotBlank() }

        suggestionJob?.cancel()
        suggestionJob = serviceScope.launch {
            val items = if (currentWord.isNotEmpty()) {
                predictor.suggestForPrefix(currentWord, MAX_SUGGESTIONS)
            } else if (prevWord != null) {
                predictor.suggestNextWord(prevWord, MAX_SUGGESTIONS - 1)
            } else {
                emptyList()
            }
            toolbar?.setSuggestions(items)
        }
    }

    /** إدراج اقتراح: استبدال الكلمة الحالية ثم مسافة (§3.5) */
    private fun commitSuggestion(suggestion: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(200, 0)?.toString() ?: return
        val start = InputHelper.wordStartBefore(before)
        ic.beginBatchEdit()
        try {
            ic.deleteSurroundingText(before.length - start, 0)
            ic.commitText(suggestion + " ", 1)
        } finally {
            ic.endBatchEdit()
        }
    }

    // ————————————————— أفعال لوحة المفاتيح —————————————————

    private fun handleKeyboardAction(action: KeyboardAction) {
        when (action) {
            KeyboardAction.BACKSPACE -> doBackspace()
            KeyboardAction.ENTER -> doEnter()
            KeyboardAction.SHIFT -> keyboard?.toggleShift()
            KeyboardAction.SWITCH_LANGUAGE -> {
                currentLang =
                    if (currentLang == Layouts.LANG_AR) Layouts.LANG_EN else Layouts.LANG_AR
                keyboard?.language = currentLang
                if (isSensitiveField) toolbar?.setClipboardActionVisible(false)
                else toolbar?.setClipboardActionVisible(getClipboardText().isNotBlank())
            }
            KeyboardAction.SWITCH_PAGE -> keyboard?.togglePage()
            KeyboardAction.EMOJI -> setEmojiVisible(!emojiVisible)
            KeyboardAction.MIC -> startVoiceInput()
        }
    }

    private fun doBackspace() {
        val ic = currentInputConnection ?: return
        if (selStart != selEnd) {
            // يوجد تحديد: مسح التحديد
            ic.commitText("", 1)
            return
        }
        val before = ic.getTextBeforeCursor(2, 0)?.toString()
        if (before.isNullOrEmpty()) return
        val deleteLen = if (before.length >= 2 &&
            Character.isSurrogatePair(before[before.length - 2], before[before.length - 1])
        ) 2 else 1
        ic.deleteSurroundingText(deleteLen, 0)
    }

    private fun doEnter() {
        val ic = currentInputConnection ?: return
        val action = (currentInputEditorInfo?.imeOptions ?: 0) and EditorInfo.IME_MASK_ACTION
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            ic.performEditorAction(action)
        } else {
            ic.commitText("\n", 1)
        }
    }

    private fun setEmojiVisible(visible: Boolean) {
        closeTools()
        closeClips()
        closeVoice()
        emojiVisible = visible
        keyboard?.visibility = if (visible) View.GONE else View.VISIBLE
        emojiPicker?.visibility = if (visible) View.VISIBLE else View.GONE
    }

    // ————————————————— الصوت (§3.11) —————————————————

    private fun closeVoice() {
        voiceHelper?.destroy()
        voicePanel?.let { keyboardContainer?.removeView(it) }
        voicePanel = null
    }

    private fun showVoicePanel() {
        val container = keyboardContainer ?: return
        val panel = android.view.LayoutInflater.from(container.context)
            .inflate(R.layout.voice_panel, container, false)
        panel.findViewById<View>(R.id.voice_close).setOnClickListener { closeVoice() }
        panel.findViewById<View>(R.id.voice_stop).setOnClickListener { voiceHelper?.stop() }
        panel.findViewById<View>(R.id.voice_delete).setOnClickListener { doBackspace() }
        panel.findViewById<View>(R.id.voice_options).setOnClickListener {
            closeVoice()
            startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        container.addView(panel)
        voicePanel = panel
    }

    private fun startVoiceInput() {
        closeTools()
        if (voicePanel != null) { closeVoice(); return }
        if (isSensitiveField) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }
        closeClips()
        // Use the native Google voice IME when installed and enabled by the user.
        val manager = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val google = manager.enabledInputMethodList.firstOrNull { ime ->
            ime.packageName in setOf("com.google.android.googlequicksearchbox", "com.google.android.tts") &&
                (0 until ime.subtypeCount).any { ime.getSubtypeAt(it).mode == "voice" }
        }
        if (google != null && android.os.Build.VERSION.SDK_INT >= 28) {
            try {
                switchInputMethod(google.id)
                return
            } catch (_: SecurityException) {
                // The system may have disabled the IME since enumeration.
            }
        }
        val granted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            // نشاط وسيط لطلب الإذن (§3.11) — الخدمات لا تملك startActivityForResult
            PermissionProxyActivity.request(this) { ok ->
                if (ok) startVoiceInput()
                else toolbar?.showMessage(getString(R.string.error_mic_denied), isError = true)
            }
            return
        }
        val helper = voiceHelper ?: return
        if (!helper.isAvailable()) {
            toolbar?.showMessage(getString(R.string.error_no_recognition), isError = true)
            return
        }
        showVoicePanel()
        helper.startListening(if (currentLang == Layouts.LANG_AR) "ar" else "en-US")
    }

    // ————————————————— الحافظة (§3.2 / §5) —————————————————

    private fun clipboardTexts(): List<String> {
        if (isSensitiveField) return emptyList()
        return try {
            val clip = clipboard.primaryClip ?: return emptyList()
            if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                return emptyList()
            }
            (0 until clip.itemCount).mapNotNull { clip.getItemAt(it).text?.toString() }
        } catch (_: SecurityException) {
            emptyList()
        }
    }

    private fun captureClip() {
        if (prefs.historyEnabled && !isSensitiveField) clipboardTexts().forEach(history::add)
    }

    private fun getClipboardText() = clipboardTexts().joinToString("\n")

    private fun closeClips() {
        clipPanel?.let { keyboardContainer?.removeView(it) }
        clipPanel = null
    }

    private fun openClips(search: String = "") {
        if (isSensitiveField) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }
        val container = keyboardContainer ?: return
        setEmojiVisible(false)
        captureClip()
        val panel = ClipPanel(container.context, history, prefs, ::captureClip, { text ->
            if (!isSensitiveField) currentInputConnection?.commitText(text, 1)
            closeClips()
        }, ::closeClips)
        panel.query = search
        clipPanel = panel
        container.addView(panel, FrameLayout.LayoutParams(-1, -1))
    }

    // ————————————————— مهام الذكاء الاصطناعي (§3.1–3.4) —————————————————

    private fun startAiTask(task: AiTask, previous: AiTarget? = null) {
        setEmojiVisible(false)
        if (isSensitiveField) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }

        val target: AiTarget = previous ?: if (task is AiTask.ReplyToClipboard &&
            selStart == selEnd && currentInputConnection?.getSelectedText(0).isNullOrEmpty()) {
            val clip = getClipboardText()
            if (clip.isBlank()) {
                toolbar?.showMessage(getString(R.string.error_no_clipboard), isError = true)
                return
            }
            AiTarget(aiInput = clip, fieldText = clip, start = -1, end = -1, hadSelection = false)
        } else {
            captureTarget() ?: run {
                toolbar?.showMessage("لا يوجد نص للمعالجة.", isError = true)
                return
            }
        }

        if (target.aiInput.length > AiProvider.MAX_INPUT_CHARS) {
            toolbar?.showMessage("حدّد نصاً أقصر من ٦٠٠٠ حرف لتجنب اقتطاعه.", true)
            return
        }
        currentTarget = target
        currentTask = task
        pendingUndo = null
        lastAiResult = null
        previewCard?.hideCard()
        toolbar?.showMessage(getString(R.string.generating), autoHideMs = 0)

        aiJob?.cancel()
        aiJob = serviceScope.launch {
            aiProvider.run(task, target.aiInput).fold(
                onSuccess = { result ->
                    lastAiResult = result
                    toolbar?.clearMessage()
                    previewCard?.showReady(target.fieldText, result)
                },
                onFailure = { err ->
                    toolbar?.showMessage(
                        err.message ?: "حدث خطأ غير متوقع",
                        isError = true
                    )
                }
            )
        }
    }

    /** جمع النص المستهدف مع حفظ حدود النطاق (§3.1 + §9) */
    private fun captureTarget(): AiTarget? {
        val ic = currentInputConnection ?: return null
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty() || selStart != selEnd) {
            if (selected.isNullOrBlank()) return null
            if (min(selStart, selEnd) < 0 || max(selStart, selEnd) - min(selStart, selEnd) != selected.length) {
                val snapshot = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0) ?: return null
                if (snapshot.startOffset < 0 || min(snapshot.selectionStart, snapshot.selectionEnd) < 0 ||
                    kotlin.math.abs(snapshot.selectionEnd - snapshot.selectionStart) != selected.length) return null
                selStart = snapshot.startOffset + snapshot.selectionStart
                selEnd = snapshot.startOffset + snapshot.selectionEnd
            }
            return AiTarget(
                aiInput = selected,
                fieldText = selected,
                start = min(selStart, selEnd),
                end = max(selStart, selEnd),
                hadSelection = true
            )
        }

        val before = ic.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(InputHelper.CONTEXT_MAX, 0)?.toString().orEmpty()
        if (before.isBlank() && after.isBlank()) return null

        val cursor = selEnd.coerceAtLeast(0)
        val start = (cursor - before.length).coerceAtLeast(0)
        val end = cursor + after.length

        val aiInput = before + after

        return AiTarget(
            aiInput = aiInput,
            fieldText = before + after,
            start = start,
            end = end,
            hadSelection = false
        )
    }

    /**
     * قراءة نطاق مطلق من الحقل عبر نص ما قبل/بعد المؤشر المتتبَّع
     * (بديل getText المفقود من واجهة InputConnection) — يعيد null عند تعذّر القراءة.
     */
    private fun readFieldRange(start: Int, end: Int): String? {
        val ic = currentInputConnection ?: return null
        return EditorRange.read(start, end, selStart, selEnd, ic.getSelectedText(0)?.toString(),
            { ic.getTextBeforeCursor(it, 0)?.toString() },
            { ic.getTextAfterCursor(it, 0)?.toString() })
    }

    /** تطبيق النتيجة مع حفظ نطاق التراجع (§3.1 / §9) */
    private fun applyAiResult() {
        val target = currentTarget ?: return
        val newText = lastAiResult ?: return
        val ic = currentInputConnection ?: return

        ic.beginBatchEdit()
        try {
            if (target.start >= 0 && target.end > target.start) {
                val selected = ic.getSelectedText(0)?.toString()
                val liveSelection = target.hadSelection && selected == target.fieldText &&
                    min(selStart, selEnd) == target.start && max(selStart, selEnd) == target.end
                if (target.hadSelection && !liveSelection ||
                    !target.hadSelection && readFieldRange(target.start, target.end) != target.fieldText) {
                    toolbar?.showMessage("تغيّر النص أو التحديد. أعد تحديد النص الأصلي أو انسخ النتيجة.", true)
                    return
                }
                if ((!liveSelection && !ic.setSelection(target.start, target.end)) || !ic.commitText(newText, 1)) {
                    toolbar?.showMessage("رفض المحرّر الاستبدال. يمكنك نسخ النتيجة.", true)
                    return
                }
                val newCursor = target.start + newText.length
                ic.setSelection(newCursor, newCursor)
                selStart = newCursor
                selEnd = newCursor
                pendingUndo = PendingUndo(
                    original = target.fieldText,
                    start = target.start,
                    inserted = newText
                )
            } else {
                // رد الحافظة: إدراج عند المؤشر دون استبدال
                val cursor = selEnd.coerceAtLeast(0)
                if (selStart != selEnd || !ic.getSelectedText(0).isNullOrEmpty() || !ic.commitText(newText, 1)) {
                    toolbar?.showMessage("ضع المؤشر في موضع الإدراج ثم أعد المحاولة.", true)
                    return
                }
                selStart = cursor + newText.length
                selEnd = selStart
                pendingUndo = PendingUndo(original = "", start = cursor, inserted = newText)
            }
        } finally {
            ic.endBatchEdit()
        }

        // Regenerate from the same original input, but replace the last inserted result.
        pendingUndo?.let { undo ->
            currentTarget = target.copy(fieldText = newText, start = undo.start,
                end = undo.start + newText.length, hadSelection = false)
        }
        previewCard?.showApplied(target.fieldText, newText)
        toolbar?.clearMessage()
    }

    /** التراجع: يُعيد النص الأصلي فقط إذا كان ما استبدلناه ما زال موجوداً (§9) */
    private fun undoAiReplacement() {
        val undo = pendingUndo ?: run {
            previewCard?.hideCard()
            return
        }
        val ic = currentInputConnection ?: return
        val insertedLen = undo.inserted.length

        ic.beginBatchEdit()
        try {
            val current = if (insertedLen > 0) {
                readFieldRange(undo.start, undo.start + insertedLen)
            } else ""
            if (current != undo.inserted) {
                toolbar?.showMessage("تعذر التراجع: تغيّر النص بعد التطبيق.", isError = true)
                return
            }
            if (!ic.setSelection(undo.start, undo.start + insertedLen) || !ic.commitText(undo.original, 1)) {
                toolbar?.showMessage("رفض المحرّر التراجع.", true)
                return
            }
            val newCursor = undo.start + undo.original.length
            ic.setSelection(newCursor, newCursor)
            selStart = newCursor
            selEnd = newCursor
        } finally {
            ic.endBatchEdit()
        }
        pendingUndo = null
        previewCard?.hideCard()
        toolbar?.clearMessage()
    }

    private fun dismissPreview() {
        previewCard?.hideCard()
        currentTarget = null
        currentTask = null
        lastAiResult = null
        toolbar?.clearMessage()
    }

    companion object {
        private const val MAX_SUGGESTIONS = 4
    }
}
