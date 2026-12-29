package com.tx24.spicyplayer.ui.settings

import android.content.SharedPreferences

/** Preferences held in memory; one that holds the wrong type for a key throws, as Android's do. */
internal class StoredPrefs(values: Map<String, Any> = emptyMap()) : SharedPreferences {
    val stored = values.toMutableMap()

    override fun getAll(): Map<String, *> = stored.toMap()
    override fun getString(key: String, defValue: String?) = stored[key]?.let { it as String } ?: defValue
    override fun getStringSet(key: String, defValues: MutableSet<String>?) =
        @Suppress("UNCHECKED_CAST") (stored[key] as Set<String>?)?.toMutableSet() ?: defValues
    override fun getInt(key: String, defValue: Int) = stored[key]?.let { it as Int } ?: defValue
    override fun getLong(key: String, defValue: Long) = stored[key]?.let { it as Long } ?: defValue
    override fun getFloat(key: String, defValue: Float) = stored[key]?.let { it as Float } ?: defValue
    override fun getBoolean(key: String, defValue: Boolean) = stored[key]?.let { it as Boolean } ?: defValue
    override fun contains(key: String) = key in stored
    override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

    override fun edit() = object : SharedPreferences.Editor {
        private val put = mutableMapOf<String, Any>()
        private val gone = mutableSetOf<String>()
        private fun put(key: String, value: Any?) = apply { if (value == null) gone += key else put[key] = value }
        override fun putString(key: String, value: String?) = put(key, value)
        override fun putStringSet(key: String, values: MutableSet<String>?) = put(key, values)
        override fun putInt(key: String, value: Int) = put(key, value)
        override fun putLong(key: String, value: Long) = put(key, value)
        override fun putFloat(key: String, value: Float) = put(key, value)
        override fun putBoolean(key: String, value: Boolean) = put(key, value)
        override fun remove(key: String) = apply { gone += key }
        override fun clear() = apply { gone += stored.keys }
        override fun commit(): Boolean {
            // Removals go first, as Android has it.
            stored -= gone
            stored += put
            return true
        }
        override fun apply() { commit() }
    }
}
