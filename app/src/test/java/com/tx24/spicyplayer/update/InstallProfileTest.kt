package com.tx24.spicyplayer.update

import java.io.ByteArrayInputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class InstallProfileTest {
    @get:Rule val folder = TemporaryFolder()

    private val older = "the profile as Android 9 to 11 read it".toByteArray()
    private val newer = "the profile as Android 12 and later read it".toByteArray()

    private fun apk(vararg entries: Pair<String, ByteArray>): File = folder.newFile().also { file ->
        ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, content) in entries) { zip.putNextEntry(ZipEntry(name)); zip.write(content); zip.closeEntry() }
        }
    }

    private val app by lazy {
        apk("classes.dex" to ByteArray(64), "assets/dexopt/baseline.prof" to older, "assets/art-profile/baseline.prof" to newer)
    }

    /** What's in the file made for [sdk]: its one entry, under the only name Android looks for. */
    private fun inside(sdk: Int): ByteArray {
        val made = InstallProfile.beside(app, sdk)
        assertNotNull("nothing made for API $sdk", made)
        ZipInputStream(ByteArrayInputStream(made)).use { zip ->
            assertEquals("primary.prof", zip.nextEntry?.name)
            val content = zip.readBytes()
            assertNull(zip.nextEntry)
            return content
        }
    }

    @Test fun `each Android version gets the profile in the format it reads`() {
        for (sdk in 28..30) assertArrayEquals(older, inside(sdk))
        for (sdk in 31..34) assertArrayEquals(newer, inside(sdk))
    }

    @Test fun `nothing is added where Android reads the APK itself, or knows no profiles`() {
        for (sdk in listOf(23, 27, 35, 36, 37)) assertNull(InstallProfile.beside(app, sdk))
    }

    @Test fun `an update from before the profile was shipped installs without one`() {
        val old = apk("classes.dex" to ByteArray(64), "assets/dexopt/baseline.prof" to older)
        assertNull(InstallProfile.beside(old, 33))
        assertNotNull(InstallProfile.beside(old, 30))
    }

    @Test fun `it's named after the APK it belongs to`() {
        assertEquals("base.dm", InstallProfile.NAME)
    }
}
