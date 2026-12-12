package com.tx24.spicyplayer.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class LyricPositionTest {
    @Test
    fun `every delay holds the lyrics back, together`() {
        assertEquals(10_000L, lyricPositionMs(10_000L, 0, 0))
        assertEquals(9_550L, lyricPositionMs(10_000L, outputDelayMs = 300, songDelayMs = 100, playerDelayMs = 50))
        // A negative delay brings them forward.
        assertEquals(10_200L, lyricPositionMs(10_000L, 0, 0, playerDelayMs = -200))
    }

    @Test
    fun `the lyrics never go before the start`() {
        assertEquals(0L, lyricPositionMs(100L, 0, 0, playerDelayMs = 500))
    }

    @Test
    fun `a delay is kept within its reach`() {
        assertEquals(MAX_DELAY_MS, clampDelay(MAX_DELAY_MS + 1))
        assertEquals(-MAX_DELAY_MS, clampDelay(-MAX_DELAY_MS - 1))
    }

    @Test
    fun `a tapped line seeks the player to where the lyrics reach it`() {
        // Issue #117: output -200 ms and song -100 ms put the lyrics 300 ms ahead of the player.
        val player = playerPositionForLyricMs(60_000L, outputDelayMs = -200, songDelayMs = -100)
        assertEquals(59_700L, player)
        assertEquals(60_000L, lyricPositionMs(player, outputDelayMs = -200, songDelayMs = -100))
        assertEquals(60_350L, playerPositionForLyricMs(60_000L, 300, 100, playerDelayMs = -50))
    }

    @Test
    fun `a tap near the start never seeks before it`() {
        assertEquals(0L, playerPositionForLyricMs(100L, outputDelayMs = -500, songDelayMs = 0))
    }
}
