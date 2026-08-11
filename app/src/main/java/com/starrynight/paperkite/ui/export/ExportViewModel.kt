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

    fun exportTxt(context: Context, tagId: Long? = null) {
        _uiState.value = _uiState.value.copy(exporting = true)
        viewModelScope.launch {
            try {
                val (records, tagLabel) = loadByTag(tagId)
                if (records.isEmpty()) {
                    _uiState.value = _uiState.value.copy(exporting = false, message = "没有可导出的记录")
                    return@launch
                }
                val txt = ExportUtils.toTxt(records, tagLabel)
                val filename = buildFilename(tagLabel, "txt")
                writeToFile(context, filename, txt, "text/plain")
                AppLogger.i("Export", "TXT导出成功 | $filename | ${records.size}条")
                _uiState.value = _uiState.value.copy(exporting = false, message = "导出成功: $filename")
            } catch (e: Exception) {
                AppLogger.e("Export", "TXT导出失败", e)
                _uiState.value = _uiState.value.copy(exporting = false, message = "导出失败: ${e.message}")
            }
        }
    }

    fun exportJson(context: Context, tagId: Long? = null) {
        _uiState.value = _uiState.value.copy(exporting = true)
        viewModelScope.launch {
            try {
                val (records, tagLabel) = loadByTag(tagId)
                if (records.isEmpty()) {
                    _uiState.value = _uiState.value.copy(exporting = false, message = "没有可导出的记录")
                    return@launch
                }
                val ids = records.map { it.id }
                val tagMap = tagRepo.batchGetRecordTags(ids)
                val allTags = _uiState.value.allTags
                val recordTags = ids.flatMap { rid ->
                    tagMap[rid]?.map { t -> com.starrynight.paperkite.data.db.entity.RecordTag(rid, t.id) } ?: emptyList()
                }
                val json = ExportUtils.toJson(records, allTags, recordTags, tagLabel)
                val filename = buildFilename(tagLabel, "json")
                writeToFile(context, filename, json, "application/json")
                AppLogger.i("Export", "JSON导出成功 | $filename | ${records.size}条")
                _uiState.value = _uiState.value.copy(exporting = false, message = "导出成功: $filename")
            } catch (e: Exception) {
                AppLogger.e("Export", "JSON导出失败", e)
                _uiState.value = _uiState.value.copy(exporting = false, message = "导出失败: ${e.message}")
            }
        }
    }

    fun exportLogs(context: Context) {
        viewModelScope.launch {
            try {
                val logs = withContext(Dispatchers.IO) { AppLogger.getMergedLogs() }
                if (logs.isBlank()) {
                    _uiState.value = _uiState.value.copy(message = "暂无日志")
                    return@launch
                }
                val stamp = dateStamp()
                val filename = "纸鸢日志_$stamp.txt"
                writeToFile(context, filename, logs, "text/plain")
                AppLogger.i("Export", "日志导出成功 | $filename")
                _uiState.value = _uiState.value.copy(message = "日志导出成功: $filename")
            } catch (e: Exception) {
                _uiState.value = _uiState.value.copy(message = "日志导出失败: ${e.message}")
            }
        }
    }

    fun importJson(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.readText()
                        ?: throw Exception("无法读取文件")
                }
                val result = ExportUtils.parseJsonImport(json)
                if (result.records.isEmpty()) {
                    _uiState.value = _uiState.value.copy(message = "文件中没有可导入的记录")
                    return@launch
                }
                val imported = clipRepo.importBatch(result.records)
                var tagImported = 0
                for (t in result.tags) {
                    if (tagRepo.findByName(t.name) == null) {
                        tagRepo.createTag(t.name)
                        tagImported++
                    }
                }
                for (rt in result.recordTags) {
                    tagRepo.addTagToRecord(rt.recordId, rt.tagId)
                }
                AppLogger.i("Export", "JSON导入完成 | 记录${imported}条 | 标签${tagImported}个")
                _uiState.value = _uiState.value.copy(
                    message = "导入完成: ${imported} 条记录, ${tagImported} 个标签"
                )
            } catch (e: Exception) {
                AppLogger.e("Export", "JSON导入失败", e)
                _uiState.value = _uiState.value.copy(message = "导入失败: ${e.message}")
            }
        }
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }

    private suspend fun loadByTag(tagId: Long?): Pair<List<ClipRecord>, String?> {
        return if (tagId != null && tagId > 0) {
            val tag = _uiState.value.allTags.find { it.id == tagId }
            val records = clipRepo.getRecordsByTag(tagId)
            Pair(records, tag?.name)
        } else {
            Pair(clipRepo.getAllActiveRecords(), null)
        }
    }

    private fun buildFilename(tagLabel: String?, ext: String): String {
        val stamp = dateStamp()
        return if (tagLabel != null) {
            "纸鸢_${tagLabel}_$stamp.$ext"
        } else {
            "纸鸢剪切板_$stamp.$ext"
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
                    ?: throw Exception("无法创建文件")
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(content.toByteArray(Charsets.UTF_8))
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                val file = java.io.File(dir, filename)
                file.writeText(content, Charsets.UTF_8)
            }
        }

    private fun dateStamp(): String {
        val now = Instant.now().atZone(ZoneId.of("Asia/Shanghai"))
        return DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss").format(now)
    }
}
