package com.tx24.spicyplayer.network.data

import com.tx24.spicyplayer.network.data.TrackNameCleaner.Names
import org.junit.Assert.assertEquals
import org.junit.Test

class TrackNameCleanerTest {
    @Test fun taggedTrackPassesThrough() {
        assertEquals(Names("7 rings", "Ariana Grande"), TrackNameCleaner.clean("7 rings", "Ariana Grande"))
        assertEquals(Names("Song - Remix", "A"), TrackNameCleaner.clean("Song - Remix (Official Video)", "A"))
        assertEquals(Names("Song (Remix)", "A"), TrackNameCleaner.clean("Song (Remix)", "A"))
    }

    @Test fun youTubeVideoBecomesTheSong() {
        assertEquals(Names("Never Gonna Give You Up", "Rick Astley"),
            TrackNameCleaner.clean("Rick Astley - Never Gonna Give You Up (Official Music Video)", "RickAstleyVEVO"))
        assertEquals(Names("Blinding Lights", "The Weeknd"), TrackNameCleaner.clean("Blinding Lights", "The Weeknd - Topic"))
        assertEquals(Names("Levitating", "Dua Lipa"), TrackNameCleaner.clean("Levitating [Official Visualiser]", "Dua Lipa"))
        // The part before the dash isn't the channel: it stays in the title.
        assertEquals(Names("Intro - Outro", "Band"), TrackNameCleaner.clean("Intro - Outro", "Band"))
    }

    @Test fun fileNameWithoutArtistIsSplit() {
        assertEquals(Names("INDUSTRY BABY", "Lil Nas X"),
            TrackNameCleaner.clean("03 - Lil Nas X - INDUSTRY BABY (Official Video).mp3", "<unknown>"))
        assertEquals(Names("Blinding Lights", "The Weeknd"), TrackNameCleaner.clean("The_Weeknd_-_Blinding_Lights.flac", ""))
        assertEquals(Names("Song (Remix)", "Artist"), TrackNameCleaner.clean("01 Artist - Song (Remix) [Lyrics].m4a", "Unknown artist"))
    }

    @Test fun fileNameWithKnownArtistKeepsArtist() {
        assertEquals(Names("Levitating", "Dua Lipa"), TrackNameCleaner.clean("05. Levitating.opus", "Dua Lipa"))
        assertEquals(Names("7 rings", "Ariana Grande"), TrackNameCleaner.clean("7 rings.mp3", "Ariana Grande"))
    }

    @Test fun titleWithoutSeparatorStaysArtistless() {
        assertEquals(Names("Some Song", ""), TrackNameCleaner.clean("Some Song.mp3", ""))
    }

    @Test fun romanizedCopyOfTheTitleIsDropped() {
        // Issue #115: YouTube Music puts the romanized title after the original.
        assertEquals(Names("夜に駆ける", "YOASOBI"), TrackNameCleaner.clean("夜に駆ける (Yoru ni Kakeru)", "YOASOBI"))
        assertEquals("群青", TrackNameCleaner.withoutRomanizedTitle("群青 [Gunjou]"))
        assertEquals("残酷な天使のテーゼ", TrackNameCleaner.withoutRomanizedTitle("残酷な天使のテーゼ（Zankoku na Tenshi no Thesis）"))
        assertEquals("아로하", TrackNameCleaner.withoutRomanizedTitle("아로하 (Aloha)"))
    }

    @Test fun versionsCreditsAndLatinTitlesKeepTheirBrackets() {
        listOf(
            "残響散歌 (From \"Demon Slayer\")", "怪物 (TV Size)", "うっせぇわ (Remix)", "紅蓮華 (feat. LiSA)",
            "unravel (Acoustic Version)", "Lemon (レモン)", "Lemon (Live)", "白日 (Off Vocal)", "Song (Yoru)",
        ).forEach { assertEquals(it, it, TrackNameCleaner.withoutRomanizedTitle(it)) }
    }
}
