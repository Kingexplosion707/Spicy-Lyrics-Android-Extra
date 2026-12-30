package com.tx24.spicyplayer.shade.tiles

/** How much of the grid a tile takes: one square, two wide, two by two; and for the pieces of the two-panel layout, two tall or all the way across. */
enum class TileSize(val code: Char, val width: Int, val height: Int) {
    Small('S', 1, 1), Wide('W', 2, 1), Large('L', 2, 2), Tall('T', 1, 2), Band('B', 4, 2);

    companion object {
        fun of(code: Char?): TileSize = entries.firstOrNull { it.code == code } ?: Small
    }
}

enum class TileGroup(val label: String) {
    Connect("Connections"), Sound("Sound"), Screen("Screen"), Music("Spicy Lyrics"), Tools("Tools"), Privacy("Privacy"), Apps("Other apps")
}

/**
 * Every tile of our own. [shell] ones switch only with Shizuku running; without it, a tap says so.
 */
enum class TileId(val label: String, val group: TileGroup, val shell: Boolean = false) {
    Internet("Wi-Fi", TileGroup.Connect, shell = true),
    MobileData("Mobile data", TileGroup.Connect, shell = true),
    Bluetooth("Bluetooth", TileGroup.Connect, shell = true),
    Airplane("Airplane mode", TileGroup.Connect, shell = true),
    Hotspot("Hotspot", TileGroup.Connect, shell = true),
    Nfc("NFC", TileGroup.Connect, shell = true),
    DataSaver("Data Saver", TileGroup.Connect, shell = true),
    Vpn("VPN", TileGroup.Connect),
    Cast("Cast", TileGroup.Connect),
    Location("Location", TileGroup.Privacy, shell = true),

    Sound("Sound", TileGroup.Sound),
    DoNotDisturb("Do Not Disturb", TileGroup.Sound),
    LiveCaption("Live Caption", TileGroup.Sound, shell = true),

    DarkTheme("Dark theme", TileGroup.Screen, shell = true),
    NightLight("Night Light", TileGroup.Screen, shell = true),
    ExtraDim("Extra dim", TileGroup.Screen, shell = true),
    AutoBrightness("Auto brightness", TileGroup.Screen),
    AlwaysOnDisplay("Always-on display", TileGroup.Screen, shell = true),
    AutoRotate("Auto-rotate", TileGroup.Screen),
    KeepAwake("Keep awake", TileGroup.Screen),
    ScreenTimeout("Screen timeout", TileGroup.Screen),
    ColorInversion("Colour inversion", TileGroup.Screen, shell = true),
    ColorCorrection("Colour correction", TileGroup.Screen, shell = true),
    OneHanded("One-handed", TileGroup.Screen, shell = true),
    FontSize("Text size", TileGroup.Screen),

    LyricsOverlay("Lyrics overlay", TileGroup.Music),
    LyricsAod("Always-on lyrics", TileGroup.Music),
    MotionLyrics("Motion lyrics", TileGroup.Music),
    MusicHaptics("Music haptics", TileGroup.Music),
    Romanize("Romanize", TileGroup.Music),
    EdgeLight("Edge visualizer", TileGroup.Music),
    Nearby("Music nearby", TileGroup.Music),
    SleepTimer("Sleep timer", TileGroup.Music),
    LyricsNotification("Lyrics notification", TileGroup.Music),
    OpenLyrics("Lyrics screen", TileGroup.Music),
    SavedLines("Saved lines", TileGroup.Music),
    Stats("Listening stats", TileGroup.Music),

    Flashlight("Flashlight", TileGroup.Tools),
    BatterySaver("Battery Saver", TileGroup.Tools, shell = true),
    Screenshot("Screenshot", TileGroup.Tools),
    ScreenRecord("Screen record", TileGroup.Tools),
    Timer("Timer", TileGroup.Tools),
    Alarm("Alarm", TileGroup.Tools),
    Calculator("Calculator", TileGroup.Tools),
    Camera("Camera", TileGroup.Tools),
    QrScanner("Scan QR code", TileGroup.Tools),
    Wallet("Wallet", TileGroup.Tools),
    Home("Home controls", TileGroup.Tools),
    Assistant("Assistant", TileGroup.Tools),
    Lock("Lock", TileGroup.Tools),
    Power("Power menu", TileGroup.Tools),
    PixelPanel("Phone's panel", TileGroup.Tools),

    CameraAccess("Camera access", TileGroup.Privacy, shell = true),
    MicAccess("Mic access", TileGroup.Privacy, shell = true);

    companion object {
        fun of(id: String): TileId? = entries.firstOrNull { it.name == id }
    }
}

/** A tile on the grid: one of ours by name, another app's (`app:package/class`), or an app to open (`launch:package`). */
data class TilePlace(val id: String, val size: TileSize) {
    val own: TileId? get() = TileId.of(id)
    val foreign: String? get() = id.removePrefix(FOREIGN).takeIf { id.startsWith(FOREIGN) }
    /** The app that a tap opens, by package. */
    val app: String? get() = id.removePrefix(LAUNCH).takeIf { id.startsWith(LAUNCH) }

    companion object {
        const val FOREIGN = "app:"
        const val LAUNCH = "launch:"
    }
}

/** What a tile shows right now. */
data class TileFace(
    val on: Boolean = false,
    val label: String? = null,
    /** The line under the label: the network's name, "On", what's missing. */
    val detail: String? = null,
    /** It can't do anything here (no NFC, no flash): dimmed, and a tap says why. */
    val missing: Boolean = false,
)

/** The tiles as stored: `Internet:W,Bluetooth:W,Flashlight:S`. */
object TileLayout {
    val Default: List<TilePlace> = listOf(
        TilePlace("Internet", TileSize.Wide), TilePlace("Bluetooth", TileSize.Wide),
        TilePlace("Flashlight", TileSize.Small), TilePlace("DoNotDisturb", TileSize.Small),
        TilePlace("LyricsOverlay", TileSize.Wide),
        TilePlace("AutoRotate", TileSize.Small), TilePlace("NightLight", TileSize.Small),
        TilePlace("DarkTheme", TileSize.Small), TilePlace("BatterySaver", TileSize.Small),
        TilePlace("Hotspot", TileSize.Small), TilePlace("Airplane", TileSize.Small),
        TilePlace("Screenshot", TileSize.Small), TilePlace("Timer", TileSize.Small),
    )

    fun parse(stored: String, usual: List<TilePlace> = Default): List<TilePlace> {
        if (stored.isBlank()) return usual
        val read = stored.split(',').mapNotNull { raw ->
            val at = raw.lastIndexOf(':')
            if (at <= 0) return@mapNotNull null
            val place = TilePlace(raw.substring(0, at).trim(), TileSize.of(raw.getOrNull(at + 1)))
            // One this version doesn't have is dropped.
            place.takeIf { it.own != null || !it.foreign.isNullOrBlank() || !it.app.isNullOrBlank() || DuoPiece.of(it.id)?.sizes?.contains(it.size) == true }
        }.distinctBy { it.id }
        return read
    }

    fun store(tiles: List<TilePlace>): String = tiles.joinToString(",") { "${it.id}:${it.size.code}" }

    /** The next size a tap on the size handle gives. */
    fun nextSize(place: TilePlace): TileSize {
        val sizes = DuoPiece.of(place.id)?.sizes ?: Sizes
        return sizes[(sizes.indexOf(place.size) + 1) % sizes.size]
    }

    private val Sizes = listOf(TileSize.Small, TileSize.Wide, TileSize.Large)
}

/** Where a tile sits on a grid. */
data class TileCell(val index: Int, val column: Int, val row: Int, val width: Int, val height: Int)

/**
 * Lays [sizes] out on [columns], each in the first gap that fits it, in order: a small one fills
 * the hole a wide one left, so a row never ends ragged when something fits.
 */
fun packTiles(sizes: List<TileSize>, columns: Int): List<TileCell> {
    val taken = ArrayList<BooleanArray>()
    fun free(row: Int, column: Int): Boolean {
        while (taken.size <= row) taken += BooleanArray(columns)
        return !taken[row][column]
    }
    return sizes.mapIndexed { index, size ->
        val width = size.width.coerceAtMost(columns)
        var row = 0
        while (true) {
            val column = (0..columns - width).firstOrNull { from ->
                (row until row + size.height).all { r -> (from until from + width).all { c -> free(r, c) } }
            }
            if (column != null) {
                for (r in row until row + size.height) for (c in column until column + width) taken[r][c] = true
                return@mapIndexed TileCell(index, column, row, width, size.height)
            }
            row++
        }
        @Suppress("UNREACHABLE_CODE")
        error("unreachable")
    }
}
