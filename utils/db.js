import { DB_NAME, TABLE_NAME, TABLE_SQL, TABLE_CATEGORY, TABLE_CATEGORY_SQL, DEFAULT_LIMIT } from './constants.js'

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
    const exists = await selectSql(
      `SELECT name FROM sqlite_master WHERE type='table' AND name='${TABLE_NAME}'`
    )
    if (exists.length === 0) {
      await executeSql(TABLE_SQL)
    } else {
      try { await executeSql(`ALTER TABLE ${TABLE_NAME} ADD COLUMN category_id INTEGER DEFAULT 0`) } catch (_) {}
      try { await executeSql(`ALTER TABLE ${TABLE_NAME} ADD COLUMN title TEXT`) } catch (_) {}
    }
    const catExists = await selectSql(
      `SELECT name FROM sqlite_master WHERE type='table' AND name='${TABLE_CATEGORY}'`
    )
    if (catExists.length === 0) {
      await executeSql(TABLE_CATEGORY_SQL)
    }
  })()
  return _initPromise
}

export async function insertRecord(content, opts = {}) {
  const { isPinned = 0, isFavorite = 0, categoryId = 0, title = '', createdAt } = opts
  const preview = (content || '').slice(0, 100).replace(/\n/g, ' ')
  const time = createdAt || new Date().toISOString()
  const sql = `INSERT INTO ${TABLE_NAME} (title, content, preview, category_id, is_pinned, is_favorite, is_deleted, created_at)
    VALUES (${esc(title || null)}, ${esc(content)}, ${esc(preview)}, ${categoryId}, ${isPinned}, ${isFavorite}, 0, ${esc(time)})`
  await executeSql(sql)
  return getLastInsertId()
}

async function getLastInsertId() {
  const rows = await selectSql('SELECT last_insert_rowid() as id')
  return rows.length ? rows[0].id : 0
}

export async function findByContent(content) {
  const rows = await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE content=${esc(content)} AND is_deleted=0 ORDER BY created_at DESC LIMIT 1`
  )
  return rows.length ? rows[0] : null
}

export async function getActiveRecords(limit, categoryId) {
  const lim = limit || uni.getStorageSync('recordLimit') || DEFAULT_LIMIT
  let sql = `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0`
  if (categoryId != null && categoryId > 0) {
    sql += ` AND category_id=${categoryId}`
  }
  sql += ` ORDER BY is_pinned DESC, created_at DESC`
  if (lim > 0) sql += ` LIMIT ${lim}`
  return await selectSql(sql)
}

export async function getFavorites() {
  return await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0 AND is_favorite=1 ORDER BY is_pinned DESC, created_at DESC`
  )
}

export async function getDeletedRecords() {
  return await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=1 ORDER BY deleted_at DESC`
  )
}

export async function searchRecords(keyword) {
  const kw = '%' + keyword + '%'
  return await selectSql(
    `SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0 AND content LIKE ${esc(kw)} ORDER BY is_pinned DESC, created_at DESC`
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
  const limit = uni.getStorageSync('recordLimit') || DEFAULT_LIMIT
  if (limit <= 0) return
  const records = await selectSql(`SELECT id FROM ${TABLE_NAME} WHERE is_deleted=0 ORDER BY is_pinned DESC, created_at DESC`)
  if (records.length > limit) {
    const toDelete = records.slice(limit).map(r => r.id)
    await batchSoftDelete(toDelete)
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
  return await selectSql(`SELECT * FROM ${TABLE_NAME} WHERE is_deleted=0 ORDER BY created_at DESC`)
}

export async function getTrashCount() {
  const rows = await selectSql(`SELECT COUNT(*) as cnt FROM ${TABLE_NAME} WHERE is_deleted=1`)
  return rows.length ? rows[0].cnt : 0
}

// --- Categories ---

export async function getCategories() {
  return await selectSql(`SELECT * FROM ${TABLE_CATEGORY} ORDER BY sort_order, id`)
}

export async function addCategory(name) {
  const maxOrder = await selectSql(`SELECT MAX(sort_order) as m FROM ${TABLE_CATEGORY}`)
  const next = (maxOrder.length && maxOrder[0].m != null) ? maxOrder[0].m + 1 : 0
  await executeSql(`INSERT INTO ${TABLE_CATEGORY} (name, sort_order) VALUES (${esc(name)}, ${next})`)
}

export async function deleteCategory(id) {
  await executeSql(`UPDATE ${TABLE_NAME} SET category_id=0 WHERE category_id=${id}`)
  await executeSql(`DELETE FROM ${TABLE_CATEGORY} WHERE id=${id}`)
}

export async function updateRecordCategory(recordId, categoryId) {
  await executeSql(`UPDATE ${TABLE_NAME} SET category_id=${categoryId} WHERE id=${recordId}`)
}

export async function updateRecordContent(id, content, title) {
  const preview = (content || '').slice(0, 100).replace(/\n/g, ' ')
  await executeSql(`UPDATE ${TABLE_NAME} SET title=${esc(title || null)}, content=${esc(content)}, preview=${esc(preview)} WHERE id=${id}`)
}
