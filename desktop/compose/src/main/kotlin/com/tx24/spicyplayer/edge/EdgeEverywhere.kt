package com.tx24.spicyplayer.edge

import android.content.Context

/** The light over every app is a phone's; the desktop has its screen saver's visualizer. */
internal object EdgeEverywhere {
    const val available = false
    fun sync(context: Context) = Unit
}
