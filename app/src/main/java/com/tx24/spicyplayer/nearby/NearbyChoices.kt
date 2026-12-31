package com.tx24.spicyplayer.nearby

import android.content.SharedPreferences

/** How long the listening goes on without hearing music before it stops by itself. */
internal enum class NearbyStop(val label: String, val ms: Long) {
    TenMinutes("10 minutes", 10 * 60_000L),
    HalfHour("30 minutes", 30 * 60_000L),
    Hour("1 hour", 60 * 60_000L),
    ThreeHours("3 hours", 3 * 60 * 60_000L),
    Never("Never", Long.MAX_VALUE);

    companion object {
        const val PREF = "nearbyStop"
        fun from(prefs: SharedPreferences) = runCatching { valueOf(prefs.getString(PREF, HalfHour.name)!!) }.getOrDefault(HalfHour)
    }
}

/** How often the microphone opens while the lyrics run, to keep them in time and notice another song. */
internal enum class NearbyCheck(val label: String, val ms: Long) {
    Often("10 seconds", 10_000L),
    Usual("20 seconds", 20_000L),
    Seldom("45 seconds", 45_000L),
    Rarely("90 seconds", 90_000L);

    companion object {
        const val PREF = "nearbyCheck"
        fun from(prefs: SharedPreferences) = runCatching { valueOf(prefs.getString(PREF, Usual.name)!!) }.getOrDefault(Usual)
    }
}
