package com.tx24.spicyplayer.shade.lock

/** What the screen is doing: off, showing Android's own always-on display, or on. */
enum class ScreenLight { Off, Dozing, On }

/** What decides whether the lock panel is up ([LockRules]). */
data class LockFacts(
    /** Switched on in the settings. */
    val on: Boolean = false,
    /** Android's lock screen is up, whatever is over it. */
    val locked: Boolean = false,
    val light: ScreenLight = ScreenLight.On,
    /** Something else is over the lock screen: a call, an alarm, the camera, the power menu, Oneiro's cover. */
    val covered: Boolean = false,
    /** Out of the way on purpose: Android is asking for the PIN, or its own quick settings are down. */
    val aside: Boolean = false,
    /** The app's own always-on display is on its way: black until it's there, so Android's lock screen isn't seen first. */
    val coming: Boolean = false,
    /** And it's up. */
    val alwaysOn: Boolean = false,
)

enum class LockStance {
    /** Not there at all. */
    Gone,
    /** There with nothing to see, while an always-on display shows. */
    Clear,
    /** Black, with the screen off: the first thing there as it comes on, so the phone's own lock screen isn't. */
    Dark,
    Shown,
}

/** When the lock panel is up. Plain Kotlin, so it's tested without a phone. */
object LockRules {
    fun stance(facts: LockFacts): LockStance = when {
        !facts.on || facts.aside -> LockStance.Gone
        // Kept at hand under the always-on display, to be there in the very frame in which that goes.
        facts.alwaysOn -> LockStance.Clear
        // Off, locked or on its way there: black, whatever was on screen before.
        facts.coming || facts.light == ScreenLight.Off -> LockStance.Dark
        !facts.locked || facts.covered -> LockStance.Gone
        facts.light == ScreenLight.Dozing -> LockStance.Clear
        else -> LockStance.Shown
    }

    /** One of the phone's windows, as an accessibility service is told of it. */
    data class Seen(
        val kind: Kind,
        /** One of this app's. */
        val own: Boolean = false,
        val focused: Boolean = false,
        /** Android's lock screen and notification shade: one window. */
        val lockScreen: Boolean = false,
        /** Takes up a good part of the screen. */
        val large: Boolean = false,
    )

    enum class Kind { App, System, Keyboard, Other }

    /**
     * Whether something came up over the lock screen that the panel mustn't hide. An app's screen
     * shows there only when Android lets it: a call, an alarm, the camera, a map on its way. This
     * app's own ones are known of already. A window of Android's own that took the focus is the
     * power menu, an Emergency screen or the like.
     */
    fun covered(windows: List<Seen>): Boolean = windows.any {
        when (it.kind) {
            Kind.App -> !it.own
            Kind.Keyboard -> true
            Kind.System -> it.focused && it.large && !it.lockScreen
            Kind.Other -> false
        }
    }

    /** What it was, for the log: which kind of window [covered] went by. */
    fun coveredBy(windows: List<Seen>): Kind? = windows.firstOrNull { covered(listOf(it)) }?.kind

    /** On Android's lock screen, by the name of something seen on it: it's asking for the PIN, or its own panel is down. */
    fun busy(name: String?): Boolean = name in BUSY

    /** What needn't be gone into for that: the lock screen as it usually is, and the notifications. */
    fun usual(name: String?): Boolean = name in USUAL

    /**
     * Names in the lock screen that Android draws with Compose (the "scene container", in the
     * Android 17 betas). They're no views, so they can't be looked up: only met on the way through.
     */
    private val BUSY = setOf(
        "element:BouncerContent", "bouncer_root", "bouncer_text_entry", "pinEntry", "pin_pad_grid",
        "quick_settings_panel", "expanded_qs_scroll_view", "qs_footer_actions", "shade_header_root",
    )
    private val USUAL = setOf("element:lockscreen", "keyguard_root_view", "notification_stack_scroller", "shared_notification_container")

    /** Whose an app's window is. Its [title] says so at once; the window itself, asked by [ask], answers only once its app isn't busy starting. */
    fun ours(title: String?, titles: Set<String>, ask: () -> Boolean): Boolean =
        if (title.isNullOrBlank() || titles.isEmpty()) ask() else title in titles
}

/**
 * Which of Android's windows its lock screen is. It's one window for as long as the phone runs,
 * so once told apart it's known by its number. It must not be missed: a window of Android's with
 * the focus that isn't the lock screen is something over it, and the panel goes.
 */
class LockScreenWindow {
    var id = NONE
        private set

    /**
     * Whether window [window] is the lock screen. [title] is Android's name for it, where it gives
     * one; [root] the id of the view all of it is in; [marks] looks for views only the lock screen
     * has. With none of those to go by it's what has the focus [justOn] the screen: whatever else
     * was open there went as the screen went off.
     */
    fun isIt(window: Int, title: String?, root: () -> String?, marks: () -> Boolean, justOn: Boolean): Boolean {
        if (window == id) return true
        val it = title == TITLE || root() in ROOTS || marks() || id == NONE && justOn
        if (it) id = window
        return it
    }

    companion object {
        const val NONE = -1
        const val TITLE = "NotificationShade"
        val ROOTS = setOf("scene_window_root", "legacy_window_root")
    }
}
