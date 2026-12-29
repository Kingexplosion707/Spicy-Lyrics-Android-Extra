package com.tx24.spicyplayer.ui.settings

import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tx24.spicyplayer.nearby.AskPhone
import com.tx24.spicyplayer.nearby.NearbyService
import com.tx24.spicyplayer.nearby.NearbyStartActivity
import com.tx24.spicyplayer.nearby.NowPlayingFeed
import com.tx24.spicyplayer.nearby.NowPlayingNote
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.shade.system.ShadeShell
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.ToggleRow
import kotlinx.coroutines.launch

/** Music nearby: switching the listening on, its timing, and where the song's name comes from. */
@Composable
internal fun NearbyContent(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val status by NearbyService.status.collectAsState()
    val said by NowPlayingFeed.said.collectAsState()
    // Shizuku and Now Playing may have been seen to outside the app.
    var look by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { look++; onPauseOrDispose { } }
    val shizuku = remember(look, status) { AskPhone.ready }
    val nowPlaying = remember(look) { opener(context) }

    ToggleRow(
        label = "Listen for music nearby",
        checked = status.on,
        onCheckedChange = { NearbyStartActivity.set(context, it) },
        description = when {
            !NearbyService.available -> "Not available on this phone."
            status.on -> "${status.title}. ${status.text}"
            else -> "Hears the music around the phone, works out the song, and runs its lyrics in time with it."
        },
        searchDescription = "Recognize songs playing nearby with the microphone, like Shazam, and show live lyrics.",
        icon = Icons.Rounded.Hearing,
        enabled = NearbyService.available,
    )
    SettingRow(
        label = "Lyrics timing",
        description = "Move it right if the lyrics run ahead of the music. The notification has buttons for this too, and tapping the line you hear moves them there.",
        icon = Icons.Rounded.Timer,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.nearbyNudge, range = NEARBY_NUDGE, step = 25,
            onValueChange = { settings.nearbyNudge = it }, default = 0, unit = "ms",
        )
    }
    SettingsSection("The song's name") {
        SettingRow(
            label = "Now Playing",
            description = when {
                nowPlaying == null -> "The Pixel's own recognizer isn't on this phone."
                said != null -> "Last heard: ${said?.song?.title} by ${said?.song?.artist}."
                else -> "The Pixel's own recognizer names the songs. In Now Playing's settings, keep it and its notifications on."
            },
            icon = Icons.Rounded.MusicNote,
        ) { if (nowPlaying != null) SpicyButton("Open", onClick = { nowPlaying() }) }
        ToggleRow(
            label = "Ask the phone straight away",
            checked = settings.nearbyAsk && shizuku,
            onCheckedChange = { on ->
                settings.nearbyAsk = on
                if (on && !shizuku && ShadeShell.running) scope.launch {
                    StatusBarClock.requestShizukuPermission()
                    look++
                }
            },
            description = if (shizuku) {
                "Uses the recognizer behind the Pixel's search button instead of waiting for Now Playing. It sends Google a few seconds of what's heard, as that button does."
            } else {
                "Needs Shizuku running. Without it, songs are named when Now Playing notices them, which can take a minute."
            },
            icon = Icons.Rounded.Terminal,
        )
    }
    SettingsSection("Privacy") {
        SettingRow(
            label = "What leaves the phone",
            description = "The app itself never sends or saves what the microphone hears; only asking the phone, above, does. It asks YouTube Music for the song by name (about 1 to 3 MB, " +
                "measured on the phone and deleted), and the lyrics sources and Apple's store for its lyrics and cover. The microphone is on only while " +
                "this is on, rests while the screen is off, and stops by itself after half an hour without music.",
            icon = Icons.Rounded.Security,
        ) {}
    }
}

/** Opens Now Playing's own app, or null where there is none. */
private fun opener(context: Context): (() -> Unit)? =
    context.packageManager.getLaunchIntentForPackage(NowPlayingNote.APP)?.let { intent -> { runCatching { context.startActivity(intent) } } }
