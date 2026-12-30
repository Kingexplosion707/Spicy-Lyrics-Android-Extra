package com.tx24.spicyplayer.demo

import android.os.IBinder

/** Emulator only: what the shell may ask of Android's notification service about live updates. */
object ChipProbe {
    private fun service(name: String, stub: String): Any {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java).invoke(null, name) as IBinder
        return Class.forName("$stub\$Stub").getMethod("asInterface", IBinder::class.java).invoke(null, binder)!!
    }

    @JvmStatic
    fun main(args: Array<String>) {
        val nm = service("notification", "android.app.INotificationManager")
        val methods = Class.forName("android.app.INotificationManager").methods
        when (args.firstOrNull()) {
            "list" -> {
                methods.filter { m -> listOf("romot", "Bubble", "LiveUpdate").any { it in m.name } }.forEach { println("$it") }
                Class.forName("com.android.internal.statusbar.IStatusBarService").methods.filter { m -> listOf("hip", "romot", "ngoing").any { it in m.name } }.forEach { println("$it") }
                Class.forName("android.app.AppOpsManager").declaredFields.filter { "PROMOTED" in it.name }.forEach { it.isAccessible = true; println("${it.name} = ${it.get(null)}") }
                Class.forName("android.provider.Settings\$Secure").declaredFields.plus(Class.forName("android.provider.Settings\$Global").declaredFields).plus(Class.forName("android.provider.Settings\$System").declaredFields)
                    .filter { f -> listOf("PROMOTED", "LIVE_UPDATE", "CHIP").any { it in f.name } }.forEach { println("setting ${it.name}") }
            }
            else -> {
                val m = methods.first { it.name == args[0] }
                val values = m.parameterTypes.mapIndexed { i, t -> val a = args[i + 1]; when (t) { Int::class.javaPrimitiveType -> a.toInt(); Boolean::class.javaPrimitiveType -> a.toBoolean(); else -> a } }
                println("${args.joinToString(" ")} -> " + runCatching { m.invoke(nm, *values.toTypedArray()) }.fold({ it.toString() }, { (it.cause ?: it).toString() }))
            }
        }
        System.exit(0)
    }
}
