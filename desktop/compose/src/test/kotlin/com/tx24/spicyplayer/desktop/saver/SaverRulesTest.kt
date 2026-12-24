package com.tx24.spicyplayer.desktop.saver

import com.tx24.spicyplayer.desktop.platform.FilePreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SaverRulesTest {
    // Read-only: the tests never write a settings file.
    @Before fun keepOffDisk() { FilePreferences.readOnly = true }
    private fun settings() = SaverSettings(FilePreferences.named("screensaver-test-${System.nanoTime()}"))
    private val five = 5 * 60_000

    @Test
    fun `starts after five minutes with music, plugged in`() {
        val s = settings()
        assertTrue(SaverRules.idleLongEnough(s, playing = true, idleMs = five, onBattery = false))
        assertFalse(SaverRules.idleLongEnough(s, playing = true, idleMs = five - 1, onBattery = false))
        assertFalse(SaverRules.idleLongEnough(s, playing = true, idleMs = five, onBattery = true))
        s.afterMinutes = 1
        assertTrue(SaverRules.idleLongEnough(s, playing = true, idleMs = 60_000, onBattery = false))
        s.onBattery = true
        assertTrue(SaverRules.idleLongEnough(s, playing = true, idleMs = 60_000, onBattery = true))
        s.enabled = false
        assertFalse(SaverRules.idleLongEnough(s, playing = true, idleMs = 60_000, onBattery = false))
    }

    @Test
    fun `stays awake until a minute after the music`() {
        val s = settings()
        assertTrue(SaverRules.stayAwake(s, 59_999, onBattery = false))
        assertFalse(SaverRules.stayAwake(s, 60_000, onBattery = false))
        assertFalse(SaverRules.stayAwake(s, 0, onBattery = true))
        s.keepAwake = false
        assertFalse(SaverRules.stayAwake(s, 0, onBattery = false))
    }

    @Test
    fun `without music it starts for the visualizer, by the same rules`() {
        val s = settings()
        assertTrue(SaverRules.idleLongEnough(s, playing = false, idleMs = five, onBattery = false))
        assertFalse(SaverRules.idleLongEnough(s, playing = false, idleMs = five - 1, onBattery = false))
        assertFalse(SaverRules.idleLongEnough(s, playing = false, idleMs = five, onBattery = true))
        // No visualizer, nothing to show without music.
        s.visualizer = false
        assertFalse(SaverRules.idleLongEnough(s, playing = false, idleMs = five, onBattery = false))
        assertTrue(SaverRules.idleLongEnough(s, playing = true, idleMs = five, onBattery = false))
        s.visualizer = true
        s.enabled = false
        assertFalse(SaverRules.idleLongEnough(s, playing = false, idleMs = five, onBattery = false))
    }

    @Test
    fun `the lyrics give way to the visualizer a minute after the music`() {
        val s = settings()
        assertEquals(SaverRules.Side.LYRICS, SaverRules.side(s, song = true, sincePlayingMs = 0))
        assertEquals(SaverRules.Side.LYRICS, SaverRules.side(s, song = true, sincePlayingMs = 59_999))
        assertEquals(SaverRules.Side.VISUALIZER, SaverRules.side(s, song = true, sincePlayingMs = 60_000))
        // The player closed; but not in the moment between two songs.
        assertEquals(SaverRules.Side.VISUALIZER, SaverRules.side(s, song = false, sincePlayingMs = 5_000))
        assertEquals(SaverRules.Side.LYRICS, SaverRules.side(s, song = false, sincePlayingMs = 4_999))
        s.visualizer = false
        assertEquals(SaverRules.Side.LYRICS, SaverRules.side(s, song = true, sincePlayingMs = 59_999))
        assertEquals(null, SaverRules.side(s, song = true, sincePlayingMs = 60_000))
    }

    @Test
    fun `sound counts once a bar really rises`() {
        assertFalse(SaverRules.heard(FloatArray(64)))
        assertFalse(SaverRules.heard(FloatArray(64) { 0.01f }))
        assertTrue(SaverRules.heard(FloatArray(64).also { it[40] = 0.5f }))
    }

    private fun at(x: Int, y: Int) = (x.toLong() shl 32) or (y.toLong() and 0xFFFFFFFFL)

    @Test
    fun `a key or a real movement ends it, a nudge doesn't`() {
        // On a screen left of and above the main one, where places are negative.
        val touch = SaverRules.Touch(100, at(-500, -42))
        assertFalse(touch.touched(100, at(-500, -42)))
        assertFalse(touch.touched(101, at(-498, -43)))
        assertTrue(touch.touched(102, at(-480, -42)))
        assertTrue(SaverRules.Touch(100, at(10, 10)).touched(101, at(10, 10)))
    }

    @Test
    fun `bar colours come from the cover`() {
        val red = 0xFFD02020.toInt(); val blue = 0xFF2040D0.toInt(); val grey = 0xFF808080.toInt()
        val two = CoverPalette.of(IntArray(1000) { if (it < 700) red else blue })
        assertEquals(2, two.size)
        assertTrue(two[0].red > two[0].blue && two[1].blue > two[1].red)
        assertTrue(CoverPalette.of(IntArray(1000) { red }).size > 1)
        assertTrue(CoverPalette.of(IntArray(1000) { grey }).all { it.red == it.blue })
    }

    @Test
    fun `bars read between the bands`() {
        assertEquals(0f, bandAt(floatArrayOf(0f, 1f), 0f), 1e-6f)
        assertEquals(0.5f, bandAt(floatArrayOf(0f, 1f), 0.5f), 1e-6f)
        assertEquals(1f, bandAt(floatArrayOf(0f, 1f), 1f), 1e-6f)
    }
}
