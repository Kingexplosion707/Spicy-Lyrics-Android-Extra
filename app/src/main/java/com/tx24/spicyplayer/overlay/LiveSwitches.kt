package com.tx24.spicyplayer.overlay

/**
 * An app whose live updates were switched off here, and [how]: that decides how it goes back.
 */
internal data class Muted(val pkg: String, val uid: Int, val how: How) {
    enum class How {
        /** Quietly: Android doesn't take it for the user's own word. */
        Quiet,
        /** Android takes no other than the user's own word for it, and had that before. */
        AsUser,
        /** As the user, who had never touched the switch: afterwards Android has to forget that, too. */
        AsUserFirst,
    }

    val asUser: Boolean get() = how != How.Quiet

    /** A line of three words: how it's kept, and how the one left on watch in Android's shell reads it. */
    fun line() = "$pkg $uid ${how.ordinal}"

    companion object {
        fun of(line: String): Muted? {
            val words = line.split(' ')
            if (words.size != 3 || !isName(words[0])) return null
            return Muted(words[0], words[1].toIntOrNull() ?: return null, How.entries.getOrNull(words[2].toIntOrNull() ?: return null) ?: return null)
        }

        /** An app's own name and nothing else: it goes into the shell's hands. */
        fun isName(pkg: String) = pkg.isNotEmpty() && pkg.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '.' || it == '_' }
    }
}

/**
 * Which apps may show live updates: switched off for a while, then back exactly as they were. An
 * app that had them off already is left alone, and never switched on. [keep] is told of every one
 * before Android is, so whatever happens in between is put back, and of nothing left once they're back.
 */
internal class LiveSwitches(kept: Collection<Muted>, private val phone: Phone, private val keep: (all: Collection<Muted>, new: List<Muted>) -> Unit) {
    /** Android's own switches. All throw where it can't be asked. */
    interface Phone {
        fun may(pkg: String, uid: Int): Boolean
        fun set(pkg: String, uid: Int, on: Boolean, asUser: Boolean)
        /** Those of [apps] whose switch the user has never touched. */
        fun untouched(apps: List<Pair<String, Int>>): Set<Pair<String, Int>>
        /** Has Android take [apps]' switches for untouched again. */
        fun forget(apps: List<Pair<String, Int>>)
    }

    private val off = LinkedHashMap<Pair<String, Int>, Muted>().apply { kept.forEach { put(it.pkg to it.uid, it) } }
    val muted: Collection<Muted> get() = off.values

    fun mute(apps: List<Pair<String, Int>>) {
        val on = apps.filter { (pkg, uid) -> Muted.isName(pkg) && phone.may(pkg, uid) }
        if (on.isEmpty()) return
        note(on.map { (pkg, uid) -> Muted(pkg, uid, Muted.How.Quiet) })
        // Android 16 leaves a switch the user has set to the user; later ones take only the user's word for any.
        for ((pkg, uid) in on) phone.set(pkg, uid, on = false, asUser = false)
        val firm = on.filter { (pkg, uid) -> phone.may(pkg, uid) }
        if (firm.isEmpty()) return
        val untouched = phone.untouched(firm)
        note(firm.map { Muted(it.first, it.second, if (it in untouched) Muted.How.AsUserFirst else Muted.How.AsUser) })
        for ((pkg, uid) in firm) phone.set(pkg, uid, on = false, asUser = true)
    }

    fun back() {
        if (off.isEmpty()) return
        for (one in off.values) phone.set(one.pkg, one.uid, on = true, asUser = one.asUser)
        off.values.filter { it.how == Muted.How.AsUserFirst }.map { it.pkg to it.uid }.takeIf { it.isNotEmpty() }?.let(phone::forget)
        // Only now: cut short anywhere above, all of it is done again.
        off.clear()
        keep(muted, emptyList())
    }

    private fun note(new: List<Muted>) {
        new.forEach { off[it.pkg to it.uid] = it }
        keep(muted, new)
    }
}
