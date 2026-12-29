package com.tx24.spicyplayer.aod

import com.tx24.spicyplayer.aod.AodArrivals.Note
import com.tx24.spicyplayer.edge.EdgeRect
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AodArrivalsTest {
    private fun note(key: String, at: Long, says: String = "hi", silent: Boolean = false, once: Boolean = false) = Note(key, at, says, silent, once)

    @Test
    fun `what was there already doesn't come in, what's new does`() {
        val arrivals = AodArrivals()
        assertNull(arrivals.newest(listOf(note("a", 1))))
        assertNull(arrivals.newest(listOf(note("a", 1))))
        assertEquals(0, arrivals.newest(listOf(note("b", 2), note("a", 1))))
        assertNull(arrivals.newest(listOf(note("a", 1))))
    }

    @Test
    fun `posted again it comes in only with something new to say`() {
        val arrivals = AodArrivals()
        arrivals.newest(listOf(note("a", 1)))
        assertNull(arrivals.newest(listOf(note("a", 2))))
        assertEquals(0, arrivals.newest(listOf(note("a", 3, "how are you?"))))
        assertNull(arrivals.newest(listOf(note("a", 4, "50%", once = true))))
    }

    @Test
    fun `silent ones don't come in and don't hide one that does`() {
        val arrivals = AodArrivals()
        arrivals.newest(emptyList())
        assertNull(arrivals.newest(listOf(note("s", 1, silent = true))))
        assertEquals(1, arrivals.newest(listOf(note("t", 3, silent = true), note("b", 2))))
    }

    @Test
    fun `the newest of several is the one shown`() {
        val arrivals = AodArrivals()
        arrivals.newest(emptyList())
        assertEquals(1, arrivals.newest(listOf(note("a", 1), note("b", 5), note("c", 3))))
    }

    @Test
    fun `the pill goes under a camera at the top and stays put without one`() {
        val hole = EdgeRect(490f, 50f, 590f, 120f)
        assertEquals(214f, arrivalTop(hole, 2424f, 73f, 94f), 0f)
        assertEquals(73f, arrivalTop(null, 2424f, 73f, 94f), 0f)
        // On its side: the camera is beside it.
        assertEquals(73f, arrivalTop(EdgeRect(50f, 490f, 120f, 590f), 1080f, 73f, 94f), 0f)
    }
}
