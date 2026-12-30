package com.tx24.spicyplayer.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FormatPaint
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.SwipeDown
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.ViewAgenda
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
import com.tx24.spicyplayer.shade.ShadeLayout
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.system.ShadeService
import com.tx24.spicyplayer.shade.system.ShadeShell
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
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
    if (settings.shadeOn && allowed) LookNow(settings.shadeDuo)
    DuoSwitch(settings)
    // The two panels are always liquid glass.
    if (!settings.shadeDuo) SettingRow(label = "Style", description = settings.shadeStyle.description, icon = Icons.Rounded.Palette) {
        Pick(settings.shadeStyle, ShadeStyle.entries, { it.label }) { settings.shadeStyle = it }
    }
    SubPageCard {
        SubPageRow(SettingsPage.ShadeLooks, Icons.Rounded.AutoAwesome, "Whole looks to start from, and your own to keep")
        GroupDivider()
        if (settings.shadeDuo) {
            SubPageRow(SettingsPage.ShadeDuo, Icons.Rounded.Splitscreen, "The dividing line, the music wallpaper, lyrics and player")
            GroupDivider()
        }
        SubPageRow(SettingsPage.ShadeLock, Icons.Rounded.Lock, "Your notifications as the phone's lock screen")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeLook, Icons.Rounded.FormatPaint, "Colours, glass, blur, corners and letters")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeLayout, Icons.Rounded.ViewAgenda, "What shows, in which order, and the room it takes")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeTop, Icons.Rounded.Schedule, "Clock, date, battery and the buttons")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeTiles, Icons.Rounded.GridView, "Shapes, sizes, colours and which sliders")
        GroupDivider()
        SubPageRow(SettingsPage.ShadePlayer, Icons.Rounded.MusicNote, "Canvas, cover, lyrics and seek bar")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeNotes, Icons.Rounded.Notifications, "Order, swipes, privacy and what each one shows")
        GroupDivider()
        SubPageRow(SettingsPage.ShadeGestures, Icons.Rounded.SwipeDown, "How it opens and moves, vibration and the status bar")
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
                shizuku -> "Connected through ${remember { ShadeShell.managerName(context) }}. Wi-Fi, mobile data, Bluetooth, hotspot and the rest switch with one tap" + (if (Build.VERSION.SDK_INT >= 37) ", and the phone's own panel stays shut while you pull this one down." else ".")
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

@Composable
internal fun Permission(label: String, description: String, icon: ImageVector, granted: Boolean, onAllow: () -> Unit) {
    SettingRow(label = label, description = description, icon = icon) {
        SpicyButton(if (granted) "Allowed" else "Allow", onClick = onAllow)
    }
}

internal fun open(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
}

/** Android's accessibility list, scrolled to this app where the phone can. */
internal fun openAccessibility(context: Context) {
    val details = Intent("android.settings.ACCESSIBILITY_DETAILS_SETTINGS").putExtra(Intent.EXTRA_COMPONENT_NAME, ShadeService.component(context).flattenToString())
    if (runCatching { context.startActivity(details) }.isFailure) open(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
}

/** Whether there's a shade to stand in for; the desktop app says no. */
internal const val SHADE_AVAILABLE = true
