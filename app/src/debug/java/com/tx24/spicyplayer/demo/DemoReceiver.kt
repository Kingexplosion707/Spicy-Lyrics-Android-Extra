package com.tx24.spicyplayer.demo

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Person
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.drawable.Icon
import android.media.MediaDescription
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.SystemClock
import android.util.Log
import com.tx24.spicyplayer.LyricsActivity
import com.tx24.spicyplayer.R
import com.tx24.spicyplayer.lyrics.LocalLyricsStore
import com.tx24.spicyplayer.shade.system.ShadeService
import java.io.File

/** Emulator only: a made-up song, made-up notifications, and settings by broadcast. */
class DemoReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val prefs = app.getSharedPreferences("ui", Context.MODE_PRIVATE)
        when (intent.getStringExtra("do")) {
            "set" -> prefs.edit().apply {
                intent.extras?.keySet()?.filter { it != "do" }?.forEach { k ->
                    when (val v = intent.extras!!.get(k)) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v) }
                }
            }.apply()
            "on" -> Log.i("Demo", "turnOn " + ShadeService.turnOn(app))
            "off" -> ShadeService.turnOff(app)
            "show" -> Log.i("Demo", "show " + ShadeService.show())
            "crash" -> throw IllegalStateException("demo crash")
            "state" -> Log.i("Demo", "on=" + prefs.getBoolean("shadeOn", false) + " allowed=" + ShadeService.allowed(app) + " running=" + (ShadeService.running != null) + " crashes=" + prefs.getString("shadeCrashes", ""))
            "ready" -> com.tx24.spicyplayer.ui.settings.AppSettings(prefs).let { it.applyShade(com.tx24.spicyplayer.shade.ShadeLooks.Ready[intent.getIntExtra("n", 0)].choices, com.tx24.spicyplayer.shade.ShadeLooks::isLook) }
            "reset" -> com.tx24.spicyplayer.ui.settings.AppSettings(prefs).applyShade(emptyMap())
            "round" -> com.tx24.spicyplayer.ui.settings.AppSettings(prefs).let { a -> val t = com.tx24.spicyplayer.shade.ShadeLooks.encode(a.shadeChoices()); a.applyShade(emptyMap()); a.applyShade(com.tx24.spicyplayer.shade.ShadeLooks.decode(t)!!); Log.i("Demo", "round " + (com.tx24.spicyplayer.shade.ShadeLooks.encode(a.shadeChoices()) == t) + " " + t) }
            "page" -> { com.tx24.spicyplayer.ui.settings.SettingsRequest.page.value = com.tx24.spicyplayer.ui.settings.SettingsPage.valueOf(intent.getStringExtra("page")!!); app.startActivity(Intent(app, LyricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
            "faces" -> runCatching {
                val c = ShadeService::class.java.declaredFields.first { it.type.simpleName == "ShadeController" }.apply { isAccessible = true }.get(ShadeService.running) as com.tx24.spicyplayer.shade.system.ShadeController
                c.model.faces.toMap().forEach { (id, f) -> Log.i("Face", "$id=${if (f.on) "ON" else "off"} ${f.detail ?: ""} open=${c.isOpen}") }
            }.onFailure { Log.i("Face", "$it") }
            "nodes" -> nodes()
            "unset" -> prefs.edit().remove(intent.getStringExtra("key")).apply()
            "many" -> many(app, intent.getIntExtra("n", 6))
            "song" -> song(app)
            "notes" -> notes(app)
            "live" -> live(app, intent.getStringExtra("text"))
            "unlive" -> app.getSystemService(NotificationManager::class.java).cancel(70)
            "replied" -> Log.i("Demo", "reply: " + RemoteInput.getResultsFromIntent(intent)?.getCharSequence("text"))
        }
    }

    /** What a screen reader finds in the open panel, with where it is: for tapping things by name. */
    private fun nodes() {
        // The service isn't told of changes inside windows, so what it kept of them is old.
        if (android.os.Build.VERSION.SDK_INT >= 33) ShadeService.running?.clearCache()
        Log.i("Node", "BEGIN")
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null) return
            val said = listOfNotNull(n.contentDescription, n.text, n.stateDescription).joinToString(" / ").replace('\n', ' ')
            val r = Rect().also(n::getBoundsInScreen)
            if (said.isNotBlank() && n.isVisibleToUser) Log.i("Node", "${r.centerX()}|${r.centerY()}|${r.width()}x${r.height()}|$said")
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        ShadeService.running?.windows?.filter { it.title?.contains("control centre") == true }?.forEach { walk(it.root) }
    }

    private fun song(c: Context) {
        val lines = listOf("Every light along the water", "Carries someone home", "And I am waiting for the tide", "To bring you up the road", "Paper lanterns, paper stars", "Folding in the rain", "Tell me when the harbour sleeps", "And I will start again")
        fun t(ms: Int) = "%02d:%02d.%03d".format(ms / 60000, ms / 1000 % 60, ms % 1000)
        val body = (0 until 48).joinToString("") { i ->
            val at = 1000 + i * 4200; val words = lines[i % lines.size].split(' '); val step = 3600 / words.size
            "<p begin=\"${t(at)}\" end=\"${t(at + 3900)}\">" + words.mapIndexed { w, word -> "<span begin=\"${t(at + w * step)}\" end=\"${t(at + (w + 1) * step)}\">$word</span>" }.joinToString(" ") + "</p>"
        }
        LocalLyricsStore(File(c.filesDir, "local-lyrics")).put("Paper Lanterns", "Velvet Harbour", "Paper Lanterns", "Velvet Harbour", "Low Tide",
            "<tt xmlns=\"http://www.w3.org/ns/ttml\" xmlns:itunes=\"http://music.apple.com/lyric-ttml-internal\" itunes:timing=\"Word\"><body dur=\"03:34.000\"><div>$body</div></body></tt>")
        val art = Bitmap.createBitmap(600, 600, Bitmap.Config.ARGB_8888)
        Canvas(art).apply {
            drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 600f, 600f, intArrayOf(0xFF240046.toInt(), 0xFFB5179E.toInt(), 0xFFFF9E00.toInt()), null, Shader.TileMode.CLAMP) })
            fun blob(x: Float, y: Float, r: Float, color: Int) = drawCircle(x, y, r, Paint().apply { shader = RadialGradient(x, y, r, color, color and 0xFFFFFF, Shader.TileMode.CLAMP) })
            blob(420f, 180f, 300f, 0xFFFFD166.toInt()); blob(150f, 450f, 330f, 0xFF4361EE.toInt())
        }
        session?.release()
        session = MediaSession(c, "demo").apply {
            setMetadata(MediaMetadata.Builder().putString(MediaMetadata.METADATA_KEY_TITLE, "Paper Lanterns").putString(MediaMetadata.METADATA_KEY_ARTIST, "Velvet Harbour")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, "Low Tide").putLong(MediaMetadata.METADATA_KEY_DURATION, 214_000).putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art).build())
            setQueue(listOf("Paper Lanterns", "Slow Weather", "Glass Avenue", "Northbound").mapIndexed { i, t -> MediaSession.QueueItem(MediaDescription.Builder().setTitle(t).setSubtitle("Velvet Harbour").build(), i.toLong()) })
            state(PlaybackState.STATE_PLAYING, 43_000)
            setCallback(object : MediaSession.Callback() {
                override fun onPause() { Log.i("Demo", "pause"); state(PlaybackState.STATE_PAUSED, 50_000) }
                override fun onPlay() { Log.i("Demo", "play"); state(PlaybackState.STATE_PLAYING, 50_000) }
                override fun onSkipToNext() { Log.i("Demo", "next") }
                override fun onSeekTo(pos: Long) { Log.i("Demo", "seek $pos"); state(PlaybackState.STATE_PLAYING, pos) }
                override fun onSkipToQueueItem(id: Long) { Log.i("Demo", "queue $id") }
                override fun onCustomAction(action: String, extras: android.os.Bundle?) { Log.i("Demo", "custom $action") }
            })
            isActive = true
        }
    }

    private fun MediaSession.state(s: Int, at: Long) = setPlaybackState(PlaybackState.Builder()
        .setState(s, at, 1f, SystemClock.elapsedRealtime()).setActiveQueueItemId(0)
        .setActions(PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_SKIP_TO_QUEUE_ITEM)
        .addCustomAction("like", "Like", android.R.drawable.btn_star_big_off).addCustomAction("shuffle", "Shuffle", android.R.drawable.ic_menu_rotate).build())

    private fun face(letter: String, color: Int): Icon {
        val b = Bitmap.createBitmap(120, 120, Bitmap.Config.ARGB_8888)
        Canvas(b).apply { drawColor(color); drawText(letter, 60f, 84f, Paint().apply { textSize = 68f; textAlign = Paint.Align.CENTER; this.color = Color.WHITE; isAntiAlias = true }) }
        return Icon.createWithBitmap(b)
    }

    /** A live update as a delivery app would post it: an icon and nothing else in its chip, or a word with [text]. */
    private fun live(c: Context, text: String?) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("live", "Live demo", NotificationManager.IMPORTANCE_DEFAULT))
        val open = PendingIntent.getActivity(c, 7, Intent(android.provider.Settings.ACTION_SETTINGS), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(c, "live").setSmallIcon(R.drawable.ic_tile_overlay).setContentTitle("Your ride is close").setContentText("Arriving soon")
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addExtras(android.os.Bundle().apply { putBoolean("android.requestPromotedOngoing", true); text?.let { putString("android.shortCriticalText", it) } }).build()
        nm.notify(70, n)
        Log.i("Demo", "live: can post ${runCatching { nm.javaClass.getMethod("canPostPromotedNotifications").invoke(nm) }}")
    }

    private fun notes(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("demo", "Demo", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel("quiet", "Quiet demo", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(c, 1, Intent(c, LyricsActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        fun base(channel: String = "demo") = Notification.Builder(c, channel).setSmallIcon(R.drawable.ic_tile_overlay).setContentIntent(open).setAutoCancel(true)
        val reply = PendingIntent.getBroadcast(c, 2, Intent(c, DemoReceiver::class.java).putExtra("do", "replied"), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        fun chat(id: Int, who: String, color: Int, vararg lines: String) {
            val p = Person.Builder().setName(who).setIcon(face(who.take(1), color)).build()
            val style = Notification.MessagingStyle(Person.Builder().setName("Me").build())
            lines.forEachIndexed { i, l -> style.addMessage(l, System.currentTimeMillis() - (lines.size - i) * 60_000L, p) }
            nm.notify(id, base().setStyle(style).setCategory(Notification.CATEGORY_MESSAGE).setLargeIcon(face(who.take(1), color)).setGroup("chat$id")
                .addAction(Notification.Action.Builder(null, "Reply", reply).addRemoteInput(RemoteInput.Builder("text").setLabel("Reply").setChoices(arrayOf("Yes!", "Give me 10 min")).build()).build())
                .addAction(Notification.Action.Builder(null, "Mark as read", reply).build()).build())
        }
        chat(1, "Sam", 0xFF5865F2.toInt(), "hey", "you still up for the game tonight?")
        chat(2, "Noor", 0xFF2AA876.toInt(), "Landed! See you at 6")
        nm.notify(3, base().setContentTitle("Course schedule posted").setContentText("The winter timetable is now available in your student portal").setCategory(Notification.CATEGORY_EMAIL).setGroup("m1").build())
        nm.notify(4, base().setContentTitle("Your order is on its way").setContentText("Arriving in 12 minutes").setCategory(Notification.CATEGORY_PROGRESS).setProgress(100, 62, false).setGroup("p").build())
        nm.notify(5, base().setContentTitle("Harbour Bank").setContentText("Your sign-in code is 482 913. Don't share it.").setCategory(Notification.CATEGORY_MESSAGE).setGroup("b").build())
        nm.notify(6, base("quiet").setContentTitle("Snow tonight").setContentText("3 to 5 cm after 9 PM").setGroup("w").build())
        nm.notify(7, base().setContentTitle("New follower").setContentText("paper.boats started following you").setCategory(Notification.CATEGORY_SOCIAL).setGroup("s").build())
    }

    /** As a chat app posts them: a bundle with a header, each its own conversation. */
    private fun many(c: Context, n: Int) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("demo", "Demo", NotificationManager.IMPORTANCE_DEFAULT))
        nm.cancelAll()
        nm.notify(100, Notification.Builder(c, "demo").setSmallIcon(R.drawable.ic_tile_overlay).setGroup("tg").setGroupSummary(true).setContentTitle("$n chats").setContentText("Header").build())
        for (i in 1..n) {
            val p = Person.Builder().setName("Chat $i").build()
            nm.notify(100 + i, Notification.Builder(c, "demo").setSmallIcon(R.drawable.ic_tile_overlay).setGroup("tg").setCategory(Notification.CATEGORY_MESSAGE).setWhen(System.currentTimeMillis() - i * 60_000L)
                .setStyle(Notification.MessagingStyle(Person.Builder().setName("Me").build()).addMessage("Message $i", System.currentTimeMillis() - i * 60_000L, p)).build())
        }
        nm.notify(99, Notification.Builder(c, "demo").setSmallIcon(R.drawable.ic_tile_overlay).setCategory(Notification.CATEGORY_MESSAGE).setContentTitle("Stays put").setContentText("Can't be cleared").setGroup("put").build().apply { flags = flags or Notification.FLAG_NO_CLEAR })
    }

    private companion object { var session: MediaSession? = null }
}
