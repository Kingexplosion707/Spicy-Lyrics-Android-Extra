package com.tx24.spicyplayer.ui.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BorderStyle
import androidx.compose.material.icons.rounded.Checklist
import androidx.compose.material.icons.rounded.Colorize
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Height
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.LinearScale
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.Percent
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.Snooze
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwipeDown
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.UnfoldMore
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material.icons.rounded.VerticalSplit
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewAgenda
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.WaterDrop
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.shade.BarSwipe
import com.tx24.spicyplayer.shade.BarTap
import com.tx24.spicyplayer.shade.ClockHours
import com.tx24.spicyplayer.shade.ClockWeight
import com.tx24.spicyplayer.shade.CoverShape
import com.tx24.spicyplayer.shade.HapticStrength
import com.tx24.spicyplayer.shade.HeaderBit
import com.tx24.spicyplayer.shade.HiddenBits
import com.tx24.spicyplayer.shade.NoteBit
import com.tx24.spicyplayer.shade.NoteDensity
import com.tx24.spicyplayer.shade.NoteOrder
import com.tx24.spicyplayer.shade.NoteSwipe
import com.tx24.spicyplayer.shade.PlayerBack
import com.tx24.spicyplayer.shade.PlayerBit
import com.tx24.spicyplayer.shade.PlayerSize
import com.tx24.spicyplayer.shade.QuietNotes
import com.tx24.spicyplayer.shade.SeekStyle
import com.tx24.spicyplayer.shade.SnoozeFor
import com.tx24.spicyplayer.shade.ShadeAccent
import com.tx24.spicyplayer.shade.ShadeBackdrop
import com.tx24.spicyplayer.shade.ShadeFont
import com.tx24.spicyplayer.shade.ShadeGlow
import com.tx24.spicyplayer.shade.ShadeLayout
import com.tx24.spicyplayer.shade.ShadeLooks
import com.tx24.spicyplayer.shade.ShadeMotion
import com.tx24.spicyplayer.shade.ShadeParts
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.ShadeTheme
import com.tx24.spicyplayer.shade.ShadeWeight
import com.tx24.spicyplayer.shade.SliderKind
import com.tx24.spicyplayer.shade.TileColour
import com.tx24.spicyplayer.shade.TileShape
import com.tx24.spicyplayer.shade.system.ShadeService
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicyMultiSelect
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.SpicyTextField
import com.tx24.spicyplayer.ui.components.ToggleRow

/** Control centre → any page: opens the panel here, to see a change at once. */
@Composable
internal fun LookNow(duo: Boolean = false) {
    var note by remember { mutableStateOf<String?>(null) }
    SettingRow(label = "Look at it now", description = note ?: "Opens it here, as a pull from the top does.", icon = Icons.Rounded.Dashboard) {
        if (duo) SpicyButton("Notifications", onClick = { note = if (ShadeService.show()) null else "It isn't running. Switch it on and allow it first." })
        if (duo) SpicyButton("Controls", onClick = { note = if (ShadeService.show(controls = true)) null else "It isn't running. Switch it on and allow it first." })
        else SpicyButton("Open", onClick = { note = if (ShadeService.show()) null else "It isn't running. Switch it on and allow it first." })
    }
}

/** The one switch between a single panel and two. */
@Composable
internal fun DuoSwitch(settings: AppSettings) {
    ToggleRow(
        label = "iPhone-style panels",
        checked = settings.shadeDuo,
        onCheckedChange = { settings.shadeDuo = it },
        description = if (settings.shadeDuo) "Pull down on the ${if (settings.shadeSwapped) "left" else "right"} for controls, on the ${if (settings.shadeSwapped) "right" else "left"} for notifications." else "Two panels in liquid glass: controls when you pull down on the right, notifications on the left.",
        searchDescription = "Two separate panels like iOS on an iPhone or Apple: a control centre from the right and a notification centre from the left, in liquid glass.",
        icon = Icons.Rounded.Splitscreen,
    )
}

/** Control centre → iPhone-style panels. */
@Composable
internal fun ShadeDuoContent(settings: AppSettings) {
    DuoSwitch(settings)
    if (!settings.shadeDuo) return
    LookNow(duo = true)
    SettingsSection("Which one comes") {
        ShadeSlider("Dividing line", "How much of the status bar, from the left, belongs to the left panel.", Icons.Rounded.VerticalSplit, settings.shadeDuoSplit, 20..80, 50, 5) { settings.shadeDuoSplit = it }
        ToggleRow("Swap the sides", settings.shadeSwapped, { settings.shadeSwapped = it }, description = "Controls on the left and notifications on the right.", icon = Icons.Rounded.SwapHoriz)
    }
    SettingsSection("Live music wallpaper") {
        ToggleRow("Behind notifications", settings.shadeDuoNotesMusic, { settings.shadeDuoNotesMusic = it }, description = "The song's Canvas, or its moving cover, fills the panel while something plays. Off shows your screen, blurred.", icon = Icons.Rounded.Wallpaper)
        ToggleRow("Behind controls", settings.shadeDuoControlsMusic, { settings.shadeDuoControlsMusic = it }, description = "The same, softly blurred. Both rest while the panels are closed and in Battery Saver.", icon = Icons.Rounded.Wallpaper)
    }
    SettingsSection("Notifications") {
        ToggleRow("Live lyrics", settings.shadeDuoLyrics, { settings.shadeDuoLyrics = it }, description = "The line being sung, under the clock.", icon = Icons.Rounded.Notes)
        ToggleRow("Player", settings.shadeDuoPlayer, { settings.shadeDuoPlayer = it }, description = "The song playing, above your notifications.", icon = Icons.Rounded.MusicNote)
        ToggleRow("Flashlight and camera", settings.shadeDuoCorners, { settings.shadeDuoCorners = it }, description = "Two buttons in the lower corners.", icon = Icons.Rounded.TouchApp)
    }
    SettingsSection("Controls") {
        ToggleRow("Names", settings.shadeDuoNames, { settings.shadeDuoNames = it }, description = "What each small round control is, under its icon.", icon = Icons.Rounded.Label)
        ToggleRow("Music and connections pages", settings.shadeDuoPages, { settings.shadeDuoPages = it }, description = "Two more pages, a swipe up from the controls.", icon = Icons.Rounded.ViewAgenda)
        SettingRow(label = "Move the controls", description = "Hold an empty spot on the controls, or tap the plus, to move, resize, add and remove them. This puts them back as they came.", icon = Icons.Rounded.RestartAlt) {
            SpicyButton("Put back", enabled = settings.shadeDuoTiles.isNotEmpty(), onClick = { settings.shadeDuoTiles = "" })
        }
    }
}

/** Control centre → Ready-made looks. */
@Composable
internal fun ShadeLooksContent(settings: AppSettings) {
    val context = LocalContext.current
    var said by remember { mutableStateOf<String?>(null) }
    LookNow()
    SettingsSection("Start from") {
        ShadeLooks.Ready.forEach { look ->
            SettingRow(label = look.label, description = look.description, icon = Icons.Rounded.AutoAwesome) {
                SpicyButton("Use", onClick = { settings.applyShade(look.choices, ShadeLooks::isLook) })
            }
        }
    }
    SettingsSection("Your own") {
        Saved("First look", settings.shadeSaved1, settings) { settings.shadeSaved1 = it }
        Saved("Second look", settings.shadeSaved2, settings) { settings.shadeSaved2 = it }
        Saved("Third look", settings.shadeSaved3, settings) { settings.shadeSaved3 = it }
        SettingRow(label = "Copy this look", description = said ?: "As a line of text, to keep or send to someone. It has no apps or notifications in it.", icon = Icons.Rounded.ContentCopy) {
            val clipboard = context.getSystemService(ClipboardManager::class.java)
            SpicyButton("Copy", onClick = {
                clipboard?.setPrimaryClip(ClipData.newPlainText("Control centre look", ShadeLooks.encode(settings.shadeChoices())))
                said = "Copied."
            })
            SpicyButton("Paste", onClick = {
                val text = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                val read = ShadeLooks.decode(text)
                said = if (read == null) "What's copied isn't a look." else { settings.applyShade(read); "Put in place." }
            })
        }
        var sure by remember { mutableStateOf(false) }
        SettingRow(label = "Put everything back", description = if (sure) "This undoes every choice on these pages, your tiles too. Looks you saved stay." else "Every choice about the control centre, as it came.", icon = Icons.Rounded.RestartAlt) {
            SpicyButton(if (sure) "Yes, put it back" else "Put back", onClick = { if (sure) settings.applyShade(emptyMap()); sure = !sure })
        }
    }
}

@Composable
private fun Saved(label: String, stored: String, settings: AppSettings, onStore: (String) -> Unit) {
    SettingRow(label = label, description = if (stored.isEmpty()) "Nothing kept here yet." else "Kept. Saving again replaces it.", icon = Icons.Rounded.Bookmark) {
        if (stored.isNotEmpty()) SpicyButton("Use", onClick = { ShadeLooks.decode(stored)?.let { settings.applyShade(it) } })
        SpicyButton("Save", onClick = { onStore(ShadeLooks.encode(settings.shadeChoices())) })
    }
}

private val ACCENTS = listOf("#5B8CFF", "#8E6BFF", "#E0559A", "#FF6B5B", "#F2A33A", "#3DBE7B", "#2FB6C6")

/** Control centre → Look. */
@Composable
internal fun ShadeLookContent(settings: AppSettings) {
    LookNow()
    SettingsSection("Colours") {
        SettingRow(label = "Light or dark", description = "Like the phone follows Android's dark theme.", icon = Icons.Rounded.LightMode) {
            Pick(settings.shadeTheme, ShadeTheme.entries, { it.label }) { settings.shadeTheme = it }
        }
        SettingRow(label = "Accent", description = "The colour of what's switched on. By style uses the song's for Spicy and your wallpaper's for the rest.", icon = Icons.Rounded.Palette) {
            Pick(settings.shadeAccent, ShadeAccent.entries, { it.label }) { settings.shadeAccent = it }
        }
        if (settings.shadeAccent == ShadeAccent.Custom) SettingRow(label = "Accent colour", description = "Any colour, as #RRGGBB.", icon = Icons.Rounded.Palette, stacked = true) {
            CustomColorPicker(settings.shadeAccentColor, ACCENTS) { settings.shadeAccentColor = it }
        }
        ShadeSlider("Tint", "How much of the accent is mixed into the cards.", Icons.Rounded.Colorize, settings.shadeTint, 0..100, 0, 5) { settings.shadeTint = it }
        SettingRow(label = "Glow", description = "A soft light under what's switched on.", icon = Icons.Rounded.Flare) {
            Pick(settings.shadeGlow, ShadeGlow.entries, { it.label }) { settings.shadeGlow = it }
        }
    }
    SettingsSection("Cards and glass") {
        ShadeSlider("Clearness", "How see-through the cards are.", Icons.Rounded.InvertColors, settings.shadeClear, 0..100, 60, 5) { settings.shadeClear = it }
        ShadeSlider("Corners", "Rounder or squarer cards and tiles.", Icons.Rounded.RoundedCorner, settings.shadeRound, SHADE_ROUND, 100, 5) { settings.shadeRound = it }
        ShadeSlider("Edges", "How bright the line round each card is.", Icons.Rounded.BorderStyle, settings.shadeEdge, 0..200, 100, 10) { settings.shadeEdge = it }
        // Two panels are always liquid glass.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (settings.shadeDuo || settings.shadeStyle == ShadeStyle.LiquidGlass)) ShadeSlider(
            "Bend", "What's behind the glass shows through it, bent at its edges like a real lens. Off is frosted glass, which is the lightest to draw.",
            Icons.Rounded.WaterDrop, settings.shadeBend, 0..200, 0, 10, text = { if (it == 0) "Off" else "$it%" },
        ) { settings.shadeBend = it }
    }
    SettingsSection("Behind the cards") {
        SettingRow(label = "Picture", description = settings.shadeBackdrop.description, icon = Icons.Rounded.Wallpaper) {
            Pick(settings.shadeBackdrop, ShadeBackdrop.entries, { it.label }) { settings.shadeBackdrop = it }
        }
        ShadeSlider("Blur", "From sharp to very soft. It's done once as the panel opens, so more costs nothing.", Icons.Rounded.BlurOn, settings.shadeBlur, 0..250, 100, 10) { settings.shadeBlur = it }
        ShadeSlider("Dimming", "How far what's behind is dimmed.", Icons.Rounded.Contrast, settings.shadeDim, 0..200, 100, 10) { settings.shadeDim = it }
    }
    SettingsSection("Letters") {
        SettingRow(label = "Font", description = "For every word in the control centre. The lyrics keep their own.", icon = Icons.Rounded.TextFields) {
            Pick(settings.shadeFont, ShadeFont.entries, { it.label }) { settings.shadeFont = it }
        }
        ShadeSlider("Text size", "On top of the phone's own text size.", Icons.Rounded.FormatSize, settings.shadeText, 85..130, 100, 5) { settings.shadeText = it }
        SettingRow(label = "Boldness", description = "Lighter or bolder than designed.", icon = Icons.Rounded.FormatBold) {
            Pick(settings.shadeWeight, ShadeWeight.entries, { it.label }) { settings.shadeWeight = it }
        }
    }
}

/** Control centre → Layout. */
@Composable
internal fun ShadeLayoutContent(settings: AppSettings) {
    LookNow()
    SettingRow(label = "Notifications and controls", description = settings.shadeLayout.description, icon = Icons.Rounded.ViewAgenda) {
        Pick(settings.shadeLayout, ShadeLayout.entries, { it.label }) { settings.shadeLayout = it }
    }
    ToggleRow("Swap the sides", settings.shadeSwapped, { settings.shadeSwapped = it }, description = "Controls on the left and notifications on the right, in the split layout and sideways.", icon = Icons.Rounded.SwapHoriz)
    ToggleRow("Two columns sideways", settings.shadeWide, { settings.shadeWide = it }, description = "With the phone on its side, controls and notifications sit beside each other.", icon = Icons.Rounded.ScreenRotation)
    SettingsSection("Parts, top to bottom") {
        val parts = ShadeParts.parse(settings.shadeParts)
        parts.forEachIndexed { at, (part, shown) ->
            SettingRow(label = part.label, description = if (shown) "Shown, number ${at + 1} from the top." else "Hidden.", icon = Icons.Rounded.Tune) {
                PartChoice(shown, canRise = at > 0, canFall = at < parts.lastIndex) { choice ->
                    val next = parts.toMutableList()
                    when (choice) {
                        PartMove.Up -> next.add(at - 1, next.removeAt(at))
                        PartMove.Down -> next.add(at + 1, next.removeAt(at))
                        PartMove.Toggle -> next[at] = part to !shown
                    }
                    settings.shadeParts = ShadeParts.store(next)
                }
            }
        }
        ToggleRow("Buttons at the end", settings.shadeFoot, { settings.shadeFoot = it }, description = "The phone's own panel, these settings, cleared lately and Clear all.", icon = Icons.Rounded.MoreHoriz)
    }
    SettingsSection("Room") {
        ShadeSlider("Space between cards", "Closer together or further apart.", Icons.Rounded.UnfoldMore, settings.shadeGap, 40..200, 100, 10) { settings.shadeGap = it }
        ShadeSlider("Space at the sides", "A narrower panel is easier to reach across.", Icons.Rounded.SwapHoriz, settings.shadeSide, 0..60, 14, 2, unit = " dp") { settings.shadeSide = it }
        ShadeSlider("Start lower", "Brings everything down to your thumb.", Icons.Rounded.VerticalAlignBottom, settings.shadeDrop, 0..260, 0, 10, unit = " dp") { settings.shadeDrop = it }
    }
}

/** Control centre → Top row. */
@Composable
internal fun ShadeTopContent(settings: AppSettings) {
    LookNow()
    SettingsSection("Clock") {
        ToggleRow("Large clock", settings.shadeBigClock, { settings.shadeBigClock = it }, description = "Off makes the clock small, for more room.", icon = Icons.Rounded.Schedule)
        ShadeSlider("Clock size", "On top of large or small.", Icons.Rounded.FormatSize, settings.shadeClockSize, 50..160, 100, 5) { settings.shadeClockSize = it }
        SettingRow(label = "Clock boldness", description = "By size is thin when it's large.", icon = Icons.Rounded.FormatBold) {
            Pick(settings.shadeClockWeight, ClockWeight.entries, { it.label }) { settings.shadeClockWeight = it }
        }
        SettingRow(label = "Hours", description = "For this clock only.", icon = Icons.Rounded.Schedule) {
            Pick(settings.shadeClockHours, ClockHours.entries, { it.label }) { settings.shadeClockHours = it }
        }
        ToggleRow("Seconds", settings.shadeSeconds, { settings.shadeSeconds = it }, description = "They count while the panel is open.", icon = Icons.Rounded.Timer)
        ToggleRow("In the middle", settings.shadeClockCentre, { settings.shadeClockCentre = it }, description = "The clock and date centred, with the buttons under them.", icon = Icons.Rounded.FormatAlignCenter)
    }
    SettingsSection("Also up here") {
        Shows("What shows", "Pick what the top row has.", settings.shadeHeaderHidden, HeaderBit.entries, { it.label }) { settings.shadeHeaderHidden = it }
        SettingRow(label = "A line of your own", description = "Under the date. Leave it empty for none.", icon = Icons.Rounded.Edit, stacked = true) {
            SpicyTextField(settings.shadeLine, { settings.shadeLine = it.take(80) }, "Anything you like")
        }
    }
}

/** Control centre → Tiles and sliders. */
@Composable
internal fun ShadeTilesContent(settings: AppSettings) {
    LookNow()
    SettingsSection("Tiles") {
        ShadeSlider("Tiles across", "Move, resize, add and remove tiles and apps with the pencil in the control centre itself.", Icons.Rounded.GridView, settings.shadeColumns, SHADE_COLUMNS, 4, 1, unit = null) { settings.shadeColumns = it }
        SettingRow(label = "Rows shown", description = "The rest open with the arrow under them.", icon = Icons.Rounded.UnfoldMore, stacked = true) {
            SpicyBipolarSlider(value = settings.shadeTileRows, range = 0..6, step = 1, onValueChange = { settings.shadeTileRows = it }, valueText = { if (it == 0) "All" else "$it" })
        }
        SettingRow(label = "Shape", description = "The sliders follow it.", icon = Icons.Rounded.RoundedCorner) {
            Pick(settings.shadeTileShape, TileShape.entries, { it.label }) { settings.shadeTileShape = it }
        }
        SettingRow(label = "Switched on", description = settings.shadeTileColour.description, icon = Icons.Rounded.Palette) {
            Pick(settings.shadeTileColour, TileColour.entries, { it.label }) { settings.shadeTileColour = it }
        }
        ShadeSlider("Tile height", "Lower ones fit more on the screen.", Icons.Rounded.Height, settings.shadeTileHeight, 52..104, 72, 4, unit = " dp") { settings.shadeTileHeight = it }
        ShadeSlider("Icon size", "The pictures on the tiles.", Icons.Rounded.FormatSize, settings.shadeTileIcon, 70..140, 100, 5) { settings.shadeTileIcon = it }
        ToggleRow("Names under small tiles", settings.shadeTileLabels, { settings.shadeTileLabels = it }, description = "Off shows only their icons.", icon = Icons.Rounded.Label)
        ToggleRow("Second line on wide tiles", settings.shadeTileDetail, { settings.shadeTileDetail = it }, description = "The network's name, On, Off and the like.", icon = Icons.Rounded.Notes)
        ToggleRow("Close after a tap", settings.shadeCloseTile, { settings.shadeCloseTile = it }, description = "The panel goes once a tile has switched.", icon = Icons.Rounded.TouchApp)
    }
    SettingsSection("Sliders") {
        SettingRow(label = "Which sliders", description = "Brightness and any of the phone's volumes.", icon = Icons.Rounded.Tune) {
            SpicyMultiSelect(
                selected = SliderKind.parse(settings.shadeSliders).map { it.name }.toSet(), options = SliderKind.entries.map { it.name }, labels = SliderKind.entries.map { it.label },
                onChange = { names -> settings.shadeSliders = SliderKind.store(SliderKind.entries.filter { it.name in names }) },
            )
        }
        ToggleRow("Side by side", settings.shadeSlidersBeside, { settings.shadeSlidersBeside = it }, description = "Two sliders share a row.", icon = Icons.Rounded.SwapHoriz)
        ShadeSlider("Slider height", "Slim or easy to grab.", Icons.Rounded.Height, settings.shadeSliderHeight, 36..80, 56, 4, unit = " dp") { settings.shadeSliderHeight = it }
        ToggleRow("Percent", settings.shadeSliderPercent, { settings.shadeSliderPercent = it }, description = "Says how far each one is.", icon = Icons.Rounded.Percent)
    }
}

/** Control centre → Music player. */
@Composable
internal fun ShadePlayerContent(settings: AppSettings) {
    LookNow()
    SettingRow(label = "Size", description = settings.shadePlayerSize.description, icon = Icons.Rounded.MusicNote) {
        Pick(settings.shadePlayerSize, PlayerSize.entries, { it.label }) { settings.shadePlayerSize = it }
    }
    if (settings.shadePlayerSize == PlayerSize.Stage) ShadeSlider("Stage height", "How much of the screen the large player takes.", Icons.Rounded.Height, settings.shadeStageHeight, 320..600, 412, 4, unit = " dp") { settings.shadeStageHeight = it }
    if (settings.shadePlayerSize != PlayerSize.Compact) ShadeSlider("Lyrics size", "The words in the player.", Icons.Rounded.FormatSize, settings.shadeLyrics, 70..150, 100, 5) { settings.shadeLyrics = it }
    SettingsSection("Behind it") {
        ToggleRow("Canvas", settings.shadeCanvas, { settings.shadeCanvas = it }, description = "Plays the song's looping video in the player, where it has one. Rests with the battery saver on.", icon = Icons.Rounded.Movie)
        if (settings.shadeCanvas) ShadeSlider("Canvas dimming", "Darker makes the words easier to read.", Icons.Rounded.Contrast, settings.shadeCanvasDim, 0..150, 100, 10) { settings.shadeCanvasDim = it }
        SettingRow(label = "Without a Canvas", description = settings.shadePlayerBack.description, icon = Icons.Rounded.Palette) {
            Pick(settings.shadePlayerBack, PlayerBack.entries, { it.label }) { settings.shadePlayerBack = it }
        }
    }
    SettingsSection("Cover") {
        SettingRow(label = "Cover shape", description = "The record turns while the song plays.", icon = Icons.Rounded.Album) {
            Pick(settings.shadeCover, CoverShape.entries, { it.label }) { settings.shadeCover = it }
        }
        ShadeSlider("Cover size", "Next to the song's name.", Icons.Rounded.FormatSize, settings.shadeCoverSize, 70..150, 100, 5) { settings.shadeCoverSize = it }
        ToggleRow("Moving covers", settings.shadeCoverMoves, { settings.shadeCoverMoves = it }, description = "Plays an album's animated cover where it has one.", icon = Icons.Rounded.Animation)
        ToggleRow("Cover opens the lyrics", settings.shadeCoverLyrics, { settings.shadeCoverLyrics = it }, description = "Off opens the player's own app.", icon = Icons.Rounded.TouchApp)
    }
    SettingsSection("Controls") {
        SettingRow(label = "Seek bar", description = "The wave moves while the song plays.", icon = Icons.Rounded.LinearScale) {
            Pick(settings.shadeSeek, SeekStyle.entries, { it.label }) { settings.shadeSeek = it }
        }
        Shows("What the player shows", "Pick what the player has.", settings.shadePlayerHidden, PlayerBit.entries, { it.label }) { settings.shadePlayerHidden = it }
        ToggleRow("Keep it when paused", settings.shadePaused, { settings.shadePaused = it }, description = "Off leaves the player out until something plays.", icon = Icons.Rounded.PauseCircle)
    }
}

/** Control centre → Notifications. */
@Composable
internal fun ShadeNotesContent(settings: AppSettings) {
    val context = LocalContext.current
    LookNow()
    SettingRow(label = "Order", description = settings.shadeNoteOrder.description, icon = Icons.Rounded.Sort) {
        Pick(settings.shadeNoteOrder, NoteOrder.entries, { it.label }) { settings.shadeNoteOrder = it }
    }
    SettingRow(label = "Quiet ones", description = settings.shadeQuietNotes.description, icon = Icons.Rounded.NotificationsOff) {
        Pick(settings.shadeQuietNotes, QuietNotes.entries, { it.label }) { settings.shadeQuietNotes = it }
    }
    ToggleRow("Private until tapped", settings.shadePrivate, { settings.shadePrivate = it }, description = "Shows which app, and what it says after a tap. A second tap opens it.", icon = Icons.Rounded.VisibilityOff)
    SettingsSection("Each notification") {
        SettingRow(label = "Room", description = "How much space each one takes.", icon = Icons.Rounded.UnfoldMore) {
            Pick(settings.shadeNoteDensity, NoteDensity.entries, { it.label }) { settings.shadeNoteDensity = it }
        }
        ShadeSlider("Lines of text", "Before it's opened out.", Icons.Rounded.Notes, settings.shadeNoteLines, 1..6, 2, 1, unit = null) { settings.shadeNoteLines = it }
        ShadeSlider("Picture size", "The app's or the person's picture.", Icons.Rounded.FormatSize, settings.shadeNoteIcon, 60..140, 100, 10) { settings.shadeNoteIcon = it }
        ToggleRow("In the app's colour", settings.shadeNoteTint, { settings.shadeNoteTint = it }, description = "Each card has a touch of its app's own colour.", icon = Icons.Rounded.Colorize)
        ToggleRow("Opened out", settings.shadeOpenOut, { settings.shadeOpenOut = it }, description = "Shows all of each one, with every button, without a tap.", icon = Icons.Rounded.UnfoldMore)
        Shows("What they show", "Pick what notifications have.", settings.shadeNoteHidden, NoteBit.entries, { it.label }) { settings.shadeNoteHidden = it }
    }
    SettingsSection("Swipes") {
        SettingRow(label = "Swipe left", description = "On a notification.", icon = Icons.Rounded.SwapHoriz) { Pick(settings.shadeSwipeLeft, NoteSwipe.entries, { it.label }) { settings.shadeSwipeLeft = it } }
        SettingRow(label = "Swipe right", description = "On a notification.", icon = Icons.Rounded.SwapHoriz) { Pick(settings.shadeSwipeRight, NoteSwipe.entries, { it.label }) { settings.shadeSwipeRight = it } }
        if (settings.shadeSwipeLeft == NoteSwipe.Snooze || settings.shadeSwipeRight == NoteSwipe.Snooze)
            SettingRow(label = "Snooze for", description = "How long a swiped one stays away.", icon = Icons.Rounded.Snooze) { Pick(settings.shadeSnooze, SnoozeFor.entries, { it.label }) { settings.shadeSnooze = it } }
    }
    SettingsSection("Apps and history") {
        AppList("Kept on top", "Hold a notification to keep its app on top.", settings.shadePinned, context) { settings.shadePinned = it }
        AppList("Made quiet here", "Hold a notification to put its app with the quiet ones. It still arrives as Android has it set.", settings.shadeQuiet, context) { settings.shadeQuiet = it }
        ToggleRow("Cleared lately", settings.shadeHistory, { settings.shadeHistory = it }, description = "Keeps the last 40 you cleared, only in memory: they're gone when Android closes Spicy Lyrics.", icon = Icons.Rounded.History)
    }
}

/** Control centre → Opening and gestures. */
@Composable
internal fun ShadeGesturesContent(settings: AppSettings) {
    LookNow()
    SettingsSection("Opening and closing") {
        ToggleRow(
            "Replace it everywhere", settings.shadeReplace, { settings.shadeReplace = it },
            description = "Also opens this when the phone's shade is opened another way, like a swipe on the home screen. The lock screen keeps the phone's own.", icon = Icons.Rounded.SwipeDown,
        )
        SettingRow(label = "How it opens", description = settings.shadeMotion.description, icon = Icons.Rounded.Animation) {
            Pick(settings.shadeMotion, ShadeMotion.entries, { it.label }) { settings.shadeMotion = it }
        }
        ShadeSlider("Speed", "How quickly it opens and closes once you let go.", Icons.Rounded.Speed, settings.shadeSpeed, 50..200, 100, 10) { settings.shadeSpeed = it }
        ShadeSlider("Bounce", "How far it swings as it lands.", Icons.Rounded.Waves, settings.shadeBounce, 0..200, 100, 10) { settings.shadeBounce = it }
        ShadeSlider("Length of the pull", "How far your finger goes to open it all the way.", Icons.Rounded.Height, settings.shadePull, 60..160, 100, 5) { settings.shadePull = it }
        ToggleRow("Tap beside it to close", settings.shadeCloseTap, { settings.shadeCloseTap = it }, description = "A tap where there's no card. Pushing it up always closes it.", icon = Icons.Rounded.TouchApp)
        SettingRow(label = "Close by itself", description = "After it's been left alone this long.", icon = Icons.Rounded.Timer, stacked = true) {
            SpicyBipolarSlider(value = settings.shadeAutoClose, range = 0..60, step = 5, onValueChange = { settings.shadeAutoClose = it }, valueText = { if (it == 0) "Never" else "$it s" })
        }
    }
    SettingsSection("Vibration") {
        ToggleRow("Vibration", settings.shadeHaptics, { settings.shadeHaptics = it }, description = "On switches, sliders and opening.", icon = Icons.Rounded.Vibration)
        if (settings.shadeHaptics) SettingRow(label = "Strength", description = "How much of it you feel.", icon = Icons.Rounded.Vibration) {
            Pick(settings.shadeHapticStrength, HapticStrength.entries, { it.label }) { settings.shadeHapticStrength = it }
        }
    }
    SettingsSection("On the status bar") {
        SettingRow(label = "Swipe along the status bar", description = "Sideways, without opening anything.", icon = Icons.Rounded.SwapHoriz) {
            Pick(settings.shadeBarSwipe, BarSwipe.entries, { it.label }) { settings.shadeBarSwipe = it }
        }
        if (settings.shadeBarSwipe == BarSwipe.Brightness || settings.shadeBarSwipe == BarSwipe.Volume)
            ShadeSlider("Swipe speed", "How much a swipe across changes.", Icons.Rounded.Speed, settings.shadeBarSwipeSpeed, 40..200, 100, 10) { settings.shadeBarSwipeSpeed = it }
        SettingRow(label = "Double tap the status bar", description = "Two quick taps in the same place.", icon = Icons.Rounded.TouchApp) {
            Pick(settings.shadeBarDouble, BarTap.entries, { it.label }) { settings.shadeBarDouble = it }
        }
        SettingRow(label = "Hold the status bar", description = "Rest a finger on it for a moment.", icon = Icons.Rounded.TouchApp) {
            Pick(settings.shadeBarHold, BarTap.entries, { it.label }) { settings.shadeBarHold = it }
        }
    }
}

/** What a part of the panel shows, picked from a list; what's left out is what's stored. */
@Composable
private fun <E : Enum<E>> Shows(label: String, description: String, stored: String, all: List<E>, name: (E) -> String, onChange: (String) -> Unit) {
    val hidden = HiddenBits.parse(stored, all)
    SettingRow(label = label, description = if (hidden.isEmpty()) "$description Everything shows now." else "Left out: ${hidden.joinToString(", ") { name(it) }}.", icon = Icons.Rounded.Checklist) {
        SpicyMultiSelect(
            selected = all.filter { it !in hidden }.map { it.name }.toSet(), options = all.map { it.name }, labels = all.map(name),
            onChange = { shown -> onChange(HiddenBits.store(all.filter { it.name !in shown })) },
        )
    }
}

@Composable
internal fun <E : Enum<E>> Pick(value: E, all: List<E>, label: (E) -> String, onPick: (E) -> Unit) =
    SpicySelect(value = value.name, options = all.map { it.name }, labels = all.map(label), onChange = { name -> all.firstOrNull { it.name == name }?.let(onPick) })

private enum class PartMove(val label: String) { Up("Move up"), Down("Move down"), Toggle("Hide") }

@Composable
private fun PartChoice(shown: Boolean, canRise: Boolean, canFall: Boolean, onPick: (PartMove) -> Unit) {
    val now = if (shown) "Shown" else "Hidden"
    val moves = PartMove.entries.filter { (it != PartMove.Up || canRise) && (it != PartMove.Down || canFall) }
    SpicySelect(
        value = now, options = listOf(now) + moves.map { it.name },
        labels = listOf(now) + moves.map { if (it == PartMove.Toggle && !shown) "Show" else it.label },
        onChange = { name -> moves.firstOrNull { it.name == name }?.let(onPick) },
    )
}

@Composable
private fun ShadeSlider(
    label: String, description: String, icon: ImageVector, value: Int, range: IntRange, default: Int, step: Int, unit: String? = "%", text: ((Int) -> String)? = null, onChange: (Int) -> Unit,
) {
    SettingRow(label = label, description = description, icon = icon, stacked = true) {
        SpicyBipolarSlider(value = value, range = range, step = step, onValueChange = onChange, default = default, unit = unit, valueText = text)
    }
}

/** The apps picked by holding a notification, each to be taken off again. */
@Composable
private fun AppList(label: String, empty: String, stored: String, context: Context, onChange: (String) -> Unit) {
    val apps = stored.split(',').filter { it.isNotBlank() }
    val names = remember(stored) {
        apps.map { pkg -> runCatching { context.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg) }
    }
    SettingRow(label = label, description = if (apps.isEmpty()) empty else names.joinToString(", ") + ".", icon = Icons.Rounded.Notifications) {
        if (apps.isNotEmpty()) SpicySelect(
            value = "", options = listOf("") + apps, labels = listOf("Take off") + names,
            onChange = { pkg -> if (pkg.isNotEmpty()) onChange((apps - pkg).joinToString(",")) },
        )
    }
}
