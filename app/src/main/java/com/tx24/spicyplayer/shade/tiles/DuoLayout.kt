package com.tx24.spicyplayer.shade.tiles

/** The larger pieces on the controls panel of the two-panel layout, placed on its grid among the tiles. */
enum class DuoPiece(val label: String, val sizes: List<TileSize>) {
    Connections("Connections", listOf(TileSize.Large, TileSize.Band)),
    Player("Music player", listOf(TileSize.Large, TileSize.Band)),
    Lyrics("Lyrics", listOf(TileSize.Band, TileSize.Large)),
    Brightness("Brightness", listOf(TileSize.Tall)),
    Volume("Volume", listOf(TileSize.Tall));

    val place: TilePlace get() = TilePlace(MARK + name, sizes.first())

    companion object {
        const val MARK = "piece:"
        fun of(id: String): DuoPiece? = if (id.startsWith(MARK)) entries.firstOrNull { it.name == id.removePrefix(MARK) } else null
    }
}

/** The two-panel layout's controls as they come. Stored the way [TileLayout] stores tiles. */
object DuoLayout {
    val Default: List<TilePlace> = listOf(
        DuoPiece.Player.place, DuoPiece.Connections.place,
        DuoPiece.Brightness.place, DuoPiece.Volume.place,
        TilePlace("DoNotDisturb", TileSize.Wide),
        TilePlace("AutoRotate", TileSize.Small), TilePlace("DarkTheme", TileSize.Small),
        TilePlace("Flashlight", TileSize.Small), TilePlace("Timer", TileSize.Small),
        TilePlace("Camera", TileSize.Small), TilePlace("QrScanner", TileSize.Small),
        DuoPiece.Lyrics.place,
        TilePlace("LyricsOverlay", TileSize.Small), TilePlace("Nearby", TileSize.Small),
        TilePlace("BatterySaver", TileSize.Small), TilePlace("Screenshot", TileSize.Small),
    )

    /** What the connections piece and its page switch, the first four on the smaller piece. */
    val Connections: List<TileId> = listOf(
        TileId.Internet, TileId.Bluetooth, TileId.MobileData, TileId.Airplane, TileId.Hotspot, TileId.Nfc, TileId.Location, TileId.DataSaver, TileId.Cast,
    )

    fun parse(stored: String): List<TilePlace> = TileLayout.parse(stored, Default)

    /** Every tile that shows somewhere on the two panels, so the phone is asked how each one stands. */
    fun shown(tiles: List<TilePlace>): List<TilePlace> =
        (tiles.filter { DuoPiece.of(it.id) == null } + Connections.map { TilePlace(it.name, TileSize.Small) } + TilePlace("Flashlight", TileSize.Small) + TilePlace("DarkTheme", TileSize.Small) + TilePlace("NightLight", TileSize.Small)).distinctBy { it.id }
}
