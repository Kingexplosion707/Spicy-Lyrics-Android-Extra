package com.tx24.spicyplayer.ui.settings

import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.MediaStore
import android.text.format.DateUtils
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Hearing
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tx24.spicyplayer.nearby.AskPhone
import com.tx24.spicyplayer.nearby.HeardSongs
import com.tx24.spicyplayer.nearby.HeardSongsStore
import com.tx24.spicyplayer.nearby.NearbyCheck
import com.tx24.spicyplayer.nearby.NearbyService
import com.tx24.spicyplayer.nearby.NearbyStartActivity
import com.tx24.spicyplayer.nearby.NearbyStop
import com.tx24.spicyplayer.nearby.NowPlayingFeed
import com.tx24.spicyplayer.nearby.NowPlayingNote
import com.tx24.spicyplayer.nearby.SongName
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.playback.SearchedSong
import com.tx24.spicyplayer.shade.system.ShadeShell
import com.tx24.spicyplayer.ui.components.LocalSettingsQuery
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySearchBar
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.SpicySureButton
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.ui.components.settingMatches
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Music nearby: switching the listening on, its timing, the songs heard, and where a song's name comes from. */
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
    val heard by HeardSongsStore.songs.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { HeardSongsStore.load(context) } }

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
    SubPageCard {
        SubPageRow(
            SettingsPage.NearbySongs,
            Icons.Rounded.History,
            heard?.firstOrNull()?.let { "Last heard: ${it.name.title} by ${it.name.artist}" } ?: "What the phone has recognized around you",
        )
    }
    SettingsSection("The microphone") {
        SettingRow(
            label = "Check the music every",
            description = "More often notices a skipped song sooner. Less often is easier on the battery.",
            searchDescription = "How often the microphone opens for a few seconds while the lyrics run.",
            icon = Icons.Rounded.Mic,
        ) {
            SpicySelect(
                settings.nearbyCheck.name, NearbyCheck.entries.map { it.name },
                { settings.nearbyCheck = NearbyCheck.valueOf(it) }, labels = NearbyCheck.entries.map { it.label },
            )
        }
        SettingRow(
            label = "Stop by itself after",
            description = "How long it goes on listening when there's no music.",
            icon = Icons.Rounded.HourglassBottom,
        ) {
            SpicySelect(
                settings.nearbyStop.name, NearbyStop.entries.map { it.name },
                { settings.nearbyStop = NearbyStop.valueOf(it) }, labels = NearbyStop.entries.map { it.label },
            )
        }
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
                "this is on and rests while the screen is off. The list of songs heard stays on the phone.",
            icon = Icons.Rounded.Security,
        ) {}
    }
}

/**
 * Songs heard: what the listening has recognized, the newest first, each with a way to its lyrics
 * and to a music app.
 */
@Composable
internal fun NearbySongsContent(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val heard by HeardSongsStore.songs.collectAsState()
    LaunchedEffect(Unit) { withContext(Dispatchers.IO) { HeardSongsStore.load(context) } }
    fun change(change: HeardSongs.() -> Unit) { scope.launch(Dispatchers.IO) { HeardSongsStore.change(context, change) } }
    ToggleRow(
        label = "List the songs heard",
        checked = settings.nearbyKeep,
        onCheckedChange = { settings.nearbyKeep = it },
        description = "The last ${HeardSongs.MAX}, on this phone only. Tap one for its lyrics or to play it.",
        searchDescription = "Recognition history, songs recognized nearby.",
        icon = Icons.Rounded.History,
    )
    val songs = heard ?: return
    if (songs.isEmpty()) {
        SettingRow(
            label = "No songs yet",
            description = "Switch on Listen for music nearby, and each song it recognizes is listed here.",
            icon = Icons.Rounded.MusicNote,
        )
        return
    }
    // The settings' own search looks through all of them, and brings its own field.
    val searching = LocalSettingsQuery.current.isNotBlank()
    var query by remember { mutableStateOf("") }
    var shown by remember { mutableIntStateOf(HEARD_PAGE) }
    if (songs.size >= HEARD_SEARCH_FROM && !searching) {
        SpicySearchBar(
            query,
            { query = it; shown = HEARD_PAGE },
            Modifier.fillMaxWidth().padding(vertical = SpicySpacing.S2),
            placeholder = "Search ${songs.size} songs…",
        )
    }
    val found = remember(songs, query) { songs.filter { settingMatches(query, it.name.title, it.name.artist) } }
    if (found.isEmpty()) SettingRow(label = "Nothing found", description = "None of the songs heard, or their artists, has that.", icon = Icons.Rounded.MusicNote)
    found.take(if (searching) found.size else shown).forEach { song ->
        key(song.name) { HeardRow(song) { change { remove(song.name) } } }
    }
    if (found.size > shown && !searching) SpicyButton("Show more", onClick = { shown += HEARD_PAGE }, modifier = Modifier.fillMaxWidth())
    SettingsSection("All of them") {
        SettingRow(
            label = "Clear the list",
            description = if (songs.size == 1) "1 song. This can't be undone." else "${songs.size} songs. This can't be undone.",
            icon = Icons.Rounded.DeleteSweep,
        ) { SpicySureButton("Clear", onSure = { change { clear() } }) }
    }
}

/** One song heard. A tap opens what can be done with it. */
@Composable
private fun HeardRow(song: HeardSongs.Song, onRemove: () -> Unit) {
    if (!settingMatches(LocalSettingsQuery.current, song.name.title, song.name.artist)) return
    var open by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val toLyrics = LocalCloseSettings.current
    var looking by remember { mutableStateOf(false) }
    fun toast(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    val heard = DateUtils.getRelativeDateTimeString(context, song.atMs, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, DateUtils.FORMAT_ABBREV_ALL)
    SettingRow(
        label = song.name.title,
        description = "${song.name.artist} · $heard" + if (song.times > 1) " · heard ${song.times} times" else "",
        onClick = { open = !open },
        stacked = open,
    ) {
        if (!open) Icon(Icons.Rounded.KeyboardArrowDown, "Open", tint = SpicyColors.TextSecondary, modifier = Modifier.size(20.dp))
        else Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            SpicyButton(if (looking) "Looking…" else "Lyrics", enabled = !looking, onClick = {
                looking = true
                scope.launch {
                    val found = SearchedSong.search(context, song.name.title, song.name.artist)
                    looking = false
                    when (found) {
                        SearchedSong.Outcome.Playing, SearchedSong.Outcome.Untimed -> toLyrics()
                        SearchedSong.Outcome.NotFound -> toast("No lyrics found for this song")
                        SearchedSong.Outcome.Failed -> toast("Couldn't reach the lyrics sources")
                    }
                }
            })
            SpicyButton("Play", onClick = { if (!playInMusicApp(context, song.name)) toast("No music app here takes a song by name") })
            SpicyButton("Copy", onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Song", "${song.name.title} by ${song.name.artist}"))
                toast("Copied")
            })
            SpicyButton("Remove", onClick = onRemove)
        }
    }
}

/** Has a music app find and play the song, as a voice assistant asks one to; false when none takes that. */
private fun playInMusicApp(context: Context, song: SongName): Boolean = runCatching {
    context.startActivity(
        Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
            .putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio")
            .putExtra(MediaStore.EXTRA_MEDIA_TITLE, song.title)
            .putExtra(MediaStore.EXTRA_MEDIA_ARTIST, song.artist)
            .putExtra(SearchManager.QUERY, "${song.title} ${song.artist}")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}.isSuccess

/** How many songs heard show before "Show more", and from how many there's a search field. */
private const val HEARD_PAGE = 30
private const val HEARD_SEARCH_FROM = 8

/** Opens Now Playing's own app, or null where there is none. */
private fun opener(context: Context): (() -> Unit)? =
    context.packageManager.getLaunchIntentForPackage(NowPlayingNote.APP)?.let { intent -> { runCatching { context.startActivity(intent) } } }
