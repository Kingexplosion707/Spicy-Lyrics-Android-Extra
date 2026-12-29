package com.tx24.spicyplayer.stats

import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.tx24.spicyplayer.nearby.NearbySong
import com.tx24.spicyplayer.playback.BackgroundSession
import java.util.TimeZone
import java.util.concurrent.Callable
import java.util.concurrent.Executors

/**
 * Listening stats: while they're on (Settings → Listening stats), follows what plays, whichever
 * player it is and whether or not the app is open, and adds each song's time and plays to a
 * [ListeningLog] kept in the app's storage ([ListeningStore]), which never leaves the phone. With
 * scrobbling on ([Scrobbler]) each song heard far enough also goes to the user's ListenBrainz
 * account; either one keeps it following. Main thread only, apart from [log], [restore] and [clear].
 */
internal object ListeningTracker {
    const val PREF = "listeningStats"

    private var session: BackgroundSession? = null
    private var current: BackgroundSession.Track? = null
    /** From when the song has been playing and isn't counted yet (elapsed time), or 0 while it's paused. */
    private var playingSince = 0L
    /** Listened but not yet in the log. */
    private var pendingMs = 0L
    /** Listened of the song (the one under [heardKey]) since it came up, for counting its plays. */
    private var heardMs = 0L
    private var heardKey: String? = null
    /** How many plays of it are counted, and how many listens have gone to [Scrobbler]. */
    private var plays = 0
    private var listens = 0
    @Volatile private var store: ListeningStore? = null
    private val disk = Executors.newSingleThreadExecutor()
    /** Only for [lookAgain]. */
    private val timer = Handler(Looper.getMainLooper())

    /** Starts or stops following to match the setting; [reconnect] starts over (access was just granted). */
    fun sync(context: Context, reconnect: Boolean = false) {
        val app = context.applicationContext
        val on = statsOn(app) || Scrobbler.enabled(app)
        if (!on || reconnect) stop(app)
        if (!on || session != null) return
        val follower = BackgroundSession(app)
        // Music heard in the room isn't the user's own listening.
        follower.onTrack = { track -> onTrack(app, follower, track?.takeUnless { it.title == NearbySong.name?.title && it.artist == NearbySong.name?.artist }) }
        follower.onPlayingChanged = { playing -> onPlaying(app, playing) }
        session = follower
        follower.start()
    }

    private fun statsOn(app: Context) = app.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF, false)

    private fun stop(app: Context) {
        val follower = session ?: return
        checkpoint()
        flush(app)
        follower.stop()
        session = null
        current = null
        playingFrom(app, 0L)
    }

    /** The song plays from [since] on (elapsed time), or not (0). */
    private fun playingFrom(app: Context, since: Long) {
        playingSince = since
        timer.removeCallbacksAndMessages(null)
        if (since != 0L) timer.postDelayed({ lookAgain(app) }, LOOK_MS)
    }

    /**
     * Counts a long song as it goes on, rather than all of it at its end. One that should have
     * ended by now without its player saying so isn't: that player has stopped, or is no more.
     * A stream has no end to go by, so it counts while there's sound.
     */
    private fun lookAgain(app: Context) {
        val follower = session ?: return
        val track = current ?: return
        val goesOn = if (track.durationMs > 0L) {
            follower.playerPositionMs() < track.durationMs
        } else {
            app.getSystemService(AudioManager::class.java)?.isMusicActive == true
        }
        if (goesOn) {
            checkpoint()
            flush(app)
        }
        timer.postDelayed({ lookAgain(app) }, LOOK_MS)
    }

    private fun onTrack(app: Context, follower: BackgroundSession, track: BackgroundSession.Track?) {
        if (track?.key == current?.key) {
            if (track != null) current = track
            return
        }
        checkpoint()
        flush(app)
        current = track
        // A player can drop its song for a moment and give the same one again: that's still the one play.
        if (track != null && track.key != heardKey) {
            heardKey = track.key
            heardMs = 0L
            plays = 0
            listens = 0
        }
        playingFrom(app, if (track != null && follower.isPlaying) SystemClock.elapsedRealtime() else 0L)
    }

    private fun onPlaying(app: Context, playing: Boolean) {
        checkpoint()
        if (!playing) {
            playingFrom(app, 0L)
            flush(app)
        } else if (playingSince == 0L && current != null) {
            playingFrom(app, SystemClock.elapsedRealtime())
        }
    }

    /** Moves the time played since the last look into [pendingMs]. */
    private fun checkpoint() {
        if (playingSince == 0L) return
        val now = SystemClock.elapsedRealtime()
        val played = (now - playingSince).coerceIn(0L, MAX_STRETCH_MS)
        playingSince = now
        pendingMs += played
        heardMs += played
    }

    /** Writes what's pending down, and scrobbles the song once enough of it has been heard. */
    private fun flush(app: Context) {
        val track = current ?: run { pendingMs = 0L; return }
        if (pendingMs < MIN_LOGGED_MS) return
        val ms = pendingMs
        pendingMs = 0L
        // More than one when the song has been on repeat.
        val newPlays = (ListeningLog.playsAfter(heardMs, track.durationMs) - plays).coerceAtLeast(0)
        plays += newPlays
        while (listens < ListenBrainz.listensAfter(heardMs, track.durationMs)) {
            // It began (this time round) as long ago as what's been heard of it since.
            val startedAtSec = (System.currentTimeMillis() - (heardMs - listens * track.durationMs)) / 1_000L
            Scrobbler.submit(app, ListenBrainz.Listen(track.title, track.artist, track.album, startedAtSec, track.durationMs))
            listens++
        }
        if (!statsOn(app)) return
        val now = localNow()
        val day = Math.floorDiv(now, DAY_MS)
        val hour = (Math.floorMod(now, DAY_MS) / HOUR_MS).toInt()
        disk.execute { runCatching { store(app).add(day, hour, track.key, track.title, track.artist, ms, newPlays) } }
    }

    /** Counts the song playing up to now, for a look at the stats ([log]). Main thread. */
    fun countUpToNow(context: Context) {
        checkpoint()
        flush(context.applicationContext)
    }

    /** Everything heard so far, with what was just counted. Reads files: not on the main thread. */
    fun log(context: Context): ListeningLog = onDisk { store(context).load() }

    /** Takes in a copy of a history ([ListeningLog.toJson]); false when [text] isn't one. Not on the main thread. */
    fun restore(context: Context, text: String): Boolean = onDisk { store(context).merge(text) }

    /** Forgets everything. Not on the main thread. */
    fun clear(context: Context) = onDisk { store(context).clear() }

    /** Runs [work] after what's still being written, and waits for it. */
    private fun <T> onDisk(work: () -> T): T = disk.submit(Callable { work() }).get()

    private fun store(context: Context): ListeningStore =
        store ?: synchronized(this) { store ?: ListeningStore(context.applicationContext.filesDir).also { store = it } }

    /** Today's day number, in the phone's time zone. */
    fun today(): Long = Math.floorDiv(localNow(), DAY_MS)

    private fun localNow(): Long = System.currentTimeMillis().let { it + TimeZone.getDefault().getOffset(it) }

    private const val DAY_MS = 86_400_000L
    private const val HOUR_MS = 3_600_000L
    private const val MIN_LOGGED_MS = 1_000L
    /** How often a song still playing is counted up to now. */
    private const val LOOK_MS = 5 * 60_000L
    /** The most one stretch of playing adds: a player that died without saying so doesn't count for hours. */
    private const val MAX_STRETCH_MS = 20 * 60_000L
}
