package com.tx24.spicyplayer.desktop.saver

import android.content.Context
import android.content.SharedPreferences
import android.content.res.Configuration
import android.graphics.Bitmap
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.tx24.spicyplayer.aod.AodClock
import com.tx24.spicyplayer.desktop.platform.DesktopPlatform
import com.tx24.spicyplayer.lyrics.rememberLyricsTint
import com.tx24.spicyplayer.lyrics.rememberSongTransition
import com.tx24.spicyplayer.lyrics.spicy.canvas.StackBlur
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.ui.background.SpicySessionBackground
import com.tx24.spicyplayer.ui.components.LocalUiAnimations
import com.tx24.spicyplayer.ui.nowplaying.MotionCoverQuery
import com.tx24.spicyplayer.ui.nowplaying.MotionCoverVideo
import com.tx24.spicyplayer.ui.nowplaying.rememberMotionCoverUrl
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.wallpaper.LyricsFontSetup
import com.tx24.spicyplayer.wallpaper.WallpaperLyrics
import java.awt.GraphicsDevice
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The app's settings, without motion lyrics' own shade: it shows as a dark box over this background. */
private class NoShade(prefs: SharedPreferences) : SharedPreferences by prefs {
    private val prefs = prefs
    override fun getInt(key: String, def: Int): Int = if (key == "motionShade") 0 else prefs.getInt(key, def)
}

/** The screen saver on every screen: the lyrics on the main one while there's music, the visualizer on the others. */
@Composable
internal fun SaverWindows(live: LiveLyrics, side: SaverRules.Side, saver: SaverSettings) {
    val screens = remember { GraphicsEnvironment.getLocalGraphicsEnvironment().run { screenDevices.sortedBy { it != defaultScreenDevice } } }
    val settings = remember { AppSettings(NoShade(DesktopPlatform.context.getSharedPreferences("ui", Context.MODE_PRIVATE))) }
    val colors by produceState(CoverPalette.of(null as Bitmap?), live.track?.key, live.track?.cover) {
        val cover = live.track?.cover ?: return@produceState
        value = withContext(Dispatchers.Default) { runCatching { CoverPalette.of(cover) }.getOrNull() } ?: value
    }
    screens.forEachIndexed { index, screen ->
        FullScreen(screen, main = index == 0) {
            if (index > 0) { if (saver.visualizer) VisualizerSide(live, colors) }
            else if (side == SaverRules.Side.LYRICS) LyricsSide(live, settings, saver, colors)
            else FadeIn {
                VisualizerSide(live, colors)
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    Box(Modifier.padding(start = maxHeight * 0.07f, top = maxHeight * 0.05f)) { Clock(settings, centred = false) }
                }
            }
        }
    }
}

@Composable
private fun FullScreen(screen: GraphicsDevice, main: Boolean, content: @Composable () -> Unit) {
    val bounds = remember(screen) { screen.defaultConfiguration.bounds }
    val state = rememberWindowState(
        size = DpSize(bounds.width.dp, bounds.height.dp),
        position = WindowPosition(bounds.x.dp, bounds.y.dp),
    )
    Window(
        onCloseRequest = {},
        state = state,
        title = "Spicy Lyrics Plus Screen Saver",
        icon = painterResource("icon.png"),
        undecorated = true,
        resizable = false,
        alwaysOnTop = true,
        focusable = main,
        // Its key goes no further: ScreenSaver sees it and ends this.
        onPreviewKeyEvent = { true },
    ) {
        LaunchedEffect(Unit) {
            window.background = java.awt.Color.BLACK
            // Moved between screens of different scale, a window can come out the wrong size.
            window.bounds = bounds
            window.toFront()
            if (main) SaverNative.instance?.sl_take_focus(Pointer.nativeValue(Native.getComponentPointer(window)))
        }
        val noMouse = remember {
            PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "none"))
        }
        val configuration = remember {
            Configuration().apply {
                screenWidthDp = bounds.width
                screenHeightDp = bounds.height
                smallestScreenWidthDp = minOf(bounds.width, bounds.height)
                orientation = if (bounds.width > bounds.height) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            }
        }
        MaterialTheme(colorScheme = darkColorScheme()) {
            CompositionLocalProvider(LocalConfiguration provides configuration, LocalUiAnimations provides true) {
                Box(Modifier.fillMaxSize().background(Color.Black).pointerHoverIcon(noMouse, overrideDescendants = true)) {
                    FadeIn(content)
                }
            }
        }
    }
}

@Composable
private fun FadeIn(content: @Composable () -> Unit) {
    val shown = remember { Animatable(0f) }
    LaunchedEffect(Unit) { shown.animateTo(1f, tween(900)) }
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = shown.value }) { content() }
}

/** The clock, cover and song on the left, the lyrics on the right, the bars under both. */
@Composable
private fun LyricsSide(live: LiveLyrics, settings: AppSettings, saver: SaverSettings, colors: List<Color>) {
    LyricsFontSetup(settings)
    val track = live.track ?: return
    val moving = !settings.lowPerformance
    SpicySessionBackground(
        artwork = track.cover,
        artworkUri = null,
        isPlaying = live.playing,
        modifier = Modifier.fillMaxSize(),
        type = settings.backgroundType,
        animate = moving && !settings.staticBackground,
        blurDp = settings.backgroundBlurFor(settings.backgroundType),
        refined = settings.refinedBackground,
        customColor = Color(settings.backgroundColorArgb),
        photo = settings.backgroundPhoto,
    )
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.38f)))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val h = maxHeight
        val side = minOf(h * 0.40f, maxWidth * 0.28f)
        val noLyrics = live.settled && live.lyrics?.lines.isNullOrEmpty()
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().weight(1f).padding(start = h * 0.07f, end = h * 0.07f, top = h * 0.05f)) {
                Column(if (noLyrics) Modifier.weight(1f) else Modifier.width(side + h * 0.02f), horizontalAlignment = if (noLyrics) Alignment.CenterHorizontally else Alignment.Start) {
                    Clock(settings, noLyrics)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center, horizontalAlignment = if (noLyrics) Alignment.CenterHorizontally else Alignment.Start) {
                        Cover(live, settings, Modifier.size(side))
                        Spacer(Modifier.height(18.dp))
                        Text(track.title, color = Color.White.copy(alpha = 0.92f), fontSize = 24.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(track.artist, color = Color.White.copy(alpha = 0.6f), fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (!noLyrics) {
                    Spacer(Modifier.width(h * 0.07f))
                    Lyrics(live, settings, Modifier.weight(1f).fillMaxHeight())
                }
            }
            if (saver.visualizer) SoundBars(
                count = 96, colors = colors, alpha = 0.75f, glow = false,
                modifier = Modifier.fillMaxWidth().height(h * 0.17f).padding(start = h * 0.04f, end = h * 0.04f, bottom = h * 0.03f),
            )
        }
    }
}

@Composable
private fun Clock(settings: AppSettings, centred: Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L + 20L)
        }
    }
    val align = if (centred) Alignment.CenterHorizontally else Alignment.Start
    Column(horizontalAlignment = align) {
        AodClock(now, settings.aodClockStyle, 46.sp, alpha = 0.5f, align = align)
        val date = remember { java.text.SimpleDateFormat("EEEE, MMMM d", java.util.Locale.getDefault()) }
        Text(date.format(Date(now)), color = Color.White.copy(alpha = 0.38f), fontSize = 15.sp)
    }
}

/** The cover, the record's animated one over it where the app shows those. */
@Composable
private fun Cover(live: LiveLyrics, settings: AppSettings, modifier: Modifier) {
    val track = live.track ?: return
    val url = rememberMotionCoverUrl(settings.animatedCover && !settings.lowPerformance, MotionCoverQuery(track.artist, track.album, track.title))
    var failed by remember(track.key) { mutableStateOf<String?>(null) }
    Box(modifier.aspectRatio(1f).clip(RoundedCornerShape(20.dp))) {
        Crossfade(track.cover, animationSpec = tween(700)) { cover ->
            if (cover != null) Image(remember(cover) { cover.asImageBitmap() }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
        if (url != null && url != failed) MotionCoverVideo(url = url, visible = true, onFailed = { failed = url }, modifier = Modifier.fillMaxSize(), cropFromTop = 0.5f)
    }
}

/** The lyrics as the app draws them; on a song change the last song's fade out over the new one's. */
@Composable
private fun Lyrics(live: LiveLyrics, settings: AppSettings, modifier: Modifier) {
    val track = live.track ?: return
    val lyrics = live.lyrics
    val transition = rememberSongTransition(
        live.lyricsState, live.translation, track.key, live::positionMs,
        settings.lyricsSongTransition, settings.lyricsHoldUntilFirstLine,
    )
    val tint = rememberLyricsTint(settings, track.cover)
    Box(modifier) {
        transition.outgoing?.let { old ->
            WallpaperLyrics(
                lyrics = old.lyrics, translation = old.translation, settings = settings, positionMs = old::timeMs,
                isPlaying = live.playing && old.runs, visible = { true }, durationMs = Long.MAX_VALUE / 4,
                modifier = Modifier.fillMaxSize().graphicsLayer { alpha = transition.outgoingAlpha() },
                focusAnchorFraction = 0.42f, fontSizeScale = settings.lyricsScale(true), tint = tint, motion = settings.motionOnApp,
            )
        }
        if (lyrics != null && lyrics.lines.isNotEmpty()) WallpaperLyrics(
            lyrics = lyrics, translation = live.translation, settings = settings, positionMs = live::positionMs,
            isPlaying = live.playing, visible = { true }, durationMs = track.durationMs,
            modifier = Modifier.fillMaxSize().graphicsLayer { alpha = transition.incomingAlpha() },
            focusAnchorFraction = 0.42f, fontSizeScale = settings.lyricsScale(true), tint = tint, motion = settings.motionOnApp,
        )
    }
}

/** The other screens, and the main one without music: big bars over the cover, blurred to its colours and darkened. */
@Composable
private fun VisualizerSide(live: LiveLyrics, colors: List<Color>) {
    val cover = live.track?.cover
    val blurred by produceState<Bitmap?>(null, cover) {
        val art = cover ?: return@produceState
        value = withContext(Dispatchers.Default) {
            runCatching { Bitmap.createScaledBitmap(art, 96, 96, true).also { StackBlur.blur(it, 14) } }.getOrNull()
        } ?: value
    }
    Crossfade(blurred, animationSpec = tween(900)) { picture ->
        if (picture != null) Image(remember(picture) { picture.asImageBitmap() }, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.72f)))
    BoxWithConstraints(Modifier.fillMaxSize()) {
        SoundBars(
            count = 40, colors = colors, alpha = 0.95f, glow = true,
            modifier = Modifier.fillMaxSize().padding(start = maxWidth * 0.04f, end = maxWidth * 0.04f, top = maxHeight * 0.14f, bottom = maxHeight * 0.06f),
        )
    }
}
