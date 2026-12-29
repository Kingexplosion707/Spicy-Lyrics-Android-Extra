package com.tx24.spicyplayer.ui.share

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore

/** Puts a picture in the phone's gallery, in an album of the app's own. */
internal object PictureSaver {
    /** Android 10 and later take a picture from an app without it asking for the phone's storage. */
    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /** Saves [picture] as [name]; false when it couldn't be. Not on the main thread. */
    fun save(context: Context, picture: Bitmap, name: String): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return false
        val resolver = context.contentResolver
        val details = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$name.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$ALBUM")
            // Hidden from the gallery until it's whole.
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = runCatching {
            resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), details)
        }.getOrNull() ?: return false
        val written = runCatching {
            resolver.openOutputStream(uri)?.use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } == true &&
                resolver.update(uri, ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }, null, null) > 0
        }.getOrDefault(false)
        if (!written) runCatching { resolver.delete(uri, null, null) }
        return written
    }

    private const val ALBUM = "Spicy Lyrics Plus"
}
