package com.tx24.spicyplayer.edge

/**
 * When the light over every app shows ([EdgeOverlayService]): while the phone plays sound that can
 * be heard, for a moment into a quiet stretch, and never once nothing plays. Android says whether
 * any app is playing ([sounding]); whether there's anything to hear in it comes from [heard].
 *
 * Where Android won't hand over the sound at all, something playing out loud is enough. That's
 * when it refuses outright, or has never given anything but silence on this phone ([everHeard])
 * though something has played for [DEAF_AFTER_MS]; once anything has been heard, silence is taken
 * as silence.
 */
class EdgeShow(everHeard: Boolean = false) {
    /** Android has handed over sound at some time. */
    var everHeard = everHeard
        private set
    /** How much of the light shows, 0 to 1. */
    var presence = 0f
        private set
    /** Some app is playing. */
    var sounding = false
        private set
    private var soundingSince = NEVER
    private var heardAt = NEVER

    fun sounding(on: Boolean, now: Long) {
        if (on && !sounding) soundingSince = now
        sounding = on
    }

    /** There was something to hear at [at]: on this phone, or ([elsewhere]) on the laptop, which says nothing about what Android hands over. */
    fun heard(at: Long, elsewhere: Boolean = false) {
        heardAt = maxOf(heardAt, at)
        if (!elsewhere) everHeard = true
    }

    /** The sound can't be heard, though something plays: the light moves by itself. [aloud]: Android says music is on and the volume is up. */
    fun deaf(now: Long, refused: Boolean, aloud: Boolean): Boolean =
        sounding && aloud && (refused || (!everHeard && now - soundingSince > DEAF_AFTER_MS))

    /** Whether it should be up at [now]. */
    fun wanted(now: Long, refused: Boolean, aloud: Boolean): Boolean =
        sounding && (now - heardAt < HOLD_MS || deaf(now, refused, aloud))

    /** Moves [presence] on by [dt] seconds; false once there's nothing left to draw. */
    fun step(dt: Float, wanted: Boolean): Boolean {
        presence = (presence + if (wanted) dt / FADE_IN_S else -dt / FADE_OUT_S).coerceIn(0f, 1f)
        return wanted || presence > 0f
    }

    /** Gone at once: the screen turned off, or the lock screen came up. */
    fun cut() {
        presence = 0f
    }

    /** How long until the next listen while nothing shows: soon after a player starts, rarely once it has stayed silent. */
    fun waitMs(now: Long): Long {
        val quietFor = now - maxOf(soundingSince, heardAt)
        return when {
            quietFor < 3_000L -> 80L
            quietFor < 20_000L -> 250L
            else -> 500L
        }
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2
        /** A pause in the sound shorter than this leaves the light up. */
        const val HOLD_MS = 1_500L
        const val DEAF_AFTER_MS = 4_000L
        private const val FADE_IN_S = 0.5f
        private const val FADE_OUT_S = 0.9f
    }
}
