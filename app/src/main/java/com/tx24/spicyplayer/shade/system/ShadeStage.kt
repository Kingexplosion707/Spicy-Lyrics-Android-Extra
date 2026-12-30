package com.tx24.spicyplayer.shade.system

import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.IntSize
import com.tx24.spicyplayer.lyrics.LyricsInk
import com.tx24.spicyplayer.power.rememberBatterySaverOn
import com.tx24.spicyplayer.shade.PlayerBack
import com.tx24.spicyplayer.shade.ShadeBackdrop
import com.tx24.spicyplayer.shade.ui.androidGlass
import com.tx24.spicyplayer.shade.ui.GlassBack
import com.tx24.spicyplayer.shade.ui.LocalGlassBack
import com.tx24.spicyplayer.shade.ui.LocalGlassPainter
import com.tx24.spicyplayer.shade.ui.LocalShowing
import com.tx24.spicyplayer.shade.ui.LocalStrips
import com.tx24.spicyplayer.shade.ui.ShadePage
import com.tx24.spicyplayer.shade.ui.ShadeScreen
import com.tx24.spicyplayer.shade.ui.ShadeSlots
import com.tx24.spicyplayer.ui.components.stretchedBlur
import com.tx24.spicyplayer.ui.nowplaying.MotionCoverQuery
import com.tx24.spicyplayer.ui.nowplaying.MotionCoverVideo
import com.tx24.spicyplayer.ui.nowplaying.rememberMotionCoverUrl
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.theme.SpicyType
import com.tx24.spicyplayer.wallpaper.LyricsFontSetup
import com.tx24.spicyplayer.wallpaper.WallpaperLyrics
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

/** Draws the panel with the app's own moving parts in it: the Canvas, the animated cover and the lyrics. */
internal class ShadeStage(private val controller: ShadeController, private val settings: AppSettings) {
    private val glass = GlassBack { controller.backdrop.near }
    private val painter by lazy { androidGlass() }
    private val today = SimpleDateFormat("EEE", Locale.getDefault())
    private val far = SimpleDateFormat("MMM d", Locale.getDefault())

    private val slots = ShadeSlots(
        canvas = { Canvas(it) },
        cover = { Cover(it) },
        lyrics = { modifier, scale, room -> Lyrics(modifier, scale, room) },
        backdrop = { modifier, veil, shown -> Backdrop(modifier, veil, shown) },
        positionMs = { controller.live.positionMs() },
        appIcon = ShadeNoteFeed::cachedIcon,
        appColour = ShadeNoteFeed::cachedColour,
        noteIcon = { controller.art[it.key]?.face },
        notePicture = { controller.art[it.key]?.picture },
        now = System::currentTimeMillis,
        dayName = { at -> (if (System.currentTimeMillis() - at < 6 * 24 * 60 * 60_000L) today else far).format(Date(at)) },
    )

    @Composable
    fun Panel(shade: ShadeController) {
        LyricsFontSetup(settings)
        CompositionLocalProvider(
            LocalGlassBack provides glass,
            LocalGlassPainter provides painter,
            LocalStrips provides (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q),
            LocalTextStyle provides SpicyType.Body,
        ) {
            ShadeScreen(
                shade.model, shade, slots, shade, shade.insets,
                Modifier.onSizeChanged {
                    glass.width = it.width.toFloat().coerceAtLeast(1f)
                    glass.height = it.height.toFloat().coerceAtLeast(1f)
                }.then(if (shade.heard) Modifier else Modifier.clearAndSetSemantics { }),
            )
        }
    }

    @Composable
    private fun Canvas(modifier: Modifier) {
        val url = controller.canvasUrl ?: return
        val open = controller.model.open
        Box(modifier.clipToBounds()) {
            MotionCoverVideo(
                url = url, visible = open, onFailed = controller::canvasFailed, modifier = Modifier.fillMaxSize(),
                cropFromTop = 0.4f, held = !open, onFirstFrame = { controller.model.canvasShowing = true },
            )
        }
    }

    @Composable
    private fun Cover(modifier: Modifier) {
        val track = controller.live.track
        val still = remember(track?.cover) { track?.cover?.asImageBitmap() }
        Box(modifier) {
            if (still != null) Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize().background(Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(12)))
            if (track == null) return@Box
            // Whether it's open is asked last, here and below: with nothing that moves, opening it puts nothing together anew.
            val url = rememberMotionCoverUrl(
                settings.animatedCover && settings.shadeCoverMoves && LocalShowing.current && controller.movingPictures && controller.model.open, MotionCoverQuery(track.artist, track.album, track.title),
            )
            var failed by remember(track.key) { mutableStateOf<String?>(null) }
            if (url != null && url != failed) controller.model.open.let { open ->
                MotionCoverVideo(url = url, visible = open, onFailed = { failed = url }, modifier = Modifier.fillMaxSize(), held = !open)
            }
        }
    }

    @Composable
    private fun Lyrics(modifier: Modifier, scale: Float, room: Boolean) {
        val live = controller.live
        val lyrics = live.lyrics ?: return
        if (!LocalShowing.current) return
        val look = controller.model.look ?: return
        val model = controller.model
        val dark = if (model.duo) model.musicBehind else model.canvasShowing && model.playerCanvas || model.tune.playerBack == PlayerBack.Song && model.songColour != null
        val ink = if (dark) Color.White else look.ink
        // As many frames as the lyrics screen draws them with: half the work on a fast screen, which the rest of the panel has better use for.
        val fullRate = settings.highRefreshRate && !(settings.saverStopsHighRefreshRate && rememberBatterySaverOn())
        Box(modifier.clipToBounds()) {
            WallpaperLyrics(
                lyrics = lyrics, translation = live.translation, settings = settings, positionMs = live::positionMs,
                isPlaying = live.playing, visible = { controller.model.open }, durationMs = live.track?.durationMs ?: 0L,
                modifier = Modifier.fillMaxSize(), fontSizeScale = settings.lyricsScale(false) * scale, tint = LyricsInk(ink), motion = false,
                // Three lines or so: the one being sung in the middle, with next to no fade.
                focusAnchorFraction = if (room) 0.46f else 0.53f, maskScale = if (room) 0.5f else 0.22f,
                maxFrameRate = if (fullRate) 0f else LYRICS_FPS,
            )
        }
    }

    @Composable
    private fun Backdrop(modifier: Modifier, veil: Brush?, shown: (() -> Float)?) {
        val look = controller.model.look ?: return
        if (!LocalShowing.current) return
        val duo = controller.model.duo
        val sheet = duo && controller.model.page == ShadePage.Notes
        // With two panels: the live music wallpaper, so a song without a Canvas has its moving cover.
        val music = controller.model.musicBehind
        val track = controller.live.track
        val cover = if (!duo) null else rememberMotionCoverUrl(
            music && controller.canvasUrl == null && settings.animatedCover && controller.movingPictures && controller.model.open,
            MotionCoverQuery(track?.artist.orEmpty(), track?.album.orEmpty(), track?.title.orEmpty()),
        )
        val url = if (duo) (controller.canvasUrl ?: cover).takeIf { music } else controller.canvasUrl.takeIf { settings.shadeBackdrop == ShadeBackdrop.Canvas }
        val shade = remember(look.scrim) { ColorFilter.tint(look.scrim, BlendMode.SrcAtop) }
        // The picture and the shade are one drawing, which fades by itself; with more over them it's all put together first.
        val single = url == null && veil == null
        val fades = if (shown == null) Modifier else Modifier.graphicsLayer {
            alpha = shown()
            if (single) compositingStrategy = CompositingStrategy.ModulateAlpha
        }
        Box(modifier.then(fades)) {
            Spacer(
                Modifier.fillMaxSize().drawBehind {
                    val soft = controller.backdrop.far
                    if (soft == null) drawRect(if (url == null) look.scrim.compositeOver(look.solid) else look.solid)
                    else drawImage(soft, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()), colorFilter = if (url == null) shade else null)
                },
            )
            if (url != null) {
                MotionCoverVideo(
                    url = url, visible = controller.model.open, onFailed = { if (url == controller.canvasUrl) controller.canvasFailed() },
                    // On the notification sheet it shows nearly as it is, as on the wallpaper.
                    modifier = Modifier.fillMaxSize().stretchedBlur(if (sheet) SHEET_BLUR_PX else BACKDROP_BLUR_PX), cropFromTop = 0.5f, held = !controller.model.open,
                )
                Box(Modifier.fillMaxSize().background(look.scrim))
            }
            if (veil != null) Box(Modifier.fillMaxSize().background(veil))
        }
    }

    private companion object {
        const val BACKDROP_BLUR_PX = 70f
        const val SHEET_BLUR_PX = 8f
        const val LYRICS_FPS = 60f
    }
}
