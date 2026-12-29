package com.tx24.spicyplayer.ui.settings

import androidx.compose.material.icons.rounded.AdsClick
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.HourglassBottom
import androidx.compose.material.icons.rounded.Pinch
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import android.content.ClipData
import android.content.ClipboardManager
import android.media.AudioManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessLow
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.Cyclone
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Panorama
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.VerticalAlignCenter
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.ui.components.Searchable
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.controls.LyricsKey
import com.tx24.spicyplayer.ui.theme.SpicyColors
import com.tx24.spicyplayer.ui.theme.SpicyRadii
import com.tx24.spicyplayer.ui.theme.SpicyType
import com.tx24.spicyplayer.lyrics.LetterCase
import com.tx24.spicyplayer.lyrics.LyricsExport
import com.tx24.spicyplayer.lyrics.StrongWords
import android.content.Intent
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.TravelExplore
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import com.tx24.spicyplayer.ui.theme.SpicySpacing
import com.tx24.spicyplayer.lyrics.SongLinks
import com.tx24.spicyplayer.lyrics.LyricsState
import com.tx24.spicyplayer.overlay.OverlayColor
import com.tx24.spicyplayer.playback.ExternalPlaybackViewModel
import com.tx24.spicyplayer.playback.PlayerUiState
import com.tx24.spicyplayer.ui.background.BackgroundPhoto
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.SpicyTextField
import com.tx24.spicyplayer.ui.components.ToggleRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.material.icons.rounded.Bookmarks

/** A look: several lyric settings set together, as a place to start from. */
internal enum class LyricsLook(val label: String) {
    Choose("Choose…"),
    Spicy("Spicy Lyrics"),
    AppleMusic("Apple Music"),
    Karaoke("Karaoke"),
    Soft("Soft"),
    Neon("Neon"),
    Quiet("Quiet");

    fun apply(settings: AppSettings) {
        if (this == Choose) return
        // Every look starts from the same plain page.
        settings.rendererStyle = if (this == AppleMusic || this == Quiet) RendererStyle.Bloom else RendererStyle.Spring
        settings.minimalLyricsMode = false
        settings.lyricsCentered = this == Karaoke
        settings.lyricsWeight = when (this) {
            Karaoke -> LyricsWeight.ExtraBold
            Soft -> LyricsWeight.Medium
            Quiet -> LyricsWeight.SemiBold
            else -> LyricsWeight.Bold
        }
        settings.lineSpacing = when (this) {
            Karaoke -> 130
            Soft -> 120
            else -> 100
        }
        settings.otherLinesBrightness = when (this) {
            Karaoke -> 70
            Neon -> 60
            Quiet -> 80
            else -> 100
        }
        settings.glow = this != Quiet
        settings.glowStrength = when (this) {
            Karaoke -> 200
            Neon -> 300
            Soft -> 75
            else -> 100
        }
        settings.lyricsColor = when (this) {
            Neon -> OverlayColor.Candy
            Soft -> OverlayColor.SongFade
            else -> OverlayColor.White
        }
    }
}

/** Lyrics: a look to start from, above the settings it sets. */
@Composable
internal fun LyricsLookRow(settings: AppSettings) {
    val own = remember(settings.savedLooks) { settings.ownLooks }
    SettingRow(
        label = "Look",
        description = "Sets the style, weight, spacing, alignment, glow and colour together. Change any of them afterwards.",
        icon = Icons.Rounded.AutoAwesome,
    ) {
        SpicySelect(
            value = LyricsLook.Choose.name,
            options = LyricsLook.entries.map { it.name } + own.map { OWN_LOOK + it.name },
            labels = LyricsLook.entries.map { it.label } + own.map { it.name },
            onChange = { choice ->
                val mine = own.firstOrNull { OWN_LOOK + it.name == choice }
                if (mine != null) settings.applyLook(mine.choices) else LyricsLook.valueOf(choice).apply(settings)
            },
        )
    }
    SubPageCard { SubPageRow(SettingsPage.Looks, Icons.Rounded.Bookmarks, ownLooksSummary(settings)) }
}

/** Tells a look of the user's own from a ready-made one in the menu. */
private const val OWN_LOOK = "own:"

/** Lyrics → Text: how heavy the lines are, how far apart, and where they sit. */
@Composable
internal fun LyricsTypeRows(settings: AppSettings) {
    SettingRow(
        label = "Lyrics weight",
        description = "How heavy the lines are drawn. A font without the weight draws its nearest.",
        icon = Icons.Rounded.FormatSize,
    ) {
        SpicySelect(
            value = settings.lyricsWeight.name,
            options = LyricsWeight.entries.map { it.name },
            labels = LyricsWeight.entries.map { it.label },
            onChange = { settings.lyricsWeight = LyricsWeight.valueOf(it) },
        )
    }
    SettingRow(
        label = "Line spacing",
        description = "The gap between one line and the next.",
        icon = Icons.Rounded.Height,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.lineSpacing,
            range = 50..250,
            step = 10,
            onValueChange = { settings.lineSpacing = it },
            default = 100,
            unit = "%",
        )
    }
    ToggleRow(
        label = "Centre the lyrics",
        checked = settings.lyricsCentered,
        onCheckedChange = { settings.lyricsCentered = it },
        description = "Lines sit in the middle instead of at the edge. A duet keeps its two sides.",
        icon = Icons.Rounded.VerticalAlignCenter,
    )
}

/** What the Words page has set, for its row. */
internal fun wordingSummary(settings: AppSettings): String = listOfNotNull(
    settings.letterCase.takeIf { it != LetterCase.AsWritten }?.label,
    "strong language hidden".takeIf { settings.strongWords != StrongWords.Shown },
    "tidy line ends".takeIf { settings.tidyLineEnds },
    "countdown in breaks".takeIf { settings.breakCountdown },
).joinToString(" · ").ifEmpty { "Letter case, strong language, line ends and breaks" }.replaceFirstChar { it.uppercase() }

/** Lyrics → Words: how the words are written, everywhere the lyrics show. */
@Composable
internal fun LyricsWordingContent(settings: AppSettings) {
    SettingRow(
        label = "Letter case",
        description = "Every word in small letters or in capitals, everywhere the lyrics show.",
        icon = Icons.Rounded.TextFields,
        searchDescription = "Lowercase, uppercase, all caps, small letters, capitals.",
    ) {
        SpicySelect(
            value = settings.letterCase.name,
            options = LetterCase.entries.map { it.name },
            labels = LetterCase.entries.map { it.label },
            onChange = { settings.letterCase = LetterCase.valueOf(it) },
        )
    }
    SettingRow(
        label = "Strong language",
        description = "Swear words as f••• or ••••. They're looked up in a list of common ones, so a rare one can slip through.",
        icon = Icons.Rounded.VisibilityOff,
        searchDescription = "Hide or censor explicit lyrics, profanity, swear words, curse words, bad language. Clean, family friendly.",
    ) {
        SpicySelect(
            value = settings.strongWords.name,
            options = StrongWords.entries.map { it.name },
            labels = StrongWords.entries.map { it.label },
            onChange = { settings.strongWords = StrongWords.valueOf(it) },
        )
    }
    if (settings.strongWords != StrongWords.Shown) {
        var words by remember(settings.hiddenWords) { mutableStateOf(settings.hiddenWords) }
        SettingRow(
            label = "More words to hide",
            description = "Yours, with commas between them. End one with * to hide every word that starts with it.",
            icon = Icons.Rounded.Edit,
            stacked = true,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
                SpicyTextField(words, { words = it }, placeholder = "damn, hell, drink*", modifier = Modifier.weight(1f))
                SpicyButton("Use", onClick = { settings.hiddenWords = words.trim() }, enabled = words.trim() != settings.hiddenWords)
            }
        }
    }
    ToggleRow(
        label = "Tidy line ends",
        checked = settings.tidyLineEnds,
        onCheckedChange = { settings.tidyLineEnds = it },
        description = "Leaves out the commas and full stops at the ends of lines.",
        icon = Icons.Rounded.AutoFixHigh,
        searchDescription = "Remove punctuation at the end of a line.",
    )
    ToggleRow(
        label = "Countdown in breaks",
        checked = settings.breakCountdown,
        onCheckedChange = { settings.breakCountdown = it },
        description = "The time left beside the dots of an instrumental break, from five seconds up.",
        icon = Icons.Rounded.Timer,
        searchDescription = "Seconds until the next line, interlude, instrumental timer.",
    )
}

/** Lyrics → Effects: the custom colour's picker, and how bright the other lines are. */
@Composable
internal fun LyricsInkRows(settings: AppSettings) {
    if (settings.lyricsColor == OverlayColor.Custom) {
        SettingRow(
            label = "Custom lyrics colour",
            description = "Pick one, or type a hex colour like #FFD166.",
            icon = Icons.Rounded.Palette,
            stacked = true,
        ) {
            CustomColorPicker(settings.customLyricsColor, LyricColorPresets) { settings.customLyricsColor = it }
        }
    }
    SettingRow(
        label = "Other lines",
        description = "How bright the lines not being sung are.",
        icon = Icons.Rounded.Visibility,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.otherLinesBrightness,
            range = 40..190,
            step = 10,
            onValueChange = { settings.otherLinesBrightness = it },
            default = 100,
            unit = "%",
        )
    }
}

private val LyricColorPresets = listOf("#FFFFFF", "#FFD166", "#FF8FAB", "#9BF6FF", "#CAFFBF", "#BDB2FF", "#FFADAD")

/** Lyrics → Fonts: the gallery's fonts, each downloaded when first picked. */
@Composable
internal fun FontGalleryContent(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf<String?>(null) }
    // Rises with each download, so the rows look at the files again.
    var downloads by remember { mutableIntStateOf(0) }
    SettingRow(
        label = "Font gallery",
        description = "Free fonts from Google Fonts, downloaded from its GitHub repository when you pick one.",
        icon = Icons.Rounded.FontDownload,
    ) {
        if (settings.lyricsFont == LyricsFont.Gallery) SpicyButton("Use the default", onClick = { settings.lyricsFont = LyricsFont.Default })
    }
    for (entry in FontGallery.entries) {
        val downloaded = remember(entry.id, downloads) { FontGallery.isDownloaded(context, entry.id) }
        val inUse = settings.lyricsFont == LyricsFont.Gallery && settings.galleryFont == entry.id
        SettingRow(
            label = entry.name,
            description = when {
                failed == entry.id -> "Couldn't download it. Check the connection and try again."
                inUse -> "${entry.kind}. In use."
                downloaded -> "${entry.kind}. Downloaded."
                else -> "${entry.kind}."
            },
        ) {
            SpicyButton(
                when {
                    busy == entry.id -> "Downloading…"
                    inUse -> "In use"
                    downloaded -> "Use"
                    else -> "Download"
                },
                enabled = busy == null && !inUse,
                onClick = {
                    busy = entry.id
                    failed = null
                    scope.launch {
                        val ok = FontGallery.download(context, entry)
                        busy = null
                        if (ok) {
                            downloads++
                            settings.galleryFont = entry.id
                            settings.lyricsFont = LyricsFont.Gallery
                        } else failed = entry.id
                    }
                },
            )
        }
    }
}

/** Background: the Your Photo picture's picker, and the dim over any background. */
@Composable
internal fun BackgroundPhotoRow(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var failed by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) { BackgroundPhoto.save(context, uri, keep = OwnLooks.files(settings.savedLooks)) }
            failed = saved == null
            if (saved != null) settings.backgroundPhoto = saved
        }
    }
    val picked = settings.backgroundPhoto.isNotBlank()
    SettingRow(
        label = "Your photo",
        description = when {
            failed -> "That file isn't a picture Android can read."
            picked -> "Shown behind the lyrics, softened by Background Blur."
            else -> "Pick a picture to show behind the lyrics."
        },
        icon = Icons.Rounded.Panorama,
    ) {
        SpicyButton(if (picked) "Change" else "Choose", onClick = { picker.launch("image/*") })
    }
}

@Composable
internal fun BackgroundDimRow(settings: AppSettings) {
    SettingRow(
        label = "Background dim",
        description = "Darken the background so the lyrics stand out.",
        icon = Icons.Rounded.BrightnessLow,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.backgroundDim,
            range = 0..80,
            step = 5,
            onValueChange = { settings.backgroundDim = it },
            default = 0,
            unit = "%",
        )
    }
}

@Composable
internal fun BackgroundColoursRow(settings: AppSettings) {
    SettingRow(
        label = "Background colours",
        description = "How strong they are: grey at 0%, twice as strong at 200%.",
        icon = Icons.Rounded.ColorLens,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.backgroundColours,
            range = 0..200,
            step = 5,
            onValueChange = { settings.backgroundColours = it },
            default = 100,
            unit = "%",
        )
    }
}

/** How the moving backgrounds move: their speed, and how far the moving cover's colours swirl. */
@Composable
internal fun BackgroundMotionRows(settings: AppSettings) {
    val held = settings.staticBackground || settings.lowPerformance
    SettingRow(
        label = "Background speed",
        description = if (held) "Off while the background is held still." else "How fast the background moves.",
        searchDescription = "How fast the background moves.",
        icon = Icons.Rounded.Speed,
        stacked = true,
        enabled = !held,
    ) {
        SpicyBipolarSlider(
            value = settings.backgroundSpeed,
            range = 25..300,
            step = 25,
            onValueChange = { settings.backgroundSpeed = it },
            default = 100,
            unit = "%",
            enabled = !held,
        )
    }
    // The shader that swirls needs Android 13; before it the cover turns in circles instead.
    if (settings.backgroundType == BackgroundType.Default && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        SettingRow(
            label = "Background swirl",
            description = "How far the cover's colours are carried around. At 0% they stay where they are.",
            icon = Icons.Rounded.Cyclone,
            stacked = true,
        ) {
            SpicyBipolarSlider(
                value = settings.backgroundSwirl,
                range = 0..200,
                step = 10,
                onValueChange = { settings.backgroundSwirl = it },
                default = 100,
                unit = "%",
            )
        }
    }
}

/** This song: the lyrics as text on the clipboard, or as a file. */
@Composable
internal fun LyricsExportRows(state: PlayerUiState, viewModel: ExternalPlaybackViewModel, settings: AppSettings) {
    val ready = state.lyrics as? LyricsState.Ready ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Lyrics with no timing can only be text.
    val timed = ready.lyricsType != com.tx24.spicyplayer.lyrics.spicy.models.LyricsType.Static
    val format = if (timed) settings.exportFormat else LyricsExport.Format.Text
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val ttml = viewModel.shownTtml()
        scope.launch {
            val written = withContext(Dispatchers.IO) {
                runCatching {
                    val text = LyricsExport.file(ready, format, state.title, state.artist, state.album, state.durationMs, ttml)!!
                    context.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) } != null
                }.getOrDefault(false)
            }
            viewModel.showMessage(if (written) "Lyrics saved." else "Couldn't save the lyrics.")
        }
    }
    SettingRow(
        label = "Copy lyrics",
        description = "The whole song's lyrics as plain text.",
        icon = Icons.Rounded.Notes,
    ) {
        SpicyButton("Copy", onClick = {
            context.getSystemService(ClipboardManager::class.java)
                ?.setPrimaryClip(ClipData.newPlainText("Lyrics", LyricsExport.plainText(ready.lines)))
            viewModel.showMessage("Lyrics copied.")
        })
    }
    SettingRow(
        label = "Save lyrics as a file",
        description = if (timed) format.description else "Just the words: these lyrics have no timing.",
        searchDescription = "An .lrc file with the timing, word by word where the lyrics have it. Subtitles, TTML or plain text.",
        icon = Icons.Rounded.Save,
        stacked = true,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2), verticalAlignment = Alignment.CenterVertically) {
            SpicySelect(
                value = format.name,
                options = LyricsExport.Format.entries.map { it.name },
                labels = LyricsExport.Format.entries.map { it.label },
                onChange = { settings.exportFormat = LyricsExport.Format.valueOf(it) },
                unavailable = if (timed) emptySet() else LyricsExport.Format.entries.filter { it.timed }.mapTo(HashSet()) { it.name },
            )
            SpicyButton("Save", onClick = { save.launch(LyricsExport.fileName(state.title, state.artist, format.extension)) })
        }
    }
}

/** This song: sharing it, and looking it up elsewhere ([SongLinks]). */
@Composable
internal fun SongLinkRows(state: PlayerUiState) {
    if (state.sourcePackage == null || state.title.isBlank()) return
    val context = LocalContext.current
    val trackId = state.manualSpotifyId ?: state.detectedSpotifyId
    SettingRow(
        label = "Share song",
        description = if (SongLinks.spotify(trackId) != null) "Its name and its Spotify link." else "Its name and artist.",
        icon = Icons.Rounded.IosShare,
    ) {
        SpicyButton("Share", onClick = {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_TEXT, SongLinks.shareText(state.title, state.artist, trackId))
            runCatching { context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        })
    }
    SettingRow(
        label = "Look it up",
        description = "Search for the song on Genius or YouTube.",
        icon = Icons.Rounded.TravelExplore,
        stacked = true,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            SpicyButton("Genius", external = true, onClick = { openUrl(context, SongLinks.genius(state.title, state.artist)) })
            SpicyButton("YouTube", external = true, onClick = { openUrl(context, SongLinks.youtube(state.title, state.artist)) })
        }
    }
}

/** Controls: what touching the lyrics does. */
@Composable
internal fun LyricsGestureRows(settings: AppSettings) {
    SettingRow(
        label = "Hold a line",
        description = "Its menu repeats the line, plays from it, copies, keeps or shares it.",
        icon = Icons.Rounded.TouchApp,
        searchDescription = "Holding a line of the lyrics copies it. Hold a line to copy.",
    ) {
        SpicySelect(
            value = settings.holdLine.name,
            options = HoldLine.entries.map { it.name },
            labels = HoldLine.entries.map { it.label },
            onChange = { settings.holdLine = HoldLine.valueOf(it) },
        )
    }
    ToggleRow(
        label = "Tap a line to go there",
        checked = settings.tapToSeek,
        onCheckedChange = { settings.tapToSeek = it },
        description = "Off, a tap on the lyrics only brings the controls back.",
        icon = Icons.Rounded.AdsClick,
    )
    ToggleRow(
        label = "Pinch to resize",
        checked = settings.pinchToResize,
        onCheckedChange = { settings.pinchToResize = it },
        description = "Two fingers on the lyrics make them bigger or smaller.",
        icon = Icons.Rounded.Pinch,
    )
    ToggleRow(
        label = "Double-tap to skip",
        checked = settings.doubleTapSeek,
        onCheckedChange = { settings.doubleTapSeek = it },
        description = "Twice on the right half skips ahead, on the left half back. Single taps then answer a moment later.",
        icon = Icons.Rounded.Forward10,
    )
}

/** Controls: what a keyboard's keys do ([LyricsKey]), where there is one. */
@Composable
internal fun KeyboardKeys() {
    if (LocalConfiguration.current.keyboard != Configuration.KEYBOARD_QWERTY) return
    SettingsSection("Keyboard") {
        Searchable("Keyboard", "Keys", "Shortcuts", *LyricsKey.entries.map { it.label }.toTypedArray()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = SpicySpacing.S4, vertical = SpicySpacing.S2)) {
                LyricsKey.entries.forEach { key ->
                    Row(Modifier.fillMaxWidth().padding(vertical = SpicySpacing.S1), verticalAlignment = Alignment.CenterVertically) {
                        Text(key.label, Modifier.weight(1f), color = SpicyColors.TextSecondary, style = SpicyType.Body)
                        Text(
                            key.keys,
                            Modifier.border(1.dp, SpicyColors.HairlineStrong, RoundedCornerShape(SpicyRadii.Sm)).padding(horizontal = SpicySpacing.S2, vertical = 2.dp),
                            color = SpicyColors.TextPrimary,
                            style = SpicyType.Caption,
                        )
                    }
                }
            }
        }
    }
}

/** Controls: skipping by seconds, and the timeline. */
@Composable
internal fun SkipRows(settings: AppSettings) {
    ToggleRow(
        label = "Skip buttons",
        checked = settings.skipButtons,
        onCheckedChange = { settings.skipButtons = it },
        description = "Skip back and ahead by seconds, beside the play button.",
        icon = Icons.Rounded.Replay10,
    )
    SettingRow(
        label = "Skip length",
        description = "For the skip buttons, a double tap, and the arrow keys on the timeline.",
        icon = Icons.Rounded.Timer,
    ) {
        SpicySelect(
            value = settings.skipSeconds.toString(),
            options = (SKIP_SECONDS + settings.skipSeconds).distinct().sorted().map { it.toString() },
            labels = (SKIP_SECONDS + settings.skipSeconds).distinct().sorted().map { "$it seconds" },
            onChange = { settings.skipSeconds = it.toInt() },
        )
    }
    ToggleRow(
        label = "Time left",
        checked = settings.timeLeft,
        onCheckedChange = { settings.timeLeft = it },
        description = "The timeline counts down to the end instead of giving the song's length. Tapping that time switches too.",
        icon = Icons.Rounded.HourglassBottom,
    )
}

/** Controls: the volume in quick settings. */
@Composable
internal fun QuickVolumeToggle(settings: AppSettings) {
    ToggleRow(
        label = "Volume in quick settings",
        checked = settings.quickVolume,
        onCheckedChange = { settings.quickVolume = it },
        description = "A slider for the media volume in the quick settings pop-up.",
        icon = Icons.Rounded.Tune,
    )
}

/** Quick settings: the phone's media volume. */
@Composable
internal fun QuickVolumeRow() {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) } ?: return
    val max = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    SettingRow(
        label = "Volume",
        description = "The phone's media volume.",
        icon = Icons.Rounded.Tune,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = volume,
            range = 0..max,
            step = 1,
            onValueChange = {
                volume = it
                runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, it, 0) }
            },
            default = volume,
            valueText = { "${it * 100 / max}%" },
        )
    }
}

/** Live wallpaper: its cover, lyric size and dim. */
@Composable
internal fun WallpaperLookRows(settings: AppSettings) {
    SettingRow(
        label = "Cover on the wallpaper",
        description = "How big the album cover is, or none at all.",
        icon = Icons.Rounded.Style,
    ) {
        SpicySelect(
            value = settings.wallpaperCover.name,
            options = WallpaperCover.entries.map { it.name },
            labels = WallpaperCover.entries.map { it.label },
            onChange = { settings.wallpaperCover = WallpaperCover.valueOf(it) },
        )
    }
    SettingRow(
        label = "Wallpaper lyrics size",
        description = "Against the lyrics screen's size.",
        icon = Icons.Rounded.FormatSize,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.wallpaperLyricsSize,
            range = 60..160,
            step = 5,
            onValueChange = { settings.wallpaperLyricsSize = it },
            default = 100,
            unit = "%",
        )
    }
    SettingRow(
        label = "Wallpaper dim",
        description = "How dark the veil over the picture is. Lower shows more of the video.",
        icon = Icons.Rounded.BrightnessLow,
        stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.wallpaperDim,
            range = 0..200,
            step = 10,
            onValueChange = { settings.wallpaperDim = it },
            default = 100,
            unit = "%",
        )
    }
}
