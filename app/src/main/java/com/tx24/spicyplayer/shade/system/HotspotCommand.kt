package com.tx24.spicyplayer.shade.system

import android.content.Context
import android.content.ContextWrapper
import android.os.IBinder
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit
import java.util.function.Supplier

/**
 * Switches the Wi-Fi hotspot: run by the shell ([ShadeShell.hotspot]), as only it (and Android's
 * own settings) may. It does what the hotspot switch does, with the network's name and password
 * as they're set there, and says [OK] or why not.
 */
object HotspotCommand {
    const val OK = "ok"
    private const val WIFI = 0
    /** Asked for what's already on. */
    private const val ALREADY = 17

    @JvmStatic
    fun main(args: Array<String>) {
        val answer = runCatching { if (args.firstOrNull() == "on") start() else stop() }.getOrElse { it.cause?.toString() ?: it.toString() }
        println(answer)
        System.exit(if (answer == OK) 0 else 1)
    }

    /** Has the system see the call as the shell's, which it is. */
    private class ShellContext : ContextWrapper(null) {
        override fun getOpPackageName() = "com.android.shell"
        override fun getPackageName() = "com.android.shell"
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
    }

    private fun manager(): Any {
        val make = Class.forName("android.net.TetheringManager").getDeclaredConstructor(Context::class.java, Supplier::class.java)
        make.isAccessible = true
        val service = Supplier {
            Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, "tethering") as IBinder
        }
        return make.newInstance(ShellContext(), service)
    }

    private fun start(): String {
        val type = Class.forName("android.net.TetheringManager\$StartTetheringCallback")
        val done = CountDownLatch(1)
        var error = 0
        val callback = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, values ->
            when (method.name) {
                "onTetheringStarted" -> { done.countDown(); null }
                "onTetheringFailed" -> { error = values?.firstOrNull() as? Int ?: -1; done.countDown(); null }
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === values?.firstOrNull()
                "toString" -> "HotspotCallback"
                else -> null
            }
        }
        val tethering = manager()
        tethering.javaClass.getMethod("startTethering", Int::class.javaPrimitiveType, Executor::class.java, type)
            .invoke(tethering, WIFI, Executor { it.run() }, callback)
        if (!done.await(20, TimeUnit.SECONDS)) return "no answer"
        return if (error == 0 || error == ALREADY) OK else "error $error"
    }

    private fun stop(): String {
        val tethering = manager()
        tethering.javaClass.getMethod("stopTethering", Int::class.javaPrimitiveType).invoke(tethering, WIFI)
        return OK
    }
}
