package com.tx24.spicyplayer.network.data

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/**
 * Runs a [search] across the sources and hands the best it has so far to [show] while it goes on:
 * a source that is slow, or doesn't answer at all, doesn't keep another's lyrics from showing. A
 * pick is shown once nothing better has come for [restMs], so answers coming in a burst aren't laid
 * out one after another. None is shown after the search is over: its own answer comes then, and is
 * often the pick shown last.
 */
suspend fun <T> showingBestSoFar(
    show: suspend (RemoteLyricsSelection) -> Unit,
    restMs: (RemoteLyricsSelection) -> Long = ::restBeforeShowingMs,
    search: suspend (onUpdate: suspend (RemoteLyricsResolution) -> Unit) -> T,
): T = coroutineScope {
    val best = MutableStateFlow<RemoteLyricsSelection?>(null)
    val showing = launch {
        best.filterNotNull().collectLatest { pick ->
            delay(restMs(pick))
            show(pick)
        }
    }
    search { best.value = (it as? RemoteLyricsResolution.Found)?.selection }.also { showing.cancel() }
}

/** Words without times rest longer: something timed usually comes and takes their place. */
internal fun restBeforeShowingMs(pick: RemoteLyricsSelection): Long =
    if (pick.quality == RemoteLyricsQuality.PLAIN) 3_000L else 700L
