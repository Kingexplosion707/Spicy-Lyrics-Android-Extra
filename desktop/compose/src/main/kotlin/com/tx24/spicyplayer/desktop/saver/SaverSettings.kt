package com.tx24.spicyplayer.desktop.saver

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.desktop.platform.FilePreferences
import com.tx24.spicyplayer.desktop.platform.WindowsIntegration
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Settings → Device → Screen saver, kept in this computer's own file (a phone has no use for them). */
internal class SaverSettings(private val prefs: SharedPreferences) {
    var enabled by boolean("enabled", true)
    var visualizer by boolean("visualizer", true)
    var onBattery by boolean("onBattery", false)
    var keepAwake by boolean("keepAwake", true)
    var openAtSignIn by boolean("openAtSignIn", true) { WindowsIntegration.openAtSignIn(it) }

    private var minutes by mutableStateOf(prefs.getInt("afterMinutes", 5))
    var afterMinutes: Int
        get() = minutes.coerceIn(1, 120)
        set(value) { minutes = value; prefs.edit().putInt("afterMinutes", value).apply() }

    /** Said once: the app stays by the clock when its window closes. */
    var toldAboutTray by boolean("toldAboutTray", false)

    private fun boolean(key: String, default: Boolean, onSet: (Boolean) -> Unit = {}) = object : ReadWriteProperty<Any?, Boolean> {
        private var value by mutableStateOf(prefs.getBoolean(key, default))
        override fun getValue(thisRef: Any?, property: KProperty<*>) = value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) {
            this.value = value
            prefs.edit().putBoolean(key, value).apply()
            onSet(value)
        }
    }

    companion object {
        val AFTER_CHOICES = listOf(1, 2, 3, 5, 10, 15, 30, 60)
        val shared by lazy { SaverSettings(FilePreferences.named("screensaver")) }
    }
}
