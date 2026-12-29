package com.tx24.spicyplayer.ui.controls

import android.view.KeyEvent
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Keys reaching the lyrics screen from a TV remote, a keyboard or a gamepad, seen by the activity
 * before Compose (which only routes them through what has focus, and nothing does on launch).
 * Each brings the controls up, as a touch does. With the controls hidden, a navigation key's first
 * press only brings them back, its release held back too, so it never presses a button nobody can
 * see. A gamepad's shoulder and face buttons are shortcuts: L1 and R1 skip back and on, X plays or
 * pauses, Y resyncs. A keyboard's letters are too ([LyricsKey]), while nothing is open over the
 * lyrics. Media, volume and Back keys go on as they are.
 */
class KeyInput {
    /** When the last key went down (uptime), for the controls' idle timer; 0 before any. */
    val presses = MutableStateFlow(0L)
    /** Whether the controls (or a screen over them) are up; set by the lyrics screen. */
    var controlsShown: () -> Boolean = { true }
    var onPlayPause: () -> Unit = {}
    var onPrevious: () -> Unit = {}
    var onNext: () -> Unit = {}
    var onResync: () -> Unit = {}
    /** Whether the lyrics are in front, with nothing open over them that could be typed into; set by the lyrics screen. */
    var lyricsInFront: () -> Boolean = { true }
    var onKey: (LyricsKey) -> Unit = {}
    /** Keys held down that were taken here, so their release is too. */
    private val swallowing = mutableSetOf<Int>()

    /** True when [event] was taken here and goes no further. */
    fun handle(event: KeyEvent): Boolean {
        val code = event.keyCode
        if (code in PASSED_ON) return false
        val shortcut = when (code) {
            KeyEvent.KEYCODE_BUTTON_L1 -> onPrevious
            KeyEvent.KEYCODE_BUTTON_R1 -> onNext
            KeyEvent.KEYCODE_BUTTON_X -> onPlayPause
            KeyEvent.KEYCODE_BUTTON_Y -> onResync
            else -> null
        }
        if (event.action == KeyEvent.ACTION_UP) return swallowing.remove(code) || shortcut != null
        if (event.action != KeyEvent.ACTION_DOWN) return false
        // One whose release went to another window starts over.
        if (event.repeatCount == 0) swallowing.remove(code)
        val hidden = !controlsShown()
        presses.value = event.eventTime
        if (shortcut != null) {
            if (event.repeatCount == 0) shortcut()
            return true
        }
        val key = LyricsKey.of(event)?.takeIf { lyricsInFront() }
        if (key != null) {
            swallowing += code
            if (event.repeatCount == 0 || key.repeats) onKey(key)
            return true
        }
        if (hidden && code in NAVIGATION && event.repeatCount == 0) swallowing += code
        return code in swallowing
    }

    private companion object {
        val PASSED_ON = setOf(
            KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_B, KeyEvent.KEYCODE_ESCAPE,
            KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE,
            KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_MEDIA_STOP,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_HEADSETHOOK,
        )
        val NAVIGATION = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A,
            KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_SPACE,
        )
    }
}

/**
 * What a keyboard's keys do while the lyrics are in front: listed in Settings → Controls where
 * there's a keyboard, and in Android's own list of keys. [codes] starts with the one listed there.
 */
enum class LyricsKey(val label: String, val keys: String, val codes: List<Int>, /** Held down, it goes on. */ val repeats: Boolean = false) {
    PlayPause("Play or pause", "Space or K", listOf(KeyEvent.KEYCODE_SPACE, KeyEvent.KEYCODE_K)),
    SkipBack("Skip back a few seconds", "J", listOf(KeyEvent.KEYCODE_J), repeats = true),
    SkipOn("Skip ahead a few seconds", "L", listOf(KeyEvent.KEYCODE_L), repeats = true),
    Previous("Previous song", "P", listOf(KeyEvent.KEYCODE_P)),
    Next("Next song", "N", listOf(KeyEvent.KEYCODE_N)),
    Chorus("Jump to the chorus", "C", listOf(KeyEvent.KEYCODE_C)),
    Repeat("Repeat the line being sung, or stop", "R", listOf(KeyEvent.KEYCODE_R)),
    Translate("Translation", "T", listOf(KeyEvent.KEYCODE_T)),
    Romanize("Romanization", "A", listOf(KeyEvent.KEYCODE_A)),
    Larger("Larger lyrics", "+", listOf(KeyEvent.KEYCODE_EQUALS, KeyEvent.KEYCODE_PLUS, KeyEvent.KEYCODE_NUMPAD_ADD), repeats = true),
    Smaller("Smaller lyrics", "−", listOf(KeyEvent.KEYCODE_MINUS, KeyEvent.KEYCODE_NUMPAD_SUBTRACT), repeats = true),
    Find("Find in lyrics", "F or /", listOf(KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_SLASH)),
    QuickSettings("Quick settings", "Q", listOf(KeyEvent.KEYCODE_Q)),
    Settings("Settings", ",", listOf(KeyEvent.KEYCODE_COMMA)),
    ;

    companion object {
        /** The one [event] is; with Ctrl, Alt or the Windows key it belongs to someone else. */
        fun of(event: KeyEvent): LyricsKey? =
            if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed) null
            else entries.firstOrNull { event.keyCode in it.codes }
    }
}
