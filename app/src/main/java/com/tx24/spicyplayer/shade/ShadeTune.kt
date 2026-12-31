package com.tx24.spicyplayer.shade

/** The finer choices about how the panel looks, on top of its style; as designed by default. Percentages are of the style's own. */
data class LookTune(
    /** The dark (or light) veil over what's behind the cards. */
    val dim: Int = 100,
    /** How much of the accent is mixed into the cards. */
    val tint: Int = 0,
    val edge: Int = 100,
    /** How far liquid glass bends what's behind its edges; at 0 it's plain frosted glass, the lightest to draw. */
    val bend: Int = 0,
    val glow: ShadeGlow = ShadeGlow.Auto,
    val gap: Int = 100,
    val round: Int = 100,
    val shape: TileShape = TileShape.Auto,
    val on: TileColour = TileColour.Auto,
    val text: Int = 100,
    val weight: ShadeWeight = ShadeWeight.Normal,
)

/** The finer choices about what the panel shows and where; as designed by default. */
data class ShadeTune(
    val clockSize: Int = 100,
    val clockWeight: ClockWeight = ClockWeight.Auto,
    val clockCentre: Boolean = false,
    /** Words of the user's own under the date. */
    val line: String = "",
    val headerHidden: Set<HeaderBit> = emptySet(),

    val tileHeight: Int = 72,
    val tileIcon: Int = 100,
    /** Rows of tiles shown before the rest are asked for; 0 shows them all. */
    val tileRows: Int = 0,
    val tileDetail: Boolean = true,

    val sliders: List<SliderKind> = SliderKind.Default,
    val sliderHeight: Int = 56,
    val sliderPercent: Boolean = false,

    /** The space at the panel's sides and above it, dp. */
    val side: Int = 14,
    val drop: Int = 0,
    val wide: Boolean = true,
    val swapped: Boolean = false,
    val foot: Boolean = true,
    val closeOnTap: Boolean = true,

    val canvasDim: Int = 100,
    val cover: CoverShape = CoverShape.Rounded,
    val coverSize: Int = 100,
    val coverOpensLyrics: Boolean = false,
    val seek: SeekStyle = SeekStyle.Wave,
    val playerHidden: Set<PlayerBit> = emptySet(),
    val playerBack: PlayerBack = PlayerBack.Card,
    val lyrics: Int = 100,
    val stageHeight: Int = 412,

    val density: NoteDensity = NoteDensity.Normal,
    val noteLines: Int = 2,
    val noteIcon: Int = 100,
    val noteTint: Boolean = false,
    val noteHidden: Set<NoteBit> = emptySet(),
    val quiet: QuietNotes = QuietNotes.Shown,
    val swipeLeft: NoteSwipe = NoteSwipe.Clear,
    val swipeRight: NoteSwipe = NoteSwipe.Clear,
    /** How long a swipe snoozes for, in minutes. */
    val snooze: Int = SnoozeFor.Hour.minutes,
    /** What a notification says stays covered until it's tapped. */
    val private: Boolean = false,
    val openOut: Boolean = false,

    val duo: DuoTune = DuoTune(),
) {
    fun shows(bit: HeaderBit) = bit !in headerHidden
    fun shows(bit: PlayerBit) = bit !in playerHidden
    fun shows(bit: NoteBit) = bit !in noteHidden
}

/** The choices of the two-panel layout: controls from one side of the status bar, notifications from the other. */
data class DuoTune(
    /** The live music wallpaper (the song's Canvas, else its moving cover) behind each panel. */
    val notesMusic: Boolean = true,
    val controlsMusic: Boolean = true,
    /** Above the notifications: the lyrics being sung, and the player. */
    val notesLyrics: Boolean = true,
    val notesPlayer: Boolean = true,
    /** The flashlight and the camera in the notification panel's lower corners. */
    val corners: Boolean = true,
    /** Names under the small round controls. */
    val names: Boolean = false,
    /** The music and connections pages under the controls. */
    val pages: Boolean = true,
)
