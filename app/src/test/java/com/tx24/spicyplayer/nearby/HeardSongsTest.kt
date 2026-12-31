package com.tx24.spicyplayer.nearby

import org.junit.Assert.assertEquals
import org.junit.Test

class HeardSongsTest {
    private val one = SongName("Blinding Lights", "The Weeknd")
    private val two = SongName("Stand by Me", "Ben E. King")
    private val hour = 60 * 60_000L

    private fun HeardSongs.names() = all.map { it.name.title to it.times }

    @Test fun `the newest comes first and a song heard again moves up`() {
        val heard = HeardSongs()
        heard.add(one, 0)
        heard.add(two, hour)
        heard.add(SongName("blinding lights", "THE WEEKND"), 2 * hour)
        assertEquals(listOf("blinding lights" to 2, "Stand by Me" to 1), heard.names())
        assertEquals(2 * hour, heard.all.first().atMs)
    }

    @Test fun `found again a moment later it's the same playing`() {
        val heard = HeardSongs()
        heard.add(one, hour)
        heard.add(one, hour + HeardSongs.SAME_MS - 1)
        assertEquals(listOf("Blinding Lights" to 1), heard.names())
        // The phone's clock was put back: another time, not one that never ends.
        heard.add(one, 0)
        assertEquals(listOf("Blinding Lights" to 2), heard.names())
    }

    @Test fun `a wrong one is taken back, and only once`() {
        val heard = HeardSongs()
        heard.add(one, 0)
        heard.add(one, hour)
        heard.add(two, 2 * hour)
        heard.takeBack(two)
        heard.takeBack(one)
        heard.takeBack(two)
        assertEquals(listOf("Blinding Lights" to 1), heard.names())
    }

    @Test fun `only the last ones are kept`() {
        val heard = HeardSongs()
        repeat(HeardSongs.MAX + 5) { heard.add(SongName("Song $it", "Someone"), it * hour) }
        assertEquals(HeardSongs.MAX, heard.all.size)
        assertEquals("Song 5", heard.all.last().name.title)
    }

    @Test fun `written and read back it's the same`() {
        val heard = HeardSongs()
        heard.add(one, 5)
        heard.add(two, hour)
        heard.add(one, 2 * hour)
        assertEquals(heard.all, HeardSongs.fromJson(heard.toJson()).all)
        assertEquals(emptyList<HeardSongs.Song>(), HeardSongs.fromJson(null).all)
        assertEquals(emptyList<HeardSongs.Song>(), HeardSongs.fromJson("{\"a\"").all)
        // One broken entry doesn't take the others with it.
        assertEquals(listOf("Stand by Me" to 1), HeardSongs.fromJson("""[{"title":"x"},{"title":"Stand by Me","artist":"Ben E. King","at":1,"times":1}]""").names())
    }
}
