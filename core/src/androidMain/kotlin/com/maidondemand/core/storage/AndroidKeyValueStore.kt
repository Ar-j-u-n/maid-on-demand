package com.maidondemand.core.storage

import android.content.Context

class AndroidKeyValueStore(context: Context, name: String = "maid_on_demand") : KeyValueStore {
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)
    override fun getString(key: String): String? = prefs.getString(key, null)
    // commit() rather than apply(): the fake backend's state must be on disk before we report success,
    // or a process kill right after "Booking confirmed" could lose the booking.
    override fun putString(key: String, value: String) { prefs.edit().putString(key, value).commit() }
    override fun remove(key: String) { prefs.edit().remove(key).commit() }
}
