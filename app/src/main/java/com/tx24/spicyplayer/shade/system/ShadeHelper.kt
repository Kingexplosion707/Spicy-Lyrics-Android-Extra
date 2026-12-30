package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.content.ContextWrapper
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

/**
 * The control centre's hands in Android's own shell: Shizuku starts it in a process of its own
 * while the panel is open ([ShadeShell]), so a switch answers at once instead of starting a new
 * program for every tap. It takes calls from this app alone.
 */
class ShadeHelper private constructor(private val owner: Int) : Binder() {
    /** Shizuku makes it with this app's context where it can, and without one before version 13. */
    constructor(context: Context) : this(context.applicationInfo.uid)
    constructor() : this(-1)

    init { attachInterface(null, TOKEN) }

    override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
        if (code == DESTROY) System.exit(0)
        if (code !in RUN..CODES) return super.onTransact(code, data, reply, flags)
        if (owner != -1 && Binder.getCallingUid() != owner) throw SecurityException("not this app's helper")
        data.enforceInterface(TOKEN)
        when (code) {
            RUN -> {
                val command = data.createStringArray().orEmpty().filterNotNull()
                val (exit, output) = runCatching { run(command) }.getOrElse { -1 to it.toString() }
                reply?.writeNoException()
                reply?.writeInt(exit)
                reply?.writeString(output)
            }
            HOTSPOT -> {
                val answer = Hotspot.switch(data.readInt() == 1)
                reply?.writeNoException()
                reply?.writeString(answer)
            }
            HOTSPOT_STATE -> {
                val state = Hotspot.state()
                reply?.writeNoException()
                reply?.writeInt(state)
            }
            CODES -> {
                val numbers = codes()
                reply?.writeNoException()
                reply?.writeIntArray(numbers)
            }
        }
        return true
    }

    /**
     * What this Android numbers the calls [com.tx24.spicyplayer.overlay.PhoneBar] makes, or -1 where
     * it has none like it: the status bar's `disable`, and whether an app may show live updates, to
     * set and to read.
     */
    private fun codes(): IntArray {
        val int = Int::class.javaPrimitiveType!!
        val yes = Boolean::class.javaPrimitiveType!!
        return intArrayOf(
            number(STATUS_BAR, "disable", int, IBinder::class.java, String::class.java),
            number(NOTIFICATIONS, "setCanBePromoted", String::class.java, int, yes, yes),
            number(NOTIFICATIONS, "appCanBePromoted", String::class.java, int),
        )
    }

    private fun number(service: String, call: String, vararg takes: Class<*>): Int = runCatching {
        Class.forName(service).getMethod(call, *takes)
        Class.forName("$service\$Stub").getDeclaredField("TRANSACTION_$call").apply { isAccessible = true }.getInt(null)
    }.getOrDefault(-1)

    private fun run(command: List<String>): Pair<Int, String> {
        val process = ProcessBuilder(command).redirectErrorStream(true).start()
        // One that hangs is ended, which also ends the reading below.
        val guard = Thread { runCatching { Thread.sleep(LONGEST_MS); process.destroy() } }.apply { isDaemon = true; start() }
        val output = process.inputStream.bufferedReader().use { it.readText() }
        val exit = process.waitFor()
        guard.interrupt()
        // A reply has to fit through Binder.
        return exit to output.trim().take(MOST_OUTPUT)
    }

    companion object {
        const val TOKEN = "com.tx24.spicyplayer.shade.ShadeHelper"
        const val RUN = 1
        const val HOTSPOT = 2
        const val HOTSPOT_STATE = 3
        const val CODES = 4
        const val STATUS_BAR = "com.android.internal.statusbar.IStatusBarService"
        const val NOTIFICATIONS = "android.app.INotificationManager"
        /** What Shizuku sends when it wants the process gone. */
        private const val DESTROY = 16777115
        private const val LONGEST_MS = 20_000L
        private const val MOST_OUTPUT = 200_000
    }
}

/** The same switch as a program of its own, for where Shizuku can't start [ShadeHelper]. */
object HotspotCommand {
    @JvmStatic
    fun main(args: Array<String>) {
        val answer = Hotspot.switch(args.firstOrNull() == "on")
        println(answer)
        System.out.flush()
        System.exit(if (answer == Hotspot.OK) 0 else 1)
    }
}

/**
 * Switches the Wi-Fi hotspot, as only the shell and Android's own settings may: with the network's
 * name and password as they're set there. Only ever runs in a process of the shell's.
 */
internal object Hotspot {
    const val OK = "ok"
    /** Android's own numbers for the hotspot's state. */
    const val STARTING = 12
    const val ON = 13
    const val UNKNOWN = -1

    private const val WIFI = 0

    /** Has the system see the call as the shell's, which it is. */
    private class ShellContext : ContextWrapper(null) {
        override fun getOpPackageName() = "com.android.shell"
        override fun getPackageName() = "com.android.shell"
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
    }

    private fun service(name: String): IBinder? =
        Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name) as? IBinder

    private val tethering: Any by lazy {
        val make = Class.forName("android.net.TetheringManager").getDeclaredConstructor(Context::class.java, Supplier::class.java)
        make.isAccessible = true
        make.newInstance(ShellContext(), Supplier { service("tethering") })
    }

    /** [OK], or why not. */
    fun switch(on: Boolean): String = runCatching { if (on) start() else stop() }.getOrElse { (it.cause ?: it).toString() }

    private fun start(): String {
        if (state().let { it == ON || it == STARTING }) return OK
        val type = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
        val done = CountDownLatch(1)
        var error = 0
        val callback = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, values ->
            when (method.name) {
                "onTetheringStarted" -> { done.countDown(); null }
                "onTetheringFailed" -> { error = values?.firstOrNull() as? Int ?: -1; done.countDown(); null }
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === values?.firstOrNull()
                "toString" -> "HotspotCallback"
                else -> null
            }
        }
        tethering.javaClass.getMethod("startTethering", Int::class.javaPrimitiveType, Executor::class.java, type)
            .invoke(tethering, WIFI, Executor { it.run() }, callback)
        if (!done.await(15, TimeUnit.SECONDS)) return if (state() == ON) OK else "Android gave no answer"
        return if (error == 0 || state() == ON) OK else reason(error)
    }

    private fun stop(): String {
        tethering.javaClass.getMethod("stopTethering", Int::class.javaPrimitiveType).invoke(tethering, WIFI)
        return OK
    }

    private fun reason(error: Int) = when (error) {
        2 -> "Android's hotspot service isn't there (2)"
        3 -> "this phone doesn't offer it (3)"
        4 -> "its Wi-Fi radio isn't free (4)"
        11, 13 -> "your carrier's check said no ($error)"
        14 -> "Android didn't allow it (14)"
        else -> "Android's error $error"
    }

    /** One of Android's numbers for it, or [UNKNOWN]. */
    fun state(): Int = runCatching {
        val wifi = Class.forName("android.net.wifi.IWifiManager\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, service("wifi"))!!
        wifi.javaClass.getMethod("getWifiApEnabledState").invoke(wifi) as Int
    }.getOrDefault(UNKNOWN)
}
