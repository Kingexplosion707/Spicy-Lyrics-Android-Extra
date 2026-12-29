package com.tx24.spicyplayer.shade.ui

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.colorspace.ColorSpaces
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.tx24.spicyplayer.shade.LookTune
import com.tx24.spicyplayer.shade.ShadeGlow
import com.tx24.spicyplayer.shade.ShadeStyle
import com.tx24.spicyplayer.shade.TileColour
import com.tx24.spicyplayer.shade.TileShape
import com.tx24.spicyplayer.shade.tiles.TileGroup
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.atan2

/** The phone's own colours (Material You), as Android works them out from the wallpaper. */
@Immutable
data class WallpaperColors(
    val primary: Color, val onPrimary: Color,
    val container: Color, val onContainer: Color,
    val surface: Color, val surfaceHigh: Color,
    val onSurface: Color, val onSurfaceSoft: Color,
)

/**
 * Every colour and size the control centre draws with, for one [ShadeStyle] in light or dark.
 * [glass] cards are drawn by [glassSurface]; the rest are plain fills.
 */
@Immutable
data class ShadeLook(
    val style: ShadeStyle,
    val dark: Boolean,
    val glass: Boolean = false,
    /** A soft light under what's switched on. */
    val glow: Boolean = false,
    /** Over the blurred screen (or the song's picture) behind everything. */
    val scrim: Color,
    /** One solid colour, for a phone that can't blur, or Plain. */
    val solid: Color,
    val card: Color,
    val edge: Color,
    val tileOff: Color,
    val tileOffInk: Color,
    val tileOn: Color,
    val tileOnInk: Color,
    val ink: Color,
    val inkSoft: Color,
    val inkFaint: Color,
    val accent: Color,
    val onAccent: Color,
    val track: Color,
    val fill: Color,
    val fillInk: Color,
    val danger: Color = Color(0xFFFF6B6B),
    val cardRadius: Dp = 28.dp,
    /** A tile's corners switched off and on: Material You's shapes change with it. */
    val tileRadius: Dp = 28.dp,
    val tileRadiusOn: Dp = 28.dp,
    val sliderRadius: Dp = 28.dp,
    val gap: Dp = 10.dp,
    /** How strong the glow is, and how far the glass bends what's behind it (0 not at all, 1 as drawn by the lens itself). */
    val glowing: Float = 1f,
    val bend: Float = 0f,
    /** The panel's letters: their size, how much heavier they are, and which they are (null for the phone's own). */
    val textScale: Float = 1f,
    val heavier: Int = 0,
    val font: FontFamily? = null,
    /** What's on is coloured by its kind ([kindColour]). */
    val byKind: Boolean = false,
) {
    /** The glass shows and bends what's behind it, instead of being frosted. */
    val lens: Boolean get() = glass && bend > 0f
}

val LocalShadeLook = staticCompositionLocalOf { shadeLook(ShadeStyle.LiquidGlass, dark = true, accent = Color(0xFF8AB4F8)) }

/** [accent]'s hue and strength at another lightness (0 black to 1 white), so a whole look grows from one colour. */
internal fun tone(accent: Color, lightness: Float, chroma: Float = 1f): Color {
    val lab = accent.copy(alpha = 1f).convert(ColorSpaces.Oklab)
    val strength = (hypot(lab.green, lab.blue) * chroma).coerceAtMost(0.2f)
    val hue = atan2(lab.blue, lab.green)
    // Very light and very dark tones can't hold as much colour: past what sRGB shows, it's eased off.
    var c = strength
    repeat(12) {
        val out = Color(lightness, c * cos(hue), c * sin(hue), 1f, ColorSpaces.Oklab).convert(ColorSpaces.ExtendedSrgb)
        val inside = listOf(out.red, out.green, out.blue).all { it in -0.002f..1.002f }
        if (inside) return Color(out.red.coerceIn(0f, 1f), out.green.coerceIn(0f, 1f), out.blue.coerceIn(0f, 1f))
        c *= 0.85f
    }
    return Color(lightness, 0f, 0f, 1f, ColorSpaces.Oklab).convert(ColorSpaces.Srgb)
}

/** Black or white, whichever reads better on [on]. */
internal fun inkOn(on: Color): Color = if (on.luminance() > 0.36f) Color(0xFF101114) else Color.White

/**
 * The look of [style]: [accent] colours what's on, [wallpaper] the whole of Material You where the
 * phone gives its colours. [round] scales every corner (1 is as designed), [clear] how
 * see-through the cards are (0 solid, 1 as clear as the style goes).
 */
fun shadeLook(
    style: ShadeStyle,
    dark: Boolean,
    accent: Color,
    wallpaper: WallpaperColors? = null,
    round: Float = 1f,
    clear: Float = 0.6f,
): ShadeLook {
    val on = if (dark) tone(accent, 0.82f) else tone(accent, 0.55f)
    // Clearer or more solid than the style's own middle, which sits at 0.6.
    fun veil(alpha: Float) = (alpha * (1.6f - clear)).coerceIn(0f, 1f)
    val base = when (style) {
        ShadeStyle.LiquidGlass -> if (dark) ShadeLook(
            style, dark = true, glass = true,
            scrim = Color.Black.copy(alpha = 0.26f), solid = Color(0xFF15161B),
            card = Color.White.copy(alpha = veil(0.10f)), edge = Color.White.copy(alpha = 0.55f),
            tileOff = Color.White.copy(alpha = veil(0.13f)), tileOffInk = Color.White,
            tileOn = Color.White.copy(alpha = 0.90f), tileOnInk = tone(accent, 0.50f, 1.25f),
            ink = Color.White, inkSoft = Color.White.copy(alpha = 0.72f), inkFaint = Color.White.copy(alpha = 0.45f),
            accent = Color.White, onAccent = Color(0xFF16181D),
            track = Color.White.copy(alpha = veil(0.14f)), fill = Color.White.copy(alpha = 0.92f), fillInk = Color(0xFF3A3D45),
        ) else ShadeLook(
            style, dark = false, glass = true,
            scrim = Color.White.copy(alpha = 0.22f), solid = Color(0xFFE9ECF2),
            card = Color.White.copy(alpha = veil(0.40f)), edge = Color.White.copy(alpha = 0.95f),
            tileOff = Color.White.copy(alpha = veil(0.42f)), tileOffInk = Color(0xFF14161A),
            tileOn = tone(accent, 0.62f, 1.2f).copy(alpha = 0.92f), tileOnInk = Color.White,
            ink = Color(0xFF101216), inkSoft = Color(0xFF101216).copy(alpha = 0.68f), inkFaint = Color(0xFF101216).copy(alpha = 0.42f),
            accent = tone(accent, 0.58f, 1.2f), onAccent = Color.White,
            track = Color.White.copy(alpha = veil(0.42f)), fill = Color.White.copy(alpha = 0.95f), fillInk = Color(0xFF50545E),
        )
        ShadeStyle.MaterialYou -> {
            val w = wallpaper ?: if (dark) WallpaperColors(
                primary = on, onPrimary = tone(accent, 0.28f), container = tone(accent, 0.40f), onContainer = tone(accent, 0.93f, 0.6f),
                surface = tone(accent, 0.19f, 0.16f), surfaceHigh = tone(accent, 0.30f, 0.2f),
                onSurface = tone(accent, 0.94f, 0.12f), onSurfaceSoft = tone(accent, 0.80f, 0.2f),
            ) else WallpaperColors(
                primary = on, onPrimary = Color.White, container = tone(accent, 0.90f, 0.7f), onContainer = tone(accent, 0.30f),
                surface = tone(accent, 0.965f, 0.12f), surfaceHigh = tone(accent, 0.915f, 0.2f),
                onSurface = tone(accent, 0.22f, 0.2f), onSurfaceSoft = tone(accent, 0.42f, 0.25f),
            )
            ShadeLook(
                style, dark,
                scrim = w.surface.copy(alpha = veil(0.62f)), solid = w.surface,
                card = w.surfaceHigh.copy(alpha = (0.72f + 0.28f * (1f - clear)).coerceIn(0f, 1f)), edge = Color.Transparent,
                tileOff = w.surfaceHigh.copy(alpha = (0.78f + 0.22f * (1f - clear)).coerceIn(0f, 1f)), tileOffInk = w.onSurface,
                tileOn = w.primary, tileOnInk = w.onPrimary,
                ink = w.onSurface, inkSoft = w.onSurfaceSoft, inkFaint = w.onSurfaceSoft.copy(alpha = 0.6f),
                accent = w.primary, onAccent = w.onPrimary,
                track = w.surfaceHigh.copy(alpha = 0.9f), fill = w.primary, fillInk = w.onPrimary,
                cardRadius = 26.dp, tileRadius = 36.dp, tileRadiusOn = 20.dp, sliderRadius = 18.dp, gap = 8.dp,
            )
        }
        ShadeStyle.Spicy -> {
            val deep = if (dark) tone(accent, 0.17f, 0.55f) else tone(accent, 0.93f, 0.5f)
            ShadeLook(
                style, dark, glow = true,
                scrim = deep.copy(alpha = veil(0.55f)), solid = deep,
                card = if (dark) tone(accent, 0.62f, 0.5f).copy(alpha = veil(0.16f)) else Color.White.copy(alpha = veil(0.55f)),
                edge = (if (dark) tone(accent, 0.85f, 0.7f) else Color.White).copy(alpha = 0.16f),
                tileOff = if (dark) tone(accent, 0.70f, 0.5f).copy(alpha = veil(0.17f)) else Color.White.copy(alpha = veil(0.6f)),
                tileOffInk = if (dark) tone(accent, 0.95f, 0.25f) else tone(accent, 0.26f, 0.7f),
                tileOn = if (dark) tone(accent, 0.76f, 1.15f) else tone(accent, 0.60f, 1.2f),
                tileOnInk = if (dark) tone(accent, 0.20f, 0.8f) else Color.White,
                ink = if (dark) tone(accent, 0.97f, 0.12f) else tone(accent, 0.22f, 0.6f),
                inkSoft = (if (dark) tone(accent, 0.90f, 0.3f) else tone(accent, 0.32f, 0.6f)).copy(alpha = 0.8f),
                inkFaint = (if (dark) tone(accent, 0.90f, 0.3f) else tone(accent, 0.32f, 0.6f)).copy(alpha = 0.5f),
                accent = if (dark) tone(accent, 0.78f, 1.15f) else tone(accent, 0.58f, 1.2f),
                onAccent = if (dark) tone(accent, 0.20f, 0.8f) else Color.White,
                track = if (dark) tone(accent, 0.70f, 0.5f).copy(alpha = veil(0.18f)) else Color.White.copy(alpha = veil(0.6f)),
                fill = if (dark) tone(accent, 0.76f, 1.15f) else tone(accent, 0.60f, 1.2f),
                fillInk = if (dark) tone(accent, 0.20f, 0.8f) else Color.White,
                cardRadius = 26.dp, tileRadius = 24.dp, tileRadiusOn = 24.dp, sliderRadius = 24.dp,
            )
        }
        ShadeStyle.Frost -> if (dark) ShadeLook(
            style, dark = true,
            scrim = Color(0xFF0E1116).copy(alpha = veil(0.42f)), solid = Color(0xFF14171C),
            card = Color(0xFFB8C4D6).copy(alpha = veil(0.14f)), edge = Color.White.copy(alpha = 0.14f),
            tileOff = Color(0xFFB8C4D6).copy(alpha = veil(0.15f)), tileOffInk = Color(0xFFF2F5FA),
            tileOn = Color(0xFFF2F5FA).copy(alpha = 0.94f), tileOnInk = Color(0xFF1B2028),
            ink = Color(0xFFF5F7FB), inkSoft = Color(0xFFF5F7FB).copy(alpha = 0.7f), inkFaint = Color(0xFFF5F7FB).copy(alpha = 0.42f),
            accent = Color(0xFFF2F5FA), onAccent = Color(0xFF1B2028),
            track = Color(0xFFB8C4D6).copy(alpha = veil(0.16f)), fill = Color(0xFFF2F5FA).copy(alpha = 0.92f), fillInk = Color(0xFF39414D),
            cardRadius = 22.dp, tileRadius = 20.dp, tileRadiusOn = 20.dp, sliderRadius = 20.dp,
        ) else ShadeLook(
            style, dark = false,
            scrim = Color(0xFFF3F6FB).copy(alpha = veil(0.50f)), solid = Color(0xFFEFF3F9),
            card = Color.White.copy(alpha = veil(0.62f)), edge = Color.White.copy(alpha = 0.8f),
            tileOff = Color.White.copy(alpha = veil(0.62f)), tileOffInk = Color(0xFF1D232C),
            tileOn = Color(0xFF232A35).copy(alpha = 0.94f), tileOnInk = Color.White,
            ink = Color(0xFF161B22), inkSoft = Color(0xFF161B22).copy(alpha = 0.66f), inkFaint = Color(0xFF161B22).copy(alpha = 0.4f),
            accent = Color(0xFF232A35), onAccent = Color.White,
            track = Color.White.copy(alpha = veil(0.62f)), fill = Color(0xFF232A35).copy(alpha = 0.92f), fillInk = Color.White,
            cardRadius = 22.dp, tileRadius = 20.dp, tileRadiusOn = 20.dp, sliderRadius = 20.dp,
        )
        ShadeStyle.Midnight -> if (dark) ShadeLook(
            style, dark = true,
            scrim = Color.Black.copy(alpha = 0.94f), solid = Color.Black,
            card = Color(0xFF0C0D0F), edge = Color.White.copy(alpha = 0.13f),
            tileOff = Color(0xFF0C0D0F), tileOffInk = Color(0xFFEDEEF0),
            tileOn = on, tileOnInk = tone(accent, 0.20f, 0.8f),
            ink = Color(0xFFF3F4F5), inkSoft = Color(0xFFA9ACB2), inkFaint = Color(0xFF6E7278),
            accent = on, onAccent = tone(accent, 0.20f, 0.8f),
            track = Color(0xFF141518), fill = on, fillInk = tone(accent, 0.20f, 0.8f),
            cardRadius = 20.dp, tileRadius = 18.dp, tileRadiusOn = 18.dp, sliderRadius = 18.dp,
        ) else ShadeLook(
            style, dark = false,
            scrim = Color.White.copy(alpha = 0.95f), solid = Color.White,
            card = Color(0xFFF7F7F8), edge = Color.Black.copy(alpha = 0.10f),
            tileOff = Color(0xFFF7F7F8), tileOffInk = Color(0xFF17181A),
            tileOn = Color(0xFF17181A), tileOnInk = Color.White,
            ink = Color(0xFF101113), inkSoft = Color(0xFF5A5D63), inkFaint = Color(0xFF8E9197),
            accent = Color(0xFF17181A), onAccent = Color.White,
            track = Color(0xFFEDEDEF), fill = Color(0xFF17181A), fillInk = Color.White,
            cardRadius = 20.dp, tileRadius = 18.dp, tileRadiusOn = 18.dp, sliderRadius = 18.dp,
        )
    }
    return if (round == 1f) base else base.copy(
        cardRadius = base.cardRadius * round, tileRadius = base.tileRadius * round,
        tileRadiusOn = base.tileRadiusOn * round, sliderRadius = base.sliderRadius * round,
    )
}

/** This look with the user's finer choices on top; as it is with none made. */
fun ShadeLook.tuned(t: LookTune, accent: Color, font: FontFamily? = null): ShadeLook {
    fun Color.times(percent: Int) = copy(alpha = (alpha * percent / 100f).coerceIn(0f, 1f))
    fun tinted(c: Color): Color {
        if (t.tint == 0) return c
        val to = tone(accent, if (dark) 0.50f else 0.80f, 1.1f)
        return lerp(c, to.copy(alpha = c.alpha.coerceAtLeast(0.30f)), t.tint / 100f * 0.85f)
    }
    val round = t.round / 100f
    val corner = when (t.shape) { TileShape.Auto -> null; TileShape.Round -> 40.dp; TileShape.Soft -> 22.dp * round; TileShape.Square -> 10.dp * round }
    // A style without outlines gets faint ones from the upper half.
    val edges = if (edge.alpha == 0f) ink.copy(alpha = (t.edge - 100).coerceAtLeast(0) / 100f * 0.22f) else edge.times(t.edge)
    val bright = tone(accent, if (dark) 0.78f else 0.56f, 1.2f)
    val (on, onInk) = when (t.on) {
        TileColour.Accent -> bright to inkOn(bright)
        TileColour.Plain -> if (dark) Color(0xFFF4F5F7) to Color(0xFF15171B) else Color(0xFF15171B) to Color.White
        else -> tileOn to tileOnInk
    }
    return copy(
        scrim = scrim.times(t.dim), card = tinted(card), tileOff = tinted(tileOff), track = tinted(track), edge = edges,
        tileOn = on, tileOnInk = onInk,
        fill = if (t.on == TileColour.Accent) bright else fill, fillInk = if (t.on == TileColour.Accent) onInk else fillInk,
        glow = if (t.glow == ShadeGlow.Auto) glow else t.glow != ShadeGlow.Off, glowing = t.glow.strength, bend = t.bend / 100f,
        gap = gap * (t.gap / 100f),
        tileRadius = corner ?: tileRadius, tileRadiusOn = corner ?: tileRadiusOn, sliderRadius = corner ?: sliderRadius,
        textScale = t.text / 100f, heavier = t.weight.shift, font = font, byKind = t.on == TileColour.Kinds,
    )
}

/** The same glass, darker, for lying right on the song's own picture: it reads as part of it and white words stay clear. */
fun ShadeLook.overMusic(): ShadeLook {
    fun smoke(c: Color) = Color(0xFF14121C).copy(alpha = (c.alpha * 2.9f).coerceIn(0.14f, 0.62f))
    return if (!dark) this else copy(card = smoke(card), tileOff = smoke(tileOff), track = smoke(track), edge = edge.copy(alpha = edge.alpha * 0.85f))
}

/** The colour of what's on for each kind of tile, and the ink on it. */
internal fun kindColour(group: TileGroup, dark: Boolean): Pair<Color, Color> {
    val hue = when (group) {
        TileGroup.Connect -> Color(0xFF2F7BFF)
        TileGroup.Sound -> Color(0xFFEE4C8B)
        TileGroup.Screen -> Color(0xFFF2A01F)
        TileGroup.Music -> Color(0xFF8A5CF6)
        TileGroup.Tools -> Color(0xFF22A861)
        TileGroup.Privacy -> Color(0xFFE5533D)
        TileGroup.Apps -> Color(0xFF16A3B8)
    }
    val colour = if (dark) tone(hue, 0.72f, 1.1f) else tone(hue, 0.60f, 1.1f)
    return colour to if (dark) tone(hue, 0.20f, 0.7f) else Color.White
}

/** What [ShadeLook.card] looks like over the scrim, for pieces that need a solid colour to fade into. */
internal val ShadeLook.solidCard: Color get() = card.compositeOver(scrim.compositeOver(solid))
