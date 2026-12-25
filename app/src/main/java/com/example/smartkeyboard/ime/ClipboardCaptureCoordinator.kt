package com.example.smartkeyboard.ime

import java.security.MessageDigest

/** Where an observed primary clip comes from; drives the store decision. */
enum class CaptureSource {
    /** System `OnPrimaryClipChangedListener` fired: a fresh copy action happened. */
    LISTENER,

    /** This keyboard just set the primary clip via its own copy action. */
    OWN_COPY,

    /** Recovery read (session start, panel open, listener registration, history just enabled). */
    POLL
}

/**
 * Fingerprint of a primary clip's texts: SHA-256 (hex) over the trimmed texts joined with a
 * NUL separator, so item boundaries matter. Only the hash is ever persisted — never clip text.
 */
object ClipFingerprint {

    fun raw(texts: List<String>): String =
        texts.joinToString(separator = "\u0000") { it.trim() }

    fun hash(texts: List<String>): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw(texts).toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }
}

/**
 * Single decision point for whether an observed primary clip enters encrypted history.
 *
 * Why this exists: the system clipboard retains only the newest clip, so captures must be
 * decided the moment a clip is observed. Listener events are authoritative fresh copies;
 * polls only recover the newest clip and must not re-add (or resurrect after deletion) the
 * clip that was last stored — hence the persisted fingerprint hash.
 *
 * The coordinator's own emissions are de-duplicated too: when this keyboard copies text it
 * records an [CaptureSource.OWN_COPY] decision immediately, and the listener echo that
 * follows within [ECHO_WINDOW_MS] for the identical text is recognised and skipped.
 * A later genuine copy of the same text (outside the window, or via another listener
 * event) is stored again.
 */
class ClipboardCaptureCoordinator(
    initialFingerprintHash: String?,
    private val persistHash: (String?) -> Unit,
    private val nowMillis: () -> Long = { System.currentTimeMillis() }
) {
    private var lastStoredHash: String? = initialFingerprintHash?.takeIf { it.isNotEmpty() }
    private var lastStoredAtMillis: Long = 0L
    private var lastSource: CaptureSource? = null

    /**
     * Decides which of [texts] to store for [source]. Returns the texts to add to history
     * (usually all of them or none) and advances/persists the stored fingerprint on store.
     * When history is disabled nothing is stored and the fingerprint is **not** advanced,
     * so the first poll after enabling still captures the then-current clip.
     */
    @Synchronized
    fun decide(texts: List<String>, source: CaptureSource, historyEnabled: Boolean): List<String> {
        val clean = texts.filter { it.isNotBlank() }
        if (clean.isEmpty() || !historyEnabled) return emptyList()
        val hash = ClipFingerprint.hash(clean)
        val now = nowMillis()
        if (isOwnCopyEcho(hash, source, now)) return emptyList()
        val shouldStore = when (source) {
            CaptureSource.LISTENER -> true
            CaptureSource.OWN_COPY ->
                !(hash == lastStoredHash && withinEchoWindow(now))
            CaptureSource.POLL -> hash != lastStoredHash
        }
        if (!shouldStore) return emptyList()
        lastStoredHash = hash
        lastStoredAtMillis = now
        lastSource = source
        persistHash(hash)
        return clean
    }

    /**
     * After the user clears history, remember the then-current clip's hash WITHOUT storing
     * it: subsequent polls keep skipping it until the clipboard actually changes, so
     * clearing is never undone by a recovery poll.
     */
    @Synchronized
    fun onHistoryCleared(currentTexts: List<String>) {
        val clean = currentTexts.filter { it.isNotBlank() }
        lastStoredHash = if (clean.isEmpty()) null else ClipFingerprint.hash(clean)
        lastStoredAtMillis = nowMillis()
        lastSource = CaptureSource.POLL
        persistHash(lastStoredHash)
    }

    private fun isOwnCopyEcho(hash: String, source: CaptureSource, now: Long): Boolean =
        source == CaptureSource.LISTENER &&
            lastSource == CaptureSource.OWN_COPY &&
            hash == lastStoredHash &&
            withinEchoWindow(now)

    private fun withinEchoWindow(now: Long): Boolean =
        lastStoredAtMillis > 0L && (now - lastStoredAtMillis) in 0..ECHO_WINDOW_MS

    companion object {
        const val ECHO_WINDOW_MS = 2_000L
    }
}
