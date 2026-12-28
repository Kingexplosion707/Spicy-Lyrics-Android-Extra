package com.tx24.spicyplayer.lyrics

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * The Lyrics Manager's saved songs as one .zip, to keep or to take to another device: a .ttml per
 * song named after it, its cover beside it, and [LIST] saying which song each one is for.
 */
object LyricsArchive {
    class Invalid(message: String) : Exception(message)

    /** [added] songs were put back; [kept] were saved here already and stay as they are. */
    data class Restored(val added: Int, val kept: Int)

    private class Song(val entry: LocalLyricsStore.Entry, val ttml: String, val cover: String?)

    /** Writes every song in [store] to [out], which it closes. Returns how many there were. */
    fun write(store: LocalLyricsStore, out: OutputStream): Int {
        val taken = HashSet<String>()
        val songs = store.entries().map { entry ->
            val name = uniqueName(LyricsExport.baseName(entry.title, entry.artist), taken)
            Song(entry, "$name.ttml", "$name.jpg".takeIf { store.coverFile(entry.key).isFile })
        }
        ZipOutputStream(out).use { zip ->
            zip.put(LIST, listJson(songs).toByteArray())
            for (song in songs) {
                zip.put(song.ttml, (store.raw(song.entry.key) ?: continue).toByteArray())
                song.cover?.let { zip.put(it, store.coverFile(song.entry.key).readBytes()) }
            }
        }
        return songs.size
    }

    /**
     * Puts an archive's songs back into [store]. [open] opens the file; it is read twice, once for
     * the list and once for the songs. Throws [Invalid], with a message fit to show, when it isn't one.
     */
    fun read(store: LocalLyricsStore, open: () -> InputStream): Restored {
        var list: List<Song>? = null
        forEachFile(open) { name, bytes -> if (name == LIST) list = parseList(bytes().decodeToString()) }
        val songs = (list ?: throw Invalid("That file isn't a copy of saved lyrics.")).distinctBy { it.entry.key }
        val missing = songs.filterNot { store.has(it.entry.key) }
        val lyrics = missing.associateBy { it.ttml }
        val covers = missing.filter { it.cover != null }.associateBy { it.cover }
        val added = LinkedHashSet<LocalLyricsStore.Entry>()
        forEachFile(open) { name, bytes ->
            lyrics[name]?.let { song ->
                store.adoptLyrics(song.entry.key, bytes())
                added += song.entry
            } ?: covers[name]?.let { song -> store.adoptCover(song.entry.key, bytes()) }
        }
        store.adopted(added)
        // A cover whose song wasn't in the file belongs to nothing.
        missing.filter { it.entry !in added }.forEach { store.coverFile(it.entry.key).delete() }
        return Restored(added.size, songs.size - missing.size)
    }

    private fun ZipOutputStream.put(name: String, bytes: ByteArray) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    /** Each file in the zip: its name, and a function that reads it. Nothing is written to disk by name. */
    private fun forEachFile(open: () -> InputStream, each: (name: String, bytes: () -> ByteArray) -> Unit) {
        ZipInputStream(open()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (!entry.isDirectory) each(entry.name) { zip.readFile() }
            }
        }
    }

    private fun InputStream.readFile(): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (true) {
            val count = read(buffer)
            if (count < 0) return out.toByteArray()
            out.write(buffer, 0, count)
            if (out.size() > MAX_FILE_BYTES) throw Invalid("A file in there is too large to be lyrics.")
        }
    }

    // Written and read as a JSON tree, not by reflection: the release build renames fields.
    private fun listJson(songs: List<Song>): String = JsonObject().apply {
        addProperty("format", FORMAT)
        add("songs", JsonArray().apply {
            songs.forEach { song ->
                add(JsonObject().apply {
                    addProperty("file", song.ttml)
                    song.cover?.let { addProperty("cover", it) }
                    addProperty("key", song.entry.key)
                    addProperty("title", song.entry.title)
                    addProperty("artist", song.entry.artist)
                    addProperty("album", song.entry.album)
                    addProperty("savedAt", song.entry.savedAt)
                })
            }
        })
    }.toString()

    private fun parseList(json: String): List<Song>? {
        val root = runCatching { JsonParser.parseString(json).asJsonObject }.getOrNull() ?: return null
        if (runCatching { root.get("format").asString }.getOrNull() != FORMAT) return null
        val array = runCatching { root.getAsJsonArray("songs") }.getOrNull() ?: return null
        return array.mapNotNull { element ->
            runCatching {
                val song = element.asJsonObject
                fun text(name: String) = song.get(name)?.asString.orEmpty()
                val key = text("key")
                // The key names files here, so only what a key can be gets through.
                if (!KEY.matches(key)) return@runCatching null
                Song(
                    LocalLyricsStore.Entry(key, text("title"), text("artist"), text("album"), song.get("savedAt")?.asLong ?: 0L),
                    ttml = text("file"),
                    cover = song.get("cover")?.asString,
                )
            }.getOrNull()
        }
    }

    private fun uniqueName(name: String, taken: MutableSet<String>): String {
        var unique = name
        var number = 2
        while (!taken.add(unique.lowercase())) unique = "$name (${number++})"
        return unique
    }

    private const val LIST = "songs.json"
    private const val FORMAT = "spicy-lyrics-plus-saved-lyrics"
    private const val MAX_FILE_BYTES = 8 * 1024 * 1024
    private val KEY = Regex("[0-9a-f]{64}")
}
