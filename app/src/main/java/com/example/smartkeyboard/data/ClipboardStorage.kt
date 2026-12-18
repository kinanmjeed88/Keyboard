package com.example.smartkeyboard.data

import kotlinx.coroutines.sync.Mutex

/** Process-local coordination between the IME writer and verified backup restoration. */
internal object ClipboardStorage {
    val mutex = Mutex()
}
