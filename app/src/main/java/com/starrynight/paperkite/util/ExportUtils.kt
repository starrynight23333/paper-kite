package com.starrynight.paperkite.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.StrictMode
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.google.gson.GsonBuilder
import com.starrynight.paperkite.R
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ExportUtils {

    private val gson = GsonBuilder().setPrettyPrinting().create()
    private val formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        .withZone(ZoneId.of("Asia/Shanghai"))
        .withLocale(Locale.US)

    /**
     * Export records as clean TXT — no numbering, just time + title + content.
     */
    fun toTxt(records: List<ClipRecord>, tagLabel: String? = null): String {
        val sb = StringBuilder()
        sb.appendLine("纸鸢剪贴板导出")
        sb.appendLine("导出时间: ${formatter.format(Instant.now())}")
        if (tagLabel != null) sb.appendLine("分组: $tagLabel")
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
                addProperty("id", r.id)
                addProperty("createdAt", r.createdAt)
                addProperty("time", try {
                    formatter.format(Instant.parse(r.createdAt))
                } catch (_: Exception) { r.createdAt })
                if (!r.title.isNullOrBlank()) addProperty("title", r.title)
                addProperty("content", r.content)
                if (r.isFavorite) addProperty("favorite", true)
                if (r.isPinned) addProperty("pinned", true)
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
            // version 可能是字符串/null，异常时回退默认，不因坏字段丢弃整批已解析记录
            val version = try { root.get("version")?.asInt ?: 1 } catch (_: Exception) { 1 }

            val records = mutableListOf<ClipRecord>()
            val tags = mutableListOf<Tag>()
            val recordTags = mutableListOf<com.starrynight.paperkite.data.db.entity.RecordTag>()

            root.getAsJsonArray("records")?.forEach { el ->
                try {
                    val obj = el.asJsonObject
                    val id = obj.get("id")?.asLong ?: 0L
                    val title = obj.get("title")?.asString
                    val content = obj.get("content")?.asString ?: ""
                    val createdAt = parseCreatedAt(
                        obj.get("createdAt")?.asString,
                        obj.get("time")?.asString
                    )
                    val favorite = obj.get("favorite")?.asBoolean ?: false
                    val pinned = obj.get("pinned")?.asBoolean ?: false
                    records.add(ClipRecord(
                        id = id,
                        title = title,
                        content = content,
                        preview = content.take(100).replace("\n", " "),
                        isFavorite = favorite,
                        isPinned = pinned,
                        createdAt = createdAt,
                        updatedAt = createdAt
                    ))
                } catch (_: Exception) {
                    // 跳过损坏的单条记录，避免一行坏数据导致整个导入失败
                }
            }

            root.getAsJsonArray("tags")?.forEach { el ->
                try {
                    val obj = el.asJsonObject
                    tags.add(Tag(obj.get("id")?.asLong ?: 0, obj.get("name")?.asString ?: ""))
                } catch (_: Exception) {
                    // 跳过损坏的单条标签，避免一条坏数据导致整个导入失败
                }
            }

            root.getAsJsonObject("recordTagMap")?.entrySet()?.forEach { entry ->
                try {
                    val recordId = entry.key.toLong()
                    entry.value.asJsonArray?.forEach { tagId ->
                        recordTags.add(com.starrynight.paperkite.data.db.entity.RecordTag(recordId, tagId.asLong))
                    }
                } catch (_: Exception) {
                    // 跳过损坏的单条记录-标签关联
                }
            }

            ImportResult(records, tags, recordTags, version)
        } catch (_: Exception) {
            ImportResult(emptyList(), emptyList(), emptyList(), 0)
        }
    }

    /**
     * 解析记录时间。优先用 v2 的 `createdAt`（ISO-8601），
     * 缺失时回退到旧版 `time`（显示格式 "yyyy-MM-dd HH:mm:ss"，Asia/Shanghai）。
     */
    private fun parseCreatedAt(raw: String?, display: String?): String {
        val candidate = raw?.takeIf { it.isNotBlank() } ?: display?.takeIf { it.isNotBlank() }
            ?: return TimeUtils.nowIso()
        try {
            return TimeUtils.formatTimestamp(Instant.parse(candidate))
        } catch (_: Exception) {
        }
        return try {
            TimeUtils.formatTimestamp(Instant.from(formatter.parse(candidate)))
        } catch (_: Exception) {
            TimeUtils.nowIso()
        }
    }

    /**
     * 打开「下载」目录，弹出选择器让用户用 MT 管理器等第三方文件管理器跳转到保存目录。
     *
     * 关键点：用 file:// 真实路径，第三方文件管理器（MT 管理器等）才会出现在选择器里；
     * MediaStore 的 content:// 目录 URI 通常只有系统「文件」App 会接管，MT 管理器不响应。
     */
    fun openDownloadsDirectory(context: Context) {
        val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(Uri.fromFile(dir), DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        // targetSdk>=24 会把 file:// 判为 FileUriExposedException 抛出，这里临时放宽再恢复，
        // 让 MT 管理器等能拿到真实目录路径跳转（仅覆盖 startActivity 这一小段）。
        val oldPolicy = StrictMode.getVmPolicy()
        StrictMode.setVmPolicy(StrictMode.VmPolicy.LAX)
        try {
            context.startActivity(Intent.createChooser(intent, context.getString(R.string.choose_file_manager)))
        } catch (_: Exception) {
            // 无文件管理器响应时回退到系统下载页
            try {
                val uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
                context.startActivity(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                )
            } catch (_: Exception) {
                try {
                    context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
                } catch (_: Exception) {
                }
            }
        } finally {
            StrictMode.setVmPolicy(oldPolicy)
        }
    }

    fun shareFile(context: Context, file: File, mimeType: String, authority: String) {
        val uri = FileProvider.getUriForFile(context, authority, file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, context.getString(R.string.share_to)))
    }

    /** 文本批量导入的拆分方式。 */
    enum class TextSplitMode { LINE, BLANK, CUSTOM }

    /**
     * 将一大段文本按规则拆分成若干条独立内容。
     * - LINE: 每行一条
     * - BLANK: 空行分隔（一条记录内部可保留多行）
     * - CUSTOM: 按指定字面量分隔符拆分
     * 先统一 CRLF/CR 为 LF，再拆分；每条 trim 首尾空白并丢弃空条目。
     */
    fun splitTextToItems(text: String, mode: TextSplitMode, separator: String? = null): List<String> {
        if (text.isBlank()) return emptyList()
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        return when (mode) {
            TextSplitMode.LINE -> normalized.split("\n").map { it.trim() }.filter { it.isNotEmpty() }
            TextSplitMode.BLANK -> normalized.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
            TextSplitMode.CUSTOM -> {
                val sep = separator?.takeIf { it.isNotEmpty() } ?: return emptyList()
                normalized.split(sep).map { it.trim() }.filter { it.isNotEmpty() }
            }
        }
    }
}
