package com.tx24.spicyplayer.shade.system

import android.accessibilityservice.AccessibilityService
import android.app.NotificationManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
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
import com.tx24.spicyplayer.haptics.BackgroundHapticsService
import com.tx24.spicyplayer.overlay.LyricsOverlayService
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.playback.SleepTimerService
import com.tx24.spicyplayer.shade.tiles.TileFace
import com.tx24.spicyplayer.shade.tiles.TileId
import com.tx24.spicyplayer.shade.tiles.TilePlace
import com.tx24.spicyplayer.shade.ui.ForeignTile
import com.tx24.spicyplayer.shade.ui.ShadeModel
import com.tx24.spicyplayer.shade.ui.ShadeSheet
import com.tx24.spicyplayer.ui.settings.AppSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * What every tile shows and does. States are read only while the panel is open. A switch Android
 * keeps for itself goes through Shizuku ([ShadeShell]) or the one permission it grants
 * ([StatusBarClock.canWrite]); without either, the tile opens Android's own page for it.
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
    }

    private val audio = service.getSystemService(AudioManager::class.java)
    private val cameras = service.getSystemService(CameraManager::class.java)
    private val connectivity = service.getSystemService(ConnectivityManager::class.java)
    private val prefs = service.getSharedPreferences("ui", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())

    private var torchCamera: String? = null
    private var torchOn = false
    private var watchingTorch = false
    private val torch = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            if (cameraId == torchCamera && torchOn != enabled) { torchOn = enabled; refresh() }
        }
    }
    /** What only the shell can say, asked as the panel opens. */
    private var wifiName: String? = null
    private var cameraBlocked = false
    private var micBlocked = false
    /** A switch just pressed shows its new state at once, until the phone's own has had time to follow. */
    private val expected = HashMap<TileId, Pair<Boolean, Long>>()

    fun opened() {
        if (!watchingTorch && cameras != null) runCatching {
            if (torchCamera == null) torchCamera = cameras.cameraIdList.firstOrNull { cameras.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
            cameras.registerTorchCallback(torch, main)
            watchingTorch = true
        }
        refresh()
        scope.launch {
            if (!ShadeShell.ready) return@launch
            val placed = model.tiles.mapNotNull { it.own }.toSet()
            if (TileId.Internet in placed && wifi) {
                // `cmd wifi status` says: Wifi is connected to "Name"
                wifiName = Regex("connected to \"(.+?)\"").find(ShadeShell.run("cmd", "wifi", "status").output)?.groupValues?.get(1)
            }
            if (TileId.CameraAccess in placed || TileId.MicAccess in placed) readSensors()
            refresh()
        }
    }

    fun closed() {
        if (watchingTorch) runCatching { cameras?.unregisterTorchCallback(torch) }
        watchingTorch = false
        expected.clear()
    }

    private val wifi: Boolean get() = service.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true

    private fun global(key: String) = Settings.Global.getInt(service.contentResolver, key, 0)
    private fun secure(key: String) = Settings.Secure.getInt(service.contentResolver, key, 0)
    private fun system(key: String, default: Int = 0) = Settings.System.getInt(service.contentResolver, key, default)

    /** Reads the placed tiles again, off the main thread: settings and managers only, never the shell. */
    fun refresh() {
        reading?.cancel()
        val places = model.tiles
        reading = scope.launch {
            val read = withContext(reader) { places.mapNotNull { place -> place.own?.let { id -> Triple(place, id, runCatching { read(id) }.getOrDefault(TileFace())) } } }
            show(read)
        }
    }

    private var reading: Job? = null
    private val reader = Dispatchers.IO.limitedParallelism(1)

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
            val state = service.registerReceiver(null, IntentFilter("android.net.wifi.WIFI_AP_STATE_CHANGED"))?.getIntExtra("wifi_state", 0) ?: 0
            TileFace(state == 12 || state == 13, detail = if (state == 12) "Turning on" else null)
        }
        TileId.Nfc -> NfcAdapter.getDefaultAdapter(service).let { TileFace(it?.isEnabled == true, missing = it == null) }
        TileId.DataSaver -> TileFace(Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && connectivity?.restrictBackgroundStatus != ConnectivityManager.RESTRICT_BACKGROUND_STATUS_DISABLED)
        TileId.Cast -> TileFace(detail = "Choose a screen")
        TileId.Location -> TileFace(Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && service.getSystemService(LocationManager::class.java)?.isLocationEnabled == true)
        TileId.Sound -> when (audio?.ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> TileFace(false, detail = "Silent")
            AudioManager.RINGER_MODE_VIBRATE -> TileFace(false, detail = "Vibrate")
            else -> TileFace(true, detail = "Ring")
        }
        TileId.DoNotDisturb -> TileFace(notifications?.currentInterruptionFilter.let { it != null && it > NotificationManager.INTERRUPTION_FILTER_ALL })
        TileId.LiveCaption -> TileFace(secure(LIVE_CAPTION) == 1)
        TileId.DarkTheme -> TileFace(service.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        TileId.NightLight -> TileFace(secure(NIGHT_LIGHT) == 1)
        TileId.ExtraDim -> TileFace(secure(EXTRA_DIM) == 1)
        TileId.AutoRotate -> TileFace(system(Settings.System.ACCELEROMETER_ROTATION) == 1)
        TileId.KeepAwake -> TileFace(host.keepingAwake, detail = host.keepAwakeLeft)
        TileId.ScreenTimeout -> TileFace(detail = duration(system(Settings.System.SCREEN_OFF_TIMEOUT, 30_000)))
        TileId.ColorInversion -> TileFace(secure(INVERSION) == 1)
        TileId.ColorCorrection -> TileFace(secure(CORRECTION) == 1)
        TileId.OneHanded -> TileFace(secure(ONE_HANDED) == 1)
        TileId.FontSize -> TileFace(detail = "${(service.resources.configuration.fontScale * 100).toInt()}%")
        TileId.LyricsOverlay -> TileFace(prefs.getBoolean(LyricsOverlayService.PREF_ENABLED, false))
        TileId.LyricsAod -> TileFace(prefs.getBoolean(AlwaysOnService.PREF_ENABLED, false))
        TileId.MotionLyrics -> TileFace(prefs.getBoolean("motionLyrics", false))
        TileId.MusicHaptics -> TileFace(prefs.getBoolean("musicHaptics", false))
        TileId.Romanize -> TileFace(prefs.getBoolean("romanize", false))
        TileId.EdgeLight -> TileFace(prefs.getBoolean(EdgeEverywhere.PREF, false))
        TileId.SleepTimer -> SleepTimerService.state.value.let { TileFace(it != null, detail = it?.let { t -> if (t.bySongs) (if (t.songs == 1) "End of song" else "${t.songs} songs left") else "${t.minutesLeft(SystemClock.elapsedRealtime())} min left" }) }
        TileId.Flashlight -> TileFace(torchOn, missing = torchCamera == null)
        TileId.BatterySaver -> TileFace(service.getSystemService(PowerManager::class.java)?.isPowerSaveMode == true)
        TileId.CameraAccess -> TileFace(!cameraBlocked, detail = if (cameraBlocked) "Blocked" else "Available")
        TileId.MicAccess -> TileFace(!micBlocked, detail = if (micBlocked) "Blocked" else "Available")
        TileId.OpenLyrics, TileId.Screenshot, TileId.ScreenRecord, TileId.Timer, TileId.Alarm, TileId.Calculator, TileId.Camera,
        TileId.QrScanner, TileId.Wallet, TileId.Home, TileId.Lock, TileId.Power, TileId.PixelPanel,
        -> TileFace(detail = "Open")
    }

    private val notifications get() = service.getSystemService(NotificationManager::class.java)

    private fun internet(): TileFace {
        val link = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        val on = wifi
        return when {
            link?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> TileFace(true, detail = wifiName ?: "Wi-Fi")
            link?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true ->
                TileFace(true, detail = service.getSystemService(TelephonyManager::class.java)?.networkOperatorName?.takeIf { it.isNotBlank() } ?: "Mobile data")
            link != null -> TileFace(true, detail = "Connected")
            on -> TileFace(false, detail = "Not connected")
            else -> TileFace(false, detail = "Off")
        }
    }

    private fun bluetoothName(): String? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) return null
        val kinds = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, 26 /* BLE headset */, 27 /* BLE speaker */)
        return audio?.getDevices(AudioManager.GET_DEVICES_OUTPUTS)?.firstOrNull { it.type in kinds }?.productName?.toString()?.takeIf { it.isNotBlank() }
    }

    private suspend fun readSensors() {
        // Per user, then per sensor (1 the microphone, 2 the camera), with whether it's blocked.
        val dump = ShadeShell.run("dumpsys", "sensor_privacy").output
        fun blocked(sensor: Int): Boolean {
            val at = dump.indexOf("sensor=$sensor").takeIf { it >= 0 } ?: Regex("""sensor[^\d]{1,12}$sensor\b""").find(dump)?.range?.first ?: return false
            val part = dump.substring(at, (at + 260).coerceAtMost(dump.length))
            return Regex("""(state_type|is_enabled|state)\s*[=:]\s*(1|true|ENABLED)""", RegexOption.IGNORE_CASE).containsMatchIn(part)
        }
        micBlocked = blocked(1)
        cameraBlocked = blocked(2)
    }

    // ---- What a tap does -------------------------------------------------------------------------

    fun tap(place: TilePlace) {
        val id = place.own ?: return tapForeign(place)
        val face = model.faces[place.id] ?: TileFace()
        val on = !face.on
        when (id) {
            TileId.Internet -> shell(id, !wifi, "svc", "wifi", word(!wifi)) { panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_WIRELESS_SETTINGS) }
            TileId.MobileData -> shell(id, on, "svc", "data", word(on)) { panel(Settings.Panel.ACTION_INTERNET_CONNECTIVITY, Settings.ACTION_DATA_ROAMING_SETTINGS) }
            TileId.Bluetooth -> shell(id, on, "cmd", "bluetooth_manager", word(on)) {
                // Android asks once in its own window.
                if (on) open(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) else open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            }
            TileId.Airplane -> shell(id, on, "cmd", "connectivity", "airplane-mode", word(on)) { open(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)) }
            TileId.Hotspot -> hotspot(on)
            TileId.Nfc -> shell(id, on, "svc", "nfc", word(on)) { open(Intent(Settings.ACTION_NFC_SETTINGS)) }
            TileId.DataSaver -> shell(id, on, "cmd", "netpolicy", "set", "restrict-background", "$on") { open(Intent("android.settings.DATA_SAVER_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
            TileId.Location -> shell(id, on, "cmd", "location", "set-location-enabled", "$on") { open(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }
            TileId.DarkTheme -> shell(id, on, "cmd", "uimode", "night", if (on) "yes" else "no") { open(Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            TileId.LiveCaption -> secure(id, LIVE_CAPTION, on) { open(Intent(Settings.ACTION_SOUND_SETTINGS)) }
            TileId.NightLight -> secure(id, NIGHT_LIGHT, on) { open(Intent("android.settings.NIGHT_DISPLAY_SETTINGS"), Intent(Settings.ACTION_DISPLAY_SETTINGS)) }
            TileId.ExtraDim -> secure(id, EXTRA_DIM, on) { open(Intent("android.settings.REDUCE_BRIGHT_COLORS_SETTINGS"), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            TileId.ColorInversion -> secure(id, INVERSION, on) { open(Intent("android.settings.COLOR_INVERSION_SETTINGS"), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            TileId.ColorCorrection -> secure(id, CORRECTION, on) { open(Intent("com.android.settings.ACCESSIBILITY_COLOR_SPACE_SETTINGS"), Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            TileId.OneHanded -> secure(id, ONE_HANDED, on) { open(Intent("android.settings.action.ONE_HANDED_SETTINGS"), Intent(Settings.ACTION_SETTINGS)) }
            TileId.CameraAccess, TileId.MicAccess -> sensor(id, block = face.on)
            TileId.BatterySaver -> shell(id, on, "cmd", "power", "set-mode", if (on) "1" else "0") { open(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS)) }

            TileId.AutoRotate -> writeSystem(Settings.System.ACCELEROMETER_ROTATION, if (on) 1 else 0)
            TileId.ScreenTimeout -> {
                val now = system(Settings.System.SCREEN_OFF_TIMEOUT, 30_000)
                writeSystem(Settings.System.SCREEN_OFF_TIMEOUT, TIMEOUTS.firstOrNull { it > now } ?: TIMEOUTS.first())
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
            TileId.OpenLyrics -> open(Intent(service, LyricsActivity::class.java))

            TileId.Cast -> open(Intent(Settings.ACTION_CAST_SETTINGS), Intent("android.settings.WIFI_DISPLAY_SETTINGS"))
            TileId.FontSize -> open(Intent("android.settings.TEXT_READING_SETTINGS"), Intent(Settings.ACTION_DISPLAY_SETTINGS))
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
            TileId.AutoRotate, TileId.ScreenTimeout, TileId.FontSize -> open(Intent(Settings.ACTION_DISPLAY_SETTINGS))
            TileId.ExtraDim, TileId.ColorInversion, TileId.ColorCorrection, TileId.OneHanded -> open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            TileId.CameraAccess, TileId.MicAccess -> open(Intent("android.settings.PRIVACY_CONTROLS"), Intent(Settings.ACTION_PRIVACY_SETTINGS))
            TileId.BatterySaver -> open(Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS))
            TileId.KeepAwake -> model.sheet = ShadeSheet.KeepAwake
            TileId.SleepTimer -> model.sheet = ShadeSheet.SleepTimer
            TileId.Flashlight -> if (flashlightLevels() > 1) { if (!torchOn) flashlight(true); model.sheet = ShadeSheet.Flashlight } else flashlight(!torchOn)
            TileId.LyricsOverlay, TileId.LyricsAod, TileId.MotionLyrics, TileId.MusicHaptics, TileId.Romanize, TileId.EdgeLight -> open(Intent(service, LyricsActivity::class.java))
            else -> tap(place)
        }
    }

    private fun word(on: Boolean) = if (on) "enable" else "disable"

    /** Through Shizuku, or [otherwise] Android's own page. */
    private fun shell(id: TileId, on: Boolean, vararg command: String, otherwise: () -> Unit) {
        if (!ShadeShell.ready) return otherwise()
        expect(id, on)
        scope.launch {
            val result = ShadeShell.run(*command)
            if (!result.ok) { expected.remove(id); refresh(); otherwise() } else settle()
        }
    }

    /** A secure setting: with the granted permission, else through Shizuku, else its page. */
    private fun secure(id: TileId, key: String, on: Boolean, otherwise: () -> Unit) {
        val value = if (on) 1 else 0
        if (StatusBarClock.canWrite(service) && runCatching { Settings.Secure.putInt(service.contentResolver, key, value) }.getOrDefault(false)) {
            expect(id, on)
            scope.launch { settle() }
        } else shell(id, on, "settings", "put", "secure", key, "$value", otherwise = otherwise)
    }

    private fun sensor(id: TileId, block: Boolean) {
        val name = if (id == TileId.CameraAccess) "camera" else "microphone"
        val user = android.os.Process.myUid() / 100_000
        if (!ShadeShell.ready) return open(Intent("android.settings.PRIVACY_CONTROLS"), Intent(Settings.ACTION_PRIVACY_SETTINGS))
        expect(id, !block)
        scope.launch {
            ShadeShell.run("cmd", "sensor_privacy", word(block), "$user", name)
            readSensors()
            settle()
        }
    }

    private fun hotspot(on: Boolean) {
        val page = { open(Intent("android.settings.TETHER_SETTINGS"), Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
        if (!ShadeShell.ready || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return page()
        expect(TileId.Hotspot, on, forMs = 6_000)
        scope.launch {
            if (!ShadeShell.hotspot(service, on)) { expected.remove(TileId.Hotspot); page() }
            settle()
        }
    }

    private fun expect(id: TileId, on: Boolean, forMs: Long = 2_500) {
        expected[id] = on to SystemClock.uptimeMillis() + forMs
        refresh()
    }

    private suspend fun settle() {
        repeat(3) { delay(500); refresh() }
    }

    /** Needs "Modify system settings", asked for once; Shizuku does without. */
    private fun writeSystem(key: String, value: Int) {
        if (canWriteSystem()) {
            runCatching { Settings.System.putInt(service.contentResolver, key, value) }
            refresh()
        } else if (ShadeShell.ready) scope.launch { ShadeShell.run("settings", "put", "system", key, "$value"); refresh() }
        else askWriteSystem()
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
        runCatching { a.ringerMode = next }.onFailure { open(Intent(Settings.ACTION_SOUND_SETTINGS)) }
        refresh()
    }

    private fun doNotDisturb(on: Boolean) {
        val own = {
            runCatching { notifications?.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_PRIORITY else NotificationManager.INTERRUPTION_FILTER_ALL) }
                .onFailure { open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)) }
            expect(TileId.DoNotDisturb, on)
        }
        // The shell's is the phone's one switch; an app's own only adds a mode beside it on Android 15.
        shell(TileId.DoNotDisturb, on, "cmd", "notification", "set_dnd", if (on) "priority" else "off") { own() }
    }

    private fun flashlight(on: Boolean) {
        val id = torchCamera ?: return
        runCatching { cameras?.setTorchMode(id, on) }.onFailure { model.message = "Another app is using the camera" }
    }

    private fun flashlightLevels(): Int {
        val id = torchCamera ?: return 1
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return 1
        return runCatching { cameras?.getCameraCharacteristics(id)?.get(CameraCharacteristics.FLASH_INFO_STRENGTH_MAXIMUM_LEVEL) }.getOrNull() ?: 1
    }

    fun flashlightStrength(level: Float) {
        val id = torchCamera ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val most = flashlightLevels()
        runCatching { cameras?.turnOnTorchWithStrengthLevel(id, (level * most).toInt().coerceIn(1, most)) }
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
            model.foreignTiles.clear()
            found.forEach { model.foreignTiles[it.id] = it }
        }
    }

    /** Presses another app's tile. Android only runs tiles in its own panel, so it's added there the first time. */
    private fun tapForeign(place: TilePlace) {
        val tile = place.foreign?.let(ComponentName::unflattenFromString) ?: return
        if (!ShadeShell.ready) {
            model.message = "Other apps' tiles need Shizuku running. Hold the tile to open its app."
            return
        }
        scope.launch {
            val full = tile.flattenToString()
            val placed = Settings.Secure.getString(service.contentResolver, "sysui_qs_tiles").orEmpty()
            if (full !in placed && tile.flattenToShortString() !in placed) {
                ShadeShell.run("cmd", "statusbar", "add-tile", full)
                delay(600)
            }
            ShadeShell.run("cmd", "statusbar", "click-tile", full)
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
        model.message = "This phone has no page for that"
    }

    private fun panel(action: String, otherwise: String) =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) open(Intent(action), Intent(otherwise)) else open(Intent(otherwise))

    fun startTimer(minutes: Int) {
        val intent = Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, minutes * 60).putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        val ok = runCatching { service.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess
        model.message = if (ok) "Timer set for $minutes min" else "No clock app took the timer"
    }

    private fun duration(ms: Int): String = if (ms >= Int.MAX_VALUE / 2) "Never" else if (ms < 60_000) "${ms / 1000} s" else "${ms / 60_000} min"

    private companion object {
        const val LIVE_CAPTION = "odi_captions_enabled"
        const val NIGHT_LIGHT = "night_display_activated"
        const val EXTRA_DIM = "reduce_bright_colors_activated"
        const val INVERSION = "accessibility_display_inversion_enabled"
        const val CORRECTION = "accessibility_display_daltonizer_enabled"
        const val ONE_HANDED = "one_handed_mode_enabled"
        val TIMEOUTS = listOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000)
    }
}
