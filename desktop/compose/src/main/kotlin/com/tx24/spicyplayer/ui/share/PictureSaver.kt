package com.tx24.spicyplayer.ui.share

import android.content.Context
import android.graphics.Bitmap
import java.io.File

/** Puts a picture in the user's Pictures folder, in a folder of the app's own. */
internal object PictureSaver {
    const val available = true

    /** Saves [picture] as [name]; false when it couldn't be. Not on the main thread. */
    fun save(context: Context, picture: Bitmap, name: String): Boolean = runCatching {
        val folder = File(File(System.getProperty("user.home"), "Pictures"), "Spicy Lyrics Plus").apply { mkdirs() }
        val file = generateSequence(1) { it + 1 }.map { n -> File(folder, if (n == 1) "$name.png" else "$name ($n).png") }.first { !it.exists() }
        file.outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }.getOrDefault(false)
}
