package com.tx24.spicyplayer.ui.settings

/** The most frames a second that something always moving draws; [stepNs] is the least time from one to the next. */
enum class FrameLimit(val label: String, internal val stepNs: Long) {
    // A little under each rate's own step, for a screen whose frames come a touch early.
    Saver("30", 31_000_000L),
    Usual("60", 15_000_000L),
    Screen("As the screen", 0L),
}
