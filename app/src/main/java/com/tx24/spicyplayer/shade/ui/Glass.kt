package com.tx24.spicyplayer.shade.ui

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.neverEqualPolicy
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * What the glass bends: a small, softly blurred picture of what's behind the panel (the screen as
 * it was when the pull began, or the song's cover or Canvas), stretched over [width] by [height] px.
 */
@Stable
class GlassBack {
    var picture by mutableStateOf<ImageBitmap?>(null)
    var width by mutableStateOf(1f)
    var height by mutableStateOf(1f)

    /** Read as each piece is drawn, so they follow the panel while it's still coming down. */
    var moving: () -> Float = { 1f }
}

val LocalGlassBack = staticCompositionLocalOf { GlassBack() }

/** A panel that slides with the picture on it: its pieces keep their place on the picture, and needn't be drawn again as it moves. */
class GlassSheet { var at: LayoutCoordinates? = null }

val LocalGlassSheet = staticCompositionLocalOf<GlassSheet?> { null }

/** What one piece of glass is drawn with; sizes in px. */
class GlassPiece(
    val at: Offset,
    val size: Size,
    val radius: Float,
    /** How wide its bent edge is, and how far that bends. */
    val bezel: Float,
    val bend: Float,
    val tint: Color,
    /** The light caught along its edge. */
    val rim: Color,
    /** How much brighter the picture is through it. */
    val lift: Float,
    /** The brightest the picture gets through it; below zero, the darkest it gets, for light glass. */
    val calm: Float,
)

/**
 * The lens itself (AGSL, which is SkSL): a rounded slab of glass with a domed edge. Inside, the
 * picture shows as it is; within the bezel it's bent toward the middle by the dome's slope, a touch
 * more for blue than for red, and a thin line of light runs along the edges facing the light.
 */
const val GLASS_SHADER = """
uniform shader back;
uniform float2 size;
uniform float2 at;
uniform float2 scale;
uniform float2 last;
uniform float radius;
uniform float bezel;
uniform float bend;
uniform float lift;
uniform float calm;
uniform float4 tint;
uniform float4 rim;

float box(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return min(max(q.x, q.y), 0.0) + length(max(q, 0.0)) - r;
}
half3 look(float2 p) {
    return back.eval(clamp((at + p) * scale, float2(0.5), last)).rgb;
}
half4 main(float2 p) {
    float2 b = size * 0.5;
    float2 c = p - b;
    float d = -box(c, b, radius);
    float cover = clamp(d + 0.5, 0.0, 1.0);
    if (cover <= 0.0) return half4(0.0);
    // Which way the edge faces; only its own pixels need it, not the flat middle.
    float2 n = float2(0.0);
    if (d < bezel) {
        n = float2(box(c + float2(1.0, 0.0), b, radius) - box(c - float2(1.0, 0.0), b, radius),
                   box(c + float2(0.0, 1.0), b, radius) - box(c - float2(0.0, 1.0), b, radius));
        n = n / max(length(n), 0.001);
    }
    float k = 1.0 - clamp(d / bezel, 0.0, 1.0);
    float slope = k * k * k / pow(max(1.0 - k * k * k * k, 0.02), 0.75);
    float push = bend * min(slope, 3.0) / 3.0;
    half3 col;
    if (push > 0.4) {
        col = half3(look(p - n * push * 0.90).r, look(p - n * push).g, look(p - n * push * 1.12).b);
    } else {
        col = look(p);
    }
    float grey = dot(col, half3(0.30, 0.59, 0.11));
    col = mix(half3(grey), col, 1.25) * lift;
    // Something bright right behind dims to where white words still read on it (or, on light glass, lifts).
    float bright = dot(col, half3(0.30, 0.59, 0.11));
    col = calm > 0.0 ? col * (calm / max(bright, calm)) : mix(col, half3(1.0), clamp((-calm - bright) / max(1.0 - bright, 0.01), 0.0, 1.0));
    col = mix(col, half3(tint.rgb), tint.a);
    float2 light = normalize(float2(-0.55, -0.83));
    float facing = dot(n, light);
    float line = smoothstep(2.6, 0.4, d);
    float glint = line * (0.16 + 0.84 * pow(abs(facing), 2.5) * (facing > 0.0 ? 1.0 : 0.62));
    float inner = k * k * 0.10 * max(facing, 0.0);
    col = mix(col, half3(rim.rgb), clamp((glint + inner) * rim.a, 0.0, 1.0));
    col = clamp(col, half3(0.0), half3(1.0));
    return half4(col * cover, cover);
}
"""

/** Draws glass pieces; null where the phone can't run [GLASS_SHADER], which then get [plainGlass]. */
interface GlassPainter {
    fun brush(back: ImageBitmap, piece: GlassPiece, scaleX: Float, scaleY: Float): Brush?
}

val LocalGlassPainter = staticCompositionLocalOf<() -> GlassPainter?> { { null } }

/** What a surface is, for how thick its glass is. */
enum class Surface { Card, Tile, TileOn, Track }

/** Fills this box as [look] draws a [surface] with [radius] corners and [color]: glass, or a plain fill with its edge. */
internal fun Modifier.shadeSurface(look: ShadeLook, surface: Surface, radius: Dp, color: Color, glow: Color? = null): Modifier =
    if (look.glass) this.then(if (glow == null || !look.glow) Modifier else Modifier.drawBehind { softGlow(glow, look.glowing, radius.toPx().coerceAtMost(size.minDimension / 2f)) }).glassSurface(look, surface, radius, color)
    else drawBehind {
        val r = radius.toPx().coerceAtMost(size.minDimension / 2f)
        if (glow != null && look.glow) softGlow(glow, look.glowing, r)
        drawRoundRect(color, cornerRadius = CornerRadius(r))
        if (look.edge.alpha > 0f && surface != Surface.TileOn) {
            val px = 1.dp.toPx()
            drawRoundRect(look.edge, Offset(px / 2, px / 2), Size(size.width - px, size.height - px), CornerRadius((r - px / 2).coerceAtLeast(0f)), style = Stroke(px))
        }
    }

/** Light spilling out from under a rounded box, as a few widening layers: no blur to run. */
private fun DrawScope.softGlow(color: Color, strength: Float, radius: Float) {
    val reach = 14.dp.toPx()
    val layers = 7
    for (i in layers downTo 1) {
        val out = reach * i / layers
        drawRoundRect(
            color.copy(alpha = (color.alpha * strength * 0.055f).coerceIn(0f, 1f)),
            Offset(-out, -out + 3.dp.toPx()), Size(size.width + 2 * out, size.height + 2 * out), CornerRadius(radius + out),
        )
    }
}

private fun Modifier.glassSurface(look: ShadeLook, surface: Surface, radius: Dp, color: Color): Modifier = composed {
    val back = LocalGlassBack.current
    val makePainter = LocalGlassPainter.current
    val painter = remember(makePainter) { makePainter() }
    var placed by remember { mutableStateOf<LayoutCoordinates?>(null, neverEqualPolicy()) }
    val moves = LocalGlassSheet.current
    var onSheet by remember { mutableStateOf<Offset?>(null) }
    onGloballyPositioned {
        val sheet = moves?.at?.takeIf { s -> s.isAttached && it.isAttached }
        if (sheet == null) { onSheet = null; placed = it } else onSheet = sheet.localPositionOf(it, Offset.Zero)
    }.drawBehind {
        val at = onSheet ?: run { back.moving(); placed?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero }
        val r = radius.toPx().coerceAtMost(size.minDimension / 2f)
        val picture = back.picture
        val brush = if (picture == null || painter == null) null else {
            val bezel = (if (surface == Surface.Card) 22.dp else 16.dp).toPx().coerceAtMost(size.minDimension / 2.2f)
            painter.brush(
                picture,
                GlassPiece(
                    at = at, size = size, radius = r, bezel = bezel, bend = bezel * 1.5f * look.bend,
                    tint = color, rim = look.edge, lift = if (look.dark) 1.08f else 1.04f,
                    calm = if (look.dark) 0.44f else -0.62f,
                ),
                scaleX = picture.width / back.width, scaleY = picture.height / back.height,
            )
        }
        if (brush != null) drawRect(brush) else plainGlass(look, r, color)
    }
}

/** Glass without the lens: its tint, a sheen from the top and the lit edge. */
private fun DrawScope.plainGlass(look: ShadeLook, r: Float, color: Color) {
    val corner = CornerRadius(r)
    drawRoundRect(color, cornerRadius = corner)
    drawRoundRect(
        Brush.verticalGradient(0f to Color.White.copy(alpha = 0.10f), 0.45f to Color.Transparent), cornerRadius = corner,
    )
    val px = 1.2.dp.toPx()
    drawRoundRect(
        Brush.linearGradient(
            0f to look.edge, 0.35f to look.edge.copy(alpha = look.edge.alpha * 0.18f),
            0.65f to look.edge.copy(alpha = look.edge.alpha * 0.10f), 1f to look.edge.copy(alpha = look.edge.alpha * 0.55f),
            start = Offset.Zero, end = Offset(size.width, size.height),
        ),
        Offset(px / 2, px / 2), Size(size.width - px, size.height - px), CornerRadius((r - px / 2).coerceAtLeast(0f)), style = Stroke(px),
    )
}
