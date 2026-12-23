package com.tx24.spicyplayer.desktop.saver

import com.sun.jna.Library
import com.sun.jna.Native

/** desktop/native (Rust): the sound playing as bars, and what Windows is doing. */
internal interface SaverNative : Library {
    fun sl_sound_start()
    fun sl_sound_stop()
    fun sl_sound_bars(out: FloatArray, len: Int): Int
    /** Windows' clock at the last key, click or mouse movement. */
    fun sl_last_input(): Int
    fun sl_idle_ms(): Int
    /** x in the high half, y in the low. */
    fun sl_mouse(): Long
    fun sl_on_battery(): Int
    /** 0 when a screen saver may start; else 1 locked, 2 something full screen. */
    fun sl_blocked(): Int
    fun sl_keep_awake(on: Int): Int
    fun sl_take_focus(window: Long)
    fun sl_return_focus()

    companion object {
        /** Null off Windows, or in a build made without Rust: there's no screen saver then. */
        val instance: SaverNative? by lazy {
            if (!System.getProperty("os.name").startsWith("Windows")) null
            else runCatching { Native.load("spicy_desktop", SaverNative::class.java) }.getOrNull()
        }
    }
}
