package com.starrynight.paperkite.util

object Constants {
    const val DB_NAME = "clipboard.db"
    const val TABLE_CLIPBOARD = "clipboard_history"
    const val TABLE_TAG = "tags"
    const val TABLE_RECORD_TAG = "record_tags"

    // SharedPreferences keys
    const val PREF_AUTO_MONITOR = "auto_monitor"
    const val PREF_MONITOR_INTERVAL = "monitor_interval"
    const val PREF_RECORD_LIMIT = "record_limit"
    const val PREF_SHOW_NOTIFICATION = "show_notification"
    const val PREF_AUTO_CLEAN_DAYS = "auto_clean_days"
    const val PREF_SORT_FIELD = "sort_field"
    const val PREF_SORT_ORDER = "sort_order"
    const val PREF_SEARCH_HISTORY = "search_history"

    // Defaults
    const val DEFAULT_MONITOR = true
    const val DEFAULT_INTERVAL = 5000L
    const val DEFAULT_LIMIT = 500
    const val DEFAULT_NOTIFICATION = true
    const val DEFAULT_CLEAN_DAYS = 30
    const val DEFAULT_SORT_FIELD = "created_at"
    const val DEFAULT_SORT_ORDER = "desc"

    const val SEARCH_HISTORY_MAX = 20
    const val PAGE_SIZE = 30

    // Notification
    const val NOTIFICATION_CHANNEL_ID = "clipboard_monitor"
    const val NOTIFICATION_CHANNEL_NAME = "剪切板捕获"
    const val NOTIFICATION_ID = 1001

    // Sort
    const val SORT_FIELD_CREATED = "created_at"
    const val SORT_FIELD_LENGTH = "length"
    const val SORT_ORDER_DESC = "desc"
    const val SORT_ORDER_ASC = "asc"

    // Interval options (ms)
    val INTERVAL_VALUES = longArrayOf(3000, 5000, 10000, 30000, 60000, 120000, 300000, 600000)
    val INTERVAL_LABELS = arrayOf("3秒", "5秒", "10秒", "30秒", "1分钟", "2分钟", "5分钟", "10分钟")

    // Limit options
    val LIMIT_VALUES = intArrayOf(100, 500, 1000, 0)
    val LIMIT_LABELS = arrayOf("100", "500", "1000", "无限制")
    val RECORD_LIMIT_VALUES = LIMIT_VALUES
    val RECORD_LIMIT_LABELS = LIMIT_LABELS

    // Clean day options
    val CLEAN_DAY_VALUES = intArrayOf(7, 14, 30)
    val CLEAN_DAY_LABELS = arrayOf("7天", "14天", "30天")
    val CLEAN_DAYS_VALUES = CLEAN_DAY_VALUES
    val CLEAN_DAYS_LABELS = CLEAN_DAY_LABELS
}
