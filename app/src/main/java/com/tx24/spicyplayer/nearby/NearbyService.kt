package com.tx24.spicyplayer.nearby

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.R
import com.tx24.spicyplayer.nativecore.SpicyNative
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** What the nearby listening is doing, for the settings page, the lyrics screen and its notification. */
internal data class NearbyStatus(val on: Boolean = false, val title: String = "Off", val text: String = "", val following: Boolean = false)

/**
 * Lyrics for the music playing nearby: while it's on, it listens through the microphone, finds
 * out which song that is, finds the place in it, and publishes both ([NearbySong]) so the lyrics
 * run in time with the room.
 *
 * - **The song's name** comes from the songs lined up with before ([KnownSongs]), the Pixel's Now
 *   Playing ([NowPlayingFeed]), or the phone's own recognizer asked outright ([AskPhone]).
 * - **The place** none of those give, so the recording is matched to the song's official audio on
 *   the phone ([SongAudio], [SongPlace]). When that can't be had, a tap on the line being sung
 *   does it.
 *
 * Once in time it opens the microphone for a few seconds at a time, to keep the lyrics there and
 * to notice another song ([NearbyCheck]). It rests with the screen off and while the phone plays
 * something itself, and stops by itself after a while without music ([NearbyStop]). The songs heard
 * are listed on the phone ([HeardSongs]). Everything but the listening and measuring happens on the
 * main thread.
 */
class NearbyService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var prefs: SharedPreferences
    private lateinit var known: KnownSongs
    private lateinit var audio: SongAudio
    private lateinit var players: OtherPlayers
    private var loop: Job? = null

    /** The phone plays something itself: the lyrics follow that. */
    private val busy = MutableStateFlow(false)
    private val screenOn = MutableStateFlow(true)
    /** Paused from the lyrics screen: nothing is listened to until it's resumed. */
    private val paused = MutableStateFlow(false)

    /** The song followed now. */
    private class Following(val name: SongName, val sinceMs: Long) {
        var song: KnownSong? = null
        var durationMs = 0L
        /** The song's first moment on the elapsed clock, as heard; null until it's been placed. */
        var startsAt: Double? = null
        /** Its audio has been sought and the music listened to for its place, whatever came of it. */
        var tried = false
        /** It's on the list of songs heard. */
        var noted = false
        /** Placed by a tap, not heard to be there yet: [slackMs] is how far off a tap may be. */
        var byTap = false
        val slackMs: Double get() = if (byTap) TAP_SLACK_MS else NEAR_MS
        /** A small correction made by tapping a line, kept for the rest of the song. */
        var shiftMs = 0.0
        var goodAt = sinceMs
        var checks = 0
        var misses = 0
        var quiet = 0
        var details: Job? = null
        /** Puts faint matches together while it isn't where it was expected. */
        var finder = PlaceFinder()
    }
    private var following: Following? = null
    private var lastMusicAt = SystemClock.elapsedRealtime()
    /** The phone's recognizer isn't asked again before this, longer each time it has no answer. */
    private var askAgainAt = 0L
    private var askWait = ASK_FIRST_MS
    /** A song the listener said it isn't, or that turned out not to be playing. */
    private var notThis: SongName? = null
    /** What Now Playing said before this is about a song that's over. */
    private var namesFrom = 0L

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            screenOn.value = intent?.action != Intent.ACTION_SCREEN_OFF
        }
    }
    private val settings = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == PREF_NUDGE && NearbySong.playing) place()
    }

    private val controls = object : NearbySong.Controls {
        override fun onMoved(positionMs: Double) = moved(positionMs)
        override fun onPaused() { paused.value = true }
        override fun onResumed() { paused.value = false }
        override fun onNotThis() {
            // Matched to its own audio it was that song, and is only over.
            following?.takeIf { it.noted && (it.startsAt == null || it.byTap) }?.let { current ->
                scope.launch(Dispatchers.IO) { HeardSongsStore.change(this@NearbyService) { takeBack(current.name) } }
            }
            startOver(isnt = following?.name)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences("ui", MODE_PRIVATE)
        known = KnownSongs(this)
        audio = SongAudio(this)
        createChannel()
        screenOn.value = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        ContextCompat.registerReceiver(this, screen, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        prefs.registerOnSharedPreferenceChangeListener(settings)
        players = OtherPlayers(this) { playing -> busy.value = playing }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val running = loop != null
        when (intent?.action) {
            null -> if (running) return START_NOT_STICKY
            ACTION_EARLIER -> nudge(-NUDGE_STEP_MS)
            ACTION_LATER -> nudge(NUDGE_STEP_MS)
            ACTION_AGAIN -> if (running) { paused.value = false; startOver(isnt = null) }
            else -> stopSelf()
        }
        if (intent?.action != null) {
            if (!running) stopSelf()
            return START_NOT_STICKY
        }
        status.value = NearbyStatus(on = true, title = LISTENING, text = FINDING)
        val started = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
            }
        }.isSuccess
        // Android lets the microphone start only while the app is in front.
        if (!started) {
            stopSelf()
            return START_NOT_STICKY
        }
        NowPlayingFeed.start()
        players.start()
        loop = scope.launch { run() }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        scope.cancel()
        NowPlayingFeed.stop()
        players.stop()
        NearbySong.retire()
        runCatching { unregisterReceiver(screen) }
        prefs.unregisterOnSharedPreferenceChangeListener(settings)
        status.value = NearbyStatus()
        super.onDestroy()
    }

    // ---- what it does ----

    private enum class Mode { Listen, Busy, Dark, Paused }

    /** Listens whenever there's someone to show it to and nothing better to follow; each change starts it over from where it was. */
    private suspend fun run() {
        combine(busy, screenOn, paused) { busy, screen, paused ->
            when { busy -> Mode.Busy; paused -> Mode.Paused; !screen -> Mode.Dark; else -> Mode.Listen }
        }.distinctUntilChanged().collectLatest { mode ->
            when (mode) {
                Mode.Busy -> {
                    letGo()
                    say("Resting", "The phone is playing something itself, so the lyrics follow that.")
                    lastMusicAt = SystemClock.elapsedRealtime()
                }
                Mode.Paused -> {
                    NearbySong.hold()
                    say(following?.name.line() ?: "Paused", "Paused. The microphone is off until you press play.")
                }
                // The clock runs on by itself, so the lyrics are still there when the screen is back.
                Mode.Dark -> say(following?.name.line() ?: "Resting", "The microphone is off while the screen is off.", following = NearbySong.playing)
                Mode.Listen -> {
                    // A song that ended, or a video between two: not every gap is the room's turn.
                    if (following == null) delay(SETTLE_MS)
                    following?.let {
                        // Looked at again soon: with the screen off a while, it may be another song by now.
                        it.checks = 0
                        // Interrupted before its place was found: from the top. Otherwise the song ran on meanwhile.
                        when {
                            !it.tried -> adopt(it.name)
                            it.startsAt != null -> if (it.quiet < 2) place() else say(it.name.line()!!, STOPPED)
                            else -> say(it.name.line()!!, TAP)
                        }
                    }
                    while (true) if (following == null) search() else follow()
                }
            }
        }
    }

    /** Finds out what's playing. */
    private suspend fun search() {
        val idle = SystemClock.elapsedRealtime() - lastMusicAt
        if (idle > NearbyStop.from(prefs).ms) {
            stopSelf()
            delay(Long.MAX_VALUE)
        }
        val note = NowPlayingFeed.said.value
        val age = note?.let { SystemClock.elapsedRealtime() - it.atMs } ?: Long.MAX_VALUE
        if (note != null && age < FRESH_MS && note.atMs >= namesFrom && note.song.key != notThis?.key) {
            // Said a while ago, it may be about the song before.
            return adopt(note.song, doubtful = age > NAME_WAIT_MS)
        }
        say(LISTENING, FINDING)
        // A few seconds first: is there anything to hear, and is it a song that's been here before?
        var heard: Heard? = null
        var match: Pair<KnownSong, Double>? = null
        val opened = ear.listen(STRETCH_MS) { stretch ->
            val all = heard?.plus(stretch) ?: stretch
            heard = all
            if (stretch.level < QUIET) return@listen false
            if (all.toMs - all.fromMs < STRANGER_MS) return@listen true
            match = peaks(all)?.let { known.recognize(it) }
                ?.takeIf { it.first.name.key != notThis?.key }
                ?.let { (song, place) -> song to all.fromMs - place.offsetMs }
            false
        }
        val sound = heard
        if (!opened || sound == null || sound.kept) {
            say("The microphone isn't available", "Android or another app is keeping it. Trying again in a moment.")
            waitForName(BLOCKED_WAIT_MS)?.let { adopt(it) }
            return
        }
        match?.let { (song, startsAt) ->
            begin(song.name, song)
            following?.apply { tried = true; this.startsAt = startsAt }
            place()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (sound.level < QUIET) {
            say(LISTENING, "It's quiet right now.")
            // Hours of quiet needn't cost the battery as much as the first minutes.
            waitForName(if (idle > LONG_QUIET_MS) LONG_QUIET_WAIT_MS else QUIET_WAIT_MS)?.let { adopt(it) }
            return
        }
        lastMusicAt = now
        if (asks && now >= askAgainAt) {
            say(LISTENING, "Asking the phone's recognizer")
            askPhone()?.let { return adopt(it) }
            askAgainAt = SystemClock.elapsedRealtime() + askWait
            askWait = (askWait * 2).coerceAtMost(ASK_MOST_MS)
        }
        say(
            LISTENING,
            if (asks) "Not recognized yet. Turning the music up helps." else "Waiting for Now Playing to recognize it.",
        )
        waitForName(NAME_WAIT_MS)?.let { adopt(it) }
    }

    /** Asks the phone's recognizer for the song, unless Now Playing names it first. */
    private suspend fun askPhone(): SongName? = coroutineScope {
        // Not a child of this: the phone takes its time, and what's going on here may not wait for it.
        val asked = scope.async(Dispatchers.IO) { AskPhone.song(this@NearbyService) }
        val told = async { nextName() }
        val name = select { asked.onAwait { it }; told.onAwait { it } }
        told.cancel()
        name?.takeIf { it.key != notThis?.key }
    }

    /** The next song Now Playing names from now on. */
    private suspend fun nextName(): SongName {
        val from = SystemClock.elapsedRealtime()
        return NowPlayingFeed.said.first { it != null && it.atMs >= from && it.song.key != notThis?.key }!!.song
    }

    /** Waits up to [ms] for Now Playing to name a song. */
    private suspend fun waitForName(ms: Long): SongName? = withTimeoutOrNull(ms) { nextName() }

    /** Puts [name] up, with what's known of it. */
    private fun begin(name: SongName, song: KnownSong?) {
        val now = SystemClock.elapsedRealtime()
        lastMusicAt = now
        askWait = ASK_FIRST_MS
        askAgainAt = 0L
        notThis = null
        following?.details?.cancel()
        val new = Following(name, now)
        new.song = song
        new.durationMs = song?.durationMs ?: 0L
        following = new
        NearbySong.show(this, name, controls)
        NearbySong.learn(song?.album, song?.durationMs)
        new.details = scope.launch {
            val record = withContext(Dispatchers.IO) { audio.record(name) } ?: return@launch
            if (following !== new) return@launch
            // The recording's own length counts over the record's.
            NearbySong.learn(record.album, record.durationMs.takeIf { new.durationMs <= 0 })
            if (new.durationMs <= 0) new.durationMs = record.durationMs
            val cover = record.coverUrl?.let { url -> withContext(Dispatchers.IO) { audio.cover(url) } } ?: return@launch
            if (following === new) NearbySong.learn(cover = cover)
        }
    }

    /** Puts the song on the list of those heard, once however long it's followed. */
    private fun note(current: Following) {
        if (current.noted || !prefs.getBoolean(PREF_KEEP, true)) return
        current.noted = true
        scope.launch(Dispatchers.IO) { HeardSongsStore.change(this@NearbyService) { add(current.name, System.currentTimeMillis()) } }
    }

    /** [name] is playing: shows it, gets its audio, and finds the place in it. A [doubtful] one that isn't heard is dropped. */
    private suspend fun adopt(name: SongName, doubtful: Boolean = false) {
        begin(name, null)
        val current = following ?: return
        say(name.line()!!, "Lining the lyrics up with the music")
        lineUp(current, scope.async(Dispatchers.IO) { known.get(name) ?: audio.measure(name)?.also(known::put) })
        if (following !== current) return
        current.tried = true
        current.goodAt = SystemClock.elapsedRealtime()
        // A tap meanwhile has it running already.
        when {
            current.startsAt != null -> place()
            doubtful && current.song != null -> {
                letGo()
                notThis = name
            }
            else -> byHand(current)
        }
    }

    /**
     * Listens until the place in the song is settled or [LINE_UP_MS] pass from when its audio is
     * there. What's heard while that's still being fetched counts too.
     */
    private suspend fun lineUp(current: Following, measured: Deferred<KnownSong?>) {
        val finder = PlaceFinder()
        val waiting = ArrayList<Heard>()
        var last: Heard? = null
        var until = Long.MAX_VALUE
        val opened = ear.listen(STRETCH_MS) { stretch ->
            if (stretch.level >= QUIET) waiting += stretch
            if (!measured.isCompleted) {
                // The last few seconds are enough to go on.
                while (waiting.size > WAITING_MOST) waiting.removeAt(0)
                return@listen true
            }
            val song = measured.await() ?: return@listen false
            if (until == Long.MAX_VALUE) {
                until = SystemClock.elapsedRealtime() + LINE_UP_MS
                withContext(Dispatchers.Main.immediate) { got(current, song) }
            }
            for (piece in waiting) {
                // Alone, and joined with the piece it carries on from: longer says more, two apart say it twice.
                finder.add(piece.fromMs, piece.toMs, placeOf(piece, song))?.let { current.startsAt = it }
                last?.takeIf { abs(it.toMs - piece.fromMs) < 60 }?.let { joined ->
                    val both = joined + piece
                    placeOf(both, song)?.takeIf { it.sure }?.let { current.startsAt = both.fromMs - it.offsetMs }
                }
                last = piece
            }
            waiting.clear()
            current.startsAt == null && SystemClock.elapsedRealtime() < until
        }
        // The microphone wouldn't open: the audio may still come, for a later try.
        if (!opened) measured.await()?.let { got(current, it) }
    }

    private fun got(current: Following, song: KnownSong) {
        current.song = song
        current.durationMs = song.durationMs
        if (following === current) NearbySong.learn(durationMs = song.durationMs)
    }

    /** The place couldn't be found: the listener's tap on a line gives it. */
    private fun byHand(current: Following) {
        note(current)
        say(current.name.line()!!, TAP)
        messages.tryEmit("${current.name.title}: tap the line you hear and the lyrics carry on from there.")
    }

    /** Keeps the lyrics with the music: a few seconds of listening now and then, sooner when it didn't fit. */
    private suspend fun follow() {
        val current = following ?: return
        val placed = current.startsAt
        val length = current.durationMs
        val now = SystemClock.elapsedRealtime()
        val left = if (placed != null && length > 0) (placed + length - now).toLong() + OUTRO_MS else Long.MAX_VALUE
        // Its place or length not known: nothing says when it's over but the time it has been up.
        val most = if (length > 0) length else UNKNOWN_LENGTH_MS
        if (left <= 0 || (left == Long.MAX_VALUE && now - current.sinceMs > most)) return over()
        val wait = when {
            current.quiet >= 2 -> QUIET_CHECK_MS
            current.misses > 0 || current.quiet > 0 -> AGAIN_MS
            current.checks == 0 -> FIRST_CHECK_MS
            else -> NearbyCheck.from(prefs).ms
        }
        val since = maxOf(current.goodAt, current.sinceMs)
        val other = withTimeoutOrNull(minOf(wait, left)) {
            NowPlayingFeed.said.first { it != null && it.atMs > since && it.song.key != current.name.key && it.song.key != notThis?.key }
        }?.song
        if (following !== current) return
        if (minOf(wait, left) == left && other == null) return over()

        var heard: Heard? = null
        val opened = ear.listen(STRETCH_MS) { stretch ->
            val all = heard?.plus(stretch) ?: stretch
            heard = all
            // Doubtful already: twice as long to go on.
            (current.misses > 0 || current.startsAt == null) && all === stretch && stretch.level >= QUIET
        }
        if (following !== current) return
        current.checks++
        val sound = heard
        if (!opened || sound == null || sound.kept) return delay(AGAIN_MS)
        val song = current.song
        val place = song?.let { placeOf(sound, it) }
        val expected = current.startsAt?.let { sound.fromMs - it }
        // The music as it should be; or, when it was only a guess or a tap, wherever it surely is.
        val near = if (expected != null) place?.near(expected, current.slackMs) else null
        val found = near ?: current.finder.add(sound.fromMs, sound.toMs, place)?.let { sound.fromMs - it }
        if (found != null && (near != null || expected == null || other == null || place!!.score >= SongPlace.STRANGER_SCORE)) {
            val startsAt = sound.fromMs - found
            val drift = current.startsAt?.let { abs(it - startsAt) } ?: Double.MAX_VALUE
            current.goodAt = SystemClock.elapsedRealtime()
            lastMusicAt = current.goodAt
            current.misses = 0
            current.quiet = 0
            current.byTap = false
            current.finder = PlaceFinder()
            // Smaller than anyone sees, and within what one listen can be off: left as it is.
            if (drift > STEADY_MS || !NearbySong.playing) {
                current.startsAt = startsAt
                // Gone elsewhere in the song: a correction made by tapping was for where it was.
                if (drift > SHIFT_KEPT_MS) current.shiftMs = 0.0
                place()
            }
            return
        }
        // Now Playing names another song and this one isn't heard: it's that.
        if (other != null) return adopt(other)
        if (sound.level < QUIET) {
            // A pause, or a quiet passage: only once it lasts is the music taken to have stopped.
            if (++current.quiet == 2) {
                NearbySong.hold()
                say(current.name.line()!!, STOPPED)
            }
            if (SystemClock.elapsedRealtime() - current.goodAt > GONE_MS) over()
            return
        }
        lastMusicAt = SystemClock.elapsedRealtime()
        current.misses++
        when {
            // Nothing to compare with, or no place yet, or one by a tap that the sound can't confirm
            // (another version, say): it stands until another song is named or its time is up.
            song == null || current.startsAt == null || current.byTap -> current.misses = 0
            current.misses >= MISSES -> letGo()
        }
    }

    private fun over() {
        askAgainAt = 0L
        notThis = null
        letGo()
        namesFrom = SystemClock.elapsedRealtime() - OUTRO_MS
    }

    private fun letGo() {
        following?.let {
            it.details?.cancel()
            namesFrom = it.goodAt
        }
        following = null
        NearbySong.retire()
        // Reading files for another song may hold it: not waited for here.
        scope.launch(Dispatchers.IO) { known.rest() }
    }

    private fun startOver(isnt: SongName?) {
        letGo()
        notThis = isnt
        askAgainAt = 0L
        askWait = ASK_FIRST_MS
        lastMusicAt = SystemClock.elapsedRealtime()
        // The loop is in the middle of the old song: begin again.
        loop?.cancel()
        loop = scope.launch { run() }
    }

    /** The phone's recognizer may be asked outright. */
    private val asks: Boolean get() = prefs.getBoolean(PREF_ASK, true) && AskPhone.ready

    // ---- the place ----

    /** Runs the lyrics from where the song was heard to be, with every correction made by hand. */
    private fun place() {
        val current = following ?: return
        val startsAt = current.startsAt ?: return
        note(current)
        NearbySong.play(startsAt + current.shiftMs + prefs.getInt(PREF_NUDGE, 0))
        say(
            current.name.line()!!,
            if (current.byTap) "Running from the line you tapped. The microphone opens now and then to check it." else "In time with the music. The microphone opens now and then to keep it there.",
            following = true,
        )
    }

    /** The listener put the lyrics at [positionMs]. */
    private fun moved(positionMs: Double) {
        val current = following ?: return
        val now = SystemClock.elapsedRealtime()
        paused.value = false
        val heard = current.startsAt
        val by = NearbySong.positionMs - positionMs
        if (heard != null && NearbySong.playing && abs(by) <= SHIFT_KEPT_MS && !current.byTap) {
            current.shiftMs += by
        } else {
            // Another place altogether: taken as heard there, give or take a tap's haste.
            current.shiftMs = 0.0
            current.startsAt = now - positionMs - prefs.getInt(PREF_NUDGE, 0)
            current.byTap = true
            current.misses = 0
            current.quiet = 0
        }
        place()
    }

    private fun nudge(byMs: Int) {
        prefs.edit().putInt(PREF_NUDGE, (prefs.getInt(PREF_NUDGE, 0) + byMs).coerceIn(-NUDGE_MOST_MS, NUDGE_MOST_MS)).apply()
    }

    private suspend fun peaks(heard: Heard): IntArray? = withContext(Dispatchers.Default) { SpicyNative.nearbyPeaks(heard.samples, heard.rate) }

    private suspend fun placeOf(heard: Heard, song: KnownSong): SongPlace? = withContext(Dispatchers.Default) {
        SpicyNative.nearbyPeaks(heard.samples, heard.rate)?.let { SongPlace.of(SpicyNative.nearbyPlace(it, song.peaks)) }
    }

    // ---- what it says ----

    private fun SongName?.line(): String? = this?.let { "$title by $artist" }

    private fun say(title: String, text: String, following: Boolean = false) {
        val new = NearbyStatus(on = true, title = title, text = text, following = following)
        if (status.value == new) return
        status.value = new
        runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification()) }
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.nearby_title), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
    }

    private fun notification(): Notification {
        val now = status.value
        fun action(label: Int, action: String) = NotificationCompat.Action(
            0, getString(label),
            PendingIntent.getService(
                this, action.hashCode(), Intent(this, NearbyService::class.java).setAction(action),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_tile_nearby)
            .setContentTitle(now.title)
            .setContentText(now.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(now.text))
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, LyricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                ),
            )
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .apply {
                if (now.following) {
                    addAction(action(R.string.nearby_earlier, ACTION_EARLIER))
                    addAction(action(R.string.nearby_later, ACTION_LATER))
                } else {
                    addAction(action(R.string.nearby_again, ACTION_AGAIN))
                }
                addAction(action(R.string.nearby_stop, ACTION_STOP))
            }
            .build()
    }

    companion object {
        /** How much later the lyrics run than the music is heard, in ms, set by hand. */
        const val PREF_NUDGE = "nearbyNudge"
        /** Whether the phone's recognizer is asked outright ([AskPhone]). */
        const val PREF_ASK = "nearbyAsk"
        /** Whether the songs heard are listed ([HeardSongs]). */
        const val PREF_KEEP = "nearbyKeep"
        const val NUDGE_MOST_MS = 2_000
        private const val NUDGE_STEP_MS = 150
        private const val CHANNEL_ID = "nearby"
        private const val NOTIFICATION_ID = 7_361
        private const val ACTION_STOP = "com.tx24.spicyplayer.nearby.STOP"
        private const val ACTION_AGAIN = "com.tx24.spicyplayer.nearby.AGAIN"
        private const val ACTION_EARLIER = "com.tx24.spicyplayer.nearby.EARLIER"
        private const val ACTION_LATER = "com.tx24.spicyplayer.nearby.LATER"

        /** Under this the room is quiet: about 50 dB on a phone's microphone. */
        private const val QUIET = 0.0008f
        private const val STRETCH_MS = 4_000
        private const val LISTENING = "Listening for music nearby"
        private const val FINDING = "Finding out what's playing"
        private const val STOPPED = "The music stopped. Listening for it to come back."
        private const val TAP = "Couldn't find the place in the song. Tap the line you hear."
        /** Heard before a song is picked out of the ones known, with no name to go by. */
        private const val STRANGER_MS = 7_900
        /** What Now Playing said longer ago than this may be over. */
        private const val FRESH_MS = 90_000L
        private const val SETTLE_MS = 1_500L
        private const val QUIET_WAIT_MS = 12_000L
        private const val LONG_QUIET_MS = 30 * 60_000L
        private const val LONG_QUIET_WAIT_MS = 45_000L
        private const val BLOCKED_WAIT_MS = 10_000L
        private const val NAME_WAIT_MS = 15_000L
        private const val ASK_FIRST_MS = 30_000L
        private const val ASK_MOST_MS = 5 * 60_000L
        private const val LINE_UP_MS = 32_000L
        private const val WAITING_MOST = 4

        private const val FIRST_CHECK_MS = 6_000L
        private const val AGAIN_MS = 1_500L
        private const val QUIET_CHECK_MS = 6_000L
        private const val MISSES = 3
        /** How far the music may have moved between two listens and still be the same playing. */
        private const val NEAR_MS = 450.0
        private const val TAP_SLACK_MS = 2_500.0
        private const val STEADY_MS = 60.0
        /** A tap this close to where the lyrics are is a correction, not another place. */
        private const val SHIFT_KEPT_MS = 1_500.0
        /** Past the song's end by this much, it's over. */
        private const val OUTRO_MS = 1_500L
        private const val GONE_MS = 90_000L
        private const val UNKNOWN_LENGTH_MS = 10 * 60_000L

        internal val status = MutableStateFlow(NearbyStatus())
        /** Short notes for the lyrics screen. */
        internal val messages = MutableSharedFlow<String>(extraBufferCapacity = 2, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        /** What it listens with; tests put a recording here. */
        @SuppressLint("StaticFieldLeak")
        internal var ear: Ear = Microphone

        /** The matching is the native library's, and Android 8 is the oldest it's worth running on. */
        internal val available: Boolean by lazy { Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && SpicyNative.available }

        fun hasPermission(context: Context): Boolean =
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

        /** Starts listening; false when Android won't let it (the app isn't in front, or has no permission). */
        fun start(context: Context): Boolean {
            if (!available || !hasPermission(context)) return false
            return runCatching { ContextCompat.startForegroundService(context, Intent(context, NearbyService::class.java)) }.isSuccess
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NearbyService::class.java))
        }
    }
}
