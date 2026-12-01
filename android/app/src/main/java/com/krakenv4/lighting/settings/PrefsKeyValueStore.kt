package com.krakenv4.lighting.settings

import android.content.SharedPreferences

/** Adapter from `SharedPreferences` to [KeyValueStore]; writes are async (`apply`). */
fun SharedPreferences.asKeyValueStore(): KeyValueStore = object : KeyValueStore {
    // Without an explicit this@asKeyValueStore, getInt/getBoolean resolves to members
    // of the anonymous object itself — infinite recursion and a StackOverflow.
    override fun getInt(key: String, defaultValue: Int): Int =
        this@asKeyValueStore.getInt(key, defaultValue)

    override fun putInt(key: String, value: Int) =
        this@asKeyValueStore.edit().putInt(key, value).apply()

    override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
        this@asKeyValueStore.getBoolean(key, defaultValue)

    override fun putBoolean(key: String, value: Boolean) =
        this@asKeyValueStore.edit().putBoolean(key, value).apply()
}
