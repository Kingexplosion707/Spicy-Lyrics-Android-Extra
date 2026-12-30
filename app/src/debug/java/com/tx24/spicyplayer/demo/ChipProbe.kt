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
            // Every app that asks for live updates, and whether it may.
            "all" -> {
                android.os.Looper.prepareMainLooper()
                val thread = Class.forName("android.app.ActivityThread").getMethod("systemMain").invoke(null)!!
                val context = thread.javaClass.getMethod("getSystemContext").invoke(thread) as android.content.Context
                val may = methods.first { it.name == "appCanBePromoted" }
                println(context.packageManager.getInstalledPackages(android.content.pm.PackageManager.GET_PERMISSIONS)
                    .filter { it.requestedPermissions?.contains("android.permission.POST_PROMOTED_NOTIFICATIONS") == true }
                    .joinToString(" ") { it.packageName.substringAfterLast('.') + "=" + runCatching { may.invoke(nm, it.packageName, it.applicationInfo!!.uid) }.getOrElse { e -> (e.cause ?: e).toString() } +
                        "/" + Runtime.getRuntime().exec(arrayOf("sh", "-c", "cmd appops get --uid ${it.packageName} POST_PROMOTED_NOTIFICATIONS")).inputStream.bufferedReader().readText().let { o -> if ("Uid mode" in o) o.substringAfterLast(": ").trim().take(7) else "none" } +
                        "/" + runCatching { android.content.pm.PackageManager::class.java.methods.first { m -> m.name == "getPermissionFlags" }.invoke(context.packageManager, "android.permission.POST_PROMOTED_NOTIFICATIONS", it.packageName, android.os.Process.myUserHandle()) }.getOrElse { "?" } })
            }
            else -> {
                val m = methods.first { it.name == args[0] }
                val values: List<Any> = m.parameterTypes.mapIndexed { i, t -> val a = args[i + 1]; when (t) { Int::class.javaPrimitiveType -> a.toInt() as Any; Boolean::class.javaPrimitiveType -> a.toBoolean(); else -> a } }
                println("${args.joinToString(" ")} -> " + runCatching { m.invoke(nm, *values.toTypedArray()) }.fold({ it.toString() }, { (it.cause ?: it).toString() }))
            }
        }
        System.exit(0)
    }
}
