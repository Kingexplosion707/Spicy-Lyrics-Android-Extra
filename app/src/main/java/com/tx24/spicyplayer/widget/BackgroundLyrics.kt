package com.tx24.spicyplayer.widget

import android.content.Context
import android.os.SystemClock
import com.tx24.spicyplayer.BuildConfig
import com.tx24.spicyplayer.lyrics.LocalLyricsStore
import com.tx24.spicyplayer.lyrics.LyricsFolder
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.NextLyricsBackend
import com.tx24.spicyplayer.lyrics.RemoteLyricsAdapter
import com.tx24.spicyplayer.network.data.LyricsLookupRequest
import com.tx24.spicyplayer.network.data.ProviderResult
import com.tx24.spicyplayer.network.data.RemoteLyricsResolution
import com.tx24.spicyplayer.network.data.RemoteLyricsSelection
import com.tx24.spicyplayer.network.data.showingBestSoFar
import com.tx24.spicyplayer.playback.RapidSwitchGate
import com.tx24.spicyplayer.playback.savedLyricsFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * Finds the playing song's lyrics for the widget while the lyrics screen is closed, in the
 * screen's order: the Lyrics Manager (a saved song, then the lyrics folder), the source chosen for
 * the song, the disk cache, then the sources. What the sources answer goes into the same disk
 * cache, so the screen opens on it. Only the screen's in-memory picks (a just-once upload) are
 * left out; while the screen is up it hands the widget its own pick instead.
 */
internal class BackgroundLyrics(context: Context) {
    sealed interface Result {
        /** [sourceId]: the source that answered, as the lyrics screen keys its translations on it. */
        data class Found(val lyrics: LyricsState.Ready, val sourceId: String = "") : Result
        data object None : Result
        data object Failed : Result
    }

    private val context = context.applicationContext
    private val gate = RapidSwitchGate(windowMs = 1_000L, backoffMs = 400L)

    /**
     * [romanize]: romanize on the device too (only when a widget shows it: it loads a large dictionary for Japanese).
     * [manualSpotifyId]: the Spotify ID the user set for the song, whose picks are stored apart.
     * [onSoFar] gets the best there is while a slow source is still out ([showingBestSoFar]). The
     * answer may be a better one, or that very one again.
     */
    suspend fun lookUp(
        request: LyricsLookupRequest, romanize: Boolean, manualSpotifyId: String? = null, onSoFar: (suspend (Result.Found) -> Unit)? = null,
    ): Result {
        // Found and rendered ahead from the queue ([prepareAhead]): up at once, with no work at the song change.
        if (manualSpotifyId == null) {
            synchronized(shared) { shared.ahead[aheadKey(request, romanize)] }
                ?.takeIf { (_, seconds) -> seconds == 0 || request.durationSeconds == 0 || kotlin.math.abs(seconds - request.durationSeconds) <= 3 }
                ?.let { return it.first }
        }
        // The wallpaper, overlay, always-on display, notification, haptics and widget often ask
        // for the same song at once: they share one lookup, and its answer for a few minutes.
        val key = "${request.title}\u0000${request.artist}\u0000${request.album}\u0000${request.durationSeconds}\u0000$romanize\u0000$manualSpotifyId"
        val asked = synchronized(shared) {
            shared.recent[key]?.takeIf { (answer) -> !answer.isCancelled && (!answer.isCompleted || SystemClock.elapsedRealtime() - (shared.at[key] ?: 0L) < SHARED_FOR_MS) }
                ?: run {
                    val soFar = MutableStateFlow<Result.Found?>(null)
                    Asked(shared.scope.async {
                        lookUpNow(request, romanize, manualSpotifyId) { soFar.value = it }.also { result ->
                            // A failure (offline, a source down) isn't kept: the next ask tries again.
                            if (result is Result.Failed) synchronized(shared) { shared.recent.remove(key); shared.at.remove(key) }
                        }
                    }, soFar)
                }.also {
                    shared.recent[key] = it
                    shared.at[key] = SystemClock.elapsedRealtime()
                    while (shared.recent.size > SHARED_MAX) {
                        val oldest = shared.recent.keys.first()
                        shared.recent.remove(oldest)
                        shared.at.remove(oldest)
                    }
                }
        }
        if (onSoFar == null || asked.answer.isCompleted) return asked.answer.await()
        return coroutineScope {
            val following = launch { asked.soFar.filterNotNull().collect { onSoFar(it) } }
            asked.answer.await().also { following.cancel() }
        }
    }

    /**
     * [lookUp], for what stays up while the song plays: a failure (the network asleep with the
     * screen just off, a source down for a moment) is told to [onFailed] once and asked again a
     * few times, ever further apart, until something answers. The caller cancels it with the song.
     */
    suspend fun lookUpUntilAnswered(
        request: LyricsLookupRequest, romanize: Boolean, manualSpotifyId: String? = null, onSoFar: suspend (Result.Found) -> Unit, onFailed: suspend () -> Unit,
    ): Result {
        for ((failures, wait) in RETRY_AFTER_MS.withIndex()) {
            val answer = lookUpOrFail(request, romanize, manualSpotifyId, onSoFar)
            if (answer !is Result.Failed) return answer
            if (failures == 0) onFailed()
            delay(wait)
        }
        return lookUpOrFail(request, romanize, manualSpotifyId, onSoFar)
    }

    private suspend fun lookUpOrFail(request: LyricsLookupRequest, romanize: Boolean, manualSpotifyId: String?, onSoFar: suspend (Result.Found) -> Unit): Result {
        var best: Result.Found? = null
        val answer = try {
            lookUp(request, romanize, manualSpotifyId) { best = it; onSoFar(it) }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Result.Failed
        }
        // What a search had when it broke off is on screen: it stays.
        return if (answer is Result.Failed) best ?: answer else answer
    }

    /**
     * Finds and renders the songs coming up next ([upcoming] asks the player's queue, on this
     * job's thread) one at a time while the current song plays, so each is ready the moment it
     * starts: the song change then costs no lookup and no parsing on the phone. A new call stops
     * the last one.
     */
    fun prepareAhead(upcoming: () -> List<LyricsLookupRequest>, romanize: Boolean) {
        synchronized(shared) {
            shared.aheadJob?.cancel()
            shared.aheadJob = shared.scope.launch {
                // Out of the current song's way: its lookup and first frames come first.
                delay(AHEAD_START_DELAY_MS)
                for (request in upcoming()) {
                    val key = aheadKey(request, romanize)
                    if (synchronized(shared) { shared.ahead.containsKey(key) }) continue
                    val result = runCatching { lookUpNow(request, romanize, null) }
                        .onFailure { if (it is kotlinx.coroutines.CancellationException) throw it }
                        .getOrNull() as? Result.Found ?: continue
                    synchronized(shared) {
                        shared.ahead[key] = result to request.durationSeconds
                        while (shared.ahead.size > AHEAD_MAX) shared.ahead.remove(shared.ahead.keys.first())
                    }
                }
            }
        }
    }

    private fun aheadKey(request: LyricsLookupRequest, romanize: Boolean) =
        "${request.title.trim().lowercase()}\u0000${request.artist.trim().lowercase()}\u0000$romanize"

    /** [onSoFar] gets the best so far while the sources are being asked. */
    private suspend fun lookUpNow(
        request: LyricsLookupRequest, romanize: Boolean, manualSpotifyId: String?, onSoFar: ((Result.Found) -> Unit)? = null,
    ): Result = withContext(Dispatchers.IO) {
        val folder = LyricsFolder(context, File(context.filesDir, "lyrics-folder-index.json"))
        val store = LocalLyricsStore(File(context.filesDir, "local-lyrics"))
        val writtenRomaji = context.getSharedPreferences("lyrics_sources", 0).getBoolean("writtenRomaji", true)
        savedLyricsFor(request, store, folder)?.let { return@withContext rendered(it, request, splitBackgroundVocals = true, romanize = romanize, writtenRomaji = writtenRomaji) }
        val backend = backend()
        // What shows so far is the very same once it turns out to be the answer, so nothing is laid out again.
        var last: Pair<RemoteLyricsSelection, Result>? = null
        fun rendered(pick: RemoteLyricsSelection): Result = last?.takeIf { it.first == pick }?.second
            ?: rendered(pick, request, backend.splitBackgroundVocals, romanize, writtenRomaji).also { last = pick to it }
        val known = ConcurrentHashMap<String, ProviderResult>()
        context.getSharedPreferences("source_overrides", 0)
            .getString(LocalLyricsStore.keyOf(request.title, request.artist), null)
            ?.let { chosen ->
                val found = backend.resolveFrom(request, chosen, known) as? RemoteLyricsResolution.Found
                if (found?.selection?.source?.id == chosen) return@withContext rendered(found.selection)
            }
        backend.cachedResolution(request, manualSpotifyId)?.let { cached ->
            val pick = (cached.resolution as? RemoteLyricsResolution.Found)?.selection?.let(::rendered)
            if (cached.settled) return@withContext pick ?: Result.None
            // Picked while a source ranked above it gave no real answer: it shows at once, and only
            // those sources are asked again.
            (pick as? Result.Found)?.let { onSoFar?.invoke(it) }
            cached.answers.forEach { (id, answer) -> known.putIfAbsent(id, answer) }
        }
        delay(gate.waitBeforeNetwork(SystemClock.elapsedRealtime()))
        val resolution = if (onSoFar == null) backend.resolve(request, known)
        else showingBestSoFar({ pick -> (rendered(pick) as? Result.Found)?.let(onSoFar) }) { backend.resolve(request, known, it) }
        backend.store(request, resolution, manualSpotifyId)
        val selection = (resolution as? RemoteLyricsResolution.Found)?.selection
            ?: return@withContext if (resolution is RemoteLyricsResolution.NotFound) Result.None else Result.Failed
        rendered(selection)
    }

    private fun rendered(selection: RemoteLyricsSelection, request: LyricsLookupRequest, splitBackgroundVocals: Boolean, romanize: Boolean, writtenRomaji: Boolean): Result =
        runCatching<Result> { Result.Found(RemoteLyricsAdapter.render(selection, request.durationSeconds * 1_000L, splitBackgroundVocals, romanize, writtenRomaji), selection.source.id) }
            .getOrElse { Result.Failed }

    /** Genius's human translation of the song into [target], for the translations. */
    suspend fun humanTranslation(title: String, artist: String, target: String) =
        backend().humanTranslation(title, artist, target)

    /** The one backend for everything outside the lyrics screen: rebuilt only when the key changes. */
    private fun backend(): NextLyricsBackend {
        val key = context.getSharedPreferences("spicy_lyrics_key", 0).getString("key", null).orEmpty()
            .ifBlank { BuildConfig.SPICY_LYRICS_CLIENT_KEY }
        synchronized(shared) {
            shared.backend?.takeIf { it.first == key }?.let { return it.second }
            return NextLyricsBackend(context.applicationContext, key).also { shared.backend = key to it }
        }
    }

    /** A lookup under way or done, with the best it has [soFar]. */
    private data class Asked(val answer: kotlinx.coroutines.Deferred<Result>, val soFar: MutableStateFlow<Result.Found?>)

    /** What every BackgroundLyrics in the process shares: the backend and recent lookups. */
    private object Shared {
        var backend: Pair<String, NextLyricsBackend>? = null
        val recent = LinkedHashMap<String, Asked>()
        val at = HashMap<String, Long>()
        val scope = kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.SupervisorJob() + Dispatchers.IO)
        /** Songs from the queue, found and rendered ahead, with their length in seconds. */
        val ahead = LinkedHashMap<String, Pair<Result.Found, Int>>()
        var aheadJob: kotlinx.coroutines.Job? = null
    }

    private companion object {
        val shared = Shared
        /** A finished lookup is shared this long, then asked afresh. */
        const val SHARED_FOR_MS = 5 * 60_000L
        const val SHARED_MAX = 12
        const val AHEAD_MAX = 4
        /** How long after each failed lookup the next one comes. */
        val RETRY_AFTER_MS = longArrayOf(4_000L, 12_000L, 30_000L, 60_000L)
        const val AHEAD_START_DELAY_MS = 8_000L
    }
}
