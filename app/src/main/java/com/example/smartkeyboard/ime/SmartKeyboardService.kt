package com.example.smartkeyboard.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.util.TypedValue
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.emoji2.emojipicker.EmojiPickerView
import androidx.emoji2.text.EmojiCompat
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.AiProvider
import com.example.smartkeyboard.ai.AiTask
import com.example.smartkeyboard.ai.AiTool
import com.example.smartkeyboard.ai.TRANSLATE_LANGUAGES
import com.example.smartkeyboard.ai.TONE_PRESETS
import com.example.smartkeyboard.toolbar.ToolPanel
import com.example.smartkeyboard.toolbar.ToolPanel.Action
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.KeyboardDataEvents
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.dictionary.ArabicNormalizer
import com.example.smartkeyboard.dictionary.LocalPredictor
import com.example.smartkeyboard.keyboard.KeyboardAction
import com.example.smartkeyboard.keyboard.KeyboardView
import com.example.smartkeyboard.keyboard.Layouts
import com.example.smartkeyboard.toolbar.AiPreviewCard
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import com.example.smartkeyboard.toolbar.PanelNavigation
import com.example.smartkeyboard.ui.PermissionProxyActivity
import com.example.smartkeyboard.voice.VoiceHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import java.util.Locale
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
    private val clipboardChipPolicy = ClipboardChipPolicy()
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        clipboardChipPolicy.onNewClipboardItem()
        captureClip()
        updateClipboardChip()
    }
    private lateinit var prefs: SecurePrefs
    private lateinit var appSettings: AppSettings
    private lateinit var aiProvider: AiProvider
    private lateinit var predictor: LocalPredictor
    private var voicePanel: View? = null
    private var voiceHelper: VoiceHelper? = null
    private var voiceStatusView: TextView? = null
    private var voiceComposingActive = false

    private var toolbar: SuggestionToolbar? = null
    private var keyboard: KeyboardView? = null
    private var keyboardContainer: FrameLayout? = null
    private var dragLayer: FrameLayout? = null
    private var stripActionIds: MutableList<String> = mutableListOf()
    private var toolsActionIds: MutableList<String> = mutableListOf()
    private val stripButtons: MutableList<View> = mutableListOf()
    private var dragGhost: View? = null
    private var dragActionId: String? = null
    private var dragHighlightSlot: Int = -1
    /** Tool held in tap-to-swap selection; tapping a strip slot swaps with it. */
    private var pendingSwapToolId: String? = null
    private var configuredKeyboardHeightDp: Int? = null
    private var emojiPicker: EmojiPickerView? = null
    private var emojiPickerContainer: FrameLayout? = null
    private var emojiPickerCreationPending = false
    private var emojiPanel: View? = null
    private var lastEmojiPickerWidth = -1
    private var lastEmojiPickerHeight = -1
    private var previewCard: AiPreviewCard? = null

    private var editorPolicy = InputHelper.Policy()
    private var currentEditorInfo: EditorInfo? = null
    private var inputViewActive = false
    private var inputGeneration = 0L
    private var currentLang: String = Layouts.LANG_AR
    private var currentLocale: Locale = Locale.forLanguageTag(currentLang)
    private var emojiVisible = false
    private var lastLearnedWord: String? = null
    private var suggestionJob: Job? = null
    private var aiJob: Job? = null
    private var autoProofJob: Job? = null
    private var aiRequestId = 0L
    private var currentAiAutomatic = false
    private var lastSuggestions: List<String> = emptyList()
    private var currentPrefix: String? = null
    private var lastAutoProofKey: String? = null
    private var autoProofSuppressed = false
    private var pendingAutoProof: AutoProofRequest? = null

    private val isSensitiveField: Boolean
        get() = editorPolicy.sensitive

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
        val hadSelection: Boolean,
        val session: Long,
        val cursor: Int? = null
    )

    private data class PendingUndo(
        val original: String,
        val start: Int,
        val inserted: String,
        val session: Long
    )

    private data class AutoProofRequest(
        val session: Long,
        val start: Int,
        val end: Int,
        val text: String
    )

    private var currentTarget: AiTarget? = null
    private var currentTask: AiTask? = null
    private var pendingUndo: PendingUndo? = null
    private var lastAiResult: String? = null

    private val settingsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "h_port", "h_land" -> applyKeyboardHeight(
                prefs.getKeyboardHeightDp(resources.configuration.orientation), false
            )
            "haptics" -> keyboard?.isHapticFeedbackEnabled = appSettings.haptics
            "key_press_animation", "key_press_release_ms" -> {
                keyboard?.keyPressAnimationEnabled = appSettings.keyPressAnimationEnabled
                keyboard?.keyPressReleaseDurationMs = appSettings.keyPressReleaseDurationMs
            }
            "show_number_row" -> keyboard?.showNumberRow = appSettings.showNumberRow
            "arabic_numerals" -> keyboard?.arabicNumerals = appSettings.arabicNumerals
            "theme_mode" -> if (keyboard != null) setInputView(onCreateInputView())
            "learning_enabled", "suggestions_enabled" -> {
                updateEditorPolicy(currentEditorInfo)
                refreshSuggestions()
            }
            "ai_tools_enabled" -> {
                updateAiState()
                if (!appSettings.aiToolsEnabled) {
                    aiJob?.cancel()
                    autoProofJob?.cancel()
                }
            }
            "clipboard_quick_action_enabled" -> updateClipboardChip()
            "auto_proofread" -> {
                if (!appSettings.autoProofreadEnabled) {
                    autoProofJob?.cancel()
                    autoProofJob = null
                    lastAutoProofKey = null
                }
                updateAiState()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = SecurePrefs(this)
        appSettings = AppSettings(this)
        aiProvider = AiProvider(prefs)
        predictor = LocalPredictor(this)
        history = ClipHistory(serviceScope, prefs)
        history.onChange = { clipPanel?.render() }
        serviceScope.launch {
            KeyboardDataEvents.dataChanged.collect {
                try {
                    predictor.reload()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Suggestions fail closed; ordinary typing and deletion remain available.
                }
                updateEditorPolicy(currentEditorInfo)
                refreshSuggestions()
                updateAiState()
                updateClipboardChip()
            }
        }
        serviceScope.launch {
            KeyboardDataEvents.dataChanged.collect {
                try {
                    history.reload()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                    // Keep the last consistent in-memory snapshot if a reload fails.
                }
            }
        }
        appSettings.observe(settingsListener)
        prefs.observeHeight(settingsListener)
        clipboard.addPrimaryClipChangedListener(clipListener)
        voiceHelper = VoiceHelper(this, object : VoiceHelper.Listener {
            override fun onVoicePartial(text: String) {
                showVoicePartial(text)
            }

            override fun onVoiceResult(text: String) {
                val handledByComposing = commitVoiceComposingFinal(text)
                closeVoice()
                if (handledByComposing) {
                    keyboard?.onCharacterCommitted()
                    dismissClipboardChip()
                    refreshSuggestions()
                } else if (inputViewActive && !isSensitiveField) {
                    commitKeyText(text.trim(), triggerAutoProof = false)
                }
            }

            override fun onVoiceError(messageKey: String) {
                finishVoiceComposing()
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
        dragLayer = view.findViewById(R.id.drag_layer)
        val pickerContainer: FrameLayout = view.findViewById(R.id.emoji_picker_container)
        val emojiPanelView: View = view.findViewById(R.id.emoji_panel)
        val card: AiPreviewCard = view.findViewById(R.id.preview_card)

        closeTools()
        closeClips()
        closeVoice()
        toolbar = tb
        keyboard = kv
        keyboardContainer = cont
        emojiPicker = null
        emojiPickerContainer = pickerContainer
        emojiPanel = emojiPanelView
        lastEmojiPickerWidth = -1
        lastEmojiPickerHeight = -1
        PanelNavigation.bind(
            emojiPanelView,
            getString(R.string.emoji_panel_title),
            onBack = { setEmojiVisible(false) }
        )
        previewCard = card
        card.onVisibilityChanged = { updateSuggestionStripVisibility() }

        kv.isHapticFeedbackEnabled = appSettings.haptics
        kv.keyPressAnimationEnabled = appSettings.keyPressAnimationEnabled
        kv.keyPressReleaseDurationMs = appSettings.keyPressReleaseDurationMs
        kv.language = currentLang
        kv.setKeyboardLocale(currentLocale)
        kv.showNumberRow = appSettings.showNumberRow
        appSettings.arabicNumerals = currentLang == Layouts.LANG_AR
        kv.arabicNumerals = currentLang == Layouts.LANG_AR
        kv.refreshTheme(themed)
        updateEnterKey(currentEditorInfo)

        kv.onKeyOutput = { out -> commitKeyText(out) }
        kv.onAction = { action -> handleKeyboardAction(action) }
        val resizeHandle: com.example.smartkeyboard.toolbar.KeyboardResizeHandle =
            tb.findViewById(R.id.keyboard_resize_handle)
        resizeHandle.readHeightDp = { resolvedConfiguredHeightDp() }
        resizeHandle.onHeightChanged = ::applyKeyboardHeight

        bindTools(tb)
        tb.onSuggestionSelected = { s -> commitSuggestion(s) }
        tb.onOpenAi = { showAiTools() }
        tb.onClipboardAction = { pasteClipboard() }
        tb.onClipboardDismiss = { dismissClipboardChip() }
        tb.onClipboardAiAction = { startAiTask(AiTask.ReplyToClipboard) }

        card.onApply = { applyAiResult() }
        card.onUndo = { undoAiReplacement() }
        card.onCancel = { dismissPreview() }
        card.onCopy = { lastAiResult?.let { copyText(it) } }
        card.onRegenerate = { currentTask?.let { startAiTask(it, currentTarget) } }

        applyKeyboardHeight(
            prefs.getKeyboardHeightDp(resources.configuration.orientation),
            persist = false
        )
        ensureEmojiPicker()
        setEmojiVisible(false)
        updateEditorPolicy(currentEditorInfo)
        updateAiState()
        updateClipboardChip()
        return view
    }

    private fun copyText(text: String?) {
        if (!inputViewActive) return
        if (isSensitiveField || text.isNullOrEmpty()) {
            toolbar?.showMessage(if (isSensitiveField) getString(R.string.error_sensitive_field) else "حدّد نصاً لنسخه.", true)
            return
        }
        try {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("text", text))
            // A copy confirmation must not replace the suggestions or the new quick-paste chip.
            toolbar?.showCopyConfirmation()
        } catch (_: RuntimeException) {
            toolbar?.showMessage("تعذر النسخ إلى حافظة النظام.", true)
        }
    }

    private fun updateSuggestionStripVisibility() {
        // The app's own setup/settings text fields are not the typing surface; avoid showing
        // keyboard suggestions and quick actions over those screens while the IME stays open.
        val editingInsideKeyboardApp = currentEditorInfo?.packageName == packageName
        val otherPanelOpen = emojiVisible || clipPanel != null ||
            voicePanel != null || previewCard?.visibility == View.VISIBLE
        when {
            editingInsideKeyboardApp || otherPanelOpen -> toolbar?.setSuggestionStripVisible(false)
            tools != null -> toolbar?.setIconsOnlyVisible()
            else -> toolbar?.setSuggestionStripVisible(true)
        }
        applyKeyboardContainerHeight()
    }

    private fun closeTools() {
        setPendingSwap(null)
        tools?.let { keyboardContainer?.removeView(it) }
        tools = null
        updateSuggestionStripVisibility()
    }

    private fun showPanel(title: String, columns: Int, actions: List<Action>, back: () -> Unit = ::closeTools) {
        val container = keyboardContainer ?: return
        dismissClipboardChip()
        setEmojiVisible(false)
        closeTools()
        val items = actions.map { action ->
            // Toggle actions (refresh != null) keep the panel open and re-render
            // it in place; every other action closes the panel first, as before.
            if (action.refresh != null) action
            else action.copy(run = { closeTools(); action.run() })
        }
        val panel = ToolPanel(container.context, title, columns, items, back)
        panel.onActionDragStart = { action, source -> startToolDrag(action, source) }
        panel.onActionDragMove = { rawX, rawY -> moveToolDrag(rawX, rawY) }
        panel.onActionDragEnd = { endToolDrag() }
        panel.onActionDragCancel = { cancelToolDrag() }
        panel.onActionSelectionTap = { action -> handleSelectionTap(action) }
        tools = panel
        container.addView(panel, FrameLayout.LayoutParams(-1, -1))
        updateSuggestionStripVisibility()
    }

    private fun showAiTools() {
        if (!canUseAi(automatic = false)) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }
        showPanel("أدوات الذكاء الاصطناعي", 3, AiTool.entries.map { tool ->
            val icon = when (tool) {
                AiTool.TRANSLATE -> R.drawable.dataapp_ic_translation
                AiTool.REPLY -> R.drawable.dataapp_ic_reply
                AiTool.CLIPBOARD_REPLY -> R.drawable.dataapp_ic_clipboard
                AiTool.PROOFREAD -> R.drawable.dataapp_ic_proofread
                AiTool.PARAPHRASE -> R.drawable.dataapp_ic_improve
                AiTool.SHORTEN -> R.drawable.dataapp_ic_improve
                AiTool.LENGTHEN -> R.drawable.dataapp_ic_continue_writing
                AiTool.ENRICH -> R.drawable.dataapp_ic_improve
                AiTool.TONE -> R.drawable.dataapp_ic_tone
            }
            val detail = when (tool) {
                AiTool.TRANSLATE -> "ترجم النص إلى لغة أخرى"
                AiTool.REPLY -> "اكتب ردًا على النص المحدد"
                AiTool.CLIPBOARD_REPLY -> "رد صريح على النص المنسوخ"
                AiTool.PROOFREAD -> "راجع الإملاء والنحو وعلامات الترقيم"
                AiTool.PARAPHRASE -> "أعد الصياغة مع حفظ المعنى"
                AiTool.SHORTEN -> "اختصر النص دون فقدان الفكرة"
                AiTool.LENGTHEN -> "وسّع النص بتفاصيل من المصدر"
                AiTool.ENRICH -> "حسّن الوضوح والأسلوب"
                AiTool.TONE -> "اختر نبرة الكتابة"
            }
            Action(
                symbol = tool.title.take(1),
                label = tool.title,
                run = {
                    when (tool) {
                        AiTool.TRANSLATE -> showLanguages()
                        AiTool.TONE -> showTones()
                        else -> startAiTask(tool.toTask())
                    }
                },
                icon = icon,
                detail = detail
            )
        })
    }

    private fun showLanguages() {
        if (!canUseAi(automatic = false)) return
        showPanel("اختر لغة الترجمة", 3, TRANSLATE_LANGUAGES.map { (code, language) ->
            Action(
                symbol = code,
                label = language,
                run = { startAiTask(AiTask.Translate(language)) },
                detail = "الترجمة إلى $language"
            )
        }, back = ::showAiTools)
    }

    private fun showTones() {
        if (!canUseAi(automatic = false)) return
        showPanel("اختر النبرة", 2, TONE_PRESETS.map { (label, prompt) ->
            Action(
                symbol = "◐",
                label = label,
                run = { startAiTask(AiTask.ChangeTone(prompt)) },
                icon = R.drawable.ic_kb_tone,
                detail = prompt
            )
        }, back = ::showAiTools)
    }

    private data class ToolDef(
        val id: String,
        val symbol: String,
        val label: String,
        val icon: Int?,
        val detail: String,
        val group: String,
        val selected: (() -> Boolean?)? = null,
        val toggle: Boolean = false,
        val stripRun: (() -> Unit)? = null,
        /** Last so trailing-lambda entries bind here. */
        val run: () -> Unit = {}
    )

    private fun editContextMenu(action: Int) {
        if (!inputViewActive) return
        if (isSensitiveField && action != android.R.id.paste) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }
        autoProofSuppressed = true
        autoProofJob?.cancel()
        if (currentInputConnection?.performContextMenuAction(action) != true) {
            toolbar?.showMessage("المحرّر لا يدعم هذا الإجراء", isError = true)
        }
    }

    private fun copySelectedText() {
        if (isSensitiveField) {
            copyText(null)
            return
        }
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty()) copyText(selected)
        else if (selStart != selEnd) editContextMenu(android.R.id.copy)
        else toolbar?.showMessage("حدّد نصاً لنسخه.", isError = true)
    }

    /** Master registry: every swappable action lives either in the top strip or in the tools list. */
    private fun buildToolRegistry(): Map<String, ToolDef> = linkedMapOf(
        "tools" to ToolDef(
            "tools", "⊞", "أدوات لوحة المفاتيح", R.drawable.dataapp_ic_keyboard_settings,
            "قائمة أدوات الكيبورد بالكامل", "عام",
            run = { /* already closed by the panel wrapper; stripRun toggles */ },
            stripRun = { if (tools == null) openTools() else closeTools() }
        ),
        "settings" to ToolDef(
            "settings", "⚙", "الإعدادات", R.drawable.dataapp_ic_keyboard_settings,
            "النسخ الاحتياطي والقاموس والتفضيلات", "عام"
        ) {
            startActivity(Intent(this, com.example.smartkeyboard.ui.SettingsActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        },
        "translate" to ToolDef(
            "translate", "文", "ترجمة", R.drawable.dataapp_ic_translation,
            "اختر لغة الهدف وترجم النص", "الكتابة والذكاء", run = ::showLanguages
        ),
        "ai" to ToolDef(
            "ai", "AI", "ذكاء اصطناعي", R.drawable.dataapp_ic_robot_keyboard,
            "الرد وإعادة الصياغة والاختصار وأدوات الكتابة", "الكتابة والذكاء", run = ::showAiTools
        ),
        "proof" to ToolDef(
            "proof", "✓", "تدقيق", R.drawable.dataapp_toolbar_proofread,
            "راجع النص مع معاينة قبل التطبيق", "الكتابة والذكاء"
        ) { startAiTask(AiTask.Proofread) },
        "select_all" to ToolDef(
            "select_all", "▣", "تحديد الكل", R.drawable.dataapp_ic_select_all,
            "تحديد نص المحرر", "تحرير النص"
        ) { editContextMenu(android.R.id.selectAll) },
        "cut" to ToolDef(
            "cut", "✂", "قص", R.drawable.dataapp_ic_cut,
            "قص النص المحدد إلى الحافظة", "تحرير النص"
        ) { editContextMenu(android.R.id.cut) },
        "undo" to ToolDef(
            "undo", "↶", "تراجع", R.drawable.dataapp_ic_undo,
            "التراجع عن آخر تعديل", "تحرير النص"
        ) { editContextMenu(android.R.id.undo) },
        "redo" to ToolDef(
            "redo", "↷", "إعادة", R.drawable.dataapp_ic_redo,
            "إعادة آخر تعديل متراجع عنه", "تحرير النص"
        ) { editContextMenu(android.R.id.redo) },
        "copy" to ToolDef(
            "copy", "⧉", "نسخ", R.drawable.dataapp_toolbar_copy,
            "نسخ النص المحدد", "تحرير النص", run = ::copySelectedText
        ),
        "paste" to ToolDef(
            "paste", "▤", "الحافظة", R.drawable.dataapp_toolbar_clipboard,
            "النص الحالي والسجل والمثبّتات", "اللوحة والحافظة"
        ) {
            if (clipPanel == null) {
                closeTools()
                openClips()
            } else {
                closeClips()
            }
        },
        "emoji" to ToolDef(
            "emoji", "☺", "رموز تعبيرية", R.drawable.dataapp_toolbar_emoji,
            "التصنيفات والأخيرة وألوان البشرة", "اللوحة والحافظة",
            run = { setEmojiVisible(true) },
            stripRun = { setEmojiVisible(!emojiVisible) }
        ),
        "voice" to ToolDef(
            "voice", "◉", "إملاء صوتي", R.drawable.dataapp_toolbar_voice,
            "إدخال النص بالميكروفون", "اللوحة والحافظة", run = ::startVoiceInput
        ),
        "language" to ToolDef(
            "language", "ع", "تبديل اللغة", R.drawable.dataapp_toolbar_language,
            "التبديل بين العربية والإنجليزية", "اللوحة والحافظة"
        ) { handleKeyboardAction(KeyboardAction.SWITCH_LANGUAGE) },
        "number_row" to ToolDef(
            "number_row", "123", "صف الأرقام", null,
            "إظهار الأرقام أعلى الحروف", "إعدادات سريعة",
            selected = { appSettings.showNumberRow }, toggle = true
        ) { appSettings.showNumberRow = !appSettings.showNumberRow },
        "numerals" to ToolDef(
            "numerals", if (appSettings.arabicNumerals) "١٢٣" else "123", "نسق الأرقام", null,
            if (appSettings.arabicNumerals) "الآن: الأرقام العربية ١٢٣" else "الآن: الأرقام الإنجليزية 123",
            "إعدادات سريعة",
            selected = { appSettings.arabicNumerals }, toggle = true
        ) { appSettings.arabicNumerals = !appSettings.arabicNumerals },
        "haptics" to ToolDef(
            "haptics", "≋", "اهتزاز", R.drawable.ic_kb_haptics, "اهتزاز عند الضغط",
            "إعدادات سريعة", selected = { appSettings.haptics }, toggle = true
        ) { appSettings.haptics = !appSettings.haptics },
        "learning" to ToolDef(
            "learning", "ع", "التعلم المحلي", R.drawable.ic_kb_learning,
            "حفظ الكلمات على الجهاز", "إعدادات سريعة",
            selected = { appSettings.learningEnabled }, toggle = true
        ) { appSettings.learningEnabled = !appSettings.learningEnabled },
        "suggestions" to ToolDef(
            "suggestions", "✦", "الاقتراحات", R.drawable.ic_kb_suggestions,
            "اقتراح الكلمات أثناء الكتابة", "إعدادات سريعة",
            selected = { appSettings.suggestionsEnabled }, toggle = true
        ) { appSettings.suggestionsEnabled = !appSettings.suggestionsEnabled },
        "ai_enabled" to ToolDef(
            "ai_enabled", "AI", "أدوات AI", R.drawable.ic_kb_ai,
            "السماح بإجراءات الذكاء الاصطناعي", "إعدادات سريعة",
            selected = { appSettings.aiToolsEnabled }, toggle = true
        ) { appSettings.aiToolsEnabled = !appSettings.aiToolsEnabled },
        "clipboard_quick" to ToolDef(
            "clipboard_quick", "▤", "اللصق السريع", R.drawable.ic_kb_paste,
            "إظهار شريحة بعد نسخ نص جديد", "إعدادات سريعة",
            selected = { appSettings.clipboardQuickActionEnabled }, toggle = true
        ) { appSettings.clipboardQuickActionEnabled = !appSettings.clipboardQuickActionEnabled },
        "auto_proofread" to ToolDef(
            "auto_proofread", "✓", "التدقيق التلقائي", R.drawable.ic_kb_proof,
            "التدقيق بعد علامة الترقيم", "إعدادات سريعة",
            selected = { appSettings.autoProofreadEnabled }, toggle = true
        ) { appSettings.autoProofreadEnabled = !appSettings.autoProofreadEnabled }
    )

    private fun keyboardToolActions(): List<Action> {
        val registry = buildToolRegistry()
        return toolsActionIds.mapNotNull { registry[it] }.map { def ->
            Action(
                symbol = def.symbol, label = def.label, run = def.run, icon = def.icon,
                detail = def.detail, group = def.group,
                selected = def.selected?.invoke(),
                refresh = if (def.toggle) ({ keyboardToolActions() }) else null,
                id = def.id
            )
        }
    }

    private fun openTools() {
        showPanel("أدوات لوحة المفاتيح", 4, keyboardToolActions())
    }

    private fun loadActionOrders() {
        val known = buildToolRegistry().keys
        val strip = appSettings.stripActionOrder
            .filter { it in known }.distinct().take(8).toMutableList()
        val tools = appSettings.toolsActionOrder
            .filter { it in known && it !in strip }.distinct().toMutableList()
        for (id in AppSettings.DEFAULT_STRIP_ORDER.split(",")) {
            if (strip.size >= 8) break
            if (id in known && id !in strip && id !in tools) strip.add(id)
        }
        for (id in AppSettings.DEFAULT_TOOLS_ORDER.split(",")) {
            if (id in known && id !in strip && id !in tools) tools.add(id)
        }
        while (strip.size < 8 && tools.isNotEmpty()) {
            strip.add(tools.removeAt(0))
        }
        for (id in known) {
            if (id !in strip && id !in tools) tools.add(id)
        }
        stripActionIds = strip
        toolsActionIds = tools
    }

    private fun persistActionOrders() {
        appSettings.stripActionOrder = stripActionIds.toList()
        appSettings.toolsActionOrder = toolsActionIds.toList()
    }

    private fun applySlotChrome(view: View) {
        val value = TypedValue()
        if (theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)) {
            view.foreground = ContextCompat.getDrawable(this, value.resourceId)
        }
    }

    /** A strip slot view: identical circle, padding and press foreground for every action. */
    private fun makeStripSlotView(def: ToolDef): View {
        val density = resources.displayMetrics.density
        val pad = (6 * density).toInt()
        return if (def.icon != null) {
            ImageButton(this).apply {
                setImageResource(def.icon)
                // Uniform white glyphs: several strip icons are blue/gray on
                // the blue circle (language, proofread, settings strokes) and
                // were effectively invisible without the old XML white tint.
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(R.drawable.tool_circle)
                applySlotChrome(this)
                contentDescription = def.label
            }
        } else {
            TextView(this).apply {
                text = def.symbol
                textSize = 14f
                setTypeface(typeface, Typeface.BOLD)
                gravity = Gravity.CENTER
                setTextColor(Color.WHITE)
                val textPad = (4 * density).toInt()
                setPadding(textPad, textPad, textPad, textPad)
                setBackgroundResource(R.drawable.tool_circle)
                applySlotChrome(this)
                contentDescription = def.label
            }
        }
    }

    private fun renderStripButtons() {
        val bar = toolbar ?: return
        val row = bar.findViewById<ViewGroup>(R.id.tools_row) ?: return
        val registry = buildToolRegistry()
        row.removeAllViews()
        stripButtons.clear()
        stripActionIds.forEach { id ->
            val def = registry[id] ?: return@forEach
            val slot = makeStripSlotView(def)
            slot.layoutParams = LinearLayout.LayoutParams(0, -1, 1f)
            slot.setOnClickListener { performStripAction(def.id) }
            slot.setOnLongClickListener { performStripLongClick(def.id) }
            row.addView(slot)
            stripButtons.add(slot)
        }
    }

    private fun performStripAction(id: String) {
        val pending = pendingSwapToolId
        if (pending != null) {
            val slot = stripActionIds.indexOf(id)
            setPendingSwap(null)
            if (slot >= 0) swapStripWithTool(pending, slot)
            return
        }
        val def = buildToolRegistry()[id] ?: return
        (def.stripRun ?: def.run).invoke()
    }

    /** Tap-to-swap selection state: highlighted tool cell + glowing strip slots. */
    private fun setPendingSwap(id: String?) {
        pendingSwapToolId = id
        tools?.setSelectedActionId(id)
        refreshStripPendingChrome()
    }

    private fun refreshStripPendingChrome() {
        val accent = ContextCompat.getColor(this, R.color.kb_accent)
        val glow = android.graphics.drawable.ColorDrawable(
            Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent))
        )
        stripButtons.forEach { button ->
            if (pendingSwapToolId != null) button.foreground = glow else applySlotChrome(button)
        }
    }

    /** While a tool is selected, tapping tools moves/clears the selection instead of running them. */
    private fun handleSelectionTap(action: Action) {
        val id = action.id ?: return
        setPendingSwap(if (id == pendingSwapToolId) null else id)
    }

    private fun performStripLongClick(id: String): Boolean = when (id) {
        "paste" -> {
            editContextMenu(android.R.id.paste)
            true
        }
        "language" -> {
            showLanguages()
            true
        }
        else -> false
    }

    /** Swaps a tools-list action with the strip slot it was dropped on (persisted). */
    private fun swapStripWithTool(toolId: String, slotIndex: Int) {
        val toolIndex = toolsActionIds.indexOf(toolId)
        if (toolIndex < 0 || slotIndex !in stripActionIds.indices) return
        val displaced = stripActionIds[slotIndex]
        if (displaced == toolId) return
        stripActionIds[slotIndex] = toolId
        toolsActionIds[toolIndex] = displaced
        persistActionOrders()
        renderStripButtons()
        tools?.setActions(keyboardToolActions())
        updateAiState()
    }

    private fun startToolDrag(action: Action, source: View) {
        val id = action.id ?: return
        // Guarantee the strip is laid out and visible as the drop target.
        updateSuggestionStripVisibility()
        val def = buildToolRegistry()[id] ?: return
        cleanupToolDrag()
        dragActionId = id
        val size = (48 * resources.displayMetrics.density).toInt()
        val ghost = makeStripSlotView(def)
        ghost.layoutParams = FrameLayout.LayoutParams(size, size)
        dragLayer?.addView(ghost)
        dragGhost = ghost
        val location = IntArray(2)
        source.getLocationOnScreen(location)
        moveToolDrag(location[0] + source.width / 2f, location[1] + source.height / 2f)
    }

    private fun moveToolDrag(rawX: Float, rawY: Float) {
        val ghost = dragGhost
        val layer = dragLayer
        if (ghost != null && layer != null) {
            val location = IntArray(2)
            layer.getLocationOnScreen(location)
            ghost.translationX = rawX - location[0] - ghost.layoutParams.width / 2f
            ghost.translationY = rawY - location[1] - ghost.layoutParams.height / 2f
        }
        var hit = -1
        val dropPad = (8 * resources.displayMetrics.density).toInt()
        stripButtons.forEachIndexed { index, button ->
            val rect = Rect()
            if (button.getGlobalVisibleRect(rect)) {
                rect.inset(-dropPad, -dropPad)
                if (rect.contains(rawX.toInt(), rawY.toInt())) hit = index
            }
        }
        if (hit != dragHighlightSlot) {
            stripButtons.forEachIndexed { index, button ->
                val scale = if (index == hit) 1.18f else 1f
                button.scaleX = scale
                button.scaleY = scale
            }
            dragHighlightSlot = hit
        }
    }

    private fun endToolDrag() {
        val toolId = dragActionId
        val slot = dragHighlightSlot
        cleanupToolDrag()
        if (toolId != null && slot in stripActionIds.indices) {
            setPendingSwap(null)
            swapStripWithTool(toolId, slot)
        } else if (toolId != null) {
            // Released off the strip (or long-press-and-release): keep the tool
            // selected so simply tapping a strip button completes the swap.
            setPendingSwap(toolId)
        }
    }

    private fun cancelToolDrag() = cleanupToolDrag()

    private fun cleanupToolDrag() {
        dragGhost?.let { dragLayer?.removeView(it) }
        dragGhost = null
        dragActionId = null
        dragHighlightSlot = -1
        stripButtons.forEach {
            it.scaleX = 1f
            it.scaleY = 1f
        }
    }

    private fun bindTools(bar: SuggestionToolbar) {
        loadActionOrders()
        renderStripButtons()
        updateAiState()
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
        configuredKeyboardHeightDp = dp.coerceIn(180, 420)
        if (persist) {
            prefs.setKeyboardHeightDp(resources.configuration.orientation, configuredKeyboardHeightDp!!)
        }
        applyKeyboardContainerHeight()
    }

    private fun resolvedConfiguredHeightDp(): Int =
        configuredKeyboardHeightDp
            ?: prefs.getKeyboardHeightDp(resources.configuration.orientation).also {
                configuredKeyboardHeightDp = it
            }

    /** Total IME height, measured from the top icon strip (the start of the keyboard). */
    private fun totalKeyboardHeightPx(): Int =
        KeyboardSurfaceLayoutPolicy.totalHeightPx(
            totalHeightDp = resolvedConfiguredHeightDp(),
            density = resources.displayMetrics.density
        )

    /** Key-area height in the main surface: total minus the full top strip. */
    private fun mainKeysHeightPx(): Int =
        KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = resolvedConfiguredHeightDp(),
            density = resources.displayMetrics.density,
            toolbarHeightPx = toolbar?.fullToolbarHeightPx() ?: 0
        )

    /**
     * The configured height starts at the top icon strip: the visible strip
     * (icons + suggestions) is part of it, so the container below it gets
     * total − strip. Full panels hide the strip and take the total instead,
     * keeping the overall IME height constant in every state.
     */
    private fun applyKeyboardContainerHeight() {
        val container = keyboardContainer ?: return
        val lp = container.layoutParams ?: return
        lp.height = KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = resolvedConfiguredHeightDp(),
            density = resources.displayMetrics.density,
            toolbarHeightPx = toolbar?.visibleToolbarHeightPx() ?: 0
        )
        container.layoutParams = lp
        container.requestLayout()
    }

    /**
     * While a clipboard editor (search or inline edit) is active, the panel
     * shrinks to a top strip of a temporarily expanded container and the
     * full keyboard stays visible below it at its configured height.
     * Otherwise the panel covers the whole keyboard surface.
     */
    private fun applyClipEditorLayout(active: Boolean) {
        val container = keyboardContainer ?: return
        val panel = clipPanel ?: return
        val keyboardView = keyboard ?: return
        val totalHeightPx = totalKeyboardHeightPx()
        val keysHeightPx = mainKeysHeightPx()
        if (active) {
            val panelHeightPx = panel.editorModeHeightPx((totalHeightPx * 0.6f).toInt())
            container.layoutParams.height = keysHeightPx + panelHeightPx
            panel.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, panelHeightPx, Gravity.TOP
            )
            keyboardView.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, keysHeightPx, Gravity.BOTTOM
            )
            keyboardView.visibility = View.VISIBLE
        } else {
            container.layoutParams.height = totalHeightPx
            panel.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            keyboardView.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            keyboardView.visibility = View.GONE
        }
        container.requestLayout()
        panel.requestLayout()
    }

    // ————————————————— دورة الحياة —————————————————

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputViewActive = true
        inputGeneration++
        currentEditorInfo = info
        lastLearnedWord = null
        cancelAsyncWork()
        resetAiState()
        closeVoice()
        applyKeyboardHeight(prefs.getKeyboardHeightDp(resources.configuration.orientation), false)

        // Follow the system subtype when a genuinely new input session starts.
        if (!restarting) {
            @Suppress("DEPRECATION")
            val subtypeLocale = (getSystemService(INPUT_METHOD_SERVICE)
                as? InputMethodManager)?.currentInputMethodSubtype?.locale
            val locale = subtypeLocale?.let(::parseKeyboardLocale)
            if (locale != null) {
                val lang = if (locale.language == Layouts.LANG_AR) {
                    Layouts.LANG_AR
                } else {
                    Layouts.LANG_EN
                }
                currentLang = lang
                currentLocale = locale
                appSettings.arabicNumerals = lang == Layouts.LANG_AR
                keyboard?.language = lang
                keyboard?.setKeyboardLocale(locale)
            }
        }

        keyboard?.showNumberRow = appSettings.showNumberRow
        appSettings.arabicNumerals = currentLang == Layouts.LANG_AR
        keyboard?.arabicNumerals = currentLang == Layouts.LANG_AR
        keyboard?.refreshTheme(themedContext())
        setEmojiVisible(false)
        previewCard?.hideCard()
        toolbar?.clearMessage()
        updateEnterKey(info)
        updateEditorPolicy(info)
        updateAiState()
        if (!editorPolicy.suggestionsBlocked || !editorPolicy.learningBlocked) {
            serviceScope.launch {
                try { predictor.ensureLoaded() } catch (_: Exception) { /* typing continues */ }
            }
        }
        updateClipboardChip()
        refreshSuggestions()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        // Invalidate callbacks from the previous editor even when the view stays visible.
        inputGeneration++
        currentEditorInfo = attribute
        lastLearnedWord = null
        cancelAsyncWork()
        resetAiState()
        closeTools()
        closeClips()
        closeVoice()
        if (attribute != null && attribute.initialSelStart >= 0 && attribute.initialSelEnd >= 0) {
            selStart = attribute.initialSelStart
            selEnd = attribute.initialSelEnd
        } else {
            selStart = 0
            selEnd = 0
        }
        updateEnterKey(attribute)
        updateEditorPolicy(attribute)
        if (inputViewActive) {
            updateAiState()
            updateClipboardChip()
            refreshSuggestions()
        } else {
            toolbar?.setSuggestions(emptyList())
            dismissClipboardChip()
        }
    }

    override fun onUpdateSelection(
        oldStart: Int, oldEnd: Int,
        newStart: Int, newEnd: Int,
        composingStart: Int, composingEnd: Int
    ) {
        super.onUpdateSelection(oldStart, oldEnd, newStart, newEnd, composingStart, composingEnd)
        selStart = newStart
        selEnd = newEnd
        if (!inputViewActive) return
        if (newEnd > oldEnd && oldEnd >= 0) dismissClipboardChip()
        if (isSensitiveField) {
            cancelSuggestionWork()
            toolbar?.setSuggestions(emptyList())
            dismissClipboardChip()
            return
        }
        if (composingStart >= 0) {
            cancelSuggestionWork()
            autoProofJob?.cancel()
            return
        }

        val textBefore = currentInputConnection
            ?.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString() ?: return
        // Learn only a word completed by a separator, never a password or an
        // editor that declined personalized learning.
        if (newEnd > oldEnd && !autoProofSuppressed &&
            !editorPolicy.learningBlocked && appSettings.learningEnabled
        ) {
            val lastChar = textBefore.lastOrNull()
            if (lastChar != null && (lastChar.isWhitespace() || lastChar in ".,!?،؛؟…\n")) {
                val words = ArabicNormalizer.surfaceWords(textBefore)
                val completed = words.lastOrNull()?.takeIf { candidate ->
                    val normalized = ArabicNormalizer.normalize(candidate)
                    normalized.length >= 2 && normalized.any { it.isLetter() }
                }
                if (completed != null) {
                    val previous = words.getOrNull(words.size - 2)
                    val signature = previous.orEmpty() + "\u0000" + completed
                    // Suppress duplicate selection callbacks, not rapid real words.
                    if (signature != lastLearnedWord) {
                        lastLearnedWord = signature
                        serviceScope.launch {
                            try { predictor.learnCommitted(completed, previous) } catch (_: Exception) { /* typing continues */ }
                        }
                    }
                }
            }
        }
        updateSuggestions(textBefore)
        if (newEnd > oldEnd && !autoProofSuppressed) scheduleAutoProof(textBefore)
        else if (newEnd <= oldEnd) autoProofJob?.cancel()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyKeyboardHeight(prefs.getKeyboardHeightDp(newConfig.orientation), persist = false)
        keyboard?.refreshTheme(themedContext())
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        inputViewActive = false
        inputGeneration++
        cancelAsyncWork()
        resetAiState()
        closeTools()
        closeClips()
        closeVoice()
        toolbar?.setSuggestions(emptyList())
        dismissClipboardChip()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        inputViewActive = false
        inputGeneration++
        currentEditorInfo = null
        editorPolicy = InputHelper.Policy()
        cancelAsyncWork()
        resetAiState()
        toolbar?.setSuggestions(emptyList())
        dismissClipboardChip()
        super.onFinishInput()
    }

    override fun onWindowHidden() {
        inputViewActive = false
        inputGeneration++
        cancelAsyncWork()
        resetAiState()
        closeTools()
        closeClips()
        closeVoice()
        toolbar?.setSuggestions(emptyList())
        dismissClipboardChip()
        super.onWindowHidden()
    }

    override fun onDestroy() {
        inputGeneration++
        cancelAsyncWork()
        appSettings.stopObserving(settingsListener)
        prefs.stopObservingHeight(settingsListener)
        clipboard.removePrimaryClipChangedListener(clipListener)
        PermissionProxyActivity.cancelPending()
        serviceScope.cancel()
        closeVoice()
        super.onDestroy()
    }

    // ————————————————— الاقتراحات —————————————————

    private fun updateEditorPolicy(info: EditorInfo?) {
        val policy = InputHelper.policy(info)
        editorPolicy = policy
        predictor.setLearningEnabled(appSettings.learningEnabled && !policy.learningBlocked)
        predictor.setSuggestionsEnabled(appSettings.suggestionsEnabled && !policy.suggestionsBlocked)
        if (policy.suggestionsBlocked) {
            cancelSuggestionWork()
            toolbar?.setSuggestions(emptyList())
        }
        if (policy.clipboardBlocked) {
            dismissClipboardChip()
            if (clipPanel != null) closeClips()
        }
        if (policy.automaticAiBlocked) {
            autoProofJob?.cancel()
            autoProofJob = null
            pendingAutoProof = null
        }
        if (policy.manualAiBlocked) {
            aiRequestId++
            aiJob?.cancel()
            aiJob = null
            currentTarget = null
            currentTask = null
            currentAiAutomatic = false
            lastAiResult = null
            previewCard?.hideCard()
        }
        updateAiState()
    }

    private fun updateEnterKey(info: EditorInfo?) {
        keyboard?.enterLabel = EditorActionPolicy.resolve(info).label
    }

    private fun canUseAi(automatic: Boolean): Boolean {
        if (!inputViewActive || !appSettings.aiToolsEnabled) return false
        return if (automatic) {
            appSettings.autoProofreadEnabled && !editorPolicy.automaticAiBlocked
        } else {
            !editorPolicy.manualAiBlocked
        }
    }

    private fun updateAiState() {
        val enabled = canUseAi(automatic = false)
        stripButtonForAction("ai")?.apply {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.45f
        }
        stripButtonForAction("proof")?.isEnabled = enabled
    }

    private fun stripButtonForAction(actionId: String): View? {
        val index = stripActionIds.indexOf(actionId)
        return stripButtons.getOrNull(index)
    }

    private fun isCurrentGeneration(generation: Long): Boolean =
        inputViewActive && generation == inputGeneration

    private fun cancelSuggestionWork() {
        suggestionJob?.cancel()
        suggestionJob = null
        lastSuggestions = emptyList()
        currentPrefix = null
        toolbar?.setSuggestions(emptyList())
    }

    private fun cancelAsyncWork() {
        aiRequestId++
        cancelSuggestionWork()
        aiJob?.cancel()
        aiJob = null
        autoProofJob?.cancel()
        autoProofJob = null
        pendingAutoProof = null
    }

    private fun resetAiState() {
        currentTarget = null
        currentTask = null
        currentAiAutomatic = false
        pendingUndo = null
        lastAiResult = null
        pendingAutoProof = null
        autoProofSuppressed = false
        lastAutoProofKey = null
        previewCard?.hideCard()
        toolbar?.clearMessage()
    }

    private fun refreshSuggestions() {
        if (!inputViewActive || isSensitiveField || editorPolicy.suggestionsBlocked ||
            !appSettings.suggestionsEnabled
        ) {
            cancelSuggestionWork()
            toolbar?.setSuggestions(emptyList())
            return
        }
        val before = currentInputConnection
            ?.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString()
        if (before == null) {
            cancelSuggestionWork()
            toolbar?.setSuggestions(emptyList())
            return
        }
        updateSuggestions(before)
    }

    private fun updateSuggestions(textBefore: String) {
        if (!inputViewActive || isSensitiveField || editorPolicy.suggestionsBlocked ||
            !appSettings.suggestionsEnabled
        ) {
            cancelSuggestionWork()
            toolbar?.setSuggestions(emptyList())
            return
        }
        val generation = inputGeneration
        val start = InputHelper.wordStartBefore(textBefore)
        val currentWord = textBefore.substring(start)
        val previousWord = textBefore.substring(0, start).trim()
            .split(Regex("\\s+")).lastOrNull { it.isNotBlank() }
        currentPrefix = currentWord
        lastSuggestions = emptyList()
        toolbar?.setSuggestions(emptyList())
        suggestionJob?.cancel()
        suggestionJob = serviceScope.launch {
            try {
                val items = if (currentWord.isNotEmpty()) {
                    predictor.suggestForPrefix(currentWord, MAX_SUGGESTIONS)
                } else if (previousWord != null) {
                    predictor.suggestNextWord(previousWord, MAX_SUGGESTIONS)
                } else {
                    emptyList()
                }
                if (!isCurrentGeneration(generation) || editorPolicy.suggestionsBlocked) return@launch
                val latest = currentInputConnection
                    ?.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString() ?: return@launch
                val latestStart = InputHelper.wordStartBefore(latest)
                if (latest.substring(latestStart) != currentWord) return@launch
                lastSuggestions = items
                toolbar?.setSuggestions(items)
            } catch (_: CancellationException) {
                // Cancellation is expected when the session or prefix changes.
            } catch (_: Exception) {
                // A dictionary failure must not crash typing or expose field text.
                if (isCurrentGeneration(generation)) {
                    lastSuggestions = emptyList()
                    toolbar?.setSuggestions(emptyList())
                }
            }
        }
    }

    /** Insert a suggestion only if its prefix is still the editor's live prefix. */
    private fun commitSuggestion(suggestion: String) {
        if (!inputViewActive || isSensitiveField || editorPolicy.suggestionsBlocked ||
            suggestion.isBlank()
        ) return
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString() ?: return
        val start = InputHelper.wordStartBefore(before)
        val prefix = before.substring(start)
        if (prefix != currentPrefix) {
            refreshSuggestions()
            return
        }
        val previous = before.substring(0, start).trim()
            .split(Regex("\\s+")).lastOrNull { it.isNotBlank() }
        autoProofSuppressed = true
        autoProofJob?.cancel()
        ic.beginBatchEdit()
        try {
            if (prefix.isNotEmpty()) ic.deleteSurroundingText(prefix.length, 0)
            ic.commitText("$suggestion ", 1)
        } finally {
            ic.endBatchEdit()
        }
        keyboard?.onCharacterCommitted()
        dismissClipboardChip()
        lastSuggestions = emptyList()
        currentPrefix = null
        toolbar?.setSuggestions(emptyList())
        if (!editorPolicy.learningBlocked && appSettings.learningEnabled) {
            serviceScope.launch {
                try { predictor.learnCommitted(suggestion, previous) } catch (_: Exception) { /* typing continues */ }
            }
        }
        refreshSuggestions()
    }

    /** Ordinary typing remains available in sensitive editors; analysis does not. */
    /** Commits clipboard text straight to the target editor, bypassing any panel editor. */
    private fun commitPasteText(text: String) {
        if (!inputViewActive || text.isEmpty()) return
        autoProofSuppressed = true
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        keyboard?.onCharacterCommitted()
        dismissClipboardChip()
        refreshSuggestions()
    }

    private fun commitKeyText(text: String, triggerAutoProof: Boolean = true) {
        if (!inputViewActive || text.isEmpty()) return
        // While a clipboard-panel editor (search / inline edit) is active,
        // the soft keyboard types into it instead of the target app's field.
        if (clipPanel?.commitToActiveEditor(text) == true) {
            keyboard?.onCharacterCommitted()
            return
        }
        autoProofSuppressed = !triggerAutoProof
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        keyboard?.onCharacterCommitted()
        dismissClipboardChip()
        refreshSuggestions()
    }

    private fun pasteClipboard() {
        if (!inputViewActive || editorPolicy.clipboardBlocked) return
        val text = getClipboardText()
        if (text.isBlank()) return
        commitKeyText(text, triggerAutoProof = false)
        dismissClipboardChip()
    }

    private fun dismissClipboardChip() {
        clipboardChipPolicy.dismiss()
        toolbar?.setClipboardActionVisible(false)
    }

    private fun updateClipboardChip() {
        val tb = toolbar ?: return
        val mayShow = clipboardChipPolicy.shouldShow(
            hasClipboardText = true,
            inputViewActive = inputViewActive,
            clipboardAllowed = !editorPolicy.clipboardBlocked,
            quickActionEnabled = appSettings.clipboardQuickActionEnabled
        )
        // Avoid reading the clipboard at all while dismissed or in a restricted editor.
        val text = if (mayShow) getClipboardText() else ""
        tb.setClipboardActionVisible(text.isNotBlank(), text)
    }

    private fun scheduleAutoProof(textBefore: String) {
        if (!canUseAi(automatic = true) || autoProofSuppressed ||
            !AutoProofPolicy.shouldSchedule(textBefore)
        ) {
            autoProofJob?.cancel()
            return
        }
        val sentence = AutoProofPolicy.currentSentence(textBefore) ?: return
        val cursor = selEnd
        val start = cursor - textBefore.length + sentence.start
        val end = start + sentence.text.length
        if (cursor < 0 || start < 0 || end != cursor) return
        val request = AutoProofRequest(inputGeneration, start, end, sentence.text)
        val key = "$inputGeneration:$start:${sentence.text}"
        if (lastAutoProofKey == key) return
        lastAutoProofKey = key
        pendingAutoProof = request
        autoProofJob?.cancel()
        autoProofJob = serviceScope.launch {
            delay(AUTO_PROOF_DELAY_MS)
            if (pendingAutoProof != request ||
                !isCurrentGeneration(request.session) || !canUseAi(automatic = true)
            ) return@launch
            val ic = currentInputConnection ?: return@launch
            val latest = ic.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString() ?: return@launch
            val current = AutoProofPolicy.currentSentence(latest) ?: return@launch
            val currentStart = selEnd - latest.length + current.start
            if (selStart != selEnd || selEnd != request.end || currentStart != request.start ||
                current.text != request.text
            ) return@launch
            if (readFieldRange(request.start, request.end) != request.text) return@launch
            val target = AiTarget(
                aiInput = request.text,
                fieldText = request.text,
                start = request.start,
                end = request.end,
                hadSelection = false,
                session = request.session,
                cursor = request.end
            )
            startAiTask(AiTask.Proofread, target, automatic = true)
        }
    }

    // ————————————————— أفعال لوحة المفاتيح —————————————————

    private fun handleKeyboardAction(action: KeyboardAction) {
        when (action) {
            KeyboardAction.BACKSPACE -> doBackspace()
            KeyboardAction.ENTER -> doEnter()
            KeyboardAction.SHIFT -> keyboard?.toggleShift()
            KeyboardAction.SWITCH_LANGUAGE -> toggleLanguage()
            KeyboardAction.SWITCH_PAGE -> keyboard?.togglePage()
            KeyboardAction.EMOJI -> setEmojiVisible(!emojiVisible)
            KeyboardAction.MIC -> startVoiceInput()
        }
    }

    private fun parseKeyboardLocale(value: String): Locale? {
        val tag = value.trim().replace('_', '-')
        if (tag.isEmpty()) return null
        return Locale.forLanguageTag(tag).takeIf { it.language.isNotBlank() }
    }

    private fun toggleLanguage() {
        currentLang = if (currentLang == Layouts.LANG_AR) Layouts.LANG_EN else Layouts.LANG_AR
        currentLocale = Locale.forLanguageTag(currentLang)
        appSettings.arabicNumerals = currentLang == Layouts.LANG_AR
        keyboard?.language = currentLang
        keyboard?.arabicNumerals = currentLang == Layouts.LANG_AR
        keyboard?.setKeyboardLocale(currentLocale)
        refreshSuggestions()
        updateClipboardChip()
    }

    private fun doBackspace() {
        if (!inputViewActive) return
        if (clipPanel?.backspaceActiveEditor() == true) return
        val ic = currentInputConnection ?: return
        autoProofSuppressed = true
        autoProofJob?.cancel()
        lastAutoProofKey = null
        val hasSelection = if (isSensitiveField) {
            selStart != selEnd
        } else {
            selStart != selEnd || !ic.getSelectedText(0).isNullOrEmpty()
        }
        if (hasSelection) {
            ic.commitText("", 1)
        } else if (isSensitiveField) {
            // Do not read a password merely to calculate a grapheme boundary.
            ic.deleteSurroundingText(1, 0)
        } else {
            val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
            val length = BackspacePolicy.deletionLength(before)
            if (length > 0) ic.deleteSurroundingText(length, 0)
        }
        cancelSuggestionWork()
        toolbar?.setSuggestions(emptyList())
        dismissClipboardChip()
        refreshSuggestions()
    }

    private fun doEnter() {
        if (!inputViewActive) return
        if (clipPanel?.enterActiveEditor() == true) return
        val ic = currentInputConnection ?: return
        val resolution = EditorActionPolicy.resolve(currentEditorInfo)
        val action = resolution.editorAction
        if (action == null) {
            commitKeyText("\n", triggerAutoProof = false)
        } else {
            autoProofSuppressed = true
            autoProofJob?.cancel()
            ic.performEditorAction(action)
            dismissClipboardChip()
            refreshSuggestions()
        }
    }

    private fun setEmojiVisible(visible: Boolean) {
        if (visible) dismissClipboardChip()
        closeTools()
        closeClips()
        closeVoice()
        emojiVisible = visible
        keyboard?.visibility = if (visible) View.GONE else View.VISIBLE
        emojiPicker?.visibility = View.VISIBLE
        emojiPanel?.visibility = if (visible) View.VISIBLE else View.GONE
        updateSuggestionStripVisibility()
        if (visible) {
            ensureEmojiPicker()
            refreshEmojiGridAfterLayout()
        }
    }

    // ——— إنشاء منتقي الإيموجي بعد اكتمال تحميل EmojiCompat ———
    // EmojiPickerView في emoji2-emojipicker:1.5.0 يُسجّل ردّاً (InitCallback)
    // عند إنشائه ما دام تحميل EmojiCompat جارياً، ويصل ذلك الردّ بعد عمل خلفي
    // إلى محوّله الداخلي bodyAdapter قبل إنشائه إذا اكتمل تحميل EmojiCompat
    // قبل تحميل قائمة الإيموجي المدمجة وعرضها لأول مرة — انهيار من نوع
    // UninitializedPropertyAccessException (سباق توقيت أُصلح في المكتبة لاحقاً
    // ولم يصل 1.5.0). إنشاء المنتقي فقط في حالة LOAD_STATE_SUCCEEDED (أو عند
    // غياب/فشل EmojiCompat) يعني أن المكتبة لا تُسجّل ذلك الردّ أصلاً،
    // فينعدم السباق انعداماً تاماً.
    private fun ensureEmojiPicker() {
        if (emojiPicker != null || emojiPickerCreationPending) return
        val container = emojiPickerContainer ?: return
        val compatReady = !EmojiCompat.isConfigured() ||
            EmojiCompat.get().loadState == EmojiCompat.LOAD_STATE_SUCCEEDED
        if (compatReady) {
            createEmojiPickerIfNeeded(container)
            return
        }
        emojiPickerCreationPending = true
        EmojiCompat.get().registerInitCallback(object : EmojiCompat.InitCallback() {
            override fun onInitialized() {
                Handler(Looper.getMainLooper()).post { onEmojiCompatReady(container) }
            }

            override fun onFailed(throwable: Throwable?) {
                // بلا EmojiCompat يعمل المنتقي بقائمة الإيموجي المدمجة،
                // كما في مسار «غير مُهيأ» أصلاً.
                Handler(Looper.getMainLooper()).post { onEmojiCompatReady(container) }
            }
        })
    }

    private fun onEmojiCompatReady(container: FrameLayout) {
        emojiPickerCreationPending = false
        if (emojiPickerContainer === container) {
            createEmojiPickerIfNeeded(container)
            if (emojiVisible) refreshEmojiGridAfterLayout()
        } else {
            // تغيّرت واجهة الإدخال أثناء التحميل — أكمل الإنشاء في الحاوية الحالية
            ensureEmojiPicker()
        }
    }

    private fun createEmojiPickerIfNeeded(container: FrameLayout) {
        if (emojiPicker != null) return
        val picker = EmojiPickerView(container.context).apply {
            emojiGridColumns = EMOJI_GRID_COLUMNS
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }
        picker.setRecentEmojiProvider(KeyboardRecentEmojiProvider(picker.context))
        picker.setOnEmojiPickedListener { item ->
            commitKeyText(item.emoji, triggerAutoProof = false)
        }
        container.addView(picker)
        emojiPicker = picker
    }

    private fun refreshEmojiGridAfterLayout() {
        val panel = emojiPanel ?: return
        val picker = emojiPicker ?: return
        panel.doOnLayout {
            val measuredWidth = picker.width
            val measuredHeight = picker.height
            if (measuredWidth <= 0 || measuredHeight <= 0) return@doOnLayout
            if (measuredWidth == lastEmojiPickerWidth &&
                measuredHeight == lastEmojiPickerHeight
            ) return@doOnLayout

            lastEmojiPickerWidth = measuredWidth
            lastEmojiPickerHeight = measuredHeight
            picker.post {
                if (picker.width == measuredWidth && picker.height == measuredHeight) {
                    // Emoji2 caches cell dimensions in its body adapter. Reassigning columns
                    // recreates that adapter after a real layout instead of retaining a zero
                    // size cached while emoji_panel was GONE. The picker view itself is reused.
                    picker.emojiGridColumns = picker.emojiGridColumns
                }
            }
        }
    }

    // ————————————————— الصوت (§3.11) —————————————————

    private fun closeVoice() {
        finishVoiceComposing()
        voiceHelper?.destroy()
        voicePanel?.let { keyboardContainer?.removeView(it) }
        voicePanel = null
        voiceStatusView = null
        updateSuggestionStripVisibility()
    }

    /** Streams partial dictation into the editor's composing region (replaced live, committed at the end). */
    private fun showVoicePartial(text: String) {
        if (!inputViewActive || isSensitiveField || voicePanel == null) return
        val partial = text.trim()
        if (partial.isEmpty()) return
        voiceStatusView?.text = partial
        val ic = currentInputConnection ?: return
        if (ic.setComposingText(partial, 1)) {
            voiceComposingActive = true
        }
    }

    /** Replaces the composing region with the final transcript. Returns true when handled. */
    private fun commitVoiceComposingFinal(text: String): Boolean {
        if (!voiceComposingActive) return false
        voiceComposingActive = false
        val ic = currentInputConnection ?: return false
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

    /** Ends live dictation keeping whatever partial text is currently composing. */
    private fun finishVoiceComposing() {
        if (!voiceComposingActive) return
        voiceComposingActive = false
        try {
            currentInputConnection?.finishComposingText()
        } catch (_: Exception) {
        }
    }

    private fun showVoicePanel() {
        val container = keyboardContainer ?: return
        val panel = android.view.LayoutInflater.from(container.context)
            .inflate(R.layout.voice_panel, container, false)
        PanelNavigation.bind(
            panel,
            getString(R.string.voice_panel_title),
            onBack = { closeVoice() }
        )
        dismissClipboardChip()
        voiceStatusView = panel.findViewById<TextView>(R.id.voice_status)
        panel.findViewById<View>(R.id.voice_stop).setOnClickListener { voiceHelper?.stop() }
        panel.findViewById<View>(R.id.voice_delete).setOnClickListener { doBackspace() }
        panel.findViewById<View>(R.id.voice_options).setOnClickListener {
            closeVoice()
            startActivity(Intent(android.provider.Settings.ACTION_INPUT_METHOD_SETTINGS)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        container.addView(panel)
        voicePanel = panel
        updateSuggestionStripVisibility()
    }

    private fun startVoiceInput() {
        if (!inputViewActive) return
        closeTools()
        if (voicePanel != null) { closeVoice(); return }
        if (isSensitiveField) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }
        closeClips()
        val granted = checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!granted) {
            // نشاط وسيط لطلب الإذن (§3.11) — الخدمات لا تملك startActivityForResult
            val generation = inputGeneration
            PermissionProxyActivity.request(this) request@{ ok ->
                // A permission result belongs only to the editor that requested it.
                if (generation != inputGeneration || !inputViewActive) return@request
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
        if (!inputViewActive || editorPolicy.clipboardBlocked) return emptyList()
        return try {
            val clip = clipboard.primaryClip ?: return emptyList()
            if (clip.description.extras?.getBoolean("android.content.extra.IS_SENSITIVE") == true) {
                return emptyList()
            }
            (0 until clip.itemCount)
                .mapNotNull { clip.getItemAt(it).text?.toString() }
                .filter { it.isNotEmpty() }
        } catch (_: RuntimeException) {
            // Some providers can revoke clipboard access between the check and read.
            emptyList()
        }
    }

    private fun captureClip() {
        if (!inputViewActive || editorPolicy.clipboardBlocked || !prefs.historyEnabled) return
        clipboardTexts().forEach(history::add)
    }

    private fun getClipboardText() = clipboardTexts().joinToString("\n")

    private fun closeClips() {
        clipPanel?.let { keyboardContainer?.removeView(it) }
        clipPanel = null
        keyboard?.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        keyboard?.visibility = View.VISIBLE
        applyKeyboardContainerHeight()
        updateSuggestionStripVisibility()
    }

    private fun openClips() {
        if (!inputViewActive || editorPolicy.clipboardBlocked) {
            toolbar?.showMessage(getString(R.string.error_sensitive_field), isError = true)
            return
        }
        val container = keyboardContainer ?: return
        dismissClipboardChip()
        setEmojiVisible(false)
        captureClip()
        val panel = ClipPanel(container.context, history, prefs, ::captureClip, { text ->
            if (inputViewActive && !editorPolicy.clipboardBlocked) {
                commitPasteText(text)
            }
            closeClips()
        }, ::closeClips)
        panel.onEditorModeChanged = { active -> applyClipEditorLayout(active) }
        clipPanel = panel
        container.addView(panel, FrameLayout.LayoutParams(-1, -1))
        updateSuggestionStripVisibility()
    }

    // ————————————————— مهام الذكاء الاصطناعي (§3.1–3.4) —————————————————

    private fun startAiTask(
        task: AiTask,
        previous: AiTarget? = null,
        automatic: Boolean = false
    ) {
        setEmojiVisible(false)
        if (!canUseAi(automatic)) {
            val message = when {
                isSensitiveField -> getString(R.string.error_sensitive_field)
                !appSettings.aiToolsEnabled -> "أدوات الذكاء الاصطناعي متوقفة من الإعدادات."
                automatic -> "التدقيق التلقائي غير مسموح في هذا الحقل."
                else -> "لا يمكن استخدام AI في هذا الحقل."
            }
            toolbar?.showMessage(message, isError = true)
            return
        }
        if (!automatic) {
            autoProofJob?.cancel()
            pendingAutoProof = null
        }
        val session = inputGeneration
        if (previous != null && previous.session != session) return

        val target: AiTarget = previous ?: if (task is AiTask.ReplyToClipboard) {
            // Clipboard reply is always clipboard-based. Never silently turn it
            // into an editor-selection replacement when a selection exists.
            if (selStart != selEnd || !currentInputConnection?.getSelectedText(0).isNullOrEmpty()) {
                toolbar?.showMessage("أزل التحديد أو استخدم «رد على النص» بدل رد الحافظة.", true)
                return
            }
            val clip = getClipboardText()
            if (clip.isBlank()) {
                toolbar?.showMessage(getString(R.string.error_no_clipboard), isError = true)
                return
            }
            AiTarget(clip, clip, -1, -1, hadSelection = false, session = session)
        } else {
            captureTarget() ?: run {
                toolbar?.showMessage("لا يوجد نص صالح للمعالجة.", isError = true)
                return
            }
        }
        if (target.session != session) return
        if (target.aiInput.length > AiProvider.MAX_INPUT_CHARS) {
            toolbar?.showMessage("حدّد نصاً أقصر من ٦٠٠٠ حرف لتجنب اقتطاعه.", true)
            return
        }

        val requestId = ++aiRequestId
        currentTarget = target
        currentTask = task
        currentAiAutomatic = automatic
        if (previous == null) pendingUndo = null
        lastAiResult = null
        previewCard?.hideCard()
        toolbar?.showMessage(getString(R.string.generating), autoHideMs = 0)

        aiJob?.cancel()
        aiJob = serviceScope.launch {
            try {
                val result = aiProvider.run(task, target.aiInput)
                if (!isCurrentGeneration(session) || requestId != aiRequestId ||
                    !canUseAi(automatic)
                ) return@launch
                result.onSuccess { text ->
                    if (text.isBlank()) {
                        toolbar?.showMessage("لم يُرجع الخادم نصاً صالحاً.", isError = true)
                    } else {
                        lastAiResult = text
                        toolbar?.clearMessage()
                        dismissClipboardChip()
                        previewCard?.showReady(target.fieldText, text)
                    }
                }.onFailure { error ->
                    toolbar?.showMessage(
                        error.message ?: "حدث خطأ غير متوقع", isError = true
                    )
                }
            } catch (_: CancellationException) {
                // A newer request, a new editor, or closing the IME cancelled it.
            }
        }
    }

    /** Collect editor text and prove its absolute range before sending it. */
    private fun captureTarget(): AiTarget? {
        if (!inputViewActive || editorPolicy.manualAiBlocked) return null
        val ic = currentInputConnection ?: return null
        val session = inputGeneration
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty() || selStart != selEnd) {
            if (selected.isNullOrBlank()) return null
            if (min(selStart, selEnd) < 0 ||
                max(selStart, selEnd) - min(selStart, selEnd) != selected.length
            ) {
                val snapshot = ic.getExtractedText(
                    android.view.inputmethod.ExtractedTextRequest(), 0
                ) ?: return null
                if (snapshot.startOffset < 0 ||
                    min(snapshot.selectionStart, snapshot.selectionEnd) < 0 ||
                    kotlin.math.abs(snapshot.selectionEnd - snapshot.selectionStart) != selected.length
                ) return null
                selStart = snapshot.startOffset + snapshot.selectionStart
                selEnd = snapshot.startOffset + snapshot.selectionEnd
            }
            val start = min(selStart, selEnd)
            val end = max(selStart, selEnd)
            if (readFieldRange(start, end) != selected) return null
            return AiTarget(selected, selected, start, end, hadSelection = true, session = session)
        }

        val before = ic.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(InputHelper.CONTEXT_MAX, 0)?.toString().orEmpty()
        if (before.isBlank() && after.isBlank()) return null
        val cursor = selEnd
        if (cursor < 0) return null
        val start = cursor - before.length
        val end = cursor + after.length
        if (start < 0 || end < start) return null
        val fieldText = before + after
        // If selection tracking or editor offsets are stale, fail closed rather
        // than sending or replacing a different range.
        if (readFieldRange(start, end) != fieldText) return null
        return AiTarget(
            fieldText, fieldText, start, end, hadSelection = false,
            session = session, cursor = cursor
        )
    }

    /** Read an absolute range through the selection-relative InputConnection API. */
    private fun readFieldRange(start: Int, end: Int): String? {
        val ic = currentInputConnection ?: return null
        return try {
            EditorRange.read(
                start, end, selStart, selEnd, ic.getSelectedText(0)?.toString(),
                { ic.getTextBeforeCursor(it, 0)?.toString() },
                { ic.getTextAfterCursor(it, 0)?.toString() }
            )
        } catch (_: RuntimeException) {
            null
        }
    }

    /** Apply only to the verified original range and retain a reliable undo. */
    private fun applyAiResult() {
        val target = currentTarget ?: return
        val newText = lastAiResult?.takeIf { it.isNotBlank() } ?: return
        if (!isCurrentGeneration(target.session) || !appSettings.aiToolsEnabled ||
            (currentAiAutomatic && !canUseAi(automatic = true)) ||
            (!currentAiAutomatic && !canUseAi(automatic = false))
        ) return
        val ic = currentInputConnection ?: return
        val previousUndo = pendingUndo
        autoProofSuppressed = true
        autoProofJob?.cancel()

        ic.beginBatchEdit()
        try {
            if (target.start >= 0 && target.end > target.start) {
                val selected = ic.getSelectedText(0)?.toString()
                val liveSelection = target.hadSelection && selected == target.fieldText &&
                    min(selStart, selEnd) == target.start && max(selStart, selEnd) == target.end
                val selectionChanged = !target.hadSelection &&
                    (selStart != selEnd || !selected.isNullOrEmpty())
                val cursorChanged = !target.hadSelection && target.cursor != null &&
                    (selStart != target.cursor || selEnd != target.cursor)
                if (target.hadSelection && !liveSelection || selectionChanged || cursorChanged ||
                    !target.hadSelection && readFieldRange(target.start, target.end) != target.fieldText
                ) {
                    toolbar?.showMessage(
                        "تغيّر النص أو التحديد. أعد تحديد النص الأصلي أو انسخ النتيجة.", true
                    )
                    return
                }
                if ((!liveSelection && !ic.setSelection(target.start, target.end)) ||
                    !ic.commitText(newText, 1)
                ) {
                    toolbar?.showMessage("رفض المحرّر الاستبدال. يمكنك نسخ النتيجة.", true)
                    return
                }
                val newCursor = target.start + newText.length
                ic.setSelection(newCursor, newCursor)
                selStart = newCursor
                selEnd = newCursor
                val original = if (previousUndo != null &&
                    previousUndo.session == target.session &&
                    previousUndo.start == target.start &&
                    previousUndo.inserted == target.fieldText
                ) previousUndo.original else target.fieldText
                pendingUndo = PendingUndo(original, target.start, newText, target.session)
            } else {
                // Clipboard reply inserts at a collapsed cursor, never over a selection.
                val cursor = selEnd
                if (cursor < 0 || selStart != selEnd ||
                    !ic.getSelectedText(0).isNullOrEmpty() || !ic.commitText(newText, 1)
                ) {
                    toolbar?.showMessage("ضع المؤشر في موضع الإدراج ثم أعد المحاولة.", true)
                    return
                }
                selStart = cursor + newText.length
                selEnd = selStart
                pendingUndo = PendingUndo("", cursor, newText, target.session)
            }
        } finally {
            ic.endBatchEdit()
        }

        // Regenerate uses the same AI input but replaces the last inserted result.
        pendingUndo?.let { undo ->
            currentTarget = target.copy(
                fieldText = newText,
                start = undo.start,
                end = undo.start + newText.length,
                hadSelection = false,
                cursor = undo.start + newText.length
            )
        }
        dismissClipboardChip()
        previewCard?.showApplied(target.fieldText, newText)
        toolbar?.clearMessage()
        refreshSuggestions()
    }

    /** Restore the original only while the inserted range is still intact. */
    private fun undoAiReplacement() {
        val undo = pendingUndo ?: run {
            previewCard?.hideCard()
            return
        }
        if (!isCurrentGeneration(undo.session)) return
        val ic = currentInputConnection ?: return
        val insertedLength = undo.inserted.length
        autoProofSuppressed = true
        autoProofJob?.cancel()
        ic.beginBatchEdit()
        try {
            val current = if (insertedLength > 0) {
                readFieldRange(undo.start, undo.start + insertedLength)
            } else ""
            if (current != undo.inserted) {
                toolbar?.showMessage("تعذر التراجع: تغيّر النص بعد التطبيق.", isError = true)
                return
            }
            if (!ic.setSelection(undo.start, undo.start + insertedLength) ||
                !ic.commitText(undo.original, 1)
            ) {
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
        currentTarget = null
        currentTask = null
        lastAiResult = null
        previewCard?.hideCard()
        toolbar?.clearMessage()
        refreshSuggestions()
    }

    private fun dismissPreview() {
        aiRequestId++
        aiJob?.cancel()
        aiJob = null
        previewCard?.hideCard()
        currentTarget = null
        currentTask = null
        currentAiAutomatic = false
        lastAiResult = null
        toolbar?.clearMessage()
    }

    companion object {
        private const val MAX_SUGGESTIONS = SuggestionToolbar.MAX_SUGGESTIONS
        private const val AUTO_PROOF_DELAY_MS = 1200L
        private const val EMOJI_GRID_COLUMNS = 8
    }
}
