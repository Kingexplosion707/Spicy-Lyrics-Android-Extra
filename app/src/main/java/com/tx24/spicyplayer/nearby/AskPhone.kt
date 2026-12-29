package com.tx24.spicyplayer.nearby

import android.content.Context
import android.os.Build
import android.util.Base64
import com.tx24.spicyplayer.shade.system.ShadeShell
import timber.log.Timber

/**
 * Has the phone's own recognizer name the music at once ([MusicRecognitionCommand]) instead of
 * waiting for Now Playing to notice it, where Shizuku runs and allows this app. On a Pixel the
 * sound goes to Google as it does from its own search button.
 */
internal object AskPhone {
    val ready: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && ShadeShell.ready

    /** The last answer, as the phone gave it, for the settings page. */
    @Volatile var lastAnswer: String? = null
        private set

    suspend fun song(context: Context): SongName? {
        val apk = context.applicationInfo.sourceDir
        // The path is Android's own for this app; quoted all the same.
        val line = "CLASSPATH='${apk.replace("'", "")}' exec app_process /system/bin --nice-name=spicy_nearby ${MusicRecognitionCommand::class.java.name}"
        val answer = ShadeShell.run("sh", "-c", line).output.lines().lastOrNull { it.isNotBlank() }?.trim().orEmpty()
        val parts = answer.split(' ')
        val song = if (parts.size == 3 && parts[0] == MusicRecognitionCommand.SONG) runCatching { SongName(plain(parts[1]), plain(parts[2])) }.getOrNull() else null
        lastAnswer = song?.let { "${it.title} by ${it.artist}" } ?: answer.ifEmpty { "no answer" }
        if (song == null) Timber.tag("Nearby").i("the phone's recognizer: %s", lastAnswer)
        return song
    }

    private fun plain(text: String) = String(Base64.decode(text, Base64.URL_SAFE))
}
