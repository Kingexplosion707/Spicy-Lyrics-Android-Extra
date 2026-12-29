package com.tx24.spicyplayer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.edge.EdgeEverywhere
import com.tx24.spicyplayer.edge.LaptopSound
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.EdgeSourceRows
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Emulator only. */
class LaptopProbe : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
        prefs.edit().apply {
            intent.extras?.keySet()?.filter { it != "do" }?.forEach { k ->
                @Suppress("DEPRECATION")
                when (val v = intent.extras!!.get(k)) { is Boolean -> putBoolean(k, v); is Int -> putInt(k, v); is String -> putString(k, v) }
            }
        }.apply()
        if (intent.getStringExtra("do") == "sync") EdgeEverywhere.sync(context.applicationContext)
        if (!watching) {
            watching = true
            GlobalScope.launch { combine(LaptopSound.status, LaptopSound.sounding) { a, b -> "$a sounding=$b" }.collect { Log.i("Probe", it) } }
        }
    }
    private companion object { var watching = false }
}

class ProbeActivity : ComponentActivity() {
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val settings = AppSettings(getSharedPreferences("ui", MODE_PRIVATE))
        setContent {
            Column(Modifier.fillMaxSize().background(Color(0xFF14121A)).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 60.dp)) { EdgeSourceRows(settings) }
        }
    }
}
