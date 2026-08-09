import { DB_NAME, TABLE_NAME, TABLE_SQL, TABLE_CATEGORY, TABLE_CATEGORY_SQL, TABLE_TAG, TABLE_TAG_SQL, TABLE_RECORD_TAG, TABLE_RECORD_TAG_SQL, DEFAULT_LIMIT } from './constants.js'

let _db = null
let _dbPromise = null
let _initPromise = null

function esc(v) {
  if (v == null) return 'NULL'
  if (typeof v === 'number') return String(v)
  return "'" + String(v).replace(/'/g, "''") + "'"
}

function openDatabase() {
  if (_db) return Promise.resolve(_db)
  if (_dbPromise) return _dbPromise
  _dbPromise = new Promise((resolve, reject) => {
    plus.sqlite.openDatabase({
      name: DB_NAME,
      path: '_doc/clipboard.db',
      success(e) { _db = e; resolve(e) },
      fail(err) {
        if (err && err.code === -1402) {
          plus.sqlite.closeDatabase({ name: DB_NAME })
          plus.sqlite.openDatabase({
            name: DB_NAME,
            path: '_doc/clipboard.db',
            success(e) { _db = e; resolve(e) },
            fail(err2) { _dbPromise = null; reject(err2) }
          })
        } else {
          _dbPromise = null
          reject(err)
        }
      }
    })
  })
  return _dbPromise
}

async function ensureDB() {
  if (_db) return
  if (_initPromise) await _initPromise
  if (_db) return
  await openDatabase()
}

function selectSql(sql) {
  return ensureDB().then(() => new Promise((resolve, reject) => {
    plus.sqlite.selectSql({
      name: DB_NAME,
      sql,
      success(e) { resolve(e || []) },
      fail: reject
    })
  }))
}

function executeSql(sql) {
  return ensureDB().then(() => new Promise((resolve, reject) => {
    plus.sqlite.executeSql({
      name: DB_NAME,
      sql,
      success(e) { resolve(e) },
      fail: reject
    })
  }))
}

export async function initDB() {
  if (_initPromise) return _initPromise
  _initPromise = (async () => {
    await openDatabase()
    // WAL 模式：读写可并发，后台捕获写库时列表滚动不卡
    try { await executeSql('PRAGMA journal_mode=WAL') } catch (_) {}
    const exists = await selectSql(
      `SELECT name FROM sqlite_master WHERE type='table' AND name='${TABLE_NAME}'`
    )
    if (exists.length === 0) {
      await executeSql(TABLE_SQL)
    } else {
      try { await executeSql(`ALTER TABLE ${TABLE_NAME} ADD COLUMN category_id INTEGER DEFAULT 0`) } catch (_) {}
      try { await executeSql(`ALTER TABLE ${TABLE_NAME} ADD COLUMN title TEXT`) } catch (_) {}
      try { await executeSql(`ALTER TABLE ${TABLE_NAME} ADD COLUMN updated_at TEXT`) } catch (_) {}
    }
    // 初始化 updated_at：存量数据用 created_at 回填，新插入时同步写入
    try { await executeSql(`UPDATE ${TABLE_NAME} SET updated_at = created_at WHERE updated_at IS NULL`) } catch (_) {}
    const catExists = await selectSql(
      `SELECT name FROM sqlite_master WHERE type='table' AND name='${TABLE_CATEGORY}'`
    )
    if (catExists.length === 0) {
      await executeSql(TABLE_CATEGORY_SQL)
    }
    // 标签表（v2: 取代单一分类）
    const tagExists = await selectSql(
      `SELECT name FROM sqlite_master WHERE type='table' AND name='${TABLE_TAG}'`
    )
    if (tagExists.length === 0) {
      await executeSql(TABLE_TAG_SQL)
      await executeSql(TABLE_RECORD_TAG_SQL)
      // 迁移：将现有分类转换为标签
      try {
        await executeSql(
          `INSERT OR IGNORE INTO ${TABLE_TAG} (name) SELECT name FROM ${TABLE_CATEGORY}`
        )
        await executeSql(
          `INSERT OR IGNORE INTO ${TABLE_RECORD_TAG} (record_id, tag_id)
           SELECT r.id, t.id FROM ${TABLE_NAME} r
           JOIN ${TABLE_CATEGORY} c ON r.category_id = c.id
           JOIN ${TABLE_TAG} t ON c.name = t.name
           WHERE r.category_id > 0`
        )
      } catch (_) {}
    }
    // 创建常用查询索引（忽略已存在的错误）
    try { await executeSql(`CREATE INDEX IF NOT EXISTS idx_deleted ON ${TABLE_NAME}(is_deleted)`) } catch (_) {}
    try { await executeSql(`CREATE INDEX IF NOT EXISTS idx_created ON ${TABLE_NAME}(created_at)`) } catch (_) {}
    try { await executeSql(`CREATE INDEX IF NOT EXISTS idx_category ON ${TABLE_NAME}(category_id)`) } catch (_) {}
  })()
  return _initPromise
}

export async function insertRecord(content, opts = {}) {
  const { isPinned = 0, isFavorite = 0, categoryId = 0, title = '', createdAt } = opts
  const cleanContent = (content || '').trim()
  if (!cleanContent) return 0
  const preview = cleanContent.slice(0, 100).replace(/\n/g, ' ')
  const time = createdAt || new Date().toISOString()
  const sql = `INSERT INTO ${TABLE_NAME} (title, content, preview, category_id, is_pinned, is_favorite, is_deleted, created_at, updated_at)
    VALUES (${esc(title || null)}, ${esc(cleanContent)}, ${esc(preview)}, ${categoryId}, ${isPinned}, ${isFavorite}, 0, ${esc(time)}, ${esc(time)})`
  await executeSql(sql)
  return getLastInsertId()
}

async function getLastInsertId() {
  const rows = await selectSql('SELECT last_insert_rowid() as id')
  return rows.length ? rows[0].id : 0
}

export async function findByContent(content) {
  const trimmed = (content || '').trim()
  if (!trimmed) return null
  // TRIM() 兼容历史数据（旧记录可能首尾有空白）
  const rows = await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE TRIM(content)=${esc(trimmed)} AND is_deleted=0 ORDER BY created_at DESC LIMIT 1`
  )
  return rows.length ? rows[0] : null
}

export async function findByContents(contents) {
  if (!contents || contents.length === 0) return new Set()
  const trimmed = contents.map(c => (c || '').trim()).filter(Boolean)
  if (trimmed.length === 0) return new Set()
  const escaped = trimmed.map(c => esc(c)).join(',')
  const rows = await selectSql(
    `SELECT TRIM(content) as content FROM ${TABLE_NAME} WHERE is_deleted=0 AND TRIM(content) IN (${escaped})`
  )
  return new Set(rows.map(r => r.content))
}

export async function getActiveRecordsPage(limit, offset, categoryId) {
  let sql = `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0`
  if (categoryId != null && categoryId > 0) {
    sql += ` AND category_id=${categoryId}`
  }
  sql += ` ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC`
  sql += ` LIMIT ${limit} OFFSET ${offset}`
  return await selectSql(sql)
}

export async function getFavorites() {
  return await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0 AND is_favorite=1 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC`
  )
}

export async function bumpRecordTime(id) {
  // 更新 updated_at 而非 created_at，保持原始创建时间语义不变
  await executeSql(`UPDATE ${TABLE_NAME} SET updated_at=${esc(new Date().toISOString())} WHERE id=${id}`)
}

export async function removeDuplicateRecords() {
  const all = await selectSql(
    `SELECT id, content, created_at FROM ${TABLE_NAME} WHERE is_deleted=0 ORDER BY created_at DESC`
  )
  const seen = new Map()
  const dupIds = []
  for (const r of all) {
    const key = (r.content || '').trim()
    if (!key) continue
    if (seen.has(key)) {
      dupIds.push(r.id)
    } else {
      seen.set(key, r.id)
    }
  }
  if (dupIds.length > 0) {
    const idList = dupIds.join(',')
    const now = esc(new Date().toISOString())
    await executeSql(`UPDATE ${TABLE_NAME} SET is_deleted=1, deleted_at=${now} WHERE id IN (${idList})`)
  }
  return dupIds.length
}

/**
 * 预览重复内容，返回分组信息，不执行删除。
 * 每组的 keep 是最新那条（保留），dups 是旧的（将被清除）。
 */
export async function previewDuplicates() {
  const all = await selectSql(
    `SELECT id, content, created_at FROM ${TABLE_NAME} WHERE is_deleted=0 ORDER BY created_at DESC`
  )
  const seen = new Map()
  const groups = []
  for (const r of all) {
    const key = (r.content || '').trim()
    if (!key) continue
    if (seen.has(key)) {
      const g = seen.get(key)
      g.dups.push({ id: r.id, created_at: r.created_at, preview: key.slice(0, 50) })
    } else {
      const g = { key, keepId: r.id, dups: [] }
      seen.set(key, g)
      groups.push(g)
    }
  }
  return groups.filter(g => g.dups.length > 0)
}

export async function getDeletedRecords() {
  return await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=1 ORDER BY deleted_at DESC`
  )
}

export async function searchRecords(keyword) {
  // 转义 LIKE 通配符，防止 % 和 _ 被当作模糊匹配
  const safe = keyword.replace(/\\/g, '\\\\').replace(/%/g, '\\%').replace(/_/g, '\\_')
  const kw = '%' + safe + '%'
  return await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0 AND content LIKE ${esc(kw)} ESCAPE '\\' ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC LIMIT 200`
  )
}

export async function getRecordById(id) {
  const rows = await selectSql(`SELECT * FROM ${TABLE_NAME} WHERE id=${id}`)
  return rows.length ? rows[0] : null
}

export async function togglePin(id, isPinned) {
  await executeSql(`UPDATE ${TABLE_NAME} SET is_pinned=${isPinned ? 1 : 0} WHERE id=${id}`)
}

export async function toggleFavorite(id, isFav) {
  await executeSql(`UPDATE ${TABLE_NAME} SET is_favorite=${isFav ? 1 : 0} WHERE id=${id}`)
}

export async function softDelete(id) {
  await executeSql(`UPDATE ${TABLE_NAME} SET is_deleted=1, deleted_at=${esc(new Date().toISOString())} WHERE id=${id}`)
}

export async function batchSoftDelete(ids) {
  const now = esc(new Date().toISOString())
  const idList = ids.join(',')
  await executeSql(`UPDATE ${TABLE_NAME} SET is_deleted=1, deleted_at=${now} WHERE id IN (${idList})`)
}

export async function restoreRecord(id) {
  await executeSql(`UPDATE ${TABLE_NAME} SET is_deleted=0, deleted_at=NULL WHERE id=${id}`)
}

export async function batchRestore(ids) {
  const idList = ids.join(',')
  await executeSql(`UPDATE ${TABLE_NAME} SET is_deleted=0, deleted_at=NULL WHERE id IN (${idList})`)
}

export async function hardDelete(id) {
  await executeSql(`DELETE FROM ${TABLE_NAME} WHERE id=${id}`)
}

export async function batchHardDelete(ids) {
  const idList = ids.join(',')
  await executeSql(`DELETE FROM ${TABLE_NAME} WHERE id IN (${idList})`)
}

export async function hardDeleteAll() {
  await executeSql(`DELETE FROM ${TABLE_NAME}`)
}

export async function cleanExpiredDeleted(days) {
  const deadline = new Date(Date.now() - days * 86400000).toISOString()
  await executeSql(
    `DELETE FROM ${TABLE_NAME} WHERE is_deleted=1 AND deleted_at<${esc(deadline)} AND deleted_at IS NOT NULL`
  )
}

export async function getActiveCount() {
  const rows = await selectSql(`SELECT COUNT(*) as cnt FROM ${TABLE_NAME} WHERE is_deleted=0`)
  return rows.length ? rows[0].cnt : 0
}

export async function enforceLimit() {
  const stored = uni.getStorageSync('recordLimit')
  const limit = stored !== '' ? parseInt(stored) : DEFAULT_LIMIT
  if (limit <= 0) return
  const count = await selectSql(`SELECT COUNT(*) as cnt FROM ${TABLE_NAME} WHERE is_deleted=0`)
  const total = count.length ? count[0].cnt : 0
  if (total > limit) {
    const excess = await selectSql(
      `SELECT id FROM ${TABLE_NAME} WHERE is_deleted=0 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC LIMIT -1 OFFSET ${limit}`
    )
    if (excess.length > 0) {
      const idList = excess.map(r => r.id).join(',')
      await executeSql(`UPDATE ${TABLE_NAME} SET is_deleted=1, deleted_at=${esc(new Date().toISOString())} WHERE id IN (${idList})`)
    }
  }
}

export async function batchToggleFavorite(ids, isFav) {
  const val = isFav ? 1 : 0
  const idList = ids.join(',')
  await executeSql(`UPDATE ${TABLE_NAME} SET is_favorite=${val} WHERE id IN (${idList})`)
}

export async function batchTogglePin(ids, isPinned) {
  const val = isPinned ? 1 : 0
  const idList = ids.join(',')
  await executeSql(`UPDATE ${TABLE_NAME} SET is_pinned=${val} WHERE id IN (${idList})`)
}

export async function getAllRecords() {
  return await selectSql(`SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0 ORDER BY COALESCE(updated_at, created_at) DESC`)
}

export async function getTrashCount() {
  const rows = await selectSql(`SELECT COUNT(*) as cnt FROM ${TABLE_NAME} WHERE is_deleted=1`)
  return rows.length ? rows[0].cnt : 0
}

export async function updateRecordContent(id, content, title) {
  const cleanContent = (content || '').trim()
  const preview = cleanContent.slice(0, 100).replace(/\n/g, ' ')
  const now = esc(new Date().toISOString())
  await executeSql(`UPDATE ${TABLE_NAME} SET title=${esc(title || null)}, content=${esc(cleanContent)}, preview=${esc(preview)}, updated_at=${now} WHERE id=${id}`)
}

// --- Tags ---

export async function getTags() {
  return await selectSql(`SELECT * FROM ${TABLE_TAG} ORDER BY name`)
}

export async function createTag(name) {
  const trimmed = (name || '').trim()
  if (!trimmed) return 0
  await executeSql(`INSERT OR IGNORE INTO ${TABLE_TAG} (name) VALUES (${esc(trimmed)})`)
  const rows = await selectSql(`SELECT id FROM ${TABLE_TAG} WHERE name=${esc(trimmed)}`)
  return rows.length ? rows[0].id : 0
}

export async function deleteTag(id) {
  await executeSql('BEGIN TRANSACTION')
  try {
    await executeSql(`DELETE FROM ${TABLE_RECORD_TAG} WHERE tag_id=${id}`)
    await executeSql(`DELETE FROM ${TABLE_TAG} WHERE id=${id}`)
    await executeSql('COMMIT')
  } catch (e) {
    await executeSql('ROLLBACK')
    throw e
  }
}

export async function renameTag(id, name) {
  await executeSql(`UPDATE ${TABLE_TAG} SET name=${esc(name)} WHERE id=${id}`)
}

export async function getRecordTags(recordId) {
  return await selectSql(
    `SELECT t.* FROM ${TABLE_TAG} t JOIN ${TABLE_RECORD_TAG} rt ON t.id=rt.tag_id WHERE rt.record_id=${recordId} ORDER BY t.name`
  )
}

export async function addTagToRecord(recordId, tagId) {
  await executeSql(`INSERT OR IGNORE INTO ${TABLE_RECORD_TAG} (record_id, tag_id) VALUES (${recordId}, ${tagId})`)
}

export async function removeTagFromRecord(recordId, tagId) {
  await executeSql(`DELETE FROM ${TABLE_RECORD_TAG} WHERE record_id=${recordId} AND tag_id=${tagId}`)
}

export async function setRecordTags(recordId, tagIds) {
  await executeSql('BEGIN TRANSACTION')
  try {
    await executeSql(`DELETE FROM ${TABLE_RECORD_TAG} WHERE record_id=${recordId}`)
    for (const tagId of tagIds) {
      await executeSql(`INSERT OR IGNORE INTO ${TABLE_RECORD_TAG} (record_id, tag_id) VALUES (${recordId}, ${tagId})`)
    }
    await executeSql('COMMIT')
  } catch (e) {
    await executeSql('ROLLBACK')
    throw e
  }
}

export async function getRecordsByTag(tagId, limit, offset) {
  let sql = `SELECT DISTINCT r.* FROM ${TABLE_NAME} r
    JOIN ${TABLE_RECORD_TAG} rt ON r.id = rt.record_id
    WHERE r.is_deleted=0 AND rt.tag_id=${tagId}
    ORDER BY r.is_pinned DESC, COALESCE(r.updated_at, r.created_at) DESC`
  if (limit > 0) sql += ` LIMIT ${limit} OFFSET ${offset}`
  return await selectSql(sql)
}

export async function getActiveRecordsPageWithTags(limit, offset, tagId) {
  if (tagId != null && tagId > 0) {
    return await getRecordsByTag(tagId, limit, offset)
  }
  return await getActiveRecordsPage(limit, offset, 0)
}

export async function batchGetRecordTags(recordIds) {
  if (!recordIds || recordIds.length === 0) return {}
  const idList = recordIds.join(',')
  const rows = await selectSql(
    `SELECT rt.record_id, t.id, t.name FROM ${TABLE_TAG} t
     JOIN ${TABLE_RECORD_TAG} rt ON t.id=rt.tag_id
     WHERE rt.record_id IN (${idList}) ORDER BY t.name`
  )
  const map = {}
  for (const row of rows) {
    if (!map[row.record_id]) map[row.record_id] = []
    map[row.record_id].push({ id: row.id, name: row.name })
  }
  return map
}
