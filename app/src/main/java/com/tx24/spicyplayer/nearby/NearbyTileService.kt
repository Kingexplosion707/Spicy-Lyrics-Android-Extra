package com.tx24.spicyplayer.nearby

import android.app.PendingIntent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.annotation.RequiresApi
import com.tx24.spicyplayer.R

/** Quick Settings: lyrics for the music playing nearby. On opens the lyrics screen as it starts listening. */
@RequiresApi(Build.VERSION_CODES.N)
class NearbyTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val on = NearbyService.status.value.on
        tile.state = if (!NearbyService.available) Tile.STATE_UNAVAILABLE else if (on) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = getString(if (on) R.string.tile_on else R.string.tile_off)
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        if (NearbyService.status.value.on) {
            NearbyService.stop(this)
            qsTile?.apply {
                state = Tile.STATE_INACTIVE
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) subtitle = getString(R.string.tile_off)
                updateTile()
            }
            return
        }
        // The microphone can only be opened from in front, so Android asks to unlock first.
        if (isLocked) unlockAndRun(::open) else open()
    }

    private fun open() {
        val intent = NearbyStartActivity.intent(this, showLyrics = true)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            } else {
                @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
                startActivityAndCollapse(intent)
            }
        }
    }
}
