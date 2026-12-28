package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku
import timber.log.Timber
import java.util.concurrent.TimeUnit

/**
 * Runs the few commands Android keeps for its own shell, through Shizuku, where the user has it
 * running and allows this app: switching Wi-Fi, mobile data, the hotspot and the like. Every
 * command is one written here; nothing from outside is ever put into one but a tile's own name.
 */
internal object ShadeShell {
    /** Shizuku is running and this app may use it. */
    val ready: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && runCatching {
            Shizuku.pingBinder() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)

    /** Shizuku is running, whether or not this app may use it yet. */
    val running: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    class Result(val ok: Boolean, val output: String)

    suspend fun run(vararg command: String): Result = withContext(Dispatchers.IO) {
        if (!ready) return@withContext Result(false, "")
        runCatching {
            // Shizuku's process API is private in its current library; it's reached directly.
            val newProcess = Shizuku::class.java.getDeclaredMethod(
                "newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java,
            ).apply { isAccessible = true }
            val process = newProcess.invoke(null, arrayOf(*command), null, null) as Process
            val output = process.inputStream.bufferedReader().use { it.readText() }
            val done = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) process.waitFor(TIMEOUT_S, TimeUnit.SECONDS) else { process.waitFor(); true }
            Result(done && process.exitValue() == 0, output.trim())
        }.getOrElse {
            Timber.tag("Shade").w(it, "command failed: %s", command.firstOrNull())
            Result(false, "")
        }
    }

    /** Switches the Wi-Fi hotspot with [HotspotCommand], in a process of the shell's own. */
    suspend fun hotspot(context: Context, on: Boolean): Boolean {
        val apk = context.applicationInfo.sourceDir
        // The path is Android's own for this app; quoted all the same.
        val line = "CLASSPATH='${apk.replace("'", "")}' exec app_process /system/bin --nice-name=spicy_hotspot ${HotspotCommand::class.java.name} ${if (on) "on" else "off"}"
        return run("sh", "-c", line).output.lines().any { it.trim() == HotspotCommand.OK }
    }

    private const val TIMEOUT_S = 30L
}
