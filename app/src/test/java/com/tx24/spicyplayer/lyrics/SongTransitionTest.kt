package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class SongTransitionTest {
    private var uptime = 100_000L
    private val songs = SungSongs { uptime }

    private fun sung(vararg lines: LongRange) = LyricsState.Ready(
        lines.map { TimedLine(it.first, it.last, listOf(TimedWord("la", it.first, it.last, attached = false))) },
        null, null, null, emptyList(), lyricsType = LyricsType.Syllable,
    )

    private val first = sung(1_000L..3_000L, 170_000L..175_000L)
    private val second = sung(9_000L..12_000L)

    private fun show(lyrics: LyricsState, key: String?, enabled: Boolean = true) = songs.show(lyrics, null, key, enabled)

    /** The song plays from [from] for [ms], its time read as each frame does. */
    private fun play(from: Long, ms: Long) {
        for (t in 0..ms step 16) {
            uptime += 16
            songs.follow(from + t)
        }
    }

    @Test
    fun `a skipped song's lyrics hold still where they were, in the panel they had`() {
        assertNull(show(first, "a"))
        val panel = songs.panel
        play(60_000, 5_000)
        val leaving = show(LyricsState.Loading, "b")!!
        assertSame(first, leaving.lyrics)
        assertEquals(panel, leaving.panel)
        assertTrue(songs.panel != panel)
        assertEquals(false, leaving.runs)
        val at = leaving.timeMs()
        assertEquals(65_000.0, at.toDouble(), 20.0)
        uptime += 2_000
        assertEquals(at, leaving.timeMs())
        // The new song's lyrics come, and the last one's stay the same ones until they've given way.
        assertSame(leaving, show(second, "b"))
        leaving.gone = true
        assertNull(show(second, "b"))
    }

    @Test
    fun `lyrics at their last line carry on into the next song`() {
        show(first, "a")
        play(172_000, 4_000)
        val leaving = show(second, "b")!!
        assertTrue(leaving.runs)
        val at = leaving.timeMs()
        uptime += 1_500
        assertEquals(at + 1_500, leaving.timeMs())
    }

    @Test
    fun `nothing is kept for the same song, with it off, or where nothing showed`() {
        assertNull(show(LyricsState.Loading, "a"))
        assertNull(show(first, "a"))
        val panel = songs.panel
        // Better lyrics for the same song.
        assertNull(show(second, "a"))
        assertNull(show(first, "b", enabled = false))
        assertEquals(panel, songs.panel)
        assertNull(show(LyricsState.Idle, null))
    }

    @Test
    fun `lyrics leave once, whatever comes between`() {
        show(first, "a")
        play(20_000, 1_000)
        show(LyricsState.Loading, "b")!!.gone = true
        // The second song turns out to have none: the third mustn't bring back the first one's.
        assertNull(show(LyricsState.Idle, "b"))
        assertNull(show(LyricsState.Loading, "c"))
        assertNull(show(second, "c"))
        assertNotNull(show(LyricsState.Loading, "d"))
    }

    @Test
    fun `lyrics that have left the screen don't come back for the next song`() {
        // The music stopped, and another song starts later.
        show(first, "a")
        play(20_000, 1_000)
        assertNull(show(LyricsState.Idle, null))
        assertNull(show(LyricsState.Loading, "b"))
        // The song's lyrics are looked for again, or thrown away, when the next song starts.
        show(second, "b")
        assertNull(show(LyricsState.Loading, "b"))
        assertNull(show(LyricsState.Loading, "c"))
        show(first, "c")
        assertNull(show(LyricsState.Idle, "c"))
        assertNull(show(second, "d"))
        assertNotNull(show(LyricsState.Loading, "e"))
    }

    @Test
    fun `the next song's clock doesn't move the last one's lyrics`() {
        show(first, "a")
        play(60_000, 5_000)
        songs.follow(65_016)
        uptime += 16
        assertEquals(65_032L, songs.follow(0))
        uptime += 100
        assertEquals(65_132L, songs.follow(116))
        assertEquals(65_132L, show(LyricsState.Loading, "b")!!.timeMs())
        // Its own lyrics follow it from the start.
        assertEquals(130L, songs.follow(130))
    }

    @Test
    fun `the same song from its start again is followed after a moment, any other jump at once`() {
        show(first, "a")
        play(60_000, 5_000)
        assertEquals(20_000L, songs.follow(20_000))
        assertEquals(20_000L, songs.follow(0))
        uptime += 210
        assertEquals(210L, songs.follow(210))
        assertEquals(40_000L, songs.follow(40_000))
        // Back up again before that, it was only a hiccup.
        assertEquals(40_000L, songs.follow(0))
        assertEquals(40_100L, songs.follow(40_100))
        uptime += 100
        assertEquals(40_200L, songs.follow(0))
    }

    @Test
    fun `a new song's own clock is taken as it comes`() {
        show(first, "a")
        play(60_000, 5_000)
        show(second, "b")
        // The player still says where the last song was for a moment, then the new one's start.
        songs.follow(65_100)
        uptime += 50
        assertEquals(0L, songs.follow(0))
    }
}
