package com.example.smartkeyboard.ime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClipboardCaptureCoordinatorTest {

    private class Harness(initialHash: String? = null) {
        var now = 1_000_000L
        var persisted: String? = initialHash
        val coordinator = ClipboardCaptureCoordinator(
            initialFingerprintHash = initialHash,
            persistHash = { persisted = it },
            nowMillis = { now }
        )
    }

    @Test
    fun pollStoresANewClipOnceAndPersistsItsHash() {
        val h = Harness()
        val texts = listOf("نسخة أولى")
        assertEquals(texts, h.coordinator.decide(texts, CaptureSource.POLL, historyEnabled = true))
        assertEquals(ClipFingerprint.hash(texts), h.persisted)
        assertEquals(
            emptyList<String>(),
            h.coordinator.decide(texts, CaptureSource.POLL, historyEnabled = true)
        )
    }

    @Test
    fun pollAfterProcessRestartDoesNotResurrectStoredClip() {
        val texts = listOf("حذفها المستخدم")
        val first = Harness()
        first.coordinator.decide(texts, CaptureSource.LISTENER, historyEnabled = true)
        // New coordinator instance restored from the persisted hash (process death).
        val restarted = Harness(initialHash = first.persisted)
        assertEquals(
            emptyList<String>(),
            restarted.coordinator.decide(texts, CaptureSource.POLL, historyEnabled = true)
        )
        // A fresh copy of the same text via the listener still counts.
        assertEquals(
            texts,
            restarted.coordinator.decide(texts, CaptureSource.LISTENER, historyEnabled = true)
        )
    }

    @Test
    fun ownCopyEchoFromListenerIsSkippedOnlyWithinWindow() {
        val h = Harness()
        val texts = listOf("نص نسخته اللوحة")
        assertEquals(
            texts, h.coordinator.decide(texts, CaptureSource.OWN_COPY, historyEnabled = true)
        )
        h.now += 500
        assertEquals(
            emptyList<String>(),
            h.coordinator.decide(texts, CaptureSource.LISTENER, historyEnabled = true)
        )
        h.now += ClipboardCaptureCoordinator.ECHO_WINDOW_MS + 1
        assertEquals(
            texts, h.coordinator.decide(texts, CaptureSource.LISTENER, historyEnabled = true)
        )
    }

    @Test
    fun disabledHistoryStoresNothingAndDoesNotAdvanceFingerprint() {
        val h = Harness()
        val texts = listOf("نسخ أثناء التعطيل")
        assertEquals(
            emptyList<String>(),
            h.coordinator.decide(texts, CaptureSource.LISTENER, historyEnabled = false)
        )
        assertEquals(null, h.persisted)
        // First poll after enabling still captures it.
        assertEquals(texts, h.coordinator.decide(texts, CaptureSource.POLL, historyEnabled = true))
    }

    @Test
    fun historyClearedGuardsCurrentClipUntilClipboardChanges() {
        val h = Harness()
        val current = listOf("المقطع الحالي")
        h.coordinator.decide(current, CaptureSource.LISTENER, historyEnabled = true)
        h.coordinator.onHistoryCleared(current)
        assertEquals(
            emptyList<String>(),
            h.coordinator.decide(current, CaptureSource.POLL, historyEnabled = true)
        )
        val next = listOf("مقطع جديد")
        assertEquals(next, h.coordinator.decide(next, CaptureSource.POLL, historyEnabled = true))
    }

    @Test
    fun fingerprintHashIsStableBoundedAndKnown() {
        // SHA-256("abc") — the well-known NIST example digest.
        assertEquals(
            "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
            ClipFingerprint.hash(listOf("abc"))
        )
        assertNotEquals(
            ClipFingerprint.hash(listOf("أب")),
            ClipFingerprint.hash(listOf("أ", "ب"))
        )
        assertEquals(
            ClipFingerprint.hash(listOf(" أ ", "ب ")),
            ClipFingerprint.hash(listOf("أ", "ب"))
        )
        assertTrue(ClipFingerprint.hash(listOf("x")).length == 64)
    }

    @Test
    fun blankTextsNeverStore() {
        val h = Harness()
        assertEquals(
            emptyList<String>(),
            h.coordinator.decide(listOf("", "  "), CaptureSource.LISTENER, historyEnabled = true)
        )
        assertEquals(null, h.persisted)
    }
}
