package com.tx24.spicyplayer.flipper

/**
 * How a Flipper that isn't paired is looked for. The first looks are at full power, as someone has
 * most likely just switched this on with the Flipper in hand. After those there is usually none
 * around, and every look costs the battery, so they get gentler and rarer, up to a minute apart.
 * [again] starts over, for when the app is opened.
 */
internal class FlipperSearch {
    private var empty = 0

    /** Whether the next look is at full power. */
    val hard: Boolean get() = empty < HARD_LOOKS

    /** A look found nothing: how long to wait before the next one. */
    fun foundNothing(): Long = WAITS_MS[empty.coerceAtMost(WAITS_MS.lastIndex)].also { empty++ }

    fun again() { empty = 0 }

    companion object {
        const val NAME_PREFIX = "Flipper"
        /** How long one look takes. */
        const val LOOK_MS = 12_000L
        private const val HARD_LOOKS = 2
        private val WAITS_MS = longArrayOf(3_000L, 10_000L, 20_000L, 40_000L, 60_000L)

        /**
         * Whether a device sending [name] is a Flipper. One always sends its whole name, so a device
         * sending none isn't one: there's no need to ask Android whether it knows a name for it.
         */
        fun isFlipper(name: String?): Boolean = name?.startsWith(NAME_PREFIX) == true
    }
}
