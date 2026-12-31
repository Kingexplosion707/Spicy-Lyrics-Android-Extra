package com.tx24.spicyplayer.network.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BestSoFarTest {
    private val request = LyricsLookupRequest("Artist", "Title", "", 180)
    private val shown = mutableListOf<String>()

    private fun source(id: String, priority: Int, answer: suspend () -> ProviderResult) = object : RemoteLyricsProvider {
        override val descriptor = LyricsSourceDescriptor(id, id, priority, setOf(LyricsCapability.LINE_SYNC))
        override suspend fun fetch(request: LyricsLookupRequest) = answer()
    }

    private fun search(vararg sources: RemoteLyricsProvider) = RemoteLyricsSource(sources.toSet(), ProviderCooldownTracker())

    private fun pick(id: String, quality: RemoteLyricsQuality = RemoteLyricsQuality.LINE_SYNCED) = RemoteLyricsResolution.Found(
        RemoteLyricsSelection(LyricsSourceDescriptor(id, id, 1, emptySet()), RemoteLyricsPayload(plainLyrics = id), quality), emptyList(),
    )

    @Test
    fun `what one source has shows while another still doesn't answer`() = runBlocking(Dispatchers.Default) {
        val showing = CompletableDeferred<String>()
        val answers = CompletableDeferred<ProviderResult>()
        val search = search(source("slow", 1) { answers.await() }, source("quick", 2) { ProviderResult.Hit(RemoteLyricsPayload(syncedLyrics = LINES)) })
        val found = withTimeout(20_000) {
            showingBestSoFar(
                show = { showing.complete(it.source.id); answers.complete(ProviderResult.Miss) },
                restMs = { 1 },
            ) { search.resolveLyrics(request, onUpdate = it) }
        }
        assertEquals("quick", showing.await())
        assertEquals("quick", (found as RemoteLyricsResolution.Found).selection.source.id)
    }

    @Test
    fun `answers that come in a burst show once, as the best of them`() = runBlocking(Dispatchers.Default) {
        val showing = CompletableDeferred<Unit>()
        withTimeout(20_000) {
            showingBestSoFar(
                show = { shown += it.source.id; showing.complete(Unit) },
                restMs = { if (it.source.id == "best") 0 else NEVER },
            ) { update ->
                update(RemoteLyricsResolution.Unavailable(emptyList()))
                listOf("first", "better", "best", "best").forEach { update(pick(it)) }
                showing.await()
            }
        }
        assertEquals(listOf("best"), shown)
    }

    @Test
    fun `nothing shows once the search is over`() = runBlocking(Dispatchers.Default) {
        val found = withTimeout(20_000) {
            showingBestSoFar(show = { shown += it.source.id }, restMs = { NEVER }) { update -> update(pick("found")); "the answer" }
        }
        assertEquals("the answer", found)
        assertTrue("shown $shown", shown.isEmpty())
    }

    @Test
    fun `what's being shown is through before the answer comes`() = runBlocking(Dispatchers.Default) {
        val showing = CompletableDeferred<Unit>()
        withTimeout(20_000) {
            showingBestSoFar(show = { showing.complete(Unit); Thread.sleep(100); shown += it.source.id }, restMs = { 0 }) { update ->
                update(pick("found"))
                showing.await()
            }
        }
        shown += "the answer"
        assertEquals(listOf("found", "the answer"), shown)
    }

    @Test
    fun `words without times rest longer than timed ones`() {
        fun rest(quality: RemoteLyricsQuality) = restBeforeShowingMs(pick("found", quality).selection)
        assertTrue(rest(RemoteLyricsQuality.PLAIN) > rest(RemoteLyricsQuality.LINE_SYNCED))
        assertEquals(rest(RemoteLyricsQuality.LINE_SYNCED), rest(RemoteLyricsQuality.WORD_SYNCED))
    }

    @Test
    fun `a search that's cancelled takes what it was going to show with it`() = runBlocking(Dispatchers.Default) {
        val resting = CompletableDeferred<Unit>()
        val search = launch {
            showingBestSoFar<Unit>(show = { shown += it.source.id }, restMs = { resting.complete(Unit); NEVER }) { update ->
                update(pick("found"))
                awaitCancellation()
            }
        }
        withTimeout(20_000) { resting.await(); search.cancelAndJoin() }
        assertTrue("shown $shown", shown.isEmpty())
    }

    private companion object {
        /** A rest no test here lasts. */
        const val NEVER = 600_000L
        const val LINES = "[00:01.00]One two\n[00:03.00]Three four\n[00:05.00]Five six"
    }
}
