package com.starrynight.paperkite.data.preference

import android.content.Context
import android.content.SharedPreferences
import com.starrynight.paperkite.util.Constants

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("paperkite_prefs", Context.MODE_PRIVATE)

    var autoMonitor: Boolean
        get() = prefs.getBoolean(Constants.PREF_AUTO_MONITOR, Constants.DEFAULT_MONITOR)
        set(value) = prefs.edit().putBoolean(Constants.PREF_AUTO_MONITOR, value).apply()

    var monitorInterval: Long
        get() = prefs.getLong(Constants.PREF_MONITOR_INTERVAL, Constants.DEFAULT_INTERVAL)
        set(value) = prefs.edit().putLong(Constants.PREF_MONITOR_INTERVAL, value).apply()

    var recordLimit: Int
        get() = prefs.getInt(Constants.PREF_RECORD_LIMIT, Constants.DEFAULT_LIMIT)
        set(value) = prefs.edit().putInt(Constants.PREF_RECORD_LIMIT, value).apply()

    var showNotification: Boolean
        get() = prefs.getBoolean(Constants.PREF_SHOW_NOTIFICATION, Constants.DEFAULT_NOTIFICATION)
        set(value) = prefs.edit().putBoolean(Constants.PREF_SHOW_NOTIFICATION, value).apply()

    var autoCleanDays: Int
        get() = prefs.getInt(Constants.PREF_AUTO_CLEAN_DAYS, Constants.DEFAULT_CLEAN_DAYS)
        set(value) = prefs.edit().putInt(Constants.PREF_AUTO_CLEAN_DAYS, value).apply()

    var sortField: String
        get() = prefs.getString(Constants.PREF_SORT_FIELD, Constants.DEFAULT_SORT_FIELD)!!
        set(value) = prefs.edit().putString(Constants.PREF_SORT_FIELD, value).apply()

    var sortOrder: String
        get() = prefs.getString(Constants.PREF_SORT_ORDER, Constants.DEFAULT_SORT_ORDER)!!
        set(value) = prefs.edit().putString(Constants.PREF_SORT_ORDER, value).apply()

    fun getSearchHistory(): List<String> {
        val set = prefs.getStringSet(Constants.PREF_SEARCH_HISTORY, emptySet()) ?: emptySet()
        return set.toList()
    }

    fun addSearchHistory(keyword: String) {
        val trimmed = keyword.trim()
        if (trimmed.isEmpty()) return
        val list = getSearchHistory().toMutableList()
        list.remove(trimmed)
        list.add(0, trimmed)
        if (list.size > Constants.SEARCH_HISTORY_MAX) {
            list.removeAt(list.size - 1)
        }
        prefs.edit().putStringSet(Constants.PREF_SEARCH_HISTORY, list.toSet()).apply()
    }

    fun clearSearchHistory() {
        prefs.edit().putStringSet(Constants.PREF_SEARCH_HISTORY, emptySet()).apply()
    }

    var accessibilityEnabled: Boolean
        get() = prefs.getBoolean("accessibility_enabled", false)
        set(value) = prefs.edit().putBoolean("accessibility_enabled", value).apply()
}
