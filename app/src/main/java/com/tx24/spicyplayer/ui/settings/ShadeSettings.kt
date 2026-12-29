package com.tx24.spicyplayer.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InvertColors
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.RoundedCorner
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.SwipeDown
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Vibration
import androidx.compose.material.icons.rounded.ViewAgenda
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
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.shade.BarSwipe
import com.tx24.spicyplayer.shade.BarTap
import com.tx24.spicyplayer.shade.NoteOrder
import com.tx24.spicyplayer.shade.PlayerSize
import com.tx24.spicyplayer.shade.ShadeAccent
import com.tx24.spicyplayer.shade.ShadeBackdrop
import com.tx24.spicyplayer.shade.ShadeLayout
import com.tx24.spicyplayer.shade.ShadeMotion
import com.tx24.spicyplayer.shade.ShadeParts
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.ShadeTheme
import com.tx24.spicyplayer.shade.system.ShadeService
import com.tx24.spicyplayer.shade.system.ShadeShell
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.components.ToggleRow
import kotlinx.coroutines.launch

/** Control centre: switching it on, what it's allowed, and its style. */
@Composable
internal fun ShadeContent(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // What's allowed can have changed in Android's settings: looked at again on the way back.
    var look by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { look++; onPauseOrDispose { } }
    val allowed = remember(look, settings.shadeOn) { ShadeService.allowed(context) }
    val readsNotes = remember(look) { context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context) }
    val changesSystem = remember(look) { Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.System.canWrite(context) }
    val shizuku = remember(look) { ShadeShell.ready }
    var note by remember { mutableStateOf<String?>(null) }
    var check by remember { mutableStateOf<String?>(null) }
    var checking by remember { mutableStateOf(false) }

    ToggleRow(
        label = "Control centre",
        checked = settings.shadeOn,
        onCheckedChange = { on ->
            settings.shadeOn = on
            note = null
            if (!on) ShadeService.turnOff(context) else scope.launch {
                // Shizuku can allow it here and now; otherwise it's switched on by hand in Android's settings.
                if (!ShadeService.turnOn(context) && ShadeShell.running && StatusBarClock.grantWithShizuku(context) == StatusBarClock.Grant.Ok) ShadeService.turnOn(context)
                look++
                if (!ShadeService.allowed(context)) openAccessibility(context)
            }
        },
        description = when {
            note != null -> note
            settings.shadeOn && allowed -> "On: pull down from the top of the screen. Switching this off brings your phone's own shade straight back."
            settings.shadeOn -> "One step left: allow it below."
            ShadeService.trippedOff(context) -> "It switched itself off after crashing twice, so your phone's own shade is back. Switch it on to try again."
            else -> "Pull down for your tiles, notifications and music in one panel, in place of the phone's own shade."
        },
        searchDescription = "Replace the notification shade and quick settings with the app's own control centre, notification centre.",
        icon = Icons.Rounded.SwipeDown,
    )
    if (settings.shadeOn && allowed) SettingRow(
        label = "Look at it now", description = "Opens it here, as a pull from the top does.", icon = Icons.Rounded.Dashboard,
    ) { SpicyButton("Open", onClick = { if (!ShadeService.show()) note = "Android is still starting it. Try again in a moment." }) }
    SettingRow(label = "Style", description = settings.shadeStyle.description, icon = Icons.Rounded.Palette) {
        Pick(settings.shadeStyle, ShadeStyle.entries, { it.label }) { settings.shadeStyle = it }
    }
    SubPageCard {
        SubPageRow(SettingsPage.ShadeLook, Icons.Rounded.FormatPaint, "Light or dark, colours, glass and motion")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeLayout, Icons.Rounded.ViewAgenda, "Parts, tiles, clock and the music player")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeNotes, Icons.Rounded.Notifications, "Order, history and the status bar's gestures")
    }
    SettingsSection("What it's allowed") {
        Permission(
            "Over the status bar", "Needed. Android calls this accessibility: it catches the pull, draws the panel and pictures the screen behind it for the blur. Nothing it sees is kept or sent.",
            Icons.Rounded.AccessibilityNew, allowed,
        ) { openAccessibility(context) }
        Permission(
            "Notifications", "Shows and clears your notifications in it. The music player uses this too.", Icons.Rounded.Notifications, readsNotes,
        ) { open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
        Permission(
            "System settings", "For the brightness slider, auto-rotate and the screen timeout.", Icons.Rounded.BrightnessMedium, changesSystem,
        ) { open(context, Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))) }
        Permission(
            "Shizuku",
            when {
                shizuku -> "Connected through ${remember { ShadeShell.managerName(context) }}. Wi-Fi, mobile data, Bluetooth, hotspot and the rest switch with one tap."
                ShadeShell.refused -> "It turned Spicy Lyrics down before, so it won't ask again. Allow it in its own list of apps."
                ShadeShell.running -> "Running, and hasn't allowed Spicy Lyrics yet. The Wi-Fi, mobile data, Bluetooth and hotspot tiles need it."
                else -> "Not running. The Wi-Fi, mobile data, Bluetooth and hotspot tiles need it, and so do most of the others Android keeps to itself."
            },
            Icons.Rounded.Terminal, shizuku,
        ) {
            scope.launch {
                if (ShadeShell.running && !ShadeShell.refused) StatusBarClock.requestShizukuPermission()
                else ShadeShell.openManager(context)?.let { open(context, it) } ?: run { note = "Shizuku isn't running. Start it in the Shizuku app, then try again." }
                look++
            }
        }
        if (shizuku) SettingRow(label = "Check the tiles", description = check ?: "Asks the phone how each one stands, and switches nothing.", icon = Icons.Rounded.FactCheck) {
            SpicyButton(if (checking) "Checking" else "Check", enabled = !checking, onClick = {
                checking = true
                scope.launch { check = ShadeShell.check(context); checking = false }
            })
        }
    }
}

private val ACCENTS = listOf("#5B8CFF", "#8E6BFF", "#E0559A", "#FF6B5B", "#F2A33A", "#3DBE7B", "#2FB6C6")

/** Control centre → Look. */
@Composable
internal fun ShadeLookContent(settings: AppSettings) {
    SettingRow(label = "Light or dark", description = "Like the phone follows Android's dark theme.", icon = Icons.Rounded.LightMode) {
        Pick(settings.shadeTheme, ShadeTheme.entries, { it.label }) { settings.shadeTheme = it }
    }
    SettingRow(label = "Accent", description = "The colour of what's switched on. By style uses the song's for Spicy and your wallpaper's for the rest.", icon = Icons.Rounded.Palette) {
        Pick(settings.shadeAccent, ShadeAccent.entries, { it.label }) { settings.shadeAccent = it }
    }
    if (settings.shadeAccent == ShadeAccent.Custom) SettingRow(label = "Accent colour", description = "Any colour, as #RRGGBB.", icon = Icons.Rounded.Palette, stacked = true) {
        CustomColorPicker(settings.shadeAccentColor, ACCENTS) { settings.shadeAccentColor = it }
    }
    SettingRow(label = "Behind the cards", description = settings.shadeBackdrop.description, icon = Icons.Rounded.Wallpaper) {
        Pick(settings.shadeBackdrop, ShadeBackdrop.entries, { it.label }) { settings.shadeBackdrop = it }
    }
    ShadeSlider("Clearness", "How see-through the cards are.", Icons.Rounded.InvertColors, settings.shadeClear, 0..100, 60, 5) { settings.shadeClear = it }
    ShadeSlider("Corners", "Rounder or squarer cards and tiles.", Icons.Rounded.RoundedCorner, settings.shadeRound, SHADE_ROUND, 100, 5) { settings.shadeRound = it }
    SettingRow(
        label = "How it opens",
        description = when (settings.shadeMotion) {
            ShadeMotion.Cascade -> "Each card drops in just after the one above it."
            ShadeMotion.Slide -> "The whole panel slides down with your finger."
            ShadeMotion.Bloom -> "It grows from where your finger started."
            ShadeMotion.Fade -> "It fades in where it is."
        },
        icon = Icons.Rounded.Animation,
    ) { Pick(settings.shadeMotion, ShadeMotion.entries, { it.label }) { settings.shadeMotion = it } }
    ToggleRow("Vibration", settings.shadeHaptics, { settings.shadeHaptics = it }, description = "A light tick on switches, sliders and opening.", icon = Icons.Rounded.Vibration)
}

/** Control centre → Layout. */
@Composable
internal fun ShadeLayoutContent(settings: AppSettings) {
    SettingRow(label = "Notifications and controls", description = settings.shadeLayout.description, icon = Icons.Rounded.ViewAgenda) {
        Pick(settings.shadeLayout, ShadeLayout.entries, { it.label }) { settings.shadeLayout = it }
    }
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
    }
    SettingsSection("Tiles and clock") {
        ShadeSlider("Tiles across", "Move, resize, add and remove tiles with the pencil in the control centre itself.", Icons.Rounded.GridView, settings.shadeColumns, SHADE_COLUMNS, 4, 1, unit = null) { settings.shadeColumns = it }
        ToggleRow("Names under small tiles", settings.shadeTileLabels, { settings.shadeTileLabels = it }, description = "Off shows only their icons.", icon = Icons.Rounded.Label)
        ToggleRow("Large clock", settings.shadeBigClock, { settings.shadeBigClock = it }, description = "Off makes the clock small, for more room.", icon = Icons.Rounded.Schedule)
        ToggleRow("Sliders side by side", settings.shadeSlidersBeside, { settings.shadeSlidersBeside = it }, description = "Brightness and volume share one row.", icon = Icons.Rounded.SwapHoriz)
    }
    SettingsSection("Music player") {
        SettingRow(label = "Size", description = settings.shadePlayerSize.description, icon = Icons.Rounded.MusicNote) {
            Pick(settings.shadePlayerSize, PlayerSize.entries, { it.label }) { settings.shadePlayerSize = it }
        }
        ToggleRow("Canvas behind it", settings.shadeCanvas, { settings.shadeCanvas = it }, description = "Plays the song's looping video in the player, where it has one. Rests with the battery saver on.", icon = Icons.Rounded.Movie)
    }
}

/** Control centre → Notifications and gestures. */
@Composable
internal fun ShadeNotesContent(settings: AppSettings) {
    val context = LocalContext.current
    SettingRow(label = "Order", description = settings.shadeNoteOrder.description, icon = Icons.Rounded.Sort) {
        Pick(settings.shadeNoteOrder, NoteOrder.entries, { it.label }) { settings.shadeNoteOrder = it }
    }
    ToggleRow("Cleared lately", settings.shadeHistory, { settings.shadeHistory = it }, description = "Keeps the last 40 you cleared until the phone restarts, only in memory.", icon = Icons.Rounded.History)
    AppList("Kept on top", "Hold a notification to keep its app on top.", settings.shadePinned, context) { settings.shadePinned = it }
    AppList("Made quiet here", "Hold a notification to put its app with the quiet ones. It still arrives as Android has it set.", settings.shadeQuiet, context) { settings.shadeQuiet = it }
    SettingsSection("Opening and the status bar") {
        ToggleRow(
            "Replace it everywhere", settings.shadeReplace, { settings.shadeReplace = it },
            description = "Also opens this when the phone's shade is opened another way, like a swipe on the home screen. The lock screen keeps the phone's own.", icon = Icons.Rounded.SwipeDown,
        )
        SettingRow(label = "Swipe along the status bar", description = "Sideways, without opening anything.", icon = Icons.Rounded.SwapHoriz) {
            Pick(settings.shadeBarSwipe, BarSwipe.entries, { it.label }) { settings.shadeBarSwipe = it }
        }
        SettingRow(label = "Double tap the status bar", description = "Two quick taps in the same place.", icon = Icons.Rounded.TouchApp) {
            Pick(settings.shadeBarDouble, BarTap.entries, { it.label }) { settings.shadeBarDouble = it }
        }
        SettingRow(label = "Hold the status bar", description = "Rest a finger on it for a moment.", icon = Icons.Rounded.TouchApp) {
            Pick(settings.shadeBarHold, BarTap.entries, { it.label }) { settings.shadeBarHold = it }
        }
    }
}

@Composable
private fun <E : Enum<E>> Pick(value: E, all: List<E>, label: (E) -> String, onPick: (E) -> Unit) =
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
private fun ShadeSlider(label: String, description: String, icon: ImageVector, value: Int, range: IntRange, default: Int, step: Int, unit: String? = "%", onChange: (Int) -> Unit) {
    SettingRow(label = label, description = description, icon = icon, stacked = true) {
        SpicyBipolarSlider(value = value, range = range, step = step, onValueChange = onChange, default = default, unit = unit)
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

@Composable
private fun Permission(label: String, description: String, icon: ImageVector, granted: Boolean, onAllow: () -> Unit) {
    SettingRow(label = label, description = description, icon = icon) {
        SpicyButton(if (granted) "Allowed" else "Allow", onClick = onAllow)
    }
}

private fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
}

/** Android's accessibility list, scrolled to this app where the phone can. */
private fun openAccessibility(context: Context) {
    val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, ShadeService.component(context).flattenToString())
    if (runCatching { context.startActivity(details) }.isFailure) open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

/** Whether there's a shade to stand in for; the desktop app says no. */
internal const val SHADE_AVAILABLE = true
