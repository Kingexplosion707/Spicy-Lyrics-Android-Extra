package com.tx24.spicyplayer.platform

import android.os.Process
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * One thread for heavy work nobody waits for. It has the priority Android keeps off the fast
 * cores, so whatever is being drawn, in this app or another, goes first.
 */
internal val QuietWork: CoroutineDispatcher = ThreadPoolExecutor(1, 1, 30L, TimeUnit.SECONDS, LinkedBlockingQueue()) { work ->
    Thread({
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        work.run()
    }, "quiet-work").apply { isDaemon = true }
}.apply { allowCoreThreadTimeOut(true) }.asCoroutineDispatcher()
