package com.tx24.spicyplayer.shade.system

/**
 * What the control centre never covers or gets in front of: Android's Emergency screens, and the
 * cover the Oneiro blocker puts over an app it closes. Told each window that comes up, by its
 * app and class. Plain Kotlin, so it's tested without a phone.
 */
internal class Keepout {
    var covered = false
        private set

    /** A window of [pkg] came to the front; true when [covered] changed. */
    fun windowCame(pkg: String, className: String): Boolean {
        val was = covered
        covered = when {
            pkg in EMERGENCY || EMERGENCY_WORDS.any { it in className } -> true
            pkg == ONEIRO -> COVER in className
            // Keyboards, the volume panel and the like come up over whatever is there without replacing it.
            !className.contains("Activity") && !className.contains("Launcher") -> covered
            else -> false
        }
        return covered != was
    }

    private companion object {
        const val ONEIRO = "app.oneiro"
        const val COVER = "BlockActivity"
        val EMERGENCY = setOf("com.android.emergency", "com.google.android.apps.safetyhub.emergency")
        val EMERGENCY_WORDS = listOf("EmergencyDialer", "EmergencySos", "EmergencyAction", "EmergencyCountdown")
    }
}
