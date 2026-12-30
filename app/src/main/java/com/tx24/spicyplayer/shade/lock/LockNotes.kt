package com.tx24.spicyplayer.shade.lock

import com.tx24.spicyplayer.shade.notes.ShadeNote

/** How much of itself a notification allows on a locked screen (`Notification.visibility`, or what's set for its channel). */
enum class OnLock { All, Private, Secret }

/** What the phone's own settings let a lock screen show. */
data class LockPrivacy(
    /** Settings → Notifications → on the lock screen: any at all. */
    val shows: Boolean = true,
    /** And what the private ones say. */
    val says: Boolean = false,
    /** And the silent ones. */
    val silent: Boolean = true,
    /** Unlocked already, by a face or a trusted place, though the lock screen is still up. */
    val open: Boolean = false,
) {
    /** Whether something read under this could be there that [now] keeps back. */
    fun saysMoreThan(now: LockPrivacy): Boolean =
        open && !now.open || shows && !now.shows || says && !now.says || silent && !now.silent
}

/** The notifications as Android's own lock screen would show them, no more. */
object LockNotes {
    fun of(notes: List<ShadeNote>, privacy: LockPrivacy, hiddenText: String): List<ShadeNote> {
        if (!privacy.shows) return emptyList()
        return notes.mapNotNull { one(it, privacy, hiddenText) }
    }

    private fun one(note: ShadeNote, privacy: LockPrivacy, hiddenText: String): ShadeNote? {
        if (note.silent && !note.ongoing && !privacy.silent) return null
        // Nothing is typed or pressed from here without unlocking, so nothing is offered.
        if (privacy.open) return note.copy(actions = note.actions.filter { !it.reply })
        if (note.onLock == OnLock.Secret) return null
        val plain = note.copy(actions = emptyList(), code = null)
        if (note.onLock == OnLock.All || privacy.says) return plain
        // Its public version where its app gave one, else only whose it is.
        return plain.copy(
            title = note.lockTitle?.takeIf { it.isNotBlank() } ?: note.app,
            text = note.lockText?.takeIf { it.isNotBlank() } ?: hiddenText,
            longText = "", messages = emptyList(), picture = false, hidden = false, faceless = true,
        )
    }
}
