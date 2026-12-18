package com.example.smartkeyboard.backup

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Process-local, data-free notification; the running IME re-reads verified persistent state. */
object BackupRestoreEvents {
    private val changes = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val dataChanged: SharedFlow<Unit> = changes.asSharedFlow()

    internal fun notifyDataChanged() {
        changes.tryEmit(Unit)
    }
}
