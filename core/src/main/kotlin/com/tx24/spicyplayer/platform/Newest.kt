package com.tx24.spicyplayer.platform

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

/**
 * Hands on what keeps changing (a slider's level under the finger, the line being sung) by way of
 * [runs]: each is a call to another process, too slow to make for every change on the thread that
 * draws. While one is waiting its turn only the newest is kept, so nothing falls behind and the
 * last one always arrives.
 */
class Newest(private val runs: Executor) {
    private val next = AtomicReference<(() -> Unit)?>()

    fun send(act: () -> Unit) {
        if (next.getAndSet(act) == null) runs.execute { next.getAndSet(null)?.invoke() }
    }
}
