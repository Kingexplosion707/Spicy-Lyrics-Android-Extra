package com.tx24.spicyplayer.stats

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import java.time.LocalDate

/**
 * What was listened to, kept on the phone only: per day and song, the time it played and how many
 * times it was played, and per day the time played in each of its hours. A day is its number since
 * 1970 in the phone's own time zone. Safe to use from any thread.
 */
class ListeningLog {
    private class Entry(val title: String, val artist: String, var ms: Long, var plays: Int)

    /** One row of a chart: a song (with its artist) or an artist. */
    data class Row(val name: String, val detail: String, val ms: Long, val plays: Int)

    data class Summary(
        val ms: Long,
        val plays: Int,
        val songs: Int,
        val artists: Int,
        val topSongs: List<Row>,
        val topArtists: List<Row>,
        /** Artists never heard before these days; null when there is nothing from before to go by. */
        val newArtists: Int? = null,
    )

    /** What was played over the days [first] to [last]. */
    data class Bar(val first: Long, val last: Long, val ms: Long, val plays: Int)

    /** The days one [Bar] covers. */
    enum class Step { Day, Week, Month }

    /** What the charts are ranked by. */
    enum class Rank { Time, Plays }

    private val days = sortedMapOf<Long, MutableMap<String, Entry>>()
    private val hours = sortedMapOf<Long, LongArray>()

    val isEmpty: Boolean @Synchronized get() = days.isEmpty()

    /** The first day with anything on it, or null. */
    val firstDay: Long? @Synchronized get() = if (days.isEmpty()) null else days.firstKey()

    /** Adds [ms] of listening, in the [hour] it ended (0 to 23, or -1 when that isn't known), and [plays] plays of the song under [key] on [day]. */
    @Synchronized
    fun add(day: Long, key: String, title: String, artist: String, ms: Long, plays: Int, hour: Int = -1) {
        if (ms <= 0 && plays <= 0) return
        val entry = days.getOrPut(day) { linkedMapOf() }.getOrPut(key) { Entry(title, artist, 0, 0) }
        entry.ms += ms.coerceAtLeast(0)
        entry.plays += plays.coerceAtLeast(0)
        if (hour in 0..23) hours.getOrPut(day) { LongArray(24) }[hour] += ms.coerceAtLeast(0)
    }

    /**
     * Takes in what [other] has, for a history brought back from a copy: per day and song (and
     * hour) the larger of the two counts, so bringing the same copy back twice changes nothing.
     */
    fun merge(other: ListeningLog) {
        // Through a copy, so that the two locks are never held at once.
        val theirs = fromJson(other.toJson())
        synchronized(this) {
            for ((day, songs) in theirs.days) {
                val mine = days.getOrPut(day) { linkedMapOf() }
                for ((key, entry) in songs) {
                    val here = mine.getOrPut(key) { Entry(entry.title, entry.artist, 0, 0) }
                    here.ms = maxOf(here.ms, entry.ms)
                    here.plays = maxOf(here.plays, entry.plays)
                }
            }
            for ((day, times) in theirs.hours) {
                val mine = hours.getOrPut(day) { LongArray(24) }
                for (hour in times.indices) mine[hour] = maxOf(mine[hour], times[hour])
            }
        }
    }

    /**
     * Drops the oldest days, so that no more than [count] with anything on them are left. Counted
     * rather than reckoned from today, so a phone whose clock was once set years ahead loses nothing.
     */
    @Synchronized
    fun keepNewest(count: Int) {
        while (days.size > count) days.remove(days.firstKey())
        if (days.isEmpty()) hours.clear() else hours.headMap(days.firstKey()).clear()
    }

    @Synchronized
    fun clear() {
        days.clear()
        hours.clear()
    }

    /** The totals and the charts for [fromDay]..[toDay], songs and artists ranked [by] time played or plays, the [top] of each. */
    @Synchronized
    fun summary(fromDay: Long, toDay: Long, top: Int = 10, by: Rank = Rank.Time): Summary {
        val songs = LinkedHashMap<String, Entry>()
        for (day in days.subMap(fromDay, toDay + 1).values) {
            for ((key, entry) in day) {
                val sum = songs.getOrPut(key) { Entry(entry.title, entry.artist, 0, 0) }
                sum.ms += entry.ms
                sum.plays += entry.plays
            }
        }
        val artists = LinkedHashMap<String, Entry>()
        for (song in songs.values) {
            val name = leadArtist(song.artist)
            val sum = artists.getOrPut(name.lowercase()) { Entry(name, "", 0, 0) }
            sum.ms += song.ms
            sum.plays += song.plays
        }
        val before = days.headMap(fromDay)
        val known = if (before.isEmpty()) null else {
            before.values.flatMapTo(HashSet()) { day -> day.values.map { it.artist } }.mapTo(HashSet()) { leadArtist(it).lowercase() }
        }
        val order = when (by) {
            Rank.Time -> compareByDescending<Entry> { it.ms }.thenByDescending { it.plays }
            Rank.Plays -> compareByDescending<Entry> { it.plays }.thenByDescending { it.ms }
        }
        return Summary(
            ms = songs.values.sumOf { it.ms },
            plays = songs.values.sumOf { it.plays },
            songs = songs.size,
            artists = artists.size,
            topSongs = songs.values.sortedWith(order).take(top).map { Row(it.title, it.artist, it.ms, it.plays) },
            topArtists = artists.values.sortedWith(order).take(top).map { Row(it.title, "", it.ms, it.plays) },
            newArtists = known?.let { artists.keys.count { name -> name !in it } },
        )
    }

    /**
     * The days [fromDay]..[toDay] as the bars of a chart, those with nothing on them included:
     * each day, each seven days back from [toDay], or each calendar month.
     */
    @Synchronized
    fun bars(fromDay: Long, toDay: Long, step: Step): List<Bar> {
        val bars = ArrayList<Bar>()
        var first = when (step) {
            // Whole weeks, the last one ending today.
            Step.Week -> toDay - ((toDay - fromDay) / 7 + 1) * 7 + 1
            Step.Day, Step.Month -> fromDay
        }
        while (first <= toDay) {
            val last = when (step) {
                Step.Day -> first
                Step.Week -> first + 6
                Step.Month -> LocalDate.ofEpochDay(first).let { it.withDayOfMonth(it.lengthOfMonth()).toEpochDay() }
            }.coerceAtMost(toDay)
            var ms = 0L
            var plays = 0
            for (day in days.subMap(first, last + 1).values) for (entry in day.values) {
                ms += entry.ms
                plays += entry.plays
            }
            bars += Bar(first, last, ms, plays)
            first = last + 1
        }
        return bars
    }

    /** The time played in each hour of the day over [fromDay]..[toDay]; days from before hours were kept add nothing. */
    @Synchronized
    fun hours(fromDay: Long, toDay: Long): LongArray {
        val sum = LongArray(24)
        for (day in hours.subMap(fromDay, toDay + 1).values) for (hour in sum.indices) sum[hour] += day[hour]
        return sum
    }

    /** How many days in a row had music, up to [today], or up to yesterday while today has had none yet. */
    @Synchronized
    fun streak(today: Long): Int {
        var day = if (counts(today)) today else today - 1
        var run = 0
        while (counts(day)) {
            run++
            day--
        }
        return run
    }

    /** The most days in a row that ever had music. */
    @Synchronized
    fun longestStreak(): Int {
        var best = 0
        var run = 0
        var previous = Long.MIN_VALUE
        for (day in days.keys) {
            if (!counts(day)) continue
            run = if (day == previous + 1) run + 1 else 1
            previous = day
            best = maxOf(best, run)
        }
        return best
    }

    private fun counts(day: Long): Boolean = (days[day]?.values?.sumOf { it.ms } ?: 0L) >= STREAK_MS

    /** [journal] is the number of the journal that goes on from here (see [ListeningStore]); it comes first in the text. */
    @Synchronized
    fun toJson(journal: Int = 0): String {
        val root = JsonObject()
        root.addProperty("v", 1)
        root.addProperty("g", journal)
        val all = JsonObject()
        for ((day, songs) in days) {
            val one = JsonObject()
            for ((key, entry) in songs) {
                one.add(key, JsonObject().apply {
                    addProperty("t", entry.title)
                    addProperty("a", entry.artist)
                    addProperty("ms", entry.ms)
                    addProperty("n", entry.plays)
                })
            }
            all.add(day.toString(), one)
        }
        root.add("days", all)
        if (hours.isNotEmpty()) {
            root.add("hours", JsonObject().apply {
                for ((day, times) in hours) add(day.toString(), JsonArray().apply { times.forEach { add(it) } })
            })
        }
        return root.toString()
    }

    companion object {
        /** A day has to have had this much music to count toward a streak. */
        private const val STREAK_MS = 30_000L
        /** A song counts as played once this much of it has been heard. */
        private const val PLAY_AFTER_MS = 30_000L

        /** Reads what [toJson] wrote; anything else gives an empty log. */
        fun fromJson(text: String): ListeningLog {
            val log = ListeningLog()
            runCatching {
                val root = JsonParser.parseString(text).asJsonObject
                val all = root.getAsJsonObject("days") ?: return log
                for ((day, songs) in all.entrySet()) {
                    val number = day.toLongOrNull() ?: continue
                    for ((key, value) in songs.asJsonObject.entrySet()) {
                        val entry = value.asJsonObject
                        log.add(number, key, entry.get("t").asString, entry.get("a").asString, entry.get("ms").asLong, entry.get("n").asInt)
                    }
                }
                for ((day, times) in root.getAsJsonObject("hours")?.entrySet().orEmpty()) {
                    val number = day.toLongOrNull() ?: continue
                    val read = times.asJsonArray
                    if (read.size() == 24) log.hours[number] = LongArray(24) { read[it].asLong }
                }
            }
            return log
        }

        /**
         * How many times a song of [lengthMs] has been played once [heardMs] of it have been
         * heard: once after half a minute (or most of a shorter song), and again for every
         * further length of it, as when it repeats. A length of 0 isn't known, and gives one.
         */
        fun playsAfter(heardMs: Long, lengthMs: Long): Int {
            val once = if (lengthMs > 0L) minOf(PLAY_AFTER_MS, lengthMs * 4 / 5) else PLAY_AFTER_MS
            return listens(heardMs, lengthMs, once)
        }

        /** [playsAfter] for a play that counts after [onceMs]. */
        internal fun listens(heardMs: Long, lengthMs: Long, onceMs: Long): Int = when {
            heardMs < onceMs.coerceAtLeast(1L) -> 0
            // Unknown, or too short to be a song's.
            lengthMs < 5_000L -> 1
            else -> (1 + (heardMs - onceMs) / lengthMs).toInt()
        }

        /** The first artist of a credit like "A, B" or "A feat. B". */
        fun leadArtist(artist: String): String =
            artist.split(CREDIT).firstOrNull()?.trim()
                .orEmpty().ifBlank { artist.trim().ifBlank { "Unknown artist" } }

        private val CREDIT = Regex("\\s*(,|;| feat\\.? | ft\\.? )\\s*", RegexOption.IGNORE_CASE)

        /** "3 h 5 min", "12 min" or "under a minute". */
        fun duration(ms: Long): String {
            val minutes = ms / 60_000
            return when {
                minutes < 1 -> "under a minute"
                minutes < 60 -> "$minutes min"
                else -> "${minutes / 60} h ${minutes % 60} min"
            }
        }
    }
}
