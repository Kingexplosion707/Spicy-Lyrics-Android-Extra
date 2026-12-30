package com.tx24.spicyplayer.shade.lock

/** What's behind the lock panel. Android keeps the phone's own lock screen wallpaper from apps. */
enum class LockBack(val label: String, val description: String) {
    Auto("Song, then your picture", "The song's Canvas or cover while there's music, else the picture below, else your wallpaper's colours."),
    Picture("Your picture", "The picture below, or your wallpaper's colours without one."),
    Colours("Wallpaper colours", "A soft blend of the colours Android takes from your wallpaper."),
    Black("Black", "The easiest on an OLED screen's battery."),
}
