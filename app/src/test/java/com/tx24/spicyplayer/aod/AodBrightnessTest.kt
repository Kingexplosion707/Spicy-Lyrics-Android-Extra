package com.tx24.spicyplayer.aod

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AodBrightnessTest {
    @Test
    fun `low levels dim what is drawn and keep the screen at its lowest`() {
        assertEquals(0.004f, AodBrightness.windowBrightness(0f), 1e-6f)
        assertEquals(0.004f, AodBrightness.windowBrightness(30f), 1e-6f)
        assertTrue(AodBrightness.contentAlpha(0f) < 0.5f)
        assertEquals(1f, AodBrightness.contentAlpha(40f), 1e-6f)
    }

    @Test
    fun `high levels raise the screen`() {
        assertTrue(AodBrightness.windowBrightness(70f) > AodBrightness.windowBrightness(50f))
        assertEquals(0.6f, AodBrightness.windowBrightness(100f), 1e-4f)
    }

    @Test
    fun `brighter light gives a higher level, and the bias shifts it`() {
        val dark = AodBrightness.levelForLux(0f)
        val room = AodBrightness.levelForLux(100f)
        val sun = AodBrightness.levelForLux(30_000f)
        assertTrue(dark < room && room < sun)
        assertEquals(100f, sun, 1e-4f)
        assertEquals(room + 10f, AodBrightness.levelForLux(100f, 10), 1e-4f)
        assertEquals(0f, AodBrightness.levelForLux(0f, -40), 1e-4f)
    }
}

class AodAdaptiveBrightnessTest {
    @Test
    fun `the first reading is taken at once`() {
        val a = AodBrightness.Adaptive(5f)
        assertEquals(200f, a.step(200f, 0L)!!, 1f)
    }

    @Test
    fun `brighter light brightens within a second or two`() {
        val a = AodBrightness.Adaptive(5f)
        a.step(20f, 0L)
        var moved: Float? = null
        var t = 0L
        while (moved == null && t < 3_000L) { t += 400L; moved = a.step(2_000f, t) }
        assertTrue("took $t ms", moved != null && t <= 1_200L)
    }

    @Test
    fun `a hand passing over the sensor doesn't dim it`() {
        val a = AodBrightness.Adaptive(5f)
        a.step(300f, 0L)
        // A second of darkness, then the light back.
        assertEquals(null, a.step(1f, 400L))
        assertEquals(null, a.step(1f, 800L))
        assertEquals(null, a.step(1f, 1_200L))
        assertEquals(null, a.step(300f, 1_600L))
        assertEquals(300f, a.lux, 1f)
    }

    @Test
    fun `a dark room dims it after a few seconds`() {
        val a = AodBrightness.Adaptive(5f)
        a.step(300f, 0L)
        var t = 0L
        var moved: Float? = null
        while (moved == null && t < 20_000L) { t += 400L; moved = a.step(2f, t) }
        assertTrue("took $t ms", moved != null && t in 1_500L..6_000L)
        // and keeps settling down to the dark.
        while (t < 30_000L) { t += 400L; a.step(2f, t) }
        assertTrue(a.lux < 5f)
    }

    @Test
    fun `small wobbles leave it alone`() {
        val a = AodBrightness.Adaptive(5f)
        a.step(100f, 0L)
        var t = 0L
        repeat(50) { t += 400L; assertEquals(null, a.step(if (it % 2 == 0) 110f else 92f, t)) }
    }
}
