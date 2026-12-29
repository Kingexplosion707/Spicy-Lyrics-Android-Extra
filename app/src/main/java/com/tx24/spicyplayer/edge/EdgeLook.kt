package com.tx24.spicyplayer.edge

import kotlin.math.abs

/** How the screen edge visualizer moves (Settings → Device → Screen edge visualizer). */
enum class EdgeStyle(val label: String, val description: String) {
    Fade("Fade", "The whole edge is one colour that drifts, brighter and thicker with the music."),
    Spectrum("Spectrum", "Several colours spread round the edge and turn slowly; each stretch follows its own part of the sound."),
    Wave("Wave", "A flowing line that swells inwards, the bass at the bottom and the highs at the top."),
    Bars("Bars", "Small bars stand in from the edge all the way round, like an equalizer."),
    Dots("Dots", "A string of dots all the way round, each swelling with its own part of the sound."),
    Corners("Corners", "Light sits in the four corners and runs along the edges with the music, the bass from the bottom ones."),
    Chase("Chase", "Two lights chase each other round the screen, faster as the music gets louder."),
    Beat("Beat", "Each beat sends light up both sides from the bottom.");

    /** Whether it reaches inwards from the edge, by the "How far it reaches" setting. */
    val reaches: Boolean get() = this == Wave || this == Bars

    /** How far in from the edge its line's middle runs, in thicknesses: whatever swells there stays on the screen. */
    internal val middle: Float get() = if (this == Dots) EDGE_DOT_MOST else 0.5f
}

/** Which sides of the screen the visualizer lights, as the screen is held. [flanks]: left and right. */
enum class EdgeSides(val label: String, val top: Boolean, val bottom: Boolean, val flanks: Boolean) {
    All("All round", true, true, true),
    Sides("Left and right", false, false, true),
    Ends("Top and bottom", true, true, false),
    Top("Top", true, false, false),
    Bottom("Bottom", false, true, false);

    /**
     * How lit (0 to 1) a place on the edge is, by its direction into the screen: whole along a
     * side, and gone halfway round the corner after it.
     */
    fun share(inX: Float, inY: Float): Float {
        if (this == All) return 1f
        val facing = maxOf(if (flanks) abs(inX) else 0f, if (top) inY else 0f, if (bottom) -inY else 0f)
        val f = ((facing - HALFWAY) / (1f - HALFWAY)).coerceIn(0f, 1f)
        return f * f * (3f - 2f * f)
    }

    private companion object {
        /** What a place halfway round a corner has of either side's direction. */
        const val HALFWAY = 0.70711f
    }
}

/** The visualizer's colour: the song's cover, the whole rainbow, or one of these. [hue] in degrees. */
enum class EdgeColor(val label: String, val hue: Float? = null) {
    Cover("From the cover"),
    Rainbow("Rainbow"),
    White("White"),
    Red("Red", 0f),
    Orange("Orange", 28f),
    Yellow("Yellow", 50f),
    Green("Green", 130f),
    Teal("Teal", 172f),
    Blue("Blue", 210f),
    Purple("Purple", 262f),
    Pink("Pink", 330f),
    Own("Your own"),
}

/** The most frames a second the light over every app draws. */
enum class EdgeFrames(val label: String, internal val stepNs: Long) {
    Saver("30", 31_000_000L),
    Usual("60", 15_000_000L),
    Screen("As the screen", 0L);

    companion object {
        const val PREF = "edgeFrames"
    }
}

/** Whose sound the visualizer follows. The laptop's comes through Orbit Hub there ([LaptopSound]); while it's off or quiet, this phone's own is followed. */
enum class EdgeSource(val label: String) {
    Phone("This phone"),
    Spotifast("Spotifast on the laptop"),
    Laptop("Everything on the laptop");

    companion object {
        const val PREF = "edgeSource"
        const val PREF_DELAY = "edgeLaptopDelay"
    }
}

/** The visualizer's look, as set. Sizes in dp; the rest are shares, 1 as normal. */
data class EdgeLook(
    val style: EdgeStyle = EdgeStyle.Fade,
    val color: EdgeColor = EdgeColor.Cover,
    val thickness: Float = 4f,
    val glow: Float = 1f,
    val reach: Float = 24f,
    val inset: Float = 0f,
    val brightness: Float = 1f,
    val strength: Float = 1f,
    /** The corners' radius; null takes the phone's own. */
    val corner: Float? = null,
    /** A ring round the camera, moving with the rest. */
    val cameraRing: Boolean = false,
    /** Follows the sound playing, where Android allows it; else the lyrics' timing. */
    val sound: Boolean = true,
    val sides: EdgeSides = EdgeSides.All,
    /** How slowly each swell settles ([EdgeMotion.softness]). */
    val softness: Float = 1f,
    /** How fast its colours drift; 0 holds them still. */
    val drift: Float = 1f,
    /** The colour of [EdgeColor.Own], as ARGB. */
    val own: Int = 0,
) {
    /** How far in from the screen's edge any of it is drawn, at its strongest, in dp. */
    val depth: Float
        get() {
            val line = inset + thickness * style.middle
            val swell = thickness / 2f + reach * 1.2f
            val spread = 1f + EDGE_GLOW_WIDEST * glow
            return when (style) {
                EdgeStyle.Wave -> line + swell + 0.4f * thickness * spread
                EdgeStyle.Bars -> line + swell + if (glow > 0f) 1.3f * thickness else 0.5f * thickness
                EdgeStyle.Dots -> line + EDGE_DOT_MOST * thickness * if (glow > 0f) EDGE_DOT_GLOW else 1f
                else -> line + 0.95f * thickness * spread
            }
        }

    /** The same for the ring round the camera, out from the cutout. */
    val ringDepth: Float get() = thickness * (1f + strength) + 2f + 0.35f * thickness * (1f + EDGE_GLOW_WIDEST * glow)
}

/** How much wider than the line its widest glow is. */
internal const val EDGE_GLOW_WIDEST = 7f

/** A dot's radius at its biggest, in thicknesses, and how much wider its glow is. */
internal const val EDGE_DOT_MOST = 1.45f
internal const val EDGE_DOT_GLOW = 2.4f
