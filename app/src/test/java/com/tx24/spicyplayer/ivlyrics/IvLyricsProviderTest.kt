package com.tx24.spicyplayer.ivlyrics

import com.tx24.spicyplayer.network.data.LyricsCapability
import com.tx24.spicyplayer.network.data.LyricsLookupRequest
import com.tx24.spicyplayer.network.data.LyricsSourceDescriptor
import com.tx24.spicyplayer.network.data.ProviderCooldownTracker
import com.tx24.spicyplayer.network.data.ProviderResult
import com.tx24.spicyplayer.network.data.RemoteLyricsPayload
import com.tx24.spicyplayer.network.data.RemoteLyricsProvider
import com.tx24.spicyplayer.network.data.RemoteLyricsResolution
import com.tx24.spicyplayer.network.data.RemoteLyricsSource
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class IvLyricsProviderTest {
    private val request = LyricsLookupRequest("Artist", "Title", "Album", 180)

    /** ivLyrics' lookup while its sources don't answer. [setUp]: what setting it up waits for. */
    private class Unanswered(setUp: CountDownLatch = CountDownLatch(0)) {
        val asked = CountDownLatch(1)
        val givenUp = CountDownLatch(1)
        val provider = IvLyricsProvider(supported = true) { _, _ ->
            asked.countDown()
            setUp.await(LONG_MS, TimeUnit.MILLISECONDS)
            Runnable { givenUp.countDown() }
        }
    }

    @Test
    fun `a search that is settled doesn't wait for ivLyrics`() = runBlocking(Dispatchers.IO) {
        val ivLyrics = Unanswered()
        val better = object : RemoteLyricsProvider {
            override val descriptor = LyricsSourceDescriptor("better", "Better", 1, setOf(LyricsCapability.WORD_SYNC))
            override suspend fun fetch(request: LyricsLookupRequest): ProviderResult {
                while (ivLyrics.asked.count > 0) delay(5)
                return ProviderResult.Hit(RemoteLyricsPayload(ttmlLyrics = WORDS))
            }
        }
        val search = RemoteLyricsSource(setOf(better, ivLyrics.provider), ProviderCooldownTracker())
        val found = withTimeoutOrNull(LONG_MS) { search.resolveLyrics(request) }
        assertEquals("better", (found as RemoteLyricsResolution.Found).selection.source.id)
        assertEquals("ivLyrics' lookup goes on", 0, ivLyrics.givenUp.count)
    }

    @Test
    fun `cancelled while it's being set up, it ends with that`() = runBlocking(Dispatchers.IO) {
        val setUp = CountDownLatch(1)
        val ivLyrics = Unanswered(setUp)
        val lookup = async { ivLyrics.provider.fetch(request) }
        while (ivLyrics.asked.count > 0) delay(5)
        lookup.cancel()
        setUp.countDown()
        assertNotNull("the lookup goes on", withTimeoutOrNull(LONG_MS) { lookup.cancelAndJoin() })
        assertEquals("its requests go on", 0, ivLyrics.givenUp.count)
    }

    @Test
    fun `nothing found is a miss`() = runBlocking {
        val nothing = IvLyricsProvider(supported = true) { _, answer -> answer.found(null); Runnable {} }
        assertEquals(ProviderResult.Miss, nothing.fetch(request))
        val broken = IvLyricsProvider(supported = true) { _, _ -> throw IllegalStateException("no") }
        assertEquals(ProviderResult.Miss, broken.fetch(request))
    }

    private companion object {
        /** Longer than anything here takes, and short enough for a test that fails. */
        const val LONG_MS = 10_000L
        const val WORDS = """<tt xmlns="http://www.w3.org/ns/ttml"><body><div><p begin="00:01.000" end="00:02.000">""" +
            """<span begin="00:01.000" end="00:01.500">One </span><span begin="00:01.500" end="00:02.000">two</span></p></div></body></tt>"""
    }
}
