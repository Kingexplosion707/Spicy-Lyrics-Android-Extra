package com.tx24.spicyplayer.shade.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.shade.PlayerSize
import com.tx24.spicyplayer.shade.QuietNotes
import com.tx24.spicyplayer.shade.ShadeLayout
import com.tx24.spicyplayer.shade.ShadeMotion
import com.tx24.spicyplayer.shade.ShadePart
import com.tx24.spicyplayer.shade.ShadeParts
import com.tx24.spicyplayer.shade.ShadeTune
import com.tx24.spicyplayer.shade.notes.NoteAction
import com.tx24.spicyplayer.shade.notes.NoteKind
import com.tx24.spicyplayer.shade.notes.NoteSection
import com.tx24.spicyplayer.shade.notes.ShadeNote
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileLayout
import com.tx24.spicyplayer.shade.tiles.TilePlace
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first

/** The song in the player card; its position is read every frame through [ShadeSlots.positionMs]. */
@Immutable
data class PlayerFace(
    val title: String,
    val artist: String,
    val app: String,
    val playing: Boolean,
    val durationMs: Long,
    val hasLyrics: Boolean = false,
    /** The player's own like and shuffle (or repeat) buttons, by the action to send. */
    val like: PlayerButton? = null,
    val mode: PlayerButton? = null,
    /** Where the sound goes: "Pixel Buds Pro", "Phone speaker". */
    val output: String? = null,
    /** How many players are going, and which of them this is. */
    val players: Int = 1,
    val player: Int = 0,
    val canSeek: Boolean = true,
)

@Immutable
data class PlayerButton(val action: String, val label: String, val icon: ImageBitmap? = null)

@Immutable
data class QueueSong(val id: Long, val title: String, val artist: String)

/** What the header says beside the clock. */
@Immutable
data class HeaderFace(
    val time: String = "",
    val date: String = "",
    val alarm: String? = null,
    val weather: String? = null,
    val battery: Int = 100,
    val charging: Boolean = false,
    /** "Full in 40 min", "1 day left". */
    val batteryNote: String? = null,
)

/** A sound slider: media, ring, notifications, alarm, call. */
@Immutable
data class VolumeFace(val id: Int, val label: String, val level: Float)

/** Another app's tile that can be added, or an app that can be one; [id] is its place's. */
@Immutable
data class ForeignTile(val id: String, val label: String, val icon: ImageBitmap? = null)

/** Everything the control centre draws, as Compose state; what Android says is written in from outside. */
@Stable
class ShadeModel {
    /** On screen, even a little. Everything that ticks or moves by itself waits for this ([ticking]). */
    var open by mutableStateOf(false)

    var look by mutableStateOf<ShadeLook?>(null)
    var layout by mutableStateOf(ShadeLayout.Together)
    /** Two panels of their own: notifications from one side, controls from the other. [page] is the one that's open. */
    var duo by mutableStateOf(false)
    /** The controls panel's own tiles and pieces ([com.tx24.spicyplayer.shade.tiles.DuoLayout]). */
    var duoTiles by mutableStateOf(com.tx24.spicyplayer.shade.tiles.DuoLayout.Default)
    /** The live music wallpaper is behind the panel that's open. */
    var musicBehind by mutableStateOf(false)
    var motion by mutableStateOf(ShadeMotion.Cascade)
    var parts by mutableStateOf(ShadeParts.Default)
    var columns by mutableStateOf(4)
    var tileLabels by mutableStateOf(true)
    var bigClock by mutableStateOf(true)
    var slidersSideBySide by mutableStateOf(false)
    var playerSize by mutableStateOf(PlayerSize.Lyrics)
    var playerCanvas by mutableStateOf(true)
    /** The finer choices about what shows and where. */
    var tune by mutableStateOf(ShadeTune())
    /** The cover's main colour, for a player washed in it. */
    var songColour by mutableStateOf<Color?>(null)

    var header by mutableStateOf(HeaderFace())
    var tiles by mutableStateOf(TileLayout.Default)
    val faces = mutableStateMapOf<String, TileFace>()
    val foreignTiles = mutableStateMapOf<String, ForeignTile>()
    /** Every app on the phone, by name, for [ShadeSheet.Apps]; null until they've been read. Their icons are asked for one by one. */
    var apps by mutableStateOf<List<ForeignTile>?>(null)

    /** 0 to 1, as the phone's own slider would show it. */
    var brightness by mutableStateOf(0.5f)
    var autoBrightness by mutableStateOf(true)
    var volume by mutableStateOf(0.4f)
    /** How bright the flashlight is, as its sheet opens. */
    var flashlight by mutableStateOf(1f)
    var volumes by mutableStateOf<List<VolumeFace>>(emptyList())
    fun volumeOf(stream: Int): Float = volumes.firstOrNull { it.id == stream }?.level ?: 0f

    var player by mutableStateOf<PlayerFace?>(null)
    /** The song's Canvas is running behind the player, which then goes dark with white ink. */
    var canvasShowing by mutableStateOf(false)
    var queue by mutableStateOf<List<QueueSong>>(emptyList())

    private var sorted by mutableStateOf<List<NoteSection>>(emptyList())
    var sections: List<NoteSection>
        get() = sorted
        set(value) {
            sorted = value
            // The last of the one kind that shows has gone: all show again, and the next one doesn't come up alone.
            if (value.none { it.kind == only }) only = null
        }
    /** The apps the user keeps on top and has made quiet here, by package. */
    var pinned by mutableStateOf(emptySet<String>())
    var quieted by mutableStateOf(emptySet<String>())
    /** Lately dismissed, newest first; kept only in memory. */
    var history by mutableStateOf<List<ShadeNote>>(emptyList())
    /** Notifications can't be read until the app is allowed to. */
    var notesAllowed by mutableStateOf(true)
    /** Just swiped away and still able to come back. */
    var undo by mutableStateOf<String?>(null)

    /** A short line at the bottom: why something didn't work. */
    var message by mutableStateOf<String?>(null)
    /** What can be done about it, on a button beside the line. */
    var messageButton by mutableStateOf<String?>(null)

    // Where in the panel the user is; reset as it closes.
    var editing by mutableStateOf(false)
    var page by mutableStateOf(ShadePage.Controls)
    var sheet by mutableStateOf<ShadeSheet?>(null)
    var showHistory by mutableStateOf(false)
    /** The rows of tiles past the first few, and the quiet notifications, asked for. */
    var allTiles by mutableStateOf(false)
    var quietOpen by mutableStateOf(false)
    /** Only this kind of notification, after a tap on its chip. */
    var only by mutableStateOf<NoteKind?>(null)

    fun shown(part: ShadePart): Boolean = parts.any { it.first == part && it.second }

    /** The notifications' sections, without the quiet ones where those are left out. */
    val listed: List<NoteSection> get() = if (tune.quiet == QuietNotes.Hidden) sections.filter { it.kind != NoteKind.Quiet } else sections

    /** Those that show now: just the one kind after a tap on its chip. */
    val showing: List<NoteSection>
        get() {
            val all = listed
            val kind = only?.takeIf { k -> all.any { it.kind == k } } ?: return all
            return all.filter { it.kind == kind }
        }

    /** Whether the kinds are offered to choose from: where there are a few, and always while just one shows, for the way back. */
    val offersKinds: Boolean get() = only != null || listed.count { it.kind != null } >= 3

    /** What clearing them all would clear: nothing that isn't in the list. */
    fun clearable(): List<ShadeNote> = showing.flatMap { s -> s.stacks.flatMap { it.notes } }.filter { it.clearable }

    fun closed() {
        editing = false
        sheet = null
        showHistory = false
        allTiles = false
        quietOpen = false
        message = null
        messageButton = null
        only = null
    }
}

/**
 * Runs [step] every [everyMs] while the panel is on screen, and sleeps while it's closed: the
 * panel stays put together between openings, and mustn't cost anything then.
 */
internal suspend fun ShadeModel.ticking(everyMs: Long, step: () -> Boolean) {
    while (true) {
        if (!open) snapshotFlow { open }.first { it }
        if (!step()) return
        delay(everyMs)
    }
}

/** The two halves of the split layout. */
enum class ShadePage { Notes, Controls }

/** What can open over the panel. */
enum class ShadeSheet { Connections, Brightness, Volume, Flashlight, Timer, KeepAwake, SleepTimer, Queue, Power, Apps }

/** What the control centre asks of the phone. Everything does nothing by default, for previews. */
interface ShadeActions {
    fun close() = Unit
    /** A finger is on the panel: it isn't being left alone. */
    fun touched() = Unit
    fun tapTile(place: TilePlace) = Unit
    fun holdTile(place: TilePlace) = Unit
    fun saveTiles(tiles: List<TilePlace>) = Unit
    /** The same for the two-panel layout's controls. */
    fun saveDuo(tiles: List<TilePlace>) = Unit
    /** The edit page is up: other apps' tiles are wanted. */
    fun loadStore() = Unit
    /** [ShadeSheet.Apps] is up: every app on the phone is wanted. */
    fun loadApps() = Unit
    suspend fun appIcon(pkg: String): ImageBitmap? = null
    fun brightness(level: Float, done: Boolean) = Unit
    fun toggleAutoBrightness() = Unit
    fun volume(level: Float, done: Boolean) = Unit
    fun volumeOf(id: Int, level: Float) = Unit
    fun outputs() = Unit
    fun flashlightStrength(level: Float) = Unit
    fun startTimer(minutes: Int) = Unit
    fun keepAwake(minutes: Int) = Unit
    /** Stops the music in [minutes], or as this song ends with 0. */
    fun sleepTimer(minutes: Int) = Unit

    fun playPause() = Unit
    fun next() = Unit
    fun previous() = Unit
    fun seek(positionMs: Long) = Unit
    fun playerButton(button: PlayerButton) = Unit
    fun openPlayer() = Unit
    fun openLyrics() = Unit
    fun switchPlayer(by: Int) = Unit
    fun playFromQueue(song: QueueSong) = Unit
    fun resizePlayer(size: PlayerSize) = Unit

    fun openNote(note: ShadeNote) = Unit
    fun noteAction(note: ShadeNote, action: NoteAction, reply: String? = null) = Unit
    fun dismiss(notes: List<ShadeNote>) = Unit
    fun undoDismiss() = Unit
    /** Clears every notification that shows. */
    fun clearAll() = Unit
    fun snooze(note: ShadeNote, minutes: Int) = Unit
    fun pinApp(pkg: String) = Unit
    fun quietApp(pkg: String) = Unit
    fun noteSettings(note: ShadeNote) = Unit
    fun copy(text: String) = Unit
    fun allowNotes() = Unit
    /** Typing a reply needs the keyboard, which the window has to allow. */
    fun typing(on: Boolean) = Unit

    fun openClock() = Unit
    fun openCalendar() = Unit
    fun openBattery() = Unit
    fun openSettings() = Unit
    fun openOwnSettings() = Unit
    fun openSystemPanel() = Unit
    fun power() = Unit
    fun lock() = Unit
    fun haptic(kind: ShadeHaptic) = Unit
    /** The button beside [ShadeModel.message]. */
    fun pressMessage() = Unit
    /** Every finger has left the panel. */
    fun fingersLeft() = Unit
}

enum class ShadeHaptic { Tick, Tap, On, Off, Long, Edge }

/** The moving pictures and the lyrics: drawn by Android views in the app, by stand-ins in a preview. */
@Stable
class ShadeSlots(
    /** The song's Canvas filling its box, or nothing where it has none. */
    val canvas: @Composable (Modifier) -> Unit = {},
    /** The cover, its animated one where the record has it. */
    val cover: @Composable (Modifier) -> Unit = {},
    /** The word-by-word lyrics; the text's scale against the lyrics screen's, and whether there's room for more than three lines or so. */
    val lyrics: @Composable (Modifier, Float, Boolean) -> Unit = { _, _, _ -> },
    /** What's behind the whole panel, with the look's shade over it and then the brush; the last says how much of it all shows, where it fades in. */
    val backdrop: @Composable (Modifier, Brush?, (() -> Float)?) -> Unit = { _, _, _ -> },
    val positionMs: () -> Long = { 0L },
    val appIcon: (String) -> ImageBitmap? = { null },
    val noteIcon: (ShadeNote) -> ImageBitmap? = { null },
    val notePicture: (ShadeNote) -> ImageBitmap? = { null },
    /** The main colour of an app's icon. */
    val appColour: (String) -> Color? = { null },
    val now: () -> Long = { 0L },
    val dayName: (Long) -> String = { "" },
)

/** The screen's own edges: the status bar, the gesture bar. */
@Immutable
data class ShadeInsets(val top: Dp = 0.dp, val bottom: Dp = 0.dp)
