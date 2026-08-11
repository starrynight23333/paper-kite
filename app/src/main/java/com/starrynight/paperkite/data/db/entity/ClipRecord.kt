package com.starrynight.paperkite.data.db.entity

data class ClipRecord(
    val id: Long = 0,
    val title: String? = null,
    val content: String,
    val preview: String = "",
    val categoryId: Long = 0,
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isDeleted: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null
)
