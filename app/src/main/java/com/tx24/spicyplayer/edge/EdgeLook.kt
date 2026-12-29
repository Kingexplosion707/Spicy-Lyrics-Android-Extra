package com.tx24.spicyplayer.edge

/** How the screen edge visualizer moves (Settings → Device → Screen edge visualizer). */
enum class EdgeStyle(val label: String, val description: String) {
    Fade("Fade", "The whole edge is one colour that drifts, brighter and thicker with the music."),
    Spectrum("Spectrum", "Several colours spread round the edge and turn slowly; each stretch follows its own part of the sound."),
    Wave("Wave", "A flowing line that swells inwards, the bass at the bottom and the highs at the top."),
    Bars("Bars", "Small bars stand in from the edge all the way round, like an equalizer."),
    Chase("Chase", "Two lights chase each other round the screen, faster as the music gets louder."),
    Beat("Beat", "Each beat sends light up both sides from the bottom.");

    /** Whether it reaches inwards from the edge, by the "How far it reaches" setting. */
    val reaches: Boolean get() = this == Wave || this == Bars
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
) {
    /** How far in from the screen's edge any of it is drawn, at its strongest, in dp. */
    val depth: Float
        get() {
            val line = inset + thickness / 2f
            val swell = thickness / 2f + reach * 1.2f
            val spread = 1f + EDGE_GLOW_WIDEST * glow
            return when (style) {
                EdgeStyle.Wave -> line + swell + 0.4f * thickness * spread
                EdgeStyle.Bars -> line + swell + if (glow > 0f) 1.3f * thickness else 0.5f * thickness
                else -> line + 0.95f * thickness * spread
            }
        }

    /** The same for the ring round the camera, out from the cutout. */
    val ringDepth: Float get() = thickness * (1f + strength) + 2f + 0.35f * thickness * (1f + EDGE_GLOW_WIDEST * glow)
}

/** How much wider than the line its widest glow is. */
internal const val EDGE_GLOW_WIDEST = 7f
