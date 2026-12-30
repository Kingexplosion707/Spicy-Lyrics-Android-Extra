package com.tx24.spicyplayer.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.Battery3Bar
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeviceThermostat
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.StayCurrentPortrait
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.runtime.Composable
import com.tx24.spicyplayer.edge.EdgeEverywhere
import com.tx24.spicyplayer.power.PhoneHeat
import com.tx24.spicyplayer.power.rememberBatterySaverOn
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.ToggleRow

/** The Battery saver card's one-line summary: how many things it turns off, and whether it's on now. */
internal fun batterySaverSummary(settings: AppSettings, saverOn: Boolean): String {
    val count = listOf(
        settings.saverStopsEdgeEverywhere && EdgeEverywhere.available,
        settings.saverStopsAlwaysOn, settings.saverStopsOverlay, settings.saverStopsNotification,
        settings.saverStopsBackgroundHaptics, settings.saverStopsKeepScreenOn, settings.saverStopsHighRefreshRate,
        settings.saverLowPerformance, settings.saverStopsListening, settings.saverStopsHeardAudio, settings.saverStopsFetchAhead,
    ).count { it }
    val what = if (count == 0) "Turns nothing off" else "Turns off $count ${if (count == 1) "thing" else "things"}"
    return if (saverOn) "On now · $what" else "$what while it's on"
}

/**
 * Settings → Device → Battery saver: what the phone's battery saver turns off in the app. Each
 * feature stays switched on, rests while the battery saver is on, and comes back after. And what
 * a hot phone slows down.
 */
@Composable
internal fun BatterySaverContent(settings: AppSettings) {
    val saverOn = rememberBatterySaverOn()
    SettingRow(
        label = "Battery saver",
        description = if (saverOn) {
            "On now: what's switched on below is resting until it's off."
        } else {
            "Off now. While the phone's battery saver is on, or when below, what's switched on below rests."
        },
        icon = Icons.Rounded.BatterySaver,
    )
    ToggleRow(
        label = "Always save battery",
        checked = settings.saverAlways,
        onCheckedChange = { settings.saverAlways = it },
        description = "Rests what's switched on below all the time, as if the phone's battery saver were on.",
        icon = Icons.Rounded.BatteryAlert,
    )
    SettingRow(
        label = "Also save battery below",
        description = "When the battery drops to this level and the phone isn't charging, even with the phone's battery saver off.",
        icon = Icons.Rounded.Battery3Bar,
        enabled = !settings.saverAlways,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.saverBelowPercent,
            range = 0..50,
            step = 5,
            onValueChange = { settings.saverBelowPercent = it },
            default = 0,
            enabled = !settings.saverAlways,
            valueText = { if (it == 0) "Off" else "$it %" },
        )
    }
    ToggleRow(
        label = "Turn off the always-on display",
        checked = settings.saverStopsAlwaysOn,
        onCheckedChange = { settings.saverStopsAlwaysOn = it },
        description = "No lyrics when the screen turns off, and the lyrics screen lets the screen sleep.",
        icon = Icons.Rounded.Nightlight,
    )
    ToggleRow(
        label = "Turn off the lyrics overlay",
        checked = settings.saverStopsOverlay,
        onCheckedChange = { settings.saverStopsOverlay = it },
        description = "The floating lyrics and the status bar lyrics hide and stop looking up lyrics.",
        icon = Icons.Rounded.Layers,
    )
    if (EdgeEverywhere.available) ToggleRow(
        label = "Turn off the edge visualizer over apps",
        checked = settings.saverStopsEdgeEverywhere,
        onCheckedChange = { settings.saverStopsEdgeEverywhere = it },
        description = "The light round the edge hides and stops listening to the phone's sound.",
        icon = Icons.Rounded.GraphicEq,
    )
    ToggleRow(
        label = "Pause the lyrics notification",
        checked = settings.saverStopsNotification,
        onCheckedChange = { settings.saverStopsNotification = it },
        description = "The live line stops updating and stops following the player.",
        icon = Icons.Rounded.Notifications,
    )
    ToggleRow(
        label = "Stop background haptics",
        checked = settings.saverStopsBackgroundHaptics,
        onCheckedChange = { settings.saverStopsBackgroundHaptics = it },
        description = "No vibrations outside the app, and no song analysis for them.",
        icon = Icons.Rounded.Vibration,
    )
    ToggleRow(
        label = "Stop listening to stay in sync",
        checked = settings.saverStopsListening,
        onCheckedChange = { settings.saverStopsListening = it },
        description = "The lyrics follow the player's own position only.",
        icon = Icons.Rounded.Hearing,
    )
    ToggleRow(
        label = "Stop hearing songs' audio",
        checked = settings.saverStopsHeardAudio,
        onCheckedChange = { settings.saverStopsHeardAudio = it },
        description = "Haptics from the song itself downloads and analyses nothing; songs already heard still play.",
        icon = Icons.Rounded.GraphicEq,
    )
    ToggleRow(
        label = "Don't fetch lyrics ahead",
        checked = settings.saverStopsFetchAhead,
        onCheckedChange = { settings.saverStopsFetchAhead = it },
        description = "Only the playing song's lyrics are looked up, not the next songs in the queue.",
        icon = Icons.Rounded.CloudOff,
    )
    SettingsSection("Lyrics screen") {
        ToggleRow(
            label = "Let the screen turn off",
            checked = settings.saverStopsKeepScreenOn,
            onCheckedChange = { settings.saverStopsKeepScreenOn = it },
            description = "Keep the screen on is ignored, so the screen times out as usual.",
            icon = Icons.Rounded.StayCurrentPortrait,
        )
        ToggleRow(
            label = "Draw at 60 Hz",
            checked = settings.saverStopsHighRefreshRate,
            onCheckedChange = { settings.saverStopsHighRefreshRate = it },
            description = "Smoother motion is ignored, halving the frames on a 120 Hz screen.",
            icon = Icons.Rounded.Animation,
        )
        ToggleRow(
            label = "Low performance mode",
            checked = settings.saverLowPerformance,
            onCheckedChange = { settings.saverLowPerformance = it },
            description = "Stills the background and cover and turns off blur and glow while it's on.",
            icon = Icons.Rounded.Speed,
        )
    }
    val hot = PhoneHeat.hot ?: return
    SettingsSection("When the phone is hot") {
        ToggleRow(
            label = "Draw less until it cools down",
            checked = settings.easeOffWhenHot,
            onCheckedChange = { settings.easeOffWhenHot = it },
            description = if (hot && settings.easeOffWhenHot) {
                "It's hot now: the wallpaper and edge light move at 30 frames a second and the lyrics at 60."
            } else {
                "Android slows a hot phone down. The wallpaper and edge light then move at 30 frames a second and the lyrics at 60, so it's quick again sooner."
            },
            icon = Icons.Rounded.DeviceThermostat,
            searchDescription = "Heat, hot, warm, thermal, lag: fewer frames for the wallpaper, edge light and lyrics until the phone has cooled down.",
        )
    }
}
