package com.example.smartkeyboard.data

import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Process-local, data-free notification; running components re-read verified Room state. */
object KeyboardDataEvents {
    private val changes = MutableSharedFlow<Unit>(replay = 1, extraBufferCapacity = 1)
    val dataChanged: SharedFlow<Unit> = changes.asSharedFlow()

    internal fun notifyDataChanged() {
        changes.tryEmit(Unit)
    }
}
