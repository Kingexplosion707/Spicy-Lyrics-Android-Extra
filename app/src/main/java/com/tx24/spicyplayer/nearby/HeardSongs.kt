package com.tx24.spicyplayer.nearby

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** The songs heard nearby, the newest first, each once with how many times it was heard. */
internal class HeardSongs(songs: List<Song> = emptyList()) {
    data class Song(val name: SongName, val atMs: Long, val times: Int)

    private val songs = ArrayList(songs)
    val all: List<Song> get() = songs.toList()

    private fun indexOf(name: SongName): Int = name.key.let { key -> songs.indexOfFirst { it.name.key == key } }

    /** Puts [name] first. Found again within [SAME_MS], it's still the same playing. */
    fun add(name: SongName, nowMs: Long) {
        val before = indexOf(name).takeIf { it >= 0 }?.let(songs::removeAt)
        val times = if (before == null) 1 else if (nowMs - before.atMs in 0 until SAME_MS) before.times else before.times + 1
        songs.add(0, Song(name, nowMs, times))
        while (songs.size > MAX) songs.removeAt(songs.size - 1)
    }

    /** It wasn't [name] after all: takes back the last time it was counted. */
    fun takeBack(name: SongName) {
        val at = indexOf(name)
        if (at < 0) return
        val song = songs[at]
        if (song.times > 1) songs[at] = song.copy(times = song.times - 1) else songs.removeAt(at)
    }

    fun remove(name: SongName) {
        songs.removeAll { it.name == name }
    }

    fun clear() = songs.clear()

    /** Built by hand rather than through Gson's reflection, which R8's renaming would break. */
    fun toJson(): String = JsonArray().apply {
        songs.forEach { song ->
            add(JsonObject().apply {
                addProperty("title", song.name.title)
                addProperty("artist", song.name.artist)
                addProperty("at", song.atMs)
                addProperty("times", song.times)
            })
        }
    }.toString()

    companion object {
        const val MAX = 300
        const val SAME_MS = 10 * 60_000L

        /** Reads what [toJson] wrote; anything unreadable is left out rather than failing the lot. */
        fun fromJson(json: String?): HeardSongs {
            val array = runCatching { JsonParser.parseString(json.orEmpty()).asJsonArray }.getOrNull() ?: return HeardSongs()
            return HeardSongs(
                array.mapNotNull { element ->
                    runCatching {
                        val o = element.asJsonObject
                        Song(SongName(o.get("title").asString, o.get("artist").asString), o.get("at").asLong, o.get("times").asInt.coerceAtLeast(1))
                    }.getOrNull()
                },
            )
        }
    }
}

/** The songs heard ([HeardSongs]), in one small file on the phone and nowhere else. Its functions aren't for the main thread. */
internal object HeardSongsStore {
    private const val FILE = "nearby_heard.json"
    private var loaded: HeardSongs? = null
    private val mutable = MutableStateFlow<List<HeardSongs.Song>?>(null)

    /** The list as it stands; null until it's been read ([load]). */
    val songs: StateFlow<List<HeardSongs.Song>?> = mutable

    private fun file(context: Context) = File(context.applicationContext.filesDir, FILE)

    @Synchronized
    fun load(context: Context): HeardSongs = loaded ?: HeardSongs.fromJson(runCatching { file(context).readText() }.getOrNull()).also {
        loaded = it
        mutable.value = it.all
    }

    @Synchronized
    fun change(context: Context, change: HeardSongs.() -> Unit) {
        val heard = load(context).apply(change)
        mutable.value = heard.all
        runCatching {
            val target = file(context)
            val temp = File(target.parentFile, "$FILE.tmp")
            temp.writeText(heard.toJson())
            if (!temp.renameTo(target)) {
                target.writeText(heard.toJson())
                temp.delete()
            }
        }
    }
}
