package com.voxly.core.util

import android.content.SharedPreferences

/**
 * In-memory [SharedPreferences] fake for JVM unit tests.
 *
 * Chains `edit().putX().commit()/apply()` and round-trips values, which
 * MockK's relaxed mocks cannot do (they return null / no-op). Used by
 * [CrashReporterTest] to exercise the crash-report state machine without
 * touching real disk or Android framework code.
 */
class InMemorySharedPreferences : SharedPreferences {

    private val store = LinkedHashMap<String, Any?>()
    private val listeners = mutableSetOf<SharedPreferences.OnSharedPreferenceChangeListener>()

    override fun getAll(): MutableMap<String, *> = LinkedHashMap(store)

    override fun getString(key: String, defValue: String?): String? =
        store[key] as? String ?: defValue

    override fun getStringSet(key: String, defValue: MutableSet<String>?): MutableSet<String>? =
        store[key] as? MutableSet<String> ?: defValue

    override fun getInt(key: String, defValue: Int): Int = store[key] as? Int ?: defValue

    override fun getLong(key: String, defValue: Long): Long = store[key] as? Long ?: defValue

    override fun getFloat(key: String, defValue: Float): Float = store[key] as? Float ?: defValue

    override fun getBoolean(key: String, defValue: Boolean): Boolean =
        store[key] as? Boolean ?: defValue

    override fun contains(key: String): Boolean = store.containsKey(key)

    override fun edit(): SharedPreferences.Editor = InMemoryEditor()

    override fun registerOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        listeners.add(listener)
    }

    override fun unregisterOnSharedPreferenceChangeListener(
        listener: SharedPreferences.OnSharedPreferenceChangeListener
    ) {
        listeners.remove(listener)
    }

    private inner class InMemoryEditor : SharedPreferences.Editor {
        private val pending = LinkedHashMap<String, Any?>()
        private val removed = mutableSetOf<String>()

        override fun putString(key: String, value: String?): SharedPreferences.Editor {
            pending[key] = value
            return this
        }

        override fun putStringSet(
            key: String,
            values: MutableSet<String>?
        ): SharedPreferences.Editor {
            pending[key] = values
            return this
        }

        override fun putInt(key: String, value: Int): SharedPreferences.Editor {
            pending[key] = value
            return this
        }

        override fun putLong(key: String, value: Long): SharedPreferences.Editor {
            pending[key] = value
            return this
        }

        override fun putFloat(key: String, value: Float): SharedPreferences.Editor {
            pending[key] = value
            return this
        }

        override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor {
            pending[key] = value
            return this
        }

        override fun remove(key: String): SharedPreferences.Editor {
            removed.add(key)
            return this
        }

        override fun clear(): SharedPreferences.Editor {
            pending.clear()
            removed.clear()
            store.clear()
            return this
        }

        override fun commit(): Boolean {
            applyPending()
            return true
        }

        override fun apply() {
            applyPending()
        }

        private fun applyPending() {
            removed.forEach { store.remove(it) }
            removed.clear()
            pending.forEach { (k, v) -> store[k] = v }
            pending.clear()
            listeners.forEach {
                it.onSharedPreferenceChanged(this@InMemorySharedPreferences, "")
            }
        }
    }
}
