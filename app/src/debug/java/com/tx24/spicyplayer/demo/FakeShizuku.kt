package com.tx24.spicyplayer.demo

import android.content.AttributionSource
import android.content.Intent
import android.os.Binder
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import android.os.ParcelFileDescriptor
import com.tx24.spicyplayer.shade.system.ShadeHelper
import moe.shizuku.api.BinderContainer
import moe.shizuku.server.IRemoteProcess
import moe.shizuku.server.IShizukuApplication
import moe.shizuku.server.IShizukuService
import moe.shizuku.server.IShizukuServiceConnection
import java.util.concurrent.TimeUnit

/**
 * Emulator only: stands in for Shizuku's server, run by adb's shell, so the app's real client
 * code is tried with the shell's real rights. Arguments: "ask" isn't allowed yet; "nohelper" never
 * starts the user service.
 */
object FakeShizuku {
    private var allowed = true
    private var helps = true
    private var client: IShizukuApplication? = null

    @JvmStatic
    fun main(args: Array<String>) {
        allowed = "ask" !in args
        helps = "nohelper" !in args
        Looper.prepareMainLooper()
        val pkg = "com.behnoud.spicylyrics.debug"
        val am = Class.forName("android.app.ActivityManager").getMethod("getService").invoke(null)!!
        val holder = am.javaClass.methods.first { it.name == "getContentProviderExternal" }.invoke(am, "$pkg.shizuku", 0, Binder(), "fake")!!
        val provider = holder.javaClass.getField("provider").get(holder)!!
        val extras = Bundle().apply { putParcelable("moe.shizuku.privileged.api.intent.extra.BINDER", BinderContainer(server)) }
        val source = AttributionSource.Builder(android.os.Process.myUid()).setPackageName("com.android.shell").build()
        val call = provider.javaClass.methods.first { it.name == "call" && it.parameterTypes.size == 5 && it.parameterTypes[0] == AttributionSource::class.java }
        println("sent: " + call.invoke(provider, source, "$pkg.shizuku", "sendBinder", null, extras))
        Looper.loop()
    }

    private val server = object : IShizukuService.Stub() {
        // As Shizuku's own passes a call on: with the shell's identity.
        override fun onTransact(code: Int, data: android.os.Parcel, reply: android.os.Parcel?, flags: Int): Boolean {
            if (code != 1) return super.onTransact(code, data, reply, flags)
            data.enforceInterface("moe.shizuku.server.IShizukuService")
            val target = data.readStrongBinder(); val number = data.readInt(); val how = data.readInt()
            val on = android.os.Parcel.obtain()
            on.appendFrom(data, data.dataPosition(), data.dataAvail())
            val id = clearCallingIdentity()
            try { target.transact(number, on, reply, how) } finally { restoreCallingIdentity(id); on.recycle() }
            return true
        }
        override fun getVersion() = 13
        override fun getUid() = android.os.Process.myUid()
        override fun checkPermission(permission: String?) = 0
        override fun newProcess(cmd: Array<String>, env: Array<String>?, dir: String?): IRemoteProcess { println("process " + cmd.joinToString(" ").take(160)); return Remote(Runtime.getRuntime().exec(cmd, env)).also { r ->
            // As Shizuku's own: what it started for an app ends with the app.
            runCatching { client?.asBinder()?.linkToDeath({ println("the app ended"); r.destroy() }, 0) }
        } }
        override fun getSELinuxContext() = "u:r:shell:s0"
        override fun getSystemProperty(name: String?, value: String?) = value
        override fun setSystemProperty(name: String?, value: String?) = Unit
        override fun addUserService(conn: IShizukuServiceConnection, args: Bundle?): Int { println("helper wanted $helps"); if (helps) conn.connected(ShadeHelper()); return 0 }
        override fun removeUserService(conn: IShizukuServiceConnection?, args: Bundle?): Int { println("helper let go"); return 0 }
        override fun requestPermission(code: Int) { println("asked"); allowed = true; client?.dispatchRequestPermissionResult(code, Bundle().apply { putBoolean("shizuku:request-permission-reply-allowed", true) }) }
        override fun checkSelfPermission() = allowed
        override fun shouldShowRequestPermissionRationale() = false
        override fun attachApplication(app: IShizukuApplication, args: Bundle?) {
            client = app
            app.bindApplication(Bundle().apply {
                putInt("shizuku:attach-reply-version", 13); putInt("shizuku:attach-reply-patch-version", 5); putInt("shizuku:attach-reply-uid", uid)
                putString("shizuku:attach-reply-secontext", "u:r:shell:s0"); putBoolean("shizuku:attach-reply-permission-granted", allowed)
                putBoolean("shizuku:attach-reply-should-show-request-permission-rationale", false)
            })
        }
        override fun exit() = Unit
        override fun attachUserService(binder: IBinder?, options: Bundle?) = Unit
        override fun dispatchPackageChanged(intent: Intent?) = Unit
        override fun isHidden(uid: Int) = false
        override fun dispatchPermissionConfirmationResult(a: Int, b: Int, c: Int, d: Bundle?) = Unit
        override fun getFlagsForUid(uid: Int, mask: Int) = 0
        override fun updateFlagsForUid(uid: Int, mask: Int, value: Int) = Unit
    }

    /** As Shizuku's own does it: exitValue passes on Java's exception for one still running. */
    private class Remote(private val p: Process) : IRemoteProcess.Stub() {
        private fun pipe(from: java.io.InputStream): ParcelFileDescriptor {
            val (read, write) = ParcelFileDescriptor.createPipe()
            Thread { ParcelFileDescriptor.AutoCloseOutputStream(write).use { out -> runCatching { from.copyTo(out) } } }.start()
            return read
        }
        override fun getOutputStream(): ParcelFileDescriptor {
            val (read, write) = ParcelFileDescriptor.createPipe()
            Thread {
                runCatching { ParcelFileDescriptor.AutoCloseInputStream(read).use { from -> p.outputStream.use { to ->
                    val some = ByteArray(8192)
                    while (true) { val n = from.read(some); if (n < 0) break; to.write(some, 0, n); to.flush() }
                } } }
            }.start()
            return write
        }
        override fun getInputStream() = pipe(p.inputStream)
        override fun getErrorStream() = pipe(p.errorStream)
        override fun waitFor() = p.waitFor()
        override fun exitValue() = p.exitValue()
        override fun destroy() = p.destroy()
        override fun alive() = p.isAlive
        override fun waitForTimeout(timeout: Long, unit: String) = p.waitFor(timeout, TimeUnit.valueOf(unit))
    }
}
