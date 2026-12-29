package com.tx24.spicyplayer.edge

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EdgeShowTest {
    private fun EdgeShow.up(now: Long, refused: Boolean = false, aloud: Boolean = true) = wanted(now, refused, aloud)

    @Test fun `nothing playing never lights it`() {
        val show = EdgeShow()
        assertFalse(show.up(10_000, refused = true))
        show.heard(10_000)
        assertFalse(show.up(10_000))
    }

    @Test fun `sound lights it, and quiet or a pause ends it`() {
        val show = EdgeShow()
        show.sounding(true, 0)
        assertFalse(show.up(100))
        show.heard(200)
        assertTrue(show.up(200))
        // A gap inside the song.
        assertTrue(show.up(1_600))
        assertFalse(show.up(1_800))
        show.heard(2_000)
        show.sounding(false, 2_100)
        assertFalse(show.up(2_100))
    }

    @Test fun `a silent player stays dark once anything was ever heard`() {
        val show = EdgeShow(everHeard = true)
        show.sounding(true, 0)
        assertFalse(show.up(60_000))
    }

    @Test fun `where Android shares no sound, something playing aloud is enough`() {
        val refused = EdgeShow()
        refused.sounding(true, 0)
        assertTrue(refused.up(0, refused = true))
        assertFalse(refused.up(0, refused = true, aloud = false))

        val silence = EdgeShow()
        silence.sounding(true, 0)
        assertFalse(silence.up(3_900))
        assertTrue(silence.up(4_100))
        // Another player starting doesn't begin the wait again.
        silence.sounding(true, 4_000)
        assertTrue(silence.up(4_200))
    }

    @Test fun `it fades in and out, then has nothing to draw`() {
        val show = EdgeShow()
        repeat(40) { assertTrue(show.step(1 / 60f, wanted = true)) }
        assertEquals(1f, show.presence, 0f)
        var frames = 0
        while (show.step(1 / 60f, wanted = false)) frames++
        assertTrue("$frames frames", frames in 45..60)
        assertEquals(0f, show.presence, 0f)
    }

    @Test fun `it listens less often the longer it stays quiet`() {
        val show = EdgeShow()
        show.sounding(true, 0)
        assertTrue(show.waitMs(100) < show.waitMs(5_000))
        assertTrue(show.waitMs(5_000) < show.waitMs(60_000))
    }

    @Test
    fun `the laptop's sound shows it, and says nothing about this phone's`() {
        val show = EdgeShow()
        show.sounding(true, 0)
        show.heard(100, elsewhere = true)
        assertTrue(show.wanted(200, refused = false, aloud = false))
        assertFalse(show.everHeard)
        assertFalse(show.wanted(2_000, refused = false, aloud = false))
    }
}
