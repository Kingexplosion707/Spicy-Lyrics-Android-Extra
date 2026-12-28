package com.tx24.spicyplayer.lyrics

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class LyricsArchiveTest {
    private fun store() = LocalLyricsStore(Files.createTempDirectory("lyrics-archive").toFile().also { it.deleteOnExit() })

    private fun archive(store: LocalLyricsStore) = ByteArrayOutputStream().also { LyricsArchive.write(store, it) }.toByteArray()

    private fun zip(vararg files: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            for ((name, text) in files) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    private fun names(archive: ByteArray) = ZipInputStream(ByteArrayInputStream(archive)).use { zip -> generateSequence { zip.nextEntry }.map { it.name }.toList() }

    private fun list(key: String, file: String = "A.ttml") =
        """{"format":"spicy-lyrics-plus-saved-lyrics","songs":[{"file":"$file","key":"$key","title":"A","artist":"X","album":"","savedAt":1}]}"""

    @Test
    fun `saved songs come back with their names, dates and covers`() {
        val from = store()
        val first = from.put("song", "band", "Song", "Band", "Album", "<tt>1</tt>", now = 10)
        from.put("other", "band", "Other", "Band", "", "<tt>2</tt>", now = 20)
        from.coverFile(first.key).writeBytes(byteArrayOf(1, 2, 3))
        val archive = archive(from)
        assertEquals(listOf("songs.json", "Band - Other.ttml", "Band - Song.ttml", "Band - Song.jpg"), names(archive))

        val to = store()
        assertEquals(LyricsArchive.Restored(added = 2, kept = 0), LyricsArchive.read(to) { ByteArrayInputStream(archive) })
        assertEquals(from.entries(), to.entries())
        assertEquals("<tt>1</tt>", to.get("Song", "Band"))
        assertArrayEquals(byteArrayOf(1, 2, 3), to.coverFile(first.key).readBytes())
    }

    @Test
    fun `a song already saved here stays as it is`() {
        val from = store()
        from.put("song", "band", "Song", "Band", "", "<tt>theirs</tt>", now = 10)
        from.put("new", "band", "New", "Band", "", "<tt>new</tt>", now = 11)
        val to = store()
        to.put("song", "band", "Song", "Band", "", "<tt>mine</tt>", now = 5)
        val archive = archive(from)
        assertEquals(LyricsArchive.Restored(added = 1, kept = 1), LyricsArchive.read(to) { ByteArrayInputStream(archive) })
        assertEquals("<tt>mine</tt>", to.get("song", "band"))
        assertEquals("<tt>new</tt>", to.get("new", "band"))
    }

    @Test
    fun `songs of the same name get files of their own`() {
        val from = store()
        from.put("song", "band", "Song", "Band", "", "<tt>1</tt>", now = 1)
        from.put("song (live)", "band", "SONG", "Band", "", "<tt>2</tt>", now = 2)
        val archive = archive(from)
        assertEquals(listOf("songs.json", "Band - SONG.ttml", "Band - Song (2).ttml"), names(archive))
        val to = store()
        LyricsArchive.read(to) { ByteArrayInputStream(archive) }
        assertEquals("<tt>1</tt>", to.get("song", "band"))
        assertEquals("<tt>2</tt>", to.get("song (live)", "band"))
    }

    @Test
    fun `anything else is refused, and changes nothing`() {
        for (file in listOf(byteArrayOf(1, 2, 3), zip("readme.txt" to "hello"), zip("songs.json" to """{"format":"other","songs":[]}"""), zip("songs.json" to "not json"))) {
            val to = store()
            assertThrows(LyricsArchive.Invalid::class.java) { LyricsArchive.read(to) { ByteArrayInputStream(file) } }
            assertTrue(to.entries().isEmpty())
        }
    }

    @Test
    fun `a key that isn't one never reaches a file name`() {
        val dir = Files.createTempDirectory("lyrics-archive").toFile()
        val to = LocalLyricsStore(dir.resolve("songs"))
        val archive = zip("songs.json" to list("../escaped"), "A.ttml" to "<tt/>")
        assertEquals(LyricsArchive.Restored(0, 0), LyricsArchive.read(to) { ByteArrayInputStream(archive) })
        assertFalse(dir.resolve("escaped.ttml").exists())
        assertTrue(to.entries().isEmpty())
    }

    @Test
    fun `a song whose lyrics aren't in the file isn't added`() {
        val to = store()
        val key = LocalLyricsStore.keyOf("A", "X")
        val archive = zip("songs.json" to list(key, file = "gone.ttml"))
        assertEquals(LyricsArchive.Restored(0, 0), LyricsArchive.read(to) { ByteArrayInputStream(archive) })
        assertTrue(to.entries().isEmpty())
    }
}
