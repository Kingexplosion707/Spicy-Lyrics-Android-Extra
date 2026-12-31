package com.tx24.spicyplayer.overlay

import android.content.Context
import android.content.pm.PackageManager
import android.os.Parcel
import android.os.Process
import com.tx24.spicyplayer.shade.system.ShadeHelper
import com.tx24.spicyplayer.shade.system.ShadeShell
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.ShizukuRemoteProcess
import rikka.shizuku.SystemServiceHelper
import timber.log.Timber

/**
 * Keeps live updates out of the status bar while it's hidden. Android 17 draws their chips whatever
 * [PhoneBar] asks of the bar, but has a switch for each app ("Live updates" in its notification
 * settings), which its shell may turn: off, the notification stays where it is and only the chip goes.
 *
 * Unlike the rest of what [PhoneBar] asks, those switches outlast this process. So what was turned
 * is written down before it is, and a small script in Android's shell keeps watch: when this app
 * ends, however it ends (removed, too), it turns them back. All on a thread of its own: [PhoneBar]
 * has it, and what a pull waits for isn't on it.
 */
internal class LiveUpdates(private val app: Context, private val setCode: Int, private val mayCode: Int) {
    private val prefs = app.getSharedPreferences("phoneBar", Context.MODE_PRIVATE)
    private val switches = LiveSwitches(
        prefs.getStringSet(KEPT, null).orEmpty().mapNotNull(Muted::of),
        object : LiveSwitches.Phone {
            override fun may(pkg: String, uid: Int) = call(mayCode, { writeString(pkg); writeInt(uid) }) { readInt() != 0 }
            override fun set(pkg: String, uid: Int, on: Boolean, asUser: Boolean) =
                call(setCode, { writeString(pkg); writeInt(uid); writeInt(if (on) 1 else 0); writeInt(if (asUser) 1 else 0) }) {}
            override fun untouched(apps: List<Pair<String, Int>>): Set<Pair<String, Int>> {
                val said = shell(UNTOUCHED, apps).lines().mapTo(HashSet()) { it.trim() }
                check(DONE in said) { "Android didn't say which switches were set" }
                return apps.filterTo(HashSet()) { "${it.first},${it.second}" in said }
            }
            override fun forget(apps: List<Pair<String, Int>>) { check(DONE in shell(FORGET, apps)) { "Android kept a switch as set" } }
        },
    ) { all, new ->
        // Written through to the disk: it has to be there if the app ends right after.
        prefs.edit().putStringSet(KEPT, all.mapTo(HashSet()) { it.line() }).commit()
        new.forEach(::tellWatch)
    }

    private var watch: ShizukuRemoteProcess? = null

    /** Something is switched off, by this process or one before it. */
    val any: Boolean get() = switches.muted.isNotEmpty()

    /** Every app that asks for live updates, or only [one]. Those that had them off stay that way. */
    fun hide(one: Pair<String, Int>? = null) = attempt {
        // Nobody on watch is no reason not to: this app puts them back itself when it next runs.
        if (watch?.let { runCatching { it.alive() }.getOrDefault(false) } != true) runCatching { startWatch() }.onFailure { Timber.tag("Shade").w(it, "no watch for live updates") }
        switches.mute(listOfNotNull(one).ifEmpty { askers() })
    }

    /** All of them back as they were. */
    fun back() = attempt {
        switches.back()
        runCatching { watch?.outputStream?.run { write("$DONE\n".toByteArray()); flush() } }
        watch = null
    }

    private fun attempt(what: () -> Unit): Boolean =
        runCatching(what).onFailure { Timber.tag("Shade").w(it, "live updates") }.isSuccess

    @Suppress("DEPRECATION")
    private fun askers(): List<Pair<String, Int>> = app.packageManager.getInstalledPackages(PackageManager.GET_PERMISSIONS)
        .filter { it.requestedPermissions?.contains(PERMISSION) == true }
        .mapNotNull { info -> info.applicationInfo?.let { info.packageName to it.uid } }

    private fun startWatch() {
        watch = ShadeShell.start("sh", "-c", script(setCode), "spicy_live", Process.myPid().toString(), app.packageName)
        switches.muted.forEach(::tellWatch)
    }

    private fun tellWatch(one: Muted) {
        runCatching { watch?.outputStream?.run { write("${one.line()}\n".toByteArray()); flush() } }.onFailure { watch = null }
    }

    /** Runs [script] in Android's shell with each app as "name,uid", and gives what it says. */
    private fun shell(script: String, apps: List<Pair<String, Int>>): String {
        val process = ShadeShell.start("sh", "-c", script, "spicy_apps", *apps.map { "${it.first},${it.second}" }.toTypedArray())
        return process.inputStream.bufferedReader().use { it.readText() }
    }

    private fun <T> call(code: Int, write: Parcel.() -> Unit, read: Parcel.() -> T): T {
        val data = Parcel.obtain()
        val reply = Parcel.obtain()
        try {
            data.writeInterfaceToken(ShadeHelper.NOTIFICATIONS)
            data.write()
            ShizukuBinderWrapper(SystemServiceHelper.getSystemService("notification")).transact(code, data, reply, 0)
            reply.readException()
            return reply.read()
        } finally {
            data.recycle()
            reply.recycle()
        }
    }

    companion object {
        private const val KEPT = "liveOff"
        private const val OP = "POST_PROMOTED_NOTIFICATIONS"
        private const val PERMISSION = "android.permission.$OP"
        /** `Notification.FLAG_PROMOTED_ONGOING`: Android shows it as a live update. */
        const val FLAG = 0x00040000
        /** An app before this one, or this one's last process, left some switched off. */
        fun leftOff(context: Context) = !context.getSharedPreferences("phoneBar", Context.MODE_PRIVATE).getStringSet(KEPT, null).isNullOrEmpty()

        private const val DONE = "done"
        private const val MARK = "/data/local/tmp/.spicy_live"

        /** Android keeps the switch as an app op of the app's uid: "allow" there is the user's own, and nothing is untouched. */
        private const val UNTOUCHED = "for one in \"\$@\"; do pkg=\${one%,*}; uid=\${one#*,}; " +
            "cmd appops get --user \$((uid / 100000)) --uid \$pkg $OP 2>/dev/null | grep -q ': allow' || echo \$one; done; echo $DONE"
        /** Takes `pkg` and `uid` from the shell around it. */
        private const val FORGET_ONE = "cmd appops set --user \$((uid / 100000)) --uid \$pkg $OP default > /dev/null 2>&1; " +
            "pm clear-permission-flags --user \$((uid / 100000)) \$pkg $PERMISSION user-set > /dev/null 2>&1"
        private const val FORGET = "for one in \"\$@\"; do pkg=\${one%,*}; uid=\${one#*,}; $FORGET_ONE; done; echo $DONE"

        /**
         * Run by Android's shell with this app's process and name. It reads a line for each app
         * switched off, and sleeps on that pipe: no timer runs. The pipe closes when this app ends
         * (or Shizuku does: then it looks every half minute whether the app is still there), and it
         * switches them on again, unless a newer one has taken over ([MARK]) or it was told [DONE].
         * It's a child of its own because Shizuku ends the one it started along with the app.
         */
        private fun script(code: Int) = """
            exec 3<&0
            me="$1.$$"
            echo "${'$'}me" > $MARK
            mine() { [ "$(cat $MARK 2>/dev/null)" = "${'$'}me" ]; }
            (
              all=
              while read -r pkg uid how <&3; do
                if [ "${'$'}pkg" = $DONE ]; then mine && echo > $MARK; exit 0; fi
                all="${'$'}all ${'$'}pkg,${'$'}uid,${'$'}how"
              done
              sleep 1
              while grep -q "$2" "/proc/$1/cmdline" 2>/dev/null; do sleep 30; mine || exit 0; done
              mine || exit 0
              for one in ${'$'}all; do
                pkg=${'$'}{one%%,*}; uid=${'$'}{one#*,}; uid=${'$'}{uid%,*}; how=${'$'}{one##*,}
                [ ${'$'}how = 0 ] && as=0 || as=1
                service call notification $code s16 ${'$'}pkg i32 ${'$'}uid i32 1 i32 ${'$'}as > /dev/null
                if [ ${'$'}how = 2 ]; then $FORGET_ONE; fi
              done
              echo > $MARK
            ) &
            wait
        """.trimIndent()
    }
}
