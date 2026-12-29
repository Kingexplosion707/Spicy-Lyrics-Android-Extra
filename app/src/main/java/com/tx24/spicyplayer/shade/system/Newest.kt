package com.tx24.spicyplayer.shade.system

import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicReference

/**
 * Hands the phone what a finger keeps changing, like a slider's level, by way of [runs]: each is a
 * call to another process, too slow to make for every move of the finger on the thread that draws.
 * While one is waiting its turn only the newest is kept, so the phone never falls behind the finger
 * and always ends where it left.
 */
internal class Newest(private val runs: Executor) {
    private val next = AtomicReference<(() -> Unit)?>()

    fun send(act: () -> Unit) {
        if (next.getAndSet(act) == null) runs.execute { next.getAndSet(null)?.invoke() }
    }
}
