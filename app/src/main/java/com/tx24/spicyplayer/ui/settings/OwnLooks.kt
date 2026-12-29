package com.tx24.spicyplayer.ui.settings

import com.tx24.spicyplayer.backup.SettingsLine
import com.tx24.spicyplayer.overlay.OverlayColor

/** A look the user keeps: what it changes from how the lyrics screen comes, by setting key. */
internal data class OwnLook(val name: String, val choices: Map<String, Any>)

/**
 * The user's own looks for the lyrics screen: its lyrics, background, cover and layout together,
 * each kept as one line of text. What the words are, where they show and how the screen behaves
 * isn't part of one.
 */
internal object OwnLooks {
    const val MAX = 40
    private const val MAX_NAME = 40

    val KEYS: Set<String> = setOf(
        // The lyrics
        "rendererStyle", "minimalLyricsMode", "wordByWord", "originalWordMotion", "animatedUnderRows", "romanizationHighlight", "backgroundPop",
        "keepOverlappingLines", "syllableMerge", "syllablePace", "lyricsSizePortrait", "lyricsSizeLandscape", "lyricsFont", "customFontFile", "customFontName",
        "galleryFont", "lyricsWeight", "lineSpacing", "lyricsCentered", "letterCase", "tidyLineEnds", "breakCountdown", "lyricsColor", "customLyricsColor",
        "otherLinesBrightness", "glow", "glowStrength", "distanceBlur", "duetLinePadding", "refinedCredits", "pinnedFooter", "creditsFollowLastLine",
        "motionLyrics", "motionTheme", "motionMerge", "motionShade",
        // What's behind them
        "backgroundType", "backgroundColor", "backgroundPhoto", "backgroundDim", "backgroundBlur", "dynamicBackgroundBlur", "legacyBackgroundBlur",
        "backgroundSpeed", "backgroundColours", "backgroundSwirl", "beatReactiveBackground", "staticBackground", "animatedBackground", "refinedBackground",
        "backgroundFollowsMotion", "canvasBackground", "canvasBlur", "canvasBackdrop", "musicVideoBackground",
        // The song around them
        "headerSize", "hideHeader", "panelSide", "animatedCover", "stageArts", "bigCoverArts", "bigCoverAnimatedFirst", "vinylMode", "timelineOutsideCover",
        "releaseYearPosition", "timeLeft", "groupedControls",
    )

    private const val PHOTO = "backgroundPhoto"
    private const val FONT_FILE = "customFontFile"
    /** Files picked on this phone. A look that names none leaves the ones picked where they are. */
    private val FILES = setOf(PHOTO, FONT_FILE, "customFontName")
    /** What fetches a video for the song, which everyone agrees to for themselves first. */
    private val VIDEOS = setOf("canvasBackground", "musicVideoBackground", "stageArts", "bigCoverArts")

    private const val NAME = "lookName"
    private val line = SettingsLine("SpicyLyricsLook1") { it == NAME || it in KEYS }

    fun read(stored: String): List<OwnLook> = stored.lineSequence().mapNotNull(::fromLine).take(MAX).toList()

    fun write(looks: List<OwnLook>): String = looks.joinToString("\n") { line.encode(it.choices + (NAME to it.name)) }

    private fun fromLine(text: String): OwnLook? {
        val said = line.decode(text) ?: return null
        val name = tidyName(said[NAME] as? String ?: return null)
        return if (name.isEmpty()) null else OwnLook(name, said - NAME)
    }

    /** [look] for someone else: without the files on this phone, and without the videos. */
    fun toText(look: OwnLook): String = write(listOf(look.copy(choices = travelling(look.choices))))

    /** The look someone sent, or null when [text] isn't one. */
    fun fromText(text: String): OwnLook? = fromLine(text.trim())?.let { it.copy(choices = travelling(it.choices)) }

    private fun travelling(choices: Map<String, Any>): Map<String, Any> = withoutFont(withoutPhoto(choices)) - VIDEOS

    private fun withoutPhoto(choices: Map<String, Any>) =
        choices.filterNot { (key, value) -> key == PHOTO || key == "backgroundType" && value == BackgroundType.Photo.name }

    private fun withoutFont(choices: Map<String, Any>) =
        choices.filterNot { (key, value) -> key == FONT_FILE || key == "customFontName" || key == "lyricsFont" && value == LyricsFont.Custom.name }

    /** [stored] from a backup: a look loses a photo or a font whose file isn't on this phone. */
    fun restored(stored: String, hasPhoto: (String) -> Boolean, hasFont: (String) -> Boolean): String = write(read(stored).map { look ->
        var choices = look.choices
        if ((choices[PHOTO] as? String)?.let(hasPhoto) != true) choices = withoutPhoto(choices)
        if ((choices[FONT_FILE] as? String)?.let(hasFont) != true) choices = withoutFont(choices)
        look.copy(choices = choices)
    })

    fun tidyName(name: String): String = name.replace(Regex("\\s+"), " ").trim().take(MAX_NAME).trim()

    private fun List<OwnLook>.at(name: String): Int = indexOfFirst { it.name.equals(name, ignoreCase = true) }

    /** Whether a look can be kept as [name]: there's room for one more, or it takes another's place. */
    fun fits(looks: List<OwnLook>, name: String): Boolean = looks.size < MAX || looks.at(name) >= 0

    /** [looks] with [look] in the place of the one with its name, or at the end if it [fits]. */
    fun keep(looks: List<OwnLook>, look: OwnLook): List<OwnLook> {
        val at = looks.at(look.name)
        return if (at < 0) (looks + look).take(MAX) else looks.toMutableList().apply { this[at] = look }
    }

    /** [wanted] if no look has that name, else with the first number that makes it one of its own. */
    fun freeName(looks: List<OwnLook>, wanted: String): String =
        (sequenceOf(wanted) + generateSequence(2) { it + 1 }.map { "$wanted $it" }).first { looks.at(it) < 0 }

    /** Whether [now], what the screen's look changes at the moment, is this one. */
    fun OwnLook.isOn(now: Map<String, Any>): Boolean = choices == now.filterKeys { it !in FILES || it in choices }

    /** The look after the one that's on, round and round; the first when none of them is. */
    fun next(looks: List<OwnLook>, now: Map<String, Any>): OwnLook? =
        if (looks.isEmpty()) null else looks[(looks.indexOfFirst { it.isOn(now) } + 1) % looks.size]

    /** The settings putting a look on sets anew, whether the look mentions them or not. */
    fun replaces(key: String): Boolean = key in KEYS && key !in FILES

    /** The picked files the kept looks still use, so picking another doesn't throw them away. */
    fun files(stored: String): Set<String> =
        read(stored).flatMap { look -> FILES.mapNotNull { look.choices[it] as? String } }.toSet()

    /** A look in a few words: what's most seen of it. */
    fun summary(choices: Map<String, Any>): String {
        fun said(key: String) = choices[key] as? String
        val font = when (said("lyricsFont")) {
            LyricsFont.Gallery.name -> said("galleryFont")?.let(FontGallery::entry)?.name
            LyricsFont.Custom.name -> said("customFontName")
            LyricsFont.System.name -> "system font"
            else -> null
        }
        return listOfNotNull(
            said("rendererStyle") ?: RendererStyle.Spring.name,
            font,
            OverlayColor.entries.firstOrNull { it.name == said("lyricsColor") && it != OverlayColor.White }?.let { "${it.label.lowercase()} lyrics" },
            "motion lyrics".takeIf { choices["motionLyrics"] == true },
            "vinyl".takeIf { choices["vinylMode"] == true },
            "${(BackgroundType.entries.firstOrNull { it.name == said("backgroundType") } ?: BackgroundType.Default).label} background",
        ).joinToString(" · ")
    }
}
