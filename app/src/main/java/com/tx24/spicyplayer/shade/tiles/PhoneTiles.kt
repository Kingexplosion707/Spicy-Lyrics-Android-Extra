package com.tx24.spicyplayer.shade.tiles

/** Reads what Android's own status pages say, for what it tells no app directly. Plain Kotlin. */
object PhoneTiles {
    private val TILE = Regex("""spec=custom\(([^)]+)\)""")
    private val STATE = Regex("""[,\[]state=(\d)""")
    private val DETAIL = Regex(""",secondaryLabel=(.*?),contentDescription=""")
    private val SENSOR = Regex("""\bsensor\s*=\s*(\d+)""")
    private val BLOCKED = Regex("""\b(state_type\s*=\s*1|is_enabled\s*=\s*true)\b""")
    private val NETWORK = Regex("connected to \"(.+)\"")

    /** The network's name in a `cmd wifi status`, which says: Wifi is connected to "Name". */
    fun network(status: String): String? = NETWORK.find(status)?.groupValues?.get(1)

    /**
     * Other apps' tiles in Android's panel, by component in its short form: `dumpsys activity
     * service com.android.systemui/.SystemUIService QSTileHost` has a line for each, with
     * `spec=custom(package/class)`, `secondaryLabel=` and `state=` (2 on, 1 off, 0 can't be used).
     */
    fun read(dump: String): Map<String, TileFace> = dump.lineSequence().mapNotNull { line ->
        val name = TILE.find(line)?.groupValues?.get(1) ?: return@mapNotNull null
        val state = STATE.find(line)?.groupValues?.get(1)?.toInt() ?: return@mapNotNull null
        val detail = DETAIL.find(line)?.groupValues?.get(1)?.takeIf { it.isNotBlank() && it != "null" }
        short(name) to TileFace(on = state == 2, detail = detail, missing = state == 0)
    }.toMap()

    /** `package/package.Class` as `package/.Class`, the way tiles are stored here. */
    fun short(component: String): String {
        val pkg = component.substringBefore('/')
        val cls = component.substringAfter('/')
        return if (cls.startsWith("$pkg.")) "$pkg/${cls.removePrefix(pkg)}" else component
    }

    /**
     * The sensors blocked for every app in a `dumpsys sensor_privacy`: 1 the microphone, 2 the
     * camera. Each `sensor=` is followed by its own toggles, where `state_type=1` is blocked.
     */
    fun blockedSensors(dump: String): Set<Int> {
        val found = SENSOR.findAll(dump).toList()
        return found.mapIndexedNotNull { i, at ->
            val part = dump.substring(at.range.last, found.getOrNull(i + 1)?.range?.first ?: dump.length)
            at.groupValues[1].toInt().takeIf { BLOCKED.containsMatchIn(part) }
        }.toSet()
    }
}
