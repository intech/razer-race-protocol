package com.krakenv4.lighting.settings

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Checks the adapter against the real `SharedPreferences` interface with a fake
 * implementation. The test exists because of a specific bug: without
 * `this@asKeyValueStore`, `getInt` inside the anonymous object calls itself —
 * infinite recursion and a `StackOverflowError` on the first app launch.
 */
class PrefsKeyValueStoreTest {

    @Test
    fun `reads do not recurse and return the stored value`() {
        val prefs = FakeSharedPreferences()
        prefs.edit().putInt("brightness_percent", 42).putBoolean("auto_connect", false).apply()

        val store: KeyValueStore = prefs.asKeyValueStore()

        assertEquals(42, store.getInt("brightness_percent", 100))
        assertFalse(store.getBoolean("auto_connect", true))
    }

    @Test
    fun `writes through the adapter land in SharedPreferences`() {
        val prefs = FakeSharedPreferences()
        val store: KeyValueStore = prefs.asKeyValueStore()

        store.putInt("brightness_percent", 15)
        store.putBoolean("auto_connect", true)

        assertEquals(15, prefs.getInt("brightness_percent", 0))
        assertTrue(prefs.getBoolean("auto_connect", false))
    }

    @Test
    fun `missing keys yield the defaults`() {
        val store: KeyValueStore = FakeSharedPreferences().asKeyValueStore()
        assertEquals(100, store.getInt("missing", 100))
        assertTrue(store.getBoolean("missing", true))
    }
}

/** Minimal implementation of the `SharedPreferences` interface on a plain map. */
private class FakeSharedPreferences : SharedPreferences {
    private val values = mutableMapOf<String, Any?>()

    override fun getAll(): MutableMap<String, *> = values.toMutableMap()

    override fun getString(key: String, defValue: String?): String? =
        values[key] as? String ?: defValue

    override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
        @Suppress("UNCHECKED_CAST")
        (values[key] as? MutableSet<String>) ?: defValues

    override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue

    override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue

    override fun getFloat(key: String, defValue: Float): Float =
        values[key] as? Float ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        values[key] as? Boolean ?: defValue

    override fun contains(key: String): Boolean = values.containsKey(key)

    override fun edit(): SharedPreferences.Editor = FakeEditor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener?
    ) = Unit

    private inner class FakeEditor : SharedPreferences.Editor {
        private val pending = mutableMapOf<String, Any?>()
        private val removed = mutableSetOf<String>()

        override fun putString(key: String, value: String?): SharedPreferences.Editor =
            applyChange(key, value)

        override fun putStringSet(
            key: String,
            values: MutableSet<String>?
        ): SharedPreferences.Editor = applyChange(key, values)

        override fun putInt(key: String, value: Int): SharedPreferences.Editor =
            applyChange(key, value)

        override fun putLong(key: String, value: Long): SharedPreferences.Editor =
            applyChange(key, value)

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor =
            applyChange(key, value)

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor =
            applyChange(key, value)

        override fun remove(key: String): SharedPreferences.Editor {
            removed += key
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            pending.clear()
            removed += values.keys
            return this
        }

        override fun commit(): Boolean {
            flush()
            return true
        }

        override fun apply() = flush()

        private fun applyChange(key: String, value: Any?): SharedPreferences.Editor {
            pending[key] = value
            removed -= key
            return this
        }

        private fun flush() {
            values.keys.removeAll(removed)
            values.putAll(pending)
            pending.clear()
            removed.clear()
        }
    }
}
