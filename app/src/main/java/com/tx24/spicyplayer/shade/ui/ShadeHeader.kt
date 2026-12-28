package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Alarm
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Clock, date, weather, the next alarm and the battery, with the panel's own buttons. */
@Composable
internal fun ShadeHeader(model: ShadeModel, actions: ShadeActions, modifier: Modifier = Modifier) {
    val face = model.header
    val look = LocalShadeLook.current
    Row(modifier.fillMaxWidth().padding(start = 6.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Words(
                face.time, Modifier.pressable("Open the clock", shrink = 0.97f, onTap = actions::openClock),
                size = if (model.bigClock) 46.sp else 26.sp, weight = if (model.bigClock) FontWeight.Light else FontWeight.Medium,
                lineHeight = if (model.bigClock) 50.sp else 30.sp,
            )
            face.weather?.let { Words(it, size = 13.5.sp, color = look.inkSoft) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Words(face.date, Modifier.pressable("Open the calendar", shrink = 0.97f, onTap = actions::openCalendar), size = 14.sp, color = look.inkSoft)
                face.alarm?.let {
                    Row(Modifier.pressable("Next alarm $it", onTap = actions::openClock), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Alarm, null, tint = look.inkSoft, modifier = Modifier.size(14.dp))
                        Gap(3.dp)
                        Words(it, size = 13.sp, color = look.inkSoft)
                    }
                }
            }
        }
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!model.editing) BatteryPill(face, actions)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (model.editing) {
                    Pill("Done", on = true, icon = Icons.Rounded.Check) { actions.haptic(ShadeHaptic.Tap); model.editing = false }
                } else {
                    RoundButton(Icons.Rounded.Edit, "Edit the tiles", size = 38.dp, glyph = 18.dp) { actions.haptic(ShadeHaptic.Tap); model.page = ShadePage.Controls; model.editing = true }
                    RoundButton(Icons.Rounded.Settings, "Phone settings", size = 38.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); actions.openSettings() }
                    RoundButton(Icons.Rounded.PowerSettingsNew, "Power", size = 38.dp, glyph = 19.dp) { actions.haptic(ShadeHaptic.Tap); model.sheet = ShadeSheet.Power }
                }
            }
        }
    }
}

@Composable
private fun BatteryPill(face: HeaderFace, actions: ShadeActions) {
    val look = LocalShadeLook.current
    val fill = when {
        face.charging -> Color(0xFF3DDC84)
        face.battery <= 15 -> look.danger
        else -> look.ink
    }
    Row(
        Modifier.pressable("Battery ${face.battery} percent", onTap = actions::openBattery).height(20.dp).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        face.batteryNote?.let { Words(it, size = 12.sp, color = look.inkSoft); Gap(8.dp) }
        Words("${face.battery}%", size = 13.sp, weight = FontWeight.SemiBold)
        Gap(6.dp)
        Box(
            Modifier.size(27.dp, 13.dp).drawBehind {
                val px = 1.2.dp.toPx()
                val body = Size(size.width - 3.dp.toPx(), size.height)
                drawRoundRect(look.inkSoft, Offset(px / 2, px / 2), Size(body.width - px, body.height - px), CornerRadius(4.dp.toPx()), style = Stroke(px))
                drawRoundRect(look.inkSoft, Offset(body.width + 1.dp.toPx(), size.height * 0.32f), Size(1.8.dp.toPx(), size.height * 0.36f), CornerRadius(1.dp.toPx()))
                val inset = 2.4.dp.toPx()
                drawRoundRect(fill, Offset(inset, inset), Size((body.width - 2 * inset) * (face.battery / 100f).coerceIn(0.06f, 1f), body.height - 2 * inset), CornerRadius(2.2.dp.toPx()))
            },
        )
    }
}
