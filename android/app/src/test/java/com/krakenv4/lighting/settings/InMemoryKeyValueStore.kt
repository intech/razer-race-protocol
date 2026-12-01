package com.krakenv4.lighting.settings

/** In-memory storage for JVM tests; behaves like SharedPreferences without Android. */
class InMemoryKeyValueStore(
    private val values: MutableMap<String, Any> = mutableMapOf()
) : KeyValueStore {
    override fun getInt(key: String, defaultValue: Int): Int = values[key] as? Int ?: defaultValue

    override fun putInt(key: String, value: Int) {
        values[key] = value
    }

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        values[key] as? Boolean ?: defaultValue

    override fun putBoolean(key: String, value: Boolean) {
        values[key] = value
    }
}
