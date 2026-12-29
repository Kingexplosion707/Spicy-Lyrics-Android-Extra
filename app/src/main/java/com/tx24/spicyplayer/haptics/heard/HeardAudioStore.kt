package com.tx24.spicyplayer.haptics.heard

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.LruCache
import com.tx24.spicyplayer.haptics.AudioOnsetAnalyzer
import com.tx24.spicyplayer.haptics.HeardAudioSource
import com.tx24.spicyplayer.haptics.HeardWant
import com.tx24.spicyplayer.haptics.HeardTrack
import com.tx24.spicyplayer.haptics.MusicHapticScore
import com.tx24.spicyplayer.nativecore.SpicyNative
import com.tx24.spicyplayer.network.data.spotify.SharedSpotify
import com.tx24.spicyplayer.platform.QuietWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import timber.log.Timber
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/**
 * Haptics heard from the song itself: finds the playing and the next song's official audio
 * ([OfficialAudio]), hears every hit and note in it ([AudioOnsetAnalyzer]), lines it up with the
 * Spotify analysis (or drops it when it doesn't fit: another recording, a cut), keeps what was
 * heard and deletes the audio. The score then follows the real recording ([cached]).
 *
 * Kind to YouTube, so it never gets the phone blocked: one song at a time, at least
 * [MIN_SPACING_MS] (plus a random wait) apart, at most [PER_HOUR] songs an hour and [PER_DAY] a
 * day, only the playing song and the next, never one already heard or known to have no match
 * (for [MISS_DAYS] days). A refusal (a 429, a captcha, a 403) stops it for half an hour, doubling
 * with each refusal in a row up to a day. Off by default; over mobile data only when allowed.
 */
object HeardAudioStore : HeardAudioSource.Store {
    private const val MIN_SPACING_MS = 25_000L
    private const val JITTER_MS = 15_000L
    private const val PER_HOUR = 20
    private const val PER_DAY = 150
    private const val MISS_DAYS = 14L
    private const val FIRST_COOLDOWN_MS = 30 * 60_000L
    private const val MAX_COOLDOWN_MS = 24 * 60 * 60_000L
    private const val MAX_FILES = 400

    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    private lateinit var ui: SharedPreferences
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val memory = LruCache<String, HeardTrack>(8)
    private val wanted = Channel<List<HeardWant>>(Channel.CONFLATED)
    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    private val updatesFlow = MutableStateFlow<String?>(null)
    /** The Spotify ID of the song last heard, as it's ready. */
    val updates: StateFlow<String?> = updatesFlow

    fun init(context: Context) {
        app = context.applicationContext
        prefs = app.getSharedPreferences("heard_audio", Context.MODE_PRIVATE)
        ui = app.getSharedPreferences("ui", Context.MODE_PRIVATE)
        scope.launch { work() }
        HeardAudioSource.store = this
    }

    private val ready get() = ::prefs.isInitialized
    private val enabled get() = ready && ui.getBoolean("hapticsFromAudio", false)
    private val dir get() = File(app.cacheDir, "heard").apply { mkdirs() }
    private fun file(trackId: String) = File(dir, "$trackId.txt")

    /** What was heard of [trackId], if it's been heard and loaded; never touches the disk or network. */
    override fun cached(trackId: String?): HeardTrack? {
        if (trackId == null || !enabled) return null
        return memory.get(trackId)
    }

    /** [trackId]'s heard audio from memory or disk, or null; call off the main thread. */
    override fun load(trackId: String?): HeardTrack? {
        if (trackId == null || !enabled) return null
        memory.get(trackId)?.let { return it }
        val f = file(trackId)
        if (!f.exists()) return null
        return HeardTrack.decode(f.readText())?.also { memory.put(trackId, it) }
    }

    /** Hears [current] and then [next] when they haven't been, as the limits allow; replaces any earlier wish. */
    override fun want(current: HeardWant, next: HeardWant?) {
        if (!enabled) return
        wanted.trySend(listOfNotNull(current, next))
    }

    private suspend fun work() {
        for (list in wanted) {
            for (want in list) {
                if (!enabled) break
                runCatching { hear(want) }
                    .onFailure { Timber.tag("HeardAudio").w(it, "couldn't hear %s", want.meta.title) }
                // A newer wish (the song changed) replaces what's left of this one.
                if (!wanted.isEmpty) break
            }
        }
    }

    private suspend fun hear(want: HeardWant) {
        val extras = SharedSpotify.extras(app.cacheDir)
        val trackId = want.spotifyId ?: extras.trackIds(want.meta, null).firstOrNull() ?: return
        if (load(trackId) != null) { updatesFlow.value = trackId; return }
        if (missedRecently(trackId)) return
        val analysis = extras.audioAnalysis(trackId) ?: return
        if (!networkAllowed() || com.tx24.spicyplayer.power.SaverRule.HeardAudio.stopsNow(app)) return
        waitForTurn() ?: return

        val audio = OfficialAudio(client)
        val temp = File(app.cacheDir, "heard-$trackId.audio")
        try {
            val found = try {
                audio.find(want.meta.title, want.meta.artist, want.meta.durationMs)
            } catch (e: YouTubeRefused) {
                refused(); return
            }
            if (found == null) { miss(trackId); return }
            val ok = try {
                audio.download(found, temp)
            } catch (e: YouTubeRefused) {
                refused(); return
            }
            // A stream that wouldn't download or decode may work another day.
            if (!ok) { miss(trackId, retryDays = 1); return }
            prefs.edit().putInt("refusals", 0).apply()
            // The song plays on meanwhile: what's drawn goes first.
            val track = withContext(QuietWork) {
                val pcm = AudioDecoder.decode(temp)
                temp.delete()
                if (pcm == null) { miss(trackId, retryDays = 1); return@withContext null }
                // The number crunching natively (Rust) when the library loaded, else in Kotlin: same result.
                val heard = AudioOnsetAnalyzer.hear(pcm.samples, pcm.sampleRate, SpicyNative::audioFeatures)
                val reference = MusicHapticScore.loudnessCurve(analysis, want.meta.durationMs)
                val offset = AudioOnsetAnalyzer.align(heard, reference)
                if (offset == null) { miss(trackId); return@withContext null }
                Timber.tag("HeardAudio").i("heard %s: %d sounds, offset %d ms", want.meta.title, heard.onsets.size, offset)
                AudioOnsetAnalyzer.aligned(heard, offset)
            } ?: return
            file(trackId).writeText(track.encode())
            trim()
            memory.put(trackId, track)
            updatesFlow.value = trackId
        } finally {
            temp.delete()
        }
    }

    /** Waits until the limits allow another song; null when they won't for a long while. */
    private suspend fun waitForTurn(): Unit? {
        val now = System.currentTimeMillis()
        val cooldown = prefs.getLong("cooldownUntil", 0L)
        if (now < cooldown) return null
        val recent = prefs.getString("recent", "").orEmpty().split(',').mapNotNull { it.toLongOrNull() }
            .filter { now - it < 24 * 60 * 60_000L }
        if (recent.size >= PER_DAY || recent.count { now - it < 60 * 60_000L } >= PER_HOUR) return null
        val last = recent.maxOrNull() ?: 0L
        val wait = last + MIN_SPACING_MS + Random.nextLong(JITTER_MS) - now
        if (wait > 0) delay(wait)
        // The song changed while waiting: this one's no longer wanted.
        if (!wanted.isEmpty) return null
        val at = System.currentTimeMillis()
        prefs.edit().putString("recent", (recent + at).joinToString(",")).apply()
        return Unit
    }

    /** YouTube refused lately, and it's being left alone for now. */
    internal fun refusedLately(): Boolean = ready && System.currentTimeMillis() < prefs.getLong("cooldownUntil", 0L)

    /** YouTube refused (here, or as a song nearby was lined up): nothing is asked of it for a while. */
    internal fun refused() {
        if (!ready) return
        val refusals = prefs.getInt("refusals", 0)
        val cooldown = (FIRST_COOLDOWN_MS shl refusals.coerceAtMost(6)).coerceAtMost(MAX_COOLDOWN_MS)
        prefs.edit()
            .putInt("refusals", refusals + 1)
            .putLong("cooldownUntil", System.currentTimeMillis() + cooldown)
            .apply()
        Timber.tag("HeardAudio").w("YouTube refused; resting %d min", cooldown / 60_000)
    }

    /** [trackId] had nothing usable: it's not tried again for [retryDays]. */
    private fun miss(trackId: String, retryDays: Long = MISS_DAYS) {
        prefs.edit().putLong("miss_$trackId", System.currentTimeMillis() + TimeUnit.DAYS.toMillis(retryDays)).apply()
    }

    private fun missedRecently(trackId: String): Boolean {
        val until = prefs.getLong("miss_$trackId", 0L)
        if (until == 0L) return false
        if (System.currentTimeMillis() < until) return true
        prefs.edit().remove("miss_$trackId").apply()
        return false
    }

    /** Over Wi-Fi always; over mobile data only when allowed. */
    private fun networkAllowed(): Boolean {
        val cm = app.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        if (!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)) return false
        val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        return !metered || ui.getBoolean("hapticsFromAudioOnData", true)
    }

    /** Keeps the newest [MAX_FILES] heard songs. */
    private fun trim() {
        val files = dir.listFiles()?.takeIf { it.size > MAX_FILES } ?: return
        files.sortedBy { it.lastModified() }.take(files.size - MAX_FILES).forEach { it.delete() }
    }

    /** How many songs have been heard and kept, for the settings row. */
    fun heardCount(): Int = if (ready) dir.list()?.size ?: 0 else 0
}
