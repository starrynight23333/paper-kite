package com.starrynight.paperkite.data.repository

import com.starrynight.paperkite.data.db.DatabaseHelper
import com.starrynight.paperkite.data.db.entity.RecordTag
import com.starrynight.paperkite.data.db.entity.Tag
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TagRepository(private val db: DatabaseHelper) {

    suspend fun getAllTags(): List<Tag> = withContext(Dispatchers.IO) { db.getAllTags() }

    suspend fun createTag(name: String): Long = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext 0L
        val id = db.createTag(trimmed)
        if (id > 0) id else (db.getTagIdByName(trimmed) ?: 0L)
    }

    suspend fun findByName(name: String): Tag? = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return@withContext null
        db.findTagByName(trimmed)
    }

    suspend fun deleteTagCascade(tagId: Long) = withContext(Dispatchers.IO) {
        // 删除分组与其关联放同一事务，避免进程中断留下「无关联的孤儿分组」。
        db.inTransaction {
            db.deleteRecordTagsByTagId(tagId)
            db.deleteTag(tagId)
        }
    }

    suspend fun deleteTag(tagId: Long) = withContext(Dispatchers.IO) { db.deleteTag(tagId) }

    /** 重命名分组。名称与已有分组冲突时返回 false（DB 层已 CONFLICT_IGNORE 防崩溃）。 */
    suspend fun renameTag(id: Long, name: String): Boolean = withContext(Dispatchers.IO) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) false else db.renameTag(id, trimmed) > 0
    }

    suspend fun getRecordTags(recordId: Long): List<Tag> =
        withContext(Dispatchers.IO) { db.getRecordTags(recordId) }

    suspend fun addTagToRecord(recordId: Long, tagId: Long) =
        withContext(Dispatchers.IO) { db.addTagToRecord(RecordTag(recordId, tagId)) }

    suspend fun removeRecordTags(recordId: Long) =
        withContext(Dispatchers.IO) { db.removeRecordTags(recordId) }

    suspend fun setRecordTags(recordId: Long, tagIds: List<Long>) = withContext(Dispatchers.IO) {
        // 删除+重建放同一事务，避免进程恰好中断时该记录的标签全丢
        db.inTransaction {
            db.removeRecordTags(recordId)
            if (tagIds.isNotEmpty()) {
                db.addRecordTags(tagIds.map { RecordTag(recordId, it) })
            }
        }
    }

    suspend fun batchGetRecordTags(recordIds: List<Long>): Map<Long, List<Tag>> =
        withContext(Dispatchers.IO) { db.batchGetRecordTags(recordIds) }
}
