package com.tx24.spicyplayer.stats

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.io.File

/**
 * Keeps a [ListeningLog] in [dir], as two files: the log itself, and a journal of what was heard
 * since it was written. Adding a song writes one short line to the journal, however long the
 * history is; the log is only read when somebody looks ([load]), which also takes the journal
 * into it once that has grown.
 *
 * The log says which journal goes on from it (a number, near the start of the file), so when the
 * app is stopped halfway through that, no song is counted twice or lost. Safe to use from any
 * thread, though not the main one: it reads and writes files.
 */
class ListeningStore(private val dir: File, private val keepDays: Int = KEEP_DAYS) {
    private val main = File(dir, "listening-stats.json")
    private val temp = File(dir, "listening-stats.json.new")
    /** The journal in use, once it's known. */
    private var number: Int? = null
    private var looked = false

    private fun journal(number: Int) = File(dir, "listening-stats.$number.log")

    /** Adds [ms] and [plays] of a song; see [ListeningLog.add]. */
    @Synchronized
    fun add(day: Long, hour: Int, key: String, title: String, artist: String, ms: Long, plays: Int) {
        if (ms <= 0 && plays <= 0) return
        val line = JsonObject().apply {
            addProperty("d", day)
            addProperty("h", hour)
            addProperty("k", key)
            addProperty("t", title)
            addProperty("a", artist)
            addProperty("ms", ms)
            addProperty("n", plays)
        }
        val file = journal(current())
        // A new line first: one cut short by the phone turning off then spoils only itself.
        file.appendText("\n$line")
        if (file.length() > LONG_JOURNAL_BYTES) load()
    }

    /** Everything heard so far. */
    @Synchronized
    fun load(): ListeningLog {
        val log = ListeningLog.fromJson(text())
        val file = journal(current())
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList()).filter { it.isNotBlank() }
        for (line in lines) {
            runCatching {
                val entry = JsonParser.parseString(line).asJsonObject
                log.add(
                    entry.get("d").asLong, entry.get("k").asString, entry.get("t").asString, entry.get("a").asString,
                    entry.get("ms").asLong, entry.get("n").asInt, entry.get("h").asInt,
                )
            }
        }
        if (lines.size > TAKE_IN_LINES) save(log)
        return log
    }

    /** Takes in a history from elsewhere, see [ListeningLog.merge]; false when [text] isn't one, or it couldn't be kept. */
    @Synchronized
    fun merge(text: String): Boolean {
        val other = ListeningLog.fromJson(text)
        if (other.isEmpty) return false
        val log = load()
        log.merge(other)
        return save(log)
    }

    @Synchronized
    fun clear() {
        temp.delete()
        main.delete()
        dropJournals(keep = null)
        number = null
    }

    /** Writes [log] whole, with a new, empty journal to go on from it. */
    private fun save(log: ListeningLog): Boolean = runCatching {
        log.keepNewest(keepDays)
        val next = current() + 1
        temp.writeText(log.toJson(next))
        if (!temp.renameTo(main)) {
            main.delete()
            check(temp.renameTo(main))
        }
        number = next
        dropJournals(keep = next)
    }.isSuccess

    private fun text(): String {
        recover()
        return runCatching { main.readText() }.getOrDefault("")
    }

    /**
     * Without a log, what was being written when the app was stopped is either whole and was about
     * to take its place, or cut short, and then the journal still has all of it.
     */
    private fun recover() {
        if (looked) return
        looked = true
        if (main.isFile || !temp.isFile) return
        val whole = runCatching { !ListeningLog.fromJson(temp.readText()).isEmpty }.getOrDefault(false)
        if (whole) temp.renameTo(main) else temp.delete()
    }

    /** The number of the journal in use, from the start of the log's file. */
    private fun current(): Int = number ?: run {
        recover()
        val head = runCatching {
            main.bufferedReader().use { reader ->
                CharArray(HEAD_CHARS).let { String(it, 0, reader.read(it).coerceAtLeast(0)) }
            }
        }.getOrDefault("")
        (NUMBER.find(head)?.groupValues?.get(1)?.toIntOrNull() ?: 0).also {
            number = it
            dropJournals(keep = it)
        }
    }

    /** Deletes the journals already taken in: all but the one numbered [keep]. */
    private fun dropJournals(keep: Int?) {
        dir.listFiles().orEmpty().forEach { file ->
            val found = JOURNAL.matchEntire(file.name)?.groupValues?.get(1)?.toIntOrNull() ?: return@forEach
            if (found != keep) file.delete()
        }
    }

    companion object {
        /** So many days with music on them are kept; older ones are let go. */
        const val KEEP_DAYS = 800
        /** The journal is taken into the log when it's read with more lines than this. */
        internal const val TAKE_IN_LINES = 200
        /** And without anybody looking once it's this long: months of listening. */
        private const val LONG_JOURNAL_BYTES = 1_000_000L
        private const val HEAD_CHARS = 64
        private val NUMBER = Regex("\"g\":(\\d+)")
        private val JOURNAL = Regex("listening-stats\\.(\\d+)\\.log")
    }
}
