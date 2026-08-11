package com.starrynight.paperkite.data.db

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.RecordTag
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.util.Constants

class DatabaseHelper(context: Context) : SQLiteOpenHelper(
    context, Constants.DB_NAME, null, 2
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE ${Constants.TABLE_CLIPBOARD} (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT,
                content TEXT NOT NULL,
                preview TEXT DEFAULT '',
                category_id INTEGER DEFAULT 0,
                is_pinned INTEGER DEFAULT 0,
                is_favorite INTEGER DEFAULT 0,
                is_deleted INTEGER DEFAULT 0,
                sort_order INTEGER DEFAULT 0,
                created_at TEXT NOT NULL,
                updated_at TEXT,
                deleted_at TEXT
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE ${Constants.TABLE_TAG} (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE
            )
        """.trimIndent())

        db.execSQL("""
            CREATE TABLE ${Constants.TABLE_RECORD_TAG} (
                record_id INTEGER NOT NULL,
                tag_id INTEGER NOT NULL,
                PRIMARY KEY (record_id, tag_id),
                FOREIGN KEY (record_id) REFERENCES ${Constants.TABLE_CLIPBOARD}(id) ON DELETE CASCADE,
                FOREIGN KEY (tag_id) REFERENCES ${Constants.TABLE_TAG}(id) ON DELETE CASCADE
            )
        """.trimIndent())

        db.execSQL("CREATE INDEX idx_clipboard_deleted ON ${Constants.TABLE_CLIPBOARD}(is_deleted)")
        db.execSQL("CREATE INDEX idx_clipboard_created ON ${Constants.TABLE_CLIPBOARD}(created_at)")
        db.execSQL("CREATE INDEX idx_clipboard_pinned ON ${Constants.TABLE_CLIPBOARD}(is_pinned)")
        db.execSQL("CREATE INDEX idx_record_tag_tag ON ${Constants.TABLE_RECORD_TAG}(tag_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE ${Constants.TABLE_CLIPBOARD} ADD COLUMN sort_order INTEGER DEFAULT 0")
        }
    }

    // ==================== ClipRecord operations ====================

    private fun cursorToClipRecord(c: Cursor): ClipRecord = ClipRecord(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        title = c.getStringOrNull("title"),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        preview = c.getStringOrNull("preview") ?: "",
        categoryId = c.getLong(c.getColumnIndexOrThrow("category_id")),
        isPinned = c.getInt(c.getColumnIndexOrThrow("is_pinned")) != 0,
        isFavorite = c.getInt(c.getColumnIndexOrThrow("is_favorite")) != 0,
        isDeleted = c.getInt(c.getColumnIndexOrThrow("is_deleted")) != 0,
        sortOrder = c.getInt(c.getColumnIndexOrThrow("sort_order")),
        createdAt = c.getString(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getStringOrNull("updated_at"),
        deletedAt = c.getStringOrNull("deleted_at")
    )

    fun getActiveRecordsPaged(limit: Int, offset: Int): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC LIMIT ? OFFSET ?",
            arrayOf(limit.toString(), offset.toString())
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun getActiveRecordsByTagPaged(tagId: Long, limit: Int, offset: Int): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            """SELECT DISTINCT r.* FROM ${Constants.TABLE_CLIPBOARD} r
               JOIN ${Constants.TABLE_RECORD_TAG} rt ON r.id = rt.record_id
               WHERE r.is_deleted=0 AND rt.tag_id=?
               ORDER BY r.is_pinned DESC, COALESCE(r.updated_at, r.created_at) DESC
               LIMIT ? OFFSET ?""",
            arrayOf(tagId.toString(), limit.toString(), offset.toString())
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun getAllActiveRecords(): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY COALESCE(updated_at, created_at) DESC",
            null
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun getFavorites(): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND is_favorite=1 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC",
            null
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun getDeletedRecords(): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=1 ORDER BY deleted_at DESC",
            null
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun searchRecords(keyword: String): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND content LIKE ? ESCAPE '\\' ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC LIMIT 200",
            arrayOf(keyword)
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun findByContent(content: String): ClipRecord? {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE TRIM(content)=TRIM(?) AND is_deleted=0 ORDER BY created_at DESC LIMIT 1",
            arrayOf(content)
        )
        val result = if (c.moveToFirst()) cursorToClipRecord(c) else null
        c.close()
        return result
    }

    fun findBySimilarContent(prefix: String): ClipRecord? {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE content LIKE ? ESCAPE '\\' AND is_deleted=0 ORDER BY created_at DESC LIMIT 1",
            arrayOf(prefix)
        )
        val result = if (c.moveToFirst()) cursorToClipRecord(c) else null
        c.close()
        return result
    }

    fun findByContents(contents: List<String>): List<String> {
        if (contents.isEmpty()) return emptyList()
        val placeholders = contents.map { "TRIM(?)" }.joinToString(",")
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT TRIM(content) as content FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND TRIM(content) IN ($placeholders)",
            contents.toTypedArray()
        )
        val list = mutableListOf<String>()
        while (c.moveToNext()) list.add(c.getString(c.getColumnIndexOrThrow("content")))
        c.close()
        return list
    }

    fun getRecordById(id: Long): ClipRecord? {
        val db = readableDatabase
        val c = db.rawQuery("SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE id=?", arrayOf(id.toString()))
        val result = if (c.moveToFirst()) cursorToClipRecord(c) else null
        c.close()
        return result
    }

    fun getTrashCount(): Int {
        val db = readableDatabase
        val c = db.rawQuery("SELECT COUNT(*) FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=1", null)
        val count = if (c.moveToFirst()) c.getInt(0) else 0
        c.close()
        return count
    }

    fun getActiveCount(): Int {
        val db = readableDatabase
        val c = db.rawQuery("SELECT COUNT(*) FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0", null)
        val count = if (c.moveToFirst()) c.getInt(0) else 0
        c.close()
        return count
    }

    fun insertRecord(record: ClipRecord): Long {
        val db = writableDatabase
        val cv = ContentValues().apply {
            record.title?.let { put("title", it) }
            put("content", record.content)
            put("preview", record.preview)
            put("category_id", record.categoryId)
            put("is_pinned", if (record.isPinned) 1 else 0)
            put("is_favorite", if (record.isFavorite) 1 else 0)
            put("is_deleted", if (record.isDeleted) 1 else 0)
            put("sort_order", record.sortOrder)
            put("created_at", record.createdAt)
            record.updatedAt?.let { put("updated_at", it) }
            record.deletedAt?.let { put("deleted_at", it) }
        }
        return db.insert(Constants.TABLE_CLIPBOARD, null, cv)
    }

    fun togglePin(id: Long, pinned: Boolean) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("is_pinned", if (pinned) 1 else 0) }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun toggleFavorite(id: Long, fav: Boolean) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("is_favorite", if (fav) 1 else 0) }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun bumpUpdatedAt(id: Long, time: String) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("updated_at", time) }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun updateContent(id: Long, title: String?, content: String, preview: String, now: String) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            title?.let { put("title", it) }
            put("content", content)
            put("preview", preview)
            put("updated_at", now)
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun softDelete(id: Long, time: String) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("is_deleted", 1)
            put("deleted_at", time)
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun batchSoftDelete(ids: List<Long>, time: String) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val placeholders = ids.joinToString(",") { "?" }
        val cv = ContentValues().apply {
            put("is_deleted", 1)
            put("deleted_at", time)
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", ids.map { it.toString() }.toTypedArray())
    }

    fun restoreRecord(id: Long) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("is_deleted", 0)
            putNull("deleted_at")
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun batchRestore(ids: List<Long>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val placeholders = ids.joinToString(",") { "?" }
        val cv = ContentValues().apply {
            put("is_deleted", 0)
            putNull("deleted_at")
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", ids.map { it.toString() }.toTypedArray())
    }

    fun hardDelete(record: ClipRecord) {
        val db = writableDatabase
        db.delete(Constants.TABLE_CLIPBOARD, "id=?", arrayOf(record.id.toString()))
    }

    fun batchHardDelete(ids: List<Long>) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val placeholders = ids.joinToString(",") { "?" }
        db.delete(Constants.TABLE_CLIPBOARD, "id IN ($placeholders)", ids.map { it.toString() }.toTypedArray())
    }

    fun batchToggleFavorite(ids: List<Long>, fav: Boolean) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val placeholders = ids.joinToString(",") { "?" }
        val cv = ContentValues().apply { put("is_favorite", if (fav) 1 else 0) }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", ids.map { it.toString() }.toTypedArray())
    }

    fun batchTogglePin(ids: List<Long>, pinned: Boolean) {
        if (ids.isEmpty()) return
        val db = writableDatabase
        val placeholders = ids.joinToString(",") { "?" }
        val cv = ContentValues().apply { put("is_pinned", if (pinned) 1 else 0) }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", ids.map { it.toString() }.toTypedArray())
    }

    fun updateSortOrder(id: Long, order: Int) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("sort_order", order) }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun batchUpdateSortOrder(orders: Map<Long, Int>) {
        if (orders.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for ((id, order) in orders) {
                val cv = ContentValues().apply { put("sort_order", order) }
                db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getAllActiveRecordsManualSort(): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY is_pinned DESC, sort_order DESC, COALESCE(updated_at, created_at) DESC",
            null
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun cleanOrphanRecordTags(deadline: String) {
        val db = writableDatabase
        db.execSQL(
            "DELETE FROM ${Constants.TABLE_RECORD_TAG} WHERE record_id IN (SELECT id FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=1 AND deleted_at<? AND deleted_at IS NOT NULL)",
            arrayOf(deadline)
        )
    }

    fun cleanExpiredDeleted(deadline: String) {
        val db = writableDatabase
        db.delete(
            Constants.TABLE_CLIPBOARD,
            "is_deleted=1 AND deleted_at<? AND deleted_at IS NOT NULL",
            arrayOf(deadline)
        )
    }

    fun getExcessIds(offset: Int): List<Long> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT id FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC LIMIT -1 OFFSET ?",
            arrayOf(offset.toString())
        )
        val list = mutableListOf<Long>()
        while (c.moveToNext()) list.add(c.getLong(0))
        c.close()
        return list
    }

    // ==================== Tag operations ====================

    private fun cursorToTag(c: Cursor): Tag = Tag(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        name = c.getString(c.getColumnIndexOrThrow("name"))
    )

    fun getAllTags(): List<Tag> {
        val db = readableDatabase
        val c = db.rawQuery("SELECT * FROM ${Constants.TABLE_TAG} ORDER BY name", null)
        val list = mutableListOf<Tag>()
        while (c.moveToNext()) list.add(cursorToTag(c))
        c.close()
        return list
    }

    fun createTag(name: String): Long {
        val db = writableDatabase
        val cv = ContentValues().apply { put("name", name) }
        return db.insertWithOnConflict(Constants.TABLE_TAG, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun getTagIdByName(name: String): Long? {
        val db = readableDatabase
        val c = db.rawQuery("SELECT id FROM ${Constants.TABLE_TAG} WHERE name=?", arrayOf(name))
        val id = if (c.moveToFirst()) c.getLong(0) else null
        c.close()
        return if (id == 0L && c.count == 0) null else if (id == -1L) null else id
    }

    fun deleteRecordTagsByTagId(tagId: Long) {
        val db = writableDatabase
        db.delete(Constants.TABLE_RECORD_TAG, "tag_id=?", arrayOf(tagId.toString()))
    }

    fun deleteTag(tagId: Long) {
        val db = writableDatabase
        db.delete(Constants.TABLE_TAG, "id=?", arrayOf(tagId.toString()))
    }

    fun renameTag(id: Long, name: String) {
        val db = writableDatabase
        val cv = ContentValues().apply { put("name", name) }
        db.update(Constants.TABLE_TAG, cv, "id=?", arrayOf(id.toString()))
    }

    fun getRecordTags(recordId: Long): List<Tag> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT t.* FROM ${Constants.TABLE_TAG} t JOIN ${Constants.TABLE_RECORD_TAG} rt ON t.id=rt.tag_id WHERE rt.record_id=? ORDER BY t.name",
            arrayOf(recordId.toString())
        )
        val list = mutableListOf<Tag>()
        while (c.moveToNext()) list.add(cursorToTag(c))
        c.close()
        return list
    }

    fun addTagToRecord(recordTag: RecordTag) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("record_id", recordTag.recordId)
            put("tag_id", recordTag.tagId)
        }
        db.insertWithOnConflict(Constants.TABLE_RECORD_TAG, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
    }

    fun removeRecordTags(recordId: Long) {
        val db = writableDatabase
        db.delete(Constants.TABLE_RECORD_TAG, "record_id=?", arrayOf(recordId.toString()))
    }

    fun addRecordTags(recordTags: List<RecordTag>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (rt in recordTags) {
                val cv = ContentValues().apply {
                    put("record_id", rt.recordId)
                    put("tag_id", rt.tagId)
                }
                db.insertWithOnConflict(Constants.TABLE_RECORD_TAG, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun batchGetRecordTags(recordIds: List<Long>): Map<Long, List<Tag>> {
        if (recordIds.isEmpty()) return emptyMap()
        val placeholders = recordIds.joinToString(",") { "?" }
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT rt.record_id, t.id, t.name FROM ${Constants.TABLE_TAG} t JOIN ${Constants.TABLE_RECORD_TAG} rt ON t.id=rt.tag_id WHERE rt.record_id IN ($placeholders) ORDER BY t.name",
            recordIds.map { it.toString() }.toTypedArray()
        )
        val map = mutableMapOf<Long, MutableList<Tag>>()
        while (c.moveToNext()) {
            val recordId = c.getLong(0)
            val tag = Tag(id = c.getLong(1), name = c.getString(2))
            map.getOrPut(recordId) { mutableListOf() }.add(tag)
        }
        c.close()
        return map
    }

    fun findTagByName(name: String): Tag? {
        val db = readableDatabase
        val c = db.rawQuery("SELECT * FROM ${Constants.TABLE_TAG} WHERE name=?", arrayOf(name))
        val result = if (c.moveToFirst()) cursorToTag(c) else null
        c.close()
        return result
    }

    // ==================== Utility ====================

    private fun Cursor.getStringOrNull(columnName: String): String? {
        val idx = getColumnIndex(columnName)
        if (idx == -1) return null
        if (isNull(idx)) return null
        return getString(idx)
    }
}
