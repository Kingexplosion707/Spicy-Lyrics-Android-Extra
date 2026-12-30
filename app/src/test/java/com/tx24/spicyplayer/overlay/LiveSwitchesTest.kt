package com.tx24.spicyplayer.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSwitchesTest {
    /** Android's own rules: a switch the user set moves only for the user. */
    private class Fake(val on: MutableMap<String, Boolean>, val locked: MutableSet<String> = mutableSetOf()) : LiveSwitches.Phone {
        var gone = false
        override fun may(pkg: String, uid: Int) = on.getValue(pkg)
        override fun set(pkg: String, uid: Int, on: Boolean, firm: Boolean) {
            if (gone) throw IllegalStateException("no Shizuku")
            if (pkg in locked && !firm) return
            this.on[pkg] = on
            if (firm) locked += pkg
        }
    }

    private var kept = emptyList<Muted>()
    private fun switches(phone: Fake) = LiveSwitches(kept, phone) { all, _ -> kept = all.toList() }

    @Test fun `off, and back as they were`() {
        val phone = Fake(mutableMapOf("a" to true, "b" to false, "c" to true), mutableSetOf("b", "c"))
        val it = switches(phone)
        listOf("a", "b", "c").forEach { p -> it.mute(p, 1) }
        assertEquals(mapOf("a" to false, "b" to false, "c" to false), phone.on)
        assertEquals(listOf(Muted("a", 1, false), Muted("c", 1, true)), kept)
        it.back()
        assertEquals(mapOf("a" to true, "b" to false, "c" to true), phone.on)
        // Nothing the user never touched reads as set by the user.
        assertEquals(setOf("b", "c"), phone.locked)
        assertTrue(kept.isEmpty())
    }

    @Test fun `the next process puts back what the last one switched off`() {
        val phone = Fake(mutableMapOf("a" to true))
        switches(phone).mute("a", 1)
        val next = switches(phone)
        // Off already, and it's known why.
        next.mute("a", 1)
        next.back()
        assertEquals(true, phone.on["a"])
    }

    @Test fun `written down before it's done, and kept until it's back`() {
        val phone = Fake(mutableMapOf("a" to true)).apply { gone = true }
        val it = switches(phone)
        runCatching { it.mute("a", 1) }
        assertEquals(1, kept.size)
        runCatching { it.back() }
        assertEquals(1, kept.size)
        phone.gone = false
        it.back()
        assertTrue(kept.isEmpty())
    }

    @Test fun `a line, and nothing but an app's name in it`() {
        for (one in listOf(Muted("com.example.app_2", 10234, true), Muted("a", 1, false))) assertEquals(one, Muted.of(one.line()))
        assertNull(Muted.of(""))
        assertNull(Muted.of("a b 1"))
        assertNull(Muted.of("a;reboot 1 0"))
    }
}
