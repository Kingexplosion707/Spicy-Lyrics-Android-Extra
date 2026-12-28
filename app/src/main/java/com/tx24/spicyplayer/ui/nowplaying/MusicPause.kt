package com.tx24.spicyplayer.ui.nowplaying

/**
 * Whether the music is paused, for the loops that hold their frame with it ([MotionCovers]), from
 * the two places that follow the player:
 *
 * - the lyrics screen, whose word counts only while it's on screen. It stops hearing the player
 *   once it's left, so what it last said goes stale: trusted for longer, a song paused as the
 *   screen was left kept the wallpaper's and the always-on display's Canvas frozen until the
 *   screen was opened again;
 * - the background follower (the wallpaper, the always-on display, the overlay), which hears the
 *   player for as long as any of them is on.
 */
internal class MusicPause {
    /** The lyrics screen is on screen. */
    var screenShown = false
    /** What the lyrics screen last said. */
    var screenPaused = false
    /** What the background follower last heard, or null while nothing follows. */
    var followedPaused: Boolean? = null

    val paused: Boolean get() = if (screenShown) screenPaused else followedPaused ?: false
}
