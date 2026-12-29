package com.tx24.spicyplayer.edge

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.compose.LifecycleStartEffect
import com.tx24.spicyplayer.ui.settings.AppSettings
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * The laptop's sound, for the screen edge visualizer: how loud each part of it is and its beats,
 * sent over the home network by Orbit Hub on a paired laptop ([LaptopTalk] says how).
 *
 * It listens only while something that could show the light holds it ([hold]) and the setting asks
 * for the laptop: with the screen off there's no socket and no thread. Without a paired laptop it
 * does nothing at all.
 */
internal object LaptopSound {
    /** How it's doing, for the settings page. */
    sealed interface Status {
        /** Not asked for, or nothing could show the light now. */
        data object Off : Status
        data object NotPaired : Status
        /** Not on Wi-Fi, nor a hotspot for others. */
        data object NoNetwork : Status
        data object Searching : Status
        data class Connected(val laptop: String, val state: LaptopWire.State) : Status
    }

    private const val TAG = "LaptopSound"
    private const val STORE = "laptop_link"
    private const val KEY_ME = "me"
    private const val KEY_LAPTOPS = "laptops"
    private const val FAST_MS = 100
    private const val SLOW_MS = 400
    private const val NETWORK_CHECK_MS = 2_000L

    private val lock = Any()
    private lateinit var app: Context
    /** Everything below is touched only under [lock]. */
    private var talk: LaptopTalk? = null
    private val holders = HashSet<Any>()
    private var source = EdgeSource.Phone
    private var runner: Runner? = null
    /** Kept while the visualizer's settings are heard, so they aren't collected. */
    private var listener: SharedPreferences.OnSharedPreferenceChangeListener? = null

    private val soundingFlow = MutableStateFlow(false)
    private val statusFlow = MutableStateFlow<Status>(Status.Off)
    private val pairingFlow = MutableStateFlow<LaptopTalk.Pairing>(LaptopTalk.Pairing.Off)
    private val laptopsFlow = MutableStateFlow<List<PairedLaptop>>(emptyList())

    /** The laptop is playing what's followed, short gaps included. */
    val sounding: StateFlow<Boolean> get() = soundingFlow
    val status: StateFlow<Status> get() = statusFlow
    val pairing: StateFlow<LaptopTalk.Pairing> get() = pairingFlow
    val laptops: StateFlow<List<PairedLaptop>> get() = laptopsFlow

    private fun now() = SystemClock.elapsedRealtime()

    private fun talk(context: Context): LaptopTalk = talk ?: run {
        app = context.applicationContext
        val store = app.getSharedPreferences(STORE, Context.MODE_PRIVATE)
        val me = store.getString(KEY_ME, null)?.let(::unpack)?.takeIf { it.size == LaptopWire.ID }
            ?: LaptopWire.random(LaptopWire.ID).also { store.edit().putString(KEY_ME, pack(it)).apply() }
        val laptops = store.getString(KEY_LAPTOPS, null).orEmpty().lines().mapNotNull { line ->
            val (id, key, name) = line.split(' ', limit = 3).takeIf { it.size == 3 } ?: return@mapNotNull null
            PairedLaptop(unpack(id) ?: return@mapNotNull null, unpack(key) ?: return@mapNotNull null, name)
        }
        val ui = app.getSharedPreferences("ui", Context.MODE_PRIVATE)
        val changed = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == null || key == EdgeSource.PREF || key == EdgeSource.PREF_DELAY) synchronized(lock) { read(prefs) }
        }
        ui.registerOnSharedPreferenceChangeListener(changed)
        listener = changed
        LaptopTalk(me, phoneName(app), laptops).also {
            talk = it
            laptopsFlow.value = laptops
            read(ui)
        }
    }

    private fun read(prefs: SharedPreferences) {
        val settings = AppSettings(prefs)
        source = settings.edgeSource
        talk?.delayMs = settings.edgeLaptopDelay.toLong()
        sync()
    }

    /** Keeps it listening for [holder] (while the light may show), or lets go. */
    fun hold(context: Context, holder: Any, on: Boolean) = synchronized(lock) {
        if (!on && talk == null) return@synchronized
        talk(context)
        if (if (on) holders.add(holder) else holders.remove(holder)) sync()
    }

    /** The laptop's levels now, or null when it isn't playing or isn't followed. */
    fun latest(): LaptopLevels? = synchronized(lock) { if (runner == null) null else talk?.latest(now()) }

    private fun wanted(): LaptopWire.Source? = when {
        holders.isEmpty() || talk?.laptops.isNullOrEmpty() -> null
        source == EdgeSource.Spotifast -> LaptopWire.Source.Spotifast
        source == EdgeSource.Laptop -> LaptopWire.Source.Everything
        else -> null
    }

    /** Starts or stops the listening to match what's asked. */
    private fun sync() {
        val talk = talk ?: return
        val wanted = wanted()
        if (wanted == null && !talk.pairingBusy) {
            runner?.finish()
            runner = null
            publish(null)
        } else {
            (runner ?: Runner().also { runner = it; it.start() }).follow(wanted)
        }
    }

    private fun publish(runner: Runner?) {
        val talk = talk ?: return
        val now = now()
        val on = runner != null && wanted() != null
        soundingFlow.value = on && talk.sounding(now)
        pairingFlow.value = talk.pairing(now)
        statusFlow.value = when {
            source == EdgeSource.Phone || holders.isEmpty() -> Status.Off
            talk.laptops.isEmpty() -> Status.NotPaired
            !on -> Status.Off
            else -> talk.connected(now)?.let { Status.Connected(it.name, talk.state(now) ?: LaptopWire.State.Quiet) }
                ?: if (runner?.alone == true) Status.NoNetwork else Status.Searching
        }
    }

    // ---- Pairing ----

    fun startPairing(context: Context) = synchronized(lock) {
        talk(context).startPairing(now())
        sync()
        publish(runner)
    }

    fun stopPairing() = synchronized(lock) {
        talk?.stopPairing()
        sync()
        publish(runner)
    }

    fun pick(offer: LaptopTalk.Offer) = synchronized(lock) {
        talk?.pick(offer, now())?.let { runner?.sendLater(it) }
        publish(runner)
    }

    fun digitsMatch(yes: Boolean) = synchronized(lock) {
        talk?.digitsMatch(yes, now())?.let { runner?.sendLater(it) }
        save()
        publish(runner)
    }

    fun forget(laptop: PairedLaptop) = synchronized(lock) {
        talk?.forget(laptop.id)
        save()
        publish(runner)
    }

    /** Keeps the paired laptops when they've changed, and follows a new one straight away. */
    private fun save() {
        val now = talk?.laptops ?: return
        if (now === laptopsFlow.value) return
        laptopsFlow.value = now
        app.getSharedPreferences(STORE, Context.MODE_PRIVATE).edit()
            .putString(KEY_LAPTOPS, now.joinToString("\n") { "${pack(it.id)} ${pack(it.key)} ${it.name}" }).apply()
        sync()
    }

    private fun pack(bytes: ByteArray) = Base64.encodeToString(bytes, Base64.NO_WRAP)
    private fun unpack(text: String) = runCatching { Base64.decode(text, Base64.NO_WRAP) }.getOrNull()

    private fun phoneName(context: Context): String =
        Settings.Global.getString(context.contentResolver, "device_name")?.takeIf(String::isNotBlank) ?: Build.MODEL

    /** The socket and its thread, for as long as something is followed or pairing. */
    private class Runner : Thread("laptop-sound") {
        private val closing = AtomicBoolean(false)
        private val connectivity = app.getSystemService(ConnectivityManager::class.java)
        private val wifi = app.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        /** Broadcasts (the laptop's hello) are dropped by the Wi-Fi without this. */
        private val everyone = wifi?.createMulticastLock("spicy:laptop-hello")?.apply { setReferenceCounted(false) }
        /** Keeps the Wi-Fi from dozing between frames, which would bunch them up. */
        private val quick = wifi?.createWifiLock(
            @Suppress("DEPRECATION")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) WifiManager.WIFI_MODE_FULL_LOW_LATENCY else WifiManager.WIFI_MODE_FULL_HIGH_PERF,
            "spicy:laptop-sound",
        )?.apply { setReferenceCounted(false) }
        private var socket: DatagramSocket? = null
        private var network: Network? = null
        private var checkedAt = 0L
        private val outbox = ArrayList<LaptopTalk.Out>()
        /** Not on any network a laptop could be on. */
        @Volatile var alone = false
            private set

        /** Under [lock]. */
        fun follow(source: LaptopWire.Source?) {
            talk?.follow(source, now())?.let(outbox::addAll)
        }

        /** Under [lock]. */
        fun sendLater(out: List<LaptopTalk.Out>) {
            outbox += out
        }

        /** Under [lock]: says goodbye from its own thread, then ends. */
        fun finish() {
            follow(null)
            closing.set(true)
        }

        override fun run() {
            val bytes = ByteArray(LaptopWire.LONGEST)
            val packet = DatagramPacket(bytes, bytes.size)
            try {
                while (true) {
                    val last = closing.get()
                    send(synchronized(lock) { ArrayList(outbox).also { outbox.clear() } })
                    if (last) return
                    val on = open()
                    if (on == null) {
                        Thread.sleep(SLOW_MS.toLong())
                    } else {
                        receive(on, packet)
                    }
                    val out = synchronized(lock) {
                        // Another may have taken over since; this one only has its goodbye to say.
                        val talk = talk
                        if (closing.get() || talk == null) return@synchronized emptyList<LaptopTalk.Out>()
                        val out = talk.tick(now())
                        save()
                        locks(talk)
                        publish(this)
                        if (wanted() == null && !talk.pairingBusy) sync()
                        out
                    }
                    send(out)
                }
            } catch (_: InterruptedException) {
            } finally {
                runCatching { everyone?.release() }
                runCatching { quick?.release() }
                socket?.close()
            }
        }

        private fun receive(on: DatagramSocket, packet: DatagramPacket) {
            try {
                on.soTimeout = if (soundingFlow.value || pairingFlow.value !is LaptopTalk.Pairing.Off) FAST_MS else SLOW_MS
                packet.length = packet.data.size
                on.receive(packet)
            } catch (_: SocketTimeoutException) {
                return
            } catch (e: Exception) {
                // The network it was on has gone.
                Log.i(TAG, "Opening again: ${e.message}")
                close()
                return
            }
            val from = packet.socketAddress as? InetSocketAddress ?: return
            if (!atHome(from.address)) return
            send(
                synchronized(lock) {
                    if (closing.get()) return
                    talk?.heard(from, packet.data, packet.length, now()).orEmpty()
                },
            )
        }

        private fun send(all: List<LaptopTalk.Out>) {
            for (out in all) {
                val on = open(wifiTo(out.to.address)) ?: continue
                runCatching { on.send(DatagramPacket(out.bytes, out.bytes.size, out.to)) }
            }
        }

        /**
         * The socket. It's tied to the Wi-Fi while the phone is on one, so that a VPN doesn't
         * swallow what's meant for the laptop beside it; with the laptop on this phone's own
         * hotspot it's tied to nothing.
         */
        private fun open(on: Network? = network): DatagramSocket? {
            val now = now()
            var wanted = on
            if (now - checkedAt > NETWORK_CHECK_MS && statusFlow.value !is Status.Connected) {
                checkedAt = now
                alone = false
                val wifi = wifi()
                if (wifi != null || network != null) wanted = wifi
                if (wifi == null) alone = !sharing()
            }
            socket?.let { if (wanted == network && !it.isClosed) return it }
            close()
            network = wanted
            socket = runCatching {
                DatagramSocket(null).apply {
                    reuseAddress = true
                    bind(InetSocketAddress(LaptopWire.PORT))
                    network?.bindSocket(this)
                }
            }.onFailure { Log.w(TAG, "No socket", it) }.getOrNull()
            return socket
        }

        private fun close() {
            socket?.close()
            socket = null
        }

        @Suppress("DEPRECATION")
        private fun wifi(): Network? = runCatching {
            connectivity?.allNetworks?.firstOrNull { n ->
                connectivity.getNetworkCapabilities(n)?.let {
                    (it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) &&
                        !it.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                } == true
            }
        }.getOrNull()

        /** The Wi-Fi, if [address] is on it. */
        private fun wifiTo(address: InetAddress): Network? {
            val wifi = network ?: wifi() ?: return null
            val on = runCatching { connectivity?.getLinkProperties(wifi)?.linkAddresses }.getOrNull().orEmpty()
            return wifi.takeIf { on.any { near(it.address, address, it.prefixLength) } }
        }

        /** Whether this phone shares its internet: some address of its own at home, with no Wi-Fi joined. */
        private fun sharing(): Boolean = runCatching {
            java.net.NetworkInterface.getNetworkInterfaces().asSequence().any { card ->
                card.isUp && !card.isLoopback && !card.isPointToPoint && !card.name.startsWith("rmnet") && card.interfaceAddresses.any { atHome(it.address) }
            }
        }.getOrDefault(true)

        @SuppressLint("WakelockTimeout")
        private fun locks(talk: LaptopTalk) {
            val now = now()
            val searching = talk.connected(now) == null || talk.pairingBusy
            runCatching { if (searching) everyone?.acquire() else everyone?.release() }
            runCatching { if (talk.sounding(now)) quick?.takeIf { !it.isHeld }?.acquire() else quick?.takeIf { it.isHeld }?.release() }
        }
    }

    /** A private address: a laptop on the home network or the hotspot, never the internet. */
    private fun atHome(address: InetAddress?): Boolean =
        address is Inet4Address && (address.isSiteLocalAddress || address.isLinkLocalAddress)

    private fun near(mine: InetAddress, theirs: InetAddress, prefix: Int): Boolean {
        val a = mine.address
        val b = theirs.address
        if (a.size != b.size) return false
        return (0 until prefix).all { bit -> (a[bit / 8].toInt() xor b[bit / 8].toInt()) and (0x80 shr (bit % 8)) == 0 }
    }
}

/**
 * Follows the laptop while this is on screen and [on], for a surface that shows the light; true
 * while the laptop plays.
 */
@Composable
internal fun rememberLaptopSounding(context: Context, on: Boolean = true): Boolean {
    val holder = remember { Any() }
    // Not merely composed: left behind another app, or with the screen off, it shows nothing.
    LifecycleStartEffect(on) {
        LaptopSound.hold(context, holder, on)
        onStopOrDispose { LaptopSound.hold(context, holder, false) }
    }
    val sounding by LaptopSound.sounding.collectAsState()
    return on && sounding
}
