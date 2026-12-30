package com.tx24.spicyplayer.update

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * What lets Android compile an update while it installs it, instead of some later night on the
 * charger: the profile inside the APK, which names the code worth compiling (app/build.gradle.kts
 * puts it there). Android 15 and later read it from the APK by themselves. Android 9 to 14 only
 * take it as a small file beside the APK, which is made here; earlier ones know no such thing.
 */
internal object InstallProfile {
    /** That file's name beside "base.apk": Android pairs the two by it. */
    const val NAME = "base.dm"

    /** The file to install beside [apk] on Android's API level [sdk], or null when there's nothing to add. */
    fun beside(apk: File, sdk: Int): ByteArray? {
        // The profile's format changed with Android 12; the APK carries both.
        val entry = when (sdk) {
            in 28..30 -> "assets/dexopt/baseline.prof"
            in 31..34 -> "assets/art-profile/baseline.prof"
            else -> return null
        }
        val profile = ZipFile(apk).use { zip ->
            zip.getEntry(entry)?.let { found -> zip.getInputStream(found).use { it.readBytes() } }
        } ?: return null
        val file = ByteArrayOutputStream(profile.size + 256)
        ZipOutputStream(file).use { zip ->
            zip.putNextEntry(ZipEntry("primary.prof"))
            zip.write(profile)
            zip.closeEntry()
        }
        return file.toByteArray()
    }
}
