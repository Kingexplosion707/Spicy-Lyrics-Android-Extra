package com.tx24.spicyplayer.overlay

import android.content.SharedPreferences
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tx24.spicyplayer.lyrics.SongPanels
import com.tx24.spicyplayer.lyrics.keep
import com.tx24.spicyplayer.lyrics.lyricsTint
import com.tx24.spicyplayer.lyrics.rememberSongTransition
import com.tx24.spicyplayer.lyrics.spicy.RenderConfig
import com.tx24.spicyplayer.playback.LiveLyrics
import com.tx24.spicyplayer.ui.settings.AppSettings
import com.tx24.spicyplayer.ui.settings.RendererStyle
import com.tx24.spicyplayer.wallpaper.LyricsFontSetup
import com.tx24.spicyplayer.wallpaper.WallpaperLyrics

/**
 * The overlay's inside: the lyrics, word by word, drawn by the lyrics screen's own renderer with
 * its style, font, effects, romanization and translation, smaller to fit, on an optional rounded
 * backdrop, black or a deep shade of the cover's colour. Before lyrics arrive it shows the song's name.
 */
@Composable
internal fun OverlayContent(
    live: LiveLyrics,
    prefs: SharedPreferences,
    visible: () -> Boolean,
    /** Where the status bar style may draw, clear of the camera ([LyricsOverlayWindow.barSegments]). */
    barSegments: () -> List<BarSegment>? = { null },
) {
    var settingsVersion by remember { mutableIntStateOf(0) }
    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key -> if (com.tx24.spicyplayer.wallpaper.changesLook(key)) settingsVersion++ }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val settings = remember(settingsVersion) { AppSettings(prefs) }
    val size = remember(settingsVersion) { OverlaySize.from(prefs) }
    val backdrop = remember(settingsVersion) { prefs.getBoolean(PREF_BACKDROP, true) }
    val backdropAlpha = remember(settingsVersion) { prefs.getInt(PREF_BACKDROP_OPACITY, DEFAULT_BACKDROP_OPACITY).coerceIn(0, 100) / 100f }
    val lyricsAlpha = remember(settingsVersion) { prefs.getInt(PREF_LYRICS_OPACITY, 100).coerceIn(10, 100) / 100f }
    val style = remember(settingsVersion) { OverlayStyle.from(prefs) }
    val glow = remember(settingsVersion) { prefs.getBoolean(PREF_GLOW, true) }
    val glowStrength = remember(settingsVersion) { prefs.getInt(PREF_GLOW_STRENGTH, 100).coerceIn(50, 300) / 100f }
    val brightness = remember(settingsVersion) { prefs.getInt(PREF_BRIGHTNESS, 100).coerceIn(100, 200) / 100f }
    val colorChoice = remember(settingsVersion) { OverlayColor.from(prefs) }
    val cover = live.track?.cover
    val customColor = settings.customLyricsColor
    val color = remember(colorChoice, cover, customColor) { colorChoice.resolve(cover, com.tx24.spicyplayer.ui.settings.parseHexColor(customColor)) }
    val ink = remember(colorChoice, color) { com.tx24.spicyplayer.lyrics.LyricsInk(color, colorChoice.argbEnd?.let { Color(it) } ?: color) }
    LyricsFontSetup(settings)
    if (style == OverlayStyle.StatusBar) {
        // The lyrics screen's renderer draws white, coloured after (Android 12 and later).
        val words = remember(settingsVersion, color) {
            settings.barWords(glow).takeIf { color == Color.White || android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S }
        }
        val tint = if (words != null) color else Color.White
        StatusBarLyrics(
            live, visible, Modifier.fillMaxSize(),
            ink = Modifier.lyricsTint(tint, brightness).graphicsLayer { alpha = lyricsAlpha },
            color = if (words != null) Color.White else color,
            glow = glow,
            glowStrength = glowStrength,
            textScale = settings.overlayBarSize / 100f,
            backing = settings.overlayBarBacking,
            translated = settings.overlayBarTranslation,
            motion = settings.overlayBarMotion,
            motionMs = settings.overlayBarMotionMs,
            words = words,
            room = barSegments,
            between = settings.overlayBarGap,
            intro = settings.overlayBarIntro,
            align = settings.overlayBarAlign,
            pill = settings.overlayBarPill / 100f,
        )
        return
    }

    // The screen's full rate with Smoother motion (the lyrics at 60 over a 120 Hz app look choppy
    // beside it), 60 without it or while the battery saver caps it: half a 120 Hz screen's work.
    val fullRate = settings.highRefreshRate &&
        !(settings.saverStopsHighRefreshRate && com.tx24.spicyplayer.power.rememberBatterySaverOn())
    // A new song's cover can come a moment after its name: until then the panel keeps its colour.
    var shade by remember { mutableStateOf(Color.Black) }
    val coloured = settings.overlayBackdropCover
    LaunchedEffect(coloured, cover) { if (!coloured) shade = Color.Black else if (cover != null) shade = songShade(cover) }
    val panel = animateColorAsState(shade, tween(PANEL_FADE_MS), label = "panel")
    Box(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(settings.overlayCorners.dp))
            .then(if (backdrop && backdropAlpha > 0f) Modifier.drawBehind { drawRect(panel.value, alpha = backdropAlpha) } else Modifier),
    ) {
        val track = live.track
        val lyrics = live.lyrics
        // The last song's lyrics fade out over the new song's on a song change.
        val transition = rememberSongTransition(
            live.lyricsState, live.translation, track?.key, live::positionMs,
            settings.lyricsSongTransition, settings.lyricsHoldUntilFirstLine,
        )
        val outgoing = transition.outgoing
        if (track != null && (outgoing != null || (lyrics != null && lyrics.lines.isNotEmpty()))) {
            SongPanels(transition) { leaving ->
                val shown = leaving?.lyrics ?: lyrics
                if (shown != null && shown.lines.isNotEmpty()) WallpaperLyrics(
                    motion = settings.motionOnOverlay,
                    lyrics = shown,
                    translation = if (leaving != null) leaving.translation else live.translation,
                    settings = settings,
                    positionMs = if (leaving != null) leaving::timeMs else transition::timeMs,
                    isPlaying = live.playing && (leaving == null || leaving.runs),
                    visible = visible,
                    durationMs = leaving.keep(track.durationMs),
                    modifier = Modifier.fillMaxSize().graphicsLayer { alpha = lyricsAlpha * transition.alpha(leaving) },
                    tint = ink,
                    brightness = brightness,
                    focusAnchorFraction = FOCUS_FRACTION,
                    fontSizeScale = settings.lyricsScale(false) * size.fontScale,
                    glow = glow,
                    glowStrength = glowStrength,
                    maxFrameRate = if (fullRate) 0f else OVERLAY_MAX_FPS,
                )
            }
        } else if (track != null) {
            Text(
                text = "${track.title} — ${track.artist}",
                color = color.copy(alpha = (0.85f * brightness).coerceAtMost(1f) * lyricsAlpha),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.Center).padding(horizontal = 20.dp),
            )
        }
    }
}

internal const val PREF_GLOW = "overlayGlow"
private const val OVERLAY_MAX_FPS = 60f
internal const val PREF_GLOW_STRENGTH = "overlayGlowStrength"
internal const val PREF_BRIGHTNESS = "overlayBrightness"
internal const val PREF_BACKDROP = "overlayBackdrop"
internal const val PREF_BACKDROP_OPACITY = "overlayBackdropOpacity"
internal const val PREF_LYRICS_OPACITY = "overlayLyricsOpacity"
internal const val DEFAULT_BACKDROP_OPACITY = 45
/** How long the panel takes to the next song's colour. */
private const val PANEL_FADE_MS = 700
/** The line being sung sits a little above the middle, so the next line shows under it. */
private const val FOCUS_FRACTION = 0.38f

/**
 * How the status bar's words move: the lyrics screen's own settings (its Spring or Bloom style,
 * its word motion, how syllables join), as strong as Word effects says. Null with it at 0.
 */
internal fun AppSettings.barWords(glow: Boolean): RenderConfig? = if (overlayBarWords <= 0) null else RenderConfig(
    bloom = rendererStyle == RendererStyle.Bloom,
    wordMotionBoost = wordMotionBoost * overlayBarWords / 100f,
    // The bar's own tones: over any wallpaper or app, words to come have to be readable.
    gradientAlphaBright = 1f,
    gradientAlphaDim = DIM_ALPHA,
    opacityNotSung = 1f,
    opacitySung = 1f,
    distanceBlurEnabled = false,
    glowEnabled = glow,
    syllableMerge = syllableMerge,
    syllablePace = syllablePace,
)
