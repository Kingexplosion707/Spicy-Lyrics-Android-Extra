package com.tx24.spicyplayer.platform

import android.app.Notification
import android.app.NotificationManager
import android.app.Service
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asExecutor

/**
 * Keeps the notification [id] of a running [service] up to date: made and posted from another
 * thread, as Android takes milliseconds over each, and only the newest of several at once.
 */
internal class ServiceNote(private val service: Service, private val id: Int) {
    private val posts = Newest(Dispatchers.IO.limitedParallelism(1).asExecutor())
    private val manager by lazy { service.getSystemService(NotificationManager::class.java) }

    fun post(notification: () -> Notification) = posts.send { runCatching { manager?.notify(id, notification()) } }

    /**
     * For the service's end: one still on its way would stay behind. When the service has been
     * started again by then, Android keeps the new one's.
     */
    fun clear() = posts.send { runCatching { manager?.cancel(id) } }
}
