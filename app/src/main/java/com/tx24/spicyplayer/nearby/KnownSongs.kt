package com.tx24.spicyplayer.nearby

import android.content.Context
import com.tx24.spicyplayer.nativecore.SpicyNative
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.security.MessageDigest

/** A song the music nearby can be lined up with: its spectral peaks, and what's known of it. */
internal class KnownSong(val name: SongName, val album: String, val durationMs: Long, val peaks: IntArray)

/**
 * The songs lined up with before, kept as their peaks (about 20 KB each; no sound can be made
 * from them) in the app's cache: heard again, they're recognized and placed on the phone with
 * nothing asked of anyone. The [MAX_SONGS] last heard are kept. Never on the main thread.
 */
internal class KnownSongs(context: Context) {
    private val dir = File(context.cacheDir, "nearby")
    private val memory = HashMap<String, KnownSong>()

    private fun file(name: SongName) = File(
        dir, MessageDigest.getInstance("SHA-256").digest(name.key.toByteArray()).take(12).joinToString("") { "%02x".format(it) } + EXTENSION,
    )

    @Synchronized
    fun get(name: SongName): KnownSong? {
        val f = file(name)
        return (memory[f.name] ?: read(f)?.also { memory[f.name] = it })?.also { f.setLastModified(System.currentTimeMillis()) }
    }

    @Synchronized
    fun put(song: KnownSong) {
        dir.mkdirs()
        val f = file(song.name)
        memory[f.name] = song
        runCatching {
            DataOutputStream(f.outputStream().buffered()).use { out ->
                out.writeInt(FORMAT)
                out.writeUTF(song.name.title)
                out.writeUTF(song.name.artist)
                out.writeUTF(song.album)
                out.writeLong(song.durationMs)
                out.writeInt(song.peaks.size)
                song.peaks.forEach(out::writeInt)
            }
        }.onFailure { f.delete() }
        val files = files()
        files.sortedBy { it.lastModified() }.take((files.size - MAX_SONGS).coerceAtLeast(0)).forEach {
            memory.remove(it.name)
            it.delete()
        }
    }

    /** The song a recording's [peaks] are of, and its place there, when one stands out beyond doubt. */
    @Synchronized
    fun recognize(peaks: IntArray): Pair<KnownSong, SongPlace>? {
        var best: Pair<KnownSong, SongPlace>? = null
        for (f in files()) {
            val song = memory[f.name] ?: read(f)?.also { memory[f.name] = it } ?: continue
            val place = SongPlace.of(SpicyNative.nearbyPlace(peaks, song.peaks)) ?: continue
            if (place.sure && place.score >= SongPlace.STRANGER_SCORE && place.score > (best?.second?.score ?: 0f)) best = song to place
        }
        return best
    }

    /** Lets go of what's in memory; the files stay. */
    @Synchronized
    fun rest() = memory.clear()

    private fun files(): List<File> = dir.listFiles { f -> f.name.endsWith(EXTENSION) }?.toList().orEmpty()

    private fun read(f: File): KnownSong? = if (!f.isFile) null else runCatching {
        DataInputStream(f.inputStream().buffered()).use { input ->
            if (input.readInt() != FORMAT) return@use null
            val name = SongName(input.readUTF(), input.readUTF())
            val album = input.readUTF()
            val duration = input.readLong()
            KnownSong(name, album, duration, IntArray(input.readInt().coerceIn(0, 200_000)) { input.readInt() })
        }
    }.getOrNull()

    private companion object {
        const val EXTENSION = ".peaks"
        /** Bump when the native peaks change, or old ones are matched against new. */
        const val FORMAT = 1
        const val MAX_SONGS = 120
    }
}
