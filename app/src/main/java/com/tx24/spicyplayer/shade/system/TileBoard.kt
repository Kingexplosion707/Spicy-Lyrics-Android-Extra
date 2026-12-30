package com.tx24.spicyplayer.shade.system

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.service.quicksettings.TileService
import android.telephony.TelephonyManager
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.aod.AlwaysOnService
import com.tx24.spicyplayer.edge.EdgeEverywhere
import com.tx24.spicyplayer.nearby.NearbyService
import com.tx24.spicyplayer.nearby.NearbyStartActivity
import com.tx24.spicyplayer.haptics.BackgroundHapticsService
import com.tx24.spicyplayer.overlay.LyricsOverlayService
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.platform.Newest
import com.tx24.spicyplayer.playback.LyricsNotificationService
import com.tx24.spicyplayer.playback.SleepTimerService
import com.tx24.spicyplayer.shade.tiles.DuoLayout
import com.tx24.spicyplayer.shade.tiles.PhoneTiles
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.tiles.TileSize
import com.tx24.spicyplayer.shade.ui.ForeignTile
import com.tx24.spicyplayer.shade.ui.ShadeModel
import com.tx24.spicyplayer.shade.ui.ShadeSheet
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.SettingsPage
import com.tx24.spicyplayer.ui.settings.SettingsRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asExecutor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.ConcurrentHashMap

/**
 * What every tile shows and does. States are read only while the panel is open, and again when the
 * phone says one changed. A switch Android keeps for itself goes through Shizuku ([ShadeShell]) or
 * the one permission it grants ([StatusBarClock.canWrite]). A tap never opens Android's page in its
 * place: without Shizuku the tile says what it needs, and one that doesn't switch says so. Holding
 * a tile is what opens its page.
 */
internal class TileBoard(
    private val service: ShadeService,
    private val settings: AppSettings,
    private val model: ShadeModel,
    private val scope: CoroutineScope,
    private val host: Host,
) {
    /** What the tiles need of the panel around them. */
    interface Host {
        fun close()
        /** Closes, then runs [then] with the panel off the screen. */
        fun closeThen(then: () -> Unit)
        fun keepAwake(minutes: Int?)
        val keepingAwake: Boolean
        val keepAwakeLeft: String?
        /** A line at the bottom of the panel, with a button to press where [press] is given. */
        fun say(line: String, button: String? = null, press: (() -> Unit)? = null)
    }

    private val audio = service.getSystemService(AudioManager::class.java)
    private val cameras = service.getSystemService(CameraManager::class.java)
    private val connectivity = service.getSystemService(ConnectivityManager::class.java)
    private val prefs = service.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    /** Where the phone is asked things, one at a time and in order: each is a call to another process, too slow for a frame. */
    private val reader = Dispatchers.IO.limitedParallelism(1)
    /** The same, for what has to happen even once the panel's own work has been called off. */
    private val asker = reader.asExecutor()

    /** The camera with the light, and how many strengths that has. */
    @Volatile private var torchCamera: String? = null
    @Volatile private var torchLevels = 1
    @Volatile private var torchOn = false
    private var watchingTorch = false
    private val strength = Newest(asker)
    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCamera && torchOn != enabled) { torchOn = enabled; refresh() }
        }
    }
    /** What only the shell can say, asked as the panel opens. */
    @Volatile private var wifiName: String? = null
    @Volatile private var cameraBlocked = false
    @Volatile private var micBlocked = false
    /** Other apps' tiles, as Android's own panel has them. */
    @Volatile private var foreignFaces: Map<String, TileFace> = emptyMap()
    /** Settings Android tells the shell but not an app, as last asked. */
    private val asked = ConcurrentHashMap<String, Int>()
    /** Those among the placed tiles'. */
    private val kept = ConcurrentHashMap.newKeySet<String>()
    /** A switch just pressed shows its new state at once, until the phone's own has had time to follow. */
    private val expected = HashMap<TileId, Pair<Boolean, Long>>()

    /** Reads the tiles ahead of the first pull. */
    fun warmUp() {
        asker.execute(::findTorch)
        refresh()
    }

    /** Which camera has the light, asked once: Android takes its time over that. */
    private fun findTorch() {
        if (torchCamera != null || cameras == null) return
        runCatching {
            val id = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true } ?: return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) torchLevels = cameras.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) ?: 1
            torchCamera = id
        }
    }

    fun opened() {
        following = true
        asker.execute {
            findTorch()
            if (!watchingTorch) runCatching { cameras?.registerTorchCallback(torch, main); watchingTorch = true }
            watch(true)
        }
        main.removeCallbacks(rest)
        refresh()
        // Another app's tile that's placed needs its name and icon before the edit page has ever been opened.
        if (places().any { it.foreign != null && it.id !in model.foreignTiles }) scope.launch { loadForeign() }
        scope.launch {
            if (!withContext(reader) { ShadeShell.ready }) return@launch
            ShadeShell.open(service)
            askShell()
        }
    }

    /** Every tile that shows somewhere in the layout that's chosen. */
    private fun places(): List<TilePlace> = if (model.duo) DuoLayout.shown(model.duoTiles) else model.tiles

    /** Asks the shell what only it can say, for the tiles that are placed. Its answers run to hundreds of lines, so they're read off the main thread too. */
    private suspend fun askShell() {
        val placed = places().mapNotNull { it.own }.toSet()
        val foreign = places().any { it.foreign != null }
        val told = withContext(reader) {
            if (!ShadeShell.ready) return@withContext false
            if (TileId.Internet in placed) wifiName = if (wifi) PhoneTiles.network(ShadeShell.run("cmd", "wifi", "status").output) else null
            if (TileId.CameraAccess in placed || TileId.MicAccess in placed) readSensors()
            kept.forEach { ask(it) }
            if (foreign) readForeign()
            true
        }
        if (told) refresh()
    }

    private suspend fun ask(key: String) { asked[key] = ShadeShell.run("settings", "get", "secure", key).output.trim().toIntOrNull() ?: 0 }

    private suspend fun readForeign() = withContext(reader) {
        foreignFaces = PhoneTiles.read(ShadeShell.run("dumpsys", "activity", "service", "com.android.systemui/.SystemUIService", "QSTileHost").output)
    }

    /** Asks the shell again for just what this one tile shows, where only the shell can say. */
    private suspend fun askAbout(id: TileId) {
        if (id == TileId.CameraAccess || id == TileId.MicAccess) readSensors() else SECURE[id]?.takeIf { it in kept }?.let { ask(it) }
    }

    /** Everything a tile shows that the phone announces: what was switched elsewhere shows here at once. */
    private var watching = false
    /** The panel is open. */
    private var following = false
    private val announced = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) = changed()
    }
    private val reread = Runnable { refresh(); askingAgain?.cancel(); askingAgain = scope.launch { askShell() } }
    private var askingAgain: Job? = null

    /** Something changed while the panel is open: the tiles are read again, once for a burst of changes. */
    fun changed() {
        if (!following) return
        main.removeCallbacks(reread)
        main.postDelayed(reread, 120)
    }

    private fun watch(on: Boolean) {
        if (on == watching) return
        watching = on
        if (!on) { runCatching { service.unregisterReceiver(announced) }; return }
        val filter = IntentFilter().apply { ANNOUNCEMENTS.forEach(::addAction) }
        // Only the system may send these; some come from its Bluetooth and NFC parts, which count as other apps.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) service.registerReceiver(announced, filter, Context.RECEIVER_EXPORTED)
        else @Suppress("UnspecifiedRegisterReceiverFlag") service.registerReceiver(announced, filter)
    }

    private val rest = Runnable { ShadeShell.rest() }

    fun closed() {
        following = false
        main.removeCallbacks(reread)
        askingAgain?.cancel()
        // Another pull soon after finds the helper still there.
        main.removeCallbacks(rest)
        main.postDelayed(rest, REST_MS)
        asker.execute {
            watch(false)
            if (watchingTorch) runCatching { cameras?.unregisterTorchCallback(torch) }
            watchingTorch = false
        }
        expected.clear()
    }

    private val wifi: Boolean get() = service.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true

    private fun global(key: String) = Settings.Global.getInt(service.contentResolver, key, 0)
    private fun secure(key: String): Int = try {
        Settings.Secure.getInt(service.contentResolver, key, 0)
    } catch (_: SecurityException) {
        kept += key
        asked[key] ?: 0
    }
    private fun system(key: String, default: Int = 0) = Settings.System.getInt(service.contentResolver, key, default)

    /** Reads the placed tiles again, off the main thread: settings and managers only, never the shell. */
    fun refresh() {
        reading?.cancel()
        val places = places()
        reading = scope.launch {
            val read = withContext(reader) { places.mapNotNull { place -> place.own?.let { id -> Triple(place, id, runCatching { read(id) }.getOrDefault(TileFace())) } } }
            show(read)
            if (places.any { it.app != null && it.id !in model.foreignTiles }) nameApps(places)
            for (place in places) {
                val face = when {
                    place.foreign != null -> foreignFaces[place.foreign] ?: TileFace()
                    place.app != null -> if (place.id in model.foreignTiles) TileFace(detail = "Open") else TileFace(label = "App", detail = "Not installed", missing = true)
                    else -> continue
                }
                if (model.faces[place.id] != face) model.faces[place.id] = face
            }
        }
    }

    /** Whether a switch is on by the phone's own word, not the one it's expected to have. */
    private suspend fun isOn(id: TileId): Boolean = withContext(reader) { runCatching { read(id).on }.getOrDefault(false) }

    private var reading: Job? = null

    private fun show(read: List<Triple<TilePlace, TileId, TileFace>>) {
        val now = SystemClock.uptimeMillis()
        expected.entries.removeAll { now > it.value.second }
        for ((place, id, face) in read) {
            val shown = expected[id]?.let { face.copy(on = it.first, detail = if (it.first == face.on) face.detail else null) } ?: face
            if (model.faces[place.id] != shown) model.faces[place.id] = shown
        }
    }

    // Whether mobile data is on takes the network state permission, which every app has; lint knows only of the phone one.
    @android.annotation.SuppressLint("MissingPermission")
    private fun read(id: TileId): TileFace = when (id) {
        TileId.Internet -> internet()
        TileId.MobileData -> {
            val phone = service.getSystemService(TelephonyManager::class.java)
            val on = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && runCatching { phone?.isDataEnabled == true }.getOrDefault(false)
            TileFace(on, detail = if (on) phone?.networkOperatorName?.takeIf { it.isNotBlank() } else null)
        }
        TileId.Bluetooth -> {
            val on = service.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true
            TileFace(on, detail = if (on) bluetoothName() else null)
        }
        TileId.Airplane -> TileFace(global(Settings.Global.AIRPLANE_MODE_ON) == 1)
        TileId.Hotspot -> {
            // The helper asks Android itself; without it there's what Android last announced.
            val state = ShadeShell.hotspotState() ?: service.registerReceiver(null, IntentFilter(HOTSPOT_CHANGED))?.getIntExtra("wifi_state", 0) ?: 0
            TileFace(state == Hotspot.STARTING || state == Hotspot.ON, detail = if (state == Hotspot.STARTING) "Turning on" else null)
        }
        TileId.Nfc -> NfcAdapter.getDefaultAdapter(service).let { TileFace(it?.isEnabled == true, missing = it == null) }
        TileId.DataSaver -> TileFace(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && connectivity?.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        TileId.Vpn -> connected(NetworkCapabilities.TRANSPORT_VPN).let { TileFace(it, detail = if (it) "Connected" else null) }
        TileId.Cast -> TileFace(detail = "Choose a screen")
        TileId.Location -> TileFace(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && service.getSystemService(LocationManager::class.java)?.isLocationEnabled == true)
        TileId.Sound -> when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> TileFace(false, detail = "Silent")
            AudioManager.RINGER_MODE_VIBRATE -> TileFace(false, detail = "Vibrate")
            else -> TileFace(true, detail = "Ring")
        }
        TileId.DoNotDisturb -> TileFace(notifications?.currentInterruptionFilter.let { it != null && it > NotificationManager.INTERRUPTION_FILTER_ALL })
        TileId.DarkTheme -> TileFace(service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        TileId.AutoBrightness -> TileFace(system(Settings.System.SCREEN_BRIGHTNESS_MODE) == 1)
        TileId.AutoRotate -> TileFace(system(Settings.System.ACCELEROMETER_ROTATION) == 1)
        TileId.KeepAwake -> TileFace(host.keepingAwake, detail = host.keepAwakeLeft)
        TileId.ScreenTimeout -> TileFace(detail = duration(system(Settings.System.SCREEN_OFF_TIMEOUT, 30_000)))
        TileId.LiveCaption, TileId.NightLight, TileId.ExtraDim, TileId.ColorInversion, TileId.ColorCorrection, TileId.OneHanded, TileId.AlwaysOnDisplay ->
            TileFace(secure(SECURE.getValue(id)) == 1)
        TileId.FontSize -> TileFace(detail = "${(service.resources.configuration.fontScale * 100).toInt()}%")
        TileId.LyricsOverlay -> TileFace(prefs.getBoolean(LyricsOverlayService.PREF_ENABLED, false))
        TileId.LyricsAod -> TileFace(prefs.getBoolean(AlwaysOnService.PREF_ENABLED, false))
        TileId.MotionLyrics -> TileFace(prefs.getBoolean("motionLyrics", false))
        TileId.MusicHaptics -> TileFace(prefs.getBoolean("musicHaptics", false))
        TileId.Romanize -> TileFace(prefs.getBoolean("romanize", false))
        TileId.EdgeLight -> TileFace(prefs.getBoolean(EdgeEverywhere.PREF, false))
        TileId.LyricsNotification -> TileFace(prefs.getBoolean(LyricsNotificationService.PREF_ENABLED, false))
        TileId.Nearby -> TileFace(NearbyService.status.value.on, missing = !NearbyService.available)
        TileId.SleepTimer -> SleepTimerService.state.value.let { TileFace(it != null, detail = it?.let { t -> if (t.bySongs) (if (t.songs == 1) "End of song" else "${t.songs} songs left") else "${t.minutesLeft(SystemClock.elapsedRealtime())} min left" }) }
        TileId.Flashlight -> TileFace(torchOn, missing = torchCamera == null)
        TileId.BatterySaver -> TileFace(service.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true)
        TileId.CameraAccess -> TileFace(!cameraBlocked, detail = if (cameraBlocked) "Blocked" else "Available")
        TileId.MicAccess -> TileFace(!micBlocked, detail = if (micBlocked) "Blocked" else "Available")
        TileId.OpenLyrics, TileId.SavedLines, TileId.Stats, TileId.Screenshot, TileId.ScreenRecord, TileId.Timer, TileId.Alarm, TileId.Calculator, TileId.Camera,
        TileId.QrScanner, TileId.Wallet, TileId.Home, TileId.Assistant, TileId.Lock, TileId.Power, TileId.PixelPanel,
        -> TileFace(detail = "Open")
    }

    private val notifications get() = service.getSystemService(NotificationManager::class.java)

    /** On is the Wi-Fi switch itself, so a tap always changes what it shows. */
    private fun internet(): TileFace {
        if (!wifi) return TileFace(false, detail = "Off")
        return TileFace(true, detail = if (connected(NetworkCapabilities.TRANSPORT_WIFI)) wifiName ?: "Connected" else "Not connected")
    }

    /** Whether the phone has a connection of this kind (`NetworkCapabilities.TRANSPORT_*`). */
    private fun connected(transport: Int): Boolean {
        @Suppress("DEPRECATION")
        return connectivity?.allNetworks.orEmpty().any { connectivity?.getNetworkCapabilities(it)?.hasTransport(transport) == true }
    }

    private fun bluetoothName(): String? = SoundOutput.overAir(audio)

    private suspend fun readSensors() = withContext(reader) {
        // Per user, then per sensor (1 the microphone, 2 the camera), with whether it's blocked.
        val blocked = PhoneTiles.blockedSensors(ShadeShell.run("dumpsys", "sensor_privacy").output)
        micBlocked = 1 in blocked
        cameraBlocked = 2 in blocked
    }

    // ---- What a tap does -------------------------------------------------------------------------

    /** A gesture on the status bar presses one of our tiles, by how the phone stands now; what it did is said where nothing else shows it. */
    fun press(id: TileId) {
        scope.launch {
            val before = withContext(reader) { runCatching { read(id) }.getOrDefault(TileFace()) }
            val place = TilePlace(id.name, TileSize.Small)
            model.faces[place.id] = before
            tap(place)
            if (!following) { main.removeCallbacks(rest); main.postDelayed(rest, REST_MS) }
            // Android takes its time over some of them.
            repeat(SAY_TRIES) {
                delay(SAY_EVERY_MS)
                val after = withContext(reader) { runCatching { read(id) }.getOrDefault(before) }
                if (after != before) return@launch host.say("${id.label}: ${(after.detail ?: if (after.on) "on" else "off").lowercase()}")
            }
        }
    }

    fun tap(place: TilePlace) {
        place.app?.let { pkg ->
            launcher(pkg)?.let { return open(it) }
            model.foreignTiles.remove(place.id)
            refresh()
            return host.say("That app isn't installed any more.")
        }
        val id = place.own ?: return tapForeign(place)
        val face = model.faces[place.id] ?: TileFace()
        val on = !face.on
        when (id) {
            TileId.Internet -> shell(id, on, "svc", "wifi", word(on))
            TileId.MobileData -> shell(id, on, "svc", "data", word(on))
            TileId.Bluetooth -> shell(id, on, "cmd", "bluetooth_manager", word(on))
            TileId.Airplane -> shell(id, on, "cmd", "connectivity", "airplane-mode", word(on))
            TileId.Hotspot -> hotspot(on)
            TileId.Nfc -> shell(id, on, "svc", "nfc", word(on))
            TileId.DataSaver -> shell(id, on, "cmd", "netpolicy", "set", "restrict-background", "$on")
            TileId.Location -> shell(id, on, "cmd", "location", "set-location-enabled", "$on")
            TileId.DarkTheme -> shell(id, on, "cmd", "uimode", "night", if (on) "yes" else "no")
            TileId.LiveCaption, TileId.NightLight, TileId.ExtraDim, TileId.ColorInversion, TileId.ColorCorrection, TileId.OneHanded, TileId.AlwaysOnDisplay ->
                secure(id, SECURE.getValue(id), on)
            TileId.CameraAccess, TileId.MicAccess -> sensor(id, block = face.on)
            TileId.BatterySaver ->
                if (on && charging) host.say("Android keeps Battery Saver off while the phone charges.")
                else shell(id, on, "cmd", "power", "set-mode", if (on) "1" else "0")

            TileId.AutoBrightness -> writeSystem(Settings.System.SCREEN_BRIGHTNESS_MODE, if (on) "1" else "0")
            TileId.AutoRotate -> writeSystem(Settings.System.ACCELEROMETER_ROTATION, if (on) "1" else "0")
            TileId.ScreenTimeout -> {
                val now = system(Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
                writeSystem(Settings.System.SCREEN_OFF_TIMEOUT, "${TIMEOUTS.firstOrNull { it > now } ?: TIMEOUTS.first()}")
            }
            TileId.Sound -> sound()
            TileId.DoNotDisturb -> doNotDisturb(on)
            TileId.Flashlight -> flashlight(on)
            TileId.KeepAwake -> if (host.keepingAwake) { host.keepAwake(null); refresh() } else model.sheet = ShadeSheet.KeepAwake
            TileId.SleepTimer -> if (SleepTimerService.state.value != null) { SleepTimerService.cancel(service); refresh() } else model.sheet = ShadeSheet.SleepTimer
            TileId.Timer -> model.sheet = ShadeSheet.Timer
            TileId.Power -> model.sheet = ShadeSheet.Power

            TileId.LyricsOverlay -> feature(id, LyricsOverlayService.PREF_ENABLED, on, overlays = true) { LyricsOverlayService.sync(service) }
            TileId.LyricsAod -> feature(id, AlwaysOnService.PREF_ENABLED, on, overlays = true) { AlwaysOnService.sync(service) }
            TileId.MotionLyrics -> feature(id, "motionLyrics", on) { true }
            TileId.MusicHaptics -> feature(id, "musicHaptics", on) { BackgroundHapticsService.sync(service) }
            TileId.Romanize -> feature(id, "romanize", on) { true }
            TileId.EdgeLight -> feature(id, EdgeEverywhere.PREF, on, overlays = true) { EdgeEverywhere.sync(service); true }
            // Android lets an app listen only from in front, so it opens the lyrics as it starts.
            TileId.Nearby -> if (on) open(NearbyStartActivity.intent(service, showLyrics = true)) else { NearbyService.stop(service); expect(id, false) }
            // Where it's switched on in the settings, Android's question about notifications can be asked.
            TileId.LyricsNotification ->
                if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && service.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) page(SettingsPage.Device)
                else feature(id, LyricsNotificationService.PREF_ENABLED, on) { LyricsNotificationService.sync(service); true }
            TileId.OpenLyrics -> open(Intent(service, LyricsActivity::class.java))
            TileId.SavedLines -> page(SettingsPage.SavedLines)
            TileId.Stats -> page(SettingsPage.Stats)

            TileId.Vpn -> open(Intent(Settings.ACTION_VPN_SETTINGS), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            TileId.Cast -> open(Intent(Settings.ACTION_CAST_SETTINGS), Intent("android.settings.WIFI_DISPLAY_SETTINGS"))
            TileId.FontSize -> {
                val now = (service.resources.configuration.fontScale * 100).toInt()
                writeSystem(Settings.System.FONT_SCALE, "${(FONT_SIZES.firstOrNull { it > now + 1 } ?: FONT_SIZES.first()) / 100f}")
            }
            TileId.Assistant -> open(Intent(Intent.ACTION_VOICE_COMMAND), Intent(Intent.ACTION_ASSIST))
            TileId.Alarm -> open(Intent(AlarmClock.ACTION_SHOW_ALARMS))
            TileId.Calculator -> open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR), launcher("com.google.android.calculator"))
            TileId.Camera -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
            TileId.QrScanner -> open(
                Intent().setComponent(ComponentName("com.google.android.gms", "com.google.android.gms.mlkit.barcode.ui.PlatformBarcodeScanningActivityProxy")),
                Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
            )
            TileId.Wallet -> open(launcher("com.google.android.apps.walletnfcrel"))
            TileId.Home -> open(launcher("com.google.android.apps.chromecast.app"), launcher("io.homeassistant.companion.android"))
            TileId.Screenshot -> host.closeThen { global(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT, Build.VERSION_CODES.P) }
            // Android keeps its recorder for its own tile.
            TileId.ScreenRecord, TileId.PixelPanel -> service.openPhoneShade()
            TileId.Lock -> host.closeThen { global(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN, Build.VERSION_CODES.P) }
        }
    }

    /** Held: the page or sheet behind the tile. */
    fun hold(place: TilePlace) {
        place.app?.let { return open(appPage(it)) }
        when (place.own) {
            null -> place.foreign?.let { c -> ComponentName.unflattenFromString(c) }?.let { tile ->
                open(Intent(TileService.ACTION_QS_TILE_PREFERENCES).setPackage(tile.packageName).putExtra(Intent.EXTRA_COMPONENT_NAME, tile), appPage(tile.packageName))
            }
            TileId.Internet, TileId.MobileData -> panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIRELESS_SETTINGS)
            TileId.Bluetooth -> open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            TileId.Airplane -> open(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
            TileId.Hotspot -> open(Intent("android.settings.TETHER_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            TileId.Nfc -> open(Intent(Settings.ACTION_NFC_SETTINGS))
            TileId.DataSaver -> open(Intent("android.settings.DATA_SAVER_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS))
            TileId.Location -> open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            TileId.Sound, TileId.LiveCaption -> open(Intent(Settings.ACTION_SOUND_SETTINGS))
            TileId.DoNotDisturb -> open(Intent("android.settings.ZEN_MODE_SETTINGS"), Intent(Settings.ACTION_SOUND_SETTINGS))
            TileId.DarkTheme -> open(Intent("android.settings.DARK_THEME_SETTINGS"), Intent(Settings.ACTION_DISPLAY_SETTINGS))
            TileId.NightLight -> open(Intent("android.settings.NIGHT_DISPLAY_SETTINGS"), Intent(Settings.ACTION_DISPLAY_SETTINGS))
            TileId.AutoRotate, TileId.AutoBrightness, TileId.AlwaysOnDisplay, TileId.ScreenTimeout, TileId.FontSize -> open(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            TileId.ExtraDim, TileId.ColorInversion, TileId.ColorCorrection, TileId.OneHanded -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            TileId.CameraAccess, TileId.MicAccess -> open(Intent("android.settings.PRIVACY_CONTROLS"), Intent(Settings.ACTION_PRIVACY_SETTINGS))
            TileId.BatterySaver -> open(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            TileId.KeepAwake -> model.sheet = ShadeSheet.KeepAwake
            TileId.SleepTimer -> model.sheet = ShadeSheet.SleepTimer
            TileId.Flashlight -> if (torchLevels > 1) askStrength() else flashlight(!torchOn)
            TileId.LyricsOverlay -> page(SettingsPage.FloatingLyrics)
            TileId.LyricsAod -> page(SettingsPage.AlwaysOn)
            TileId.MotionLyrics -> page(SettingsPage.MotionLyrics)
            TileId.MusicHaptics, TileId.LyricsNotification -> page(SettingsPage.Device)
            TileId.Romanize -> page(SettingsPage.Translation)
            TileId.EdgeLight -> page(SettingsPage.ScreenEdge)
            TileId.Nearby -> page(SettingsPage.Nearby)
            else -> tap(place)
        }
    }

    private fun word(on: Boolean) = if (on) "enable" else "disable"

    /** Runs [then] with Shizuku, or says what's missing and offers the way to it. */
    private fun withShizuku(name: String, then: () -> Unit) {
        if (ShadeShell.ready) return then()
        val manager = ShadeShell.managerName(service)
        when {
            !ShadeShell.running -> host.say("$name needs Shizuku, and it isn't running.", "Open $manager".takeIf { ShadeShell.manager(service) != null }) { open(ShadeShell.openManager(service)) }
            ShadeShell.refused -> host.say("$name needs Shizuku. Allow Spicy Lyrics in $manager's list of apps.", "Open $manager") { open(ShadeShell.openManager(service)) }
            // Its question is a window of its own, which the panel would cover.
            else -> host.say("$name needs Shizuku, which hasn't allowed Spicy Lyrics yet.", "Allow") {
                host.closeThen {
                    scope.launch {
                        if (!StatusBarClock.requestShizukuPermission()) return@launch
                        ShadeShell.open(service)
                        then()
                    }
                }
            }
        }
    }

    /** Through Shizuku; the tile then follows what the phone says, and a switch that didn't move is said. */
    private fun shell(id: TileId, on: Boolean, vararg command: String) = withShizuku(id.label) {
        expect(id, on)
        scope.launch {
            val result = ShadeShell.run(*command)
            if (result.ok) settle(id, on) else failed(id, on, result.output)
        }
    }

    /** A secure setting: with the granted permission, else through Shizuku. */
    private fun secure(id: TileId, key: String, on: Boolean) {
        val value = if (on) 1 else 0
        if (StatusBarClock.canWrite(service) && runCatching { Settings.Secure.putInt(service.contentResolver, key, value) }.getOrDefault(false)) {
            asked[key] = value
            expect(id, on)
            scope.launch { settle(id, on) }
        } else shell(id, on, "settings", "put", "secure", key, "$value")
    }

    private fun sensor(id: TileId, block: Boolean) = withShizuku(id.label) {
        val name = if (id == TileId.CameraAccess) "camera" else "microphone"
        val user = android.os.Process.myUid() / 100_000
        expect(id, !block)
        scope.launch {
            val result = ShadeShell.run("cmd", "sensor_privacy", word(block), "$user", name)
            readSensors()
            if (result.ok) settle(id, !block) else failed(id, !block, result.output)
        }
    }

    private fun hotspot(on: Boolean) = withShizuku(TileId.Hotspot.label) {
        expect(TileId.Hotspot, on, forMs = 20_000)
        scope.launch {
            val result = ShadeShell.hotspot(service, on)
            if (result.ok) settle(TileId.Hotspot, on, tries = 25) else failed(TileId.Hotspot, on, result.output)
        }
    }

    private val charging: Boolean get() = service.getSystemService(BatteryManager::class.java)?.isCharging == true

    private fun expect(id: TileId, on: Boolean, forMs: Long = 8_000) {
        expected[id] = on to SystemClock.uptimeMillis() + forMs
        refresh()
    }

    /** Waits for the phone itself to say it's switched, and shows that from then on. */
    private suspend fun settle(id: TileId, on: Boolean, tries: Int = 12) {
        repeat(tries) {
            // Tapped again meanwhile: that tap looks after it.
            if (expected[id]?.first != on) return
            if (isOn(id) == on) {
                expected.remove(id)
                refresh()
                // What goes with it (the network it has joined, say), with whatever else the phone announces now.
                return changed()
            }
            delay(300)
            askAbout(id)
        }
        failed(id, on, "")
    }

    private fun failed(id: TileId, on: Boolean, why: String) {
        if (expected[id]?.first == on) expected.remove(id)
        refresh()
        Timber.tag("Shade").w("%s didn't switch %s: %s", id.name, if (on) "on" else "off", why)
        val reason = why.lines().lastOrNull { it.isNotBlank() }?.trim()?.take(90)
        host.say("${id.label} didn't switch ${if (on) "on" else "off"}" + if (reason != null) ": $reason" else ". Hold the tile for Android's page.")
    }

    /** Needs "Modify system settings" or Shizuku; with neither, it's asked for. */
    private fun writeSystem(key: String, value: String) {
        if (canWriteSystem() && runCatching { Settings.System.putString(service.contentResolver, key, value) }.getOrDefault(false)) refresh()
        else if (ShadeShell.ready) scope.launch { ShadeShell.run("settings", "put", "system", key, value); refresh() }
        else host.say("This one needs leave to change system settings.", "Allow") { askWriteSystem() }
    }

    fun canWriteSystem(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(service)

    fun askWriteSystem() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) open(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${service.packageName}")))
    }

    private fun sound() {
        val a = audio ?: return
        val next = when (a.ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> AudioManager.RINGER_MODE_VIBRATE
            AudioManager.RINGER_MODE_VIBRATE -> AudioManager.RINGER_MODE_SILENT
            else -> AudioManager.RINGER_MODE_NORMAL
        }
        // Android wants Do Not Disturb access for silent. The shell can give it, once.
        if (runCatching { a.ringerMode = next }.isFailure) return withShizuku(TileId.Sound.label) {
            scope.launch {
                ShadeShell.run("cmd", "notification", "allow_dnd", service.packageName)
                if (runCatching { a.ringerMode = next }.isFailure) host.say("Android didn't let the sound switch.")
                refresh()
            }
        }
        refresh()
    }

    private fun doNotDisturb(on: Boolean) {
        // The shell's is the phone's one switch; an app's own only adds a mode beside it on Android 15.
        if (ShadeShell.ready || notifications?.isNotificationPolicyAccessGranted != true) return shell(TileId.DoNotDisturb, on, "cmd", "notification", "set_dnd", if (on) "priority" else "off")
        runCatching { notifications?.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL) }
        expect(TileId.DoNotDisturb, on)
        scope.launch { settle(TileId.DoNotDisturb, on) }
    }

    private fun flashlight(on: Boolean) {
        val id = torchCamera ?: return
        asker.execute { runCatching { cameras?.setTorchMode(id, on) }.onFailure { main.post { host.say("Another app is using the camera") } } }
    }

    /** Switches the light over with the panel closed, where nothing has said yet whether it's on. */
    fun toggleFlashlight() = asker.execute {
        findTorch()
        val id = torchCamera ?: return@execute
        // Android tells a new listener how the light stands straight away.
        val asks = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(cameraId: String, enabled: Boolean) { if (cameraId == id) { cameras?.unregisterTorchCallback(this); flashlight(!enabled) } }
            override fun onTorchModeUnavailable(cameraId: String) { if (cameraId == id) cameras?.unregisterTorchCallback(this) }
        }
        runCatching { cameras?.registerTorchCallback(asks, main) }
    }

    /** Opens how bright the light is, switched on and as bright as it is. */
    private fun askStrength() = asker.execute {
        val id = torchCamera ?: return@execute
        if (!torchOn) runCatching { cameras?.setTorchMode(id, true) }
        val level = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching { cameras?.getTorchStrengthLevel(id) }.getOrNull() else null
        main.post { model.flashlight = (level ?: torchLevels) / torchLevels.toFloat(); model.sheet = ShadeSheet.Flashlight }
    }

    fun flashlightStrength(level: Float) {
        val id = torchCamera ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        strength.send { runCatching { cameras?.turnOnTorchWithStrengthLevel(id, (level * torchLevels).toInt().coerceIn(1, torchLevels)) } }
    }

    /** One of the app's own features, by its setting. */
    private fun feature(id: TileId, pref: String, on: Boolean, overlays: Boolean = false, sync: () -> Boolean) {
        if (on && overlays && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(service)) {
            return open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${service.packageName}")))
        }
        prefs.edit().putBoolean(pref, on).apply()
        if (!runCatching(sync).getOrDefault(false) && on) open(Intent(service, LyricsActivity::class.java))
        refresh()
        expected.remove(id)
    }

    private fun global(action: Int, since: Int) {
        if (Build.VERSION.SDK_INT >= since) service.performGlobalAction(action)
    }

    // ---- Other apps' tiles -----------------------------------------------------------------------

    /** Finds the tiles other apps offer; for the edit page, and for those already placed. */
    suspend fun loadForeign() = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return@withContext
        val pm = service.packageManager
        @Suppress("DEPRECATION")
        val found = pm.queryIntentServices(Intent(TileService.ACTION_QS_TILE), 0).mapNotNull { info ->
            val s = info.serviceInfo
            if (s.packageName == service.packageName) return@mapNotNull null
            val name = ComponentName(s.packageName, s.name)
            ForeignTile(
                TilePlace.FOREIGN + name.flattenToShortString(), s.loadLabel(pm).toString(),
                runCatching { s.loadIcon(pm)?.toBitmap(72, 72)?.asImageBitmap() }.getOrNull(),
            )
        }
        withContext(Dispatchers.Main) {
            // One whose app has gone, too; the apps placed as tiles stay.
            model.foreignTiles.keys.filter { it.startsWith(TilePlace.FOREIGN) }.forEach(model.foreignTiles::remove)
            found.forEach { model.foreignTiles[it.id] = it }
        }
    }

    /** Every app with an icon among the phone's apps, by name. */
    suspend fun loadApps() {
        model.apps = withContext(Dispatchers.IO) {
            val pm = service.packageManager
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).distinctBy { it.activityInfo.packageName }
                .map { ForeignTile(TilePlace.LAUNCH + it.activityInfo.packageName, it.loadLabel(pm).toString()) }.sortedBy { it.label.lowercase() }
        }
    }

    suspend fun appIcon(pkg: String) = withContext(Dispatchers.IO) { ShadeNoteFeed.appIcon(service, pkg) }

    /** Reads the names and icons of the apps placed as tiles; one that can't be opened any more gets none. */
    private suspend fun nameApps(places: List<TilePlace>) {
        val pm = service.packageManager
        for (place in places) {
            val pkg = place.app ?: continue
            if (place.id in model.foreignTiles) continue
            withContext(Dispatchers.IO) {
                if (launcher(pkg) == null) null else runCatching { ForeignTile(place.id, pm.getApplicationInfo(pkg, 0).loadLabel(pm).toString(), ShadeNoteFeed.appIcon(service, pkg)) }.getOrNull()
            }?.let { model.foreignTiles[place.id] = it }
        }
    }

    /** Presses another app's tile. Android only runs tiles in its own panel, so it's added there the first time. */
    private fun tapForeign(place: TilePlace) {
        val tile = place.foreign?.let(ComponentName::unflattenFromString) ?: return
        withShizuku(model.foreignTiles[place.id]?.label ?: "This tile") {
            scope.launch {
                val full = tile.flattenToString()
                val placed = ShadeShell.run("settings", "get", "secure", "sysui_qs_tiles").output
                if (full !in placed && tile.flattenToShortString() !in placed) {
                    ShadeShell.run("cmd", "statusbar", "add-tile", full)
                    delay(600)
                }
                val result = ShadeShell.run("cmd", "statusbar", "click-tile", full)
                if (!result.ok) host.say("Android didn't press it: ${result.output.lines().lastOrNull().orEmpty().take(90)}")
                // Its app takes a moment to say how it stands.
                repeat(3) { delay(500); readForeign(); refresh() }
            }
        }
    }

    // ---- Opening things --------------------------------------------------------------------------

    private fun launcher(pkg: String): Intent? = service.packageManager.getLaunchIntentForPackage(pkg)
    private fun appPage(pkg: String) = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))

    /** Opens the first of [choices] the phone has, and closes the panel. */
    fun open(vararg choices: Intent?) {
        for (intent in choices) {
            if (intent == null) continue
            if (runCatching { service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return host.close()
        }
        host.say("This phone has no page for that")
    }

    /** A page of the app's own settings. */
    fun page(page: SettingsPage) {
        SettingsRequest.page.value = page
        open(Intent(service, LyricsActivity::class.java))
    }

    private fun panel(action: String, otherwise: String) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) open(Intent(action), Intent(otherwise)) else open(Intent(otherwise))

    fun startTimer(minutes: Int) {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = runCatching { service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        host.say(if (ok) "Timer set for $minutes min" else "No clock app took the timer")
    }

    private fun duration(ms: Int): String = if (ms >= Int.MAX_VALUE / 2) "Never" else if (ms < 60_000) "${ms / 1000} s" else "${ms / 60_000} min"

    private companion object {
        /** The switches Android keeps among its secure settings. */
        val SECURE = mapOf(
            TileId.LiveCaption to "odi_captions_enabled", TileId.NightLight to "night_display_activated", TileId.ExtraDim to "reduce_bright_colors_activated",
            TileId.ColorInversion to "accessibility_display_inversion_enabled", TileId.ColorCorrection to "accessibility_display_daltonizer_enabled",
            TileId.OneHanded to "one_handed_mode_enabled", TileId.AlwaysOnDisplay to "doze_always_on",
        )
        const val HOTSPOT_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
        /** How long the helper stays after the panel closes. */
        const val REST_MS = 45_000L
        val FONT_SIZES = listOf(85, 100, 115, 130)
        val ANNOUNCEMENTS = listOf(
            HOTSPOT_CHANGED, WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.NETWORK_STATE_CHANGED_ACTION,
            BluetoothAdapter.ACTION_STATE_CHANGED, "android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED",
            Intent.ACTION_AIRPLANE_MODE_CHANGED, NfcAdapter.ACTION_ADAPTER_STATE_CHANGED, PowerManager.ACTION_POWER_SAVE_MODE_CHANGED,
            LocationManager.MODE_CHANGED_ACTION, AudioManager.RINGER_MODE_CHANGED_ACTION, NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED,
            ConnectivityManager.ACTION_RESTRICT_BACKGROUND_CHANGED,
        )
        val TIMEOUTS = listOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000, 1_800_000)
        const val SAY_EVERY_MS = 250L
        const val SAY_TRIES = 8
    }
}
