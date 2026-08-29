package com.starrynight.paperkite.data.db.entity

data class ClipRecord(
    val id: Long = 0,
    val title: String? = null,
    val content: String,
    val preview: String = "",
    val isPinned: Boolean = false,
    val isFavorite: Boolean = false,
    val isDeleted: Boolean = false,
    val createdAt: String,
    val updatedAt: String? = null,
    val deletedAt: String? = null
)

/**
 * 展示用标题：仅返回显式标题；未设置标题时返回 null，由调用方直接展示正文。
 * 首页列表/网格、边栏面板、详情页共用同一套提取逻辑，避免四处重复。
 */
fun ClipRecord.displayTitle(): String? = title?.takeIf { it.isNotBlank() }
