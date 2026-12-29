package com.tx24.spicyplayer.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ListeningStoreTest {
    @get:Rule val folder = TemporaryFolder()

    private val main get() = File(folder.root, "listening-stats.json")
    private val temp get() = File(folder.root, "listening-stats.json.new")
    private fun journal(number: Int) = File(folder.root, "listening-stats.$number.log")
    private fun store() = ListeningStore(folder.root)
    private fun ListeningStore.hear(day: Long = 100, song: String = "a", ms: Long = 1_000) = add(day, 9, song, "Song $song", "Artist", ms, 1)
    private fun total(store: ListeningStore = store()) = store.load().summary(0, 10_000).ms

    @Test fun `a song is one line in the journal, and is there after a restart`() {
        store().run { repeat(3) { hear() } }
        assertFalse(main.exists())
        assertEquals(3, journal(0).readLines().count { it.isNotBlank() })
        assertEquals(3_000, total())
        assertEquals(3_000, store().load().hours(0, 1_000)[9])
    }

    @Test fun `what was kept before there was a journal carries on`() {
        main.writeText(ListeningLog().apply { add(99, "old", "Old", "Artist", 5_000, 1) }.toJson().replace("\"g\":0,", ""))
        store().hear()
        assertEquals(6_000, total())
    }

    @Test fun `a long journal is taken into the log, once`() {
        val store = store()
        repeat(ListeningStore.TAKE_IN_LINES + 1) { store.hear() }
        val all = (ListeningStore.TAKE_IN_LINES + 1) * 1_000L
        assertEquals(all, total(store))
        assertTrue(main.exists())
        assertFalse(journal(0).exists())
        store.hear()
        assertEquals(1, journal(1).readLines().count { it.isNotBlank() })
        assertEquals(all + 1_000, total())
    }

    @Test fun `a journal already taken in isn't counted again`() {
        val store = store()
        repeat(ListeningStore.TAKE_IN_LINES + 1) { store.hear() }
        val taken = journal(0).readText()
        val all = total(store)
        // As if the app was stopped after the log was written and before its journal was deleted.
        journal(0).writeText(taken)
        assertEquals(all, total())
        assertFalse(journal(0).exists())
    }

    @Test fun `a first log cut short leaves the journal in charge`() {
        store().run { repeat(3) { hear() } }
        temp.writeText("""{"v":1,"g":1,"days":{"100":{"a":{"t":"Son""")
        assertEquals(3_000, total())
        store().hear()
        assertEquals(4_000, total())
    }

    @Test fun `a whole log that was about to take its place does`() {
        temp.writeText(ListeningLog().apply { add(100, "a", "Song", "Artist", 7_000, 1) }.toJson(journal = 4))
        journal(3).writeText("\n{}")
        store().hear()
        assertTrue(journal(4).exists())
        assertFalse(journal(3).exists())
        assertEquals(8_000, total())
    }

    @Test fun `a line cut short spoils only itself`() {
        store().hear()
        journal(0).appendText("\n{\"d\":100,\"h\":9,\"k\":\"b")
        store().hear()
        assertEquals(2_000, total())
    }

    @Test fun `old days are let go when the log is written`() {
        val store = ListeningStore(folder.root, keepDays = 10)
        for (day in 1L..12L) store.hear(day)
        repeat(ListeningStore.TAKE_IN_LINES + 1) { store.hear(day = 100) }
        store.load()
        assertEquals(4L, ListeningStore(folder.root, keepDays = 10).load().firstDay)
    }

    @Test fun `a copy comes back into it`() {
        val copy = ListeningLog().apply { add(50, "x", "Then", "Artist", 9_000, 3) }.toJson()
        val store = store()
        store.hear()
        assertTrue(store.merge(copy))
        assertTrue(store.merge(copy))
        assertEquals(10_000, total())
        assertFalse(store.merge("not a history"))
        assertEquals(10_000, total())
    }

    @Test fun `clearing forgets all of it`() {
        val store = store()
        repeat(ListeningStore.TAKE_IN_LINES + 1) { store.hear() }
        store.load()
        store.hear()
        store.clear()
        assertEquals(0, folder.root.listFiles().orEmpty().size)
        store.hear()
        assertEquals(1_000, total())
    }
}
