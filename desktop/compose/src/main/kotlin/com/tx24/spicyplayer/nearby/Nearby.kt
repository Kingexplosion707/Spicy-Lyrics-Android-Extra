package com.tx24.spicyplayer.nearby

import android.content.Context
import android.media.session.MediaSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow

// The desktop stand-ins for :app's nearby/: listening to the music in the room is the phone's.

internal data class SongName(val title: String, val artist: String)

internal data class NearbyStatus(val on: Boolean = false, val title: String = "Off", val text: String = "", val following: Boolean = false)

internal object NearbyService {
    const val PREF_NUDGE = "nearbyNudge"
    const val PREF_ASK = "nearbyAsk"
    const val PREF_KEEP = "nearbyKeep"
    const val NUDGE_MOST_MS = 2_000
    const val available = false
    val status: StateFlow<NearbyStatus> = MutableStateFlow(NearbyStatus())
    val messages: Flow<String> = emptyFlow()
}

internal enum class NearbyStop {
    HalfHour;

    companion object { const val PREF = "nearbyStop" }
}

internal enum class NearbyCheck {
    Usual;

    companion object { const val PREF = "nearbyCheck" }
}

internal object NearbyStartActivity {
    fun set(context: Context, on: Boolean) = Unit
}

internal object NearbySong {
    val token: MediaSession.Token? get() = null
    val name: SongName? get() = null
}
