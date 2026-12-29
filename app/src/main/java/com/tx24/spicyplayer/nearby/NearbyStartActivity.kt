package com.tx24.spicyplayer.nearby

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.lifecycleScope
import com.tx24.spicyplayer.LyricsActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Starts [NearbyService] from wherever it's asked for (the settings, the lyrics screen, the Quick
 * Settings tile): asks for the microphone first when it isn't allowed yet, and being in front is
 * what lets Android open it. Shows nothing of its own.
 */
class NearbyStartActivity : ComponentActivity() {
    private val ask = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) begin() else {
            Toast.makeText(this, "Listening for music nearby needs the microphone", Toast.LENGTH_LONG).show()
            // Refused for good, Android doesn't ask again: its own page is the only way.
            if (!shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)) {
                runCatching { startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))) }
            }
            finish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        if (NearbyService.hasPermission(this)) begin() else runCatching { ask.launch(Manifest.permission.RECORD_AUDIO) }.onFailure { finish() }
    }

    private fun begin() {
        lifecycleScope.launch {
            if (!NearbyService.start(this@NearbyStartActivity)) {
                Toast.makeText(this@NearbyStartActivity, "Android wouldn't start the listening. Try again from the app.", Toast.LENGTH_LONG).show()
            } else {
                // In front until it's up: Android allows the microphone to what starts from there.
                withTimeoutOrNull(2_000) { NearbyService.status.first { it.on } }
                if (intent.getBooleanExtra(SHOW_LYRICS, false)) {
                    startActivity(Intent(this@NearbyStartActivity, LyricsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            finish()
        }
    }

    companion object {
        private const val SHOW_LYRICS = "lyrics"

        fun intent(context: Context, showLyrics: Boolean): Intent =
            Intent(context, NearbyStartActivity::class.java).putExtra(SHOW_LYRICS, showLyrics).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

        /** Switches the listening on or off. */
        fun set(context: Context, on: Boolean) {
            if (on) runCatching { context.startActivity(intent(context, showLyrics = false)) } else NearbyService.stop(context)
        }
    }
}
