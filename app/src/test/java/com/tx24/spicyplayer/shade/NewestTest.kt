package com.tx24.spicyplayer.shade

import com.tx24.spicyplayer.shade.system.Newest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class NewestTest {
    @Test fun `only the newest is kept while one waits its turn`() {
        val waiting = ArrayDeque<Runnable>()
        val done = ArrayList<Int>()
        val newest = Newest { waiting += it }
        for (i in 1..5) newest.send { done += i }
        assertEquals("one turn asked for, however many came", 1, waiting.size)
        waiting.removeFirst().run()
        assertEquals(listOf(5), done)
        newest.send { done += 6 }
        waiting.removeFirst().run()
        assertEquals(listOf(5, 6), done)
        assertTrue(waiting.isEmpty())
    }

    @Test fun `one sent while another runs still gets its turn`() {
        val waiting = ArrayDeque<Runnable>()
        val done = ArrayList<Int>()
        val newest = Newest { waiting += it }
        newest.send { newest.send { done += 2 }; done += 1 }
        while (waiting.isNotEmpty()) waiting.removeFirst().run()
        assertEquals(listOf(1, 2), done)
    }

    @Test fun `a finger faster than the phone ends where it left`() {
        val runs = Executors.newSingleThreadExecutor()
        val done = ArrayList<Int>()
        val newest = Newest(runs)
        for (i in 1..20_000) newest.send { done += i }
        runs.shutdown()
        assertTrue(runs.awaitTermination(10, TimeUnit.SECONDS))
        assertEquals(20_000, done.last())
        assertEquals("never back to an older one", done.sorted(), done)
    }
}
