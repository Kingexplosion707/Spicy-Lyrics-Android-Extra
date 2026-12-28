package com.tx24.spicyplayer.nearby

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NowPlayingNoteTest {
    @Test fun `the song and artist come out of the title`() {
        assertEquals(SongName("Blinding Lights", "The Weeknd"), NowPlayingNote.read("Blinding Lights by The Weeknd", "Tap to see your song history"))
        assertEquals(SongName("Stand by Me", "Ben E. King"), NowPlayingNote.read("Stand by Me by Ben E. King", null))
    }

    @Test fun `or out of two lines`() {
        assertEquals(SongName("Blinding Lights", "The Weeknd"), NowPlayingNote.read("Blinding Lights", "The Weeknd"))
        assertEquals(SongName("Blinding Lights", "The Weeknd"), NowPlayingNote.read("Blinding Lights", "by The Weeknd • After Hours"))
        assertEquals(SongName("Blinding Lights", "The Weeknd"), NowPlayingNote.read("Now Playing", "Blinding Lights by The Weeknd"))
    }

    @Test fun `a hint is not an artist`() {
        assertNull(NowPlayingNote.read("Now Playing", "Tap to see your song history"))
        assertNull(NowPlayingNote.read("Identify songs nearby", "Turn on Now Playing"))
        assertNull(NowPlayingNote.read(null, null))
        assertNull(NowPlayingNote.read("", " "))
    }

    @Test fun `only Now Playing's own notifications count`() {
        assertTrue(NowPlayingNote.isFrom(NowPlayingNote.APP, "anything"))
        assertTrue(NowPlayingNote.isFrom("com.google.android.as", "com.google.intelligence.sense.ambientmusic.MusicNotificationChannel"))
        assertFalse(NowPlayingNote.isFrom("com.google.android.as", "live_translate"))
        assertFalse(NowPlayingNote.isFrom("com.spotify.music", "music"))
        assertFalse(NowPlayingNote.isFrom(null, null))
    }

    @Test fun `spelling doesn't make it another song`() {
        assertEquals(SongName("Don't Stop Me Now", "Queen").key, SongName("don’t stop me now", "QUEEN").key)
    }
}
