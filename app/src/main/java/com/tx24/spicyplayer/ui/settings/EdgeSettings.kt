package com.tx24.spicyplayer.ui.settings

import android.Manifest
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.Autorenew
import androidx.compose.material.icons.rounded.BorderOuter
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.CameraFront
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LineWeight
import androidx.compose.material.icons.rounded.Nightlight
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Style
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.Waves
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.edge.EdgeColor
import com.tx24.spicyplayer.edge.EdgeEverywhere
import com.tx24.spicyplayer.edge.EdgeFrames
import com.tx24.spicyplayer.edge.EdgeSides
import com.tx24.spicyplayer.edge.EdgeStyle
import com.tx24.spicyplayer.edge.EdgeVisualizer
import com.tx24.spicyplayer.edge.PhoneScreen
import com.tx24.spicyplayer.haptics.LiveHapticsService
import com.tx24.spicyplayer.ui.components.LocalSettingsQuery
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.ui.theme.SpicySpacing

/** Device → Screen edge visualizer: where it shows, its style and colour, and its sizes. */
@Composable
internal fun EdgeContent(settings: AppSettings) {
    val context = LocalContext.current
    val phone = remember { PhoneScreen.of(context) }
    val askSound = rememberEdgeSoundAsk(settings)
    if (LocalSettingsQuery.current.isBlank()) EdgePreview(settings)
    if (EdgeEverywhere.available) {
        ResyncOnResume()
        val allowed = Settings.canDrawOverlays(context)
        ToggleRow(
            label = "Over every app",
            checked = settings.edgeEverywhere && allowed,
            onCheckedChange = { on ->
                settings.edgeEverywhere = on
                EdgeEverywhere.sync(context)
                if (on) {
                    if (!allowed) askOverlayPermission(context)
                    askSound()
                }
            },
            description = "All the time, for any sound the phone plays: music, videos, games. Touches go through it, and it's gone when nothing plays. " +
                "Rests on the lock screen and with the battery saver. Android keeps calls from it, and hides it over its own Settings.",
            icon = Icons.Rounded.Layers,
        )
        if (settings.edgeEverywhere && allowed) SettingRow(
            label = "Frames a second",
            description = "Over every app. 30 is easier on the battery; more than 60 shows on a faster screen only, and uses the most.",
            icon = Icons.Rounded.Speed,
        ) {
            SpicySelect(
                value = settings.edgeFrames.name,
                options = EdgeFrames.entries.map { it.name },
                labels = EdgeFrames.entries.map { it.label },
                onChange = { settings.edgeFrames = EdgeFrames.valueOf(it) },
            )
        }
    }
    ToggleRow(
        label = "On the live wallpaper",
        checked = settings.wallpaperEdge,
        onCheckedChange = { settings.wallpaperEdge = it; if (it) askSound() },
        description = "Light round the edge of the home and lock screen while music plays.",
        icon = Icons.Rounded.Wallpaper,
    )
    ToggleRow(
        label = "On the always-on display",
        checked = settings.aodEdge,
        onCheckedChange = { settings.aodEdge = it; if (it) askSound() },
        description = "Dimmed with the rest, and it moves a little each minute so nothing burns in. Uses more battery; off with the battery saver.",
        icon = Icons.Rounded.Nightlight,
        enabled = settings.ambientAsAod,
    )
    SettingRow(label = "Style", description = settings.edgeStyle.description, icon = Icons.Rounded.Style) {
        SpicySelect(
            value = settings.edgeStyle.name,
            options = EdgeStyle.entries.map { it.name },
            labels = EdgeStyle.entries.map { it.label },
            onChange = { settings.edgeStyle = EdgeStyle.valueOf(it) },
        )
    }
    SettingRow(
        label = "Sides",
        description = "Which sides of the screen light up, as you hold the phone.",
        icon = Icons.Rounded.BorderOuter,
    ) {
        SpicySelect(
            value = settings.edgeSides.name,
            options = EdgeSides.entries.map { it.name },
            labels = EdgeSides.entries.map { it.label },
            onChange = { settings.edgeSides = EdgeSides.valueOf(it) },
        )
    }
    SettingRow(
        label = "Colour",
        description = "From the cover follows each song's art.",
        icon = Icons.Rounded.Palette,
    ) {
        SpicySelect(
            value = settings.edgeColor.name,
            options = EdgeColor.entries.map { it.name },
            labels = EdgeColor.entries.map { it.label },
            onChange = { settings.edgeColor = EdgeColor.valueOf(it) },
        )
    }
    if (settings.edgeColor == EdgeColor.Own) SettingRow(
        label = "Your colour",
        description = "Just this one, all round. Pick it, or type a hex colour like #FF4FA3.",
        icon = Icons.Rounded.ColorLens,
        stacked = true,
    ) { CustomColorPicker(settings.edgeOwnColor, OWN_COLORS) { settings.edgeOwnColor = it } }
    SoundRow(settings, askSound)
    EdgeSourceRows(settings)
    SettingsSection("Size") {
        EdgeSlider("Thickness", null, Icons.Rounded.LineWeight, settings.edgeThickness, EDGE_THICKNESS, 1, 4, "dp") { settings.edgeThickness = it }
        EdgeSlider("Glow", "The soft light round the line. 0 is a plain line.", Icons.Rounded.BlurOn, settings.edgeGlow, EDGE_GLOW, 10, 100, "%") { settings.edgeGlow = it }
        EdgeSlider(
            "How far it reaches", "How far in the Wave and Bars styles swell. They stop short of the camera.",
            Icons.Rounded.OpenInFull, settings.edgeReach, EDGE_REACH, 2, 24, "dp", enabled = settings.edgeStyle.reaches,
        ) { settings.edgeReach = it }
        EdgeSlider("Gap from the edge", "Moves it in, for a case that covers the edge.", Icons.Rounded.SelectAll, settings.edgeInset, EDGE_INSET, 1, 0, "dp") { settings.edgeInset = it }
        ToggleRow(
            label = "Fit the phone's corners",
            checked = settings.edgeAutoCorners,
            onCheckedChange = { settings.edgeAutoCorners = it },
            description = if (phone.radii != null) "Curves exactly as this screen's corners do."
                else "This phone doesn't say how round its corners are, so it's a guess. Switch it off to set them.",
            icon = Icons.Rounded.RoundedCorner,
        )
        if (!settings.edgeAutoCorners) {
            EdgeSlider("Corner roundness", null, Icons.Rounded.RoundedCorner, settings.edgeCorner, EDGE_CORNER, 2, 36, "dp") { settings.edgeCorner = it }
        }
        if (phone.camera != null) ToggleRow(
            label = "Ring round the camera",
            checked = settings.edgeCameraRing,
            onCheckedChange = { settings.edgeCameraRing = it },
            description = "A small ring round the camera hole that moves with the rest.",
            icon = Icons.Rounded.CameraFront,
        )
    }
    SettingsSection("Strength") {
        EdgeSlider("Brightness", null, Icons.Rounded.BrightnessMedium, settings.edgeBrightness, EDGE_BRIGHTNESS, 5, 100, "%") { settings.edgeBrightness = it }
        EdgeSlider("Movement", "How strongly it answers the music.", Icons.Rounded.Vibration, settings.edgeStrength, EDGE_STRENGTH, 10, 100, "%") { settings.edgeStrength = it }
        EdgeSlider("Softness", "Higher lets each swell fade away slowly, lower is snappier.", Icons.Rounded.Waves, settings.edgeSoftness, EDGE_SOFTNESS, 10, 100, "%") { settings.edgeSoftness = it }
        EdgeSlider(
            "Colour drift", "How fast the colours move round. 0 holds them still.", Icons.Rounded.Autorenew, settings.edgeDrift, EDGE_DRIFT, 20, 100, "%",
            enabled = settings.edgeColor != EdgeColor.Own && settings.edgeColor != EdgeColor.White,
        ) { settings.edgeDrift = it }
    }
}

/**
 * Asks for what following the sound needs (Android's microphone permission) as the visualizer is
 * switched on, unless it's there already or Follow the sound is off. Turned down, it moves on the
 * lyrics' timing and doesn't ask again.
 */
@Composable
internal fun rememberEdgeSoundAsk(settings: AppSettings): () -> Unit {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        settings.edgeSound = granted
        if (!granted) Toast.makeText(context, "Without the permission it moves on the lyrics' timing", Toast.LENGTH_LONG).show()
    }
    return { if (settings.edgeSound && !LiveHapticsService.hasPermission(context)) ask.launch(Manifest.permission.RECORD_AUDIO) }
}

@Composable
private fun SoundRow(settings: AppSettings, ask: () -> Unit) {
    val context = LocalContext.current
    ToggleRow(
        label = "Follow the sound",
        checked = settings.edgeSound && LiveHapticsService.hasPermission(context),
        onCheckedChange = { on ->
            settings.edgeSound = on
            if (on) ask()
        },
        description = "Moves to what the phone is playing. Android files this under the microphone permission; nothing is recorded or sent. " +
            "Off, or when Android won't share the sound, it moves on the lyrics' timing, or to a steady pulse over other apps.",
        icon = Icons.Rounded.GraphicEq,
    )
}

/** The look as set, on a small screen, moving to a made-up beat. */
@Composable
private fun EdgePreview(settings: AppSettings) {
    val from = remember { android.os.SystemClock.uptimeMillis() }
    Box(Modifier.fillMaxWidth().padding(vertical = SpicySpacing.S4), contentAlignment = Alignment.Center) {
        Box(Modifier.height(220.dp).aspectRatio(9f / 20f).clip(RoundedCornerShape(16.dp)).background(Color.Black)) {
            EdgeVisualizer(
                look = settings.edgeLook(),
                playing = true,
                cover = null,
                wordTimes = PREVIEW_BEAT,
                positionMs = { (android.os.SystemClock.uptimeMillis() - from) % PREVIEW_MS },
                preview = true,
            )
        }
    }
}

@Composable
private fun EdgeSlider(
    label: String, description: String?, icon: ImageVector, value: Int, range: IntRange, step: Int, default: Int, unit: String,
    enabled: Boolean = true, onChange: (Int) -> Unit,
) {
    SettingRow(label = label, description = description, icon = icon, stacked = true, enabled = enabled) {
        SpicyBipolarSlider(value = value, range = range, step = step, onValueChange = onChange, default = default, unit = unit, enabled = enabled)
    }
}

/** Colours to start from for one's own. */
private val OWN_COLORS = listOf("#FF4FA3", "#FF5A36", "#FFC400", "#3DDC84", "#00D1FF", "#5B6CFF", "#B06CFF")

/** The preview's beat: a word every half second. */
private const val PREVIEW_MS = 8_000L
private val PREVIEW_BEAT = LongArray(16) { it * 500L }
