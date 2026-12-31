package com.tx24.spicyplayer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarRoomTest {
    private fun room(side: BarSide, start: Int = 50, end: Int = 200, cut: IntRange? = 490..590, screen: Int = 1080) =
        barRoom(screen, start, end, cut?.first, cut?.last, gap = 20, side = side, least = 100)

    /** The segments in screen coordinates. */
    private fun BarRoom.onScreen() = segments.map { x + it.left to x + it.right }

    @Test
    fun `both sides stop short of the camera`() {
        val room = room(BarSide.Both)
        assertEquals(listOf(50 to 470, 610 to 880), room.onScreen())
        assertEquals(50, room.x)
        assertEquals(830, room.width)
    }

    @Test
    fun `one side takes only its own stretch`() {
        assertEquals(listOf(50 to 470), room(BarSide.Left).onScreen())
        assertEquals(listOf(610 to 880), room(BarSide.Right).onScreen())
    }

    @Test
    fun `room for the pill comes off the outer ends only`() {
        val two = listOf(BarSegment(0, 420), BarSegment(560, 830))
        assertEquals(listOf(BarSegment(16, 420), BarSegment(560, 814)), inset(two, 16))
        assertEquals(listOf(BarSegment(16, 284)), inset(listOf(BarSegment(0, 300)), 16))
        assertEquals(two, inset(two, 0))
        // However little there is, something is left.
        assertTrue(inset(listOf(BarSegment(0, 10)), 16).single().width > 0)
    }

    @Test
    fun `with no camera in the way it is one stretch`() {
        for (side in BarSide.entries) assertEquals(listOf(50 to 880), room(side, cut = null).onScreen())
    }

    @Test
    fun `no margins ever put it under the camera or off the screen`() {
        for (side in BarSide.entries) for (cut in listOf(490..590, 0..100, 980..1080, 40..140)) {
            for (start in 0..1100 step 50) for (end in 0..1100 step 50) {
                for ((left, right) in room(side, start, end, cut).onScreen()) {
                    val at = "$side $cut $start $end: $left..$right"
                    assertTrue(at, left in 0 until right && right <= 1080)
                    assertTrue(at, right <= cut.first || left >= cut.last)
                }
            }
        }
    }

    @Test
    fun `a side with no room gives way to the other`() {
        assertEquals(listOf(160 to 880), room(BarSide.Left, cut = 40..140).onScreen())
        assertEquals(listOf(50 to 470), room(BarSide.Both, end = 450).onScreen())
    }

    /** Words of the given widths with a 10 px space between. */
    private fun pages(vararg words: Float, widths: List<Float>, breaks: BooleanArray = BooleanArray(words.size) { true }): List<List<BarPiece>> {
        val starts = FloatArray(words.size)
        val ends = FloatArray(words.size)
        var x = 0f
        words.forEachIndexed { i, w -> starts[i] = x; ends[i] = x + w; x += w + 10f }
        return barPages(starts, ends, breaks, widths)
    }

    @Test
    fun `a short line is split evenly round the camera`() {
        assertEquals(listOf(listOf(BarPiece(0, 0, 1), BarPiece(1, 2, 3))), pages(50f, 50f, 50f, 50f, widths = listOf(400f, 300f)))
    }

    @Test
    fun `a long line turns pages and keeps every word once in order`() {
        val pages = pages(100f, 100f, 100f, 100f, 100f, 100f, 100f, 100f, 100f, widths = listOf(220f, 120f))
        assertEquals((0..8).toList(), pages.flatten().flatMap { it.first..it.last })
        assertEquals(listOf(BarPiece(0, 0, 1), BarPiece(1, 2, 2)), pages.first())
        assertTrue(pages.all { it.size <= 2 })
    }

    @Test
    fun `one word stays whole on the left`() {
        assertEquals(listOf(listOf(BarPiece(0, 0, 0))), pages(50f, widths = listOf(200f, 200f)))
    }

    @Test
    fun `a word is never cut between its syllables`() {
        val breaks = booleanArrayOf(true, false, true, false)
        val pages = pages(50f, 50f, 50f, 50f, widths = listOf(130f, 130f), breaks = breaks)
        assertEquals(listOf(listOf(BarPiece(0, 0, 1), BarPiece(1, 2, 3))), pages)
    }

    @Test
    fun `a word wider than its side gets it alone`() {
        val pages = pages(500f, 50f, 50f, widths = listOf(200f, 200f))
        assertEquals(BarPiece(0, 0, 0), pages.first().first())
        assertEquals((0..2).toList(), pages.flatten().flatMap { it.first..it.last })
    }

    @Test
    fun `one stretch takes the whole line when it fits`() {
        assertEquals(listOf(listOf(BarPiece(0, 0, 2))), pages(50f, 50f, 50f, widths = listOf(400f)))
    }

    @Test
    fun `both rows show when they fit, then one, then none`() {
        assertEquals(2, barRowFonts(bar = 140f, mainHeight = 77f, mainFont = 64f, wanted = 2, leastFont = 22f).size)
        assertEquals(1, barRowFonts(bar = 140f, mainHeight = 100f, mainFont = 83f, wanted = 2, leastFont = 22f).size)
        assertEquals(0, barRowFonts(bar = 140f, mainHeight = 130f, mainFont = 108f, wanted = 2, leastFont = 22f).size)
        assertEquals(0, barRowFonts(bar = 140f, mainHeight = 77f, mainFont = 64f, wanted = 0, leastFont = 22f).size)
    }

    @Test
    fun `the rows never spill out of the bar`() {
        for (main in 20..130 step 5) for (wanted in 1..2) {
            val height = main * 1.2f
            val rows = barRowFonts(bar = 140f, mainHeight = height, mainFont = main.toFloat(), wanted = wanted, leastFont = 22f)
            assertTrue("$main $wanted", height + rows.sum() * 1.2f <= 140.01f || rows.isEmpty())
        }
    }

    @Test fun `the phone's own status bar hides always, or only while lyrics show in it`() {
        assertEquals(listOf(false, false), listOf(false, true).map(HideBar.Off::hides))
        assertEquals(listOf(false, true), listOf(false, true).map(HideBar.Lyrics::hides))
        assertEquals(listOf(true, true), listOf(false, true).map(HideBar.Always::hides))
    }
}
