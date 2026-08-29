package com.starrynight.paperkite.util

object Constants {
    const val DB_NAME = "clipboard.db"
    const val TABLE_CLIPBOARD = "clipboard_history"
    const val TABLE_TAG = "tags"
    const val TABLE_RECORD_TAG = "record_tags"

    // SharedPreferences keys
    const val PREF_AUTO_MONITOR = "auto_monitor"
    const val PREF_RECORD_LIMIT = "record_limit"
    const val PREF_AUTO_CLEAN_DAYS = "auto_clean_days"
    const val PREF_SORT_FIELD = "sort_field"
    const val PREF_SORT_ORDER = "sort_order"
    const val PREF_SEARCH_HISTORY = "search_history"
    const val PREF_OVERLAY_ENABLED = "overlay_enabled"
    const val PREF_FLOATING_EDGE_ENABLED = "floating_edge_enabled"
    const val PREF_SHIZUKU_ENABLED = "shizuku_enabled"
    const val PREF_HIDE_FROM_RECENTS = "hide_from_recents"
    const val PREF_CLIPBOARD_POLL_INTERVAL = "clipboard_poll_interval"
    const val PREF_EDGE_TRIGGER_SIDE = "edge_trigger_side"
    const val PREF_EDGE_STYLE_WIDTH = "edge_style_width"
    const val PREF_EDGE_STYLE_HEIGHT = "edge_style_height"
    const val PREF_EDGE_TRIGGER_WIDTH = "edge_trigger_width"
    const val PREF_EDGE_TRIGGER_HEIGHT = "edge_trigger_height"
    const val PREF_EDGE_OPACITY = "edge_opacity"
    const val PREF_EDGE_COLOR = "edge_color"
    const val PREF_EDGE_PREVIEW = "edge_preview"

    // Defaults
    const val DEFAULT_MONITOR = true
    const val DEFAULT_LIMIT = 0 // 0 表示「无限制」，默认不设上限
    const val DEFAULT_CLEAN_DAYS = 30
    const val DEFAULT_SORT_FIELD = "created_at"
    const val DEFAULT_SORT_ORDER = "desc"
    const val DEFAULT_EDGE_TRIGGER_SIDE = 0
    const val DEFAULT_EDGE_STYLE_WIDTH = 4
    const val DEFAULT_EDGE_STYLE_HEIGHT = 65
    const val DEFAULT_EDGE_TRIGGER_WIDTH = 40
    const val DEFAULT_EDGE_TRIGGER_HEIGHT = 100
    const val DEFAULT_EDGE_OPACITY = 255
    val DEFAULT_EDGE_COLOR: Int = 0xFF007AFF.toInt()

    // 边栏手势动作
    const val EDGE_ACTION_TOGGLE = 0
    const val EDGE_ACTION_COPY_LATEST = 1
    const val EDGE_ACTION_NONE = 2
    const val EDGE_ACTION_OPEN_APP = 3

    // 手势动作偏好
    const val PREF_ACTION_SWIPE_IN = "action_swipe_in"
    const val PREF_ACTION_SWIPE_UP = "action_swipe_up"
    const val PREF_ACTION_SWIPE_DOWN = "action_swipe_down"
    const val PREF_ACTION_SINGLE_TAP = "action_single_tap"
    const val PREF_ACTION_DOUBLE_TAP = "action_double_tap"

    // 边栏位置记忆
    const val PREF_EDGE_LINE_X = "edge_line_x"
    const val PREF_EDGE_LINE_Y = "edge_line_y"
    const val PREF_EDGE_LINE_Y_RATIO = "edge_line_y_ratio"
    const val PREF_EDGE_PANEL_WIDTH = "edge_panel_width"
    const val PREF_EDGE_PANEL_HEIGHT = "edge_panel_height"
    const val PREF_HOME_VIEW_MODE = "home_view_mode"

    // 动作默认值
    const val DEFAULT_ACTION_SWIPE_IN = EDGE_ACTION_TOGGLE
    const val DEFAULT_ACTION_SWIPE_UP = EDGE_ACTION_NONE
    const val DEFAULT_ACTION_SWIPE_DOWN = EDGE_ACTION_NONE
    const val DEFAULT_ACTION_SINGLE_TAP = EDGE_ACTION_NONE
    const val DEFAULT_ACTION_DOUBLE_TAP = EDGE_ACTION_OPEN_APP

    // 面板默认尺寸（dp）
    const val DEFAULT_EDGE_PANEL_WIDTH = 300
    const val DEFAULT_EDGE_PANEL_HEIGHT = 420

    // 首页视图模式
    const val VIEW_MODE_LIST = 0
    const val VIEW_MODE_GRID = 1
    const val DEFAULT_HOME_VIEW_MODE = VIEW_MODE_LIST

    // 主题模式
    const val PREF_THEME_MODE = "theme_mode"
    const val THEME_MODE_FOLLOW_SYSTEM = 0
    const val THEME_MODE_LIGHT = 1
    const val THEME_MODE_DARK = 2
    const val DEFAULT_THEME_MODE = THEME_MODE_FOLLOW_SYSTEM

    const val SEARCH_HISTORY_MAX = 20
    // Unit Separator：搜索历史存储分隔符，普通键盘无法输入，避免与关键词冲突
    const val SEARCH_HISTORY_SEP = ""
    const val PAGE_SIZE = 30
    // 搜索结果上限：命中超限时在列表尾部提示用户细化关键词
    const val SEARCH_RESULT_LIMIT = 200
    // 预览文本截断长度（按 Unicode 码点截断，避免切开 emoji）
    const val PREVIEW_LENGTH = 100
    // 后台剪贴板轮询间隔（Android 10+ 监听器在后台不回调，需轮询兜底）。
    // 仅支持整数秒：预设与自定义输入均按整秒，避免小数精度歧义。
    const val CLIPBOARD_POLL_INTERVAL_MS = 3000L
    // 轮询间隔预设（毫秒，均为整数秒）；展示标签见 strings.xml 的 poll_interval_labels
    val POLL_INTERVAL_VALUES = longArrayOf(3000L, 5000L, 10000L, 30000L, 60000L)
    // 撤销栈上限与编辑停顿防抖时长
    const val UNDO_MAX = 50
    const val UNDO_DEBOUNCE_MS = 600L
    // 搜索输入防抖时长（毫秒）
    const val SEARCH_DEBOUNCE_MS = 300L
    // 边栏面板 / 复制最近 每次加载的条数上限
    const val EDGE_RECENT_LIMIT = 20
    // 边栏面板底部手柄上滑关闭的拖动阈值（dp）
    const val EDGE_CLOSE_DRAG_DP = 20

    // Notification（渠道名见 strings.xml：notification_channel_name / notification_channel_edge_name）
    const val NOTIFICATION_CHANNEL_ID = "clipboard_monitor"
    const val NOTIFICATION_ID = 1001
    const val NOTIFICATION_CHANNEL_EDGE_ID = "floating_edge"
    const val NOTIFICATION_ID_EDGE = 2001

    // 手势时序阈值（统一来源，避免列表/边栏/分词各写一套导致手感不一致）
    const val DOUBLE_TAP_MS = 200L
    const val EDGE_LONG_PRESS_MS = 250L
    const val WORD_PICKER_LONG_PRESS_MS = 350L

    // Sort
    const val SORT_FIELD_CREATED = "created_at"
    const val SORT_FIELD_LENGTH = "length"
    const val SORT_ORDER_DESC = "desc"
    const val SORT_ORDER_ASC = "asc"

    // Limit options（数值）；展示标签见 strings.xml 的 record_limit_labels
    val RECORD_LIMIT_VALUES = intArrayOf(100, 500, 1000, 0)

    // Clean day options（数值）；展示标签见 strings.xml 的 clean_days_labels
    val CLEAN_DAYS_VALUES = intArrayOf(7, 14, 30)
}
