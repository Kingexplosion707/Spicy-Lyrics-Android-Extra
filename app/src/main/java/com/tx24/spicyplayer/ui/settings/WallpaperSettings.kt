package com.tx24.spicyplayer.ui.settings

import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.wallpaper.WallpaperIdlePicture
import com.tx24.spicyplayer.wallpaper.PowerSaving
import androidx.compose.material.icons.rounded.BatterySaver
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.AutoAwesomeMotion
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material.icons.rounded.Vibration
import com.tx24.spicyplayer.playback.LyricsNotificationService
import com.tx24.spicyplayer.edge.EdgeEverywhere
import com.tx24.spicyplayer.overlay.LyricsOverlayService
import androidx.compose.material.icons.rounded.Speed
import com.tx24.spicyplayer.aod.AlwaysOnService
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Straighten
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.LockOpen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.material.icons.rounded.Notifications
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.LocalContext
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow
import com.tx24.spicyplayer.wallpaper.SpicyWallpaperService

/** Device → Live wallpaper: the now-playing screen as the home screen wallpaper. */
@Composable
internal fun WallpaperSection(settings: AppSettings, showPickerButton: Boolean = true, titled: Boolean = true) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("ui", Context.MODE_PRIVATE) }
    // What the wallpaper's last lookup found, so a track with no Canvas reads as no Canvas,
    // not as a playback bug. Read when this screen opens; the wallpaper writes it per song.
    val canvasStatus = prefs.getString(SpicyWallpaperService.PREF_CANVAS_STATUS, null)
    val appleStatus = prefs.getString(SpicyWallpaperService.PREF_APPLE_STATUS, null)
    SettingsSection("Live wallpaper".takeIf { titled }) {
        if (showPickerButton) SettingRow(
            label = "Live wallpaper",
            description = "The lyrics, video and cover art as your home screen wallpaper.",
            icon = Icons.Rounded.Wallpaper,
        ) {
            SpicyButton("Choose wallpaper", onClick = { openWallpaperPicker(context) })
        }
        ToggleRow(
            label = "Show lyrics on wallpaper",
            checked = settings.wallpaperShowLyrics,
            onCheckedChange = { settings.wallpaperShowLyrics = it },
            description = "Word-synced lyrics over the moving picture. Off: only the video and cover art show.",
            icon = Icons.Rounded.MusicNote,
        )
        WallpaperLookRows(settings)
        SettingRow(
            label = "Unlock animation",
            description = when (settings.wallpaperUnlockAnimation) {
                UnlockAnimation.Off -> "Off. Or the wallpaper waits in a locked look (dimmed) and springs to life as you unlock."
                UnlockAnimation.Zoom -> "Zoomed in and dimmed while locked; it settles back as you unlock."
                UnlockAnimation.Rise -> "Lowered and dimmed while locked; it rises into place as you unlock."
                UnlockAnimation.Focus -> "Blurred and dimmed while locked; it comes into focus as you unlock."
            } + " It plays once the phone unlocks: Android doesn't tell wallpapers how far along the swipe is.",
            icon = Icons.Rounded.LockOpen,
        ) {
            SpicySelect(
                value = settings.wallpaperUnlockAnimation.name,
                options = UnlockAnimation.entries.map { it.name },
                labels = UnlockAnimation.entries.map { it.label },
                onChange = { settings.wallpaperUnlockAnimation = UnlockAnimation.valueOf(it) },
            )
        }
        val askEdgeSound = rememberEdgeSoundAsk(settings)
        ToggleRow(
            label = "Screen edge visualizer",
            checked = settings.wallpaperEdge,
            onCheckedChange = { settings.wallpaperEdge = it; if (it) askEdgeSound() },
            description = "Light round the edge of the screen that moves with the music.",
            icon = Icons.Rounded.GraphicEq,
        )
        // The wallpaper's own settings, outside the app, have no pages to open.
        if (showPickerButton) EdgeCard(settings)
        IdlePictureRow()
        SettingRow(
            label = "Frames a second",
            description = "The most the wallpaper draws. 30 is easier on the battery; more than 60 can make other apps stutter.",
            icon = Icons.Rounded.Speed,
            searchDescription = "Smoothness, frame rate, fps, 60 or 120 Hz screen. Lag, stutter, battery.",
        ) {
            SpicySelect(
                value = settings.wallpaperFrames.name,
                options = FrameLimit.entries.map { it.name },
                labels = FrameLimit.entries.map { it.label },
                onChange = { settings.wallpaperFrames = FrameLimit.valueOf(it) },
            )
        }
        PowerSavingRows(settings)
        SettingRow(
            label = "Canvas",
            description = canvasStatus ?: "No track has played yet with the wallpaper on.",
            icon = Icons.Rounded.Movie,
        )
        SettingRow(
            label = "Animated cover",
            description = appleStatus ?: "No track has played yet with the wallpaper on.",
            icon = Icons.Rounded.Movie,
        )
    }
}

/**
 * Device → Lyrics notification: the line being sung in an ongoing notification, which apps with
 * a dynamic island (Essentials) and Android 16's Live Updates show at the top of the screen.
 */
@Composable
internal fun LyricsNotificationSection(settings: AppSettings) {
    val context = LocalContext.current
    val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        LyricsNotificationService.sync(context)
    }
    SettingsSection("Lyrics notification") {
        ToggleRow(
            label = "Lyrics in a notification",
            checked = settings.lyricsNotification,
            onCheckedChange = { on ->
                settings.lyricsNotification = on
                if (on && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    LyricsNotificationService.sync(context)
                }
            },
            description = "The line being sung, live, for dynamic islands like Essentials and Live Updates.",
            icon = Icons.Rounded.Notifications,
        )
        ToggleRow(
            label = "Lyrics on the Essentials island",
            checked = settings.essentialsIsland,
            onCheckedChange = { settings.essentialsIsland = it },
            description = "With Essentials installed, allow Spicy Lyrics in its Island settings: the pill shows the line being sung, and expanding it shows the lyrics word-synced, with controls.",
            icon = Icons.Rounded.PictureInPictureAlt,
        )
        if (settings.essentialsIsland) {
            SettingRow(
                label = "Island lyrics",
                description = if (settings.islandBehaviour == "Always") {
                    "Always shown while a song plays, ahead of the island's other items (calls and notifications still come first); the others share what room is left."
                } else {
                    "Placed by the order in Essentials' Island settings, like its other items."
                },
                icon = Icons.Rounded.Tune,
            ) {
                SpicySelect(
                    value = settings.islandBehaviour,
                    options = listOf("Always", "Order"),
                    labels = listOf("Always on top", "Island order"),
                    onChange = { settings.islandBehaviour = it },
                )
            }
            SettingRow(
                label = "Lyrics width in the island",
                description = "How much of the line the pill shows at once, in letters; the rest scrolls in as it's sung. Narrower fits beside the clock and other icons.",
                icon = Icons.Rounded.Straighten,
                stacked = true,
            ) {
                SpicyBipolarSlider(
                    value = settings.islandWidth,
                    range = 6..28,
                    step = 1,
                    onValueChange = { settings.islandWidth = it },
                    default = 12,
                )
            }
            ToggleRow(
                label = "Cover in the island",
                checked = settings.islandCover,
                onCheckedChange = { settings.islandCover = it },
                description = "The song's cover beside the lyrics in the pill. Off by default, as Essentials shows its own cover bubble.",
                icon = Icons.Rounded.Image,
            )
        }
    }
}

/** Opens Android's "Display over other apps" page for this app. */
internal fun askOverlayPermission(context: android.content.Context) {
    runCatching {
        context.startActivity(
            android.content.Intent(
                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:" + context.packageName),
            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

/** Back from a permission page: the overlay and the always-on display start (or stop) to match. */
@Composable
internal fun ResyncOnResume() {
    val context = LocalContext.current
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    androidx.compose.runtime.DisposableEffect(lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                LyricsOverlayService.sync(context)
                AlwaysOnService.sync(context)
                EdgeEverywhere.sync(context)
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
}

/** Opens the screen edge visualizer's page. */
@Composable
internal fun EdgeCard(settings: AppSettings) {
    SubPageCard {
        SubPageRow(
            SettingsPage.ScreenEdge,
            Icons.Rounded.GraphicEq,
            "${settings.edgeStyle.label} · ${settings.edgeColor.label.lowercase()} · styles, colour, size",
        )
    }
}

/**
 * Power saving for the wallpaper and the music haptics: when (never, with the phone's battery
 * saver, always), and what goes then. Each cut is its own switch.
 */
@Composable
private fun PowerSavingRows(settings: AppSettings) {
    SettingRow(
        label = "Power saving",
        description = when (settings.wallpaperPowerSaving) {
            PowerSaving.Off -> "The wallpaper and haptics always run in full."
            PowerSaving.BatterySaver -> "Cuts what's picked under More options while the phone's battery saver is on."
            PowerSaving.Always -> "Always cuts what's picked under More options."
        },
        icon = Icons.Rounded.BatterySaver,
    ) {
        SpicySelect(
            value = settings.wallpaperPowerSaving.name,
            options = PowerSaving.entries.map { it.name },
            labels = PowerSaving.entries.map { it.label },
            onChange = { settings.wallpaperPowerSaving = PowerSaving.valueOf(it) },
        )
    }
    val on = settings.wallpaperPowerSaving != PowerSaving.Off
    MoreOptions("Power saving cuts: videos, light, haptics") {
        ToggleRow(
            label = "Stop the Canvas video",
            checked = settings.wallpaperSaveNoCanvas,
            onCheckedChange = { settings.wallpaperSaveNoCanvas = it },
            description = "The blurred still cover shows behind instead.",
            icon = Icons.Rounded.Movie,
            enabled = on && !settings.wallpaperSaveStopAll,
        )
        ToggleRow(
            label = "Stop the animated cover",
            checked = settings.wallpaperSaveNoAnimatedCover,
            onCheckedChange = { settings.wallpaperSaveNoAnimatedCover = it },
            description = "The still album cover shows instead.",
            icon = Icons.Rounded.Album,
            enabled = on && !settings.wallpaperSaveStopAll,
        )
        ToggleRow(
            label = "Stop the screen edge visualizer",
            checked = settings.wallpaperSaveNoEdge,
            onCheckedChange = { settings.wallpaperSaveNoEdge = it },
            icon = Icons.Rounded.GraphicEq,
            enabled = on && !settings.wallpaperSaveStopAll,
        )
        ToggleRow(
            label = "Fewer frames",
            checked = settings.wallpaperSaveFrames,
            onCheckedChange = { settings.wallpaperSaveFrames = it },
            description = "30 a second at most: half the drawing, and a little less smooth.",
            icon = Icons.Rounded.Speed,
            enabled = on && !settings.wallpaperSaveStopAll,
        )
        ToggleRow(
            label = "Simpler lyrics animation",
            checked = settings.wallpaperSaveSimpler,
            onCheckedChange = { settings.wallpaperSaveSimpler = it },
            description = "No glow, distance blur or word lift on the lyrics.",
            icon = Icons.Rounded.AutoAwesomeMotion,
            enabled = on && !settings.wallpaperSaveStopAll,
        )
        ToggleRow(
            label = "Line by line",
            checked = settings.wallpaperSaveLineByLine,
            onCheckedChange = { settings.wallpaperSaveLineByLine = it },
            description = "Each line lights up whole instead of word by word.",
            icon = Icons.Rounded.ViewHeadline,
            enabled = on && !settings.wallpaperSaveStopAll,
        )
        ToggleRow(
            label = "Stop everything",
            checked = settings.wallpaperSaveStopAll,
            onCheckedChange = { settings.wallpaperSaveStopAll = it },
            description = "Shows your picture for when nothing plays (or a still frame without one), with nothing moving.",
            icon = Icons.Rounded.Wallpaper,
            enabled = on,
        )
        ToggleRow(
            label = "Stop the haptics",
            checked = settings.wallpaperSaveNoHaptics,
            onCheckedChange = { settings.wallpaperSaveNoHaptics = it },
            description = "No vibrations to the music, in the app or in the background.",
            icon = Icons.Rounded.Vibration,
            enabled = on,
        )
    }
}

/** The picture the wallpaper shows while nothing plays, and the lock screen panel with it: pick one, or remove it. */
@Composable
internal fun IdlePictureRow(
    label: String = "When nothing plays",
    chosen: String = "Your picture shows while no song plays or it's paused.",
    none: String = "Pick a picture to show while no song plays or it's paused.",
) {
    val context = LocalContext.current
    var picked by remember { mutableStateOf(WallpaperIdlePicture.isSet(context)) }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val saved = withContext(Dispatchers.IO) { WallpaperIdlePicture.save(context, uri) }
            picked = picked || saved
        }
    }
    SettingRow(
        label = label,
        description = if (picked) chosen else none,
        icon = Icons.Rounded.Image,
    ) {
        if (picked) {
            SpicyButton("Remove", onClick = {
                WallpaperIdlePicture.remove(context)
                picked = false
            })
        } else {
            SpicyButton("Choose", onClick = { picker.launch("image/*") })
        }
    }
}

/** Opens the system picker straight onto this app's live wallpaper. */
internal fun openWallpaperPicker(context: Context) {
    val component = ComponentName(context, SpicyWallpaperService::class.java)
    val direct = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
        .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, component)
    if (!runCatching { context.startActivity(direct) }.isSuccess) {
        runCatching { context.startActivity(Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)) }
    }
}
