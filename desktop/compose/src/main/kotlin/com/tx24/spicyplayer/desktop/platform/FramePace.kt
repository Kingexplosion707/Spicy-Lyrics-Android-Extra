package com.tx24.spicyplayer.desktop.platform

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first

/**
 * One pulse for everything that animates to follow while the screen saver shows: 60 frames a
 * second, all on the same ones, rather than each asking for every frame a 144 Hz screen has.
 * Off, [await] doesn't wait.
 */
object FramePace {
    private const val INTERVAL_NS = 1_000_000_000L / 60
    @Volatile private var pulse: MutableStateFlow<Long>? = null

    fun start() {
        if (pulse != null) return
        val ticks = MutableStateFlow(0L)
        pulse = ticks
        Thread({
            var next = System.nanoTime()
            while (pulse === ticks) {
                next = maxOf(next + INTERVAL_NS, System.nanoTime())
                val wait = next - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                ticks.value++
            }
        }, "frame-pace").apply { isDaemon = true }.start()
    }

    fun stop() {
        val ticks = pulse ?: return
        pulse = null
        ticks.value++ // lets go of whoever waits
    }

    suspend fun await() {
        val ticks = pulse ?: return
        val seen = ticks.value
        ticks.first { it != seen }
    }
}
