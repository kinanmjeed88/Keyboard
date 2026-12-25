package com.example.smartkeyboard.ime

import android.content.ClipboardManager
import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.inputmethodservice.InputMethodService
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.AiProvider
import com.example.smartkeyboard.ai.AiTask
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.data.KeyboardDataEvents
import com.example.smartkeyboard.data.SecurePrefs
import com.example.smartkeyboard.dictionary.ArabicNormalizer
import com.example.smartkeyboard.dictionary.LocalPredictor
import com.example.smartkeyboard.keyboard.KeyboardAction
import com.example.smartkeyboard.keyboard.KeyboardView
import com.example.smartkeyboard.keyboard.Layouts
import com.example.smartkeyboard.toolbar.AiPreviewCard
import com.example.smartkeyboard.toolbar.KeyboardResizeHandle
import com.example.smartkeyboard.toolbar.PanelNavigation
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import com.example.smartkeyboard.ui.PermissionProxyActivity
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * خدمة لوحة المفاتيح الذكية — دورة حياة IME وربط المكونات المفصولة:
 *  - [AiController]: مهام AI، البث المتدرج الاختياري، المعاينة والتراجع، واقتراح التدقيق الصريح.
 *  - [ToolStripController]: شريط الأدوات المخصص، السحب والإفلات، ولوحة الترجمة المطوّرة.
 *  - [ClipboardController]: الحافظة الآمنة، الشريحة السريعة، و[ClipPanel].
 *  - [EmojiController]: تحميل EmojiCompat الآمن ومنتقي الإيموجي.
 *  - [VoiceController]: الإملاء الصوتي عبر SpeechRecognizer وإدارة الأذونات.
 */
class SmartKeyboardService : InputMethodService() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var prefs: SecurePrefs
    private lateinit var appSettings: AppSettings
    private lateinit var predictor: LocalPredictor
    private lateinit var aiController: AiController
    private lateinit var clipboardController: ClipboardController
    private lateinit var emojiController: EmojiController
    private lateinit var voiceController: VoiceController
    private lateinit var toolController: ToolStripController

    private var toolbar: SuggestionToolbar? = null
    private var keyboard: KeyboardView? = null
    private var keyboardContainer: FrameLayout? = null
    private var previewCard: AiPreviewCard? = null

    private var configuredKeyboardHeightDp: Int? = null
    private var editorPolicy = InputHelper.Policy()
    private var currentEditorInfo: EditorInfo? = null
    private var inputViewActive = false
    private var inputGeneration = 0L
    private var currentLang: String = Layouts.LANG_AR
    private var currentLocale: Locale = Locale.forLanguageTag(currentLang)
    private var lastLearnedWord: String? = null
    private var suggestionJob: Job? = null
    private var currentPrefix: String? = null
    private var selStart = 0
    private var selEnd = 0

    private val isSensitiveField: Boolean
        get() = editorPolicy.sensitive

    private val activePanelEditor: PanelEditorHost?
        get() = clipboardController.panel ?: toolController.translationPanel

    private val settingsListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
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
                toolController.updateAiState()
                if (!appSettings.aiToolsEnabled) aiController.cancelAll()
            }
            "clipboard_quick_action_enabled" -> clipboardController.updateChip()
            "auto_proofread" -> {
                if (!appSettings.autoProofreadEnabled) {
                    aiController.cancelAutoProof()
                    aiController.clearLastAutoProofKey()
                }
                toolController.updateAiState()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        prefs = SecurePrefs(this)
        appSettings = AppSettings(this)
        predictor = LocalPredictor(this)
        val aiProvider = AiProvider(prefs)
        val clipboard = getSystemService(ClipboardManager::class.java)!!

        emojiController = EmojiController(
            onEmojiPicked = { emoji -> commitKeyText(emoji, triggerAutoProof = false) },
            onBeforeShow = {
                clipboardController.hideChipImplicitly()
                toolController.closeAllPanels()
                clipboardController.closePanel()
                voiceController.close()
            },
            onVisibilityChanged = ::updateSuggestionStripVisibility,
            keyboardView = { keyboard }
        )

        clipboardController = ClipboardController(
            context = this,
            scope = serviceScope,
            prefs = prefs,
            appSettings = appSettings,
            clipboard = clipboard,
            container = { keyboardContainer },
            toolbar = { toolbar },
            isInputActive = { inputViewActive },
            isClipboardBlocked = { editorPolicy.clipboardBlocked },
            isSensitiveField = { isSensitiveField },
            onBeforeOpenPanel = {
                toolController.closeAllPanels()
                emojiController.setVisible(false)
            },
            onPanelClosed = ::restoreKeyboardSurface,
            onPasteToEditor = ::commitPasteText,
            onEditorModeChanged = { host, active -> applyPanelEditorLayout(host, active) },
            onVisibilityChanged = ::updateSuggestionStripVisibility
        )

        voiceController = VoiceController(
            context = this,
            container = { keyboardContainer },
            inputConnection = { currentInputConnection },
            isInputActive = { inputViewActive },
            isSensitiveField = { isSensitiveField },
            currentGeneration = { inputGeneration },
            currentLang = { currentLang },
            onBeforeShow = {
                clipboardController.hideChipImplicitly()
                toolController.closeAllPanels()
                clipboardController.closePanel()
            },
            onVisibilityChanged = ::updateSuggestionStripVisibility,
            onCommitFinalFallback = { text -> commitKeyText(text, triggerAutoProof = false) },
            onFinalCommitted = {
                keyboard?.onCharacterCommitted()
                clipboardController.hideChipImplicitly()
                refreshSuggestions()
            },
            onBackspace = ::doBackspace,
            onMessage = { msg, isError -> toolbar?.showMessage(msg, isError = isError) }
        )

        aiController = AiController(
            context = this,
            scope = serviceScope,
            aiProvider = aiProvider,
            appSettings = appSettings,
            inputConnection = { currentInputConnection },
            toolbar = { toolbar },
            previewCard = { previewCard },
            editorPolicy = { editorPolicy },
            isInputActive = { inputViewActive },
            currentGeneration = { inputGeneration },
            selectionStart = { selStart },
            selectionEnd = { selEnd },
            updateSelection = { start, end ->
                selStart = start
                selEnd = end
            },
            clipboardText = { clipboardController.getClipboardText() },
            hideClipboardChip = { clipboardController.hideChipImplicitly() },
            hideEmoji = { emojiController.setVisible(false) },
            refreshSuggestions = ::refreshSuggestions
        )

        toolController = ToolStripController(
            context = this,
            appSettings = appSettings,
            container = { keyboardContainer },
            toolbar = { toolbar },
            isInputActive = { inputViewActive },
            canUseAi = { aiController.canUseAi(automatic = false) },
            isEmojiVisible = { emojiController.isVisible },
            setEmojiVisible = { visible -> emojiController.setVisible(visible) },
            isClipboardPanelOpen = { clipboardController.panel != null },
            openClipboardPanel = { clipboardController.openPanel() },
            closeClipboardPanel = { clipboardController.closePanel() },
            hasClipboardForTranslation = {
                !editorPolicy.clipboardBlocked && clipboardController.getClipboardText().isNotBlank()
            },
            hideClipboardChip = { clipboardController.hideChipImplicitly() },
            startVoice = { voiceController.start() },
            handleKeyboardAction = ::handleKeyboardAction,
            editContextMenu = ::editContextMenu,
            copySelectedText = ::copySelectedText,
            startAiTask = { task, fromClipboard ->
                aiController.startTask(task, fromClipboard = fromClipboard)
            },
            onEditorModeChanged = { host, active -> applyPanelEditorLayout(host, active) },
            onPanelClosed = ::restoreKeyboardSurface,
            onVisibilityChanged = ::updateSuggestionStripVisibility
        )

        serviceScope.launch {
            KeyboardDataEvents.dataChanged.collect {
                try {
                    predictor.reload()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                }
                updateEditorPolicy(currentEditorInfo)
                refreshSuggestions()
                toolController.updateAiState()
                clipboardController.updateChip()
            }
        }
        serviceScope.launch {
            KeyboardDataEvents.dataChanged.collect {
                try {
                    clipboardController.reloadHistory()
                } catch (error: CancellationException) {
                    throw error
                } catch (_: Exception) {
                }
            }
        }

        appSettings.observe(settingsListener)
        prefs.observeHeight(settingsListener)
        clipboardController.startListening()
    }

    // ————————————————— بناء الواجهة —————————————————

    override fun onCreateInputView(): View {
        val themed = themedContext()
        val view = LayoutInflater.from(themed).inflate(R.layout.ime_layout, null)

        val tb: SuggestionToolbar = view.findViewById(R.id.suggestion_toolbar)
        val kv: KeyboardView = view.findViewById(R.id.keyboard_view)
        val cont: FrameLayout = view.findViewById(R.id.keyboard_container)
        val pickerContainer: FrameLayout = view.findViewById(R.id.emoji_picker_container)
        val emojiPanelView: View = view.findViewById(R.id.emoji_panel)
        val card: AiPreviewCard = view.findViewById(R.id.preview_card)

        toolController.closeAllPanels()
        clipboardController.closePanel()
        voiceController.close()

        toolbar = tb
        keyboard = kv
        keyboardContainer = cont
        previewCard = card
        card.onVisibilityChanged = { updateSuggestionStripVisibility() }

        PanelNavigation.bind(
            emojiPanelView,
            getString(R.string.emoji_panel_title),
            onBack = { emojiController.setVisible(false) }
        )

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
        val resizeHandle: KeyboardResizeHandle = tb.findViewById(R.id.keyboard_resize_handle)
        resizeHandle.readHeightDp = { resolvedConfiguredHeightDp() }
        resizeHandle.onHeightChanged = ::applyKeyboardHeight

        toolController.bindStrip()
        tb.onSuggestionSelected = { suggestion -> commitSuggestion(suggestion) }
        tb.onOpenAi = { toolController.showAiTools() }
        tb.onClipboardAction = { clipboardController.pasteClipboard() }
        tb.onClipboardDismiss = { clipboardController.dismissChip() }
        tb.onClipboardAiAction = { aiController.startTask(AiTask.ReplyToClipboard) }

        card.onApply = { aiController.applyResult() }
        card.onUndo = { aiController.undoReplacement() }
        card.onCancel = { aiController.dismissPreview() }
        card.onCopy = { aiController.lastAiResult?.let { clipboardController.copyText(it) } }
        card.onRegenerate = { aiController.regenerate() }

        applyKeyboardHeight(
            prefs.getKeyboardHeightDp(resources.configuration.orientation),
            persist = false
        )
        emojiController.bind(pickerContainer, emojiPanelView)
        updateEditorPolicy(currentEditorInfo)
        toolController.updateAiState()
        clipboardController.updateChip()
        return view
    }

    private fun updateSuggestionStripVisibility() {
        val editingInsideKeyboardApp = currentEditorInfo?.packageName == packageName
        val otherPanelOpen = emojiController.isVisible || clipboardController.panel != null ||
            toolController.translationPanel != null || voiceController.isOpen ||
            aiController.isPreviewVisible()
        when {
            editingInsideKeyboardApp || otherPanelOpen -> toolbar?.setSuggestionStripVisible(false)
            toolController.toolsPanel != null -> toolbar?.setIconsOnlyVisible()
            else -> toolbar?.setSuggestionStripVisible(true)
        }
        applyKeyboardContainerHeight()
    }

    private fun restoreKeyboardSurface() {
        keyboard?.layoutParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.MATCH_PARENT
        )
        keyboard?.visibility = View.VISIBLE
        applyKeyboardContainerHeight()
    }

    private fun applyPanelEditorLayout(host: PanelEditorHost, active: Boolean) {
        val container = keyboardContainer ?: return
        val panelView = host as? View ?: return
        val keyboardView = keyboard ?: return
        val totalHeightPx = totalKeyboardHeightPx()
        val keysHeightPx = mainKeysHeightPx()
        if (active) {
            val panelHeightPx = host.editorModeHeightPx((totalHeightPx * 0.6f).toInt())
            container.layoutParams.height = keysHeightPx + panelHeightPx
            panelView.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, panelHeightPx, Gravity.TOP
            )
            keyboardView.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, keysHeightPx, Gravity.BOTTOM
            )
            keyboardView.visibility = View.VISIBLE
        } else {
            container.layoutParams.height = totalHeightPx
            panelView.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            keyboardView.layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT
            )
            keyboardView.visibility = View.GONE
        }
        container.requestLayout()
        panelView.requestLayout()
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

    private fun totalKeyboardHeightPx(): Int =
        KeyboardSurfaceLayoutPolicy.totalHeightPx(
            totalHeightDp = resolvedConfiguredHeightDp(),
            density = resources.displayMetrics.density
        )

    private fun mainKeysHeightPx(): Int =
        KeyboardSurfaceLayoutPolicy.containerHeightPx(
            totalHeightDp = resolvedConfiguredHeightDp(),
            density = resources.displayMetrics.density,
            toolbarHeightPx = toolbar?.fullToolbarHeightPx() ?: 0
        )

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

    // ————————————————— دورة الحياة —————————————————

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        inputViewActive = true
        inputGeneration++
        currentEditorInfo = info
        lastLearnedWord = null
        cancelAsyncWork()
        aiController.resetState()
        voiceController.close()
        applyKeyboardHeight(prefs.getKeyboardHeightDp(resources.configuration.orientation), false)

        if (!restarting) {
            @Suppress("DEPRECATION")
            val subtypeLocale = (getSystemService(INPUT_METHOD_SERVICE)
                as? InputMethodManager)?.currentInputMethodSubtype?.locale
            val locale = subtypeLocale?.let(::parseKeyboardLocale)
            if (locale != null) {
                val lang = if (locale.language == Layouts.LANG_AR) Layouts.LANG_AR else Layouts.LANG_EN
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
        emojiController.setVisible(false)
        previewCard?.hideCard()
        toolbar?.clearMessage()
        updateEnterKey(info)
        updateEditorPolicy(info)
        toolController.updateAiState()
        if (!editorPolicy.suggestionsBlocked || !editorPolicy.learningBlocked) {
            serviceScope.launch {
                try { predictor.ensureLoaded() } catch (_: Exception) { }
            }
        }
        clipboardController.onInputSessionStarted()
        refreshSuggestions()
    }

    override fun onStartInput(attribute: EditorInfo?, restarting: Boolean) {
        super.onStartInput(attribute, restarting)
        inputGeneration++
        currentEditorInfo = attribute
        lastLearnedWord = null
        cancelAsyncWork()
        aiController.resetState()
        toolController.closeAllPanels()
        clipboardController.closePanel()
        voiceController.close()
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
            toolController.updateAiState()
            clipboardController.onInputSessionStarted()
            refreshSuggestions()
        } else {
            toolbar?.setSuggestions(emptyList())
            clipboardController.onInputSessionEnded()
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
        if (newEnd > oldEnd && oldEnd >= 0) clipboardController.hideChipImplicitly()
        if (isSensitiveField) {
            cancelSuggestionWork()
            toolbar?.setSuggestions(emptyList())
            clipboardController.hideChipImplicitly()
            return
        }
        if (composingStart >= 0) {
            cancelSuggestionWork()
            aiController.cancelAutoProof()
            return
        }

        val textBefore = currentInputConnection
            ?.getTextBeforeCursor(InputHelper.CONTEXT_MAX, 0)?.toString() ?: return
        if (newEnd > oldEnd && !aiController.autoProofSuppressed &&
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
                    if (signature != lastLearnedWord) {
                        lastLearnedWord = signature
                        serviceScope.launch {
                            try { predictor.learnCommitted(completed, previous) } catch (_: Exception) { }
                        }
                    }
                }
            }
        }
        updateSuggestions(textBefore)
        if (newEnd > oldEnd && !aiController.autoProofSuppressed) {
            aiController.scheduleAutoProof(textBefore)
        } else if (newEnd <= oldEnd) {
            aiController.cancelAutoProof()
        }
    }

    override fun onWindowShown() {
        super.onWindowShown()
        if (inputViewActive) clipboardController.onInputSessionStarted()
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
        aiController.resetState()
        toolController.closeAllPanels()
        clipboardController.closePanel()
        voiceController.close()
        toolbar?.setSuggestions(emptyList())
        clipboardController.onInputSessionEnded()
        super.onFinishInputView(finishingInput)
    }

    override fun onFinishInput() {
        inputViewActive = false
        inputGeneration++
        currentEditorInfo = null
        editorPolicy = InputHelper.Policy()
        cancelAsyncWork()
        aiController.resetState()
        toolbar?.setSuggestions(emptyList())
        clipboardController.onInputSessionEnded()
        super.onFinishInput()
    }

    override fun onWindowHidden() {
        inputViewActive = false
        inputGeneration++
        cancelAsyncWork()
        aiController.resetState()
        toolController.closeAllPanels()
        clipboardController.closePanel()
        voiceController.close()
        toolbar?.setSuggestions(emptyList())
        clipboardController.onInputSessionEnded()
        super.onWindowHidden()
    }

    override fun onDestroy() {
        inputGeneration++
        cancelAsyncWork()
        appSettings.stopObserving(settingsListener)
        prefs.stopObservingHeight(settingsListener)
        clipboardController.stopListening()
        PermissionProxyActivity.cancelPending()
        serviceScope.cancel()
        voiceController.close()
        super.onDestroy()
    }

    // ————————————————— السياسات والاقتراحات —————————————————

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
            clipboardController.hideChipImplicitly()
            clipboardController.closePanel()
        }
        if (policy.automaticAiBlocked) aiController.cancelAutoProof()
        if (policy.manualAiBlocked) aiController.onManualAiBlocked()
        toolController.updateAiState()
    }

    private fun updateEnterKey(info: EditorInfo?) {
        keyboard?.enterLabel = EditorActionPolicy.resolve(info).label
    }

    private fun editContextMenu(action: Int) {
        if (!inputViewActive) return
        val allowSensitivePaste =
            action == android.R.id.paste && appSettings.allowSensitivePaste
        if (isSensitiveField && !allowSensitivePaste) {
            val msg = if (action == android.R.id.paste) {
                "تم حظر اللصق في حقل حساس (يمكن تفعيله من الإعدادات)."
            } else {
                getString(R.string.error_sensitive_field)
            }
            toolbar?.showMessage(msg, isError = true)
            return
        }
        aiController.autoProofSuppressed = true
        aiController.cancelAutoProof()
        if (currentInputConnection?.performContextMenuAction(action) != true) {
            toolbar?.showMessage("المحرّر لا يدعم هذا الإجراء", isError = true)
        }
    }

    private fun copySelectedText() {
        if (isSensitiveField) {
            clipboardController.copyText(null)
            return
        }
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()
        if (!selected.isNullOrEmpty()) clipboardController.copyText(selected)
        else if (selStart != selEnd) editContextMenu(android.R.id.copy)
        else toolbar?.showMessage("حدّد نصاً لنسخه.", isError = true)
    }

    private fun isCurrentGeneration(generation: Long): Boolean =
        inputViewActive && generation == inputGeneration

    private fun cancelSuggestionWork() {
        suggestionJob?.cancel()
        suggestionJob = null
        currentPrefix = null
        toolbar?.setSuggestions(emptyList())
    }

    private fun cancelAsyncWork() {
        cancelSuggestionWork()
        aiController.cancelAll()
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
                toolbar?.setSuggestions(items)
            } catch (_: CancellationException) {
            } catch (_: Exception) {
                if (isCurrentGeneration(generation)) toolbar?.setSuggestions(emptyList())
            }
        }
    }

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
        aiController.autoProofSuppressed = true
        aiController.cancelAutoProof()
        ic.beginBatchEdit()
        try {
            if (prefix.isNotEmpty()) ic.deleteSurroundingText(prefix.length, 0)
            ic.commitText("$suggestion ", 1)
        } finally {
            ic.endBatchEdit()
        }
        keyboard?.onCharacterCommitted()
        clipboardController.hideChipImplicitly()
        currentPrefix = null
        toolbar?.setSuggestions(emptyList())
        if (!editorPolicy.learningBlocked && appSettings.learningEnabled) {
            serviceScope.launch {
                try { predictor.learnCommitted(suggestion, previous) } catch (_: Exception) { }
            }
        }
        refreshSuggestions()
    }

    private fun commitPasteText(text: String) {
        if (!inputViewActive || text.isEmpty()) return
        aiController.autoProofSuppressed = true
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        keyboard?.onCharacterCommitted()
        clipboardController.dismissChip()
        refreshSuggestions()
    }

    private fun commitKeyText(text: String, triggerAutoProof: Boolean = true) {
        if (!inputViewActive || text.isEmpty()) return
        if (activePanelEditor?.commitToActiveEditor(text) == true) {
            keyboard?.onCharacterCommitted()
            return
        }
        aiController.autoProofSuppressed = !triggerAutoProof
        val ic = currentInputConnection ?: return
        ic.commitText(text, 1)
        keyboard?.onCharacterCommitted()
        clipboardController.hideChipImplicitly()
        refreshSuggestions()
    }

    // ————————————————— أفعال لوحة المفاتيح —————————————————

    private fun handleKeyboardAction(action: KeyboardAction) {
        when (action) {
            KeyboardAction.BACKSPACE -> doBackspace()
            KeyboardAction.ENTER -> doEnter()
            KeyboardAction.SHIFT -> keyboard?.toggleShift()
            KeyboardAction.SWITCH_LANGUAGE -> toggleLanguage()
            KeyboardAction.SWITCH_PAGE -> keyboard?.togglePage()
            KeyboardAction.EMOJI -> emojiController.setVisible(!emojiController.isVisible)
            KeyboardAction.MIC -> voiceController.start()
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
        clipboardController.updateChip()
    }

    private fun doBackspace() {
        if (!inputViewActive) return
        if (activePanelEditor?.backspaceActiveEditor() == true) return
        val ic = currentInputConnection ?: return
        aiController.autoProofSuppressed = true
        aiController.cancelAutoProof()
        aiController.clearLastAutoProofKey()
        val hasSelection = if (isSensitiveField) {
            selStart != selEnd
        } else {
            selStart != selEnd || !ic.getSelectedText(0).isNullOrEmpty()
        }
        if (hasSelection) {
            ic.commitText("", 1)
        } else if (isSensitiveField) {
            ic.deleteSurroundingText(1, 0)
        } else {
            val before = ic.getTextBeforeCursor(64, 0)?.toString().orEmpty()
            val length = BackspacePolicy.deletionLength(before)
            if (length > 0) ic.deleteSurroundingText(length, 0)
        }
        cancelSuggestionWork()
        toolbar?.setSuggestions(emptyList())
        clipboardController.hideChipImplicitly()
        refreshSuggestions()
    }

    private fun doEnter() {
        if (!inputViewActive) return
        if (activePanelEditor?.enterActiveEditor() == true) return
        val ic = currentInputConnection ?: return
        val resolution = EditorActionPolicy.resolve(currentEditorInfo)
        val action = resolution.editorAction
        if (action == null) {
            commitKeyText("\n", triggerAutoProof = false)
        } else {
            aiController.autoProofSuppressed = true
            aiController.cancelAutoProof()
            ic.performEditorAction(action)
            clipboardController.hideChipImplicitly()
            refreshSuggestions()
        }
    }

    companion object {
        private const val MAX_SUGGESTIONS = SuggestionToolbar.MAX_SUGGESTIONS
    }
}
