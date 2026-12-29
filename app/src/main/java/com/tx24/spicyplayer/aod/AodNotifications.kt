package com.tx24.spicyplayer.aod

import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.graphics.drawable.Icon
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/**
 * The notifications waiting, for the always-on display (as Android's own shows them), from the
 * notification listener the app already has: one icon per app, newest first, and tapped, a list
 * of them. What a notification says shows only as the phone's lock screen would show it: a
 * private one (or every one, with the lock screen set to hide what they say) shows its app alone.
 *
 * They're gathered only while the always-on display is up ([watch]) and not on the main thread:
 * each [look] has Android send every notification there is, which can take tens of milliseconds.
 */
internal object AodNotifications {
    class Entry(val packageName: String, val icon: Icon)

    /**
     * One notification in the list. [title] and [text] are what it says; [lockedTitle] and
     * [lockedText] what the lock screen may show of it while locked (its public version, or
     * nothing), and [private] whether the lock screen would show only that.
     */
    class Detail(
        val key: String,
        val packageName: String,
        val appName: String,
        val icon: Icon,
        val title: String?,
        val text: String?,
        val lockedTitle: String?,
        val lockedText: String?,
        val private: Boolean,
        val postTime: Long,
        val open: PendingIntent?,
    )

    /** What's waiting, ready to show; [arrival] the one that just came in, by its place in [details]. */
    private class Waiting(val icons: List<Entry>, val details: List<Detail>, val arrival: Int?)

    /** Compose state, main thread. */
    val entries = mutableStateOf<List<Entry>>(emptyList())
    val details = mutableStateOf<List<Detail>>(emptyList())
    /**
     * The notification that just came in, for the always-on display's arrival animation, and
     * when it came ([AodArrivals]).
     */
    val arrival = mutableStateOf<Detail?>(null)
    val arrivalAt = mutableStateOf(0L)

    /** A face or fingerprint was given on the always-on display: what they say shows until it closes. */
    val revealed = mutableStateOf(false)

    /** Has the listener [look] at them, while it's connected. */
    @Volatile var refresher: (() -> Unit)? = null

    private val main = Handler(Looper.getMainLooper())
    private val reader = Dispatchers.IO.limitedParallelism(1).asExecutor()

    /** Which time the always-on display is up now, counted from 1; 0 while it isn't. */
    @Volatile private var watch = 0
    private var watches = 0
    private var lookedAt = 0L
    private var lookDue = false

    /** The always-on display came up ([on]) or went. Main thread. */
    fun watch(on: Boolean) {
        if (on == (watch != 0)) return
        watch = if (on) ++watches else 0
        lookedAt = 0L
        if (on) refresher?.invoke()
    }

    /** Whether to gather them now: the always-on display is up, and shows them. */
    private fun wanted(context: Context): Boolean =
        watch != 0 && context.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean(PREF, true)

    /**
     * They changed: shows what's waiting now, while the always-on display is up. [active] asks
     * Android for all of them, and [silent] says which it shows without a sound or a pop-up. At
     * once after a quiet while, else once every [LOOKS_APART_MS]: some apps post several a second.
     * Main thread.
     */
    fun look(context: Context, active: () -> Array<StatusBarNotification>?, silent: (StatusBarNotification) -> Boolean) {
        if (!wanted(context)) {
            show(null)
            return
        }
        if (lookDue) return
        val wait = lookedAt + LOOKS_APART_MS - SystemClock.uptimeMillis()
        if (lookedAt == 0L || wait <= 0L) {
            lookNow(context, active, silent)
        } else {
            lookDue = true
            main.postDelayed({ lookDue = false; look(context, active, silent) }, wait)
        }
    }

    private fun lookNow(context: Context, active: () -> Array<StatusBarNotification>?, silent: (StatusBarNotification) -> Boolean) {
        lookedAt = SystemClock.uptimeMillis()
        reader.execute {
            val waiting = runCatching { active()?.let { read(context, it, silent) } }.getOrNull()
            main.post { show(waiting.takeIf { wanted(context) }) }
        }
    }

    /** The arrivals since the always-on display came up, and which time that was. */
    private var arrivals = AodArrivals()
    private var arrivalsOf = 0

    private fun read(context: Context, active: Array<StatusBarNotification>, silent: (StatusBarNotification) -> Boolean): Waiting {
        val now = watch
        // What came while the display wasn't up hasn't just come in: the first look learns what's there.
        if (now != arrivalsOf) {
            arrivals = AodArrivals()
            arrivalsOf = now
        }
        val own = context.packageName
        val seen = HashSet<String>()
        val shown = active
            .filter { sbn -> shows(sbn, own) }
            .sortedByDescending { it.postTime }
        val hideAll = !lockScreenShowsContent(context)
        val notes = ArrayList<AodArrivals.Note>()
        val list = shown.take(MAX_DETAILS).mapNotNull { sbn ->
            val n = sbn.notification
            val icon = n.smallIcon ?: return@mapNotNull null
            val private = hideAll || n.visibility == Notification.VISIBILITY_PRIVATE
            // Locked, a private one shows its public version, if it gave one, else just its app.
            val locked = n.publicVersion?.extras
            notes += AodArrivals.Note(
                sbn.key, sbn.postTime, says = "${titleOf(n.extras)}\n${textOf(n.extras)}", silent = silent(sbn),
                alertsOnce = n.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0,
            )
            Detail(
                key = sbn.key,
                packageName = sbn.packageName,
                appName = appName(context, sbn),
                icon = icon,
                title = titleOf(n.extras),
                text = textOf(n.extras),
                lockedTitle = titleOf(locked),
                lockedText = textOf(locked),
                private = private,
                postTime = sbn.postTime,
                open = n.contentIntent,
            )
        }
        val icons = shown
            .mapNotNull { sbn ->
                if (!seen.add(sbn.packageName)) return@mapNotNull null
                val icon = sbn.notification.smallIcon ?: return@mapNotNull null
                Entry(sbn.packageName, icon)
            }
            .take(MAX_ICONS)
        return Waiting(icons, list, arrivals.newest(notes))
    }

    /** Null shows none: they can't be read, or nobody's looking. */
    private fun show(waiting: Waiting?) {
        entries.value = waiting?.icons.orEmpty()
        details.value = waiting?.details.orEmpty()
        waiting?.arrival?.let {
            arrival.value = waiting.details[it]
            arrivalAt.value = SystemClock.uptimeMillis()
        }
    }

    private fun shows(sbn: StatusBarNotification, own: String): Boolean {
        val n = sbn.notification
        if (sbn.packageName == own || sbn.isOngoing) return false
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return false
        if (n.visibility == Notification.VISIBILITY_SECRET) return false
        // The music app's own controls are already the always-on display.
        if (n.extras?.containsKey(Notification.EXTRA_MEDIA_SESSION) == true) return false
        return true
    }

    private fun titleOf(extras: android.os.Bundle?): String? =
        extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }

    private fun textOf(extras: android.os.Bundle?): String? =
        (extras?.getCharSequence(Notification.EXTRA_TEXT) ?: extras?.getCharSequence(Notification.EXTRA_BIG_TEXT))
            ?.toString()?.takeIf { it.isNotBlank() }

    private val names = HashMap<String, String>()

    /** The posting app's name: from the app info Android puts in every notification, so no package lookup is needed. */
    private fun appName(context: Context, sbn: StatusBarNotification): String = names.getOrPut(sbn.packageName) {
        val pm = context.packageManager
        runCatching {
            @Suppress("DEPRECATION")
            val info = sbn.notification.extras?.getParcelable<android.content.pm.ApplicationInfo>("android.appInfo")
                ?: pm.getApplicationInfo(sbn.packageName, 0)
            pm.getApplicationLabel(info).toString()
        }.getOrDefault(sbn.packageName)
    }

    /** Whether the phone's lock screen shows what notifications say (Settings → Notifications); yes if it can't be read. */
    private fun lockScreenShowsContent(context: Context): Boolean = runCatching {
        android.provider.Settings.Secure.getInt(context.contentResolver, "lock_screen_allow_private_notifications", 1) != 0
    }.getOrDefault(true)

    const val PREF = "aodNotifications"
    private const val LOOKS_APART_MS = 500L
    private const val MAX_ICONS = 8
    private const val MAX_DETAILS = 60
}
