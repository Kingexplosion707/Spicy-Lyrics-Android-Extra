package com.tx24.spicyplayer.playback

import com.tx24.spicyplayer.playback.SleepCountdown.Song
import com.tx24.spicyplayer.playback.SleepCountdown.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepCountdownTest {
    private val minute = 60_000L
    private fun at(minutes: Int, fadeMs: Long = 15_000L, finishSong: Boolean = false) =
        SleepCountdown(SleepTimer(endsAtMs = minutes * minute, finishSong = finishSong), fadeMs)
    private fun after(songs: Int) = SleepCountdown(SleepTimer(endsAtMs = 0L, songs = songs), fadeMs = 15_000L)
    private fun song(key: String, positionMs: Long, lengthMs: Long = 180_000L) = Song(key, positionMs, lengthMs)

    @Test
    fun `minutes left round up so a timer never reads 0 before it ends`() {
        val timer = SleepTimer(endsAtMs = 10 * minute)
        assertEquals(10, timer.minutesLeft(0L))
        assertEquals(10, timer.minutesLeft(1L))
        assertEquals(1, timer.minutesLeft(9 * minute + 59_000L))
        assertEquals(0, timer.minutesLeft(10 * minute))
        assertEquals(0, timer.minutesLeft(11 * minute))
        assertEquals(0, SleepTimer(endsAtMs = 0L, songs = 2).minutesLeft(5L))
    }

    @Test
    fun `a set time waits, fades and pauses`() {
        val countdown = at(10)
        assertEquals(Step.Wait(10 * minute - 15_000L), countdown.look(0L, song("a", 0L), playing = true))
        assertEquals(Step.Fade(1f), countdown.look(10 * minute - 15_000L, song("d", 5_000L), playing = true))
        assertEquals(Step.Fade(0.2f), countdown.look(10 * minute - 3_000L, song("d", 17_000L), playing = true))
        assertEquals(Step.Pause, countdown.look(10 * minute, song("d", 20_000L), playing = true))
    }

    @Test
    fun `nothing fades while the music is paused`() {
        assertEquals(Step.Wait(3_000L), at(10).look(10 * minute - 3_000L, song("d", 17_000L), playing = false))
        assertEquals(Step.Pause, at(10).look(10 * minute, song("d", 17_000L), playing = false))
    }

    @Test
    fun `no fade means full volume to the end`() {
        val countdown = at(10, fadeMs = 0L)
        assertEquals(Step.Wait(1L), countdown.look(10 * minute - 1L, song("d", 0L), playing = true))
        assertEquals(Step.Pause, countdown.look(10 * minute, song("d", 1L), playing = true))
    }

    @Test
    fun `the end of the song pauses just before it, fading into it`() {
        val countdown = after(1)
        assertEquals(Step.Wait(180_000L - 100_000L - 1_200L - 15_000L), countdown.look(0L, song("a", 100_000L), playing = true))
        assertTrue(countdown.look(70_000L, song("a", 170_000L), playing = true) is Step.Fade)
        assertEquals(Step.Pause, countdown.look(78_800L, song("a", 178_800L), playing = true))
    }

    @Test
    fun `a song that ends early or is skipped pauses at once`() {
        val countdown = after(1)
        countdown.look(0L, song("a", 100_000L), playing = true)
        assertEquals(Step.Pause, countdown.look(1_000L, song("b", 0L), playing = true))
    }

    @Test
    fun `set before a song is known, the first one is the one to end`() {
        val countdown = after(1)
        assertTrue(countdown.look(0L, null, playing = false) is Step.Wait)
        assertTrue(countdown.look(500L, song("a", 0L, lengthMs = 0L), playing = true) is Step.Wait)
        assertTrue(countdown.look(900L, song("a", 400L), playing = true) is Step.Wait)
        assertEquals(1, countdown.timer.songs)
    }

    @Test
    fun `several songs count down as each ends`() {
        val countdown = after(3)
        assertTrue(countdown.look(0L, song("a", 170_000L), playing = true) is Step.Wait)
        assertTrue(countdown.look(12_000L, song("b", 2_000L), playing = true) is Step.Wait)
        assertEquals(2, countdown.timer.songs)
        assertTrue(countdown.look(200_000L, song("c", 2_000L), playing = true) is Step.Wait)
        assertEquals(1, countdown.timer.songs)
        // The last one ends as a single song does.
        assertEquals(Step.Pause, countdown.look(376_800L, song("c", 178_800L), playing = true))
    }

    @Test
    fun `a new song isn't timed by where the last one was`() {
        val countdown = after(2)
        countdown.look(0L, song("a", 170_000L), playing = true)
        // Named before the player says where it is: the position is still the last song's.
        assertEquals(Step.Wait(1_000L), countdown.look(10_000L, song("b", 180_000L), playing = true))
        assertEquals(1, countdown.timer.songs)
        assertEquals(Step.Wait(180_000L - 1_000L - 1_200L - 15_000L), countdown.look(11_000L, song("b", 1_000L), playing = true))
        assertEquals(1, countdown.timer.songs)
    }

    @Test
    fun `a gap between songs isn't a song of its own`() {
        val countdown = after(2)
        countdown.look(0L, song("a", 170_000L), playing = true)
        assertTrue(countdown.look(11_000L, null, playing = false) is Step.Wait)
        countdown.look(12_000L, song("b", 0L), playing = true)
        assertEquals(1, countdown.timer.songs)
    }

    @Test
    fun `a song its player drops for a moment hasn't ended`() {
        val countdown = after(1)
        countdown.look(0L, song("a", 100_000L), playing = true)
        assertTrue(countdown.look(25_000L, null, playing = false) is Step.Wait)
        assertTrue(countdown.look(26_000L, song("a", 126_000L), playing = true) is Step.Wait)
        assertEquals(1, countdown.timer.songs)
        // Back with another song, the one waited for is over.
        countdown.look(50_000L, null, playing = false)
        assertEquals(Step.Pause, countdown.look(51_000L, song("b", 0L), playing = true))
    }

    @Test
    fun `a player that goes away for good has ended its song`() {
        val countdown = after(1)
        countdown.look(0L, song("a", 100_000L), playing = true)
        val wait = countdown.look(25_000L, null, playing = false) as Step.Wait
        assertEquals(Step.Pause, countdown.look(25_000L + wait.ms, null, playing = false))
    }

    @Test
    fun `a song on repeat counts each time around, and not when it's sent back`() {
        val countdown = after(3)
        countdown.look(0L, song("a", 100_000L), playing = true)
        countdown.look(30_000L, song("a", 20_000L), playing = true)
        assertEquals("sent back", 3, countdown.timer.songs)
        countdown.look(180_000L, song("a", 170_000L), playing = true)
        countdown.look(210_000L, song("a", 20_000L), playing = true)
        assertEquals("came around", 2, countdown.timer.songs)
    }

    @Test
    fun `the song playing when the time is up may end, and only then fades`() {
        val countdown = at(10, finishSong = true)
        assertEquals(Step.Wait(3_000L), countdown.look(10 * minute - 3_000L, song("d", 17_000L), playing = true))
        assertEquals(Step.Wait(180_000L - 20_000L - 1_200L - 15_000L), countdown.look(10 * minute, song("d", 20_000L), playing = true))
        assertEquals(1, countdown.timer.songs)
        assertEquals(Step.Pause, countdown.look(12 * minute, song("e", 0L), playing = true))
    }

    @Test
    fun `with nothing to finish, a set time pauses as it always does`() {
        assertEquals(Step.Pause, at(10, finishSong = true).look(10 * minute, song("d", 20_000L), playing = false))
        assertEquals(Step.Pause, at(10, finishSong = true).look(10 * minute, song("d", 20_000L, lengthMs = 0L), playing = true))
        assertEquals(Step.Pause, at(10, finishSong = true).look(10 * minute, null, playing = true))
    }

    @Test
    fun `more time puts the pause off, also once the music fades`() {
        val countdown = at(10)
        assertTrue(countdown.look(10 * minute - 1_000L, song("d", 0L), playing = true) is Step.Fade)
        countdown.extend(5)
        assertEquals(Step.Wait(5 * minute + 1_000L - 15_000L), countdown.look(10 * minute - 1_000L, song("d", 0L), playing = true))
    }

    @Test
    fun `more of a timer that counts songs is one more song`() {
        val countdown = after(1)
        countdown.look(0L, song("a", 100_000L), playing = true)
        countdown.extend(5)
        assertEquals(2, countdown.timer.songs)
        assertTrue(countdown.look(80_000L, song("b", 0L), playing = true) is Step.Wait)
        assertEquals(1, countdown.timer.songs)
    }
}
