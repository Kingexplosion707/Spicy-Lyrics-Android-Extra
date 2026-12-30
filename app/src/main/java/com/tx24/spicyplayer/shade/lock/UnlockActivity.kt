package com.tx24.spicyplayer.shade.lock

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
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
        window.decorView.postDelayed(ask, SETTLED_MS)
    }

    /**
     * Android puts its lock screen back to its start as something comes up over it, a PIN screen
     * already asked for included (`StatusBarKeyguardViewManager.setOccluded`): so it's asked once
     * this is up, and once more where that wasn't late enough.
     */
    override fun onEnterAnimationComplete() {
        super.onEnterAnimationComplete()
        if (asked && !requested) { window.decorView.removeCallbacks(ask); window.decorView.postDelayed(ask, UP_MS) }
    }

    private val ask = Runnable { request() }
    private var requested = false
    private var tries = 0

    private fun request() {
        if (done || Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        requested = true
        tries++
        val at = SystemClock.uptimeMillis()
        fun refused() { if (tries < TRIES && SystemClock.uptimeMillis() - at < AT_ONCE_MS) window.decorView.postDelayed(ask, AGAIN_MS) else done(false) }
        getSystemService(KeyguardManager::class.java).requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = done(true)
            override fun onDismissCancelled() = refused()
            override fun onDismissError() = refused()
        })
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

    private companion object {
        /** Up by now, where Android doesn't say so itself. */
        const val SETTLED_MS = 500L
        const val UP_MS = 60L
        const val TRIES = 3
        /** Gone sooner than a person would have it go. */
        const val AT_ONCE_MS = 800L
        const val AGAIN_MS = 220L
    }
}
