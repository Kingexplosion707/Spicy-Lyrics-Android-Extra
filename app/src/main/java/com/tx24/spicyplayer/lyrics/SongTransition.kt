package com.tx24.spicyplayer.lyrics

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import com.tx24.spicyplayer.translation.TranslationResult
import kotlinx.coroutines.delay

/** The last song's lyrics during a song change ([rememberSongTransition]). */
internal class OutgoingLyrics(
    val lyrics: LyricsState.Ready,
    val translation: TranslationResult?,
    /** Where they had got to when the song changed, and when that was (uptime). */
    private val fromMs: Long,
    private val atMs: Long,
    /** They carry on in time (the last song ran into the next); otherwise they hold still. */
    val runs: Boolean,
    /** The panel they're in ([SongPanels]). */
    val panel: Int,
    private val uptime: () -> Long,
) {
    /** How far the new song's have come in over them, 0 to 1. */
    val fade = Animatable(0f)
    /** They have given way. */
    var gone by mutableStateOf(false)

    fun timeMs(): Long = if (runs) fromMs + (uptime() - atMs) else fromMs
}

/** The song change on screen, if there is one ([rememberSongTransition]), drawn with [SongPanels]. */
internal class SongTransition(
    val outgoing: OutgoingLyrics?,
    /** The panel this song's lyrics are in. */
    val panel: Int,
    private val clock: () -> Long,
) {
    /** How far into the song it is, for its lyrics to follow. */
    fun timeMs(): Long = clock()

    /** How much shows of the last song's lyrics ([leaving]), or with null of this one's: hidden while the last song's hold, fading in as they leave. */
    fun alpha(leaving: OutgoingLyrics?): Float {
        val fade = outgoing?.fade?.value ?: 1f
        return if (leaving != null) 1f - fade else fade
    }
}

/** The lyrics last on screen, the song they're for, and how far into it they are. */
internal class SungSongs(private val uptime: () -> Long = SystemClock::uptimeMillis) {
    private var lyrics: LyricsState.Ready? = null
    private var translation: TranslationResult? = null
    private var lyricsKey: String? = null
    private var outgoing: OutgoingLyrics? = null
    /** The panel this song's lyrics are in: another one for each song that comes in over the last one's lyrics. */
    var panel = 0
        private set

    private var songKey: String? = null
    private var sinceMs = 0L
    private var timeMs = 0L
    private var readAtMs = 0L
    private var moving = false
    private var droppedAtMs: Long? = null

    /**
     * How far into the song its lyrics are, with the player at [now]. A drop to the very start may
     * be the next song's clock, come before its name: the lyrics carry on a moment longer, and go
     * back only if it's still the same song then.
     */
    fun follow(now: Long): Long {
        val at = uptime()
        // Just after its name, it's this song's own clock that comes late.
        if (now < START_MS && timeMs - now > DROP_MS && at - sinceMs > SETTLED_MS) {
            val dropped = droppedAtMs ?: at.also { droppedAtMs = it }
            if (at - dropped < DROP_WAIT_MS) return reachedMs()
        }
        droppedAtMs = null
        moving = now != timeMs
        timeMs = now
        readAtMs = at
        return now
    }

    /** How far it is by now, going by the last time it was read. */
    private fun reachedMs(): Long = timeMs + if (moving) (uptime() - readAtMs).coerceIn(0L, READ_EVERY_MS) else 0L

    fun translate(translation: TranslationResult?) {
        if (lyrics != null) this.translation = translation
    }

    /** [next] is on screen for [key] from here on: the lyrics that leave for it, if the song changed. */
    fun show(next: LyricsState, nextTranslation: TranslationResult?, key: String?, enabled: Boolean): OutgoingLyrics? {
        // Nothing plays, or the song's lyrics are being looked for again or thrown away: they've
        // left the screen by now, so there's nothing to hand on to the next song.
        if (next !is LyricsState.Ready && (key == null || key == lyricsKey)) lyrics = null
        val was = lyrics
        val leaving = when {
            !enabled -> null
            outgoing?.gone == false -> outgoing
            was == null || key == null || lyricsKey == null || key == lyricsKey -> null
            else -> {
                val at = reachedMs()
                // At or past its last line, it ran into the next song; otherwise it was skipped.
                val ranOn = at >= (was.lines.maxOfOrNull { it.endMs } ?: 0L) - RAN_ON_WITHIN_MS
                // They leave once: a song with no lyrics doesn't hand them on to the one after it.
                lyrics = null
                OutgoingLyrics(was, translation, at, uptime(), ranOn, panel++, uptime)
            }
        }
        if (key != songKey) {
            songKey = key
            sinceMs = uptime()
            timeMs = 0L
            moving = false
            droppedAtMs = null
        }
        if (next is LyricsState.Ready) {
            lyrics = next
            translation = nextTranslation
            lyricsKey = key
        }
        outgoing = leaving
        return leaving
    }
}

/**
 * Song changes, wherever lyrics show (the lyrics screen, picture-in-picture, the wallpaper, the
 * overlay and the always-on display; Settings → Scroll & Sync → Song changes). When the song
 * changes while its lyrics show, they stay as the outgoing lyrics: held still after a skip,
 * carrying on in time when the song ran into the next. They give way once the new song's lyrics
 * are ready (or it turns out to have none: [LyricsState.Idle] or an error), or with [hold],
 * after a run-in, once the new song reaches its first line; then the two cross over
 * [CROSSFADE_MS]. Off ([enabled] false), nothing is kept.
 *
 * The change is noticed as the new song is composed, so no frame is drawn with neither song's
 * lyrics, or with the new ones before they fade in.
 */
@Composable
internal fun rememberSongTransition(
    lyrics: LyricsState,
    translation: TranslationResult?,
    songKey: String?,
    currentTimeMs: () -> Long,
    enabled: Boolean,
    hold: Boolean,
): SongTransition {
    val songs = remember { SungSongs() }
    val latestLyrics by rememberUpdatedState(lyrics)
    val latestTime by rememberUpdatedState(currentTimeMs)

    val outgoing = remember(lyrics, songKey, enabled) { songs.show(lyrics, translation, songKey, enabled) }?.takeIf { !it.gone }
    // The translation as it is now, for the lyrics on screen.
    LaunchedEffect(translation) { if (latestLyrics is LyricsState.Ready) songs.translate(translation) }
    // How far into the lyrics on screen it is, a few times a second, for when the song changes.
    LaunchedEffect(lyrics) {
        while (lyrics is LyricsState.Ready) {
            songs.follow(latestTime())
            delay(READ_EVERY_MS)
            // With nothing drawn (the app in the background) no frame comes, so this sleeps too.
            withFrameMillis {}
        }
    }
    LaunchedEffect(outgoing) {
        val out = outgoing ?: return@LaunchedEffect
        val since = SystemClock.uptimeMillis()
        while (SystemClock.uptimeMillis() - since < MAX_HOLD_MS) {
            val now = latestLyrics
            if (now is LyricsState.Error || now == LyricsState.Idle) break
            if (now is LyricsState.Ready) {
                if (!(hold && out.runs)) break
                val firstLine = now.lines.firstOrNull { !it.untimed }?.startMs ?: 0L
                if (latestTime() >= firstLine - FIRST_LINE_LEAD_MS) break
            }
            delay(100L)
        }
        out.fade.animateTo(1f, tween(CROSSFADE_MS, easing = EASE_OUT))
        out.gone = true
    }
    val panel = songs.panel
    return remember(outgoing, panel) { SongTransition(outgoing, panel) { songs.follow(latestTime()) } }
}

/**
 * Draws the songs on screen with [panel]: the last one while it's leaving (given its lyrics), then
 * this one (given null). A song's panel stays the same one when it becomes the last one, with all
 * it has laid out: its lyrics don't blink, and aren't laid out a second time as the next song's are.
 */
@Composable
internal fun SongPanels(transition: SongTransition, panel: @Composable (leaving: OutgoingLyrics?) -> Unit) {
    val outgoing = transition.outgoing
    for (leaving in if (outgoing == null) listOf(null) else listOf(outgoing, null)) {
        key(leaving?.panel ?: transition.panel) { panel(leaving) }
    }
}

/** In a song's panel ([SongPanels]): [value] while it's this song's, and once it's the last one's, what it was until then. */
@Composable
internal fun <T> OutgoingLyrics?.keep(value: T): T {
    val kept = remember { arrayOfNulls<Any?>(1).also { it[0] = value } }
    if (this == null) kept[0] = value
    @Suppress("UNCHECKED_CAST")
    return kept[0] as T
}

/** How often the song's time is read, for where the lyrics had got to when it changes. */
private const val READ_EVERY_MS = 250L
/** A song's very start, where the next song's clock begins, and the drop to it that's no mere correction. */
private const val START_MS = 3_000L
private const val DROP_MS = 1_000L
/** A song that has been on this long has its own clock. */
private const val SETTLED_MS = 1_000L
/** How long the next song's name may come after its clock. */
private const val DROP_WAIT_MS = 200L
/** Within this of its last line's end, a song that changes ran into the next one. */
private const val RAN_ON_WITHIN_MS = 4_000L
/** The new lyrics start coming in this long before their first line. */
private const val FIRST_LINE_LEAD_MS = 600L
/** The last song's lyrics never stay longer than this, however long the new song's intro. */
private const val MAX_HOLD_MS = 45_000L
private const val CROSSFADE_MS = 650
private val EASE_OUT = CubicBezierEasing(0f, 0f, 0.58f, 1f)
