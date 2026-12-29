package com.tx24.spicyplayer.shade

import com.tx24.spicyplayer.backup.SettingsLine

/** A look that comes with the app: what it changes from the way the control centre is designed. */
class ReadyLook(val label: String, val description: String, val choices: Map<String, Any>)

/** Whole looks for the control centre: the ones that come with it, and the user's own as a line of text. */
object ShadeLooks {
    /** On or off, the apps chosen and the looks saved aren't part of a look. */
    private val APART = setOf("shadeOn", "shadeCrashes", "shadePinned", "shadeQuiet", "shadeSaved1", "shadeSaved2", "shadeSaved3")

    fun belongs(key: String): Boolean = key.startsWith("shade") && key !in APART

    /** What a ready-made look sets anew. The tiles, parts, gestures and what's shown stay as the user has them. */
    private val LOOKS = setOf(
        "shadeStyle", "shadeTheme", "shadeAccent", "shadeAccentColor", "shadeBackdrop", "shadeRound", "shadeClear", "shadeBlur", "shadeDim", "shadeTint",
        "shadeEdge", "shadeBend", "shadeGlow", "shadeGap", "shadeFont", "shadeText", "shadeWeight", "shadeClockSize", "shadeClockWeight", "shadeClockCentre",
        "shadeTileHeight", "shadeTileIcon", "shadeTileShape", "shadeTileColour", "shadeTileLabels", "shadeColumns", "shadeSliderHeight", "shadeSide", "shadeMotion",
        "shadeSpeed", "shadeBounce", "shadeCover", "shadeCoverSize", "shadeSeek", "shadePlayerBack", "shadeNoteDensity", "shadeNoteTint", "shadeNoteIcon", "shadeBigClock", "shadeDuo",
    )

    fun isLook(key: String): Boolean = key in LOOKS

    val Ready = listOf(
        ReadyLook("As designed", "Liquid glass, the way it came.", emptyMap()),
        ReadyLook("Two panels", "Like an iPhone: controls from the right, notifications from the left.", mapOf("shadeDuo" to true)),
        ReadyLook(
            "Clear water", "Very clear glass with strong edges and more air.",
            mapOf("shadeClear" to 95, "shadeBlur" to 45, "shadeDim" to 80, "shadeEdge" to 150, "shadeBend" to 160, "shadeRound" to 120, "shadeGap" to 120, "shadeMotion" to "Bloom"),
        ),
        ReadyLook(
            "Colour pop", "A colour for each kind of tile, round shapes and a bold clock.",
            mapOf("shadeStyle" to "Frost", "shadeTileColour" to "Kinds", "shadeTileShape" to "Round", "shadeClockWeight" to "Bold", "shadeWeight" to "Bold", "shadeNoteTint" to true, "shadePlayerBack" to "Song", "shadeBounce" to 160),
        ),
        ReadyLook(
            "Concert", "Lit by the song, with a turning record and a strong glow.",
            mapOf("shadeStyle" to "Spicy", "shadeGlow" to "Strong", "shadeCover" to "Record", "shadeCoverSize" to 115, "shadePlayerBack" to "Song", "shadeBackdrop" to "Song", "shadeMotion" to "Zoom"),
        ),
        ReadyLook(
            "Small and neat", "Five tiles across, thin sliders and tight rows: more on one screen.",
            mapOf("shadeStyle" to "MaterialYou", "shadeColumns" to 5, "shadeTileHeight" to 58, "shadeTileLabels" to false, "shadeSliderHeight" to 42, "shadeGap" to 70, "shadeClockSize" to 65, "shadeText" to 92, "shadeNoteDensity" to "Compact", "shadeNoteIcon" to 80),
        ),
        ReadyLook(
            "Large print", "Bigger words, tiles and sliders.",
            mapOf("shadeStyle" to "MaterialYou", "shadeText" to 125, "shadeWeight" to "Bold", "shadeTileHeight" to 88, "shadeTileIcon" to 125, "shadeColumns" to 3, "shadeSliderHeight" to 70, "shadeClockSize" to 130, "shadeNoteDensity" to "Roomy", "shadeNoteIcon" to 120),
        ),
        ReadyLook(
            "Battery saver", "Pure black with a flat seek bar and nothing that glows.",
            mapOf("shadeStyle" to "Midnight", "shadeTheme" to "Dark", "shadeBackdrop" to "Plain", "shadeGlow" to "Off", "shadeSeek" to "Line", "shadeMotion" to "Fade"),
        ),
    )

    private val line = SettingsLine("SpicyControlCentre1", ::belongs)

    /** [choices] as one line that can be kept or sent to someone. */
    fun encode(choices: Map<String, Any>): String = line.encode(choices)

    /** What [encode] wrote, or null when [text] is something else. */
    fun decode(text: String): Map<String, Any>? = line.decode(text)
}
