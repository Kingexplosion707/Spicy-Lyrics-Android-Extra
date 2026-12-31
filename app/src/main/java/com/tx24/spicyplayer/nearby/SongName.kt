package com.tx24.spicyplayer.nearby

/** A song as whatever recognized it calls it. */
internal data class SongName(val title: String, val artist: String) {
    /** The same song under slightly different spellings of the same names. */
    val key: String get() = "${plain(title)}\u001f${plain(artist)}"

    private fun plain(text: String) = text.lowercase().replace(BETWEEN_WORDS, " ").trim()

    private companion object {
        val BETWEEN_WORDS = Regex("[^\\p{L}\\p{N}]+")
    }
}

/**
 * Reads the notification the Pixel's Now Playing posts when it has recognized the music around
 * the phone. It names the song and nothing more: not where in the song the music is.
 *
 * It has been posted by three apps over the years, always with the song and the artist in the
 * title ("Song by Artist") and a hint under it; should the artist move to the second line, that
 * is read too.
 */
internal object NowPlayingNote {
    /** Now Playing's own app since March 2026. */
    const val APP = "com.google.android.apps.pixel.nowplaying"
    /** Where Now Playing lived before, and which may still post for it; it posts about other things too. */
    private const val SYSTEM_INTELLIGENCE = "com.google.android.as"
    private const val OLD_APP = "com.google.intelligence.sense"

    /** Whether a notification from [packageName] on [channel] can be Now Playing's. */
    fun isFrom(packageName: String?, channel: String?): Boolean = when (packageName) {
        APP, OLD_APP -> true
        SYSTEM_INTELLIGENCE -> channel != null && MUSIC_CHANNEL.containsMatchIn(channel)
        else -> false
    }

    /** The song in a notification saying [title] over [text], or null when it names none. */
    fun read(title: String?, text: String?): SongName? {
        val first = title?.trim().orEmpty()
        val second = text?.trim().orEmpty()
        bySplit(first)?.let { return it }
        // "Now Playing" over "Song by Artist".
        if (first.isEmpty() || APP_NAME.matches(first)) return bySplit(second)
        // The song over its artist, unless the second line is a hint ("Tap to see your song history").
        if (second.isEmpty() || HINT.containsMatchIn(second)) return null
        val artist = second.removePrefix("by ").substringBefore(" • ").substringBefore(" · ").trim()
        return if (artist.isEmpty()) null else SongName(first, artist)
    }

    /** "Song by Artist": at the last " by ", since songs have it in their names more than artists do. */
    private fun bySplit(line: String): SongName? {
        val at = line.lastIndexOf(" by ")
        if (at <= 0) return null
        val song = line.substring(0, at).trim().trim('"', '“', '”')
        val artist = line.substring(at + 4).trim()
        return if (song.isEmpty() || artist.isEmpty()) null else SongName(song, artist)
    }

    private val MUSIC_CHANNEL = Regex("music|ambient|now.?playing", RegexOption.IGNORE_CASE)
    private val APP_NAME = Regex("now playing", RegexOption.IGNORE_CASE)
    private val HINT = Regex("\\b(tap|history|settings|turn on|identif\\w+|search\\w*)\\b", RegexOption.IGNORE_CASE)
}
