package com.tx24.spicyplayer.nearby

import kotlin.math.abs

/**
 * Where in a song a recording began, as the native library found it (`native/src/nearby.rs`):
 * the best place with how much speaks for it, and the best one elsewhere (a repeated chorus, or
 * chance).
 */
internal data class SongPlace(val offsetMs: Double, val score: Float, val secondMs: Double, val secondScore: Float) {
    /** Beyond chance on its own: another song has never come near it. */
    val sure: Boolean get() = score >= SURE_SCORE && score >= SURE_RATIO * secondScore
    /** Worth something once another recording agrees. */
    val likely: Boolean get() = score >= LIKELY_SCORE

    /** The place within [slackMs] of [expectedMs], when enough speaks for one there; else null. */
    fun near(expectedMs: Double, slackMs: Double): Double? = when {
        likely && abs(offsetMs - expectedMs) <= slackMs -> offsetMs
        secondScore >= LIKELY_SCORE && abs(secondMs - expectedMs) <= slackMs -> secondMs
        else -> null
    }

    companion object {
        /** From trials on real recordings through echo and noise: chance stays under 16, and under 1.8 times its second. */
        const val SURE_SCORE = 22f
        const val SURE_RATIO = 2f
        const val LIKELY_SCORE = 5f
        /** For picking a song out of many with no name to go by. */
        const val STRANGER_SCORE = 34f

        fun of(packed: FloatArray?): SongPlace? =
            packed?.takeIf { it.size >= 4 }?.let { SongPlace(it[0].toDouble(), it[1], it[2].toDouble(), it[3]) }
    }
}

/**
 * Settles where a song is from several recordings, none of them sure: two that share no sound
 * and put the song's start at the same moment are right, since chance doesn't repeat itself.
 * Times are the phone's elapsed clock; the answer is when the song's first moment was.
 */
internal class PlaceFinder {
    private class Vote(val from: Double, val to: Double, val startsAt: Double, val weight: Float)
    private val votes = ArrayList<Vote>()

    /** Takes a recording's [place], heard [fromMs] to [toMs]; the song's start once it's settled. */
    fun add(fromMs: Double, toMs: Double, place: SongPlace?): Double? {
        if (place == null) return null
        if (place.sure) return fromMs - place.offsetMs
        val new = listOfNotNull(
            Vote(fromMs, toMs, fromMs - place.offsetMs, place.score).takeIf { place.likely },
            Vote(fromMs, toMs, fromMs - place.secondMs, place.secondScore).takeIf { it.weight >= SongPlace.LIKELY_SCORE },
        )
        val agreed = new.flatMap { n ->
            votes.filter { (it.to <= n.from || it.from >= n.to) && abs(it.startsAt - n.startsAt) <= AGREE_MS }.map { it to n }
        }.maxByOrNull { (a, b) -> a.weight + b.weight }
        votes += new
        return agreed?.let { (a, b) -> (a.startsAt * a.weight + b.startsAt * b.weight) / (a.weight + b.weight) }
    }

    private companion object {
        const val AGREE_MS = 90.0
    }
}
