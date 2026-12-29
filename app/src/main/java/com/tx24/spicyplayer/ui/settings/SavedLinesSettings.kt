package com.tx24.spicyplayer.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FormatQuote
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.lyrics.SavedLines
import com.tx24.spicyplayer.quotes.SavedLinesStore
import com.tx24.spicyplayer.ui.components.LocalSettingsQuery
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySearchBar
import com.tx24.spicyplayer.ui.components.SpicySureButton
import com.tx24.spicyplayer.ui.share.CardLine
import com.tx24.spicyplayer.ui.share.shareCard
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Saved lines: the lines kept from Share lyrics or a held line's menu, newest first, each with the
 * song it's from. Copy one, share it as text or as a picture, or remove it. They never leave the
 * phone unless shared.
 */
@Composable
internal fun SavedLinesContent(settings: AppSettings) {
    val context = LocalContext.current
    // Rises with every change, so the page reads the list again.
    var version by remember { mutableIntStateOf(0) }
    val quotes by produceState<List<SavedLines.Quote>?>(null, version) {
        value = withContext(Dispatchers.IO) { SavedLinesStore.get(context).all }
    }
    val list = quotes ?: return
    // The settings' own search looks through all of them, and brings its own field.
    val searchingSettings = LocalSettingsQuery.current.isNotBlank()
    var query by remember { mutableStateOf("") }
    var shown by remember { mutableIntStateOf(PAGE) }
    if (list.isEmpty()) {
        SettingRow(
            label = "No lines saved yet",
            description = "Hold a line on the lyrics screen and choose Keep in Saved lines, or pick several in Share lyrics (under More) and tap Keep lines.",
            icon = Icons.Rounded.FormatQuote,
        )
    } else {
        if (list.size >= SEARCH_FROM && !searchingSettings) {
            SpicySearchBar(
                query,
                { query = it; shown = PAGE },
                Modifier.fillMaxWidth().padding(vertical = SpicySpacing.S2),
                placeholder = "Search ${list.size} saved lines…",
            )
        }
        val found = remember(list, query) { if (query.isBlank()) list else list.filter { it.matches(query) } }
        if (found.isEmpty()) SettingRow(label = "Nothing found", description = "None of your saved lines, or their songs and artists, has that.", icon = Icons.Rounded.FormatQuote)
        val dates = remember { DateFormat.getDateInstance(DateFormat.MEDIUM) }
        found.take(if (searchingSettings) found.size else shown).forEach { quote ->
            QuoteRow(quote, dates.format(Date(quote.savedAtMs)), settings) {
                SavedLinesStore.remove(context, quote.id)
                version++
            }
        }
        if (found.size > shown && !searchingSettings) SpicyButton("Show more", onClick = { shown += PAGE }, modifier = Modifier.fillMaxWidth())
    }
    SettingsSection("All of them") {
        KeepACopyRow(
            description = "Saves your lines as a file, for a new phone. Settings backups don't have them. Bringing a copy back adds what's missing here.",
            fileName = "spicy-lyrics-saved-lines.json",
            hasContent = list.isNotEmpty(),
            read = { SavedLinesStore.get(context).toJson() },
            restore = { SavedLinesStore.restore(context, it) },
            refused = "That file isn't a copy of saved lines",
            onRestored = { version++ },
        )
        if (list.isNotEmpty()) {
            SettingRow(
                label = "Remove every saved line",
                description = "${list.size} saved. This can't be undone.",
                icon = Icons.Rounded.DeleteSweep,
            ) {
                SpicySureButton("Remove all", onSure = {
                    SavedLinesStore.clear(context)
                    version++
                })
            }
        }
    }
}

@Composable
private fun QuoteRow(quote: SavedLines.Quote, date: String, settings: AppSettings, onRemove: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    SettingRow(
        label = quote.lines.joinToString("\n"),
        description = "${quote.title} — ${quote.artist} · $date",
        stacked = true,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            SpicyButton("Copy", onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    ?.setPrimaryClip(ClipData.newPlainText("Lyrics", quote.asText()))
                Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
            })
            SpicyButton("Share", onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, quote.asText())
                }
                runCatching { context.startActivity(Intent.createChooser(send, "Share lyrics").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            })
            // The card as it was last set up in Share lyrics.
            SpicyButton("Picture", onClick = {
                scope.launch {
                    val shared = shareCard(context, settings, quote.lines.map { CardLine(it) }, quote.title, quote.artist, cover = null)
                    if (!shared) Toast.makeText(context, "Couldn't make the picture", Toast.LENGTH_SHORT).show()
                }
            })
            SpicyButton("Remove", onClick = onRemove)
        }
    }
}

/** How many saved lines show before "Show more", and how many it takes for a search field. */
private const val PAGE = 30
private const val SEARCH_FROM = 6
