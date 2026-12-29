package com.tx24.spicyplayer.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaceFinderTest {
    private fun place(at: Double, score: Float, second: Double = 90_000.0, secondScore: Float = 2f) = SongPlace(at, score, second, secondScore)

    @Test fun `one sure recording settles it`() {
        assertEquals(1_000_000.0 - 42_000, PlaceFinder().add(1_000_000.0, 1_004_000.0, place(42_000.0, 80f))!!, 0.01)
    }

    @Test fun `a repeated chorus isn't sure, and the next recording tells which it is`() {
        val finder = PlaceFinder()
        // Both choruses fit alike; the second recording runs on into the verse after the real one.
        assertNull(finder.add(0.0, 4_000.0, place(60_000.0, 40f, 120_000.0, 38f)))
        assertEquals(-120_000.0, finder.add(4_000.0, 8_000.0, place(124_010.0, 15f, 30_000.0, 9f))!!, 30.0)
    }

    @Test fun `faint recordings settle it once two agree`() {
        val finder = PlaceFinder()
        assertNull(finder.add(0.0, 4_000.0, place(30_000.0, 7f)))
        assertNull(finder.add(4_000.0, 8_000.0, place(71_000.0, 6f)))
        assertEquals(-30_000.0, finder.add(8_000.0, 12_000.0, place(38_020.0, 7f))!!, 30.0)
    }

    @Test fun `the same sound twice proves nothing`() {
        val finder = PlaceFinder()
        assertNull(finder.add(0.0, 4_000.0, place(30_000.0, 7f)))
        assertNull(finder.add(0.0, 8_000.0, place(30_000.0, 8f)))
    }

    @Test fun `chance is thrown out`() {
        val finder = PlaceFinder()
        assertNull(finder.add(0.0, 4_000.0, null))
        assertNull(finder.add(0.0, 4_000.0, place(10_000.0, 3f)))
        assertNull(finder.add(4_000.0, 8_000.0, place(14_000.0, 3f)))
    }

    @Test fun `a place is only near where it's expected`() {
        val p = place(50_000.0, 12f, 80_000.0, 6f)
        assertEquals(50_000.0, p.near(50_300.0, 400.0)!!, 0.0)
        assertEquals(80_000.0, p.near(79_900.0, 400.0)!!, 0.0)
        assertNull(p.near(65_000.0, 400.0))
        assertNull(place(50_000.0, 3f).near(50_000.0, 400.0))
    }
}
