package com.tx24.spicyplayer.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ListeningLogTest {
    private fun log() = ListeningLog().apply {
        add(100, "a", "Song A", "Artist One, Guest", 200_000, 1)
        add(101, "a", "Song A", "Artist One, Guest", 400_000, 2)
        add(101, "b", "Song B", "artist one", 100_000, 1)
        add(101, "c", "Song C", "Other", 500_000, 1)
    }

    @Test fun ranksSongsAndArtistsByTime() {
        val all = log().summary(0, 1_000)
        assertEquals(1_200_000, all.ms)
        assertEquals(5, all.plays)
        assertEquals(3, all.songs)
        assertEquals(2, all.artists)
        assertEquals(listOf("Song A", "Song C", "Song B"), all.topSongs.map { it.name })
        // The guest doesn't split the artist, nor does the spelling's case.
        assertEquals(listOf("Artist One" to 700_000L, "Other" to 500_000L), all.topArtists.map { it.name to it.ms })
    }

    @Test fun aPeriodCountsOnlyItsDays() {
        val day = log().summary(100, 100)
        assertEquals(200_000, day.ms)
        assertEquals(1, day.songs)
    }

    @Test fun survivesBeingSaved() {
        val read = ListeningLog.fromJson(log().toJson())
        assertEquals(log().summary(0, 1_000), read.summary(0, 1_000))
        assertTrue(ListeningLog.fromJson("not json").isEmpty)
    }

    @Test fun ranksByPlaysToo() {
        val log = log().apply { add(102, "d", "Song D", "Third", 60_000, 9) }
        assertEquals(listOf("Song D", "Song A"), log.summary(0, 1_000, top = 2, by = ListeningLog.Rank.Plays).topSongs.map { it.name })
        assertEquals(listOf("Third", "Artist One", "Other"), log.summary(0, 1_000, by = ListeningLog.Rank.Plays).topArtists.map { it.name })
        assertEquals("Song A", log.summary(0, 1_000).topSongs.first().name)
    }

    @Test fun countsArtistsNotHeardBefore() {
        assertEquals(null, log().summary(0, 1_000).newArtists)
        // "Artist One" was heard on day 100, "Other" wasn't.
        assertEquals(1, log().summary(101, 101).newArtists)
    }

    @Test fun barsCoverEveryDay() {
        val bars = log().bars(99, 102, ListeningLog.Step.Day)
        assertEquals(listOf(0L, 200_000L, 1_000_000L, 0L), bars.map { it.ms })
        assertEquals(listOf(0, 1, 4, 0), bars.map { it.plays })
    }

    @Test fun barsOfWeeksEndToday() {
        val bars = log().bars(90, 104, ListeningLog.Step.Week)
        assertEquals(listOf(84L to 90L, 91L to 97L, 98L to 104L), bars.map { it.first to it.last })
        assertEquals(listOf(0L, 0L, 1_200_000L), bars.map { it.ms })
    }

    @Test fun barsOfMonthsFollowTheCalendar() {
        val start = java.time.LocalDate.of(2024, 1, 20).toEpochDay()
        val end = java.time.LocalDate.of(2024, 3, 5).toEpochDay()
        val log = ListeningLog().apply {
            add(java.time.LocalDate.of(2024, 2, 29).toEpochDay(), "a", "A", "B", 1_000, 1)
            add(end, "a", "A", "B", 2_000, 1)
        }
        val bars = log.bars(start, end, ListeningLog.Step.Month)
        assertEquals(listOf(0L, 1_000L, 2_000L), bars.map { it.ms })
        assertEquals(java.time.LocalDate.of(2024, 2, 1).toEpochDay(), bars[1].first)
        assertEquals(end, bars.last().last)
    }

    @Test fun streaksRunUpToTodayOrYesterday() {
        val log = ListeningLog().apply {
            for (day in listOf(10L, 11L, 12L, 13L, 20L, 21L, 22L)) add(day, "a", "A", "B", 60_000, 1)
            // A few seconds aren't a day of music.
            add(23, "a", "A", "B", 5_000, 0)
        }
        assertEquals(3, log.streak(22))
        assertEquals(3, log.streak(23))
        assertEquals(0, log.streak(24))
        assertEquals(4, log.longestStreak())
        assertEquals(0, ListeningLog().longestStreak())
    }

    @Test fun keepsTheHoursOfTheDay() {
        val log = ListeningLog().apply {
            add(10, "a", "A", "B", 60_000, 1, hour = 8)
            add(10, "b", "B", "B", 30_000, 1, hour = 23)
            add(11, "a", "A", "B", 10_000, 0, hour = 8)
            add(11, "a", "A", "B", 99_000, 0)
        }
        val read = ListeningLog.fromJson(log.toJson())
        assertEquals(70_000, read.hours(0, 100)[8])
        assertEquals(30_000, read.hours(0, 100)[23])
        assertEquals(60_000, read.hours(10, 10)[8])
        assertEquals(100_000, read.hours(0, 100).sum())
    }

    @Test fun readsHistoriesFromBeforeHoursWereKept() {
        val old = """{"v":1,"days":{"10":{"a":{"t":"A","a":"B","ms":1000,"n":1}}}}"""
        assertEquals(1_000, ListeningLog.fromJson(old).summary(0, 100).ms)
        assertEquals(0, ListeningLog.fromJson(old).hours(0, 100).sum())
    }

    @Test fun bringingACopyBackTwiceChangesNothing() {
        val mine = log().apply { add(102, "d", "Song D", "Third", 60_000, 1, hour = 7) }
        val copy = log().apply { add(101, "a", "Song A", "Artist One, Guest", 50_000, 1, hour = 9) }
        mine.merge(copy)
        val once = mine.toJson()
        mine.merge(copy)
        assertEquals(once, mine.toJson())
        // Day 101 of the copy had 450 s of Song A, and this one 400 s.
        assertEquals(450_000, mine.summary(101, 101).topSongs.first { it.name == "Song A" }.ms)
        assertEquals(60_000, mine.summary(102, 102).ms)
        assertEquals(50_000, mine.hours(0, 1_000)[9])
    }

    @Test fun countsEachTimeARepeatingSongGoesRound() {
        val song = 180_000L
        assertEquals(0, ListeningLog.playsAfter(29_000, song))
        assertEquals(1, ListeningLog.playsAfter(30_000, song))
        assertEquals(1, ListeningLog.playsAfter(180_000, song))
        assertEquals(2, ListeningLog.playsAfter(210_000, song))
        assertEquals(10, ListeningLog.playsAfter(10 * song, song))
        // A short interlude counts once most of it is heard; a stream of no known length only once.
        assertEquals(1, ListeningLog.playsAfter(18_000, 20_000))
        assertEquals(1, ListeningLog.playsAfter(3_600_000, 0))
        assertEquals(0, ListeningLog.playsAfter(0, 0))
        assertEquals(0, ListenBrainz.listensAfter(80_000, song))
        assertEquals(1, ListenBrainz.listensAfter(90_000, song))
        assertEquals(2, ListenBrainz.listensAfter(270_000, song))
    }

    @Test fun keepsTheNewestDays() {
        val log = log().apply { keepNewest(1) }
        assertEquals(1_000_000, log.summary(0, 1_000).ms)
        assertEquals(101L, log.firstDay)
    }

    @Test fun aClockSetYearsAheadLosesNothing() {
        val log = log().apply {
            add(40_000, "a", "Song A", "Artist One", 1_000, 1, hour = 3)
            keepNewest(800)
        }
        assertEquals(1_200_000, log.summary(0, 1_000).ms)
        assertEquals(1_000, log.hours(0, 50_000).sum())
    }

    @Test fun readsDurationsAndArtists() {
        assertEquals("under a minute", ListeningLog.duration(59_000))
        assertEquals("12 min", ListeningLog.duration(12 * 60_000L))
        assertEquals("3 h 5 min", ListeningLog.duration(185 * 60_000L))
        assertEquals("Daft Punk", ListeningLog.leadArtist("Daft Punk feat. Pharrell Williams"))
        assertEquals("Unknown artist", ListeningLog.leadArtist(" "))
    }
}
