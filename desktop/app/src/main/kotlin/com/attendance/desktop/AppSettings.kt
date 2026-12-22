package com.attendance.desktop

import com.attendance.shared.JournalStore
import com.attendance.shared.KeyValueStore
import java.util.prefs.Preferences

/** Обёртка Preferences для общего JournalStore. */
private class PreferencesKeyValueStore(private val prefs: Preferences) : KeyValueStore {
    override fun get(key: String): String? = prefs.get(key, null)
    override fun put(key: String, value: String) { prefs.put(key, value) }
    override fun remove(key: String) { prefs.remove(key) }
    override fun allKeys(): Set<String> = prefs.keys().toSet()
}

object AppSettings {
    private val prefs: Preferences = Preferences.userRoot().node("com/attendance/journal")
    private val kv = PreferencesKeyValueStore(prefs)

    /** Единый журнал: отметки, архив и студенты в общем формате с Android. */
    val journal: JournalStore = JournalStore(kv)

    var serverUrl: String
        get() = prefs.get("server_url", "https://your-backend.example.com/api/v1/")
        set(v) { prefs.put("server_url", v) }

    var retentionDays: String
        get() = prefs.get("retention_days", "30")
        set(v) { prefs.put("retention_days", v) }

    var darkTheme: Boolean
        get() = prefs.getBoolean("dark_theme", false)
        set(v) { prefs.putBoolean("dark_theme", v) }

    var notifications: Boolean
        get() = prefs.getBoolean("notifications", true)
        set(v) { prefs.putBoolean("notifications", v) }
}
