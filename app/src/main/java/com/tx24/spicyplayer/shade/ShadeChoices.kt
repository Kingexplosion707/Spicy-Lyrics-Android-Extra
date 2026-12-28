package com.tx24.spicyplayer.shade

/** What the control centre is made of: how its cards, tiles and sliders look. */
enum class ShadeStyle(val label: String, val description: String) {
    LiquidGlass("Liquid glass", "Clear, thick glass that bends what's behind it at its edges."),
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
enum class ShadeMotion(val label: String) { Cascade("Cascade"), Slide("Slide"), Bloom("Bloom"), Fade("Fade") }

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
    Off("Nothing"), Lock("Lock the phone"), Lyrics("Open the lyrics"), PlayPause("Play or pause"), Flashlight("Flashlight"), Screenshot("Screenshot")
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
