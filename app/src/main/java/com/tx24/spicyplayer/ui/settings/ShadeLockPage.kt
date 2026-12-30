package com.tx24.spicyplayer.ui.settings

import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.FlashlightOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.tx24.spicyplayer.overlay.StatusBarClock
import com.tx24.spicyplayer.shade.lock.LockBack
import com.tx24.spicyplayer.shade.system.ShadeService
import com.tx24.spicyplayer.shade.system.ShadeShell
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SettingsSection
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.ToggleRow
import kotlinx.coroutines.launch

/** Control centre → Lock screen: the notifications of the iPhone-style panels in place of the phone's lock screen. */
@Composable
internal fun ShadeLockContent(settings: AppSettings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var look by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { look++; onPauseOrDispose { } }
    val allowed = remember(look, settings.lockPanel) { ShadeService.allowed(context) }
    val readsNotes = remember(look) { context.packageName in NotificationManagerCompat.getEnabledListenerPackages(context) }
    // Before Android 8 an app can't have the phone ask for the PIN.
    val can = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    ToggleRow(
        label = "Use as lock screen",
        checked = settings.lockPanel && can,
        onCheckedChange = { on ->
            settings.lockPanel = on
            if (!on) ShadeService.turnLockOff(context) else scope.launch {
                if (!ShadeService.turnLockOn(context) && ShadeShell.running && StatusBarClock.grantWithShizuku(context) == StatusBarClock.Grant.Ok) ShadeService.turnLockOn(context)
                look++
                if (!ShadeService.allowed(context)) openAccessibility(context)
            }
        },
        description = when {
            !can -> "Needs Android 8 or newer."
            settings.lockPanel && allowed -> "On: lock your phone to see it. Swipe up to unlock."
            settings.lockPanel -> "One step left: allow it below."
            ShadeService.trippedOff(context, ShadeService.LOCK, ShadeService.LOCK_CRASHES) -> "It switched itself off after crashing twice, so your phone's own lock screen is back. Switch it on to try again."
            else -> "The iPhone-style notification panel when you wake your phone. Works with the control centre on or off."
        },
        searchDescription = "Replace the lock screen with the notification panel, like iOS on an iPhone, lockscreen.",
        icon = Icons.Rounded.Lock,
        enabled = can,
    )
    val on = settings.lockPanel && can
    SettingRow(
        label = "Your lock stays Android's",
        description = "Your PIN, fingerprint, face and the Emergency button work as before. This only shows over them, and steps aside for calls, alarms and the camera.",
        icon = Icons.Rounded.Security,
    ) {}
    SettingsSection("Look") {
        SettingRow(label = "Background", description = settings.lockPanelBack.description, icon = Icons.Rounded.Wallpaper, enabled = on) {
            Pick(settings.lockPanelBack, LockBack.entries, { it.label }) { settings.lockPanelBack = it }
        }
        if (settings.lockPanelBack == LockBack.Auto || settings.lockPanelBack == LockBack.Picture) IdlePictureRow(
            label = "Picture",
            chosen = "Shows here and on the live wallpaper while nothing plays.",
            none = "Android doesn't let apps see your wallpaper, so pick a picture here. The live wallpaper shows it too.",
        )
        ToggleRow("Notifications", settings.lockPanelNotes, { settings.lockPanelNotes = it }, description = "Off leaves the clock and the music.", icon = Icons.Rounded.Notifications, enabled = on)
        ToggleRow("Flashlight and camera", settings.lockPanelCorners, { settings.lockPanelCorners = it }, description = "In the bottom corners.", icon = Icons.Rounded.FlashlightOn, enabled = on)
        SettingRow(
            label = "Private notifications",
            description = "Follows your phone: what Android hides on its lock screen is hidden here until you unlock.",
            icon = Icons.Rounded.VisibilityOff,
        ) { SpicyButton("Open", onClick = { open(context, Intent("android.settings.NOTIFICATION_SETTINGS")) }) }
    }
    SubPageCard {
        SubPageRow(SettingsPage.AlwaysOn, Icons.Rounded.NightsStay, "This app's or your phone's own: either shows as before, and waking the phone brings up the panel")
    }
    SettingsSection("What it's allowed") {
        Permission(
            "Over the lock screen", "Needed. Android calls this accessibility: it draws the panel, and notices what else opens so it can step aside. Nothing it sees is kept or sent.",
            Icons.Rounded.AccessibilityNew, allowed,
        ) { openAccessibility(context) }
        Permission(
            "Notifications", "Shows your notifications in it. The music player uses this too.", Icons.Rounded.Notifications, readsNotes,
        ) { open(context, Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }
}
