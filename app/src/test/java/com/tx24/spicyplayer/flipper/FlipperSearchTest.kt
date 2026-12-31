package com.tx24.spicyplayer.flipper

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FlipperSearchTest {
    @Test fun `only a device sending a Flipper's name is one`() {
        assertTrue(FlipperSearch.isFlipper("Flipper Anuteth"))
        assertTrue(FlipperSearch.isFlipper("Flipper"))
        assertFalse(FlipperSearch.isFlipper(null))
        assertFalse(FlipperSearch.isFlipper(""))
        assertFalse(FlipperSearch.isFlipper("My Flipper"))
    }

    @Test fun `it looks hard at first, then gently and ever more rarely`() {
        val search = FlipperSearch()
        val hard = ArrayList<Boolean>()
        val waits = ArrayList<Long>()
        repeat(8) {
            hard += search.hard
            waits += search.foundNothing()
        }
        assertEquals(listOf(true, true, false, false, false, false, false, false), hard)
        assertEquals(waits.sorted(), waits)
        assertEquals(60_000L, waits.last())
    }

    @Test fun `with no Flipper around it listens for less than a fifth of the time`() {
        val search = FlipperSearch()
        repeat(6) { search.foundNothing() }
        val wait = search.foundNothing()
        assertTrue(FlipperSearch.LOOK_MS * 5 <= FlipperSearch.LOOK_MS + wait)
    }

    @Test fun `opening the app starts the search over`() {
        val search = FlipperSearch()
        repeat(5) { search.foundNothing() }
        assertFalse(search.hard)
        search.again()
        assertTrue(search.hard)
        assertEquals(3_000L, search.foundNothing())
    }
}
