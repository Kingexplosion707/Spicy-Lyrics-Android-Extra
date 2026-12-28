package com.tx24.spicyplayer.ui.nowplaying

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPauseTest {
    @Test
    fun `a song paused as the lyrics screen was left does not hold the wallpaper once it plays again`() {
        val pause = MusicPause()
        pause.screenShown = true
        pause.screenPaused = true
        pause.followedPaused = true
        assertTrue(pause.paused)
        // Left for the music app, which plays: the lyrics screen no longer hears it.
        pause.screenShown = false
        pause.followedPaused = false
        assertFalse(pause.paused)
    }

    @Test
    fun `the background follower's pause holds the loops with the lyrics screen closed`() {
        val pause = MusicPause()
        pause.followedPaused = true
        assertTrue(pause.paused)
    }

    @Test
    fun `the lyrics screen's own word counts while it is shown`() {
        val pause = MusicPause()
        pause.screenShown = true
        pause.screenPaused = true
        pause.followedPaused = false
        assertTrue(pause.paused)
    }

    @Test
    fun `nothing following leaves the loops playing`() {
        val pause = MusicPause()
        pause.screenPaused = true
        assertFalse(pause.paused)
    }
}
