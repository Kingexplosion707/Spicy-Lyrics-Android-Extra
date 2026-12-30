package com.tx24.spicyplayer.shade.system

import android.content.Context
import com.tx24.spicyplayer.shade.notes.NoteSorter
import com.tx24.spicyplayer.ui.settings.AppSettings

/** The apps kept on top and made quiet in the panels' lists of notifications, for the control centre and the lock screen alike. */
internal class NoteApps(private val context: Context, private val settings: AppSettings) {
    val rules: NoteSorter.Rules get() = NoteSorter.Rules(names(settings.shadePinned), names(settings.shadeQuiet))

    /** Keeps [pkg]'s on top, or no longer; says which. */
    fun pin(pkg: String): String {
        val (stored, on) = turned(settings.shadePinned, pkg)
        settings.shadePinned = stored
        return "${ShadeNoteFeed.appName(context, pkg)} ${if (on) "stays on top" else "is back in its place"}"
    }

    /** Puts [pkg]'s with the quiet ones, or back; says which. */
    fun quiet(pkg: String): String {
        val (stored, on) = turned(settings.shadeQuiet, pkg)
        settings.shadeQuiet = stored
        return "${ShadeNoteFeed.appName(context, pkg)} ${if (on) "goes with the quiet ones here" else "is back with the rest"}"
    }

    private fun turned(stored: String, pkg: String): Pair<String, Boolean> {
        val now = names(stored)
        val on = pkg !in now
        return (if (on) now + pkg else now - pkg).joinToString(",") to on
    }

    private fun names(stored: String) = stored.split(',').filter { it.isNotBlank() }.toSet()
}
