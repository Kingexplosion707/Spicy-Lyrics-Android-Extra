package com.tx24.spicyplayer.lyrics

import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChorusFinderTest {
    /** Lines four seconds apart, each three and a half long, from [texts]. */
    private fun song(vararg texts: String, role: (Int) -> LineRole = { LineRole.LEAD }): List<TimedLine> =
        texts.mapIndexed { i, text ->
            val start = i * 4_000L
            TimedLine(start, start + 3_500, text.split(' ').mapIndexed { w, word -> TimedWord(word, start + w * 100, start + w * 100 + 90, attached = false) }, role(i))
        }

    private val verse1 = arrayOf("I walked along the empty road", "The streetlights humming soft and low", "Nobody waiting at the door")
    private val verse2 = arrayOf("The morning came without a sound", "I left my keys on the kitchen floor", "And every window open wide")
    private val chorus = arrayOf("Oh we're running out of time", "Hold on to the light tonight", "Every heartbeat on the line")

    @Test fun theChorusIsTheBlockSungMost() {
        val lines = song(*verse1, *chorus, *verse2, *chorus, "Just a bridge to cross", *chorus)
        val found = ChorusFinder.find(lines)
        // Three times, at lines 3, 9 and 13, three lines each.
        assertEquals(listOf(3, 9, 13).map { it * 4_000L..(it + 2) * 4_000L + 3_500 }, found)
    }

    @Test fun aChorusSungALittleDifferentlyStillMatches() {
        val second = arrayOf("Oh, we are running out of time!", "HOLD ON to the light tonight", "Every heartbeat on the line (yeah)")
        val lines = song(*verse1, *chorus, *verse2, *second)
        val found = ChorusFinder.find(lines)
        assertEquals(2, found.size)
        assertEquals(3 * 4_000L, found[0].first)
        assertEquals(9 * 4_000L, found[1].first)
    }

    @Test fun aSongThatNeverRepeatsHasNoChorus() {
        assertTrue(ChorusFinder.find(song(*verse1, *verse2, *chorus)).isEmpty())
        assertTrue(ChorusFinder.find(emptyList()).isEmpty())
    }

    @Test fun backgroundVocalsAreLeftOut() {
        // The "chorus" only the backing vocals repeat is no chorus.
        val lines = song(*verse1, "ooh", "ahh", *verse2, "ooh", "ahh") { i -> if (i in listOf(3, 4, 8, 9)) LineRole.BACKGROUND else LineRole.LEAD }
        assertTrue(ChorusFinder.find(lines).isEmpty())
    }

    @Test fun theNextChorusIsAheadOfThePositionThenBackToTheFirst() {
        val choruses = listOf(10_000L..20_000L, 50_000L..60_000L, 90_000L..100_000L)
        assertEquals(10_000L, ChorusFinder.next(choruses, 0)!!.first)
        // Just reached one: the next after it.
        assertEquals(50_000L, ChorusFinder.next(choruses, 9_500)!!.first)
        assertEquals(50_000L, ChorusFinder.next(choruses, 30_000)!!.first)
        // Past the last: back to the first.
        assertEquals(10_000L, ChorusFinder.next(choruses, 95_000)!!.first)
        assertEquals(null, ChorusFinder.next(emptyList(), 0))
    }
}
