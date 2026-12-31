package com.tx24.spicyplayer.ui.settings

// The phone-only settings sections of :app's WallpaperSettings.kt and HapticsSettings.kt: the live
// wallpaper, the notification, the floating overlay and vibration aren't on a desktop.

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BatteryStd
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Timer

@Composable
internal fun WallpaperSection(settings: AppSettings, showPickerButton: Boolean = true, titled: Boolean = true) {}

@Composable
internal fun LyricsNotificationSection(settings: AppSettings) {}

@Composable
internal fun LyricsOverlaySection(settings: AppSettings) {}

@Composable
internal fun StatusBarLyricsContent(settings: AppSettings) {}

@Composable
internal fun OverlayLookContent(settings: AppSettings) {}

@Composable
internal fun OverlayTouchContent(settings: AppSettings) {}

@Composable
internal fun EdgeContent(settings: AppSettings) {}

@Composable
internal fun smoothCheckSummary(): String = ""

@Composable
internal fun SmoothCheckContent(settings: AppSettings) {}

internal fun askOverlayPermission(context: Context) {}

@Composable
internal fun ResyncOnResume() {}

internal fun openWallpaperPicker(context: Context) {}

@Composable
internal fun HapticsSection(settings: AppSettings) {}

/**
 * Settings → Device on a computer: what applies to a window. The lock screen, always-on display,
 * floating lyrics, live wallpaper, battery saver, screen timeout and system bars are phone things.
 */
@Composable
internal fun DeviceContent(settings: AppSettings) {
    com.tx24.spicyplayer.ui.components.ToggleRow(
        label = "Smoother motion",
        checked = settings.highRefreshRate,
        onCheckedChange = { settings.highRefreshRate = it },
        description = "Draw at your monitor's full refresh rate instead of 60 Hz. Off uses less power.",
        icon = androidx.compose.material.icons.Icons.Rounded.Animation,
    )
    com.tx24.spicyplayer.ui.components.ToggleRow(
        label = "Ambient mode",
        checked = settings.ambientMode,
        onCheckedChange = { settings.ambientMode = it },
        description = "Left alone while music plays, dim to the lyrics and the song on black. A click or key brings it back.",
        icon = androidx.compose.material.icons.Icons.Rounded.DarkMode,
    )
    com.tx24.spicyplayer.ui.components.SettingRow(
        label = "Dim After",
        description = "How long ambient mode waits after you last used the window.",
        icon = androidx.compose.material.icons.Icons.Rounded.Timer,
        enabled = settings.ambientMode,
    ) {
        com.tx24.spicyplayer.ui.components.SpicySelect(
            value = settings.ambientDelay.name,
            options = AmbientDelay.entries.map { it.name },
            labels = AmbientDelay.entries.map { it.label },
            onChange = { settings.ambientDelay = AmbientDelay.valueOf(it) },
        )
    }
    ScreenSaverSection()
    com.tx24.spicyplayer.flipper.FlipperRow()
    com.tx24.spicyplayer.ui.components.SettingsSection("Performance") {
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Low performance mode",
            checked = settings.lowPerformance,
            onCheckedChange = { settings.lowPerformance = it },
            description = "Stills the background and cover and turns off blur and glow, for smoother lyrics on slower computers.",
            icon = androidx.compose.material.icons.Icons.Rounded.Speed,
        )
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Interface animations",
            checked = settings.uiAnimations && !settings.lowPerformance,
            onCheckedChange = { settings.uiAnimations = it },
            description = "Animate the playback buttons, the queue and pop-up screens. Off in low performance mode.",
            icon = androidx.compose.material.icons.Icons.Rounded.Animation,
            enabled = !settings.lowPerformance,
        )
    }
}

@Composable
private fun ScreenSaverSection() {
    if (com.tx24.spicyplayer.desktop.saver.SaverNative.instance == null) return
    val saver = com.tx24.spicyplayer.desktop.saver.SaverSettings.shared
    com.tx24.spicyplayer.ui.components.SettingsSection("Screen saver") {
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Screen saver",
            checked = saver.enabled,
            onCheckedChange = { saver.enabled = it },
            description = "Left alone while music plays, the lyrics fill your main screen and a visualizer the others. Without music the visualizer fills them all and follows any other sound. It never starts your music. A key or the mouse ends it. Never starts over a full-screen game or video. Closing the window keeps the app by the clock for it.",
            icon = androidx.compose.material.icons.Icons.Rounded.DarkMode,
        )
        com.tx24.spicyplayer.ui.components.SettingRow(
            label = "Start After",
            description = "How long the computer has to be left alone.",
            icon = androidx.compose.material.icons.Icons.Rounded.Timer,
            enabled = saver.enabled,
        ) {
            val choices = (com.tx24.spicyplayer.desktop.saver.SaverSettings.AFTER_CHOICES + saver.afterMinutes).distinct().sorted()
            com.tx24.spicyplayer.ui.components.SpicySelect(
                value = saver.afterMinutes.toString(),
                options = choices.map { it.toString() },
                labels = choices.map { if (it == 1) "1 minute" else "$it minutes" },
                enabled = saver.enabled,
                onChange = { saver.afterMinutes = it.toInt() },
            )
        }
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Visualizer",
            checked = saver.visualizer,
            onCheckedChange = { saver.visualizer = it },
            description = "Bars that follow the sound playing, under the lyrics and big on your other screens, or on all of them without music. Off leaves the other screens black, and the screen saver only starts with music.",
            icon = androidx.compose.material.icons.Icons.Rounded.GraphicEq,
            enabled = saver.enabled,
        )
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Keep the screen on while music plays",
            checked = saver.keepAwake,
            onCheckedChange = { saver.keepAwake = it },
            description = "The screen and computer stay awake. So does other sound while the screen saver shows. Windows' own timers take over a minute after it stops.",
            icon = androidx.compose.material.icons.Icons.Rounded.LightMode,
        )
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Also on battery",
            checked = saver.onBattery,
            onCheckedChange = { saver.onBattery = it },
            description = "Run the screen saver and keep the screen on without the charger too.",
            icon = androidx.compose.material.icons.Icons.Rounded.BatteryStd,
        )
        com.tx24.spicyplayer.ui.components.ToggleRow(
            label = "Open when I sign in",
            checked = saver.openAtSignIn,
            onCheckedChange = { saver.openAtSignIn = it },
            description = "Starts quietly by the clock when you sign in to Windows, so the screen saver works without opening the app.",
            icon = androidx.compose.material.icons.Icons.Rounded.PowerSettingsNew,
        )
        com.tx24.spicyplayer.ui.components.SettingRow(
            label = "Try it",
            description = "Shows the screen saver now: the lyrics with music playing, else the visualizer.",
            icon = androidx.compose.material.icons.Icons.Rounded.PlayArrow,
        ) {
            com.tx24.spicyplayer.ui.components.SpicyButton("Start", onClick = { com.tx24.spicyplayer.desktop.DesktopLinks.startScreenSaver() })
        }
    }
}
