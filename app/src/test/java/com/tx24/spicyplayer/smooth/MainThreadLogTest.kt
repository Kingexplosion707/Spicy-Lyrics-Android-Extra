package com.tx24.spicyplayer.smooth

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainThreadLogTest {
    private val log = MainThreadLog(Thread.currentThread())

    @After
    fun stop() = log.stop()

    private fun does(what: String, ms: Long) {
        log.println(">>>>> Dispatching to Handler (H) {1} $what: 0")
        if (ms > 0) sleepsAWhile(ms)
        log.println("<<<<< Finished to Handler (H) {1} $what")
    }

    private fun sleepsAWhile(ms: Long) = Thread.sleep(ms)

    @Test
    fun `keeps what took long, with where it was meanwhile`() {
        does("a.Quick", 0)
        does("a.Slow", 40)
        does("a.Slow", 60)
        does("a.Other", 20)
        val (slow, other) = log.longest()
        assertEquals("H › a.Slow", slow.name)
        assertEquals(2, slow.times)
        assertTrue(slow.worstMs >= 60f && slow.totalMs >= 100f)
        assertEquals("H › a.Other", other.name)
        assertEquals(2, log.longest().size)
        val worst = log.holdups().first()
        assertTrue(worst.ms >= 60f)
        assertTrue(worst.where.toString(), worst.where.any { "sleepsAWhile" in it })
    }

    @Test
    fun `only the five worst one by one`() {
        for (ms in listOf(12L, 30L, 14L, 28L, 16L, 26L, 18L)) does("a.B$ms", ms)
        assertEquals(listOf("H › a.B30", "H › a.B28", "H › a.B26", "H › a.B18", "H › a.B16"), log.holdups().map { it.name })
        assertEquals(7, log.longest().size)
    }

    @Test
    fun `the end of something it never saw begin counts for nothing`() {
        log.println("<<<<< Finished to Handler (H) {1} a.B")
        assertTrue(log.longest().isEmpty())
    }
}
