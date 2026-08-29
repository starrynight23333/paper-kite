package com.starrynight.paperkite.data.repository

import com.starrynight.paperkite.data.db.DatabaseHelper
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.util.Constants
import com.starrynight.paperkite.util.TextUtils
import com.starrynight.paperkite.util.TimeUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ClipRepository(private val db: DatabaseHelper) {

    // 串行化「查重 → 插入」的临界区，避免并发捕获时重复入库。
    private val writeMutex = Mutex()

    private fun now(): String = TimeUtils.nowIso()

    private fun makePreview(content: String): String =
        TextUtils.truncateByCodePoints(content.trim().replace("\n", " "), Constants.PREVIEW_LENGTH)

    suspend fun getActiveRecordsPaged(limit: Int, offset: Int): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getActiveRecordsPaged(limit, offset) }

    suspend fun getActiveRecordsByTagPaged(tagId: Long, limit: Int, offset: Int): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getActiveRecordsByTagPaged(tagId, limit, offset) }

    suspend fun getAllActiveRecords(): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getAllActiveRecords() }

    suspend fun getRecentActiveRecords(limit: Int): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getRecentActiveRecords(limit) }

    suspend fun getLatestActiveRecord(): ClipRecord? =
        withContext(Dispatchers.IO) { db.getLatestActiveRecord() }

    suspend fun getFavorites(): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getFavorites() }

    suspend fun getDeletedRecords(): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getDeletedRecords() }

    suspend fun searchRecords(keyword: String): List<ClipRecord> {
        val safe = keyword
            .replace("\\", "\\\\")
            .replace("%", "\\%")
            .replace("_", "\\_")
        return withContext(Dispatchers.IO) { db.searchRecords("%$safe%") }
    }

    suspend fun findByContent(content: String): ClipRecord? =
        withContext(Dispatchers.IO) { db.findByContent(content) }

    suspend fun getRecordById(id: Long): ClipRecord? =
        withContext(Dispatchers.IO) { db.getRecordById(id) }

    suspend fun insertRecord(content: String, title: String? = null, createdAt: String = now()): Long =
        withContext(Dispatchers.IO) {
            // 仅用空白判断空值，落库保留原文，避免 trim 静默丢掉首尾空白/缩进。
            if (content.isBlank()) return@withContext 0L
            val preview = makePreview(content)
            val record = ClipRecord(
                title = if (title.isNullOrBlank()) null else title,
                content = content,
                preview = preview,
                createdAt = createdAt,
                updatedAt = createdAt
            )
            db.insertRecord(record)
        }

    /**
     * 原子的「查重 → 插入或更新时间」。在互斥区内完成，杜绝
     * A→B→A 并发去重竞态导致的重复入库。
     * 返回已存在或新插入的记录 id（空内容返回 0）。
     */
    suspend fun insertOrBump(content: String): Long =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                if (content.isBlank()) {
                    0L
                } else {
                    val existing = db.findByContent(content)
                    if (existing != null) {
                        db.bumpUpdatedAt(existing.id, now())
                        existing.id
                    } else {
                        val preview = makePreview(content)
                        val record = ClipRecord(
                            content = content,
                            preview = preview,
                            createdAt = now(),
                            updatedAt = now()
                        )
                        db.insertRecord(record)
                    }
                }
            }
        }

    suspend fun bumpRecordTime(id: Long) = withContext(Dispatchers.IO) { db.bumpUpdatedAt(id, now()) }

    suspend fun togglePin(id: Long, pinned: Boolean) =
        withContext(Dispatchers.IO) { db.togglePin(id, pinned) }

    suspend fun toggleFavorite(id: Long, fav: Boolean) =
        withContext(Dispatchers.IO) { db.toggleFavorite(id, fav) }

    /**
     * 更新记录内容。
     * @param clearTitle 为 true 时按 title 值写死标题列（null 即清空标题）；
     *                   为 false（默认）时 title 为 null 表示「不修改标题」。
     */
    suspend fun updateContent(id: Long, content: String, title: String? = null, clearTitle: Boolean = false) =
        withContext(Dispatchers.IO) {
            val preview = makePreview(content)
            db.updateContent(id, content, preview, now(), title, clearTitle)
        }

    suspend fun softDelete(id: Long) = withContext(Dispatchers.IO) { db.softDelete(id, now()) }

    suspend fun batchSoftDelete(ids: List<Long>) = withContext(Dispatchers.IO) { db.batchSoftDelete(ids, now()) }

    suspend fun restoreRecord(id: Long) = withContext(Dispatchers.IO) { db.restoreRecord(id, now()) }

    suspend fun restoreRecordKeepPosition(id: Long) =
        withContext(Dispatchers.IO) { db.restoreRecordKeepPosition(id) }

    suspend fun batchRestore(ids: List<Long>) = withContext(Dispatchers.IO) { db.batchRestore(ids, now()) }

    suspend fun hardDelete(record: ClipRecord) = withContext(Dispatchers.IO) { db.hardDelete(record) }

    suspend fun batchHardDelete(ids: List<Long>) = withContext(Dispatchers.IO) { db.batchHardDelete(ids) }

    suspend fun batchToggleFavorite(ids: List<Long>, fav: Boolean) =
        withContext(Dispatchers.IO) { db.batchToggleFavorite(ids, fav) }

    suspend fun batchTogglePin(ids: List<Long>, pinned: Boolean) =
        withContext(Dispatchers.IO) { db.batchTogglePin(ids, pinned) }

    suspend fun getTrashCount(): Int = withContext(Dispatchers.IO) { db.getTrashCount() }

    suspend fun getActiveCount(): Int = withContext(Dispatchers.IO) { db.getActiveCount() }

    suspend fun cleanExpiredDeleted(days: Int) =
        withContext(Dispatchers.IO) {
            db.cleanExpiredDeleted(TimeUtils.isoBefore(days))
        }

    /**
     * 按上限裁剪最旧「未置顶且未收藏」记录，返回本次软删的条数（供上层提示用户）。
     * 置顶与收藏记录永远保留，即使超过上限也不会被软删（见 DatabaseHelper.getExcessIds）。
     */
    suspend fun enforceLimit(limit: Int): Int = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext 0
        // 与 insertOrBump/importBatch 共享互斥区，避免裁剪计数与并发插入竞争。
        writeMutex.withLock {
            // 计数→取超额 id→软删 三步放进单事务，避免中途被置顶/收藏改变而删错。
            db.inTransaction {
                val count = db.getActiveNonPinnedCount()
                if (count <= limit) {
                    0
                } else {
                    val excess = db.getExcessIds(limit)
                    if (excess.isEmpty()) {
                        0
                    } else {
                        db.batchSoftDelete(excess, now())
                        excess.size
                    }
                }
            }
        }
    }

    suspend fun getRecordsByTag(tagId: Long): List<ClipRecord> =
        withContext(Dispatchers.IO) { db.getActiveRecordsByTagPaged(tagId, Int.MAX_VALUE, 0) }

    suspend fun getTotalCount(): Long = withContext(Dispatchers.IO) { db.getActiveCount().toLong() }

    /**
     * 批量导入记录（按内容去重）。
     * 返回 原记录 id → 新插入 id 的映射，供上层重建记录-标签关联。
     */
    suspend fun importBatch(records: List<ClipRecord>): Map<Long, Long> =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                // 整个导入放进单事务，千条级导入不再逐条提交；同时与
                // insertOrBump 共享互斥区，避免导入过程中并发捕获产生重复。
                db.inTransaction {
                    val idMap = mutableMapOf<Long, Long>()
                    for (r in records) {
                        val existing = db.findByContent(r.content)
                        if (existing == null) {
                            if (r.content.isNotBlank()) {
                                val preview = makePreview(r.content)
                                val record = r.copy(
                                    id = 0,
                                    content = r.content,
                                    preview = preview,
                                    createdAt = r.createdAt.ifBlank { now() },
                                    // 保留导入记录的 updatedAt（解析时=createdAt），
                                    // 否则统一置 now() 会打乱原始时间顺序、列表倒序。
                                    updatedAt = r.updatedAt?.ifBlank { now() } ?: now()
                                )
                                val newId = db.insertRecord(record)
                                if (r.id > 0) idMap[r.id] = newId
                            }
                        } else if (r.id > 0) {
                            // 内容已存在：也写入映射（原 id → 已存在记录 id），
                            // 让上层把这些标签关联重建到已有记录上，而不是静默丢弃。
                            idMap[r.id] = existing.id
                        }
                    }
                    idMap
                }
            }
        }

    /**
     * 批量导入纯文本内容（按内容去重），返回实际新增条数。
     * 文本导入没有原始记录 id，无需重建标签关联，直接返回计数供上层提示。
     */
    suspend fun importTextBatch(contents: List<String>): Int =
        withContext(Dispatchers.IO) {
            writeMutex.withLock {
                db.inTransaction {
                    var inserted = 0
                    for (content in contents) {
                        if (content.isBlank()) continue
                        if (db.findByContent(content) != null) continue
                        val record = ClipRecord(
                            content = content,
                            preview = makePreview(content),
                            createdAt = now(),
                            updatedAt = now()
                        )
                        db.insertRecord(record)
                        inserted++
                    }
                    inserted
                }
            }
        }
}
