package com.starrynight.paperkite.util

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

object ExportUtils {

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.of("Asia/Shanghai"))

    /**
     * Export records as clean TXT — no numbering, just time + title + content.
     */
    fun toTxt(records: List<ClipRecord>, tagLabel: String? = null): String {
        val sb = StringBuilder()
        sb.appendLine("纸鸢剪切板导出")
        sb.appendLine("导出时间: ${formatter.format(Instant.now())}")
        if (tagLabel != null) sb.appendLine("标签: $tagLabel")
        sb.appendLine("记录数: ${records.size}")
        sb.appendLine("=".repeat(50))
        sb.appendLine()

        for (r in records) {
            val time = try {
                formatter.format(Instant.parse(r.createdAt))
            } catch (_: Exception) {
                r.createdAt
            }
            sb.appendLine("时间: $time")
            if (!r.title.isNullOrBlank()) sb.appendLine("标题: ${r.title}")
            sb.appendLine()
            sb.appendLine(r.content.trimEnd())
            sb.appendLine()
            sb.appendLine("-".repeat(50))
            sb.appendLine()
        }
        return sb.toString()
    }

    /**
     * Export records as properly formatted JSON with timestamps.
     */
    fun toJson(
        records: List<ClipRecord>,
        tags: List<Tag>,
        recordTags: List<com.starrynight.paperkite.data.db.entity.RecordTag>,
        tagLabel: String? = null
    ): String {
        val recordArray = JsonArray()
        for (r in records) {
            val obj = JsonObject().apply {
                addProperty("time", try {
                    formatter.format(Instant.parse(r.createdAt))
                } catch (_: Exception) { r.createdAt })
                if (!r.title.isNullOrBlank()) addProperty("title", r.title)
                addProperty("content", r.content)
                if (r.isFavorite) addProperty("favorite", true)
                if (r.isPinned) addProperty("pinned", true)
                if (r.sortOrder != 0) addProperty("sortOrder", r.sortOrder)
            }
            recordArray.add(obj)
        }

        val tagArray = JsonArray()
        for (t in tags) {
            tagArray.add(JsonObject().apply {
                addProperty("id", t.id)
                addProperty("name", t.name)
            })
        }

        val tagMap = JsonObject()
        for (rt in recordTags) {
            val arr = tagMap.getAsJsonArray(rt.recordId.toString()) ?: JsonArray()
            arr.add(rt.tagId)
            tagMap.add(rt.recordId.toString(), arr)
        }

        val root = JsonObject().apply {
            addProperty("app", "纸鸢 (PaperKite)")
            addProperty("version", 2)
            addProperty("exportTime", formatter.format(Instant.now()))
            if (tagLabel != null) addProperty("tag", tagLabel)
            addProperty("recordCount", records.size)
            add("records", recordArray)
            add("tags", tagArray)
            add("recordTagMap", tagMap)
        }

        return gson.toJson(root)
    }

    data class ImportResult(
        val records: List<ClipRecord>,
        val tags: List<Tag>,
        val recordTags: List<com.starrynight.paperkite.data.db.entity.RecordTag>,
        val version: Int
    )

    /**
     * Parse JSON import — supports v1 and v2 formats.
     */
    fun parseJsonImport(json: String): ImportResult {
        return try {
            val root = com.google.gson.JsonParser.parseString(json).asJsonObject
            val version = root.get("version")?.asInt ?: 1

            val records = mutableListOf<ClipRecord>()
            val tags = mutableListOf<Tag>()
            val recordTags = mutableListOf<com.starrynight.paperkite.data.db.entity.RecordTag>()

            root.getAsJsonArray("records")?.forEach { el ->
                val obj = el.asJsonObject
                val time = obj.get("time")?.asString ?: Instant.now().toString()
                val title = obj.get("title")?.asString
                val content = obj.get("content")?.asString ?: ""
                val sortOrder = obj.get("sortOrder")?.asInt ?: 0
                records.add(ClipRecord(
                    title = title,
                    content = content,
                    preview = content.take(100).replace("\n", " "),
                    sortOrder = sortOrder,
                    createdAt = time,
                    updatedAt = time
                ))
            }

            root.getAsJsonArray("tags")?.forEach { el ->
                val obj = el.asJsonObject
                tags.add(Tag(obj.get("id")?.asLong ?: 0, obj.get("name")?.asString ?: ""))
            }

            root.getAsJsonObject("recordTagMap")?.entrySet()?.forEach { entry ->
                val recordId = entry.key.toLong()
                entry.value.asJsonArray?.forEach { tagId ->
                    recordTags.add(com.starrynight.paperkite.data.db.entity.RecordTag(recordId, tagId.asLong))
                }
            }

            ImportResult(records, tags, recordTags, version)
        } catch (_: Exception) {
            ImportResult(emptyList(), emptyList(), emptyList(), 0)
        }
    }

    fun shareFile(context: Context, file: File, mimeType: String, authority: String) {
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享到"))
    }
}
