package com.tx24.spicyplayer.ui.share

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.lyrics.TimedLine
import com.tx24.spicyplayer.lyrics.spicy.canvas.HeldLine
import com.tx24.spicyplayer.lyrics.spicy.models.LineRole
import com.tx24.spicyplayer.lyrics.spicy.models.LyricsType
import com.tx24.spicyplayer.quotes.SavedLinesStore
import com.tx24.spicyplayer.ui.components.SpicyButtonStyle
import com.tx24.spicyplayer.ui.components.SpicyModal
import com.tx24.spicyplayer.ui.components.SpicyModalButton
import com.tx24.spicyplayer.ui.components.SpicyModalGap
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.LyricsFont
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyRadii
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.ui.theme.SpicyType
import dev.chrisbanes.haze.HazeState
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Share lyrics: the song's lines to pick from (the one being sung picked when it opens), a
 * preview of the card they make ([LyricsCard]) with the looks and shapes it can take, and buttons
 * to keep the lines, copy them as text, save the card to the gallery or share it as a picture
 * through the system's share sheet.
 */
@Composable
internal fun ShareLyricsModal(
    visible: Boolean,
    lyrics: LyricsState.Ready?,
    title: String,
    artist: String,
    cover: Bitmap?,
    settings: AppSettings,
    /** The translation on screen, a text for each of the lyrics' lines; null without one. */
    translated: List<String?>?,
    /** The lyric clock, to pick the line being sung. */
    positionMs: () -> Long,
    backdrop: HazeState?,
    onDismiss: () -> Unit,
    /** The line to open on; null opens on the one being sung. */
    startOn: HeldLine? = null,
) {
    // Kept through the closing animation.
    var shown by remember { mutableStateOf(lyrics) }
    if (visible && lyrics != null) shown = lyrics
    SpicyModal(visible = visible && shown != null, onDismissRequest = onDismiss, backdrop = backdrop, title = "Share lyrics") {
        val current = shown ?: return@SpicyModal
        ShareLyricsBody(current, visible, title, artist, cover, settings, translated, positionMs, onDismiss, startOn)
    }
}

@Composable
private fun ShareLyricsBody(
    lyrics: LyricsState.Ready,
    open: Boolean,
    title: String,
    artist: String,
    cover: Bitmap?,
    settings: AppSettings,
    translated: List<String?>?,
    positionMs: () -> Long,
    onDismiss: () -> Unit,
    startOn: HeldLine?,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val lines = remember(lyrics, translated) { shareableLines(lyrics, translated) }
    val picked = remember(lyrics) { mutableStateListOf<Int>() }
    val list = rememberLazyListState()
    // Opening picks the line asked for, or the one being sung (the first, for lyrics without timing), and shows it.
    LaunchedEffect(lyrics, open) {
        if (!open || lines.isEmpty()) return@LaunchedEffect
        val now = startOn?.sung?.first ?: positionMs()
        val at = if (lyrics.lyricsType == LyricsType.Static) lines.indexOfFirst { it.text == startOn?.text }.coerceAtLeast(0)
            else lines.indexOfLast { it.startMs <= now }.coerceAtLeast(0)
        picked.clear()
        picked += at
        list.scrollToItem((at - 1).coerceAtLeast(0))
    }
    val chosen = picked.sorted().mapNotNull(lines::getOrNull)
    val texts = chosen.map { it.text }
    val onCard = chosen.map { CardLine(it.text, it.translation.takeIf { settings.cardTranslation }) }
    val ownFont = settings.lyricsFont != LyricsFont.Default
    val fonts by produceState<CardFonts?>(null, settings.lyricsFont, settings.customFontFile, settings.galleryFont, settings.lyricsWeight, settings.cardOwnFont) {
        value = withContext(Dispatchers.IO) { runCatching { CardFonts.of(context, settings, own = settings.cardOwnFont) }.getOrDefault(CardFonts.System) }
    }
    val style = fonts?.let { CardStyle(settings.cardLook, settings.cardShape, settings.cardCentered, settings.cardSigned, it) }
    // A small preview, redrawn a moment after the picks settle.
    val preview by produceState<ImageBitmap?>(
        null, onCard, cover, title, artist, fonts, settings.cardLook, settings.cardShape, settings.cardCentered, settings.cardSigned,
    ) {
        if (onCard.isEmpty() || style == null) { value = null; return@produceState }
        delay(PREVIEW_SETTLE_MS)
        value = withContext(Dispatchers.Default) {
            runCatching { LyricsCard.render(onCard, title, artist, cover, style, PREVIEW_SCALE).asImageBitmap() }.getOrNull()
        }
    }
    /** Draws the card at full size and hands it to [then], off the main thread; false when that didn't work. */
    suspend fun withCard(then: (Bitmap) -> Boolean): Boolean = withContext(Dispatchers.IO) {
        style != null && runCatching {
            val card = LyricsCard.render(onCard, title, artist, cover, style)
            then(card).also { card.recycle() }
        }.getOrDefault(false)
    }
    Column(verticalArrangement = Arrangement.spacedBy(SpicySpacing.S3)) {
        Box(Modifier.fillMaxWidth().height(PREVIEW_HEIGHT), contentAlignment = Alignment.Center) {
            val shape = RoundedCornerShape(SpicyRadii.Md)
            val proportions = settings.cardShape.width / settings.cardShape.height.toFloat()
            Box(
                Modifier
                    .aspectRatio(proportions, matchHeightConstraintsFirst = proportions < 1.2f)
                    .clip(shape)
                    .background(SpicyColors.TintBg)
                    .border(1.dp, SpicyColors.Hairline, shape),
            ) {
                preview?.let { Image(it, contentDescription = "Card preview", contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize()) }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            Chips {
                CardLook.entries.forEach { look -> Chip(look.label, settings.cardLook == look) { settings.cardLook = look } }
            }
            Chips {
                CardShape.entries.forEach { shape -> Chip(shape.label, settings.cardShape == shape) { settings.cardShape = shape } }
            }
            Chips {
                Chip("Centred", settings.cardCentered, Role.Checkbox) { settings.cardCentered = !settings.cardCentered }
                if (lines.any { it.translation != null }) {
                    Chip("Translation", settings.cardTranslation, Role.Checkbox) { settings.cardTranslation = !settings.cardTranslation }
                }
                if (ownFont) Chip("My lyrics font", settings.cardOwnFont, Role.Checkbox) { settings.cardOwnFont = !settings.cardOwnFont }
                Chip("App name", settings.cardSigned, Role.Checkbox) { settings.cardSigned = !settings.cardSigned }
            }
        }
        Text(
            if (picked.size >= LyricsCard.MAX_LINES) "Up to ${LyricsCard.MAX_LINES} lines fit on a card." else "Tap the lines to share.",
            style = SpicyType.Caption.copy(color = SpicyColors.TextSecondary),
        )
        LazyColumn(
            Modifier.fillMaxWidth().heightIn(max = LIST_MAX_HEIGHT),
            state = list,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            itemsIndexed(lines) { index, line ->
                val selected = index in picked
                LineRow(line.text, selected) {
                    when {
                        selected -> picked.remove(index)
                        picked.size < LyricsCard.MAX_LINES -> picked += index
                    }
                }
            }
        }
    }
    SpicyModalGap()
    Column(verticalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
        Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            // Kept in Settings → Saved lines.
            SpicyModalButton("Keep lines", {
                if (chosen.isEmpty()) return@SpicyModalButton
                scope.launch {
                    val kept = withContext(Dispatchers.IO) { SavedLinesStore.add(context, texts, title, artist) }
                    Toast.makeText(context, if (kept != null) "Kept in Saved lines" else "Couldn't keep the lines", Toast.LENGTH_SHORT).show()
                    onDismiss()
                }
            }, Modifier.weight(1f))
            SpicyModalButton("Copy text", {
                if (chosen.isEmpty()) return@SpicyModalButton
                copyLines(context, onCard.flatMap { listOfNotNull(it.text, it.translation) }, title, artist)
                onDismiss()
            }, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            if (PictureSaver.available) {
                SpicyModalButton("Save picture", {
                    if (chosen.isEmpty()) return@SpicyModalButton
                    scope.launch {
                        val saved = withCard { PictureSaver.save(context, it, pictureName(title, artist)) }
                        Toast.makeText(context, if (saved) "Saved to your pictures" else "Couldn't save the picture", Toast.LENGTH_SHORT).show()
                        if (saved) onDismiss()
                    }
                }, Modifier.weight(1f))
            }
            SpicyModalButton("Share", {
                if (chosen.isEmpty()) return@SpicyModalButton
                scope.launch {
                    var uri: Uri? = null
                    if (!withCard { uri = saveCard(context, it); true }) {
                        Toast.makeText(context, "Couldn't make the card", Toast.LENGTH_SHORT).show()
                        return@launch
                    }
                    sendCard(context, uri, "$title — $artist")
                    onDismiss()
                }
            }, Modifier.weight(1f), style = SpicyButtonStyle.Primary)
        }
    }
}

/** Opens the system's share sheet for the card at [uri], with [text] for apps that take words too. */
private fun sendCard(context: Context, uri: Uri?, text: String) {
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "image/png"
        putExtra(Intent.EXTRA_STREAM, uri)
        putExtra(Intent.EXTRA_TEXT, text)
        clipData = ClipData.newRawUri(null, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}

/** Shares [lines] as a card in the style last picked for lyrics; false when it couldn't be made. */
internal suspend fun shareCard(context: Context, settings: AppSettings, lines: List<CardLine>, title: String, detail: String, cover: Bitmap?): Boolean {
    val uri = withContext(Dispatchers.IO) {
        runCatching {
            val style = CardStyle(settings.cardLook, settings.cardShape, settings.cardCentered, settings.cardSigned, CardFonts.of(context, settings, own = settings.cardOwnFont))
            val card = LyricsCard.render(lines, title, detail, cover, style)
            saveCard(context, card).also { card.recycle() }
        }.getOrNull()
    } ?: return false
    sendCard(context, uri, "$title — $detail")
    return true
}

/** A row of [Chip]s, scrolling sideways when they don't fit. */
@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun Chip(label: String, selected: Boolean, role: Role = Role.RadioButton, onClick: () -> Unit) {
    Text(
        label,
        style = SpicyType.Caption.copy(
            color = if (selected) SpicyColors.TextOnFill else SpicyColors.TextSecondary,
            fontWeight = FontWeight.SemiBold,
        ),
        maxLines = 1,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) SpicyColors.Accent else SpicyColors.TintBg)
            .border(1.dp, if (selected) Color.Transparent else SpicyColors.Hairline, CircleShape)
            .selectable(selected, role = role, onClick = onClick)
            .padding(horizontal = SpicySpacing.S3, vertical = 8.dp),
    )
}

@Composable
private fun LineRow(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(SpicyRadii.Sm)
    Text(
        text,
        style = SpicyType.Body.copy(
            color = if (selected) SpicyColors.TextPrimary else SpicyColors.TextSecondary,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) SpicyColors.TintBg else Color.Transparent)
            .border(1.dp, if (selected) SpicyColors.HairlineStrong else Color.Transparent, shape)
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = SpicySpacing.S3, vertical = 8.dp),
    )
}

/** A line to pick: its text, when it's sung, and what it means where that's known. */
internal class ShareLine(val text: String, val startMs: Long, val translation: String?)

/** The lyrics' lead lines with words in them, as text, each with its translation: the one on screen, or the source's own. */
internal fun shareableLines(lyrics: LyricsState.Ready, translated: List<String?>?): List<ShareLine> {
    val shown = translated?.takeIf { it.size == lyrics.lines.size }
    return lyrics.lines.mapIndexedNotNull { i, line ->
        if (line.role != LineRole.LEAD) return@mapIndexedNotNull null
        val text = lineText(line).ifBlank { return@mapIndexedNotNull null }
        ShareLine(text, line.startMs, (shown?.get(i) ?: line.translation)?.trim()?.takeIf { it.isNotEmpty() && it != text })
    }
}

internal fun lineText(line: TimedLine): String =
    line.words.joinToString("") { word -> if (word.attached) word.text else " " + word.text }
        .trim()
        .replace(Regex("\\s+"), " ")

private fun copyLines(context: Context, lines: List<String>, title: String, artist: String) {
    val text = lines.joinToString("\n") + "\n\n— $title · $artist"
    val clipboard = context.getSystemService(ClipboardManager::class.java) ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText("Lyrics", text))
    // Android 13 and later confirm a copy themselves.
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        Toast.makeText(context, "Lyrics copied", Toast.LENGTH_SHORT).show()
    }
}

/** Writes [card] where the share sheet can read it (the last few only), and returns its address. */
private fun saveCard(context: Context, card: Bitmap): android.net.Uri {
    val folder = File(context.cacheDir, SHARE_FOLDER).apply { mkdirs() }
    folder.listFiles()?.sortedByDescending { it.lastModified() }?.drop(KEEP_CARDS - 1)?.forEach { it.delete() }
    val file = File(folder, "lyrics-${System.currentTimeMillis()}.png")
    file.outputStream().use { card.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

/** A file name for a card of [title] by [artist], without what file systems won't take. */
internal fun pictureName(title: String, artist: String): String =
    "$artist - $title lyrics".map { if (it in "\\/:*?\"<>|" || it.isISOControl()) ' ' else it }.joinToString("")
        .replace(Regex("\\s+"), " ").trim(' ', '.', '-').take(80).ifEmpty { "Lyrics" }

private const val SHARE_FOLDER = "shared"
private const val KEEP_CARDS = 3
private const val PREVIEW_SCALE = 0.32f
private const val PREVIEW_SETTLE_MS = 120L
private val PREVIEW_HEIGHT = 180.dp
private val LIST_MAX_HEIGHT = 192.dp
