package com.tx24.spicyplayer.shade

import com.tx24.spicyplayer.shade.lock.LockFacts
import com.tx24.spicyplayer.shade.lock.LockNotes
import com.tx24.spicyplayer.shade.lock.LockPrivacy
import com.tx24.spicyplayer.shade.lock.LockRules
import com.tx24.spicyplayer.shade.lock.LockRules.Kind
import com.tx24.spicyplayer.shade.lock.LockRules.Seen
import com.tx24.spicyplayer.shade.lock.LockScreenWindow
import com.tx24.spicyplayer.shade.lock.LockStance
import com.tx24.spicyplayer.shade.lock.OnLock
import com.tx24.spicyplayer.shade.lock.ScreenLight
import com.tx24.spicyplayer.shade.notes.NoteAction
import com.tx24.spicyplayer.shade.notes.NoteMessage
import com.tx24.spicyplayer.shade.notes.ShadeNote
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lock screen panel's plain parts: when it's up, what it gives way to, and what it may say. */
class LockPanelTest {
    private val locked = LockFacts(on = true, locked = true, light = ScreenLight.On)
    private val lockScreen = Seen(Kind.System, focused = true, large = true, lockScreen = true)

    @Test fun `it's up only on a locked phone, and only when switched on`() {
        assertEquals(LockStance.Shown, LockRules.stance(locked))
        assertEquals(LockStance.Gone, LockRules.stance(locked.copy(locked = false)))
        assertEquals(LockStance.Gone, LockRules.stance(locked.copy(on = false)))
    }

    @Test fun `with the screen off it's black, and it leaves Android's always-on display alone`() {
        assertEquals(LockStance.Dark, LockRules.stance(locked.copy(light = ScreenLight.Off)))
        assertEquals(LockStance.Clear, LockRules.stance(locked.copy(light = ScreenLight.Dozing)))
        // Before it has locked too, and whatever was on screen: so none of that is seen as it comes back on.
        assertEquals(LockStance.Dark, LockRules.stance(locked.copy(light = ScreenLight.Off, locked = false, covered = true)))
    }

    @Test fun `it's black until the app's always-on display is there`() {
        for (light in ScreenLight.entries) assertEquals(LockStance.Dark, LockRules.stance(locked.copy(light = light, coming = true)))
        // Whatever was there as the screen went off doesn't let Android's lock screen through.
        assertEquals(LockStance.Dark, LockRules.stance(locked.copy(coming = true, covered = true)))
    }

    @Test fun `with the screen on it gives way to anything over the lock screen, and at any time to the PIN and the app's always-on display`() {
        assertEquals(LockStance.Gone, LockRules.stance(locked.copy(covered = true)))
        for (light in ScreenLight.entries) {
            assertEquals(LockStance.Gone, LockRules.stance(locked.copy(light = light, aside = true)))
            assertEquals(LockStance.Clear, LockRules.stance(locked.copy(light = light, alwaysOn = true)))
        }
    }

    @Test fun `calls, alarms, keyboards and the power menu cover it, the lock screen and small panels don't`() {
        assertFalse(LockRules.covered(listOf(lockScreen, Seen(Kind.System), Seen(Kind.System, focused = true), Seen(Kind.Other), Seen(Kind.App, own = true))))
        assertTrue(LockRules.covered(listOf(lockScreen, Seen(Kind.App))))
        assertTrue(LockRules.covered(listOf(lockScreen, Seen(Kind.Keyboard))))
        assertTrue(LockRules.covered(listOf(Seen(Kind.System, focused = true, large = true), lockScreen.copy(focused = false))))
    }

    private fun LockScreenWindow.sees(window: Int, title: String? = null, root: String? = null, marks: Boolean = false, justOn: Boolean = false) =
        isIt(window, title, { root }, { marks }, justOn)

    @Test fun `Android's lock screen is known by its name, its outermost view or what's in it`() {
        // The Pixel on the Android 17 beta: the window has a name, and none of the views looked for can be found.
        assertTrue(LockScreenWindow().sees(8, title = "NotificationShade"))
        assertTrue(LockScreenWindow().sees(8, root = "scene_window_root"))
        assertTrue(LockScreenWindow().sees(8, marks = true))
        assertFalse(LockScreenWindow().sees(8, title = "  ", root = "global_actions"))
    }

    @Test fun `once known it stays known, and nothing else is taken for it`() {
        val window = LockScreenWindow()
        assertTrue(window.sees(8, title = "NotificationShade"))
        assertTrue(window.sees(8))
        assertFalse(window.sees(9, justOn = true))
        // Android's part that draws it started again: a new window.
        assertTrue(window.sees(12, title = "NotificationShade"))
        assertFalse(window.sees(8))
    }

    @Test fun `with nothing to know it by it's what has the focus as the screen comes on`() {
        val window = LockScreenWindow()
        assertFalse(window.sees(9))
        assertTrue(window.sees(8, justOn = true))
        assertFalse(window.sees(9))
        // The name says better.
        assertTrue(window.sees(9, title = "NotificationShade"))
    }

    @Test fun `the PIN and quick settings are told by the names in the lock screen Android draws itself`() {
        for (name in listOf(null, "scene_window_root", "element:lockscreen", "notification_stack_scroller", "device_entry_icon_view")) assertFalse(LockRules.busy(name))
        for (name in listOf("element:BouncerContent", "pin_pad_grid", "quick_settings_panel", "shade_header_root")) assertTrue(LockRules.busy(name))
        assertTrue(LockRules.usual("element:lockscreen"))
        assertFalse(LockRules.usual("scene_window_root"))
    }

    @Test fun `a screen's title says whose it is without waiting for its app`() {
        val ours = setOf("Spicy Lyrics Plus")
        val never = { error("asked an app that's busy starting") }
        assertFalse(LockRules.ours("Camera", ours, never))
        assertTrue(LockRules.ours("Spicy Lyrics Plus", ours, never))
        assertTrue(LockRules.ours(null, ours) { true })
        assertFalse(LockRules.ours(" ", ours) { false })
    }

    private val chat = ShadeNote(
        key = "chat", pkg = "chat", app = "Chat", title = "Sam", text = "Your code is 123456", longText = "All of it", code = "123456", picture = true,
        messages = listOf(NoteMessage("Sam", "Your code is 123456", 1)), actions = listOf(NoteAction(0, "Reply", reply = true), NoteAction(1, "Mark as read")),
    )

    private fun shown(note: ShadeNote, privacy: LockPrivacy = LockPrivacy()) = LockNotes.of(listOf(note), privacy, "Unlock to see it").singleOrNull()

    @Test fun `a private notification says only whose it is until the phone is unlocked`() {
        val note = shown(chat)!!
        assertEquals("Chat", note.title)
        assertEquals("Unlock to see it", note.text)
        assertFalse("123456" in note.toString() || "Sam" in note.toString() || "All of it" in note.toString())
        assertTrue(note.faceless && note.actions.isEmpty())
        assertEquals("Sam", shown(chat, LockPrivacy(open = true))!!.title)
    }

    @Test fun `its app's own public version stands in where there's one`() {
        val note = shown(chat.copy(lockTitle = "New message", lockText = "From someone"))!!
        assertEquals("New message" to "From someone", note.title to note.text)
    }

    @Test fun `what the phone allows on its lock screen decides`() {
        assertEquals("Sam", shown(chat, LockPrivacy(says = true))!!.title)
        assertEquals("Sam", shown(chat.copy(onLock = OnLock.All))!!.title)
        assertEquals(null, shown(chat.copy(onLock = OnLock.All), LockPrivacy(shows = false, says = true)))
        assertEquals(null, shown(chat.copy(onLock = OnLock.Secret), LockPrivacy(says = true)))
        assertEquals(null, shown(chat.copy(silent = true), LockPrivacy(says = true, silent = false)))
    }

    @Test fun `no codes or buttons on a locked phone, even where the words show`() {
        val note = shown(chat, LockPrivacy(says = true))!!
        assertEquals(null, note.code)
        assertTrue(note.actions.isEmpty())
    }

    @Test
    fun `what was read when more could be said is known to say too much`() {
        val usual = LockPrivacy()
        assertFalse(usual.saysMoreThan(usual))
        assertTrue(LockPrivacy(open = true).saysMoreThan(usual))
        assertTrue(LockPrivacy(says = true).saysMoreThan(usual))
        assertTrue(usual.saysMoreThan(LockPrivacy(shows = false)))
        assertTrue(usual.saysMoreThan(LockPrivacy(silent = false)))
        assertFalse(usual.saysMoreThan(LockPrivacy(open = true)))
        assertFalse(usual.saysMoreThan(LockPrivacy(says = true)))
    }
}
