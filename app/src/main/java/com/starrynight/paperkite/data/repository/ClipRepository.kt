package com.starrynight.paperkite.data.repository

import com.starrynight.paperkite.data.db.DatabaseHelper
import com.starrynight.paperkite.data.db.entity.ClipRecord
import java.time.Instant

class ClipRepository(private val db: DatabaseHelper) {

    private fun now(): String = Instant.now().toString()

    suspend fun getActiveRecordsPaged(limit: Int, offset: Int): List<ClipRecord> =
        db.getActiveRecordsPaged(limit, offset)

    suspend fun getActiveRecordsByTagPaged(tagId: Long, limit: Int, offset: Int): List<ClipRecord> =
        db.getActiveRecordsByTagPaged(tagId, limit, offset)

    suspend fun getAllActiveRecords(): List<ClipRecord> = db.getAllActiveRecords()

    suspend fun getFavorites(): List<ClipRecord> = db.getFavorites()

    suspend fun getDeletedRecords(): List<ClipRecord> = db.getDeletedRecords()

    suspend fun searchRecords(keyword: String): List<ClipRecord> {
        val safe = keyword
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return db.searchRecords("%$safe%")
    }

    suspend fun findByContent(content: String): ClipRecord? = db.findByContent(content)

    suspend fun findByContents(contents: List<String>): Set<String> =
        db.findByContents(contents).toSet()

    suspend fun getRecordById(id: Long): ClipRecord? = db.getRecordById(id)

    suspend fun insertRecord(content: String, title: String? = null, createdAt: String = now()): Long {
        val clean = content.trim()
        if (clean.isEmpty()) return 0
        val preview = clean.take(100).replace("\n", " ")
        val record = ClipRecord(
            title = if (title.isNullOrBlank()) null else title,
            content = clean,
            preview = preview,
            createdAt = createdAt,
            updatedAt = createdAt
        )
        return db.insertRecord(record)
    }

    suspend fun bumpRecordTime(id: Long) = db.bumpUpdatedAt(id, now())

    suspend fun togglePin(id: Long, pinned: Boolean) = db.togglePin(id, pinned)

    suspend fun toggleFavorite(id: Long, fav: Boolean) = db.toggleFavorite(id, fav)

    suspend fun updateContent(id: Long, content: String, title: String? = null) {
        val clean = content.trim()
        val preview = clean.take(100).replace("\n", " ")
        db.updateContent(id, title, clean, preview, now())
    }

    suspend fun softDelete(id: Long) = db.softDelete(id, now())

    suspend fun batchSoftDelete(ids: List<Long>) = db.batchSoftDelete(ids, now())

    suspend fun restoreRecord(id: Long) = db.restoreRecord(id)

    suspend fun batchRestore(ids: List<Long>) = db.batchRestore(ids)

    suspend fun hardDelete(record: ClipRecord) = db.hardDelete(record)

    suspend fun batchHardDelete(ids: List<Long>) = db.batchHardDelete(ids)

    suspend fun batchToggleFavorite(ids: List<Long>, fav: Boolean) = db.batchToggleFavorite(ids, fav)

    suspend fun batchTogglePin(ids: List<Long>, pinned: Boolean) = db.batchTogglePin(ids, pinned)

    suspend fun getTrashCount(): Int = db.getTrashCount()

    suspend fun getActiveCount(): Int = db.getActiveCount()

    suspend fun cleanExpiredDeleted(days: Int) {
        val deadline = Instant.now().minusSeconds(days * 86400L).toString()
        db.cleanOrphanRecordTags(deadline)
        db.cleanExpiredDeleted(deadline)
    }

    suspend fun enforceLimit(limit: Int) {
        if (limit <= 0) return
        val count = db.getActiveCount()
        if (count > limit) {
            val excess = db.getExcessIds(limit)
            if (excess.isNotEmpty()) {
                batchSoftDelete(excess)
            }
        }
    }

    suspend fun getRecordsByTag(tagId: Long): List<ClipRecord> =
        db.getActiveRecordsByTagPaged(tagId, Int.MAX_VALUE, 0)

    suspend fun getTotalCount(): Long = db.getActiveCount().toLong()

    suspend fun getAllActiveRecordsManualSort(): List<ClipRecord> =
        db.getAllActiveRecordsManualSort()

    suspend fun cleanExpired() {
        val days = 30
        val deadline = Instant.now().minusSeconds(days * 86400L).toString()
        db.cleanOrphanRecordTags(deadline)
        db.cleanExpiredDeleted(deadline)
    }

    suspend fun importBatch(records: List<ClipRecord>): Int {
        var count = 0
        for (r in records) {
            val existing = db.findBySimilarContent(r.content.take(200))
            if (existing == null) {
                val clean = r.content.trim()
                if (clean.isNotEmpty()) {
                    val preview = clean.take(100).replace("\n", " ")
                    val record = r.copy(
                        id = 0,
                        content = clean,
                        preview = preview,
                        createdAt = r.createdAt.ifBlank { now() },
                        updatedAt = now()
                    )
                    db.insertRecord(record)
                    count++
                }
            }
        }
        return count
    }
}
