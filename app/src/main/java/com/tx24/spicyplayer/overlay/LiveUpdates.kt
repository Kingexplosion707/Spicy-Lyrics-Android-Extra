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
 * ends, however it ends (removed, too), it turns them back. All on [PhoneBar]'s own thread.
 */
internal class LiveUpdates(private val app: Context, private val setCode: Int, private val mayCode: Int) {
    private val prefs = app.getSharedPreferences("phoneBar", Context.MODE_PRIVATE)
    private val switches = LiveSwitches(
        prefs.getStringSet(KEPT, null).orEmpty().mapNotNull(Muted::of),
        object : LiveSwitches.Phone {
            override fun may(pkg: String, uid: Int) = call(mayCode, { writeString(pkg); writeInt(uid) }) { readInt() != 0 }
            override fun set(pkg: String, uid: Int, on: Boolean, firm: Boolean) =
                call(setCode, { writeString(pkg); writeInt(uid); writeInt(if (on) 1 else 0); writeInt(if (firm) 1 else 0) }) {}
        },
    ) { all, new ->
        // Written through to the disk: it has to be there if the app ends right after.
        prefs.edit().putStringSet(KEPT, all.mapTo(HashSet()) { it.line() }).commit()
        new?.let(::tellWatch)
    }

    private var watch: ShizukuRemoteProcess? = null

    /** Something is switched off, by this process or one before it. */
    val any: Boolean get() = switches.muted.isNotEmpty()

    /** Every app that asks for live updates, or only [one]. Those that had them off stay that way. */
    fun hide(one: Pair<String, Int>? = null) = attempt {
        // Nobody on watch is no reason not to: this app puts them back itself when it next runs.
        if (watch?.let { runCatching { it.alive() }.getOrDefault(false) } != true) runCatching { startWatch() }.onFailure { Timber.tag("Shade").w(it, "no watch for live updates") }
        val done = listOfNotNull(one).ifEmpty { askers() }.map { (pkg, uid) -> runCatching { switches.mute(pkg, uid) } }
        // One app Android won't have switched is no reason to leave the others.
        if (done.isNotEmpty() && done.all { it.isFailure }) done.first().getOrThrow()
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
        private const val PERMISSION = "android.permission.POST_PROMOTED_NOTIFICATIONS"
        /** `Notification.FLAG_PROMOTED_ONGOING`: Android shows it as a live update. */
        const val FLAG = 0x00040000
        /** An app before this one, or this one's last process, left some switched off. */
        fun leftOff(context: Context) = !context.getSharedPreferences("phoneBar", Context.MODE_PRIVATE).getStringSet(KEPT, null).isNullOrEmpty()

        private const val DONE = "done"
        private const val MARK = "/data/local/tmp/.spicy_live"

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
              while read -r pkg uid firm <&3; do
                if [ "${'$'}pkg" = $DONE ]; then mine && echo > $MARK; exit 0; fi
                all="${'$'}all ${'$'}pkg,${'$'}uid,${'$'}firm"
              done
              sleep 1
              while grep -q "$2" "/proc/$1/cmdline" 2>/dev/null; do sleep 30; mine || exit 0; done
              mine || exit 0
              for one in ${'$'}all; do
                IFS=,
                set -- ${'$'}one
                service call notification $code s16 "$1" i32 "$2" i32 1 i32 "$3" > /dev/null
              done
              echo > $MARK
            ) &
            wait
        """.trimIndent()
    }
}
