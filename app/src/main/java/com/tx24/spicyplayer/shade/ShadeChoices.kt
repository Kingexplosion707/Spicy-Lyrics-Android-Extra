package com.tx24.spicyplayer.shade

/** What the control centre is made of: how its cards, tiles and sliders look. */
enum class ShadeStyle(val label: String, val description: String) {
    LiquidGlass("Liquid glass", "Clear, thick glass with lit edges. Bend, under Look, has it bend what's behind it."),
    MaterialYou("Material You", "Your wallpaper's colours, solid shapes that change as they switch on."),
    Spicy("Spicy", "Lit by the song playing: its colours, its Canvas and a soft glow."),
    Frost("Frost", "Milky frosted panels with thin edges, light and calm."),
    Midnight("Midnight", "Pure black with fine outlines. The easiest on an OLED screen's battery."),
}

enum class ShadeTheme(val label: String) { Auto("Like the phone"), Dark("Dark"), Light("Light") }

/** Where the accent (what's switched on, the sliders) takes its colour from. */
enum class ShadeAccent(val label: String) { Auto("By style"), Wallpaper("Wallpaper colours"), Song("Song's cover"), Custom("My colour") }

/** What shows behind the cards. */
enum class ShadeBackdrop(val label: String, val description: String) {
    Auto("By style", "The song's cover for Spicy, black for Midnight, and a blur of your screen for the rest."),
    Blur("Blurred screen", "Whatever you had open, blurred."),
    Song("Song's cover", "The cover of the song playing, blurred and slowly drifting."),
    Canvas("Song's Canvas", "The song's looping video, blurred. The cover where a song has none."),
    Plain("Plain", "One solid colour. Uses the least battery."),
}

/** Whether notifications and controls share one panel. */
enum class ShadeLayout(val label: String, val description: String) {
    Together("Together", "Controls on top, notifications under them."),
    Split("Split", "Pull down on the left for notifications, on the right for controls. Swipe sideways to change over."),
}

/** How the panel arrives as it's pulled. */
enum class ShadeMotion(val label: String, val description: String) {
    Cascade("Cascade", "Each card drops in just after the one above it."),
    Slide("Slide", "The whole panel slides down with your finger."),
    Bloom("Bloom", "It grows from where your finger started."),
    Zoom("Zoom", "It comes forward out of the screen."),
    Rise("Rise", "It floats up into place."),
    Fade("Fade", "It fades in where it is."),
}

/** How much of the player shows before it's opened out. */
enum class PlayerSize(val label: String, val description: String) {
    Compact("Compact", "Cover, song and buttons."),
    Lyrics("With lyrics", "The line being sung and the ones around it."),
    Stage("Stage", "The Canvas large, with the lyrics over it."),
}

/** The parts of the control centre, in the order they're laid out ([ShadeParts]). */
enum class ShadePart(val label: String) { Player("Music player"), Tiles("Tiles"), Sliders("Sliders"), Notes("Notifications") }

/** How notifications are put in order. */
enum class NoteOrder(val label: String, val description: String) {
    Smart("By kind", "What's going on now, people, mail, deliveries and so on, with quiet ones last."),
    App("By app", "One group for each app, the newest first."),
    Time("By time", "Every notification, the newest first."),
}

/** What swiping sideways along the status bar does. */
enum class BarSwipe(val label: String) { Off("Nothing"), Brightness("Brightness"), Volume("Media volume"), Song("Next or previous song") }

/** What a double tap or a hold on the status bar does. */
enum class BarTap(val label: String) {
    Off("Nothing"), Lock("Lock the phone"), Lyrics("Open the lyrics"), PlayPause("Play or pause"), NextSong("Next song"), PreviousSong("Previous song"),
    Mute("Mute the music"), Nearby("Listen for music nearby"), Flashlight("Flashlight"), Screenshot("Screenshot"),
    Sound("Ring, vibrate or silent"), DoNotDisturb("Do Not Disturb"), Rotation("Auto-rotate"), DarkTheme("Dark theme"),
    ControlCentre("Open the control centre"), Notifications("Open the notifications"), PhonePanel("Open the phone's own panel"), PowerMenu("Power menu")
}

/** A soft light under what's switched on. */
enum class ShadeGlow(val label: String, val strength: Float) { Auto("By style", 1f), Off("Off", 0f), Soft("Soft", 0.7f), Strong("Strong", 1.8f) }

/** The panel's letters. */
enum class ShadeFont(val label: String) { Phone("The phone's"), App("Spicy Lyrics'"), Serif("Serif"), Mono("Typewriter") }

enum class ShadeWeight(val label: String, val shift: Int) { Light("Lighter", -100), Normal("Normal", 0), Bold("Bolder", 150) }

/** A tile's corners, and the sliders' with them. */
enum class TileShape(val label: String) { Auto("By style"), Round("Round"), Soft("Soft"), Square("Square") }

/** What a tile that's switched on is coloured with. */
enum class TileColour(val label: String, val description: String) {
    Auto("By style", "As the style has it."),
    Accent("Accent", "The accent colour, on the sliders too."),
    Kinds("A colour for each kind", "Connections blue, sound pink, screen amber, music violet and so on."),
    Plain("Black and white", "White in the dark, black in the light."),
}

enum class ClockWeight(val label: String) { Auto("By size"), Thin("Thin"), Regular("Regular"), Bold("Bold") }
enum class ClockHours(val label: String) { Phone("Like the phone"), H12("12 hours"), H24("24 hours") }

/** What the top row can show. */
enum class HeaderBit(val label: String) {
    Weather("Weather"), Date("Date"), Alarm("Next alarm"), Battery("Battery"), TimeLeft("Battery time left"), Edit("Edit button"), Settings("Phone settings button"), Power("Power button")
}

/** The sliders to choose from; [stream] is the sound's `AudioManager.STREAM_*`. */
enum class SliderKind(val label: String, val stream: Int = -1) {
    Brightness("Brightness"), Media("Media volume", 3), Ring("Ring volume", 2), Notifications("Notification volume", 5), Alarm("Alarm volume", 4), Call("Call volume", 0);

    companion object {
        val Default = listOf(Brightness, Media)
        const val NONE = "-"

        /** Names joined by commas; nothing stored is [Default], [NONE] is none at all. */
        fun parse(stored: String): List<SliderKind> =
            if (stored.isBlank()) Default else stored.split(',').mapNotNull { name -> entries.firstOrNull { it.name == name } }.distinct().sorted()

        fun store(kinds: Collection<SliderKind>): String = if (kinds.isEmpty()) NONE else kinds.sorted().joinToString(",") { it.name }
    }
}

enum class CoverShape(val label: String) { Rounded("Rounded"), Square("Square"), Record("Round, turning like a record") }
enum class SeekStyle(val label: String) { Wave("Wave"), Line("Line"), Bar("Thick bar") }
enum class PlayerBack(val label: String, val description: String) {
    Card("Like the other cards", "The style's own card."),
    Song("The song's colours", "A wash of the cover's colour."),
}

/** What the music player can show. */
enum class PlayerBit(val label: String) {
    Cover("Cover"), Queue("Up next button"), Output("Where the sound plays"), Extras("Like and shuffle"), Seek("Seek bar"), Times("Times beside it")
}

enum class NoteDensity(val label: String, val pad: Int) { Compact("Compact", 6), Normal("Normal", 11), Roomy("Roomy", 16) }

/** What notifications can show. */
enum class NoteBit(val label: String) {
    Chips("Buttons for each kind"), Titles("Headings"), App("App and time"), Pictures("Pictures"), Replies("Reply button"), Codes("Copy code button"), ClearAll("Clear all")
}

enum class QuietNotes(val label: String, val description: String) {
    Shown("Shown", "At the end of the list."),
    Folded("Folded", "One line at the end; tap it to see them."),
    Hidden("Hidden", "Left out here. They stay in the phone's own panel."),
}

/** What swiping a notification away does. */
enum class NoteSwipe(val label: String) { Clear("Clear it"), Snooze("Snooze it"), Nothing("Nothing") }

/** How long a swipe that snoozes puts a notification away for. */
enum class SnoozeFor(val label: String, val minutes: Int) {
    Quarter("15 minutes", 15), Half("Half an hour", 30), Hour("An hour", 60), TwoHours("2 hours", 120), FourHours("4 hours", 240), Day("A day", 24 * 60);

    companion object {
        /** When one put away for [minutes] is back, as the panels say it. */
        fun told(minutes: Int): String = when {
            minutes < 60 -> "Back in $minutes minutes"
            minutes < 120 -> "Back in an hour"
            minutes < 24 * 60 -> "Back in ${minutes / 60} hours"
            else -> "Back tomorrow"
        }
    }
}

enum class HapticStrength(val label: String) { Light("Light"), Normal("Normal"), Strong("Strong") }

/** Things that can be left out, stored by name: what isn't stored shows, so a new one does too. */
object HiddenBits {
    fun <E : Enum<E>> parse(stored: String, all: List<E>): Set<E> = stored.split(',').mapNotNull { name -> all.firstOrNull { it.name == name.trim() } }.toSet()
    fun <E : Enum<E>> store(hidden: Collection<E>): String = hidden.sorted().joinToString(",") { it.name }
}

/** Stores the parts' order and which are hidden: names joined by commas, a hidden one after a `-`. */
object ShadeParts {
    val Default = ShadePart.entries.map { it to true }

    fun parse(stored: String): List<Pair<ShadePart, Boolean>> {
        val read = stored.split(',').mapNotNull { raw ->
            val name = raw.trim()
            ShadePart.entries.firstOrNull { it.name == name.removePrefix("-") }?.let { it to !name.startsWith("-") }
        }.distinctBy { it.first }
        // A part this version added, or one lost from the setting: at its usual place, shown.
        return read + Default.filter { (part, _) -> read.none { it.first == part } }
    }

    fun store(parts: List<Pair<ShadePart, Boolean>>): String = parts.joinToString(",") { (part, on) -> if (on) part.name else "-${part.name}" }
}
