export const DB_NAME = 'clipboard'
export const TABLE_NAME = 'clipboard_history'
export const TABLE_CATEGORY = 'categories'
export const TABLE_SQL = `CREATE TABLE IF NOT EXISTS ${TABLE_NAME} (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    title TEXT,
    content TEXT NOT NULL,
    preview TEXT,
    category_id INTEGER DEFAULT 0,
    is_pinned INTEGER DEFAULT 0,
    is_favorite INTEGER DEFAULT 0,
    is_deleted INTEGER DEFAULT 0,
    created_at TEXT NOT NULL,
    deleted_at TEXT
  )`
export const TABLE_CATEGORY_SQL = `CREATE TABLE IF NOT EXISTS ${TABLE_CATEGORY} (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    sort_order INTEGER DEFAULT 0
  )`

export const STORAGE_KEY_MONITOR = 'autoMonitor'
export const STORAGE_KEY_INTERVAL = 'monitorInterval'
export const STORAGE_KEY_LIMIT = 'recordLimit'
export const STORAGE_KEY_NOTIFICATION = 'showNotification'
export const STORAGE_KEY_CLEAN_DAYS = 'autoCleanDays'
export const STORAGE_KEY_SEARCH_HISTORY = 'searchHistory'

export const DEFAULT_MONITOR = true
export const DEFAULT_INTERVAL = 5000
export const DEFAULT_LIMIT = 500
export const DEFAULT_NOTIFICATION = false
export const autoCleanDays = 30

export const SEARCH_HISTORY_MAX = 20
