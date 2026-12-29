package com.tx24.spicyplayer.nearby

import android.content.Context
import android.content.ContextWrapper
import android.media.AudioAttributes
import android.media.MediaMetadata
import android.os.IBinder
import android.util.Base64
import java.lang.reflect.Proxy
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.TimeUnit

/**
 * Asks Android's own music recognition what's playing nearby, as the Pixel's "Tap to see what's
 * playing" button does: run by the shell ([AskPhone]), which Android lets use it. The system
 * listens for [SECONDS] seconds itself and hands the sound to the recognizer the phone maker set
 * (Google's, on a Pixel), which names the song. Prints one line: [SONG] with the title and artist,
 * or why there is none.
 */
object MusicRecognitionCommand {
    const val SONG = "song"
    private const val SECONDS = 9
    private const val MIC = 1

    @JvmStatic
    fun main(args: Array<String>) {
        val answer = runCatching { ask() }.getOrElse { "error ${it.cause ?: it}" }
        println(answer)
        System.exit(0)
    }

    /** Has the system see the call as the shell's, which it is. */
    private class ShellContext : ContextWrapper(null) {
        override fun getOpPackageName() = "com.android.shell"
        override fun getPackageName() = "com.android.shell"
        override fun getAttributionTag(): String? = null
        override fun getApplicationContext(): Context = this
    }

    private fun ask(): String {
        val binder = Class.forName("android.os.ServiceManager").getMethod("getService", String::class.java)
            .invoke(null, "music_recognition") as? IBinder ?: return "error no service"
        val api = Class.forName("android.media.musicrecognition.IMusicRecognitionManager")
        val service = Class.forName("android.media.musicrecognition.IMusicRecognitionManager\$Stub")
            .getMethod("asInterface", IBinder::class.java).invoke(null, binder)
        val manager = Class.forName("android.media.musicrecognition.MusicRecognitionManager")
            .getDeclaredConstructor(api).apply { isAccessible = true }.newInstance(service)

        val requests = Class.forName("android.media.musicrecognition.RecognitionRequest\$Builder")
        val builder = requests.getDeclaredConstructor().newInstance()
        val attributes = AudioAttributes.Builder().setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        runCatching {
            AudioAttributes.Builder::class.java.getMethod("setInternalCapturePreset", Int::class.javaPrimitiveType).invoke(attributes, MIC)
        }
        requests.getMethod("setAudioAttributes", AudioAttributes::class.java).invoke(builder, attributes.build())
        requests.getMethod("setMaxAudioLengthSeconds", Int::class.javaPrimitiveType).invoke(builder, SECONDS)
        val request = requests.getMethod("build").invoke(builder)

        val type = Class.forName("android.media.musicrecognition.MusicRecognitionManager\$RecognitionCallback")
        val done = CountDownLatch(1)
        var answer = "none"
        val callback = Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { self, method, values ->
            when (method.name) {
                "onRecognitionSucceeded" -> { answer = read(values?.getOrNull(1) as? MediaMetadata); done.countDown(); null }
                "onRecognitionFailed" -> { answer = "none ${values?.getOrNull(1)}"; done.countDown(); null }
                "hashCode" -> System.identityHashCode(self)
                "equals" -> self === values?.firstOrNull()
                "toString" -> "NearbyCallback"
                else -> null
            }
        }
        manager.javaClass.getMethod("beginStreamingSearch", Class.forName("android.media.musicrecognition.RecognitionRequest"), Executor::class.java, type)
            .invoke(manager, request, Executor { it.run() }, callback)
        return if (done.await(SECONDS + 13L, TimeUnit.SECONDS)) answer else "none timeout"
    }

    private fun read(song: MediaMetadata?): String {
        val title = song?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: song?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        val artist = song?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: song?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
        if (title.isNullOrBlank() || artist.isNullOrBlank()) return "none unnamed"
        // Encoded, so no name can break the line it's read back from.
        fun plain(s: String) = Base64.encodeToString(s.toByteArray(), Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING)
        return "$SONG ${plain(title)} ${plain(artist)}"
    }
}
