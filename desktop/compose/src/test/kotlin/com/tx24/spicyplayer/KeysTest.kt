package com.tx24.spicyplayer

import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import com.tx24.spicyplayer.desktop.KeyMap
import com.tx24.spicyplayer.ui.controls.KeyInput
import com.tx24.spicyplayer.ui.controls.LyricsKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The computer's keyboard, through [KeyMap] and [KeyInput], as the window hands it over. */
class KeysTest {
    private val done = mutableListOf<LyricsKey>()
    private var inFront = true
    private var shown = true
    private var songs = 0
    private val input = KeyInput().apply {
        onKey = { done += it }
        lyricsInFront = { inFront }
        controlsShown = { shown }
        onNext = { songs++ }
    }

    @OptIn(InternalComposeUiApi::class)
    private fun press(key: Key, type: KeyEventType, now: Long = 0L, ctrl: Boolean = false): Boolean =
        KeyMap.toAndroid(KeyEvent(key, type, isCtrlPressed = ctrl), now)?.let(input::handle) ?: false
    private fun down(key: Key, now: Long = 0L, ctrl: Boolean = false) = press(key, KeyEventType.KeyDown, now, ctrl)
    private fun up(key: Key) = press(key, KeyEventType.KeyUp)

    @Test
    fun `letters act on the lyrics, once a press`() {
        assertTrue(down(Key.Spacebar))
        assertTrue("held down, it doesn't go on and off", down(Key.Spacebar, now = 500))
        assertTrue(up(Key.Spacebar))
        down(Key.K); up(Key.K)
        assertEquals(listOf(LyricsKey.PlayPause, LyricsKey.PlayPause), done)
    }

    @Test
    fun `skipping goes on while the key is held`() {
        repeat(3) { down(Key.L, now = it * 40L) }
        up(Key.L)
        assertEquals(List(3) { LyricsKey.SkipOn }, done)
    }

    @Test
    fun `with something open over the lyrics, typing is only typing`() {
        inFront = false
        assertFalse(down(Key.Spacebar))
        assertFalse(up(Key.Spacebar))
        assertFalse(down(Key.N))
        assertFalse(up(Key.N))
        assertEquals(emptyList<LyricsKey>(), done)
    }

    @Test
    fun `a key that opens something isn't typed into it while still held`() {
        down(Key.F)
        inFront = false
        assertTrue(down(Key.F, now = 500))
        assertTrue(up(Key.F))
        assertFalse("pressed again, it's a letter", down(Key.F))
        assertEquals(listOf(LyricsKey.Find), done)
    }

    @Test
    fun `keys pressed with Ctrl belong to someone else`() {
        assertFalse(down(Key.C, ctrl = true))
        up(Key.C)
        assertEquals(emptyList<LyricsKey>(), done)
    }

    @Test
    fun `a key let go of in another window starts over`() {
        down(Key.R)
        // Its release never came; the next press is a while later.
        down(Key.R, now = 5_000)
        assertEquals(listOf(LyricsKey.Repeat, LyricsKey.Repeat), done)
    }

    @Test
    fun `with the controls hidden an arrow only brings them back, and Page Down changes the song once`() {
        shown = false
        assertTrue(down(Key.DirectionDown))
        assertTrue(up(Key.DirectionDown))
        shown = true
        assertFalse(down(Key.DirectionDown))
        assertFalse(up(Key.DirectionDown))
        repeat(3) { down(Key.PageDown, now = it * 40L) }
        up(Key.PageDown)
        assertEquals(1, songs)
    }

    @Test
    fun `no key is listed twice`() {
        val codes = LyricsKey.entries.flatMap { it.codes }
        assertEquals(codes.distinct(), codes)
    }
}
