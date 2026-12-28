package com.tx24.spicyplayer.wallpaper

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockTrackerTest {
    private var now = 10_000L
    private val tracker = UnlockTracker { now }

    @Test
    fun `unlocking with the wallpaper on screen plays at once`() {
        tracker.screenOff()
        assertFalse(tracker.shown(keyguardLocked = true))
        assertTrue(tracker.locked)
        assertTrue(tracker.unlocked())
        assertFalse(tracker.locked)
    }

    @Test
    fun `an unlock told before the wallpaper shows plays once it does`() {
        tracker.screenOff()
        tracker.hidden()
        assertFalse(tracker.unlocked())
        now += 300
        assertTrue(tracker.shown(keyguardLocked = false))
        assertFalse(tracker.locked)
    }

    @Test
    fun `the keyguard still saying locked just after the unlock does not freeze the locked look`() {
        tracker.screenOff()
        tracker.unlocked()
        now += 100
        assertTrue(tracker.shown(keyguardLocked = true))
        assertFalse(tracker.locked)
        // Shown again a moment later, with the keyguard slower still.
        tracker.hidden()
        now += 200
        assertFalse(tracker.shown(keyguardLocked = true))
        assertFalse(tracker.locked)
    }

    @Test
    fun `an unlock into an app is not played when the home screen comes up much later`() {
        tracker.screenOff()
        tracker.unlocked()
        now += 60_000
        assertFalse(tracker.shown(keyguardLocked = false))
    }

    @Test
    fun `with no lock screen it plays when the wallpaper shows again`() {
        tracker.shown(keyguardLocked = false)
        tracker.hidden()
        tracker.screenOff()
        assertTrue(tracker.shown(keyguardLocked = false))
    }

    @Test
    fun `it plays once per unlock and again after the next lock`() {
        tracker.shown(keyguardLocked = false)
        tracker.screenOff()
        assertTrue(tracker.unlocked())
        assertFalse(tracker.unlocked())
        now += 500
        tracker.screenOff()
        assertTrue(tracker.locked)
        assertTrue(tracker.unlocked())
    }

    @Test
    fun `locking again within the settling time is believed`() {
        tracker.screenOff()
        tracker.unlocked()
        now += 500
        tracker.screenOff()
        assertFalse(tracker.shown(keyguardLocked = true))
        assertTrue(tracker.locked)
    }
}
