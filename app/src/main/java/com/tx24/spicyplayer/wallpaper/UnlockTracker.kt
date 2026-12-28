package com.tx24.spicyplayer.wallpaper

/**
 * When the wallpaper's unlock animation holds its locked look and when it plays ([UnlockMotion]),
 * from what Android tells a wallpaper: the screen turning off, the wallpaper coming on screen, and
 * the phone being unlocked.
 *
 * Those come in no fixed order. The unlock can be told before the wallpaper shows (a fingerprint on
 * a dark screen, or leaving the always-on display), and for a moment after it the keyguard still
 * says it's locked. So an unlock nobody saw is owed for [OWED_MS] and played once the wallpaper
 * shows, and the keyguard isn't believed for [SETTLE_MS] after an unlock: believing it then put the
 * locked look back with nothing left to lift it.
 *
 * Each function answers whether the animation plays now. Main thread.
 */
internal class UnlockTracker(private val now: () -> Long) {
    /** The locked look holds. */
    var locked = false
        private set
    private var shown = false
    private var unlockedAt = NEVER
    private var owedUntil = NEVER

    /** The wallpaper starts, with the phone locked or not. */
    fun start(keyguardLocked: Boolean) {
        locked = keyguardLocked
    }

    fun screenOff() {
        locked = true
        unlockedAt = NEVER
        owedUntil = NEVER
    }

    fun shown(keyguardLocked: Boolean): Boolean {
        shown = true
        val at = now()
        if (at <= owedUntil) {
            owedUntil = NEVER
            return true
        }
        if (keyguardLocked && at - unlockedAt > SETTLE_MS) {
            locked = true
            return false
        }
        // Unlocked with no word of it (no lock screen set, say).
        if (!locked) return false
        return unlocked()
    }

    fun hidden() {
        shown = false
    }

    /** The phone was unlocked: Android said so, or the keyguard was seen to have gone. */
    fun unlocked(): Boolean {
        if (!locked) return false
        locked = false
        unlockedAt = now()
        if (!shown) owedUntil = unlockedAt + OWED_MS
        return shown
    }

    companion object {
        private const val NEVER = Long.MIN_VALUE / 2
        /** How long after an unlock the keyguard may still say it's locked. */
        const val SETTLE_MS = 2_000L
        /** An unlock seen this late by the wallpaper (an app was open) is old news. */
        const val OWED_MS = 2_000L
    }
}
