package com.tx24.spicyplayer.aod

import android.content.SharedPreferences
import java.util.Calendar

/**
 * When the always-on display may be up (Settings → Device → Always-on display → When it shows):
 * only with music playing, for so long at a time, and not in the night. By default always.
 *
 * [AlwaysOnService] asks as the screen turns off ([comesUp]); the display itself keeps asking while
 * it's up ([rests]), goes dark when its time is over and lets the screen turn off.
 */
internal data class AodHours(
    /** It comes up only while music plays, and goes once that has been quiet for [SILENCE_MS]. */
    val onlyWithMusic: Boolean = false,
    /** How long it stays, from when it came up or was last touched; 0 for as long as it's left. */
    val offAfterMs: Long = 0L,
    /** From and until which minute of the day it stays off, over midnight when the first is the later; null without such hours. */
    val night: Pair<Int, Int>? = null,
) {
    /** Any of it is set: a display that may always be up needs no looking after. */
    val limited: Boolean get() = onlyWithMusic || offAfterMs > 0L || night != null

    /** Whether it comes up as the screen turns off; [playing] is only asked when it matters. */
    fun comesUp(minuteOfDay: Int, playing: () -> Boolean): Boolean =
        !isNight(minuteOfDay) && (!onlyWithMusic || playing())

    /** Whether its time is over, up for [upMs] and without music for [silentMs] (0 while it plays). */
    fun rests(minuteOfDay: Int, upMs: Long, silentMs: Long): Boolean =
        isNight(minuteOfDay) || (offAfterMs > 0L && upMs >= offAfterMs) || (onlyWithMusic && silentMs >= SILENCE_MS)

    private fun isNight(minuteOfDay: Int): Boolean {
        val (from, until) = night ?: return false
        return if (from <= until) minuteOfDay in from until until else minuteOfDay >= from || minuteOfDay < until
    }

    companion object {
        const val PREF_ONLY_MUSIC = "aodOnlyMusic"
        const val PREF_OFF_AFTER = "aodOffAfter"
        const val PREF_NIGHT = "aodNightOff"
        const val PREF_NIGHT_FROM = "aodNightFrom"
        const val PREF_NIGHT_UNTIL = "aodNightUntil"

        /** The night unless other hours are picked: 11 in the evening to 7 in the morning. */
        const val NIGHT_FROM = 23 * 60
        const val NIGHT_UNTIL = 7 * 60
        const val DAY_MINUTES = 24 * 60

        /** The choices for how long it stays, in minutes; 0 is no end. */
        val OFF_AFTER = listOf(0, 5, 10, 15, 30, 60, 120, 240)

        /** A pause this long counts as the music being over: changing songs, or a short stop, doesn't. */
        const val SILENCE_MS = 2 * 60_000L

        fun from(prefs: SharedPreferences) = AodHours(
            onlyWithMusic = prefs.getBoolean(PREF_ONLY_MUSIC, false),
            offAfterMs = prefs.getInt(PREF_OFF_AFTER, 0).coerceAtLeast(0) * 60_000L,
            night = if (prefs.getBoolean(PREF_NIGHT, false)) {
                prefs.getInt(PREF_NIGHT_FROM, NIGHT_FROM) to prefs.getInt(PREF_NIGHT_UNTIL, NIGHT_UNTIL)
            } else null,
        )

        fun minuteOfDay(now: Calendar = Calendar.getInstance()): Int =
            now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)
    }
}
