package com.tx24.spicyplayer.playback

import android.os.Handler
import android.os.SystemClock

/**
 * Takes a player's updates ([take]): at once, or, in a burst, once for all that arrive within
 * [APART_MS] of the last time (Spotify sends dozens within a fifth of a second at a song change or
 * seek). Nothing is lost: each report carries its own time, and the last one is the one that
 * counts. Main thread.
 */
internal class UpdateBurst(private val main: Handler, private val take: () -> Unit) {
    private var waiting = false
    private var takenAt = 0L
    private val run = Runnable {
        waiting = false
        takenAt = SystemClock.elapsedRealtime()
        take()
    }

    fun ask() {
        if (waiting) return
        val since = SystemClock.elapsedRealtime() - takenAt
        if (since >= APART_MS) {
            run.run()
        } else {
            waiting = true
            main.postDelayed(run, APART_MS - since)
        }
    }

    fun cancel() {
        main.removeCallbacks(run)
        waiting = false
    }

    private companion object {
        const val APART_MS = 40L
    }
}
