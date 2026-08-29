package com.starrynight.paperkite.data.preference

import android.content.Context
import android.content.SharedPreferences
import com.starrynight.paperkite.util.Constants

class AppPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("paperkite_prefs", Context.MODE_PRIVATE)

    var autoMonitor: Boolean
        get() = prefs.getBoolean(Constants.PREF_AUTO_MONITOR, Constants.DEFAULT_MONITOR)
        set(value) {
            prefs.edit().putBoolean(Constants.PREF_AUTO_MONITOR, value).apply()
        }

    var recordLimit: Int
        get() = prefs.getInt(Constants.PREF_RECORD_LIMIT, Constants.DEFAULT_LIMIT)
        set(value) {
            prefs.edit().putInt(Constants.PREF_RECORD_LIMIT, value).apply()
        }

    var autoCleanDays: Int
        get() = prefs.getInt(Constants.PREF_AUTO_CLEAN_DAYS, Constants.DEFAULT_CLEAN_DAYS)
        set(value) {
            prefs.edit().putInt(Constants.PREF_AUTO_CLEAN_DAYS, value).apply()
        }

    var clipboardPollInterval: Long
        get() = prefs.getLong(Constants.PREF_CLIPBOARD_POLL_INTERVAL, Constants.CLIPBOARD_POLL_INTERVAL_MS)
        set(value) {
            prefs.edit().putLong(Constants.PREF_CLIPBOARD_POLL_INTERVAL, value).apply()
        }

    var sortField: String
        get() = prefs.getString(Constants.PREF_SORT_FIELD, Constants.DEFAULT_SORT_FIELD)!!
        set(value) {
            prefs.edit().putString(Constants.PREF_SORT_FIELD, value).apply()
        }

    var sortOrder: String
        get() = prefs.getString(Constants.PREF_SORT_ORDER, Constants.DEFAULT_SORT_ORDER)!!
        set(value) {
            prefs.edit().putString(Constants.PREF_SORT_ORDER, value).apply()
        }

    /**
     * 搜索历史按「最近使用在前」的固定顺序存取。
     * 不用 putStringSet/getStringSet：Set 不保序，取回顺序是哈希序。
     * 这里用一个分隔符串起来（Unit Separator 几乎不可能出现在关键词里）。
     */
    fun getSearchHistory(): List<String> {
        // 旧版本曾用 putStringSet 存储（HashSet），此处用 prefs.all 判型读取，
        // 避免 getString 直接读旧值抛 ClassCastException 导致搜索页闪退。
        val value = prefs.all[Constants.PREF_SEARCH_HISTORY] ?: return emptyList()
        return when (value) {
            is String -> if (value.isEmpty()) emptyList()
                else value.split(Constants.SEARCH_HISTORY_SEP).filter { it.isNotEmpty() }
            is Set<*> -> {
                // 迁移：旧 Set 无序无保留价值，直接清掉
                prefs.edit().remove(Constants.PREF_SEARCH_HISTORY).apply()
                emptyList()
            }
            else -> emptyList()
        }
    }

    fun setSearchHistory(list: List<String>) {
        prefs.edit().putString(Constants.PREF_SEARCH_HISTORY, list.joinToString(Constants.SEARCH_HISTORY_SEP)).apply()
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
        setSearchHistory(list)
    }

    fun clearSearchHistory() {
        prefs.edit().putString(Constants.PREF_SEARCH_HISTORY, "").apply()
    }

    var overlayEnabled: Boolean
        get() = prefs.getBoolean(Constants.PREF_OVERLAY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(Constants.PREF_OVERLAY_ENABLED, value).apply()
        }

    var floatingEdgeEnabled: Boolean
        get() = prefs.getBoolean(Constants.PREF_FLOATING_EDGE_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(Constants.PREF_FLOATING_EDGE_ENABLED, value).apply()
        }

    var shizukuEnabled: Boolean
        get() = prefs.getBoolean(Constants.PREF_SHIZUKU_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(Constants.PREF_SHIZUKU_ENABLED, value).apply()
        }

    var hideFromRecents: Boolean
        get() = prefs.getBoolean(Constants.PREF_HIDE_FROM_RECENTS, false)
        set(value) {
            prefs.edit().putBoolean(Constants.PREF_HIDE_FROM_RECENTS, value).apply()
        }

    var edgeTriggerSide: Int
        get() = prefs.getInt(Constants.PREF_EDGE_TRIGGER_SIDE, Constants.DEFAULT_EDGE_TRIGGER_SIDE)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_TRIGGER_SIDE, value).apply()

    var edgeStyleWidth: Int
        get() = prefs.getInt(Constants.PREF_EDGE_STYLE_WIDTH, Constants.DEFAULT_EDGE_STYLE_WIDTH)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_STYLE_WIDTH, value).apply()

    var edgeStyleHeight: Int
        get() = prefs.getInt(Constants.PREF_EDGE_STYLE_HEIGHT, Constants.DEFAULT_EDGE_STYLE_HEIGHT)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_STYLE_HEIGHT, value).apply()

    var edgeTriggerWidth: Int
        get() = prefs.getInt(Constants.PREF_EDGE_TRIGGER_WIDTH, Constants.DEFAULT_EDGE_TRIGGER_WIDTH)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_TRIGGER_WIDTH, value).apply()

    var edgeTriggerHeight: Int
        get() = prefs.getInt(Constants.PREF_EDGE_TRIGGER_HEIGHT, Constants.DEFAULT_EDGE_TRIGGER_HEIGHT)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_TRIGGER_HEIGHT, value).apply()

    var edgeOpacity: Int
        get() = prefs.getInt(Constants.PREF_EDGE_OPACITY, Constants.DEFAULT_EDGE_OPACITY)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_OPACITY, value).apply()

    var edgeColor: Int
        get() = prefs.getInt(Constants.PREF_EDGE_COLOR, Constants.DEFAULT_EDGE_COLOR)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_COLOR, value).apply()

    var edgePreview: Boolean
        get() = prefs.getBoolean(Constants.PREF_EDGE_PREVIEW, false)
        set(value) = prefs.edit().putBoolean(Constants.PREF_EDGE_PREVIEW, value).apply()

    var actionSwipeIn: Int
        get() = prefs.getInt(Constants.PREF_ACTION_SWIPE_IN, Constants.DEFAULT_ACTION_SWIPE_IN)
        set(value) = prefs.edit().putInt(Constants.PREF_ACTION_SWIPE_IN, value).apply()

    var actionSwipeUp: Int
        get() = prefs.getInt(Constants.PREF_ACTION_SWIPE_UP, Constants.DEFAULT_ACTION_SWIPE_UP)
        set(value) = prefs.edit().putInt(Constants.PREF_ACTION_SWIPE_UP, value).apply()

    var actionSwipeDown: Int
        get() = prefs.getInt(Constants.PREF_ACTION_SWIPE_DOWN, Constants.DEFAULT_ACTION_SWIPE_DOWN)
        set(value) = prefs.edit().putInt(Constants.PREF_ACTION_SWIPE_DOWN, value).apply()

    var actionSingleTap: Int
        get() = prefs.getInt(Constants.PREF_ACTION_SINGLE_TAP, Constants.DEFAULT_ACTION_SINGLE_TAP)
        set(value) = prefs.edit().putInt(Constants.PREF_ACTION_SINGLE_TAP, value).apply()

    var actionDoubleTap: Int
        get() = prefs.getInt(Constants.PREF_ACTION_DOUBLE_TAP, Constants.DEFAULT_ACTION_DOUBLE_TAP)
        set(value) = prefs.edit().putInt(Constants.PREF_ACTION_DOUBLE_TAP, value).apply()

    var edgeLineX: Int
        get() = prefs.getInt(Constants.PREF_EDGE_LINE_X, -1)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_LINE_X, value).apply()

    var edgeLineY: Int
        get() = prefs.getInt(Constants.PREF_EDGE_LINE_Y, -1)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_LINE_Y, value).apply()

    /** 细线纵向位置占屏幕高度的比例（0~1，按细线中心计算），横竖屏切换时据此按比例还原，避免跳回居中/底部。 */
    var edgeLineYRatio: Float
        get() = prefs.getFloat(Constants.PREF_EDGE_LINE_Y_RATIO, -1f)
        set(value) = prefs.edit().putFloat(Constants.PREF_EDGE_LINE_Y_RATIO, value).apply()

    var edgePanelWidth: Int
        get() = prefs.getInt(Constants.PREF_EDGE_PANEL_WIDTH, Constants.DEFAULT_EDGE_PANEL_WIDTH)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_PANEL_WIDTH, value).apply()

    var edgePanelHeight: Int
        get() = prefs.getInt(Constants.PREF_EDGE_PANEL_HEIGHT, Constants.DEFAULT_EDGE_PANEL_HEIGHT)
        set(value) = prefs.edit().putInt(Constants.PREF_EDGE_PANEL_HEIGHT, value).apply()

    var homeViewMode: Int
        get() = prefs.getInt(Constants.PREF_HOME_VIEW_MODE, Constants.DEFAULT_HOME_VIEW_MODE)
        set(value) {
            prefs.edit().putInt(Constants.PREF_HOME_VIEW_MODE, value).apply()
        }

    var themeMode: Int
        get() = prefs.getInt(Constants.PREF_THEME_MODE, Constants.DEFAULT_THEME_MODE)
        set(value) {
            prefs.edit().putInt(Constants.PREF_THEME_MODE, value).apply()
        }

    fun resetEdgeSettings() {
        prefs.edit()
            .remove(Constants.PREF_EDGE_TRIGGER_SIDE)
            .remove(Constants.PREF_EDGE_STYLE_WIDTH)
            .remove(Constants.PREF_EDGE_STYLE_HEIGHT)
            .remove(Constants.PREF_EDGE_TRIGGER_WIDTH)
            .remove(Constants.PREF_EDGE_TRIGGER_HEIGHT)
            .remove(Constants.PREF_EDGE_OPACITY)
            .remove(Constants.PREF_EDGE_COLOR)
            .remove(Constants.PREF_ACTION_SWIPE_IN)
            .remove(Constants.PREF_ACTION_SWIPE_UP)
            .remove(Constants.PREF_ACTION_SWIPE_DOWN)
            .remove(Constants.PREF_ACTION_SINGLE_TAP)
            .remove(Constants.PREF_ACTION_DOUBLE_TAP)
            .remove(Constants.PREF_EDGE_PANEL_WIDTH)
            .remove(Constants.PREF_EDGE_PANEL_HEIGHT)
            .apply()
    }
}
