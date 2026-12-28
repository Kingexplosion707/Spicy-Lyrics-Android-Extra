package com.tx24.spicyplayer.aod

import com.tx24.spicyplayer.edge.EdgeRect

/**
 * Which notifications count as just come in, as Android itself would announce them: one that's
 * new, or that says something new, unless it's silent or asked to alert only once. One posted
 * again with the same words (a download, a system notice) doesn't.
 */
internal class AodArrivals {
    class Note(val key: String, val postTime: Long, val says: String, val silent: Boolean, val alertsOnce: Boolean)

    private var known = HashMap<String, Note>()
    private var primed = false

    /** The newest of [notes] that just came in, by its place in the list. The first look only learns what's there. */
    fun newest(notes: List<Note>): Int? {
        var newest: Int? = null
        if (primed) notes.forEachIndexed { i, note ->
            val before = known[note.key]
            val came = !note.silent && (before == null || note.postTime > before.postTime && note.says != before.says && !note.alertsOnce)
            if (came && (newest == null || note.postTime > notes[newest!!].postTime)) newest = i
        }
        known = HashMap<String, Note>().apply { notes.forEach { put(it.key, it) } }
        primed = true
        return newest
    }
}

/**
 * How far down the pill of a notification coming in goes, in pixels: [usual], or [clear] under a
 * [camera] in the top of the screen, whose hole, light ring and whatever apps draw round it
 * would cover it.
 */
internal fun arrivalTop(camera: EdgeRect?, screenHeight: Float, usual: Float, clear: Float): Float =
    if (camera == null || camera.bottom > screenHeight / 4f) usual else maxOf(usual, camera.bottom + clear)
