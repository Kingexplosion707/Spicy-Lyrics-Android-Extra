package com.tx24.spicyplayer.ui.settings

import kotlin.math.roundToInt
import com.tx24.spicyplayer.ui.background.BackgroundFeel
import com.tx24.spicyplayer.ui.background.LEGACY_BLUR_DP
import android.content.SharedPreferences
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.tx24.spicyplayer.BuildConfig
import com.tx24.spicyplayer.analytics.UsageStats
import com.tx24.spicyplayer.aod.AodHours
import com.tx24.spicyplayer.haptics.HapticBeatDetection
import com.tx24.spicyplayer.haptics.HapticBeatEngine
import com.tx24.spicyplayer.haptics.HapticBeatMode
import com.tx24.spicyplayer.haptics.HapticBeatTiming
import com.tx24.spicyplayer.haptics.MusicHapticsStyle
import com.tx24.spicyplayer.lyrics.LetterCase
import com.tx24.spicyplayer.lyrics.LyricsWording
import com.tx24.spicyplayer.lyrics.PREF_HIDDEN_WORDS
import com.tx24.spicyplayer.lyrics.PREF_LETTER_CASE
import com.tx24.spicyplayer.lyrics.PREF_STRONG_WORDS
import com.tx24.spicyplayer.lyrics.PREF_TIDY_ENDS
import com.tx24.spicyplayer.lyrics.StrongWords
import com.tx24.spicyplayer.lyrics.spicy.SyllableMerge
import com.tx24.spicyplayer.lyrics.spicy.canvas.PinnedFooterMode
import com.tx24.spicyplayer.nearby.NearbyCheck
import com.tx24.spicyplayer.nearby.NearbyService
import com.tx24.spicyplayer.nearby.NearbyStop
import com.tx24.spicyplayer.playback.SleepTimerService
import com.tx24.spicyplayer.stats.ListeningLog
import com.tx24.spicyplayer.ui.components.ChromeTheme
import com.tx24.spicyplayer.ui.nowplaying.HeaderSize
import com.tx24.spicyplayer.ui.nowplaying.StageArt
import com.tx24.spicyplayer.ui.nowplaying.LoopKind
import com.tx24.spicyplayer.ui.share.CardLook
import com.tx24.spicyplayer.ui.share.CardShape
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KClass
import kotlin.reflect.KProperty

/**
 * How the lyrics screen looks and behaves, saved in the `ui` preferences. Each setting reads as
 * Compose state, so changing one redraws what uses it; writing one also saves it.
 *
 * Lookup, source and sync settings live in the view model instead (see `docs/settings.md`).
 */
class AppSettings(private val prefs: SharedPreferences) {
    /** Nothing was saved yet when this was made: a new install, or one whose data was cleared. */
    val startedEmpty = prefs.all.isEmpty()

    /** Every setting below, so [reload] can re-read them; first, so it exists when they register. */
    private val all = mutableListOf<Setting<*>>()
    // `coverStage` and `bigCoverCanvas` are only read now, by [stageArt] and [bigCoverArt], but an
    // older backup still restores them.
    private val types = mutableMapOf<String, KClass<*>>(
        "coverStage" to Boolean::class, "bigCoverCanvas" to Boolean::class, "staticAutoScroll" to Boolean::class,
    ).apply { putAll(RendererStyleMigration.oldKeys) }

    // Before the settings below read their values.
    init { migrateStored(prefs) }

    /** The type each setting is stored as, by key, so a restore can turn away the wrong one. */
    val storedTypes: Map<String, KClass<*>> get() = types

    /** Re-reads every setting from storage, after a restore wrote it behind their backs. */
    fun reload() = all.forEach { it.reload() }

    /** Romanized lyrics where the song has them; the floating button, not a settings row. */
    var romanize by boolean("romanize", false)
    var romanizationMode by enum("romanizationMode", com.tx24.spicyplayer.lyrics.spicy.romanization.RomanizationMode.UnderLine)
    var translationMode by enum("translationMode", com.tx24.spicyplayer.translation.TranslationMode.UnderLine)
    var romanizationHighlight by enum("romanizationHighlight", com.tx24.spicyplayer.lyrics.spicy.RomanizationHighlight.Sweep)
    var animatedUnderRows by boolean("animatedUnderRows", false)

    var rendererStyle by enum(RendererStyleMigration.KEY, RendererStyle.Spring)
    /** Shown as "Fade Away Previous Lines"; the key keeps its old name. */
    var minimalLyricsMode by boolean("minimalLyricsMode", false)
    /** Word-synced songs play as moving type ([com.tx24.spicyplayer.ivlyrics.MotionLyricsView]); others keep the usual lyrics. */
    var motionLyrics by boolean("motionLyrics", false)
    /** Where motion lyrics show, each place on its own (all need [motionLyrics]). */
    var motionOnApp by boolean("motionOnApp", true)
    var motionOnWallpaper by boolean("motionOnWallpaper", true)
    var motionOnOverlay by boolean("motionOnOverlay", true)
    var motionOnAod by boolean("motionOnAod", true)
    /** Motion lyrics' dark scrim, as a share of ivLyrics' own: 0 none, 100 as it is. */
    var motionShade by int("motionShade", 35, 0..100)
    /** Spicy's lyrics, word by word with their glow, under the motion lyrics instead of only its interlude dots. */
    var motionMerge by boolean("motionMerge", false)
    /** Motion lyrics' look ([com.tx24.spicyplayer.ivlyrics.MotionTheme]); Auto picks one by the song's genre. */
    var motionTheme by enum("motionTheme", com.tx24.spicyplayer.ivlyrics.MotionTheme.Auto)
    /** How much motion lyrics move ([com.tx24.spicyplayer.ivlyrics.MotionComfort], read by every surface). */
    var motionIntensity by enum(com.tx24.spicyplayer.ivlyrics.MotionComfort.INTENSITY, com.tx24.spicyplayer.ivlyrics.MotionIntensity.Normal)
    /** How far motion lyrics' camera turns. */
    var motionRotation by enum(com.tx24.spicyplayer.ivlyrics.MotionComfort.ROTATION, com.tx24.spicyplayer.ivlyrics.MotionRotation.Full)
    /** Motion lyrics without flashes or flicker. */
    var motionSafe by boolean(com.tx24.spicyplayer.ivlyrics.MotionComfort.SAFE, false)
    /** Line-timed songs light word by word on made-up word timing ([com.tx24.spicyplayer.lyrics.spicy.models.GeneratedWordTiming]). */
    var wordByWord by boolean("wordByWord", true)
    /** ivLyrics' vinyl player over the lyrics screen ([com.tx24.spicyplayer.ivlyrics.VinylMode]). */
    var vinylMode by boolean("vinylMode", false)
    /** The song's music video from ivLyrics behind the lyrics, over the picked background ([com.tx24.spicyplayer.ivlyrics.MusicVideoBackground]). */
    var musicVideoBackground by boolean("musicVideoBackground", false)
    /** ivLyrics' furigana as the reading of Japanese lines, in place of romaji. */
    var furigana by boolean("furigana", false)
    var originalWordMotion by boolean("originalWordMotion", false)
    /**
     * The lyric text size against the screen's default, in percent, held apart for portrait and
     * landscape. Both start from the size picked before they were split.
     */
    var lyricsSizePortrait by int("lyricsSizePortrait", legacyLyricsSize(), LYRICS_SIZE_RANGE)
    var lyricsSizeLandscape by int("lyricsSizeLandscape", legacyLyricsSize(), LYRICS_SIZE_RANGE)
    /** The lyrics' size in percent, for the way the screen is turned. */
    fun lyricsSize(landscape: Boolean): Int = if (landscape) lyricsSizeLandscape else lyricsSizePortrait
    fun setLyricsSize(landscape: Boolean, percent: Int) {
        if (landscape) lyricsSizeLandscape = percent else lyricsSizePortrait = percent
    }
    /** The lyrics' size as a scale, for the way the screen is turned. */
    fun lyricsScale(landscape: Boolean): Float = lyricsSize(landscape) / 100f
    /** Sets both sizes to [preset]'s, as the intro's one choice does. */
    fun setLyricsSize(preset: LyricsSize) {
        lyricsSizePortrait = preset.percent
        lyricsSizeLandscape = preset.percent
    }
    private fun legacyLyricsSize(): Int =
        runCatching { LyricsSize.valueOf(prefs.getString("lyricsSize", null)!!).percent }.getOrDefault(100)
    /** Carries over the old "Use System Font" switch. */
    var lyricsFont by enum("lyricsFont", if (read { prefs.getBoolean("systemFont", false) } == true) LyricsFont.System else LyricsFont.Default)
    /** The picked font's file in the app's storage (`LyricsFontFile`), and the name it came with. */
    var customFontFile by string("customFontFile", "")
    var customFontName by string("customFontName", "")
    /** The font gallery's font in use ([FontGallery]), for [LyricsFont.Gallery]. */
    var galleryFont by string("galleryFont", "")
    /** How heavy the lead lines are drawn. */
    var lyricsWeight by enum("lyricsWeight", LyricsWeight.Bold)
    /** The gap between lines, in percent of the usual one. */
    var lineSpacing by int("lineSpacing", 100, 50..250)
    /** Lines sit in the middle of the screen instead of at its edge (a duet keeps its sides). */
    var lyricsCentered by boolean("lyricsCentered", false)
    /** How bright the lines not being sung are, in percent of their usual brightness. */
    var otherLinesBrightness by int("otherLinesBrightness", 100, 40..190)
    /** How the words are written wherever lyrics show ([LyricsWording]). */
    var letterCase by enum(PREF_LETTER_CASE, LetterCase.AsWritten)
    var strongWords by enum(PREF_STRONG_WORDS, StrongWords.Shown)
    /** More words to hide with [strongWords], as the user wrote them. */
    var hiddenWords by string(PREF_HIDDEN_WORDS, "")
    var tidyLineEnds by boolean(PREF_TIDY_ENDS, false)
    val wording: LyricsWording get() = LyricsWording(letterCase, strongWords, hiddenWords, tidyLineEnds)
    /** The time left beside the dots of a long instrumental break. */
    var breakCountdown by boolean("breakCountdown", false)
    /** [com.tx24.spicyplayer.overlay.OverlayColor.Custom]'s colour, as `#RRGGBB`. */
    var customLyricsColor by string("customLyricsColor", "#FFFFFF")
    /** What holding a line of the lyrics does; whoever had set the switch this used to be keeps what they chose. */
    var holdLine by enum(
        "holdLine",
        read { if (prefs.contains("holdToCopy")) prefs.getBoolean("holdToCopy", true) else null }
            .let { copies -> if (copies == null) HoldLine.Menu else if (copies) HoldLine.Copy else HoldLine.Nothing },
    )
    /** Tapping a line takes the song there. */
    var tapToSeek by boolean("tapToSeek", true)
    /** Double-tapping the lyrics' left or right half skips back or ahead by [skipSeconds]. */
    var doubleTapSeek by boolean("doubleTapSeek", false)
    /** Two fingers on the lyrics change their size. */
    var pinchToResize by boolean("pinchToResize", true)
    /** Skip back and Skip ahead beside the play button. */
    var skipButtons by boolean("skipButtons", false)
    /** How far the skip buttons, a double tap and the arrow keys go. */
    var skipSeconds by int("skipSeconds", 10, 1..120)
    /** The timeline counts down the time left instead of giving the song's length. */
    var timeLeft by boolean("timeLeft", false)
    /** The media volume in quick settings. */
    var quickVolume by boolean("quickVolume", true)
    /** How much the background is darkened, in percent. */
    var backgroundDim by int("backgroundDim", 0, 0..80)
    /** [BackgroundType.Photo]'s picture, a file in the app's storage ([BackgroundPhoto]). */
    var backgroundPhoto by string("backgroundPhoto", "")
    /** Counts what plays, on this phone only ([com.tx24.spicyplayer.stats.ListeningTracker]). */
    var listeningStats by boolean("listeningStats", false)
    var showScrollToActive by boolean("showScrollToActive", true)
    var pinnedFooter by enum("pinnedFooter", PinnedFooterMode.Off)
    /** A credit's profile opens in the browser (after asking) rather than in a pop-up. */
    var profilesInBrowser by boolean("profilesInBrowser", false)
    var duetLinePadding by boolean("duetLinePadding", true)
    /** A song ending on a duet line sung from the right has its credits there too. */
    var creditsFollowLastLine by boolean("creditsFollowLastLine", false)
    var refinedCredits by boolean("refinedCredits", true)
    var nextUpCard by boolean("nextUpCard", true)
    /** "Translation from" and "Romanization from" in the credits. */
    var textCredits by boolean("textCredits", true)
    var backgroundPop by boolean("backgroundPop", false)
    var keepOverlappingLines by boolean("keepOverlappingLines", true)
    var syllableMerge by enum("syllableMerge", SyllableMerge.Off)
    /** A merged held word's letters keep each syllable's own pace. */
    var syllablePace by boolean("syllablePace", false)

    var scrollLeadEnabled by boolean("scrollLeadEnabled", false)
    var scrollLeadMs by int("scrollLeadMs", 250, 0..800)
    var smoothScrolling by boolean("smoothScrolling", false)
    /**
     * Unsynced lyrics scroll through with the song, top to bottom. It was an on/off switch
     * (`staticAutoScroll`): until the choice is saved, on reads as [StaticAutoScroll.Basic].
     */
    var staticAutoScroll by setting(
        "staticAutoScrollMode", String::class,
        {
            runCatching { enumValueOf<StaticAutoScroll>(prefs.getString("staticAutoScrollMode", null)!!) }.getOrNull()
                ?: if (read { prefs.getBoolean("staticAutoScroll", true) } == false) StaticAutoScroll.Off else StaticAutoScroll.Basic
        },
    ) { prefs.edit().putString("staticAutoScrollMode", it.name).apply() }
    var seekFadeCompensation by boolean("seekFadeCompensation", true)

    var distanceBlur by boolean("distanceBlur", true)
    var glow by boolean("glow", true)
    /** How strong the glow is, in percent: 100 is the desktop amount. The lyrics screen and wallpaper. */
    var glowStrength by int("glowStrength", 100, 50..300)
    /** The days the listening stats show, and what puts a song on top there. */
    internal var statsPeriod by enum("statsPeriod", StatsPeriod.Month)
    var statsRank by enum("statsRank", ListeningLog.Rank.Time)
    /** How the last card of lyrics shared looked, for the next one. */
    var cardLook by enum("cardLook", CardLook.Blur)
    var cardShape by enum("cardShape", CardShape.Post)
    var cardCentered by boolean("cardCentered", false)
    /** The lines' translation under them on a card, where they have one. */
    var cardTranslation by boolean("cardTranslation", false)
    /** The lyrics' own font on a card, when it isn't the default. */
    var cardOwnFont by boolean("cardOwnFont", true)
    var cardSigned by boolean("cardSigned", true)
    /** The Share lyrics button among the floating buttons (or under More). */
    var shareButton by boolean("shareButton", true)
    /** The sleep timer's button among the floating buttons (or under More). */
    var sleepTimerButton by boolean("sleepTimerButton", true)
    /** The sleep timer's own length, in minutes, as last picked. */
    var sleepMinutes by int("sleepMinutes", 120, SLEEP_MINUTES)
    /** How long the music fades out before the sleep timer pauses it, in seconds; 0 for no fade. */
    var sleepFade by int(SleepTimerService.PREF_FADE, SleepTimerService.DEFAULT_FADE_S, 0..600)
    /** The song playing as the sleep timer runs out may still end. */
    var sleepFinishSong by boolean(SleepTimerService.PREF_FINISH_SONG, false)
    /** The Find in lyrics button among the floating buttons (or under More). */
    var findButton by boolean("findButton", true)
    /** The button that jumps to the next chorus, found in the lyrics ([com.tx24.spicyplayer.lyrics.ChorusFinder]). */
    var chorusButton by boolean("chorusButton", true)
    /** Laying the phone on its screen pauses the music; turning it over plays it again ([com.tx24.spicyplayer.power.FlipToPause]). */
    var flipToPause by boolean("flipToPause", false)
    /** The lyrics' colour on the lyrics screen, the live wallpaper and the always-on display. */
    internal var lyricsColor by enum("lyricsColor", com.tx24.spicyplayer.overlay.OverlayColor.White)
    /** Drops the costliest effects: the moving background, animated cover, glass blur, and lyric blur and glow. */
    var lowPerformance by boolean("lowPerformance", false)
    /** The playback buttons, the queue and pop-ups animate; off in [lowPerformance] too. */
    var uiAnimations by boolean("uiAnimations", true)
    /** Dragging a settings slider clears the rest of the settings away, so the change shows on the lyrics. */
    var peekWhileAdjusting by boolean("peekWhileAdjusting", true)

    /** Carries over the old Default/Legacy switch. */
    var backgroundType by enum(
        "backgroundType",
        if (read { prefs.getBoolean("legacyBackground", false) } == true) BackgroundType.Legacy else BackgroundType.Default,
    )
    /** How much the still image backgrounds ([BackgroundType.image]) are blurred, in dp. */
    var backgroundBlur by int("backgroundBlur", 0, 0..MAX_BACKGROUND_BLUR)
    /** The moving cover's (Default) blur strength, in percent. */
    var dynamicBackgroundBlur by int("dynamicBackgroundBlur", DEFAULT_DYNAMIC_BLUR, 0..100)
    /** The Legacy background's blur, in dp. */
    var legacyBackgroundBlur by int("legacyBackgroundBlur", LEGACY_BLUR_DP, 0..MAX_BACKGROUND_BLUR)
    /** How fast the background moves, how strong its colours are and how far they swirl, in percent of how it comes. */
    var backgroundSpeed by int("backgroundSpeed", 100, 25..300)
    var backgroundColours by int("backgroundColours", 100, 0..200)
    var backgroundSwirl by int("backgroundSwirl", 100, 0..200)
    val backgroundFeel: BackgroundFeel get() = BackgroundFeel(backgroundSpeed / 100f, backgroundColours / 100f, backgroundSwirl / 100f)

    /** [BackgroundType.Custom]'s colour, as `#RRGGBB`. */
    var backgroundColor by string("backgroundColor", "#000000")
    /** [backgroundColor] as an opaque ARGB colour, black if it doesn't read. */
    val backgroundColorArgb: Int get() = parseHexColor(backgroundColor) ?: 0xFF000000.toInt()

    /** The blur [SpicySessionBackground] takes for [type]: percent for Default, dp for the rest. */
    fun backgroundBlurFor(type: BackgroundType): Int = when (type) {
        BackgroundType.Default -> dynamicBackgroundBlur
        BackgroundType.Legacy -> legacyBackgroundBlur
        else -> backgroundBlur
    }
    /** The moving background speeds up and slows down with the song's tempo, loudness and beats. */
    var beatReactiveBackground by boolean("beatReactiveBackground", true)
    /** Holds the moving backgrounds (Default, Legacy) still. */
    var staticBackground by boolean("staticBackground", false)
    var releaseYearPosition by enum("releaseYearPosition", ReleaseYearPosition.Off)
    var expandWithoutLyrics by boolean("expandWithoutLyrics", false)
    /** Landscape: the timeline sits under the cover, above the song, rather than with the controls on it. */
    var timelineOutsideCover by boolean("timelineOutsideCover", true)
    /** The record's looping Apple Music cover in place of the still one, where it has one. */
    var animatedCover by boolean("animatedCover", true)
    /**
     * Landscape, beside the lyrics: what may fill its side of the screen, with the song docked
     * along its bottom. A song gets the first one it has; nothing picked is no stage. Unset, it
     * follows the `coverStage` switch it replaced, if that was ever flipped, else [StageArt.DEFAULT].
     */
    var stageArt by setting("stageArts", String::class, {
        read { prefs.getString("stageArts", null) }?.let(StageArt::parse)
            ?: when (read { prefs.getBoolean("coverStage", true) }.takeIf { prefs.contains("coverStage") }) {
                true -> StageArt.COVER_STAGE_ON
                false -> emptySet()
                null -> StageArt.DEFAULT
            }
    }) { prefs.edit().putString("stageArts", StageArt.store(it)).apply() }
    /** Where the song has a Spotify Canvas, the background is that Canvas, blurred, over [backgroundType]. */
    var canvasBackground by boolean("canvasBackground", false)
    /** How blurred the Canvas background is, in percent: 100 is the soft glow, 0 the video itself. */
    var canvasBlur by int("canvasBlur", 100, 0..100)
    /**
     * Portrait, while the big cover is open: what takes its place. A Canvas fills the screen; the
     * animated or still cover spreads edge to edge and melts into the background. A song gets the
     * first one it has; nothing picked is the big cover as it is. Unset, it follows the
     * `bigCoverCanvas` switch it replaced, if that was ever flipped off, else [StageArt.DEFAULT].
     */
    var bigCoverArt by setting("bigCoverArts", String::class, {
        read { prefs.getString("bigCoverArts", null) }?.let(StageArt::parse)
            ?: if (prefs.contains("bigCoverCanvas") && read { prefs.getBoolean("bigCoverCanvas", true) } == false) emptySet()
            else StageArt.DEFAULT
    }) { prefs.edit().putString("bigCoverArts", StageArt.store(it)).apply() }
    /** The big cover shows a song's animated cover before its Canvas, which fills in for songs without one. */
    var bigCoverAnimatedFirst by boolean("bigCoverAnimatedFirst", false)
    /** While the stage or the big cover shows a Canvas, the background is that Canvas, blurred. */
    var canvasBackdrop by boolean("canvasBackdrop", true)
    /** The loops that hold their frame while the music is paused; both kinds by default. */
    var pauseWithMusic by setting("pauseWithMusic", String::class, {
        read { prefs.getString("pauseWithMusic", null) }?.let(LoopKind::parse) ?: LoopKind.entries.toSet()
    }) { prefs.edit().putString("pauseWithMusic", LoopKind.store(it)).apply() }
    /** Cover Art background: the record's looping Apple Music cover in place of the still one. */
    var animatedBackground by boolean("animatedBackground", false)
    /**
     * Background changes crossfade in place (the type too), image backgrounds keep their edges, and
     * Cover Colors uses the cover's two deepest shades.
     */
    var refinedBackground by boolean("refinedBackground", true)
    /** Default background: follows the record's animated cover while the header plays one ([animatedCover]). */
    var backgroundFollowsMotion by boolean("backgroundFollowsMotion", true)

    var keepScreenOn by boolean("keepScreenOn", true)
    /** Keep the screen on only while the phone is charging; on battery it times out as usual. */
    var keepScreenOnOnlyCharging by boolean("keepScreenOnOnlyCharging", false)
    /** The lyrics screen shows over the lock screen; anything opened over the lyrics asks to unlock first. */
    var showOverLockScreen by boolean("showOverLockScreen", false)
    /** Left untouched while the music plays, the lyrics screen dims to the lyrics alone on black. */
    var ambientMode by boolean("ambientMode", false)
    /** How long the lyrics screen waits after the last touch before [ambientMode] dims it. */
    var ambientDelay by enum("ambientDelay", AmbientDelay.Default)
    /** The lyrics screen as the always-on display: it stays on over the lock screen and dims to the lyrics at the lowest brightness, with or without [ambientMode], playing or paused. */
    var ambientAsAod by boolean("ambientAsAod", false)
    /** The always-on display's brightness follows the light sensor ([com.tx24.spicyplayer.aod.AodBrightness]). */
    var aodAutoBrightness by boolean("aodAutoBrightness", true)
    /** Its brightness without the sensor, 0 (darker than the screen's lowest) to 100. */
    var aodLevel by int("aodLevel", 15, 0..100)
    /** With the sensor, brighter or dimmer than it would choose. */
    var aodBrightnessBias by int("aodBrightnessBias", 0, -40..40)
    /** How its clock looks, and its size in percent. */
    var aodClockStyle by enum("aodClockStyle", AodClockStyle.Light)
    var aodClockSize by int("aodClockSize", 100, 60..160)
    /** On a Pixel, holding the fingerprint sensor leaves it for the lock screen to unlock. */
    var aodFingerprintUnlock by boolean("aodFingerprintUnlock", true)
    /** A button with the always-on display's controls that adds the song to the Spotify playlist playing ([com.tx24.spicyplayer.spotify.SpotifyPlaylist]). */
    var aodPlaylistButton by boolean("aodPlaylistButton", true)
    /** Follows what the signed-in Spotify account plays when Spotify's app here isn't playing ([com.tx24.spicyplayer.spotify.SpotifyConnectSession]). */
    var followSpotifyAccount by boolean("followSpotifyAccount", true)
    /** Music Assistant's Spotify songs play through the account signed in here ([com.tx24.spicyplayer.spotify.SpotifyPlayRoute]). */
    var maSpotifyRoute by boolean("maSpotifyRoute", true)
    /** The Music Assistant button among the lyrics screen's controls. */
    var musicAssistantButton by boolean("musicAssistantButton", true)
    /** The notification list shows only each app until the phone is unlocked (face unlock, say). */
    var aodHideNotificationText by boolean("aodHideNotificationText", true)
    /** A notification coming in on the always-on display: light round the edge and a pill with its app. */
    var aodArrivalAnimation by boolean("aodArrivalAnimation", true)
    /** The live wallpaper's animation as the phone unlocks; off by default. */
    var wallpaperUnlockAnimation by enum("wallpaperUnlockAnimation", UnlockAnimation.Off)
    /** The screen edge visualizer ([com.tx24.spicyplayer.edge.EdgeVisualizer]), on the live wallpaper and on the always-on display. */
    var wallpaperEdge by boolean("wallpaperEdge", false)
    var aodEdge by boolean("aodEdge", false)
    /** The same light over every app, for any sound the phone plays ([com.tx24.spicyplayer.edge.EdgeEverywhere]). */
    var edgeEverywhere by boolean("edgeEverywhere", false)
    var edgeStyle by enum("edgeStyle", com.tx24.spicyplayer.edge.EdgeStyle.Fade)
    var edgeColor by enum("edgeColor", com.tx24.spicyplayer.edge.EdgeColor.Cover)
    /** Its line's thickness, how far in it swells and its gap from the edge, in dp. */
    var edgeThickness by int("edgeThickness", 4, EDGE_THICKNESS)
    var edgeReach by int("edgeReach", 24, EDGE_REACH)
    /** How much later the lyrics for music nearby run than it's heard, in ms. */
    var nearbyNudge by int(NearbyService.PREF_NUDGE, 0, NEARBY_NUDGE)
    /** Ask the phone's own recognizer for the song nearby, where Shizuku allows it. */
    var nearbyAsk by boolean(NearbyService.PREF_ASK, true)
    /** Lists the songs heard nearby ([com.tx24.spicyplayer.nearby.HeardSongs]). */
    var nearbyKeep by boolean(NearbyService.PREF_KEEP, true)
    /** How long the listening goes on without music, and how often it checks that the lyrics are in time. */
    internal var nearbyStop by enum(NearbyStop.PREF, NearbyStop.HalfHour)
    internal var nearbyCheck by enum(NearbyCheck.PREF, NearbyCheck.Usual)
    var edgeInset by int("edgeInset", 0, EDGE_INSET)
    /** The glow round it, its brightness and how strongly it moves, in percent. */
    var edgeGlow by int("edgeGlow", 100, EDGE_GLOW)
    var edgeBrightness by int("edgeBrightness", 100, EDGE_BRIGHTNESS)
    var edgeStrength by int("edgeStrength", 100, EDGE_STRENGTH)
    /** Its corners follow the phone's; else they are [edgeCorner] dp round. */
    var edgeAutoCorners by boolean("edgeAutoCorners", true)
    var edgeCorner by int("edgeCorner", 36, EDGE_CORNER)
    var edgeCameraRing by boolean("edgeCameraRing", false)
    var edgeSides by enum("edgeSides", com.tx24.spicyplayer.edge.EdgeSides.All)
    /** How slowly its swells settle and how fast its colours drift, in percent of the usual. */
    var edgeSoftness by int("edgeSoftness", 100, EDGE_SOFTNESS)
    var edgeDrift by int("edgeDrift", 100, EDGE_DRIFT)
    /** The colour of [com.tx24.spicyplayer.edge.EdgeColor.Own], as `#RRGGBB`. */
    var edgeOwnColor by string("edgeOwnColor", "#FF4FA3")
    /** The most frames a second it draws over every app. */
    var edgeFrames by enum("edgeFrames", FrameLimit.Usual)
    /** It moves to the sound playing where Android shares it; else to the lyrics' timing. */
    var edgeSound by boolean("edgeSound", true)

    /** Whose sound it follows, and how much later the laptop's shows, in ms (its Bluetooth speakers play late). */
    var edgeSource by enum(com.tx24.spicyplayer.edge.EdgeSource.PREF, com.tx24.spicyplayer.edge.EdgeSource.Phone)
    var edgeLaptopDelay by int(com.tx24.spicyplayer.edge.EdgeSource.PREF_DELAY, 0, EDGE_LAPTOP_DELAY)

    /** The screen edge visualizer's look, as set. */
    fun edgeLook() = com.tx24.spicyplayer.edge.EdgeLook(
        style = edgeStyle,
        color = edgeColor,
        thickness = edgeThickness.toFloat(),
        glow = edgeGlow / 100f,
        reach = edgeReach.toFloat(),
        inset = edgeInset.toFloat(),
        brightness = edgeBrightness / 100f,
        strength = edgeStrength / 100f,
        corner = if (edgeAutoCorners) null else edgeCorner.toFloat(),
        cameraRing = edgeCameraRing,
        sound = edgeSound,
        sides = edgeSides,
        softness = edgeSoftness / 100f,
        drift = edgeDrift / 100f,
        own = parseHexColor(edgeOwnColor) ?: 0xFFFFFFFF.toInt(),
    )

    /** The song's Canvas behind the always-on display, blurred and darkened. */
    var aodCanvas by boolean("aodCanvas", false)
    /** Play/pause, previous and next on the always-on display. */
    var aodControls by boolean("aodControls", false)
    /** How the always-on display is laid out: the classic clock, or the lyrics screen's player. */
    var aodStyle by enum("aodStyle", AodStyle.Classic)
    /** Weather where the phone is, from Open-Meteo ([com.tx24.spicyplayer.aod.AodWeather]); needs rough location. */
    var aodWeather by boolean("aodWeather", false)
    var aodWeatherUnit by enum("aodWeatherUnit", TemperatureUnit.Auto)
    /** The next alarm within a day. */
    var aodAlarm by boolean("aodAlarm", true)
    var aodBattery by boolean("aodBattery", true)
    /** The icons of the apps with notifications waiting ([com.tx24.spicyplayer.aod.AodNotifications]). */
    var aodNotifications by boolean("aodNotifications", true)
    /** Silent, vibrate or Do Not Disturb, when on. */
    var aodRinger by boolean("aodRinger", true)
    /** The song's progress bar and times on the always-on display. */
    var aodProgress by boolean("aodProgress", true)
    /** It takes two taps in a row to leave it, so a brush in a pocket doesn't. */
    var aodDoubleTap by boolean("aodDoubleTap", false)
    /** It only comes up while the phone is charging. */
    var aodOnlyCharging by boolean("aodOnlyCharging", false)
    /** It comes up only with music, for this many minutes at a time (0: no end), and stays off in the night ([AodHours]). */
    var aodOnlyMusic by boolean(AodHours.PREF_ONLY_MUSIC, false)
    var aodOffAfter by int(AodHours.PREF_OFF_AFTER, 0, 0..AodHours.OFF_AFTER.last())
    var aodNightOff by boolean(AodHours.PREF_NIGHT, false)
    var aodNightFrom by int(AodHours.PREF_NIGHT_FROM, AodHours.NIGHT_FROM, 0 until AodHours.DAY_MINUTES)
    var aodNightUntil by int(AodHours.PREF_NIGHT_UNTIL, AodHours.NIGHT_UNTIL, 0 until AodHours.DAY_MINUTES)
    /** The always-on display stays off in a pocket, face down, or flat on its back ([com.tx24.spicyplayer.power.Posture]). */
    var aodHideInPocket by boolean("aodHideInPocket", true)
    var aodHideFaceDown by boolean("aodHideFaceDown", true)
    var aodHideOnBack by boolean("aodHideOnBack", false)
    /** No music haptics while the phone lies on its screen. */
    var hapticsQuietFaceDown by boolean("hapticsQuietFaceDown", true)
    /** Which of the phone's bars stay on screen. */
    var systemBars by enum(SystemBarsMode.PREF, SystemBarsMode.HideBoth)
    /** Leaving the app with a song playing shrinks the lyrics into a small floating window. */
    var autoPip by boolean("autoPip", true)
    /** The floating window's shape; [pipCustomRatio] for [PipShape.Custom]. */
    var pipShape by enum("pipShape", PipShape.Wide)
    /** A custom window's width over its height, times 100 (Android allows 1:2.39 to 2.39:1). */
    var pipCustomRatio by int("pipCustomRatio", 100, PIP_RATIO_RANGE)
    /** The floating window shows the lyrics; off, it shows the song's cover, title and artist. */
    var pipShowLyrics by boolean("pipShowLyrics", true)
    /** The song bar (title, artist, timeline) along the bottom of a square or tall window. */
    var pipDock by boolean("pipDock", true)
    /** The floating window's line being sung sits at its top instead of its middle, with no lines above it. */
    var pipLineAtTop by boolean("pipLineAtTop", false)
    /** Which delays quick settings shows; the song's and the output's by default, as before the player's. */
    var quickDelays by setting("quickDelays", String::class, {
        read { prefs.getString("quickDelays", null) }?.let(DelayKind::parse) ?: setOf(DelayKind.Song, DelayKind.Output)
    }) { prefs.edit().putString("quickDelays", DelayKind.store(it)).apply() }
    /** A small cover beside the title in a square or tall window's song bar. */
    var pipDockCover by boolean("pipDockCover", true)
    /** What the floating window shows for a song without lyrics. */
    var pipWithoutLyrics by enum("pipWithoutLyrics", PipWithoutLyrics.Message)
    /**
     * The floating window's lyric text size, in percent, on top of its own fit to the window. Held
     * apart from the full screen's, so big lyrics there don't leave one word per row in the window.
     */
    var pipLyricsSize by int("pipLyricsSize", 100, LYRICS_SIZE_RANGE)

    /** The floating window's width over its height. */
    val pipAspect: Float
        get() = if (pipShape == PipShape.Custom) pipCustomRatio / 100f else pipShape.width.toFloat() / pipShape.height

    /** The floating button that turns the screen to landscape, rotation lock or not. */
    var rotateButton by boolean("rotateButton", true)
    /**
     * A floating button that shrinks the lyrics into that window by hand. Off by default where
     * Android 12+ enters the window on its own; before that the button is the easy way in.
     */
    var pipButton by boolean("pipButton", Build.VERSION.SDK_INT < Build.VERSION_CODES.S)
    /** No song header: the lyrics fill the page and scroll with the active line near the centre. */
    var hideHeader by boolean("hideHeader", false)
    var headerSize by enum("headerSize", HeaderSize.Large)
    /** Which side the now-playing panel sits on in landscape; the floating swap button, not a settings row. */
    var panelSide by enum("panelSide", PanelSide.Left)
    /**
     * The screen's full refresh rate (90/120 Hz) instead of 60 Hz. On by default in Plus: on a
     * 120 Hz screen the lyrics at 60 Hz look choppy beside everything else on the phone. Costs
     * some battery; the battery saver can cap it ([com.tx24.spicyplayer.power.SaverRule.HighRefreshRate]).
     */
    var highRefreshRate by boolean("highRefreshRate", true)
    var autoHideControls by boolean("autoHideControls", true)
    var controlsHideDelay by enum("controlsHideDelay", ControlsHideDelay.Default)
    /** The controls fade while paused too, not only while playing. */
    var hideControlsWhilePaused by boolean("hideControlsWhilePaused", false)
    /** Ticks and clicks on buttons, toggles, sliders and gestures (they also follow the system's touch-feedback setting). */
    var touchHaptics by boolean("touchHaptics", true)
    /** Vibrates along with the song's beats while the lyrics are on screen. */
    var musicHaptics by boolean("musicHaptics", false)
    /** How strong the music haptics are, in percent of their own strength (25..200; over 100 layers heavier vibrations on). */
    var musicHapticsStrength by int("musicHapticsStrength", 100, 25..200)
    var musicHapticsStyle by enum("musicHapticsStyle", MusicHapticsStyle.Drums)
    /** The music haptics keep vibrating once the app is not in front (a foreground service). */
    var backgroundMusicHaptics by boolean("backgroundMusicHaptics", true)
    /** Haptics to the phone's own sound while Spotify isn't playing (a film, a video) ([com.tx24.spicyplayer.haptics.LiveHapticsService]). */
    var liveHapticsDevice by boolean("liveHapticsDevice", false)
    /** Haptics to the microphone: music from someone else's device. */
    var liveHapticsMic by boolean("liveHapticsMic", false)
    var liveHapticsSensitivity by int("liveHapticsSensitivity", 50, 0..100)
    /** HapticBeat's style: which pulses fire (Bass, Beat, Drums, Full mix, Apple-style, ...). */
    var hapticBeatMode by enum("hapticBeatMode", HapticBeatMode.Full)
    /** HapticBeat's engine: how a pulse is rendered on the motor. */
    var hapticBeatEngine by enum("hapticBeatEngine", HapticBeatEngine.Auto)
    /** HapticBeat's timing: which streams the haptics come from (analysis, lyrics, or fused). */
    var hapticBeatTiming by enum("hapticBeatTiming", HapticBeatTiming.Auto)
    /** HapticBeat's detection: how the score's pulses are gated and fused. */
    var hapticBeatDetection by enum("hapticBeatDetection", HapticBeatDetection.Auto)
    /** HapticBeat's sensitivity, 0..100: higher lets quieter pulses through. */
    var hapticBeatSensitivity by int("hapticBeatSensitivity", 50, 0..100)
    /** HapticBeat's sync offset, in ms: fires the haptics this much earlier, against report and motor delay. */
    var hapticBeatRemoteOffset by int("hapticBeatRemoteOffset", 150, -600..600)
    /** HapticBeat's vocals-only: in Apple-style, only lyric and word pulses fire. */
    var hapticBeatVocalsOnly by boolean("hapticBeatVocalsOnly", false)
    /** Haptics heard from the song's own audio (`HeardAudioStore`), and whether over mobile data. */
    var hapticsFromAudio by boolean("hapticsFromAudio", false)
    var hapticsFromAudioOnData by boolean("hapticsFromAudioOnData", true)
    /** How much of the music is felt between the hits, 0..100 ([com.tx24.spicyplayer.haptics.HapticBeatOptions.texture]). */
    var hapticBeatTexture by int("hapticBeatTexture", 50, 0..100)
    /** The live wallpaper draws the word-synced lyrics over the moving picture. */
    var wallpaperShowLyrics by boolean("wallpaperShowLyrics", true)
    /** The wallpaper's cover: its size, or hidden. */
    var wallpaperCover by enum("wallpaperCover", WallpaperCover.Large)
    /** The wallpaper's lyric text size, in percent of the lyrics screen's. */
    var wallpaperLyricsSize by int("wallpaperLyricsSize", 100, 60..160)
    /** How dark the veil over the wallpaper's picture is, in percent of the usual one. */
    var wallpaperDim by int("wallpaperDim", 100, 0..200)
    /** The most frames a second the wallpaper draws, whatever moves on it. */
    var wallpaperFrames by enum(com.tx24.spicyplayer.wallpaper.PowerSaving.PREF_FRAMES, FrameLimit.Usual)
    /** When the wallpaper saves power, and what it cuts then. */
    internal var wallpaperPowerSaving by enum("wallpaperPowerSaving", com.tx24.spicyplayer.wallpaper.PowerSaving.BatterySaver)
    var wallpaperSaveNoCanvas by boolean("wallpaperSaveNoCanvas", true)
    var wallpaperSaveNoAnimatedCover by boolean("wallpaperSaveNoAnimatedCover", true)
    var wallpaperSaveNoEdge by boolean("wallpaperSaveNoEdge", true)
    var wallpaperSaveFrames by boolean(com.tx24.spicyplayer.wallpaper.PowerSaving.PREF_FEWER_FRAMES, true)
    var wallpaperSaveSimpler by boolean("wallpaperSaveSimpler", true)
    var wallpaperSaveLineByLine by boolean("wallpaperSaveLineByLine", false)
    var wallpaperSaveStopAll by boolean("wallpaperSaveStopAll", false)
    var wallpaperSaveNoHaptics by boolean("wallpaperSaveNoHaptics", false)
    /** What the phone's battery saver turns off while it's on ([com.tx24.spicyplayer.power.SaverRule]). */
    var saverStopsAlwaysOn by boolean("saverStopsAlwaysOn", true)
    var saverStopsOverlay by boolean("saverStopsOverlay", true)
    var saverStopsEdgeEverywhere by boolean("saverStopsEdgeEverywhere", true)
    var saverStopsNotification by boolean("saverStopsNotification", true)
    var saverStopsBackgroundHaptics by boolean("saverStopsBackgroundHaptics", true)
    var saverStopsKeepScreenOn by boolean("saverStopsKeepScreenOn", true)
    var saverStopsHighRefreshRate by boolean("saverStopsHighRefreshRate", true)
    var saverLowPerformance by boolean("saverLowPerformance", false)
    var saverStopsListening by boolean("saverStopsListening", true)
    var saverStopsHeardAudio by boolean("saverStopsHeardAudio", true)
    var saverStopsFetchAhead by boolean("saverStopsFetchAhead", true)
    /** Fewer frames while the phone is hot ([com.tx24.spicyplayer.power.PhoneHeat]). */
    var easeOffWhenHot by boolean(com.tx24.spicyplayer.power.PhoneHeat.PREF, true)
    /** Save battery all the time, or below this battery level (%) while not charging (0: never). */
    var saverAlways by boolean(com.tx24.spicyplayer.haptics.PREF_SAVER_ALWAYS, false)
    var saverBelowPercent by int(com.tx24.spicyplayer.haptics.PREF_SAVER_BELOW, 0, 0..50)
    /** Hears the phone's playback to place the lyrics ([com.tx24.spicyplayer.playback.ListeningSync]); needs record-audio. */
    var listeningSync by boolean("listeningSync", false)
    /** Spotify's Automix: resync a moment into each new song ([com.tx24.spicyplayer.playback.AutomixResync]). */
    var resyncAfterSongChange by boolean("resyncAfterSongChange", true)
    /** The last song's lyrics fade into the next one's on a song change, instead of vanishing. */
    var lyricsSongTransition by boolean("lyricsSongTransition", true)
    /** When the last song ran into the next one, its lyrics stay until the new one's first line. */
    var lyricsHoldUntilFirstLine by boolean("lyricsHoldUntilFirstLine", true)
    /** The line being sung in an ongoing notification, for islands and Live Updates. */
    var lyricsNotification by boolean("lyricsNotification", false)
    /** The lyrics floating over other apps while music plays. */
    var lyricsOverlay by boolean("overlayLyrics", false)
    var overlayHideWhenPaused by boolean("overlayHideWhenPaused", true)
    var overlayLocked by boolean("overlayLocked", false)
    var overlayClickThrough by boolean("overlayClickThrough", false)
    /** What a tap on the overlay does, two of them, and a swipe while it's locked in place. */
    internal var overlayTap by enum("overlayTap", com.tx24.spicyplayer.overlay.OverlayTap.Nothing)
    internal var overlayDoubleTap by enum("overlayDoubleTap", com.tx24.spicyplayer.overlay.OverlayTap.Nothing)
    var overlaySwipe by boolean("overlaySwipe", false)
    var overlayBackdrop by boolean("overlayBackdrop", true)
    /** The panel behind the lyrics in a deep shade of the song's colour instead of black, and how round it is, in dp. */
    var overlayBackdropCover by boolean("overlayBackdropCover", false)
    var overlayCorners by int("overlayCorners", 24, OVERLAY_CORNERS)
    internal var overlaySize by enum("overlaySize", com.tx24.spicyplayer.overlay.OverlaySize.Medium)
    var overlayWidth by int("overlayWidth", 94, 45..100)
    internal var overlayStyle by enum("overlayStyle", com.tx24.spicyplayer.overlay.OverlayStyle.Full)
    /** The status bar style's text size, in percent of the usual. */
    var overlayBarSize by int("overlayBarSize", 100, BAR_SIZES)
    /** Which side of the camera the status bar lyrics take. */
    internal var overlayBarSide by enum("overlayBarSide", com.tx24.spicyplayer.overlay.BarSide.Both)
    /** How far in from the screen's left edge the status bar lyrics start, and how far short of the right one they stop, in dp. */
    var overlayBarStart by int("overlayBarStart", 20, BAR_EDGES)
    var overlayBarEnd by int("overlayBarEnd", 88, BAR_EDGES)
    /** How far down the status bar lyrics are moved, in dp; under 0 is up. */
    var overlayBarDown by int("overlayBarDown", 0, BAR_DOWN)
    /** Where a status bar line sits with all of it on one side of the camera or below it. */
    internal var overlayBarAlign by enum("overlayBarAlign", com.tx24.spicyplayer.overlay.BarAlign.Left)
    /** How dark the pill behind the status bar lyrics is, in percent; 0 without one. */
    var overlayBarPill by int("overlayBarPill", 0, 0..100)
    /** What the status bar shows between lines, and whether a song starts with its name. */
    internal var overlayBarGap by enum("overlayBarGap", com.tx24.spicyplayer.overlay.BarGap.Note)
    var overlayBarIntro by boolean("overlayBarIntro", false)
    /** The backing vocals, and the translation, as smaller rows under the status bar lyrics. */
    var overlayBarBacking by boolean("overlayBarBacking", true)
    var overlayBarTranslation by boolean("overlayBarTranslation", true)
    /** How a status bar line gives way to the next, and how long that takes in ms. */
    internal var overlayBarMotion by enum("overlayBarMotion", com.tx24.spicyplayer.overlay.BarMotion.Cascade)
    /** How strongly the bar's words rise, swell and light up as they're sung, in percent of the lyrics screen's; 0 only fills them. */
    var overlayBarWords by int("overlayBarWords", 100, BAR_WORDS)
    var overlayBarMotionMs by int("overlayBarMotionMs", BAR_MOTION_MS_DEFAULT, BAR_MOTION_MS)

    /** The control centre in place of the phone's own shade ([com.tx24.spicyplayer.shade.system.ShadeService]). */
    var shadeOn by boolean("shadeOn", false)
    var shadeStyle by enum("shadeStyle", com.tx24.spicyplayer.shade.ShadeStyle.LiquidGlass)
    var shadeTheme by enum("shadeTheme", com.tx24.spicyplayer.shade.ShadeTheme.Auto)
    var shadeAccent by enum("shadeAccent", com.tx24.spicyplayer.shade.ShadeAccent.Auto)
    var shadeAccentColor by string("shadeAccentColor", "#5B8CFF")
    var shadeBackdrop by enum("shadeBackdrop", com.tx24.spicyplayer.shade.ShadeBackdrop.Auto)
    var shadeLayout by enum("shadeLayout", com.tx24.spicyplayer.shade.ShadeLayout.Together)
    var shadeMotion by enum("shadeMotion", com.tx24.spicyplayer.shade.ShadeMotion.Cascade)
    /** Its corners against the style's own, and how clear its cards are, in percent. */
    var shadeRound by int("shadeRound", 100, SHADE_ROUND)
    var shadeClear by int("shadeClear", 60, 0..100)
    /** Its parts in order, a hidden one after a dash ([com.tx24.spicyplayer.shade.ShadeParts]). */
    var shadeParts by string("shadeParts", "")
    /** Its tiles in order with their sizes ([com.tx24.spicyplayer.shade.tiles.TileLayout]). */
    var shadeTiles by string("shadeTiles", "")
    var shadeColumns by int("shadeColumns", 4, SHADE_COLUMNS)
    var shadeTileLabels by boolean("shadeTileLabels", true)
    var shadeBigClock by boolean("shadeBigClock", true)
    var shadeSlidersBeside by boolean("shadeSlidersBeside", false)
    var shadePlayerSize by enum("shadePlayerSize", com.tx24.spicyplayer.shade.PlayerSize.Lyrics)
    var shadeCanvas by boolean("shadeCanvas", true)
    var shadeNoteOrder by enum("shadeNoteOrder", com.tx24.spicyplayer.shade.NoteOrder.Smart)
    /** App packages kept on top and turned quiet, joined by commas. */
    var shadePinned by string("shadePinned", "")
    var shadeQuiet by string("shadeQuiet", "")
    var shadeHistory by boolean("shadeHistory", true)
    /** Also opens in place of the phone's own shade when that's opened another way, like a swipe on the home screen. */
    var shadeReplace by boolean("shadeReplace", true)
    var shadeBarSwipe by enum("shadeBarSwipe", com.tx24.spicyplayer.shade.BarSwipe.Off)
    var shadeBarDouble by enum("shadeBarDouble", com.tx24.spicyplayer.shade.BarTap.Off)
    var shadeBarHold by enum("shadeBarHold", com.tx24.spicyplayer.shade.BarTap.Off)
    var shadeHaptics by boolean("shadeHaptics", true)

    // The control centre's finer choices, each as designed by default ([com.tx24.spicyplayer.shade.ShadeTune]).
    var shadeBlur by int("shadeBlur", 100, 0..250)
    var shadeDim by int("shadeDim", 100, 0..200)
    var shadeTint by int("shadeTint", 0, 0..100)
    var shadeEdge by int("shadeEdge", 100, 0..200)
    var shadeBend by int("shadeBend", 0, 0..200)
    var shadeGlow by enum("shadeGlow", com.tx24.spicyplayer.shade.ShadeGlow.Auto)
    var shadeGap by int("shadeGap", 100, 40..200)
    var shadeFont by enum("shadeFont", com.tx24.spicyplayer.shade.ShadeFont.Phone)
    var shadeText by int("shadeText", 100, 85..130)
    var shadeWeight by enum("shadeWeight", com.tx24.spicyplayer.shade.ShadeWeight.Normal)
    var shadeClockSize by int("shadeClockSize", 100, 50..160)
    var shadeClockWeight by enum("shadeClockWeight", com.tx24.spicyplayer.shade.ClockWeight.Auto)
    var shadeClockHours by enum("shadeClockHours", com.tx24.spicyplayer.shade.ClockHours.Phone)
    var shadeClockCentre by boolean("shadeClockCentre", false)
    var shadeSeconds by boolean("shadeSeconds", false)
    var shadeLine by string("shadeLine", "")
    /** What's left out of the top row, the player and the notifications ([com.tx24.spicyplayer.shade.HiddenBits]). */
    var shadeHeaderHidden by string("shadeHeaderHidden", "")
    var shadePlayerHidden by string("shadePlayerHidden", "")
    var shadeNoteHidden by string("shadeNoteHidden", "")
    var shadeTileHeight by int("shadeTileHeight", 72, 52..104)
    var shadeTileIcon by int("shadeTileIcon", 100, 70..140)
    /** Rows of tiles shown at first; 0 is all of them. */
    var shadeTileRows by int("shadeTileRows", 0, 0..6)
    var shadeTileDetail by boolean("shadeTileDetail", true)
    var shadeTileShape by enum("shadeTileShape", com.tx24.spicyplayer.shade.TileShape.Auto)
    var shadeTileColour by enum("shadeTileColour", com.tx24.spicyplayer.shade.TileColour.Auto)
    /** The sliders shown ([com.tx24.spicyplayer.shade.SliderKind.parse]). */
    var shadeSliders by string("shadeSliders", "")
    var shadeSliderHeight by int("shadeSliderHeight", 56, 36..80)
    var shadeSliderPercent by boolean("shadeSliderPercent", false)
    var shadeSide by int("shadeSide", 14, 0..60)
    var shadeDrop by int("shadeDrop", 0, 0..260)
    var shadeWide by boolean("shadeWide", true)
    var shadeSwapped by boolean("shadeSwapped", false)
    var shadeFoot by boolean("shadeFoot", true)
    var shadeCanvasDim by int("shadeCanvasDim", 100, 0..150)
    var shadeCover by enum("shadeCover", com.tx24.spicyplayer.shade.CoverShape.Rounded)
    var shadeCoverSize by int("shadeCoverSize", 100, 70..150)
    var shadeCoverMoves by boolean("shadeCoverMoves", true)
    var shadeCoverLyrics by boolean("shadeCoverLyrics", false)
    var shadeSeek by enum("shadeSeek", com.tx24.spicyplayer.shade.SeekStyle.Wave)
    var shadePlayerBack by enum("shadePlayerBack", com.tx24.spicyplayer.shade.PlayerBack.Card)
    var shadeLyrics by int("shadeLyrics", 100, 70..150)
    var shadeStageHeight by int("shadeStageHeight", 412, 320..600)
    var shadePaused by boolean("shadePaused", true)
    var shadeNoteDensity by enum("shadeNoteDensity", com.tx24.spicyplayer.shade.NoteDensity.Normal)
    var shadeNoteLines by int("shadeNoteLines", 2, 1..6)
    var shadeNoteIcon by int("shadeNoteIcon", 100, 60..140)
    var shadeNoteTint by boolean("shadeNoteTint", false)
    var shadeQuietNotes by enum("shadeQuietNotes", com.tx24.spicyplayer.shade.QuietNotes.Shown)
    var shadeSwipeLeft by enum("shadeSwipeLeft", com.tx24.spicyplayer.shade.NoteSwipe.Clear)
    var shadeSwipeRight by enum("shadeSwipeRight", com.tx24.spicyplayer.shade.NoteSwipe.Clear)
    var shadeSnooze by enum("shadeSnooze", com.tx24.spicyplayer.shade.SnoozeFor.Hour)
    var shadePrivate by boolean("shadePrivate", false)
    var shadeOpenOut by boolean("shadeOpenOut", false)
    var shadeSpeed by int("shadeSpeed", 100, 50..200)
    var shadeBounce by int("shadeBounce", 100, 0..200)
    /** How far a finger pulls to open it all the way, against the usual. */
    var shadePull by int("shadePull", 100, 60..160)
    var shadeHapticStrength by enum("shadeHapticStrength", com.tx24.spicyplayer.shade.HapticStrength.Normal)
    var shadeCloseTap by boolean("shadeCloseTap", true)
    var shadeCloseTile by boolean("shadeCloseTile", false)
    /** Seconds without a touch before it closes by itself; 0 never. */
    var shadeAutoClose by int("shadeAutoClose", 0, 0..60)
    var shadeBarSwipeSpeed by int("shadeBarSwipeSpeed", 100, 40..200)
    /** Two panels of their own in liquid glass, controls and notifications from either side of the status bar ([com.tx24.spicyplayer.shade.DuoTune]). */
    var shadeDuo by boolean("shadeDuo", false)
    /** Where the status bar divides between them, percent from the left. */
    var shadeDuoSplit by int("shadeDuoSplit", 50, 20..80)
    var shadeDuoTiles by string("shadeDuoTiles", "")
    var shadeDuoNotesMusic by boolean("shadeDuoNotesMusic", true)
    var shadeDuoControlsMusic by boolean("shadeDuoControlsMusic", true)
    var shadeDuoLyrics by boolean("shadeDuoLyrics", true)
    var shadeDuoPlayer by boolean("shadeDuoPlayer", true)
    var shadeDuoCorners by boolean("shadeDuoCorners", true)
    var shadeDuoNames by boolean("shadeDuoNames", false)
    var shadeDuoPages by boolean("shadeDuoPages", true)
    /** The notifications of the two panels as the phone's lock screen, over Android's own ([com.tx24.spicyplayer.shade.lock.LockStand]). */
    var lockPanel by boolean("lockPanel", false)
    var lockPanelBack by enum("lockPanelBack", com.tx24.spicyplayer.shade.lock.LockBack.Auto)
    var lockPanelNotes by boolean("lockPanelNotes", true)
    var lockPanelCorners by boolean("lockPanelCorners", true)
    /** Whole looks kept by the user ([com.tx24.spicyplayer.shade.ShadeLooks.encode]). */
    var shadeSaved1 by string("shadeSaved1", "")
    var shadeSaved2 by string("shadeSaved2", "")
    var shadeSaved3 by string("shadeSaved3", "")

    /** Every choice about the control centre that has been made, by key, as [com.tx24.spicyplayer.shade.ShadeLooks] keeps them. */
    fun shadeChoices(): Map<String, Any> = prefs.all.filterKeys(com.tx24.spicyplayer.shade.ShadeLooks::belongs).mapNotNull { (key, value) -> value?.let { key to it } }.toMap()

    /** Puts [choices] in place of the ones stored under the keys [replacing] says yes to; one of the wrong type is left out. */
    fun applyShade(choices: Map<String, Any>, replacing: (String) -> Boolean = com.tx24.spicyplayer.shade.ShadeLooks::belongs) =
        putInPlace(choices, com.tx24.spicyplayer.shade.ShadeLooks::belongs) { com.tx24.spicyplayer.shade.ShadeLooks.belongs(it) && replacing(it) }

    /** The user's own looks for the lyrics screen, as [OwnLooks.write] has them; [ownLooks] reads them. */
    var savedLooks by string("savedLooks", "")
    /** Each new song gets the next of them. */
    var lookPerSong by boolean("lookPerSong", false)

    internal val ownLooks: List<OwnLook> get() = OwnLooks.read(savedLooks).map { it.copy(choices = changes(it.choices)) }

    /** What the lyrics screen's look changes from how it comes, by key, as [OwnLooks] keeps it. */
    fun lookChoices(): Map<String, Any> = changes(prefs.all)

    /** The [values] that are part of a look, fit their setting and aren't what it starts as anyway. */
    private fun changes(values: Map<String, *>): Map<String, Any> = all.filter { it.key in OwnLooks.KEYS }.mapNotNull { one ->
        values[one.key]?.takeIf { it != one.unset && it::class == types[one.key] }?.let { one.key to it }
    }.toMap()

    /** Puts a look on: everything it doesn't mention goes back to how it comes. */
    fun applyLook(choices: Map<String, Any>) = putInPlace(choices, OwnLooks.KEYS::contains, OwnLooks::replaces)

    private fun putInPlace(choices: Map<String, Any>, belongs: (String) -> Boolean, replacing: (String) -> Boolean) {
        val edit = prefs.edit()
        prefs.all.keys.filter(replacing).forEach(edit::remove)
        choices.forEach { (key, value) ->
            if (belongs(key) && types[key] == value::class) when (value) {
                is Boolean -> edit.putBoolean(key, value)
                is Int -> edit.putInt(key, value)
                is String -> edit.putString(key, value)
            }
        }
        edit.apply()
        reload()
    }
    internal var overlayColor by enum("overlayColor", com.tx24.spicyplayer.overlay.OverlayColor.White)
    var overlayGlow by boolean("overlayGlow", true)
    var overlayGlowStrength by int("overlayGlowStrength", 100, 50..300)
    /** How bright the overlay's lyrics are drawn, in percent: 100 as the renderer draws them. */
    var overlayBrightness by int("overlayBrightness", 100, 100..200)
    var overlayLyricsOpacity by int("overlayLyricsOpacity", 100, 10..100)
    var overlayBackdropOpacity by int("overlayBackdropOpacity", 45, 0..100)
    var overlayHideInLandscape by boolean("overlayHideInLandscape", false)
    /** The overlay steps aside while the Spicy live wallpaper shows (the home screen). */
    var overlayHideOnWallpaper by boolean("overlayHideOnWallpaper", true)
    /** The lyrics on the Essentials island, as its island provider ([com.tx24.spicyplayer.island.SpicyIslandService]). */
    var essentialsIsland by boolean("essentialsIsland", true)
    /** The cover beside the lyrics in the island's pill (Essentials shows its own cover bubble). */
    var islandCover by boolean("islandCover", false)
    /** How many characters of the line the pill shows at once; narrower fits beside more. */
    var islandWidth by int("islandWidth", 12, 6..28)
    /** "Always": ahead of everything but calls and notifications while playing; "Order": the island's own order. */
    var islandBehaviour by string("islandBehaviour", "Always")
    /** Hide the status bar clock while the status bar lyrics show (needs Shizuku once). */
    var overlayHideClock by boolean("overlayHideClock", false)
    /** Hide Android's own status bar, always or while the lyrics show in it (needs Shizuku running). */
    internal var overlayHideBar by enum("overlayHideBar", com.tx24.spicyplayer.overlay.HideBar.Off)
    /** Live updates (an app's chip in the status bar) are hidden with it. */
    var overlayHideLive by boolean("overlayHideLive", true)
    /** A floating button that opens the quick settings (the song's and the output's delay). */
    var quickSettingsButton by boolean("quickSettingsButton", true)
    /**
     * A floating button that opens the Lyrics Manager. Off by default: it's always in quick
     * settings and Settings → This song, and few open it often.
     */
    var lyricsManagerButton by boolean("lyricsManagerButton", false)
    /** A floating button that opens the queue (it's always in quick settings); shown while the player shares one. */
    var queueButton by boolean("queueButton", false)
    /** The view buttons share one frosted capsule, toggles showing "on" as a knocked-out disc. */
    var groupedControls by boolean("groupedControls", true)
    /** A floating button that opens the song's lyrics source choice (it's always in quick settings). */
    var sourceButton by boolean("sourceButton", false)
    /** The player's own extra actions (like, shuffle modes, …) as floating buttons. */
    var playerButtons by boolean("playerButtons", false)
    var romanizeButton by boolean("romanizeButton", true)
    var translateButton by boolean("translateButton", true)
    var resyncButton by boolean("resyncButton", true)
    /** Songs heard far enough go to the user's ListenBrainz account ([com.tx24.spicyplayer.stats.Scrobbler]). */
    var scrobbleListenBrainz by boolean("scrobbleListenBrainz", false)
    var expandButton by boolean("expandButton", true)
    /** How the Lyrics Manager's last upload was applied; the upload screen reopens on it. */
    var ttmlUploadSaves by boolean("ttmlUploadSaves", true)
    /** The Lyrics Manager's list, newest first or by name. */
    var savedLyricsOrder by enum("savedLyricsOrder", com.tx24.spicyplayer.lyrics.LocalLyricsStore.Order.Newest)
    /** What "Save lyrics as a file" writes. */
    var exportFormat by enum("exportFormat", com.tx24.spicyplayer.lyrics.LyricsExport.Format.Words)

    /** How Settings and the pop-ups are dressed, and which launcher icon shows (`AppIcon.apply`). */
    var settingsTheme by enum("settingsTheme", ChromeTheme.Purple)
    var popupTheme by enum("popupTheme", ChromeTheme.Purple)
    var appIcon by enum("appIcon", AppIcon.Purple)

    /** Anonymous usage stats (`UsageStats`); nothing is sent until the notice has been answered. */
    var usageStats by boolean(UsageStats.KEY_ENABLED, true)
    var usageStatsAsked by boolean(UsageStats.KEY_ASKED, false)
    /** The first-run introduction has been gone through (it only shows on a new install). */
    var introDone by boolean("introDone", false)
    /** Asked for again from Settings, on an install that wouldn't show it by itself. Not saved. */
    var introReplay by mutableStateOf(false)

    /** Pre-releases offered as updates. On by default while the app itself is one (0.x). */
    var includePrereleases by boolean("includePrereleases", BuildConfig.VERSION_NAME.startsWith("0."))

    /** The word motion used when [originalWordMotion] is off (`RenderConfig.wordMotionBoost`). */
    val wordMotionBoost get() = if (originalWordMotion) 1f else WORD_MOTION_BOOST

    private fun boolean(key: String, default: Boolean) =
        setting(key, Boolean::class, { read { prefs.getBoolean(key, default) } ?: default }, default) { prefs.edit().putBoolean(key, it).apply() }

    private fun string(key: String, default: String) =
        setting(key, String::class, { read { prefs.getString(key, default) } ?: default }, default) { prefs.edit().putString(key, it).apply() }

    private fun int(key: String, default: Int, range: IntRange) =
        setting(key, Int::class, { (read { prefs.getInt(key, default) } ?: default).coerceIn(range) }, default) {
            prefs.edit().putInt(key, it).apply()
        }

    private inline fun <reified E : Enum<E>> enum(key: String, default: E) =
        setting(key, String::class, { runCatching { enumValueOf<E>(prefs.getString(key, null)!!) }.getOrDefault(default) }, default.name) {
            prefs.edit().putString(key, it.name).apply()
        }

    /** A value stored as another type (an old or hand-edited backup) reads as unset, not a crash. */
    private inline fun <T> read(get: () -> T): T? = try { get() } catch (_: ClassCastException) { null }

    /** [unset]: the default as it would be stored, where there is one. */
    private fun <T> setting(key: String, type: KClass<*>, load: () -> T, unset: Any? = null, save: (T) -> Unit) =
        Setting(key, unset, load, save).also { all += it; types[key] = type }

    private class Setting<T>(val key: String, val unset: Any?, private val load: () -> T, private val save: (T) -> Unit) : ReadWriteProperty<Any?, T> {
        private var value by mutableStateOf(load())
        fun reload() { value = load() }
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = value
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            this.value = value
            save(value)
        }
    }

    companion object {
        /** Sung words grow and lift this much more than the desktop amount, which reads better on a phone. */
        const val WORD_MOTION_BOOST = 1.25f

        /** Carries settings saved under older names over to the current ones, in place. */
        fun migrateStored(prefs: SharedPreferences) {
            val edit = RendererStyleMigration.migrate(prefs.all)
            if (edit.isEmpty) return
            prefs.edit().apply {
                edit.remove.forEach(::remove)
                edit.set.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        else -> putString(key, value.toString())
                    }
                }
            }.commit()
        }
    }
}

/**
 * What fills the screen behind the lyrics: the moving cover ([Default], [Legacy]), a still image
 * ([Auto] and [ArtistHeader]: the artist's Spotify header, else the cover; [CoverArt]), or the
 * cover's colours ([Color]).
 */
enum class BackgroundType(val label: String) {
    Default("Default"),
    Legacy("Legacy"),
    Auto("Auto"),
    ArtistHeader("Artist Header"),
    CoverArt("Cover Art"),
    Color("Color"),
    /** One colour of the user's choosing, [AppSettings.backgroundColor]. */
    Custom("Custom Color"),
    /** A picture of the user's own, [AppSettings.backgroundPhoto]. */
    Photo("Your Photo");

    /** A still picture, which the blur setting softens. */
    val image get() = this == Auto || this == ArtistHeader || this == CoverArt || this == Photo
    val usesArtistHeader get() = this == Auto || this == ArtistHeader
    /** Moves on its own (and can be held still). */
    val moving get() = this == Default || this == Legacy
}

/** `RRGGBB`, with or without a leading `#`, as an opaque ARGB colour; null for anything else. */
fun parseHexColor(text: String): Int? {
    val hex = text.trim().removePrefix("#")
    if (hex.length != 6 || !hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) return null
    return (0xFF000000 or hex.toLong(16)).toInt()
}

/** The live wallpaper's cover: its width as a share of the screen's short side, or none. */
enum class WallpaperCover(val label: String, val fraction: Float) {
    Large("Large", 0.65f),
    Medium("Medium", 0.5f),
    Small("Small", 0.36f),
    Hidden("Hidden", 0f),
}

/** The strongest [AppSettings.backgroundBlur]. */
const val MAX_BACKGROUND_BLUR = 67

/** The moving cover's blur by default: the reference's. */
const val DEFAULT_DYNAMIC_BLUR = 60

/** How lyrics without timing follow the song: not at all, or paced by when the song is quiet. */
enum class StaticAutoScroll(val label: String) {
    Off("Off"),
    /** Holds through quiet intros, outros and breaks of a few seconds; evenly over the song when there's no analysis. */
    Basic("Basic"),
}

/** The floating window's shapes, as width:height; [Custom] takes `AppSettings.pipCustomRatio`. */
enum class PipShape(val label: String, val width: Int, val height: Int) {
    Wide("Wide (16:9)", 16, 9),
    Classic("Classic (4:3)", 4, 3),
    Square("Square (1:1)", 1, 1),
    Tall("Tall (3:4)", 3, 4),
    Custom("Custom", 1, 1),
}

/** What the floating window shows for a song without lyrics: the notice, or the song's card. */
enum class PipWithoutLyrics(val label: String) {
    Message("Message"),
    SongCard("Song card"),
}

/** `AppSettings.pipCustomRatio`'s range: Android's 1:2.39 to 2.39:1, times 100. */
val PIP_RATIO_RANGE = 42..239

/** What holding a line of the lyrics does. */
enum class HoldLine(val label: String) {
    Menu("Open its menu"),
    Copy("Copy it"),
    Nothing("Nothing"),
}

/** The skips to choose from, in seconds. */
val SKIP_SECONDS = listOf(5, 10, 15, 30, 60)

/** The lengths the sleep timer's own slider goes through, in minutes. */
val SLEEP_MINUTES = 5..480

/** How long the controls stay after the last touch before they fade. */
enum class ControlsHideDelay(val label: String, val millis: Long) {
    Short("2 seconds", 2_000L),
    Default("3 seconds", 3_000L),
    Long("5 seconds", 5_000L),
    Longer("10 seconds", 10_000L),
}

/** What the status bar lyrics' size (percent), edges and height (dp) can be set to. */
internal val OVERLAY_CORNERS = 0..40
internal val BAR_SIZES = 50..175
internal val BAR_EDGES = 0..200
internal val BAR_DOWN = -20..80
internal val BAR_MOTION_MS = 150..900
internal val BAR_WORDS = 0..200
internal const val BAR_MOTION_MS_DEFAULT = 450

/** What the control centre's corners (percent) and columns can be set to. */
internal val SHADE_ROUND = 30..140
internal val SHADE_COLUMNS = 3..6

/** What the screen edge visualizer's sizes (dp) and strengths (percent) can be set to. */
internal val EDGE_THICKNESS = 1..20
internal val EDGE_REACH = 6..96
internal val EDGE_INSET = 0..32
internal val NEARBY_NUDGE = -NearbyService.NUDGE_MOST_MS..NearbyService.NUDGE_MOST_MS
internal val EDGE_CORNER = 0..100
internal val EDGE_GLOW = 0..200
internal val EDGE_BRIGHTNESS = 10..100
internal val EDGE_STRENGTH = 30..200
internal val EDGE_SOFTNESS = 30..300
internal val EDGE_DRIFT = 0..400
internal val EDGE_LAPTOP_DELAY = 0..600

/** The always-on display's layout. */
enum class AodStyle(val label: String) {
    Classic("Clock"),
    Player("Player"),
}

/** The live wallpaper's unlock animation ([com.tx24.spicyplayer.wallpaper.UnlockMotion]). */
enum class UnlockAnimation(val label: String) {
    Off("Off"),
    Zoom("Zoom"),
    Rise("Rise"),
    Focus("Focus"),
}

enum class AodClockStyle(val label: String) {
    Light("Thin"),
    Bold("Bold"),
    Stacked("Stacked"),
    Outline("Outline"),
    Glass("Liquid glass"),
}

enum class TemperatureUnit(val label: String) {
    Auto("Automatic"),
    Celsius("°C"),
    Fahrenheit("°F"),
}

enum class AmbientDelay(val label: String, val millis: Long) {
    Shortest("15 seconds", 15_000L),
    Default("30 seconds", 30_000L),
    Minute("1 minute", 60_000L),
    TwoMinutes("2 minutes", 120_000L),
    FiveMinutes("5 minutes", 300_000L),
}

/** Which side of a wide screen the cover and its controls stand on. */
enum class PanelSide { Left, Right }

/** Where the song's release year shows beside the artists, if at all. */
enum class ReleaseYearPosition(val label: String) { Off("Off"), Left("Left"), Right("Right") }

/** Lyric text sizes to pick from in one step, against the default, which follows the screen width. */
enum class LyricsSize(val percent: Int, val label: String) {
    Small(85, "Small"),
    Default(100, "Default"),
    Large(115, "Large"),
    Larger(130, "Larger"),
    Huge(160, "Huge"),
    ;

    companion object {
        /** The one nearest [percent]. */
        fun nearest(percent: Int): LyricsSize = entries.minBy { kotlin.math.abs(it.percent - percent) }
    }
}

/** How far the lyrics' size goes either way, in percent of the default. */
val LYRICS_SIZE_RANGE = 60..250
/** The steps the lyrics' size goes in, in percent. */
const val LYRICS_SIZE_STEP = 5

/** The size, in percent, that lyrics at [from] get when two fingers stretch them to [by] times that: in the slider's steps. */
fun pinchedLyricsSize(from: Int, by: Float): Int =
    ((from * by / LYRICS_SIZE_STEP).roundToInt() * LYRICS_SIZE_STEP).coerceIn(LYRICS_SIZE_RANGE)

/** The lyric delays, in the order quick settings lists them. */
enum class DelayKind(val label: String) {
    Song("Song"),
    Player("Player"),
    Output("Output");

    companion object {
        /** Stored as names joined by commas; an unknown name is dropped. */
        fun parse(stored: String): Set<DelayKind> =
            stored.split(',').mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }.toSet()

        fun store(kinds: Set<DelayKind>): String = entries.filter { it in kinds }.joinToString(",") { it.name }
    }
}
