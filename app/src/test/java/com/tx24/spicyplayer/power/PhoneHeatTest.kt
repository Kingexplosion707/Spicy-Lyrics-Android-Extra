package com.tx24.spicyplayer.power

import com.tx24.spicyplayer.ui.settings.FrameLimit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PhoneHeatTest {
    private val rule = HeatRule()

    @After
    fun cool() {
        PhoneHeat.hot = null
        PhoneHeat.on = true
    }

    @Test
    fun `heat counts at once, cooling down after a minute`() {
        assertNull(rule.at(true, 1_000))
        assertTrue(rule.hot)
        assertEquals(60_000L, rule.at(false, 10_000))
        assertTrue(rule.hot)
        assertEquals(20_000L, rule.at(false, 50_000))
        assertNull(rule.at(false, 70_000))
        assertFalse(rule.hot)
    }

    @Test
    fun `a phone that gets hot again starts the minute anew`() {
        rule.at(true, 0)
        rule.at(false, 10_000)
        assertNull(rule.at(true, 40_000))
        assertEquals(60_000L, rule.at(false, 50_000))
        assertTrue(rule.hot)
    }

    @Test
    fun `what someone reads keeps more frames than what's behind it`() {
        val screen = FrameLimit.Screen.stepNs
        assertEquals(screen, PhoneHeat.front(screen))
        PhoneHeat.hot = false
        assertEquals(screen, PhoneHeat.behind(screen))
        PhoneHeat.hot = true
        assertEquals(FrameLimit.Usual.stepNs, PhoneHeat.front(screen))
        assertEquals(FrameLimit.Saver.stepNs, PhoneHeat.behind(FrameLimit.Usual.stepNs))
        // Never more than it draws anyway.
        assertEquals(FrameLimit.Saver.stepNs, PhoneHeat.front(FrameLimit.Saver.stepNs))
        PhoneHeat.on = false
        assertEquals(screen, PhoneHeat.front(screen))
        assertEquals(screen, PhoneHeat.behind(screen))
    }
}
