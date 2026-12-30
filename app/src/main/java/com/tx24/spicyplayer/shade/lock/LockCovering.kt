package com.tx24.spicyplayer.shade.lock

/**
 * Whether the lock panel hides everything under it right now, for the app's own live wallpaper:
 * Android goes on calling that one visible, and it would play and draw for nobody. Main thread.
 */
internal object LockCovering {
    private val listeners = mutableSetOf<() -> Unit>()
    var on = false
        set(value) { if (field != value) { field = value; listeners.toList().forEach { it() } } }

    fun addListener(listener: () -> Unit) { listeners += listener }
    fun removeListener(listener: () -> Unit) { listeners -= listener }
}
