export const DB_NAME = 'clipboard'
export const TABLE_NAME = 'clipboard_history'
export const TABLE_CATEGORY = 'categories'
export const TABLE_TAG = 'tags'
export const TABLE_RECORD_TAG = 'record_tags'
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
    updated_at TEXT,
    deleted_at TEXT
  )`
export const TABLE_CATEGORY_SQL = `CREATE TABLE IF NOT EXISTS ${TABLE_CATEGORY} (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL,
    sort_order INTEGER DEFAULT 0
  )`
export const TABLE_TAG_SQL = `CREATE TABLE IF NOT EXISTS ${TABLE_TAG} (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    name TEXT NOT NULL UNIQUE
  )`
export const TABLE_RECORD_TAG_SQL = `CREATE TABLE IF NOT EXISTS ${TABLE_RECORD_TAG} (
    record_id INTEGER NOT NULL,
    tag_id INTEGER NOT NULL,
    PRIMARY KEY (record_id, tag_id),
    FOREIGN KEY (record_id) REFERENCES ${TABLE_NAME}(id) ON DELETE CASCADE,
    FOREIGN KEY (tag_id) REFERENCES ${TABLE_TAG}(id) ON DELETE CASCADE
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
