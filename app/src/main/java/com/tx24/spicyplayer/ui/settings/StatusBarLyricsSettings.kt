package com.tx24.spicyplayer.ui.settings

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AlignHorizontalLeft
import androidx.compose.material.icons.rounded.AlignHorizontalRight
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Contrast
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.runtime.Composable
import com.tx24.spicyplayer.overlay.BarAlign
import com.tx24.spicyplayer.overlay.BarGap
import com.tx24.spicyplayer.overlay.BarMotion
import com.tx24.spicyplayer.overlay.BarSide
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow

/** Device → Status bar lyrics: how the overlay's status bar style moves, where it sits, and what it shows beside the line. */
@Composable
internal fun StatusBarLyricsContent(settings: AppSettings) {
    BarSlider(
        "Text size", "How big the line is. Changes show at the top of the screen while the overlay is on.",
        Icons.Rounded.FormatSize, settings.overlayBarSize, BAR_SIZES, 100, "%",
    ) { settings.overlayBarSize = it }
    BarSlider(
        "Dark pill", "A dark pill round the line, so it can be read over a light app too. 0 leaves it out.",
        Icons.Rounded.Contrast, settings.overlayBarPill, 0..100, 0, "%",
    ) { settings.overlayBarPill = it }
    BarSlider(
        "Word effects",
        "How far words rise, swell and light up as they're sung. They move as on the lyrics screen, in its style (${settings.rendererStyle.name}). 0 only fills them.",
        Icons.Rounded.AutoAwesome, settings.overlayBarWords, BAR_WORDS, 100, "%",
    ) { settings.overlayBarWords = it }
    SettingRow(
        label = "Line animation",
        description = settings.overlayBarMotion.description,
        icon = Icons.Rounded.Animation,
    ) {
        SpicySelect(
            value = settings.overlayBarMotion.name,
            options = BarMotion.entries.map { it.name },
            labels = BarMotion.entries.map { it.label },
            onChange = { settings.overlayBarMotion = BarMotion.valueOf(it) },
        )
    }
    if (settings.overlayBarMotion != BarMotion.Off) BarSlider(
        "Animation length", "Quick lines cut it short.",
        Icons.Rounded.Timer, settings.overlayBarMotionMs, BAR_MOTION_MS, BAR_MOTION_MS_DEFAULT, "ms",
    ) { settings.overlayBarMotionMs = it }
    SettingsSection("What it shows") {
        SettingRow(
            label = "Between lines",
            description = settings.overlayBarGap.description,
            icon = Icons.Rounded.MoreHoriz,
        ) {
            SpicySelect(
                value = settings.overlayBarGap.name,
                options = BarGap.entries.map { it.name },
                labels = BarGap.entries.map { it.label },
                onChange = { settings.overlayBarGap = BarGap.valueOf(it) },
            )
        }
        ToggleRow(
            label = "Start with the song's name",
            checked = settings.overlayBarIntro,
            onCheckedChange = { settings.overlayBarIntro = it },
            description = "The title and artist for a song's first seconds, unless it's sung from the start.",
            icon = Icons.Rounded.MusicNote,
            enabled = settings.overlayBarGap != BarGap.Song,
        )
        ToggleRow(
            label = "Backing vocals under the line",
            checked = settings.overlayBarBacking,
            onCheckedChange = { settings.overlayBarBacking = it },
            description = "The sub lyrics, smaller, when they fit in the bar's height.",
            icon = Icons.Rounded.Mic,
        )
        ToggleRow(
            label = "Translation under the line",
            checked = settings.overlayBarTranslation,
            onCheckedChange = { settings.overlayBarTranslation = it },
            description = "Smaller, when it fits. With room for one row, backing vocals go first. Needs Translate automatically.",
            icon = Icons.Rounded.Translate,
        )
    }
    SettingsSection("Where it sits") {
        SettingRow(
            label = "Side of the camera",
            description = when (settings.overlayBarSide) {
                BarSide.Both -> "The line starts left of the camera and carries on right of it, never under it."
                BarSide.Left -> "The line keeps to the left of the camera."
                BarSide.Right -> "The line keeps to the right of the camera."
            },
            icon = Icons.Rounded.SwapHoriz,
        ) {
            SpicySelect(
                value = settings.overlayBarSide.name,
                options = BarSide.entries.map { it.name },
                labels = BarSide.entries.map { it.label },
                onChange = { settings.overlayBarSide = BarSide.valueOf(it) },
            )
        }
        SettingRow(
            label = "Alignment",
            description = "Where a line sits in the room it has, on one side of the camera or below it.",
            icon = Icons.Rounded.FormatAlignCenter,
        ) {
            SpicySelect(
                value = settings.overlayBarAlign.name,
                options = BarAlign.entries.map { it.name },
                labels = BarAlign.entries.map { it.label },
                onChange = { settings.overlayBarAlign = BarAlign.valueOf(it) },
            )
        }
        BarSlider(
            "Left edge", "How far in from the left of the screen the lyrics start.",
            Icons.Rounded.AlignHorizontalLeft, settings.overlayBarStart, BAR_EDGES, 20, "dp",
        ) { settings.overlayBarStart = it }
        BarSlider(
            "Right edge", "The room left on the right for the battery and signal icons.",
            Icons.Rounded.AlignHorizontalRight, settings.overlayBarEnd, BAR_EDGES, 88, "dp",
        ) { settings.overlayBarEnd = it }
        BarSlider(
            "Up or down", "Moves the lyrics down from the status bar, or up. Under the bar, turn on Touches pass through to tap what's behind them.",
            Icons.Rounded.SwapVert, settings.overlayBarDown, BAR_DOWN, 0, "dp",
        ) { settings.overlayBarDown = it }
    }
}

@Composable
private fun BarSlider(
    label: String, description: String, icon: androidx.compose.ui.graphics.vector.ImageVector,
    value: Int, range: IntRange, default: Int, unit: String, onChange: (Int) -> Unit,
) {
    SettingRow(label = label, description = description, icon = icon, stacked = true) {
        SpicyBipolarSlider(value = value, range = range, step = when (unit) { "%" -> 5; "ms" -> 50; else -> 2 }, onValueChange = onChange, default = default, unit = unit)
    }
}
