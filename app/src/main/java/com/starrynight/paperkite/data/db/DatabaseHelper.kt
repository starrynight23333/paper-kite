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
    context, Constants.DB_NAME, null, 5
) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE ${Constants.TABLE_CLIPBOARD} (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                title TEXT,
                content TEXT NOT NULL,
                preview TEXT DEFAULT '',
                is_pinned INTEGER DEFAULT 0,
                is_favorite INTEGER DEFAULT 0,
                is_deleted INTEGER DEFAULT 0,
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
        db.execSQL("CREATE INDEX idx_clipboard_deleted_at ON ${Constants.TABLE_CLIPBOARD}(deleted_at)")
        db.execSQL("CREATE INDEX idx_clipboard_content ON ${Constants.TABLE_CLIPBOARD}(content)")
        db.execSQL("CREATE INDEX idx_record_tag_tag ON ${Constants.TABLE_RECORD_TAG}(tag_id)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 3) {
            // v3 新增：preview / updated_at / deleted_at（编辑时间与回收站）
            db.execSQL("ALTER TABLE ${Constants.TABLE_CLIPBOARD} ADD COLUMN preview TEXT DEFAULT ''")
            db.execSQL("ALTER TABLE ${Constants.TABLE_CLIPBOARD} ADD COLUMN updated_at TEXT")
            db.execSQL("ALTER TABLE ${Constants.TABLE_CLIPBOARD} ADD COLUMN deleted_at TEXT")
        }
        if (oldVersion < 4) {
            // v4：为历史记录回填 preview（旧库从 v3 升级时 preview 全为 ''）。
            // 边栏面板的搜索与展示依赖 preview，不回填会导致旧记录搜不到、显示空。
            db.execSQL("UPDATE ${Constants.TABLE_CLIPBOARD} SET preview = substr(replace(content, char(10), ' '), 1, ${Constants.PREVIEW_LENGTH}) WHERE preview = ''")
        }
        // 无论从哪个版本升级，都补齐索引（IF NOT EXISTS 幂等）。
        // 旧库升级走的是 onUpgrade，不会经过 onCreate 的建索引逻辑。
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_clipboard_deleted ON ${Constants.TABLE_CLIPBOARD}(is_deleted)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_clipboard_created ON ${Constants.TABLE_CLIPBOARD}(created_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_clipboard_pinned ON ${Constants.TABLE_CLIPBOARD}(is_pinned)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_clipboard_deleted_at ON ${Constants.TABLE_CLIPBOARD}(deleted_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_clipboard_content ON ${Constants.TABLE_CLIPBOARD}(content)")
        db.execSQL("CREATE INDEX IF NOT EXISTS idx_record_tag_tag ON ${Constants.TABLE_RECORD_TAG}(tag_id)")
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // 启用外键约束，让 record_tags 的 ON DELETE CASCADE 真正生效，
        // 删除记录 / 分组时自动清理关联行，避免孤儿数据。
        db.setForeignKeyConstraintsEnabled(true)
    }

    // ==================== ClipRecord operations ====================

    private fun cursorToClipRecord(c: Cursor): ClipRecord = ClipRecord(
        id = c.getLong(c.getColumnIndexOrThrow("id")),
        title = c.getStringOrNull("title"),
        content = c.getString(c.getColumnIndexOrThrow("content")),
        preview = c.getStringOrNull("preview") ?: "",
        isPinned = c.getInt(c.getColumnIndexOrThrow("is_pinned")) != 0,
        isFavorite = c.getInt(c.getColumnIndexOrThrow("is_favorite")) != 0,
        isDeleted = c.getInt(c.getColumnIndexOrThrow("is_deleted")) != 0,
        createdAt = c.getString(c.getColumnIndexOrThrow("created_at")),
        updatedAt = c.getStringOrNull("updated_at"),
        deletedAt = c.getStringOrNull("deleted_at")
    )

    fun getActiveRecordsPaged(limit: Int, offset: Int): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC, id DESC LIMIT ? OFFSET ?",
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
               ORDER BY r.is_pinned DESC, COALESCE(r.updated_at, r.created_at) DESC, r.id DESC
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
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC, id DESC",
            null
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    /** 最近 [limit] 条有效记录（边栏面板 / 复制最近用），置顶优先，避免整表拉回内存。 */
    fun getRecentActiveRecords(limit: Int): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC, id DESC LIMIT ?",
            arrayOf(limit.toString())
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    /** 最新一条有效记录（「复制最近」手势），按编辑时间倒序，不考虑置顶。 */
    fun getLatestActiveRecord(): ClipRecord? {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 ORDER BY COALESCE(updated_at, created_at) DESC, id DESC LIMIT 1",
            null
        )
        val result = if (c.moveToFirst()) cursorToClipRecord(c) else null
        c.close()
        return result
    }

    fun getFavorites(): List<ClipRecord> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND is_favorite=1 ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC, id DESC",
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
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=1 ORDER BY deleted_at DESC, id DESC",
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
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND (content LIKE ? ESCAPE '\\' OR title LIKE ? ESCAPE '\\') ORDER BY is_pinned DESC, COALESCE(updated_at, created_at) DESC, id DESC LIMIT ${Constants.SEARCH_RESULT_LIMIT}",
            arrayOf(keyword, keyword)
        )
        val list = mutableListOf<ClipRecord>()
        while (c.moveToNext()) list.add(cursorToClipRecord(c))
        c.close()
        return list
    }

    fun findByContent(content: String): ClipRecord? {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT * FROM ${Constants.TABLE_CLIPBOARD} WHERE content=? AND is_deleted=0 ORDER BY created_at DESC, id DESC LIMIT 1",
            arrayOf(content)
        )
        val result = if (c.moveToFirst()) cursorToClipRecord(c) else null
        c.close()
        return result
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
            put("is_pinned", if (record.isPinned) 1 else 0)
            put("is_favorite", if (record.isFavorite) 1 else 0)
            put("is_deleted", if (record.isDeleted) 1 else 0)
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

    fun updateContent(id: Long, content: String, preview: String, now: String, title: String?, clearTitle: Boolean) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            if (clearTitle) {
                // 显式清空：编辑界面标题框被清空时，必须把旧标题也写掉
                if (title == null) putNull("title") else put("title", title)
            } else {
                // 未显式清空：title 为 null 表示「不修改标题」（如悬浮窗只改内容）
                title?.let { put("title", it) }
            }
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

    // SQLite 单条语句可绑定的变量数有上限（旧设备默认 999），
    // 批量 IN 列表过大时按 500 一批分批执行，避免 "too many SQL variables" 崩溃。
    private inline fun forEachChunk(items: List<Long>, chunkSize: Int = 500, block: (List<Long>) -> Unit) {
        if (items.isEmpty()) return
        var i = 0
        while (i < items.size) {
            block(items.subList(i, minOf(i + chunkSize, items.size)))
            i += chunkSize
        }
    }

    fun batchSoftDelete(ids: List<Long>, time: String) {
        forEachChunk(ids) { chunk ->
            val db = writableDatabase
            val placeholders = chunk.joinToString(",") { "?" }
            val cv = ContentValues().apply {
                put("is_deleted", 1)
                put("deleted_at", time)
            }
            db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", chunk.map { it.toString() }.toTypedArray())
        }
    }

    fun restoreRecord(id: Long, time: String) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("is_deleted", 0)
            putNull("deleted_at")
            put("updated_at", time)
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun restoreRecordKeepPosition(id: Long) {
        val db = writableDatabase
        val cv = ContentValues().apply {
            put("is_deleted", 0)
            putNull("deleted_at")
        }
        db.update(Constants.TABLE_CLIPBOARD, cv, "id=?", arrayOf(id.toString()))
    }

    fun batchRestore(ids: List<Long>, time: String) {
        forEachChunk(ids) { chunk ->
            val db = writableDatabase
            val placeholders = chunk.joinToString(",") { "?" }
            val cv = ContentValues().apply {
                put("is_deleted", 0)
                putNull("deleted_at")
                put("updated_at", time)
            }
            db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", chunk.map { it.toString() }.toTypedArray())
        }
    }

    fun hardDelete(record: ClipRecord) {
        val db = writableDatabase
        db.delete(Constants.TABLE_CLIPBOARD, "id=?", arrayOf(record.id.toString()))
    }

    fun batchHardDelete(ids: List<Long>) {
        forEachChunk(ids) { chunk ->
            val db = writableDatabase
            val placeholders = chunk.joinToString(",") { "?" }
            db.delete(Constants.TABLE_CLIPBOARD, "id IN ($placeholders)", chunk.map { it.toString() }.toTypedArray())
        }
    }

    fun batchToggleFavorite(ids: List<Long>, fav: Boolean) {
        forEachChunk(ids) { chunk ->
            val db = writableDatabase
            val placeholders = chunk.joinToString(",") { "?" }
            val cv = ContentValues().apply { put("is_favorite", if (fav) 1 else 0) }
            db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", chunk.map { it.toString() }.toTypedArray())
        }
    }

    fun batchTogglePin(ids: List<Long>, pinned: Boolean) {
        forEachChunk(ids) { chunk ->
            val db = writableDatabase
            val placeholders = chunk.joinToString(",") { "?" }
            val cv = ContentValues().apply { put("is_pinned", if (pinned) 1 else 0) }
            db.update(Constants.TABLE_CLIPBOARD, cv, "id IN ($placeholders)", chunk.map { it.toString() }.toTypedArray())
        }
    }

    fun cleanExpiredDeleted(deadline: String) {
        val db = writableDatabase
        db.delete(
            Constants.TABLE_CLIPBOARD,
            "is_deleted=1 AND deleted_at<?",
            arrayOf(deadline)
        )
    }

    fun getActiveNonPinnedCount(): Int {
        val db = readableDatabase
        val c = db.rawQuery("SELECT COUNT(*) FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND is_pinned=0 AND is_favorite=0", null)
        val count = if (c.moveToFirst()) c.getInt(0) else 0
        c.close()
        return count
    }

    /**
     * 取超出上限、需要被裁剪的记录 id。只裁剪「未置顶且未收藏」记录：
     * 置顶与收藏记录永远保留，绝不能被记录数上限软删。
     */
    fun getExcessIds(offset: Int): List<Long> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT id FROM ${Constants.TABLE_CLIPBOARD} WHERE is_deleted=0 AND is_pinned=0 AND is_favorite=0 ORDER BY COALESCE(updated_at, created_at) DESC, id DESC LIMIT -1 OFFSET ?",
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
        return id
    }

    fun deleteRecordTagsByTagId(tagId: Long) {
        val db = writableDatabase
        db.delete(Constants.TABLE_RECORD_TAG, "tag_id=?", arrayOf(tagId.toString()))
    }

    fun deleteTag(tagId: Long) {
        val db = writableDatabase
        db.delete(Constants.TABLE_TAG, "id=?", arrayOf(tagId.toString()))
    }

    /** 重命名分组。与已存在名称冲突时忽略冲突（返回 0），而不是抛异常崩溃。 */
    fun renameTag(id: Long, name: String): Int {
        val db = writableDatabase
        val cv = ContentValues().apply { put("name", name) }
        return db.updateWithOnConflict(
            Constants.TABLE_TAG, cv, "id=?", arrayOf(id.toString()),
            SQLiteDatabase.CONFLICT_IGNORE
        )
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

    // 不加事务：调用方（TagRepository.setRecordTags）已在外层 inTransaction 包裹，
    // 这里再 beginTransaction 会抛「Cannot start a transaction within a transaction」。
    fun addRecordTags(recordTags: List<RecordTag>) {
        val db = writableDatabase
        for (rt in recordTags) {
            val cv = ContentValues().apply {
                put("record_id", rt.recordId)
                put("tag_id", rt.tagId)
            }
            db.insertWithOnConflict(Constants.TABLE_RECORD_TAG, null, cv, SQLiteDatabase.CONFLICT_IGNORE)
        }
    }

    fun batchGetRecordTags(recordIds: List<Long>): Map<Long, List<Tag>> {
        val map = mutableMapOf<Long, MutableList<Tag>>()
        forEachChunk(recordIds) { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            val db = readableDatabase
            val c = db.rawQuery(
                "SELECT rt.record_id, t.id, t.name FROM ${Constants.TABLE_TAG} t JOIN ${Constants.TABLE_RECORD_TAG} rt ON t.id=rt.tag_id WHERE rt.record_id IN ($placeholders) ORDER BY t.name",
                chunk.map { it.toString() }.toTypedArray()
            )
            while (c.moveToNext()) {
                val recordId = c.getLong(0)
                val tag = Tag(id = c.getLong(1), name = c.getString(2))
                map.getOrPut(recordId) { mutableListOf() }.add(tag)
            }
            c.close()
        }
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

    /** 在单个数据库事务中执行 block，成功则提交，异常则回滚。 */
    fun <T> inTransaction(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        return try {
            val result = block()
            db.setTransactionSuccessful()
            result
        } finally {
            db.endTransaction()
        }
    }

    private fun Cursor.getStringOrNull(columnName: String): String? {
        val idx = getColumnIndex(columnName)
        if (idx == -1) return null
        if (isNull(idx)) return null
        return getString(idx)
    }
}
