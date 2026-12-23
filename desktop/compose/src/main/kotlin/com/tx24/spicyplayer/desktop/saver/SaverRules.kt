package com.tx24.spicyplayer.desktop.saver

import kotlin.math.abs

/** When the screen saver starts and ends, apart from Windows and the screen. */
internal object SaverRules {
    /** How long after the music stops the screen saver ends and Windows' own timers take over. */
    const val AFTER_MUSIC_MS = 60_000L
    /** A mouse nudged by less than this (a bumped desk, a restless sensor) doesn't end it. */
    const val MOUSE_SLACK_PX = 8

    fun idleLongEnough(settings: SaverSettings, playing: Boolean, idleMs: Int, onBattery: Boolean): Boolean =
        settings.enabled && playing && idleMs >= settings.afterMinutes * 60_000L && (settings.onBattery || !onBattery)

    fun stayAwake(settings: SaverSettings, sincePlayingMs: Long, onBattery: Boolean): Boolean =
        settings.keepAwake && sincePlayingMs < AFTER_MUSIC_MS && (settings.onBattery || !onBattery)

    /** Watches for a key, click, scroll or real mouse movement since it was made. */
    class Touch(private var lastInput: Int, private val mouse: Long) {
        fun touched(input: Int, now: Long): Boolean {
            if (input == lastInput) return false
            lastInput = input
            val dx = abs((now shr 32).toInt() - (mouse shr 32).toInt())
            val dy = abs(now.toInt() - mouse.toInt())
            // Input with the mouse where it was is a key, a click or the wheel.
            return (dx == 0 && dy == 0) || dx >= MOUSE_SLACK_PX || dy >= MOUSE_SLACK_PX
        }
    }
}
