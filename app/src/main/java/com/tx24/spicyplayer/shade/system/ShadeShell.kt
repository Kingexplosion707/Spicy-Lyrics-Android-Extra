package com.tx24.spicyplayer.shade.system

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import android.os.Parcel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import rikka.shizuku.ShizukuRemoteProcess
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Runs the few commands Android keeps for its own shell, through Shizuku, where the user has it
 * running and allows this app: switching Wi-Fi, mobile data, the hotspot and the like. Every
 * command is one written here; nothing from outside is ever put into one but a tile's own name.
 *
 * While the panel is open they go to [ShadeHelper], one process that answers all of them. Where
 * Shizuku can't start that, each runs as a program of its own.
 */
// The context kept is the app's own.
@SuppressLint("StaticFieldLeak")
internal object ShadeShell {
    /** Shizuku is running and this app may use it. */
    val ready: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && runCatching {
            Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    /** Shizuku is running, whether or not this app may use it yet. */
    val running: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    /** The user turned this app down for good, so Shizuku won't ask again: it's allowed in Shizuku's own list. */
    val refused: Boolean
        get() = running && runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)

    class Result(val ok: Boolean, val output: String)

    // ---- The helper ------------------------------------------------------------------------------

    private var app: Context? = null
    @Volatile private var helper: IBinder? = null
    private var waiting: CompletableDeferred<IBinder?>? = null
    /** It didn't start, so commands don't wait for it again until the panel next opens. */
    private var failed = false

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            helper = binder?.takeIf { it.pingBinder() }
            waiting?.complete(helper)
            waiting = null
        }
        override fun onServiceDisconnected(name: ComponentName?) { helper = null }
    }

    private fun arguments(context: Context): Shizuku.UserServiceArgs {
        // Another version on every install, so Shizuku never keeps the one of an older app.
        val version = runCatching { (context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime / 1000 % 1_000_000_000).toInt() }.getOrDefault(1)
        return Shizuku.UserServiceArgs(ComponentName(context.packageName, ShadeHelper::class.java.name))
            .daemon(false).processNameSuffix("tiles").debuggable(false).version(version)
    }

    /** The panel is open: has the helper started before the first tap. */
    suspend fun open(context: Context) {
        app = context.applicationContext
        failed = false
        reach()
    }

    /** It has been closed a while: the helper goes. */
    fun rest() {
        val context = app ?: return
        if (helper != null && running) runCatching { Shizuku.unbindUserService(arguments(context), connection, true) }
        helper = null
    }

    private suspend fun reach(): IBinder? = withContext(Dispatchers.Main) {
        helper?.takeIf { it.isBinderAlive }?.let { return@withContext it }
        val context = app
        if (context == null || failed || !ready) return@withContext null
        val wait = waiting ?: CompletableDeferred<IBinder?>().also { new ->
            waiting = new
            runCatching { Shizuku.bindUserService(arguments(context), connection) }.onFailure {
                Timber.tag("Shade").w(it, "Shizuku wouldn't start the helper")
                waiting = null
                new.complete(null)
            }
        }
        val got = withTimeoutOrNull(START_MS) { wait.await() }
        if (got == null) { failed = true; if (waiting === wait) waiting = null }
        got
    }

    private inline fun <T> IBinder.call(code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShadeHelper.TOKEN)
            data.write()
            check(transact(code, data, reply, 0)) { "the helper didn't take it" }
            reply.readException()
            return reply.read()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    // ---- Commands --------------------------------------------------------------------------------

    suspend fun run(vararg command: String): Result {
        if (!ready) return Result(false, "Shizuku isn't connected")
        val near = reach()
        return withContext(Dispatchers.IO) {
            if (near != null) runCatching {
                near.call(ShadeHelper.RUN, { writeStringArray(arrayOf(*command)) }) { val exit = readInt(); Result(exit == 0, readString().orEmpty()) }
            }.onSuccess { return@withContext it }.onFailure { Timber.tag("Shade").w(it, "the helper failed: %s", command.firstOrNull()) }
            process(*command)
        }
    }

    /** A program of its own, for as long as the command takes. */
    private fun process(vararg command: String): Result = runCatching {
        val process = start(*command)
        val output = process.inputStream.bufferedReader().use { it.readText() }
        // Its own wait, not Java's: that one takes a program still ending for one that failed.
        val done = process.waitForTimeout(TIMEOUT_S, TimeUnit.SECONDS)
        val exit = if (done) process.waitFor() else -1
        val problem = if (exit == 0) "" else runCatching { process.errorStream.bufferedReader().use { it.readText() } }.getOrDefault("")
        Result(exit == 0, (output + problem).trim())
    }.getOrElse {
        Timber.tag("Shade").w(it, "command failed: %s", command.firstOrNull())
        Result(false, it.toString())
    }

    /** A program of the shell's, left running. Throws where Shizuku won't. */
    fun start(vararg command: String): ShizukuRemoteProcess {
        // Shizuku's process API is private in its current library; it's reached directly.
        val newProcess = Shizuku::class.java.getDeclaredMethod(
            "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
        ).apply { isAccessible = true }
        return newProcess.invoke(null, arrayOf(*command), null, null) as ShizukuRemoteProcess
    }

    /** Switches the Wi-Fi hotspot; [Result.output] says why it didn't. */
    suspend fun hotspot(context: Context, on: Boolean): Result {
        if (!ready) return Result(false, "Shizuku isn't connected")
        val near = reach()
        if (near != null) {
            val answer = withContext(Dispatchers.IO) {
                runCatching { near.call(ShadeHelper.HOTSPOT, { writeInt(if (on) 1 else 0) }) { readString() } }.getOrNull()
            }
            if (answer != null) return Result(answer == Hotspot.OK, answer)
        }
        val apk = context.applicationInfo.sourceDir
        // The path is Android's own for this app; quoted all the same.
        val line = "CLASSPATH='${apk.replace("'", "")}' exec app_process /system/bin --nice-name=spicy_hotspot ${HotspotCommand::class.java.name} ${if (on) "on" else "off"}"
        val result = run("sh", "-c", line)
        val ok = result.output.lines().any { it.trim() == Hotspot.OK }
        return Result(ok, result.output.lines().lastOrNull { it.isNotBlank() }.orEmpty())
    }

    /** One of [Hotspot]'s numbers, asked of the helper if it's there; not on the main thread. */
    fun hotspotState(): Int? =
        helper?.let { near -> runCatching { near.call(ShadeHelper.HOTSPOT_STATE, {}) { readInt() } }.getOrNull() }?.takeIf { it != Hotspot.UNKNOWN }

    /** [ShadeHelper.CODES], asked of the helper for [PhoneBar]; null where it isn't there to ask. It's let go again unless the panel is using it. */
    suspend fun codes(context: Context): IntArray? {
        val using = app != null && helper != null
        if (!using) { app = context.applicationContext; failed = false }
        val near = reach() ?: return null
        val numbers = withContext(Dispatchers.IO) { runCatching { near.call(ShadeHelper.CODES, {}) { createIntArray() } }.getOrNull() }
        if (!using) withContext(Dispatchers.Main) { rest() }
        return numbers?.takeIf { it.size == 3 }
    }

    /** For the settings page: how switching goes on this phone, in a line. It only asks, and switches nothing. */
    suspend fun check(context: Context): String {
        if (!ready) return "Shizuku isn't connected."
        open(context)
        val near = helper != null
        val answers = CHECKS.map { (name, command) -> name to run(*command.toTypedArray()) }
        val hotspot = withContext(Dispatchers.IO) { hotspotState() }
        // The settings page isn't the panel, and has no more use for it.
        rest()
        val wrong = answers.filter { !it.second.ok || it.second.output.isBlank() }.map { it.first } + listOfNotNull("hotspot".takeIf { hotspot == null })
        return if (wrong.isEmpty()) "Shizuku answers for all of them. The hotspot is ${if (hotspot == Hotspot.ON) "on" else "off"} right now."
        else "No answer for: ${wrong.joinToString()}." + if (near) "" else " Shizuku didn't start the app's helper, so each tap is a little slower."
    }

    private val CHECKS = listOf(
        "Wi-Fi" to listOf("cmd", "wifi", "status"),
        "airplane mode" to listOf("cmd", "connectivity", "airplane-mode"),
        "Data Saver" to listOf("cmd", "netpolicy", "get", "restrict-background"),
        "location" to listOf("cmd", "location", "is-location-enabled"),
        "dark theme" to listOf("cmd", "uimode", "night"),
        "camera and mic" to listOf("dumpsys", "sensor_privacy"),
        "Night Light" to listOf("settings", "get", "secure", "night_display_activated"),
    )

    // ---- The app that runs it ----------------------------------------------------------------------

    /** The app Shizuku runs from, which can be another one built on it: whichever owns its permission. */
    fun manager(context: Context): String? {
        val pm = context.packageManager
        val owner = runCatching { pm.getPermissionInfo(PERMISSION, 0).packageName }.getOrNull()
        return (listOfNotNull(owner) + MANAGERS).firstOrNull { pm.getLaunchIntentForPackage(it) != null }
    }

    fun managerName(context: Context): String = manager(context)?.let { pkg ->
        runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrNull()
    } ?: "Shizuku"

    fun openManager(context: Context): Intent? = manager(context)?.let(context.packageManager::getLaunchIntentForPackage)

    private const val PERMISSION = "moe.shizuku.manager.permission.API_V23"
    private val MANAGERS = listOf("moe.shizuku.privileged.api", "com.hamondev.shevery")
    private const val TIMEOUT_S = 30L
    private const val START_MS = 5_000L
}
