package com.tx24.spicyplayer.shade.lock

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import com.tx24.spicyplayer.lyrics.LyricsInk
import com.tx24.spicyplayer.shade.system.ShadeNoteFeed
import com.tx24.spicyplayer.shade.ui.GlassBack
import com.tx24.spicyplayer.shade.ui.LocalGlassBack
import com.tx24.spicyplayer.shade.ui.LocalGlassPainter
import com.tx24.spicyplayer.shade.ui.LockSensor
import com.tx24.spicyplayer.shade.ui.LockScreen
import com.tx24.spicyplayer.shade.ui.ShadeSlots
import com.tx24.spicyplayer.shade.ui.androidGlass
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

/** Draws the lock panel ([LockScreen]) with the app's own moving parts in it. */
internal class LockStage(private val stand: LockStand, private val settings: AppSettings) {
    private val glass = GlassBack { stand.backdrop.near }
    private val painter by lazy { androidGlass() }
    private val today = SimpleDateFormat("EEE", Locale.getDefault())
    private val far = SimpleDateFormat("MMM d", Locale.getDefault())

    private val slots = ShadeSlots(
        cover = { Cover(it) },
        lyrics = { modifier, scale, room -> Lyrics(modifier, scale, room) },
        backdrop = { modifier, _, _ -> Backdrop(modifier) },
        positionMs = { stand.live.positionMs() },
        appIcon = ShadeNoteFeed::cachedIcon,
        appColour = ShadeNoteFeed::cachedColour,
        noteIcon = { if (it.faceless) null else stand.art[it.key]?.face },
        notePicture = { if (it.faceless) null else stand.art[it.key]?.picture },
        now = System::currentTimeMillis,
        dayName = { at -> (if (System.currentTimeMillis() - at < 6 * 24 * 60 * 60_000L) today else far).format(Date(at)) },
    )

    @Composable
    fun Panel() {
        LyricsFontSetup(settings)
        CompositionLocalProvider(LocalGlassBack provides glass, LocalGlassPainter provides painter, LocalTextStyle provides SpicyType.Body) {
            LockScreen(
                stand.model, stand, slots, stand, stand.insets,
                sensor = stand.sensor?.let { LockSensor(it.x, it.y, it.radius) },
                open = stand.open,
                there = { stand.there }, shown = { stand.shown }, lift = { stand.lift },
                modifier = Modifier.onSizeChanged {
                    glass.width = it.width.toFloat().coerceAtLeast(1f)
                    glass.height = it.height.toFloat().coerceAtLeast(1f)
                },
            )
        }
    }

    @Composable
    private fun Cover(modifier: Modifier) {
        val cover = stand.live.track?.cover
        val still = remember(cover) { cover?.asImageBitmap() }
        Box(modifier) {
            if (still != null) Image(still, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Box(Modifier.fillMaxSize().background(Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(12)))
        }
    }

    @Composable
    private fun Lyrics(modifier: Modifier, scale: Float, room: Boolean) {
        val live = stand.live
        val lyrics = live.lyrics ?: return
        Box(modifier.clipToBounds()) {
            WallpaperLyrics(
                lyrics = lyrics, translation = live.translation, settings = settings, positionMs = live::positionMs,
                isPlaying = live.playing, visible = { stand.model.open }, durationMs = live.track?.durationMs ?: 0L,
                modifier = Modifier.fillMaxSize(), fontSizeScale = settings.lyricsScale(false) * scale, tint = LyricsInk(Color.White), motion = false,
                focusAnchorFraction = if (room) 0.46f else 0.53f, maskScale = if (room) 0.5f else 0.22f, maxFrameRate = LYRICS_FPS,
            )
        }
    }

    /** The song's Canvas or moving cover, its still cover blurred, or a picture: opaque, so nothing of what's under the panel shows. */
    @Composable
    private fun Backdrop(modifier: Modifier) {
        val song = stand.songBehind
        val open = stand.model.open
        val track = stand.live.track
        val moving = rememberMotionCoverUrl(
            song && open && stand.canvasUrl == null && settings.animatedCover && stand.movingPictures,
            MotionCoverQuery(track?.artist.orEmpty(), track?.album.orEmpty(), track?.title.orEmpty()),
        )
        var failed by remember(track?.key) { mutableStateOf<String?>(null) }
        val url = (stand.canvasUrl ?: moving).takeIf { song && it != failed }
        Box(modifier) {
            val picture = stand.picture
            if (song) Box(
                Modifier.fillMaxSize().drawBehind {
                    stand.backdrop.far?.let { drawImage(it, dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt())) }
                },
            ) else if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (url != null) MotionCoverVideo(
                url = url, visible = open, onFailed = { if (url == stand.canvasUrl) stand.canvasFailed() else failed = url },
                modifier = Modifier.fillMaxSize().stretchedBlur(CANVAS_BLUR_PX), cropFromTop = 0.5f, held = !open || !stand.live.playing,
            )
            // Enough shade for white words on any picture.
            if (song || picture != null) Box(Modifier.fillMaxSize().graphicsLayer { alpha = (settings.shadeDim / 100f).coerceIn(0f, 1.6f) * SHADE }.background(Color.Black))
        }
    }

    private companion object {
        const val CANVAS_BLUR_PX = 8f
        const val SHADE = 0.34f
        const val LYRICS_FPS = 60f
    }
}
