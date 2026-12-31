package com.tx24.spicyplayer.shade.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.ui.graphics.vector.ImageVector
import com.tx24.spicyplayer.shade.tiles.TileId

/** The glyph a tile wears, switched [on] or off. */
internal fun TileId.icon(on: Boolean): ImageVector = when (this) {
    TileId.Internet -> if (on) Icons.Rounded.Wifi else Icons.Rounded.WifiOff
    TileId.MobileData -> Icons.Rounded.SwapVert
    TileId.Bluetooth -> if (on) Icons.Rounded.Bluetooth else Icons.Rounded.BluetoothDisabled
    TileId.Airplane -> Icons.Rounded.AirplanemodeActive
    TileId.Hotspot -> Icons.Rounded.WifiTethering
    TileId.Nfc -> Icons.Rounded.Nfc
    TileId.DataSaver -> Icons.Rounded.DataSaverOn
    TileId.Vpn -> Icons.Rounded.VpnKey
    TileId.Cast -> Icons.Rounded.Cast
    TileId.Location -> Icons.Rounded.LocationOn
    TileId.Sound -> if (on) Icons.Rounded.Notifications else Icons.Rounded.Vibration
    TileId.DoNotDisturb -> Icons.Rounded.DoNotDisturbOn
    TileId.LiveCaption -> Icons.Rounded.ClosedCaption
    TileId.DarkTheme -> Icons.Rounded.Contrast
    TileId.NightLight -> Icons.Rounded.Bedtime
    TileId.ExtraDim -> Icons.Rounded.BrightnessLow
    TileId.AutoBrightness -> Icons.Rounded.BrightnessAuto
    TileId.AlwaysOnDisplay -> Icons.Rounded.Smartphone
    TileId.AutoRotate -> Icons.Rounded.ScreenRotation
    TileId.KeepAwake -> Icons.Rounded.Coffee
    TileId.ScreenTimeout -> Icons.Rounded.HourglassBottom
    TileId.ColorInversion -> Icons.Rounded.InvertColors
    TileId.ColorCorrection -> Icons.Rounded.Palette
    TileId.OneHanded -> Icons.Rounded.BackHand
    TileId.FontSize -> Icons.Rounded.FormatSize
    TileId.LyricsOverlay -> Icons.Rounded.Lyrics
    TileId.LyricsAod -> Icons.Rounded.Nightlight
    TileId.MotionLyrics -> Icons.Rounded.Animation
    TileId.MusicHaptics -> Icons.Rounded.Vibration
    TileId.Romanize -> Icons.Rounded.Translate
    TileId.EdgeLight -> Icons.Rounded.GraphicEq
    TileId.Nearby -> Icons.Rounded.Hearing
    TileId.SleepTimer -> Icons.Rounded.Snooze
    TileId.LyricsNotification -> Icons.Rounded.NotificationsActive
    TileId.OpenLyrics -> Icons.Rounded.MusicNote
    TileId.SavedLines -> Icons.Rounded.Bookmark
    TileId.Stats -> Icons.Rounded.BarChart
    TileId.Flashlight -> if (on) Icons.Rounded.FlashlightOn else Icons.Rounded.FlashlightOff
    TileId.BatterySaver -> Icons.Rounded.BatterySaver
    TileId.Screenshot -> Icons.Rounded.Screenshot
    TileId.ScreenRecord -> Icons.Rounded.RadioButtonChecked
    TileId.Timer -> Icons.Rounded.Timer
    TileId.Alarm -> Icons.Rounded.Alarm
    TileId.Calculator -> Icons.Rounded.Calculate
    TileId.Camera -> Icons.Rounded.PhotoCamera
    TileId.QrScanner -> Icons.Rounded.QrCodeScanner
    TileId.Wallet -> Icons.Rounded.Wallet
    TileId.Home -> Icons.Rounded.Home
    TileId.Assistant -> Icons.Rounded.Assistant
    TileId.Lock -> Icons.Rounded.Lock
    TileId.Power -> Icons.Rounded.PowerSettingsNew
    TileId.PixelPanel -> Icons.Rounded.Dashboard
    TileId.CameraAccess -> if (on) Icons.Rounded.Videocam else Icons.Rounded.VideocamOff
    TileId.MicAccess -> if (on) Icons.Rounded.Mic else Icons.Rounded.MicOff
}
