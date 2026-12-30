package com.tx24.spicyplayer.overlay

/** An app whose live updates were switched off here. [firm]: Android took it only as the user's own word, so it goes back the same way. */
internal data class Muted(val pkg: String, val uid: Int, val firm: Boolean) {
    /** A line of three words: how it's kept, and how the one left on watch in Android's shell reads it. */
    fun line() = "$pkg $uid ${if (firm) 1 else 0}"

    companion object {
        fun of(line: String): Muted? {
            val words = line.split(' ')
            return Muted(words.getOrNull(0)?.takeIf(::isName) ?: return null, words.getOrNull(1)?.toIntOrNull() ?: return null, words.getOrNull(2) == "1")
        }

        /** An app's own name and nothing else: it goes into the shell's hands. */
        fun isName(pkg: String) = pkg.isNotEmpty() && pkg.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' }
    }
}

/**
 * Which apps may show live updates: switched off for a while, then back exactly as they were. An
 * app that had them off already is left alone, and never switched on. [keep] is told of every
 * one before Android is, so whatever happens in between is put back; and of each that's back.
 */
internal class LiveSwitches(kept: Collection<Muted>, private val phone: Phone, private val keep: (all: Collection<Muted>, new: Muted?) -> Unit) {
    /** Android's own switches. Both throw where it can't be asked. */
    interface Phone {
        fun may(pkg: String, uid: Int): Boolean
        fun set(pkg: String, uid: Int, on: Boolean, firm: Boolean)
    }

    private val off = LinkedHashMap<Pair<String, Int>, Muted>().apply { kept.forEach { put(it.pkg to it.uid, it) } }
    val muted: Collection<Muted> get() = off.values

    fun mute(pkg: String, uid: Int) {
        if (!Muted.isName(pkg) || !phone.may(pkg, uid)) return
        // Not as the user's own word first: Android remembers that it was, and it wasn't.
        for (firm in listOf(false, true)) {
            note(Muted(pkg, uid, firm))
            phone.set(pkg, uid, on = false, firm = firm)
            if (!phone.may(pkg, uid)) return
        }
    }

    fun back() {
        for (one in off.values.toList()) {
            phone.set(one.pkg, one.uid, on = true, firm = one.firm)
            off.remove(one.pkg to one.uid)
            keep(muted, null)
        }
    }

    private fun note(one: Muted) {
        off[one.pkg to one.uid] = one
        keep(muted, one)
    }
}
