package com.tx24.spicyplayer.shade

/**
 * Keeps a control centre that crashes from locking anyone out of their phone's own: each crash
 * with it switched on is noted ([record]), and after [LIMIT] within [WINDOW_MS] it stays off until
 * it's switched on again by hand. A crash also takes its windows with it, so the phone's own shade
 * works at once either way.
 */
object ShadeGuard {
    const val LIMIT = 2
    const val WINDOW_MS = 10 * 60_000L

    /** The crash times kept after one at [now]: stored as numbers joined by commas. */
    fun record(stored: String, now: Long): String =
        (recent(stored, now) + now).takeLast(LIMIT).joinToString(",")

    /** It has crashed too often to come back by itself. */
    fun tripped(stored: String, now: Long): Boolean = recent(stored, now).size >= LIMIT

    private fun recent(stored: String, now: Long): List<Long> =
        stored.split(',').mapNotNull { it.trim().toLongOrNull() }.filter { now - it in 0..WINDOW_MS }
}
