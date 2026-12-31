package com.tx24.spicyplayer.smooth

import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MainThreadLogTest {
    /** Time passes when a test says so, and never because the computer is busy. */
    private val nowNs = AtomicLong(1)
    /** The same for the log's own thread, which finds something long only when a test lets it look. */
    private val seenNs = AtomicLong(1)
    private val looks = AtomicInteger()
    private val log = MainThreadLog(Thread.currentThread()) {
        if (Thread.currentThread().name != MainThreadLog.WATCHER) nowNs.get()
        else { looks.incrementAndGet(); seenNs.get() }
    }

    @After
    fun stop() = log.stop()

    private fun does(what: String, ms: Long, meanwhile: () -> Unit = {}) {
        log.println(">>>>> Dispatching to Handler (H) {1} $what: 0")
        nowNs.addAndGet(ms * 1_000_000)
        meanwhile()
        log.println("<<<<< Finished to Handler (H) {1} $what")
    }

    /** Lets the log's thread look, and waits until it has: it's done when it asks for the time again. */
    private fun isLookedAt() {
        seenNs.set(nowNs.get())
        val enough = looks.get() + 2
        val by = System.nanoTime() + 20_000_000_000
        while (looks.get() < enough && System.nanoTime() < by) Thread.sleep(1)
    }

    @Test
    fun `keeps what took long, with where it was meanwhile`() {
        does("a.Quick", 7)
        does("a.Slow", 40)
        does("a.Slow", 60) { isLookedAt() }
        does("a.Other", 20)
        val (slow, other) = log.longest()
        assertEquals("H › a.Slow", slow.name)
        assertEquals(2, slow.times)
        assertEquals(60f, slow.worstMs, 0f)
        assertEquals(100f, slow.totalMs, 0f)
        assertEquals("H › a.Other", other.name)
        assertEquals(2, log.longest().size)
        val worst = log.holdups().first()
        assertEquals(60f, worst.ms, 0f)
        assertTrue(worst.where.toString(), worst.where.any { "isLookedAt" in it })
    }

    @Test
    fun `where one thing was isn't said of another`() {
        does("a.Seen", 40) { isLookedAt() }
        does("a.Unseen", 60)
        val (unseen, seen) = log.holdups()
        assertEquals("H › a.Unseen", unseen.name)
        assertEquals(emptyList<String>(), unseen.where)
        assertTrue(seen.where.toString(), seen.where.any { "isLookedAt" in it })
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
