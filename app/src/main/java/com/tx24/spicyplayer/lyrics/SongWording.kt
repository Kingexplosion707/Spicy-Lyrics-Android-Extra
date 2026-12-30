package com.tx24.spicyplayer.lyrics

import android.content.SharedPreferences
import com.tx24.spicyplayer.translation.TranslationResult

internal const val PREF_LETTER_CASE = "letterCase"
internal const val PREF_STRONG_WORDS = "strongWords"
internal const val PREF_HIDDEN_WORDS = "hiddenWords"
internal const val PREF_TIDY_ENDS = "tidyLineEnds"
private val WORDING_PREFS = setOf(PREF_LETTER_CASE, PREF_STRONG_WORDS, PREF_HIDDEN_WORDS, PREF_TIDY_ENDS)

/** How the words are written (Settings → Lyrics → Words), read straight from the "ui" settings. */
internal fun SharedPreferences.lyricsWording() = LyricsWording(
    case = runCatching { LetterCase.valueOf(getString(PREF_LETTER_CASE, null)!!) }.getOrDefault(LetterCase.AsWritten),
    strong = runCatching { StrongWords.valueOf(getString(PREF_STRONG_WORDS, null)!!) }.getOrDefault(StrongWords.Shown),
    ownWords = runCatching { getString(PREF_HIDDEN_WORDS, null) }.getOrNull().orEmpty(),
    tidyEnds = runCatching { getBoolean(PREF_TIDY_ENDS, false) }.getOrDefault(false),
)

/**
 * The playing song's lyrics and translation as the settings write them, for what shows lyrics outside the
 * lyrics screen. They're kept as they came too, so a setting changed while the song plays shows at once:
 * [rewritten] runs once they've been written again. Main thread only; [start] and [stop] bracket its life.
 */
internal class SongWording(private val prefs: SharedPreferences, private val rewritten: () -> Unit) {
    private var found: LyricsState.Ready? = null
    private var foundTranslation: TranslationResult? = null

    var lyrics: LyricsState.Ready? = null
        private set
    var translation: TranslationResult? = null
        private set

    private val settings = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == null || key in WORDING_PREFS) {
            val wording = prefs.lyricsWording()
            lyrics = found?.let(wording::write)
            translation = foundTranslation?.let(wording::write)
            rewritten()
        }
    }

    fun start() = prefs.registerOnSharedPreferenceChangeListener(settings)
    fun stop() = prefs.unregisterOnSharedPreferenceChangeListener(settings)

    /**
     * Takes a song's lyrics as they came, null for none; the last song's translation goes. False for
     * the ones it has already (the best so far, which turned out to be the answer): they stay as they are.
     */
    fun take(lyrics: LyricsState.Ready?): Boolean {
        if (lyrics != null && lyrics === found) return false
        found = lyrics
        foundTranslation = null
        this.lyrics = lyrics?.let(prefs.lyricsWording()::write)
        translation = null
        return true
    }

    /** Takes the translation of [of], unless other lyrics have been taken since. */
    fun take(translation: TranslationResult?, of: LyricsState.Ready) {
        if (found !== of) return
        foundTranslation = translation
        this.translation = translation?.let(prefs.lyricsWording()::write)
    }
}
