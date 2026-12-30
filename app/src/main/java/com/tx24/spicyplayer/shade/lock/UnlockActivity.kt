package com.tx24.spicyplayer.shade.lock

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat

/**
 * What Android wants before it asks for the PIN: a screen of this app's over the lock screen to ask
 * from ([KeyguardManager.requestDismissKeyguard]). It's black, with Android's own PIN, pattern or
 * password screen, its Emergency call button, the finger and the face over it. This app sees none
 * of what's typed there: only that the phone was unlocked, or that it wasn't.
 */
class UnlockActivity : ComponentActivity() {
    private var asked = false
    private var done = false

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = done(false)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) setShowWhenLocked(true)
        else @Suppress("DEPRECATION") window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(View(this).apply { setBackgroundColor(Color.BLACK) })
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    override fun onResume() {
        super.onResume()
        if (asked) return
        asked = true
        val stand = LockStand.running
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (stand == null || keyguard?.isKeyguardLocked != true) return done(keyguard?.isKeyguardLocked != true)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return done(false)
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = done(true)
            override fun onDismissCancelled() = done(false)
            override fun onDismissError() = done(false)
        })
        // In the next frame: this is on screen by then, and Android's question on its way over it.
        window.decorView.postOnAnimation { if (!done) LockStand.running?.asking() }
    }

    private fun done(unlocked: Boolean) {
        if (done) return
        done = true
        // The panel first, where the phone is still locked: it's back before this has gone.
        val act = LockStand.running?.answered(unlocked)
        if (act != null) runCatching { act(this) }
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        else @Suppress("DEPRECATION") overridePendingTransition(0, 0)
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screenOff) }
        // Taken away by Android, with the question unanswered.
        if (!done) { done = true; LockStand.running?.answered(false) }
        super.onDestroy()
    }
}
