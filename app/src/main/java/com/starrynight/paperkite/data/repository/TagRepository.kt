package com.starrynight.paperkite.data.repository

import com.starrynight.paperkite.data.db.DatabaseHelper
import com.starrynight.paperkite.data.db.entity.RecordTag
import com.starrynight.paperkite.data.db.entity.Tag

class TagRepository(private val db: DatabaseHelper) {

    suspend fun getAllTags(): List<Tag> = db.getAllTags()

    suspend fun createTag(name: String): Long {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return 0
        val id = db.createTag(trimmed)
        return if (id > 0) id else (db.getTagIdByName(trimmed) ?: 0)
    }

    suspend fun findByName(name: String): Tag? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        return db.findTagByName(trimmed)
    }

    suspend fun deleteTagCascade(tagId: Long) {
        db.deleteRecordTagsByTagId(tagId)
        db.deleteTag(tagId)
    }

    suspend fun deleteTag(tagId: Long) = db.deleteTag(tagId)

    suspend fun renameTag(id: Long, name: String) = db.renameTag(id, name)

    suspend fun getRecordTags(recordId: Long): List<Tag> = db.getRecordTags(recordId)

    suspend fun addTagToRecord(recordId: Long, tagId: Long) =
        db.addTagToRecord(RecordTag(recordId, tagId))

    suspend fun removeRecordTags(recordId: Long) = db.removeRecordTags(recordId)

    suspend fun setRecordTags(recordId: Long, tagIds: List<Long>) {
        db.removeRecordTags(recordId)
        if (tagIds.isNotEmpty()) {
            db.addRecordTags(tagIds.map { RecordTag(recordId, it) })
        }
    }

    suspend fun batchGetRecordTags(recordIds: List<Long>): Map<Long, List<Tag>> =
        db.batchGetRecordTags(recordIds)
}
