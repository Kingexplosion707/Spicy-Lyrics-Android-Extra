package com.tx24.spicyplayer.ui.settings

import android.os.Build
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.FormatSize
import androidx.compose.material.icons.rounded.Gradient
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.material.icons.rounded.PictureInPictureAlt
import androidx.compose.material.icons.rounded.Rectangle
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Swipe
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.ViewDay
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tx24.spicyplayer.overlay.HideBar
import com.tx24.spicyplayer.overlay.LyricsOverlayService
import com.tx24.spicyplayer.overlay.OverlayColor
import com.tx24.spicyplayer.overlay.OverlaySize
import com.tx24.spicyplayer.overlay.OverlayStyle
import com.tx24.spicyplayer.overlay.OverlayTap
import com.tx24.spicyplayer.overlay.PhoneBar
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.shade.system.ShadeShell
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Device → Lyrics overlay: the lyrics floating over other apps, drawn as on the lyrics screen.
 * Turning it on asks for "Display over other apps" first when it's missing. How it looks, and what
 * touching it does, are on pages of their own.
 */
@Composable
internal fun LyricsOverlaySection(settings: AppSettings) {
    val context = LocalContext.current
    ResyncOnResume()
    SettingsSection("Lyrics overlay") {
        ToggleRow(
            label = "Lyrics overlay",
            checked = settings.lyricsOverlay,
            onCheckedChange = { on ->
                settings.lyricsOverlay = on
                if (on && !android.provider.Settings.canDrawOverlays(context)) askOverlayPermission(context)
                LyricsOverlayService.sync(context)
            },
            description = "The lyrics float over your other apps, word by word, in your lyrics style. Drag to move.",
            icon = Icons.Rounded.PictureInPictureAlt,
        )
        SettingRow(
            label = "Overlay style",
            description = if (settings.overlayStyle == OverlayStyle.StatusBar) "One line in the status bar, filling word by word, clear of the camera."
                else "The lyrics as on the lyrics screen, in a floating panel you can drag anywhere, up to the top of the screen.",
            icon = Icons.Rounded.ViewDay,
            enabled = settings.lyricsOverlay,
        ) {
            SpicySelect(
                value = settings.overlayStyle.name,
                options = OverlayStyle.entries.map { it.name },
                labels = OverlayStyle.entries.map { it.label },
                onChange = { settings.overlayStyle = OverlayStyle.valueOf(it) },
            )
        }
        val inStatusBar = settings.overlayStyle == OverlayStyle.StatusBar
        if (inStatusBar) HideClockRow(settings)
        if (inStatusBar || settings.overlayHideBar != HideBar.Off) HideBarRow(settings)
        SubPageCard {
            if (inStatusBar) {
                SubPageRow(
                    SettingsPage.StatusBarLyrics,
                    Icons.Rounded.FormatSize,
                    "Text ${settings.overlayBarSize}% · ${settings.overlayBarSide.label} · what it shows",
                )
                GroupDivider()
            }
            SubPageRow(
                SettingsPage.OverlayLook,
                Icons.Rounded.Palette,
                "${settings.overlayColor.label} · " + if (inStatusBar) "glow, brightness, opacity" else "${settings.overlaySize.label.lowercase()} · glow, panel, corners",
            )
            GroupDivider()
            SubPageRow(
                SettingsPage.OverlayTouch,
                Icons.Rounded.TouchApp,
                (if (settings.overlayTap == OverlayTap.Nothing) "Taps" else "Tap: ${settings.overlayTap.label.lowercase()}") + " · locking it · when it hides",
            )
        }
    }
}

/** Device → Overlay look: the lyrics' colour and glow, and the panel they're on. */
@Composable
internal fun OverlayLookContent(settings: AppSettings) {
    val inStatusBar = settings.overlayStyle == OverlayStyle.StatusBar
    SettingRow(
        label = "Lyrics colour",
        description = "The lyrics' colour in the overlay. From the cover takes it from the song's art.",
        icon = Icons.Rounded.Palette,
    ) {
        SpicySelect(
            value = settings.overlayColor.name,
            options = OverlayColor.entries.map { it.name },
            labels = OverlayColor.entries.map { it.label },
            onChange = { settings.overlayColor = OverlayColor.valueOf(it) },
        )
    }
    ToggleRow(
        label = "Glow",
        checked = settings.overlayGlow,
        onCheckedChange = { settings.overlayGlow = it },
        description = "A soft glow around the words being sung.",
        icon = Icons.Rounded.AutoAwesome,
    )
    Steps(
        "Glow strength", "How bright and wide the overlay's glow is.", Icons.Rounded.AutoAwesome,
        listOf(50, 75, 100, 150, 200, 250, 300), settings.overlayGlowStrength, usual = 100, enabled = settings.overlayGlow,
    ) { settings.overlayGlowStrength = it }
    Steps(
        "Text brightness", "Brighter lyrics, the words not yet sung included, for a busy screen behind them.", Icons.Rounded.Opacity,
        listOf(100, 125, 150, 175, 200), settings.overlayBrightness, usual = 100,
    ) { settings.overlayBrightness = it }
    Steps(
        "Lyrics opacity", "How solid the overlay's lyrics are.", Icons.Rounded.Opacity,
        listOf(100, 85, 70, 55, 40, 25), settings.overlayLyricsOpacity,
    ) { settings.overlayLyricsOpacity = it }
    // The status bar style has its own size and place, on its own page.
    if (inStatusBar) return
    SettingRow(
        label = "Overlay size",
        description = "How tall the overlay is and how big its lyrics are.",
        icon = Icons.Rounded.FormatSize,
    ) {
        SpicySelect(
            value = settings.overlaySize.name,
            options = OverlaySize.entries.map { it.name },
            labels = OverlaySize.entries.map { it.label },
            onChange = { settings.overlaySize = OverlaySize.valueOf(it) },
        )
    }
    Steps(
        "Overlay width", "How much of the screen's width it takes.", Icons.Rounded.SwapHoriz,
        listOf(60, 75, 85, 94, 100), settings.overlayWidth,
    ) { settings.overlayWidth = it }
    SettingsSection("Panel") {
        ToggleRow(
            label = "Backdrop",
            checked = settings.overlayBackdrop,
            onCheckedChange = { settings.overlayBackdrop = it },
            description = "A dark rounded panel behind the lyrics, so they read over anything.",
            icon = Icons.Rounded.Rectangle,
        )
        ToggleRow(
            label = "Colour from the cover",
            checked = settings.overlayBackdropCover,
            onCheckedChange = { settings.overlayBackdropCover = it },
            description = "The panel in a deep shade of the song's own colour instead of black.",
            icon = Icons.Rounded.ColorLens,
            enabled = settings.overlayBackdrop,
        )
        Steps(
            "Backdrop opacity", "How solid the panel behind the lyrics is.", Icons.Rounded.Gradient,
            listOf(15, 30, 45, 60, 75, 90, 100), settings.overlayBackdropOpacity, enabled = settings.overlayBackdrop,
        ) { settings.overlayBackdropOpacity = it }
        SettingRow(
            label = "Corners",
            description = "How round the panel is. 0 makes it square.",
            icon = Icons.Rounded.RoundedCorner,
            enabled = settings.overlayBackdrop,
            stacked = true,
        ) {
            SpicyBipolarSlider(
                value = settings.overlayCorners, range = OVERLAY_CORNERS, step = 2,
                onValueChange = { settings.overlayCorners = it }, default = 24, unit = "dp",
            )
        }
    }
}

/** Device → Overlay touches: what a tap or a swipe on it does, and when it steps aside. */
@Composable
internal fun OverlayTouchContent(settings: AppSettings) {
    val inStatusBar = settings.overlayStyle == OverlayStyle.StatusBar
    val reached = !settings.overlayClickThrough
    // The status bar style's own size is a slider.
    val taps = OverlayTap.entries.filter { !inStatusBar || it != OverlayTap.Size }
    SettingRow(
        label = "Tap",
        description = when {
            !reached -> "Touches pass through it now, so it can't be tapped."
            inStatusBar -> "What a tap on the line does. Taps in the status bar itself go to Android: move the line down below it."
            else -> "What a tap on the overlay does."
        },
        icon = Icons.Rounded.TouchApp,
        enabled = reached,
    ) { TapSelect(settings.overlayTap, taps) { settings.overlayTap = it } }
    SettingRow(
        label = "Double tap",
        description = "What two quick taps do. With one set, a single tap waits a moment to be sure.",
        icon = Icons.Rounded.TouchApp,
        enabled = reached,
    ) { TapSelect(settings.overlayDoubleTap, taps) { settings.overlayDoubleTap = it } }
    ToggleRow(
        label = "Swipe to skip",
        checked = settings.overlaySwipe,
        onCheckedChange = { settings.overlaySwipe = it },
        description = if (inStatusBar) "Swipe the line left for the next song, right for the one before."
            else "Locked in place, swipe it left for the next song, right for the one before.",
        icon = Icons.Rounded.Swipe,
        enabled = reached && (inStatusBar || settings.overlayLocked),
    )
    ToggleRow(
        label = "Lock in place",
        checked = settings.overlayLocked,
        onCheckedChange = { settings.overlayLocked = it },
        description = "It can't be dragged by accident.",
        icon = Icons.Rounded.Lock,
        enabled = !inStatusBar,
    )
    ToggleRow(
        label = "Touches pass through",
        checked = settings.overlayClickThrough,
        onCheckedChange = { settings.overlayClickThrough = it },
        description = "Taps reach the app under it. It can't be moved then, and shows slightly see-through, as Android requires.",
        icon = Icons.Rounded.TouchApp,
    )
    SettingsSection("When it hides") {
        ToggleRow(
            label = "Hide when paused",
            checked = settings.overlayHideWhenPaused,
            onCheckedChange = { settings.overlayHideWhenPaused = it },
            description = "Goes away a moment after the music pauses, and comes back when it plays.",
            icon = Icons.Rounded.PauseCircle,
        )
        ToggleRow(
            label = "Hide on the home screen",
            checked = settings.overlayHideOnWallpaper,
            onCheckedChange = { settings.overlayHideOnWallpaper = it },
            description = "Steps aside while the Spicy live wallpaper is showing, since it has the lyrics already.",
            icon = Icons.Rounded.Wallpaper,
        )
        ToggleRow(
            label = "Hide in landscape",
            checked = settings.overlayHideInLandscape,
            onCheckedChange = { settings.overlayHideInLandscape = it },
            description = "Out of the way of videos and games turned sideways.",
            icon = Icons.Rounded.ScreenRotation,
        )
    }
}

@Composable
private fun TapSelect(value: OverlayTap, taps: List<OverlayTap>, onChange: (OverlayTap) -> Unit) {
    SpicySelect(
        value = (value.takeIf { it in taps } ?: OverlayTap.Nothing).name,
        options = taps.map { it.name },
        labels = taps.map { it.label },
        onChange = { onChange(OverlayTap.valueOf(it)) },
    )
}

/** A percentage picked from [steps]; [usual] is called Normal. */
@Composable
private fun Steps(
    label: String, description: String, icon: ImageVector, steps: List<Int>, value: Int, usual: Int? = null, enabled: Boolean = true, onChange: (Int) -> Unit,
) {
    SettingRow(label = label, description = description, icon = icon, enabled = enabled) {
        SpicySelect(
            value = steps.minBy { kotlin.math.abs(it - value) }.toString(),
            options = steps.map { it.toString() },
            labels = steps.map { if (it == usual) "Normal" else "$it%" },
            onChange = { onChange(it.toInt()) },
        )
    }
}

/**
 * Status bar style: hide the system clock while the lyrics show, so they sit in its place. The
 * permission it needs is granted once through Shizuku.
 */
@Composable
private fun HideClockRow(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var canWrite by remember { mutableStateOf(StatusBarClock.canWrite(context)) }
    var message by remember { mutableStateOf<String?>(null) }
    if (canWrite) {
        ToggleRow(
            label = "Replace the clock",
            checked = settings.overlayHideClock,
            onCheckedChange = { settings.overlayHideClock = it },
            description = "The status bar clock hides while the lyrics show, so they take its place. It comes back when they stop.",
            icon = Icons.Rounded.Schedule,
            enabled = settings.lyricsOverlay,
        )
    } else {
        SettingRow(
            label = "Replace the clock",
            description = message ?: "With Shizuku running, hide the status bar clock while the lyrics show so they take its place.",
            icon = Icons.Rounded.Schedule,
            enabled = settings.lyricsOverlay,
        ) {
            SpicyButton("Set up", onClick = {
                scope.launch {
                    val result = StatusBarClock.grantWithShizuku(context)
                    message = result.message
                    canWrite = StatusBarClock.canWrite(context)
                    if (canWrite) settings.overlayHideClock = true
                }
            })
        }
    }
}

/** Hide Android's own status bar, so the lyrics have it to themselves: through Shizuku, for as long as this app runs. */
@Composable
private fun HideBarRow(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var look by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { look++; onPauseOrDispose { } }
    val ready = remember(look) { ShadeShell.ready }
    val hide = settings.overlayHideBar
    SettingRow(
        label = "Hide Android's status bar",
        description = when {
            hide == HideBar.Off && PhoneBar.stuck -> "Shizuku has stopped, so Android's status bar comes back when Shizuku runs again or this app restarts."
            hide == HideBar.Off && !ready -> "Hides the clock, notification icons, signal and battery, so your lyrics have the space. Needs Shizuku running."
            hide == HideBar.Off -> "Hides the clock, notification icons, signal and battery, so your lyrics have the space."
            ShadeShell.refused -> "Shizuku turned Spicy Lyrics down before. Allow it in Shizuku's own list of apps."
            !ready -> "Waiting for Shizuku. The status bar hides once it runs and allows Spicy Lyrics."
            hide == HideBar.Lyrics -> "Hidden while the lyrics show in it, and back when they stop. The camera and microphone dot still shows."
            else -> "Hidden everywhere: in every app, at home and on the lock screen. ${if (Build.VERSION.SDK_INT >= 37) "Android still shows the camera and microphone dot and a call's timer." else "Only the camera and microphone dot still shows."} It comes back when you switch this off, or if the app stops."
        },
        icon = Icons.Rounded.VisibilityOff,
    ) {
        SpicySelect(
            value = hide.name,
            options = HideBar.entries.map { it.name },
            labels = HideBar.entries.map { it.label },
            onChange = { picked ->
                settings.overlayHideBar = HideBar.valueOf(picked)
                scope.launch {
                    if (settings.overlayHideBar != HideBar.Off && !ShadeShell.ready && ShadeShell.running && !ShadeShell.refused) StatusBarClock.requestShizukuPermission()
                    PhoneBar.start(context)
                    look++
                    delay(400)
                    look++
                }
            },
        )
    }
    // Android 16 brought them.
    if (hide != HideBar.Off && Build.VERSION.SDK_INT >= 36) ToggleRow(
        label = "Hide live updates too",
        checked = settings.overlayHideLive,
        onCheckedChange = { settings.overlayHideLive = it },
        description = "Hides the small chips apps put in the status bar, like a delivery or a timer. Their notifications stay in your panel. It switches off Live updates for those apps in Android, and switches it back on when the status bar comes back.",
        icon = Icons.Rounded.NotificationsOff,
    )
}
