package com.tx24.spicyplayer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSwitchesTest {
    /** Android's own rules: [quiet] ones (Android 16) let a switch be moved without the user, but not one the user has set. */
    private class Fake(val on: MutableMap<String, Boolean>, val set: MutableSet<String> = mutableSetOf(), val quiet: Boolean = false) : LiveSwitches.Phone {
        var gone = false
        override fun may(pkg: String, uid: Int) = on.getValue(pkg)
        override fun set(pkg: String, uid: Int, on: Boolean, asUser: Boolean) {
            if (gone) throw IllegalStateException("no Shizuku")
            if (!asUser && (!quiet || pkg in set)) return
            this.on[pkg] = on
            if (asUser) set += pkg
        }
        override fun untouched(apps: List<Pair<String, Int>>) = apps.filter { it.first !in set }.toSet()
        override fun forget(apps: List<Pair<String, Int>>) { set -= apps.map { it.first }.toSet() }
    }

    private var kept = emptyList<Muted>()
    private fun switches(phone: Fake) = LiveSwitches(kept, phone) { all, _ -> kept = all.toList() }
    private fun apps(vararg names: String) = names.map { it to 1 }

    @Test fun `off, and back as they were`() {
        for (quiet in listOf(true, false)) {
            val phone = Fake(mutableMapOf("a" to true, "b" to false, "c" to true), mutableSetOf("b", "c"), quiet)
            val it = switches(phone)
            it.mute(apps("a", "b", "c"))
            assertEquals(mapOf("a" to false, "b" to false, "c" to false), phone.on)
            assertEquals(listOf(Muted("a", 1, if (quiet) Muted.How.Quiet else Muted.How.AsUserFirst), Muted("c", 1, Muted.How.AsUser)), kept)
            it.back()
            assertEquals(mapOf("a" to true, "b" to false, "c" to true), phone.on)
            // Nothing the user never touched reads as set by the user.
            assertEquals(setOf("b", "c"), phone.set)
            assertTrue(kept.isEmpty())
        }
    }

    @Test fun `the next process puts back what the last one switched off`() {
        val phone = Fake(mutableMapOf("a" to true))
        switches(phone).mute(apps("a"))
        val next = switches(phone)
        // Off already, and it's known why.
        next.mute(apps("a"))
        next.back()
        assertEquals(true, phone.on["a"])
        assertTrue(phone.set.isEmpty())
    }

    @Test fun `written down before it's done, and kept until it's back`() {
        val phone = Fake(mutableMapOf("a" to true)).apply { gone = true }
        val it = switches(phone)
        runCatching { it.mute(apps("a")) }
        assertEquals(1, kept.size)
        runCatching { it.back() }
        assertEquals(1, kept.size)
        phone.gone = false
        it.back()
        assertTrue(kept.isEmpty())
    }

    @Test fun `a line, and nothing but an app's name in it`() {
        for (how in Muted.How.entries) Muted("com.example.app_2", 10234, how).let { assertEquals(it, Muted.of(it.line())) }
        for (bad in listOf("", "a b 1", "a 1", "a 1 7", "a;reboot 1 0")) assertNull(bad, Muted.of(bad))
    }
}
