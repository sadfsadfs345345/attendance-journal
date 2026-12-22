package com.attendance.app.data

import android.content.Context
import com.attendance.shared.JournalStore
import com.attendance.shared.KeyValueStore

/**
 * Локальное хранилище на SharedPreferences. Формат ключей общий с Windows —
 * см. com.attendance.shared.JournalStore.
 */
class NativeAttendanceStore(context: Context) : KeyValueStore {
    private val prefs = context.getSharedPreferences("attendance_records", Context.MODE_PRIVATE)

    override fun get(key: String): String? = prefs.getString(key, null)

    override fun put(key: String, value: String) {
        prefs.edit().putString(key, value).apply()
    }

    override fun remove(key: String) {
        prefs.edit().remove(key).apply()
    }

    override fun allKeys(): Set<String> = prefs.all.keys.toSet()

    /** Единый журнал: отметки, архив и студенты. */
    val journal: JournalStore = JournalStore(this)
}
