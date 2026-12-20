package com.example.smartkeyboard.ime

import android.text.InputType
import android.view.inputmethod.EditorInfo
import com.example.smartkeyboard.keyboard.ShiftController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ImePolicyTest {
    @Test
    fun enterHonorsActionFlagsAndMultiline() {
        val send = EditorActionPolicy.resolve(
            EditorInfo.IME_ACTION_SEND,
            InputType.TYPE_CLASS_TEXT
        )
        assertEquals(EditorInfo.IME_ACTION_SEND, send.editorAction)
        assertEquals("➤", send.label)

        val search = EditorActionPolicy.resolve(
            EditorInfo.IME_ACTION_SEARCH,
            InputType.TYPE_CLASS_TEXT
        )
        assertEquals(EditorInfo.IME_ACTION_SEARCH, search.editorAction)
        assertEquals("⌕", search.label)

        val noEnter = EditorActionPolicy.resolve(
            EditorInfo.IME_ACTION_SEND or EditorInfo.IME_FLAG_NO_ENTER_ACTION,
            InputType.TYPE_CLASS_TEXT
        )
        assertNull(noEnter.editorAction)
        assertEquals("↵", noEnter.label)

        val multiline = EditorActionPolicy.resolve(
            EditorInfo.IME_ACTION_UNSPECIFIED,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        )
        assertNull(multiline.editorAction)

        val explicitDone = EditorActionPolicy.resolve(
            EditorInfo.IME_ACTION_DONE,
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        )
        assertEquals(EditorInfo.IME_ACTION_DONE, explicitDone.editorAction)
    }

    @Test
    fun customEditorLabelIsBoundedAndUsed() {
        val result = EditorActionPolicy.resolve(
            EditorInfo.IME_ACTION_UNSPECIFIED,
            InputType.TYPE_CLASS_TEXT,
            actionLabel = "  إرسال رسالة طويلة  ",
            actionId = 42
        )
        assertEquals(42, result.editorAction)
        assertEquals("إرسال رسالة", result.label)
    }

    @Test
    fun privacyControlsAreIndependent() {
        val normal = InputHelper.evaluate(InputType.TYPE_CLASS_TEXT, 0, null)
        assertFalse(normal.sensitive)
        assertFalse(normal.learningBlocked)
        assertFalse(normal.suggestionsBlocked)
        assertFalse(normal.clipboardBlocked)
        assertFalse(normal.manualAiBlocked)
        assertFalse(normal.automaticAiBlocked)

        val noLearning = InputHelper.evaluate(
            InputType.TYPE_CLASS_TEXT,
            EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING,
            null
        )
        assertFalse("NO_PERSONALIZED_LEARNING is not a password signal", noLearning.sensitive)
        assertTrue(noLearning.learningBlocked)
        assertFalse(noLearning.suggestionsBlocked)
        assertFalse(noLearning.clipboardBlocked)
        assertFalse(noLearning.manualAiBlocked)
        assertTrue(noLearning.automaticAiBlocked)

        val noSuggestions = InputHelper.evaluate(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS,
            0,
            null
        )
        assertFalse(noSuggestions.sensitive)
        assertFalse(noSuggestions.learningBlocked)
        assertTrue(noSuggestions.suggestionsBlocked)
        assertFalse(noSuggestions.clipboardBlocked)
        assertFalse(noSuggestions.manualAiBlocked)
        assertTrue(noSuggestions.automaticAiBlocked)
    }

    @Test
    fun passwordsAndUnknownEditorsFailClosedForAnalysis() {
        val password = InputHelper.evaluate(
            InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD,
            0,
            null
        )
        assertTrue(password.sensitive)
        assertTrue(password.learningBlocked)
        assertTrue(password.suggestionsBlocked)
        assertTrue(password.clipboardBlocked)
        assertTrue(password.manualAiBlocked)
        assertTrue(password.automaticAiBlocked)

        val unknown = InputHelper.evaluate(null, null, null)
        assertTrue(unknown.sensitive)
        assertTrue(unknown.manualAiBlocked)
        assertTrue(unknown.clipboardBlocked)
    }

    @Test
    fun financialAndVerificationHintsBlockSensitiveFieldsWithoutFalsePositives() {
        val noSuggestionsFlags = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        for (hint in listOf("OTP", "Card CVV", "IBAN", "رقم البطاقة", "رمز التحقق", "كود التحقق")) {
            val policy = InputHelper.evaluate(noSuggestionsFlags, 0, hint)
            assertTrue("Expected sensitive policy for '$hint'", policy.sensitive)
            assertTrue(policy.clipboardBlocked)
            assertTrue(policy.manualAiBlocked)
        }

        val ordinary = InputHelper.evaluate(noSuggestionsFlags, 0, "تحقق من رسالتك قبل الإرسال")
        assertFalse("Ordinary hint must not be falsely classified as a secret", ordinary.sensitive)
        assertFalse(ordinary.manualAiBlocked)
    }

    @Test
    fun prefixRetainsArabicMarksAndApostrophes() {
        val text = "قال reader's بَ"
        assertEquals("بَ", text.substring(InputHelper.wordStartBefore(text)))
        assertEquals("reader's", "x reader's".substring(InputHelper.wordStartBefore("x reader's")))
    }
}

class BackspacePolicyTest {
    @Test
    fun deletesUserPerceivedClusters() {
        assertEquals(1, BackspacePolicy.deletionLength("ab"))
        assertEquals(2, BackspacePolicy.deletionLength("😀"))
        assertEquals(2, BackspacePolicy.deletionLength("e\u0301"))
        assertEquals(2, BackspacePolicy.deletionLength("بَ"))
        assertEquals(5, BackspacePolicy.deletionLength("👩‍💻"))
        assertEquals(4, BackspacePolicy.deletionLength("🇺🇸"))
        assertEquals(2, BackspacePolicy.deletionLength("🇺🇸🇨"))
        assertEquals(3, BackspacePolicy.deletionLength("1️⃣"))
        assertEquals(2, BackspacePolicy.deletionLength("\r\n"))
        assertEquals(0, BackspacePolicy.deletionLength(""))
    }
}

class ShiftControllerTest {
    @Test
    fun oneShotAndDoubleTapCapsAreDeterministic() {
        val controller = ShiftController(doubleTapWindowMs = 300)
        assertEquals(ShiftController.State(true, false), controller.onShiftClick(100))
        assertEquals(ShiftController.State(false, false), controller.onCharacterCommitted())

        controller.onShiftClick(1000)
        assertEquals(ShiftController.State(true, true), controller.onShiftClick(1100))
        assertEquals(ShiftController.State(true, true), controller.onCharacterCommitted())
        assertEquals(ShiftController.State(false, false), controller.onShiftClick(2000))
    }
}

class AutoProofPolicyTest {
    @Test
    fun punctuationSchedulesAndSentenceRangeIsExact() {
        assertTrue(AutoProofPolicy.shouldSchedule("مرحبا."))
        assertTrue(AutoProofPolicy.shouldSchedule("هل أنت جاهز؟"))
        assertFalse(AutoProofPolicy.shouldSchedule("مرحبا"))
        assertFalse(AutoProofPolicy.shouldSchedule("..."))

        val text = "جملة أولى. جملة ثانية؟"
        val sentence = AutoProofPolicy.currentSentence(text)!!
        assertEquals("جملة ثانية؟", sentence.text)
        assertEquals(text.indexOf("جملة ثانية"), sentence.start)
        assertEquals(text.length, sentence.start + sentence.text.length)
    }
}
