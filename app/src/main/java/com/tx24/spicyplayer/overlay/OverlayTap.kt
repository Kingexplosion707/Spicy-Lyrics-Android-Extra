package com.tx24.spicyplayer.overlay

import kotlin.math.abs

/** What a tap on the lyrics overlay does, or two of them. */
internal enum class OverlayTap(val label: String) {
    Nothing("Nothing"),
    Lyrics("Open the lyrics"),
    PlayPause("Play or pause"),
    Next("Next song"),
    Previous("Previous song"),
    Size("Change the size"),
    Hide("Hide until the next song"),
}

/** What a finger that went [dx], [dy] px across the overlay asks for: [least] px to the left is the next song, to the right the one before. */
internal fun swiped(dx: Float, dy: Float, least: Float): OverlayTap = when {
    abs(dx) < least || abs(dx) < 2f * abs(dy) -> OverlayTap.Nothing
    dx < 0f -> OverlayTap.Next
    else -> OverlayTap.Previous
}
