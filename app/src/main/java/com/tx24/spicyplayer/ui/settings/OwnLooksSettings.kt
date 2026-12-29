package com.tx24.spicyplayer.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.SpicySureButton
import com.tx24.spicyplayer.ui.components.SpicyTextField
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.ui.settings.OwnLooks.isOn
import com.tx24.spicyplayer.ui.theme.SpicySpacing

/** What the last tap on the page changed, to take back. */
private class Before(val said: String, val looks: String, val choices: Map<String, Any>)

/** Lyrics → Your looks: how the lyrics screen looks now, kept under a name to go back to or send on. */
@Composable
internal fun OwnLooksContent(settings: AppSettings) {
    val context = LocalContext.current
    val clipboard = remember { context.getSystemService(ClipboardManager::class.java) }
    val looks = remember(settings.savedLooks) { settings.ownLooks }
    // Rises as a look goes on, to compare them again.
    var changes by remember { mutableIntStateOf(0) }
    val now = remember(changes) { settings.lookChoices() }
    var before by remember { mutableStateOf<Before?>(null) }
    fun change(said: String, act: () -> Unit) {
        before = Before(said, settings.savedLooks, settings.lookChoices())
        act()
        changes++
    }
    fun keep(look: OwnLook) { settings.savedLooks = OwnLooks.write(OwnLooks.keep(looks, look)) }
    val wanted = OwnLooks.freeName(looks, "My look")

    var name by remember { mutableStateOf("") }
    val full = looks.size >= OwnLooks.MAX
    SettingRow(
        label = "Keep this look",
        description = if (full) "You have ${OwnLooks.MAX} looks, as many as there's room for. Remove one, or type the name of the one to replace."
            else "The lyrics, the background and the cover as they are now. A name you already use is replaced.",
        icon = Icons.Rounded.BookmarkAdd,
        stacked = true,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            val said = OwnLooks.tidyName(name).ifEmpty { wanted }
            SpicyTextField(name, { name = it }, placeholder = wanted, modifier = Modifier.weight(1f))
            SpicyButton("Save", enabled = OwnLooks.fits(looks, said), onClick = {
                change("Saved $said.") { keep(OwnLook(said, settings.lookChoices())) }
                name = ""
            })
        }
    }
    SettingRow(
        label = "Undo",
        description = before?.said ?: "Takes back the last thing you did here.",
        icon = Icons.AutoMirrored.Rounded.Undo,
        enabled = before != null,
    ) {
        SpicyButton("Undo", enabled = before != null, onClick = {
            before?.let {
                settings.savedLooks = it.looks
                settings.applyLook(it.choices)
            }
            before = null
            changes++
        })
    }
    SettingsSection("Your looks") {
        if (looks.isEmpty()) SettingRow(
            label = "None yet",
            description = "Set the screen up the way you like it and save it above. You can keep ${OwnLooks.MAX}.",
            icon = Icons.Rounded.AutoAwesome,
        )
        looks.forEach { look ->
            SettingRow(
                label = look.name,
                description = (if (look.isOn(now)) "On now. " else "") + OwnLooks.summary(look.choices),
                stacked = true,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
                    SpicyButton("Use", enabled = !look.isOn(now), onClick = {
                        change("Put on ${look.name}.") { settings.applyLook(look.choices) }
                    })
                    SpicyButton("Update", enabled = !look.isOn(now), onClick = {
                        change("${look.name} is now the look you have on.") { keep(look.copy(choices = settings.lookChoices())) }
                    })
                    SpicyButton("Copy", onClick = {
                        clipboard?.setPrimaryClip(ClipData.newPlainText("Look", OwnLooks.toText(look)))
                        Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                    })
                    SpicyButton("Remove", onClick = {
                        change("Removed ${look.name}.") { settings.savedLooks = OwnLooks.write(looks - look) }
                    })
                }
            }
        }
        var wrong by remember { mutableStateOf(false) }
        SettingRow(
            label = "Paste a look",
            enabled = !full,
            description = if (wrong) "What's copied isn't a look." else "Copy turns a look into a line of text to send to someone, and Paste puts one sent to you on. Your photo, your font file and videos aren't in it.",
            icon = Icons.Rounded.ContentPaste,
        ) {
            SpicyButton("Paste", enabled = !full, onClick = {
                val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                val sent = OwnLooks.fromText(text)
                wrong = sent == null
                if (sent != null) {
                    val look = sent.copy(name = OwnLooks.freeName(looks, sent.name))
                    change("Added ${look.name} and put it on.") {
                        keep(look)
                        settings.applyLook(look.choices)
                    }
                }
            })
        }
    }
    ToggleRow(
        label = "A new look for each song",
        checked = settings.lookPerSong && looks.size > 1,
        onCheckedChange = { on ->
            // What's on now would be gone at the next song.
            if (on && !full && looks.none { it.isOn(now) }) change("Saved $wanted.") { keep(OwnLook(wanted, settings.lookChoices())) }
            settings.lookPerSong = on
        },
        description = if (looks.size > 1) "While the lyrics are open, each song gets the next of your looks. Changes you don't save are gone at the next song."
            else "Keep two or more looks to use this.",
        icon = Icons.Rounded.Shuffle,
        enabled = looks.size > 1,
        searchDescription = "Shuffle looks, change the look with every song.",
    )
    SettingRow(
        label = "Back to how it came",
        description = "Every setting that's part of a look, as in a new install. Looks you keep stay.",
        icon = Icons.Rounded.RestartAlt,
        searchDescription = "Reset the look, restore the defaults.",
    ) {
        SpicySureButton("Reset", onSure = { change("Everything about the look was reset.") { settings.applyLook(emptyMap()) } })
    }
}

/** What the Your looks page holds, for its row. */
internal fun ownLooksSummary(settings: AppSettings): String {
    val looks = settings.ownLooks
    return if (looks.isEmpty()) "Keep how the lyrics screen looks, and switch between looks" else looks.joinToString(" · ") { it.name }
}

/** Quick settings: a switch between the user's own looks, once there are any. */
@Composable
internal fun OwnLookRow(settings: AppSettings) {
    val looks = remember(settings.savedLooks) { settings.ownLooks }
    if (looks.isEmpty()) return
    var changes by remember { mutableIntStateOf(0) }
    val on = remember(looks, changes) { settings.lookChoices().let { now -> looks.firstOrNull { it.isOn(now) } } }
    SettingRow(
        label = "Look",
        description = "One of yours, from Settings → Lyrics → Your looks.",
        icon = Icons.Rounded.AutoAwesome,
    ) {
        SpicySelect(
            value = on?.name ?: "Choose…",
            options = looks.map { it.name },
            onChange = { name ->
                looks.firstOrNull { it.name == name }?.let { settings.applyLook(it.choices) }
                changes++
            },
        )
    }
}

/** Puts the next of the user's looks on as [song] changes, if they want that. [song] is null with nothing playing. */
@Composable
internal fun LookPerSong(settings: AppSettings, song: String?) {
    var last by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(song) {
        if (song == null) return@LaunchedEffect
        val changed = last != null && last != song
        last = song
        if (!changed || !settings.lookPerSong) return@LaunchedEffect
        OwnLooks.next(settings.ownLooks, settings.lookChoices())?.let { settings.applyLook(it.choices) }
    }
}

/**
 * Downloads the gallery font the settings ask for when this phone hasn't got it, as after a look or
 * a backup from another phone. Until it's here the app's own font stands in.
 */
@Composable
internal fun MissingFont(settings: AppSettings) {
    val context = LocalContext.current
    val font = settings.galleryFont.takeIf { settings.lyricsFont == LyricsFont.Gallery }
    val first = remember { font }
    LaunchedEffect(font) {
        val entry = font?.let(FontGallery::entry) ?: return@LaunchedEffect
        if (FontGallery.isDownloaded(context, entry.id)) return@LaunchedEffect
        if (FontGallery.download(context, entry)) FontGallery.arrivals++
        // Said as the font is asked for, not every time the app opens without a connection.
        else if (font != first) Toast.makeText(context, "Couldn't download ${entry.name}", Toast.LENGTH_SHORT).show()
    }
}
