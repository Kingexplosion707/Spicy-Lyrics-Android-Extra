package com.tx24.spicyplayer

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.tx24.spicyplayer.nearby.NearbyService
import com.tx24.spicyplayer.nearby.NearbyStartActivity
import com.tx24.spicyplayer.ui.settings.AppIcon
import com.tx24.spicyplayer.ui.settings.SettingsPage
import com.tx24.spicyplayer.ui.settings.SettingsRequest
import kotlin.concurrent.thread

/**
 * What holding the app's icon on the home screen offers: looking up any song's lyrics, the lyrics
 * for music nearby, the lines kept and the listening stats. From Android 8 on.
 */
internal object AppShortcuts {
    private const val ACTION_OPEN = "com.tx24.spicyplayer.OPEN"
    private const val EXTRA_WHAT = "what"
    private const val SEARCH = "search"
    private const val NEARBY = "nearby"

    /**
     * Offers them on the launcher entry shown now: the entry they were made for takes them with it
     * when another icon is picked. On a thread of its own, as it asks the system a few things.
     */
    fun publish(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val app = context.applicationContext
        // Refused while the phone hasn't been unlocked since it started: the next start offers them.
        thread(name = "shortcuts") { runCatching { offer(app) } }
    }

    private fun offer(app: Context) {
        val entry = AppIcon.shown(app).component(app)
        val wanted = listOfNotNull(
            shortcut(app, entry, SEARCH, R.string.shortcut_search, R.mipmap.shortcut_search, open(app, SEARCH)),
            if (!NearbyService.available) null else shortcut(
                app, entry, NEARBY, R.string.shortcut_nearby, R.mipmap.shortcut_nearby,
                NearbyStartActivity.intent(app, showLyrics = true).setAction(Intent.ACTION_VIEW),
            ),
            page(app, entry, SettingsPage.SavedLines, R.string.shortcut_saved, R.mipmap.shortcut_saved),
            page(app, entry, SettingsPage.Stats, R.string.shortcut_stats, R.mipmap.shortcut_stats),
        )
        fun what(shortcuts: List<ShortcutInfoCompat>) = shortcuts.map { Triple(it.id, it.shortLabel.toString(), it.activity) }.toSet()
        if (what(ShortcutManagerCompat.getDynamicShortcuts(app)) != what(wanted)) ShortcutManagerCompat.setDynamicShortcuts(app, wanted)
    }

    private fun page(context: Context, entry: ComponentName, page: SettingsPage, @StringRes label: Int, @DrawableRes icon: Int) =
        shortcut(context, entry, page.name, label, icon, open(context, page.name))

    private fun shortcut(context: Context, entry: ComponentName, id: String, @StringRes label: Int, @DrawableRes icon: Int, intent: Intent) =
        ShortcutInfoCompat.Builder(context, id)
            .setShortLabel(context.getString(label))
            .setIcon(IconCompat.createWithResource(context, icon))
            .setActivity(entry)
            .setIntent(intent)
            .build()

    private fun open(context: Context, what: String) =
        Intent(context, LyricsActivity::class.java).setAction(ACTION_OPEN).putExtra(EXTRA_WHAT, what)

    /** Opens what the shortcut that sent [intent] is for; any other intent is left alone. */
    fun handle(intent: Intent?) {
        // Brought back from the recent apps, a screen gets the intent it was first opened with again.
        if (intent?.action != ACTION_OPEN || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
        val what = intent.getStringExtra(EXTRA_WHAT)
        if (what == SEARCH) SettingsRequest.lyricsSearch.value = true
        else SettingsPage.entries.firstOrNull { it.name == what }?.let { SettingsRequest.page.value = it }
    }
}
