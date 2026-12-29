package com.tx24.spicyplayer.aod

import com.tx24.spicyplayer.ui.settings.StoredPrefs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AodHoursTest {
    private fun at(hour: Int, minute: Int = 0) = hour * 60 + minute
    private val minute = 60_000L

    @Test
    fun `it may always be up unless something is set`() {
        val always = AodHours.from(StoredPrefs())
        assertFalse(always.limited)
        assertTrue(always.comesUp(at(3)) { error("the music isn't asked about when it doesn't matter") })
        assertFalse(always.rests(at(3), upMs = 24 * 60 * minute, silentMs = 24 * 60 * minute))
    }

    @Test
    fun `only with music, it needs some to come up and goes once it has been quiet`() {
        val hours = AodHours(onlyWithMusic = true)
        assertTrue(hours.comesUp(at(12)) { true })
        assertFalse(hours.comesUp(at(12)) { false })
        // A song changing or a short stop doesn't end it.
        assertFalse(hours.rests(at(12), upMs = 90 * minute, silentMs = 0))
        assertFalse(hours.rests(at(12), upMs = 90 * minute, silentMs = AodHours.SILENCE_MS - 1))
        assertTrue(hours.rests(at(12), upMs = 90 * minute, silentMs = AodHours.SILENCE_MS))
    }

    @Test
    fun `its time is over after the minutes picked`() {
        val hours = AodHours(offAfterMs = 10 * minute)
        assertTrue(hours.comesUp(at(12)) { false })
        assertFalse(hours.rests(at(12), upMs = 10 * minute - 1, silentMs = 0))
        assertTrue(hours.rests(at(12), upMs = 10 * minute, silentMs = 0))
    }

    @Test
    fun `the night can go over midnight or lie within a day`() {
        val over = AodHours(night = at(23) to at(7))
        assertEquals(listOf(true, false, false, false, true), listOf(at(22, 59), at(23), at(0), at(6, 59), at(7)).map { over.comesUp(it) { true } })
        assertTrue(over.rests(at(2), upMs = 0, silentMs = 0))
        val nap = AodHours(night = at(13) to at(15))
        assertEquals(listOf(true, false, false, true, true), listOf(at(12, 59), at(13), at(14, 59), at(15), at(1)).map { nap.comesUp(it) { true } })
        // The same time twice is no hours at all, not the whole day.
        assertTrue(AodHours(night = at(9) to at(9)).comesUp(at(9)) { true })
    }

    @Test
    fun `the settings are read as they're stored`() {
        val prefs = StoredPrefs()
        prefs.edit().putBoolean(AodHours.PREF_ONLY_MUSIC, true).putInt(AodHours.PREF_OFF_AFTER, 30).putBoolean(AodHours.PREF_NIGHT, true)
            .putInt(AodHours.PREF_NIGHT_UNTIL, at(6, 30)).apply()
        assertEquals(AodHours(onlyWithMusic = true, offAfterMs = 30 * minute, night = AodHours.NIGHT_FROM to at(6, 30)), AodHours.from(prefs))
    }
}
