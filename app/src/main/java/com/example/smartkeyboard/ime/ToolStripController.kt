package com.example.smartkeyboard.ime

import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.util.TypedValue
import android.view.DragEvent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.example.smartkeyboard.R
import com.example.smartkeyboard.ai.AiTask
import com.example.smartkeyboard.ai.AiTool
import com.example.smartkeyboard.ai.TONE_PRESETS
import com.example.smartkeyboard.ai.TranslationPolicy
import com.example.smartkeyboard.data.AppSettings
import com.example.smartkeyboard.keyboard.KeyboardAction
import com.example.smartkeyboard.toolbar.SuggestionToolbar
import com.example.smartkeyboard.toolbar.ToolPanel
import com.example.smartkeyboard.toolbar.ToolPanel.Action
import com.example.smartkeyboard.ui.SettingsActivity

/**
 * Owns the customizable top strip, ToolPanel screens (AI tools, tones, keyboard tools),
 * drag-and-drop/tap-to-swap ordering, and the enhanced TranslationPanel.
 */
internal class ToolStripController(
    private val context: Context,
    private val appSettings: AppSettings,
    private val container: () -> FrameLayout?,
    private val toolbar: () -> SuggestionToolbar?,
    private val isInputActive: () -> Boolean,
    private val canUseAi: () -> Boolean,
    private val isEmojiVisible: () -> Boolean,
    private val setEmojiVisible: (Boolean) -> Unit,
    private val isClipboardPanelOpen: () -> Boolean,
    private val openClipboardPanel: () -> Unit,
    private val closeClipboardPanel: () -> Unit,
    private val hasClipboardForTranslation: () -> Boolean,
    private val dismissClipboardChip: () -> Unit,
    private val startVoice: () -> Unit,
    private val handleKeyboardAction: (KeyboardAction) -> Unit,
    private val editContextMenu: (Int) -> Unit,
    private val copySelectedText: () -> Unit,
    private val startAiTask: (task: AiTask, fromClipboard: Boolean) -> Unit,
    private val onEditorModeChanged: (PanelEditorHost, Boolean) -> Unit,
    private val onPanelClosed: () -> Unit,
    private val onVisibilityChanged: () -> Unit
) {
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
        val run: () -> Unit = {}
    )

    var toolsPanel: ToolPanel? = null
        private set
    var translationPanel: TranslationPanel? = null
        private set

    private var stripActionIds: MutableList<String> = mutableListOf()
    private var toolsActionIds: MutableList<String> = mutableListOf()
    private val stripButtons: MutableList<View> = mutableListOf()
    private var pendingSwapToolId: String? = null

    val hasAnyPanelOpen: Boolean
        get() = toolsPanel != null || translationPanel != null

    fun bindStrip() {
        loadActionOrders()
        renderStripButtons()
        updateAiState()
    }

    fun updateAiState() {
        val enabled = canUseAi()
        stripButtonForAction("ai")?.apply {
            isEnabled = enabled
            alpha = if (enabled) 1f else 0.45f
        }
        stripButtonForAction("proof")?.isEnabled = enabled
    }

    fun closeAllPanels() {
        setPendingSwap(null)
        toolsPanel?.let { container()?.removeView(it) }
        toolsPanel = null
        val existingTranslation = translationPanel
        if (existingTranslation != null) {
            container()?.removeView(existingTranslation)
            translationPanel = null
            onPanelClosed()
        }
        onVisibilityChanged()
    }

    fun openTools() {
        showPanel("أدوات لوحة المفاتيح", 4, keyboardToolActions())
    }

    fun showAiTools() {
        if (!canUseAi()) {
            toolbar()?.showMessage(context.getString(R.string.error_sensitive_field), isError = true)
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
                        else -> startAiTask(tool.toTask(), false)
                    }
                },
                icon = icon,
                detail = detail
            )
        })
    }

    fun showLanguages() {
        if (!canUseAi()) return
        val target = container() ?: return
        dismissClipboardChip()
        setEmojiVisible(false)
        closeClipboardPanel()
        closeAllPanels()
        val created = TranslationPanel(
            context = target.context,
            initialSourceLanguage = appSettings.translateSourceLanguage,
            initialRecentCodes = appSettings.recentTranslateLanguages,
            clipboardAvailable = hasClipboardForTranslation(),
            onSourceChanged = { source -> appSettings.translateSourceLanguage = source },
            onSelectTarget = { source, code, language, useClipboard ->
                appSettings.recentTranslateLanguages = TranslationPolicy.recordRecent(
                    appSettings.recentTranslateLanguages, code
                )
                appSettings.translateSourceLanguage = source
                closeAllPanels()
                startAiTask(TranslationPolicy.buildTask(source, language), useClipboard)
            },
            onBack = {
                closeAllPanels()
                showAiTools()
            }
        )
        created.onEditorModeChanged = { active -> onEditorModeChanged(created, active) }
        translationPanel = created
        target.addView(created, FrameLayout.LayoutParams(-1, -1))
        onVisibilityChanged()
    }

    private fun showTones() {
        if (!canUseAi()) return
        showPanel("اختر النبرة", 2, TONE_PRESETS.map { (label, prompt) ->
            Action(
                symbol = "◐",
                label = label,
                run = { startAiTask(AiTask.ChangeTone(prompt), false) },
                icon = R.drawable.ic_kb_tone,
                detail = prompt
            )
        }, back = ::showAiTools)
    }

    private fun showPanel(
        title: String,
        columns: Int,
        actions: List<Action>,
        back: () -> Unit = ::closeAllPanels
    ) {
        val target = container() ?: return
        dismissClipboardChip()
        setEmojiVisible(false)
        closeAllPanels()
        val items = actions.map { action ->
            if (action.refresh != null) action
            else action.copy(run = { closeAllPanels(); action.run() })
        }
        val panel = ToolPanel(target.context, title, columns, items, back)
        panel.onActionDragMissed = { action -> action.id?.let { setPendingSwap(it) } }
        panel.onActionSelectionTap = { action -> handleSelectionTap(action) }
        toolsPanel = panel
        target.addView(panel, FrameLayout.LayoutParams(-1, -1))
        onVisibilityChanged()
    }

    private fun buildToolRegistry(): Map<String, ToolDef> = linkedMapOf(
        "tools" to ToolDef(
            "tools", "⊞", "أدوات لوحة المفاتيح", R.drawable.dataapp_ic_keyboard_settings,
            "قائمة أدوات الكيبورد بالكامل", "عام",
            run = {},
            stripRun = { if (toolsPanel == null && translationPanel == null) openTools() else closeAllPanels() }
        ),
        "settings" to ToolDef(
            "settings", "⚙", "الإعدادات", R.drawable.dataapp_ic_keyboard_settings,
            "النسخ الاحتياطي والقاموس والتفضيلات", "عام"
        ) {
            context.startActivity(
                Intent(context, SettingsActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        },
        "translate" to ToolDef(
            "translate", "文", "ترجمة", R.drawable.dataapp_ic_translation,
            "ابحث عن لغة الهدف والمصدر أو ترجم الحافظة", "الكتابة والذكاء", run = ::showLanguages
        ),
        "ai" to ToolDef(
            "ai", "AI", "ذكاء اصطناعي", R.drawable.dataapp_ic_robot_keyboard,
            "الرد وإعادة الصياغة والاختصار وأدوات الكتابة", "الكتابة والذكاء", run = ::showAiTools
        ),
        "proof" to ToolDef(
            "proof", "✓", "تدقيق", R.drawable.dataapp_toolbar_proofread,
            "راجع النص مع معاينة قبل التطبيق", "الكتابة والذكاء"
        ) { startAiTask(AiTask.Proofread, false) },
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
            "نسخ النص المحدد", "تحرير النص", run = copySelectedText
        ),
        "paste" to ToolDef(
            "paste", "▤", "الحافظة", R.drawable.dataapp_toolbar_clipboard,
            "النص الحالي والسجل والمثبّتات", "اللوحة والحافظة"
        ) {
            if (!isClipboardPanelOpen()) {
                closeAllPanels()
                openClipboardPanel()
            } else {
                closeClipboardPanel()
            }
        },
        "emoji" to ToolDef(
            "emoji", "☺", "رموز تعبيرية", R.drawable.dataapp_toolbar_emoji,
            "التصنيفات والأخيرة وألوان البشرة", "اللوحة والحافظة",
            run = { setEmojiVisible(true) },
            stripRun = { setEmojiVisible(!isEmojiVisible()) }
        ),
        "voice" to ToolDef(
            "voice", "◉", "إملاء صوتي", R.drawable.dataapp_toolbar_voice,
            "إدخال النص بالميكروفون", "اللوحة والحافظة", run = startVoice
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
            "auto_proofread", "✓", "اقتراح التدقيق", R.drawable.ic_kb_proof,
            "عرض زر تأكيد التدقيق بعد علامة الترقيم", "إعدادات سريعة",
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
        if (context.theme.resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, value, true)) {
            view.foreground = ContextCompat.getDrawable(context, value.resourceId)
        }
    }

    private fun makeStripSlotView(def: ToolDef): View {
        val density = context.resources.displayMetrics.density
        val pad = (6 * density).toInt()
        return if (def.icon != null) {
            ImageButton(context).apply {
                setImageResource(def.icon)
                imageTintList = ColorStateList.valueOf(Color.WHITE)
                scaleType = ImageView.ScaleType.CENTER_INSIDE
                setPadding(pad, pad, pad, pad)
                setBackgroundResource(R.drawable.tool_circle)
                applySlotChrome(this)
                contentDescription = def.label
            }
        } else {
            TextView(context).apply {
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
        val bar = toolbar() ?: return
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
            slot.setOnDragListener { v, event ->
                when (event.action) {
                    DragEvent.ACTION_DRAG_STARTED -> true
                    DragEvent.ACTION_DRAG_ENTERED -> {
                        v.scaleX = 1.18f
                        v.scaleY = 1.18f
                        true
                    }
                    DragEvent.ACTION_DRAG_EXITED -> {
                        v.scaleX = 1f
                        v.scaleY = 1f
                        true
                    }
                    DragEvent.ACTION_DROP -> {
                        v.scaleX = 1f
                        v.scaleY = 1f
                        val toolId = event.localState as? String
                        val slotIndex = stripButtons.indexOf(v)
                        if (toolId != null && slotIndex >= 0) {
                            setPendingSwap(null)
                            swapStripWithTool(toolId, slotIndex)
                            true
                        } else {
                            false
                        }
                    }
                    DragEvent.ACTION_DRAG_ENDED -> {
                        v.scaleX = 1f
                        v.scaleY = 1f
                        true
                    }
                    else -> true
                }
            }
            row.addView(slot)
            stripButtons.add(slot)
        }
    }

    private fun performStripAction(id: String) {
        if (!isInputActive()) return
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

    private fun setPendingSwap(id: String?) {
        pendingSwapToolId = id
        toolsPanel?.setSelectedActionId(id)
        refreshStripPendingChrome()
    }

    private fun refreshStripPendingChrome() {
        val accent = ContextCompat.getColor(context, R.color.kb_accent)
        val glow = ColorDrawable(Color.argb(80, Color.red(accent), Color.green(accent), Color.blue(accent)))
        stripButtons.forEach { button ->
            if (pendingSwapToolId != null) button.foreground = glow else applySlotChrome(button)
        }
    }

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

    private fun swapStripWithTool(toolId: String, slotIndex: Int) {
        val toolIndex = toolsActionIds.indexOf(toolId)
        if (toolIndex < 0 || slotIndex !in stripActionIds.indices) return
        val displaced = stripActionIds[slotIndex]
        if (displaced == toolId) return
        stripActionIds[slotIndex] = toolId
        toolsActionIds[toolIndex] = displaced
        persistActionOrders()
        renderStripButtons()
        toolsPanel?.setActions(keyboardToolActions())
        updateAiState()
    }

    private fun stripButtonForAction(actionId: String): View? {
        val index = stripActionIds.indexOf(actionId)
        return stripButtons.getOrNull(index)
    }
}
