package com.tx24.spicyplayer.desktop

import android.view.KeyEvent as AndroidKey
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type

/** The keyboard as Android's keys, for the lyrics screen's key handling (KeyInput). */
object KeyMap {
    private val keys = mapOf(
        Key.DirectionUp to AndroidKey.KEYCODE_DPAD_UP, Key.DirectionDown to AndroidKey.KEYCODE_DPAD_DOWN,
        Key.DirectionLeft to AndroidKey.KEYCODE_DPAD_LEFT, Key.DirectionRight to AndroidKey.KEYCODE_DPAD_RIGHT,
        Key.Enter to AndroidKey.KEYCODE_ENTER, Key.NumPadEnter to AndroidKey.KEYCODE_NUMPAD_ENTER,
        // The media keys reach the player itself.
        Key.Tab to AndroidKey.KEYCODE_TAB, Key.MediaPlayPause to AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE,
        Key.MediaNext to AndroidKey.KEYCODE_MEDIA_NEXT, Key.MediaPrevious to AndroidKey.KEYCODE_MEDIA_PREVIOUS,
        // Page Up and Page Down change the song, as a gamepad's shoulder buttons do.
        Key.PageUp to AndroidKey.KEYCODE_BUTTON_L1, Key.PageDown to AndroidKey.KEYCODE_BUTTON_R1,
        // The keys of LyricsKey.
        Key.Spacebar to AndroidKey.KEYCODE_SPACE, Key.K to AndroidKey.KEYCODE_K, Key.J to AndroidKey.KEYCODE_J, Key.L to AndroidKey.KEYCODE_L,
        Key.P to AndroidKey.KEYCODE_P, Key.N to AndroidKey.KEYCODE_N, Key.C to AndroidKey.KEYCODE_C, Key.R to AndroidKey.KEYCODE_R,
        Key.T to AndroidKey.KEYCODE_T, Key.A to AndroidKey.KEYCODE_A, Key.F to AndroidKey.KEYCODE_F, Key.Slash to AndroidKey.KEYCODE_SLASH,
        Key.Q to AndroidKey.KEYCODE_Q, Key.Comma to AndroidKey.KEYCODE_COMMA,
        Key.Equals to AndroidKey.KEYCODE_EQUALS, Key.Plus to AndroidKey.KEYCODE_PLUS, Key.NumPadAdd to AndroidKey.KEYCODE_NUMPAD_ADD,
        Key.Minus to AndroidKey.KEYCODE_MINUS, Key.NumPadSubtract to AndroidKey.KEYCODE_NUMPAD_SUBTRACT,
    )

    /** Keys held down: how often each has repeated, and when it last did. */
    private val held = HashMap<Key, Pair<Int, Long>>()
    /** Silent for longer than any keyboard repeats, a key was let go of while another window had it. */
    private const val LET_GO_MS = 1_200L

    fun toAndroid(event: KeyEvent, now: Long = System.currentTimeMillis()): AndroidKey? {
        val code = keys[event.key] ?: return null
        val modifiers = (if (event.isShiftPressed) AndroidKey.META_SHIFT_ON else 0) or (if (event.isAltPressed) AndroidKey.META_ALT_ON else 0) or
            (if (event.isCtrlPressed) AndroidKey.META_CTRL_ON else 0) or (if (event.isMetaPressed) AndroidKey.META_META_ON else 0)
        return when (event.type) {
            KeyEventType.KeyDown -> {
                val repeats = held[event.key]?.takeIf { now - it.second < LET_GO_MS }?.first?.plus(1) ?: 0
                held[event.key] = repeats to now
                AndroidKey(AndroidKey.ACTION_DOWN, code, repeats, metaState = modifiers)
            }
            KeyEventType.KeyUp -> { held.remove(event.key); AndroidKey(AndroidKey.ACTION_UP, code, metaState = modifiers) }
            else -> null
        }
    }
}
