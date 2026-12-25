package com.example.smartkeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardCapturePolicyTest {
    @Test
    fun pollStoresANewClipOnce() {
        val texts = listOf("نسخة أولى")
        assertEquals(texts, ClipboardCapturePolicy.textsToStoreOnPoll(texts, null))
        val stored = ClipboardCapturePolicy.fingerprint(texts)
        assertEquals(emptyList<String>(), ClipboardCapturePolicy.textsToStoreOnPoll(texts, stored))
    }

    @Test
    fun pollStoresAgainAfterTheClipChanges() {
        val first = listOf("أول نص")
        val second = listOf("ثاني نص")
        val stored = ClipboardCapturePolicy.fingerprint(first)
        assertEquals(second, ClipboardCapturePolicy.textsToStoreOnPoll(second, stored))
    }

    @Test
    fun fingerprintKeepsItemBoundariesAndTrims() {
        assertEquals(
            ClipboardCapturePolicy.fingerprint(listOf("أ", "ب")),
            ClipboardCapturePolicy.fingerprint(listOf(" أ ", "ب "))
        )
        assertTrue(
            ClipboardCapturePolicy.fingerprint(listOf("أب")) !=
                ClipboardCapturePolicy.fingerprint(listOf("أ", "ب"))
        )
    }

    @Test
    fun blankTextsAreNeverStored() {
        assertEquals(
            emptyList<String>(),
            ClipboardCapturePolicy.textsToStoreOnPoll(listOf("", "   "), null)
        )
        assertEquals(
            listOf("نص"),
            ClipboardCapturePolicy.textsToStoreOnPoll(listOf(" ", "نص"), null)
        )
    }
}
