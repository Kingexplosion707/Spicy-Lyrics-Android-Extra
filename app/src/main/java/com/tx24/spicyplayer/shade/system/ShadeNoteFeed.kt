package com.tx24.spicyplayer.shade.system

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.app.NotificationCompat
import androidx.core.graphics.drawable.toBitmap
import com.tx24.spicyplayer.shade.lock.OnLock
import com.tx24.spicyplayer.shade.notes.LoginCode
import com.tx24.spicyplayer.shade.notes.NoteAction
import com.tx24.spicyplayer.shade.notes.NoteMessage
import com.tx24.spicyplayer.shade.notes.ShadeNote
import timber.log.Timber

/**
 * The phone's notifications for the control centre, read off the app's notification access. It
 * only looks while the panel is open: otherwise a notification coming in costs a null check, and
 * one going away is noted for the history if that's kept.
 */
internal object ShadeNoteFeed {
    /** The app's notification access while Android has it connected. */
    @Volatile var service: NotificationListenerService? = null
        private set
    /** The open panel, to be told of changes. */
    @Volatile var onChanged: (() -> Unit)? = null
    /** Whether cleared notifications are kept for "Cleared lately", in memory only. */
    @Volatile var keepHistory = false
    private val history = ArrayDeque<ShadeNote>()

    fun connected(listener: NotificationListenerService) { service = listener; onChanged?.invoke() }
    fun disconnected() { service = null; onChanged?.invoke() }
    fun changed() { onChanged?.invoke() }

    fun removed(context: Context, sbn: StatusBarNotification?) {
        onChanged?.invoke()
        if (!keepHistory || sbn == null || sbn.isOngoing || sbn.packageName == context.packageName) return
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val text = n.extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        if (title.isBlank() && text.isBlank()) return
        val note = ShadeNote(sbn.key, sbn.packageName, appName(context, sbn.packageName), title, text, postedAtMs = sbn.postTime)
        synchronized(history) {
            history.removeAll { it.key == note.key && it.text == note.text }
            history.addFirst(note)
            while (history.size > HISTORY) history.removeLast()
            opened[sbn.key] = n.contentIntent
            if (opened.size > HISTORY * 2) opened.keys.retainAll(history.map { it.key }.toSet())
        }
    }

    /** Where a cleared notification led, while its app still allows it. */
    private val opened = HashMap<String, PendingIntent?>()

    fun history(): List<ShadeNote> = synchronized(history) { history.toList() }
    fun forgetHistory() = synchronized(history) { history.clear(); opened.clear() }

    /** The pictures of one notification, as posted at [atMs]: whose it is, and what's in it. */
    class Art(val face: ImageBitmap?, val picture: ImageBitmap?, val atMs: Long)

    /**
     * Everything showing now, ready to sort; null without notification access. The pictures of the
     * ones that are still as they were [before] are kept: making them is most of the work. Off the
     * main thread.
     */
    fun read(context: Context, withMedia: Boolean, before: Map<String, Art>): Pair<List<ShadeNote>, Map<String, Art>>? {
        val listener = service ?: return null
        val active = runCatching { listener.activeNotifications }.getOrNull() ?: return null
        val ranking = runCatching { listener.currentRanking }.getOrNull()
        val hidden = redacted
        val art = HashMap<String, Art>()
        val notes = active.mapNotNull { sbn ->
            runCatching {
                val rank = NotificationListenerService.Ranking()
                val ranked = ranking?.getRanking(sbn.key, rank) == true
                note(context, sbn, rank.takeIf { ranked }, hidden, withMedia)?.also { note ->
                    // A person's own picture can turn up after what they wrote.
                    val same = before[sbn.key]?.takeIf { it.atMs == sbn.postTime && (it.face != null || !note.conversation) }
                    art[sbn.key] = same ?: art(context, sbn, rank.takeIf { ranked }, note)
                }
            }.getOrNull()
        }
        return notes to art
    }

    private fun note(context: Context, sbn: StatusBarNotification, rank: NotificationListenerService.Ranking?, hidden: String?, withMedia: Boolean): ShadeNote? {
        val n = sbn.notification
        val x = n.extras
        // Its own running services say nothing here that the panel doesn't already show.
        if (sbn.packageName == context.packageName && sbn.isOngoing) return null
        // The player card is the music's place.
        if (!withMedia && (n.category == Notification.CATEGORY_TRANSPORT || x.containsKey(Notification.EXTRA_MEDIA_SESSION))) return null
        val title = (x.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE) ?: x.getCharSequence(Notification.EXTRA_TITLE))?.toString().orEmpty().trim()
        val text = x.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty().trim()
        val lines = x.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)?.joinToString("\n")
        val long = (x.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: lines).orEmpty().trim()
        val style = if (x.containsKey(Notification.EXTRA_MESSAGES)) NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) else null
        val messages = style?.messages.orEmpty().takeLast(MESSAGES).mapNotNull { m ->
            val words = m.text?.toString()?.trim().orEmpty()
            if (words.isEmpty()) null else NoteMessage(m.person?.name?.toString(), words, m.timestamp, mine = m.person == null || m.person?.name == style?.user?.name)
        }
        val max = x.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val progress = when {
            x.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false) -> -1f
            max > 0 -> (x.getInt(Notification.EXTRA_PROGRESS, 0).toFloat() / max).coerceIn(0f, 1f)
            else -> null
        }
        val smart = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) rank?.smartReplies.orEmpty().map { it.toString() } else emptyList()
        val actions = n.actions.orEmpty().mapIndexedNotNull { i, a ->
            val label = a.title?.toString()?.trim().orEmpty()
            if (label.isEmpty() || a.actionIntent == null) return@mapIndexedNotNull null
            val input = a.remoteInputs?.firstOrNull { it.allowFreeFormInput }
            NoteAction(i, label, reply = input != null, choices = if (input != null) (input.choices?.map { it.toString() }.orEmpty() + smart).distinct().take(4) else emptyList())
        }
        val clock = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && x.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER, false)
        val secret = hidden != null && (text == hidden || title == hidden)
        val words = messages.lastOrNull()?.text ?: text
        return ShadeNote(
            key = sbn.key, pkg = sbn.packageName, app = appName(context, sbn.packageName),
            title = title, text = text, longText = long, messages = messages,
            category = n.category,
            appCategory = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { context.packageManager.getApplicationInfo(sbn.packageName, 0).category }.getOrDefault(-1) else -1,
            conversation = messages.isNotEmpty() && (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || rank?.isConversation == true || n.category == Notification.CATEGORY_MESSAGE),
            group = sbn.groupKey, summary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0,
            postedAtMs = sbn.postTime,
            silent = rank != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && rank.importance in 1..2,
            ongoing = sbn.isOngoing, clearable = sbn.isClearable,
            progress = progress,
            chronometerMs = n.`when`.takeIf { clock && it > 0 },
            countsDown = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && x.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN, false),
            actions = actions,
            code = if (secret) null else LoginCode.find(title, words.ifBlank { long }),
            hidden = secret, color = n.color,
            picture = x.containsKey(Notification.EXTRA_PICTURE) || (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && x.containsKey(Notification.EXTRA_PICTURE_ICON)),
            rank = rank?.rank ?: Int.MAX_VALUE,
            onLock = onLock(sbn, rank),
            lockTitle = n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            lockText = n.publicVersion?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
        )
    }

    /** The stricter of what the notification asks for and what's set for its channel. Another profile's always counts as private. */
    private fun onLock(sbn: StatusBarNotification, rank: NotificationListenerService.Ranking?): OnLock {
        val set = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> rank?.lockscreenVisibilityOverride
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> rank?.channel?.lockscreenVisibility
            else -> null
        }
        val asked = listOf(sbn.notification.visibility, set?.takeIf { it != NotificationListenerService.Ranking.VISIBILITY_NO_OVERRIDE } ?: Notification.VISIBILITY_PUBLIC)
        return when {
            Notification.VISIBILITY_SECRET in asked -> OnLock.Secret
            Notification.VISIBILITY_PRIVATE in asked || sbn.user != android.os.Process.myUserHandle() -> OnLock.Private
            else -> OnLock.All
        }
    }

    private fun art(context: Context, sbn: StatusBarNotification, rank: NotificationListenerService.Ranking?, note: ShadeNote): Art {
        val n = sbn.notification
        val large = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) n.getLargeIcon()?.let { draw(context, it, FACE_PX) } else null
        val person = if (large == null && note.conversation && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            runCatching {
                rank?.conversationShortcutInfo?.let { info ->
                    context.getSystemService(android.content.pm.LauncherApps::class.java)?.getShortcutIconDrawable(info, 0)?.toBitmap(FACE_PX, FACE_PX)
                }
            }.getOrNull()
        } else null
        val picture = if (note.picture) picture(context, n) else null
        return Art((large ?: person)?.asImageBitmap(), picture?.asImageBitmap(), sbn.postTime)
    }

    @Suppress("DEPRECATION")
    private fun picture(context: Context, n: Notification): Bitmap? = runCatching {
        val whole = n.extras.getParcelable<Bitmap>(Notification.EXTRA_PICTURE)
            ?: (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) n.extras.getParcelable<Icon>(Notification.EXTRA_PICTURE_ICON) else null)?.loadDrawable(context)?.toBitmap()
            ?: return null
        val shrink = maxOf(whole.width, whole.height) / PICTURE_PX.toFloat()
        if (shrink <= 1f) whole else Bitmap.createScaledBitmap(whole, (whole.width / shrink).toInt().coerceAtLeast(1), (whole.height / shrink).toInt().coerceAtLeast(1), true)
    }.getOrNull()

    private fun draw(context: Context, icon: Icon, px: Int): Bitmap? = runCatching { icon.loadDrawable(context)?.toBitmap(px, px) }.getOrNull()

    /** What Android 15 and later puts in place of a login code, in the phone's language. */
    private val redacted: String? by lazy {
        runCatching {
            val res = android.content.res.Resources.getSystem()
            res.getIdentifier("redacted_notification_message", "string", "android").takeIf { it != 0 }?.let(res::getString)
        }.getOrNull()
    }

    private val icons = LruCache<String, ImageBitmap>(80)
    private val names = LruCache<String, String>(120)

    fun appIcon(context: Context, pkg: String): ImageBitmap? = icons.get(pkg) ?: runCatching {
        context.packageManager.getApplicationIcon(pkg).toBitmap(ICON_PX, ICON_PX).asImageBitmap().also { icons.put(pkg, it) }
    }.getOrNull()

    private val colours = LruCache<String, Color>(120)

    /** The main colour of an app's icon, for its card; worked out here, off the main thread. */
    fun appColour(context: Context, pkg: String) {
        if (colours.get(pkg) != null) return
        appIcon(context, pkg)?.asAndroidBitmap()?.let(ShadeColors::ofCover)?.let { colours.put(pkg, it) }
    }

    fun cachedColour(pkg: String): Color? = colours.get(pkg)

    /** The icon if it's already here, so drawing never waits on it; [read] fills them in. */
    fun cachedIcon(pkg: String): ImageBitmap? = icons.get(pkg)

    fun appName(context: Context, pkg: String): String = names.get(pkg) ?: runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg.substringAfterLast('.')).also { names.put(pkg, it) }

    private fun find(key: String): StatusBarNotification? = runCatching { service?.getActiveNotifications(arrayOf(key))?.firstOrNull() }.getOrNull()

    /** Opens what the notification leads to, and clears it as Android would. */
    fun open(context: Context, key: String): Boolean {
        val sbn = find(key)
        val go = sbn?.notification?.contentIntent ?: synchronized(history) { opened[key] } ?: return false
        val sent = send(context, go)
        if (sent && sbn != null && sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) cancel(mapOf(key to sbn.postTime))
        return sent
    }

    /** Presses one of its buttons, with [reply] typed into it when it takes one. True when it opens an app. */
    fun act(context: Context, key: String, index: Int, reply: String?): Boolean? {
        val action = find(key)?.notification?.actions?.getOrNull(index) ?: return null
        val fill = if (reply == null) null else Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND).also { intent ->
            val inputs = action.remoteInputs ?: return null
            val answers = Bundle().apply { inputs.forEach { if (it.allowFreeFormInput) putCharSequence(it.resultKey, reply) } }
            RemoteInput.addResultsToIntent(inputs, intent, answers)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) RemoteInput.setResultsSource(intent, RemoteInput.SOURCE_FREE_FORM_INPUT)
        }
        if (!send(context, action.actionIntent, fill)) return null
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && action.actionIntent.isActivity
    }

    private fun send(context: Context, intent: PendingIntent, fill: Intent? = null): Boolean =
        runCatching { intent.send(context, 0, fill, null, null, null, launchOptions()) }.isSuccess

    /** Lets the notification's app open from here, which Android 14 and later asks to be said outright. */
    private fun launchOptions(): Bundle? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return null
        val options = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 36) options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_ALWAYS)
        else @Suppress("DEPRECATION") options.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        return options.toBundle()
    }

    /**
     * Clears each of [posted] (its key, with when it was posted: one sent again since stays), and an
     * app's bundle header with the last of its bundle.
     */
    fun cancel(posted: Map<String, Long>) {
        val listener = service ?: return
        runCatching {
            val active = listener.activeNotifications.orEmpty()
            val gone = active.filter { sbn -> posted[sbn.key]?.let { sbn.postTime <= it } == true }.map { it.key }.toSet()
            if (gone.isEmpty()) return
            val groups = active.filter { it.key in gone }.map { it.groupKey }.toSet()
            val headers = active.filter { sbn ->
                sbn.key !in gone && sbn.isClearable && sbn.groupKey in groups && sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 &&
                    active.none { it.groupKey == sbn.groupKey && it.key != sbn.key && it.key !in gone }
            }.map { it.key }
            listener.cancelNotifications((gone + headers).toTypedArray())
        }.onFailure { Timber.tag("Shade").w(it, "couldn't clear") }
    }

    fun snooze(key: String, minutes: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) runCatching { service?.snoozeNotification(key, minutes * 60_000L) }
    }

    /** Puts a login code on the clipboard, without the keyboard's preview of the clipboard showing it. */
    fun copyCode(context: Context, code: String) {
        val clip = ClipData.newPlainText("Code", code)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) clip.description.extras = PersistableBundle().apply {
            putBoolean(if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
        }
        context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
    }

    /** Android's page for this kind of notification. */
    fun settings(context: Context, note: ShadeNote): Intent {
        val channel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) find(note.key)?.notification?.channelId else null
        return when {
            channel != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, note.pkg).putExtra(Settings.EXTRA_CHANNEL_ID, channel)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.O -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, note.pkg)
            else -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${note.pkg}"))
        }
    }

    private const val HISTORY = 40
    private const val MESSAGES = 8
    private const val ICON_PX = 108
    private const val FACE_PX = 120
    private const val PICTURE_PX = 900
}
