package com.tx24.spicyplayer.shade.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageBitmapConfig
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.VectorPath
import androidx.compose.ui.graphics.vector.toPath
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/** A glyph in one colour, [size] across. */
@Composable
internal fun Glyph(icon: ImageVector, tint: Color, size: Dp, modifier: Modifier = Modifier) = Spacer(modifier.size(size).then(GlyphElement(icon, tint)))

/**
 * Every glyph of the panel, drawn once for each size it's shown at. The same few are on every card
 * and tile, so they all show the one picture: a card that scrolls in has none of its own to draw,
 * nor another to hand to the graphics chip.
 */
private object Glyphs {
    /** Far more than the panel has at once. */
    private const val MOST = 256

    private class Key(val icon: ImageVector, val side: Float) {
        override fun hashCode() = System.identityHashCode(icon) * 31 + side.toRawBits()
        override fun equals(other: Any?) = other is Key && other.icon === icon && other.side == side
    }

    private val drawn = object : LinkedHashMap<Key, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key, ImageBitmap>) = size > MOST
    }

    fun picture(icon: ImageVector, side: Float): ImageBitmap = drawn.getOrPut(Key(icon, side)) {
        val across = ceil(side).toInt()
        val picture = ImageBitmap(across, across, ImageBitmapConfig.Alpha8)
        val canvas = Canvas(picture)
        val paint = Paint()
        canvas.scale(side / icon.viewportWidth, side / icon.viewportHeight)
        for (part in icon.root) if (part is VectorPath) canvas.drawPath(part.pathData.toPath().apply { fillType = part.pathFillType }, paint)
        picture.also { it.prepareToDraw() }
    }
}

private class GlyphElement(private val icon: ImageVector, private val tint: Color) : ModifierNodeElement<GlyphNode>() {
    override fun create() = GlyphNode(icon, tint)
    override fun update(node: GlyphNode) = node.become(icon, tint)
    override fun hashCode() = System.identityHashCode(icon) * 31 + tint.hashCode()
    override fun equals(other: Any?) = other is GlyphElement && other.icon === icon && other.tint == tint
    override fun InspectorInfo.inspectableProperties() { name = "glyph" }
}

private class GlyphNode(private var icon: ImageVector, private var tint: Color) : Modifier.Node(), DrawModifierNode {
    private var ink: ColorFilter? = null

    override val shouldAutoInvalidate: Boolean get() = false

    fun become(icon: ImageVector, tint: Color) {
        if (tint != this.tint) ink = null
        this.icon = icon
        this.tint = tint
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        val side = min(size.width, size.height)
        if (side <= 0f) return
        val ink = ink ?: ColorFilter.tint(tint).also { ink = it }
        translate(((size.width - side) / 2).roundToInt().toFloat(), ((size.height - side) / 2).roundToInt().toFloat()) { drawImage(Glyphs.picture(icon, side), colorFilter = ink) }
    }
}
