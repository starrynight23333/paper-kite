package com.starrynight.paperkite.ui.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.util.AppLogger
import com.starrynight.paperkite.util.ExportUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class ExportUiState(
    val exporting: Boolean = false,
    val message: String? = null,
    val allTags: List<Tag> = emptyList()
)

class ExportViewModel : ViewModel() {
    private val clipRepo = PaperKiteApp.instance.clipRepository
    private val tagRepo = PaperKiteApp.instance.tagRepository

    private val _uiState = MutableStateFlow(ExportUiState())
    val uiState: StateFlow<ExportUiState> = _uiState

    fun loadTags() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(allTags = tagRepo.getAllTags())
        }
    }

    fun exportTxt(context: Context, tagId: Long? = null, favoritesOnly: Boolean = false) {
        _uiState.value = _uiState.value.copy(exporting = true)
        viewModelScope.launch {
            try {
                val (records, tagLabel) = loadByScope(tagId, favoritesOnly)
                if (records.isEmpty()) {
                    _uiState.value = _uiState.value.copy(exporting = false, message = PaperKiteApp.instance.getString(R.string.no_records_to_export))
                    return@launch
                }
                val txt = withContext(Dispatchers.IO) { ExportUtils.toTxt(records, tagLabel) }
                val filename = buildFilename(tagLabel, "txt")
                writeToFile(context, filename, txt, "text/plain")
                AppLogger.i("Export", "TXT导出成功 | $filename | ${records.size}条")
                _uiState.value = _uiState.value.copy(exporting = false, message = PaperKiteApp.instance.getString(R.string.export_success, filename))
            } catch (e: Exception) {
                AppLogger.e("Export", "TXT导出失败", e)
                _uiState.value = _uiState.value.copy(exporting = false, message = PaperKiteApp.instance.getString(R.string.export_failed, e.message))
            }
        }
    }

    fun exportJson(context: Context, tagId: Long? = null, favoritesOnly: Boolean = false) {
        _uiState.value = _uiState.value.copy(exporting = true)
        viewModelScope.launch {
            try {
                val (records, tagLabel) = loadByScope(tagId, favoritesOnly)
                if (records.isEmpty()) {
                    _uiState.value = _uiState.value.copy(exporting = false, message = PaperKiteApp.instance.getString(R.string.no_records_to_export))
                    return@launch
                }
                val ids = records.map { it.id }
                val tagMap = tagRepo.batchGetRecordTags(ids)
                val recordTags = ids.flatMap { rid ->
                    tagMap[rid]?.map { t -> com.starrynight.paperkite.data.db.entity.RecordTag(rid, t.id) } ?: emptyList()
                }
                // 只导出这些记录实际引用的分组，避免无关分组泄漏进文件、重新导入时重建空分组
                val usedTagIds = recordTags.map { it.tagId }.toSet()
                val usedTags = _uiState.value.allTags.filter { it.id in usedTagIds }
                val json = withContext(Dispatchers.IO) { ExportUtils.toJson(records, usedTags, recordTags, tagLabel) }
                val filename = buildFilename(tagLabel, "json")
                writeToFile(context, filename, json, "application/json")
                AppLogger.i("Export", "JSON导出成功 | $filename | ${records.size}条")
                _uiState.value = _uiState.value.copy(exporting = false, message = PaperKiteApp.instance.getString(R.string.export_success, filename))
            } catch (e: Exception) {
                AppLogger.e("Export", "JSON导出失败", e)
                _uiState.value = _uiState.value.copy(exporting = false, message = PaperKiteApp.instance.getString(R.string.export_failed, e.message))
            }
        }
    }

    fun exportLogs(context: Context) {
        viewModelScope.launch {
            try {
                val logs = withContext(Dispatchers.IO) { AppLogger.getMergedLogs() }
                if (logs.isBlank()) {
                    _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.no_logs))
                    return@launch
                }
                val stamp = dateStamp()
                val filename = "纸鸢日志_$stamp.txt"
                writeToFile(context, filename, logs, "text/plain")
                AppLogger.i("Export", "日志导出成功 | $filename")
                _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.log_export_success, filename))
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.log_export_failed, e.message))
            }
        }
    }

    fun importJson(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw Exception(PaperKiteApp.instance.getString(R.string.cannot_read_file))
                    stream.bufferedReader().use { it.readText() }
                }
                val result = ExportUtils.parseJsonImport(json)
                if (result.records.isEmpty()) {
                    _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.no_import_records))
                    return@launch
                }
                val idMap = clipRepo.importBatch(result.records)

                // 旧分组 id → 新分组 id 映射
                val tagIdMap = mutableMapOf<Long, Long>()
                var tagImported = 0
                for (t in result.tags) {
                    val existedBefore = tagRepo.findByName(t.name) != null
                    val newId = tagRepo.createTag(t.name)
                    if (!existedBefore && newId > 0) tagImported++
                    if (newId > 0) tagIdMap[t.id] = newId
                }

                // 用映射后的 id 重建记录-标签关联
                var tagLinkCount = 0
                for (rt in result.recordTags) {
                    val newRecordId = idMap[rt.recordId] ?: continue
                    val newTagId = tagIdMap[rt.tagId] ?: continue
                    tagRepo.addTagToRecord(newRecordId, newTagId)
                    tagLinkCount++
                }
                // 导入也要受记录数上限约束
                clipRepo.enforceLimit(PaperKiteApp.instance.preferences.recordLimit)
                AppLogger.i("Export", "JSON导入完成 | 记录${idMap.size}条 | 分组${tagImported}个 | 标签关联${tagLinkCount}条")
                _uiState.value = _uiState.value.copy(
                    message = PaperKiteApp.instance.getString(R.string.import_success, idMap.size, tagImported)
                )
            } catch (e: Exception) {
                AppLogger.e("Export", "JSON导入失败", e)
                _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.import_failed, e.message))
            }
        }
    }

    /** 批量文本导入：按拆分规则切分 → 去重入库 → 受上限约束。 */
    fun importText(text: String, mode: ExportUtils.TextSplitMode, separator: String? = null) {
        viewModelScope.launch {
            try {
                val items = ExportUtils.splitTextToItems(text, mode, separator)
                if (items.isEmpty()) {
                    _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.no_import_records))
                    return@launch
                }
                val inserted = withContext(Dispatchers.IO) { clipRepo.importTextBatch(items) }
                clipRepo.enforceLimit(PaperKiteApp.instance.preferences.recordLimit)
                AppLogger.i("Export", "文本导入完成 | 输入${items.size}条 | 新增${inserted}条")
                _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.import_text_success, inserted))
            } catch (e: Exception) {
                AppLogger.e("Export", "文本导入失败", e)
                _uiState.value = _uiState.value.copy(message = PaperKiteApp.instance.getString(R.string.import_failed, e.message))
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    private suspend fun loadByScope(tagId: Long?, favoritesOnly: Boolean): Pair<List<ClipRecord>, String?> {
        return when {
            tagId != null && tagId > 0 -> {
                val tag = _uiState.value.allTags.find { it.id == tagId }
                Pair(clipRepo.getRecordsByTag(tagId), tag?.name)
            }
            favoritesOnly -> Pair(clipRepo.getFavorites(), "收藏")
            else -> Pair(clipRepo.getAllActiveRecords(), null)
        }
    }

    private fun buildFilename(tagLabel: String?, ext: String): String {
        val stamp = dateStamp()
        return if (tagLabel != null) {
            // 文件名不能含 / \ : * ? " < > | 等非法字符，替换为 _ 避免导出失败
            val safe = tagLabel.replace(Regex("[/\\\\:*?\"<>|]"), "_")
            "纸鸢_${safe}_$stamp.$ext"
        } else {
            "纸鸢剪贴板_$stamp.$ext"
        }
    }

    private suspend fun writeToFile(context: Context, filename: String, content: String, mimeType: String) =
        withContext(Dispatchers.IO) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, filename)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                }
                val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw Exception(PaperKiteApp.instance.getString(R.string.cannot_create_file))
                val os = context.contentResolver.openOutputStream(uri)
                    ?: throw Exception(PaperKiteApp.instance.getString(R.string.cannot_write_file))
                os.use { it.write(content.toByteArray(Charsets.UTF_8)) }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = java.io.File(dir, filename)
                file.writeText(content, Charsets.UTF_8)
            }
        }

    private fun dateStamp(): String {
        val now = Instant.now().atZone(ZoneId.of("Asia/Shanghai"))
        // 毫秒级时间戳：同一秒内多次导出不会互相覆盖同名文件
        return DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss_SSS").format(now)
    }
}
