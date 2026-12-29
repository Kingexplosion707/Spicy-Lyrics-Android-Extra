package com.tx24.spicyplayer.playback

/** A sleep timer that's set: when it pauses the music (elapsed realtime), or after how many songs. */
data class SleepTimer(
    /** 0 when it waits for songs to end. */
    val endsAtMs: Long,
    /** Songs still to play, the one playing included; 0 when it pauses at a set time. */
    val songs: Int = 0,
    /** Once the set time is up, the song playing then may still end. */
    val finishSong: Boolean = false,
) {
    val bySongs: Boolean get() = songs > 0

    /** Whole minutes left, rounded up so it never reads 0 before it ends; 0 when it waits for songs. */
    fun minutesLeft(nowMs: Long): Int =
        if (bySongs) 0 else ((endsAtMs - nowMs + 59_999L) / 60_000L).toInt().coerceAtLeast(0)
}

/**
 * Keeps count for the sleep timer: how long until the music pauses, and how loud it is until then.
 * It touches nothing itself. Whoever runs the timer asks [look] what to do, does it, and asks again
 * after the time it's told, or sooner when the song or playing changes.
 */
class SleepCountdown(
    timer: SleepTimer,
    /** The music fades out over this long before the pause; 0 for no fade. */
    private val fadeMs: Long,
) {
    var timer: SleepTimer = timer
        private set

    /** The song playing, as [look] is told of it. */
    data class Song(val key: String, val positionMs: Long, /** 0 while it isn't known. */ val lengthMs: Long)

    sealed interface Step {
        /** Nothing to do for [ms]. */
        data class Wait(val ms: Long) : Step
        /** The music plays at this share of its volume. */
        data class Fade(val share: Float) : Step
        data object Pause : Step
    }

    private var last: Song? = null
    private var lastAtMs = 0L
    /** When the song went away, while it may still come back. */
    private var goneAtMs: Long? = null

    /** What to do at [nowMs], with [song] playing or paused (null for none). */
    fun look(nowMs: Long, song: Song?, playing: Boolean): Step {
        val before = last
        val sinceMs = nowMs - lastAtMs
        if (timer.bySongs && song == null && before != null) {
            // A player can drop its song for a moment, or between two: only one that stays away has ended.
            val gone = goneAtMs ?: nowMs.also { goneAtMs = it }
            if (nowMs - gone < GONE_MS) return Step.Wait(GONE_MS - (nowMs - gone))
        }
        goneAtMs = null
        val another = before != null && song != null && song.key != before.key
        // A player names a new song before it says where in it it is: the position is still the last one's.
        last = if (another) song.copy(positionMs = 0L) else song
        lastAtMs = nowMs

        if (!timer.bySongs) {
            val left = timer.endsAtMs - nowMs
            // No fade before the song that may still end: it fades as that one does.
            val finishing = timer.finishSong && playing && song != null && song.lengthMs > 0L
            if (!finishing) return approach(left, playing)
            if (left > 0L) return Step.Wait(left)
            timer = SleepTimer(endsAtMs = 0L, songs = 1)
        } else if (before != null && (song?.key != before.key || cameAround(before, song, sinceMs))) {
            timer = timer.copy(songs = timer.songs - 1)
        }
        return when {
            timer.songs <= 0 -> Step.Pause
            another -> Step.Wait(SETTLE_MS)
            timer.songs > 1 || song == null || song.lengthMs <= 0L -> Step.Wait(UNKNOWN_WAIT_MS)
            else -> approach(song.lengthMs - song.positionMs - EARLY_MS, playing)
        }
    }

    /** Puts the pause off by [minutes], or by one more song when it waits for songs. */
    fun extend(minutes: Int) {
        timer = if (timer.bySongs) timer.copy(songs = timer.songs + 1) else timer.copy(endsAtMs = timer.endsAtMs + minutes * 60_000L)
    }

    private fun approach(leftMs: Long, playing: Boolean): Step = when {
        leftMs <= 0L -> Step.Pause
        leftMs > fadeMs || !playing -> Step.Wait(if (leftMs > fadeMs) leftMs - fadeMs else leftMs)
        else -> Step.Fade(leftMs.toFloat() / fadeMs)
    }

    /** The same song from its start again (on repeat): it had run out since it was last seen, and wasn't just sent back. */
    private fun cameAround(before: Song, song: Song, sinceMs: Long): Boolean =
        song.positionMs < before.positionMs && before.lengthMs > 0L &&
            before.positionMs + sinceMs >= before.lengthMs - AROUND_MS

    private companion object {
        /** Waiting for a song to end pauses this much early, so the next one doesn't start. */
        const val EARLY_MS = 1_200L
        /** How close to its end a repeating song must have come to count as ended. */
        const val AROUND_MS = 3_000L
        /** How long a player can be without its song before the song counts as over. */
        const val GONE_MS = 10_000L
        /** How long after a song starts its position can be trusted. */
        const val SETTLE_MS = 1_000L
        /** How long to wait while there's nothing to time: more songs to go, or a length not known yet. */
        const val UNKNOWN_WAIT_MS = 30_000L
    }
}
