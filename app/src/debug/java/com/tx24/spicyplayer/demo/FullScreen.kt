package com.tx24.spicyplayer.demo

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController

/** Emulator only: an app that hides the status bar, the way "peek" says or for good. */
open class FullScreen : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContentView(View(this).apply { setBackgroundColor(0xFF224466.toInt()) }) }
    override fun onNewIntent(intent: android.content.Intent) { super.onNewIntent(intent); setIntent(intent) }
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on && !done) { done = true; bare() } }
    override fun onStop() { super.onStop(); done = false }
    private var done = false
    private fun bare() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        window.insetsController?.let {
            it.systemBarsBehavior = if (intent.getBooleanExtra("peek", false)) WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE else WindowInsetsController.BEHAVIOR_DEFAULT
            it.hide(WindowInsets.Type.statusBars())
        }
    }
}

/** Emulator only: a launcher that hides the status bar. */
class BareHome : FullScreen()
