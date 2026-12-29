package com.tx24.spicyplayer.backup

import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Settings as one line of text that can be kept or sent to someone: [mark], then each setting's key
 * with its value and what kind that is (`Mark?big=btrue&size=i12&name=sHi`). Only keys that
 * [belongs] lets through go in or come back out.
 */
internal class SettingsLine(private val mark: String, private val belongs: (String) -> Boolean) {
    fun encode(choices: Map<String, Any>): String = choices.filterKeys(belongs).toSortedMap().entries.joinToString("&", "$mark?") { (key, value) ->
        val kind = when (value) { is Boolean -> 'b'; is Int -> 'i'; else -> 's' }
        "$key=$kind${URLEncoder.encode(value.toString(), "UTF-8")}"
    }

    /** What [encode] wrote, or null when [text] is something else. */
    fun decode(text: String): Map<String, Any>? {
        val line = text.trim()
        if (!line.startsWith("$mark?") || line.length > 20_000) return null
        return line.removePrefix("$mark?").split('&').mapNotNull { pair ->
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            if (!belongs(key) || value.isEmpty()) return@mapNotNull null
            val said = runCatching { URLDecoder.decode(value.drop(1), "UTF-8") }.getOrNull() ?: return@mapNotNull null
            val read: Any? = when (value[0]) { 'b' -> said.toBooleanStrictOrNull(); 'i' -> said.toIntOrNull(); 's' -> said; else -> null }
            read?.let { key to it }
        }.toMap()
    }
}
