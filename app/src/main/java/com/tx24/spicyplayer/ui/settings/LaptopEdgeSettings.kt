package com.tx24.spicyplayer.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Laptop
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleStartEffect
import com.tx24.spicyplayer.edge.EdgeSource
import com.tx24.spicyplayer.edge.LaptopSound
import com.tx24.spicyplayer.edge.LaptopTalk.Pairing
import com.tx24.spicyplayer.edge.LaptopWire
import com.tx24.spicyplayer.ui.components.SettingRow
import com.tx24.spicyplayer.ui.components.SpicyBipolarSlider
import com.tx24.spicyplayer.ui.components.SpicyButton
import com.tx24.spicyplayer.ui.components.SpicySelect
import com.tx24.spicyplayer.ui.theme.SpicySpacing

/** Whose sound the edge visualizer follows, and the laptop it can follow: pairing it, and how it's doing. */
@Composable
internal fun EdgeSourceRows(settings: AppSettings) {
    val source = settings.edgeSource
    SettingRow(
        label = "Follow the sound of",
        description = "The laptop needs Orbit Hub running, with its Edge lights part, on the same Wi-Fi or on this phone's hotspot. " +
            "While it's off or quiet, the light follows this phone.",
        icon = Icons.Rounded.Speaker,
        stacked = true,
    ) {
        SpicySelect(
            value = source.name,
            options = EdgeSource.entries.map { it.name },
            labels = EdgeSource.entries.map { it.label },
            onChange = { settings.edgeSource = EdgeSource.valueOf(it) },
        )
    }
    if (source == EdgeSource.Phone) return

    val context = LocalContext.current
    val here = remember { Any() }
    // Looks for the laptop while this page is open, so it can say how it's doing.
    LifecycleStartEffect(Unit) {
        LaptopSound.hold(context, here, true)
        onStopOrDispose {
            LaptopSound.stopPairing()
            LaptopSound.hold(context, here, false)
        }
    }
    val status by LaptopSound.status.collectAsState()
    val pairing by LaptopSound.pairing.collectAsState()
    val laptops by LaptopSound.laptops.collectAsState()
    if (laptops.isNotEmpty()) {
        SettingRow(label = "Laptop", description = statusText(status, source), icon = Icons.Rounded.Laptop)
        laptops.forEach { laptop ->
            SettingRow(label = laptop.name, description = "Paired.", icon = Icons.Rounded.Link) {
                SpicyButton("Forget", onClick = { LaptopSound.forget(laptop) })
            }
        }
    }
    PairingRow(pairing, first = laptops.isEmpty())
    SettingRow(
        label = "Show it later", description = "For Bluetooth speakers or headphones on the laptop, which play a little after it does.",
        icon = Icons.Rounded.Timer, stacked = true,
    ) {
        SpicyBipolarSlider(
            value = settings.edgeLaptopDelay, range = EDGE_LAPTOP_DELAY, step = 10,
            onValueChange = { settings.edgeLaptopDelay = it }, default = 0, unit = "ms",
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PairingRow(pairing: Pairing, first: Boolean) {
    val context = LocalContext.current
    val again: () -> Unit = { LaptopSound.startPairing(context) }
    val (label, text) = when (pairing) {
        Pairing.Off -> (if (first) "Pair with the laptop" else "Pair another laptop") to "Once. In Orbit Hub on the laptop, open Edge lights and press Pair a phone, then press Pair here."
        is Pairing.Looking -> if (pairing.offers.isEmpty()) {
            "Looking for the laptop" to "Press Pair a phone in Orbit Hub on the laptop. Both have to be on the same Wi-Fi."
        } else {
            "Which laptop?" to "Only pick your own."
        }
        is Pairing.Asking -> "Asking ${pairing.name}" to "One moment."
        is Pairing.Compare -> pairing.code to "Does ${pairing.name} show the same six digits?"
        is Pairing.Waiting -> pairing.code to "Now say yes on ${pairing.name} too."
        is Pairing.Done -> "Paired with ${pairing.name}" to "They find each other by themselves from now on."
        Pairing.Failed -> "It didn't pair" to "It took too long, or the laptop said no."
    }
    SettingRow(label = label, description = text, icon = Icons.Rounded.Link, stacked = true) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(SpicySpacing.S2), verticalArrangement = Arrangement.spacedBy(SpicySpacing.S2)) {
            when (pairing) {
                Pairing.Off -> SpicyButton("Pair", onClick = again)
                is Pairing.Looking -> {
                    pairing.offers.forEach { offer -> SpicyButton(offer.name, onClick = { LaptopSound.pick(offer) }) }
                    SpicyButton("Cancel", onClick = LaptopSound::stopPairing)
                }
                is Pairing.Asking, is Pairing.Waiting -> SpicyButton("Cancel", onClick = LaptopSound::stopPairing)
                is Pairing.Compare -> {
                    SpicyButton("Yes, the same", onClick = { LaptopSound.digitsMatch(true) })
                    SpicyButton("No", onClick = { LaptopSound.digitsMatch(false) })
                }
                is Pairing.Done -> SpicyButton("OK", onClick = LaptopSound::stopPairing)
                Pairing.Failed -> SpicyButton("Try again", onClick = again)
            }
        }
    }
}

private fun statusText(status: LaptopSound.Status, source: EdgeSource): String {
    val what = if (source == EdgeSource.Spotifast) "Spotifast" else "The laptop"
    return when (status) {
        LaptopSound.Status.Off, LaptopSound.Status.Searching -> "Looking for it. If that lasts, it's off, on another network, or Orbit Hub isn't running."
        LaptopSound.Status.NotPaired -> "Not paired yet."
        LaptopSound.Status.NoNetwork -> "This phone isn't on Wi-Fi."
        is LaptopSound.Status.Connected -> "Connected to ${status.laptop}. " + when (status.state) {
            LaptopWire.State.Playing -> "$what is playing."
            LaptopWire.State.Quiet -> "$what is quiet."
            LaptopWire.State.Closed -> "$what isn't open."
            LaptopWire.State.Deaf -> "Windows won't let Orbit Hub hear it."
        }
    }
}
