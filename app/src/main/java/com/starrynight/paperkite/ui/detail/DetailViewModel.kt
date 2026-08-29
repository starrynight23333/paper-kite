package com.starrynight.paperkite.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.util.Constants
import com.starrynight.paperkite.util.TimeUtils
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class DetailUiState(
    val record: ClipRecord? = null,
    val tags: List<Tag> = emptyList(),
    val allTags: List<Tag> = emptyList(),
    val editing: Boolean = false,
    val isNew: Boolean = false,
    val editTitle: String = "",
    val editText: String = "",
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val saved: Boolean = false,
    val error: String? = null,
    val message: String? = null
)

class DetailViewModel : ViewModel() {
    private val clipRepo = PaperKiteApp.instance.clipRepository
    private val tagRepo = PaperKiteApp.instance.tagRepository

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState

    // 是否已完成首次加载。配合 Activity 旋转复用（by viewModels）使用：
    // 旋转后 onCreate 再次执行，若已初始化则不重新 load，避免覆盖未保存的编辑。
    private var initialized = false
    val isInitialized: Boolean get() = initialized

    // Undo/redo history — save snapshot on every significant change
    private val undoStack = mutableListOf<String>()
    private val redoStack = mutableListOf<String>()
    private var ignoreNextChange = false

    // 新建笔记尚未落库时暂存的标签，save() 成功后写入关联，避免分组丢失
    private var pendingTagIds: List<Long> = emptyList()

    fun loadRecord(id: Long, editMode: Boolean = false) {
        if (initialized) return
        viewModelScope.launch {
            val record = clipRepo.getRecordById(id)
            if (record != null) {
                val tags = tagRepo.getRecordTags(id)
                val allTags = tagRepo.getAllTags()
                _uiState.value = _uiState.value.copy(
                    record = record,
                    tags = tags,
                    allTags = allTags,
                    editing = editMode,
                    editTitle = record.title ?: "",
                    editText = record.content
                )
                undoStack.clear()
                redoStack.clear()
                initialized = true
                refreshUndoRedoState()
            }
        }
    }

    fun startNew() {
        newNote()
    }

    fun startEdit() {
        val record = _uiState.value.record ?: return
        _uiState.value = _uiState.value.copy(
            editing = true,
            editTitle = record.title ?: "",
            editText = record.content
        )
        undoStack.clear()
        redoStack.clear()
        refreshUndoRedoState()
    }

    fun newNote() {
        undoStack.clear()
        redoStack.clear()
        pendingTagIds = emptyList()
        initialized = true
        _uiState.value = DetailUiState(editing = true, isNew = true)
        // 加载全部分组，否则新建笔记打开分组面板时列表为空
        refreshAllTags()
    }

    fun onTextChanged(newText: String) {
        if (ignoreNextChange) {
            ignoreNextChange = false
            return
        }
        _uiState.value = _uiState.value.copy(editText = newText)
    }

    fun onTitleChanged(newTitle: String) {
        _uiState.value = _uiState.value.copy(editTitle = newTitle)
    }

    fun pushUndoState(oldText: String, newText: String) {
        // 允许 oldText 为空：这样从空内容开始输入也能撤回回空初始态
        if (oldText == newText) return
        undoStack.add(oldText)
        if (undoStack.size > Constants.UNDO_MAX) undoStack.removeAt(0)
        redoStack.clear()
        refreshUndoRedoState()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(_uiState.value.editText)
        val prev = undoStack.removeAt(undoStack.lastIndex)
        ignoreNextChange = true
        _uiState.value = _uiState.value.copy(editText = prev)
        refreshUndoRedoState()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(_uiState.value.editText)
        val next = redoStack.removeAt(redoStack.lastIndex)
        ignoreNextChange = true
        _uiState.value = _uiState.value.copy(editText = next)
        refreshUndoRedoState()
    }

    private fun refreshUndoRedoState() {
        _uiState.value = _uiState.value.copy(
            canUndo = undoStack.isNotEmpty(),
            canRedo = redoStack.isNotEmpty()
        )
    }

    fun save() {
        viewModelScope.launch {
            val state = _uiState.value
            // 只做空判断，落库保留原文，避免 trim 静默删掉首尾空白/缩进（代码、Markdown 等）。
            val content = state.editText
            if (content.isBlank()) {
                _uiState.value = state.copy(error = PaperKiteApp.instance.getString(R.string.error_empty_content))
                return@launch
            }
            try {
                if (state.record?.id != null) {
                    val record = state.record
                    val newTitle = state.editTitle.ifBlank { null }
                    if (content != record.content || newTitle != record.title) {
                        // 内容或标题真的变了才写库（写库会 bump updated_at，影响排序与显示时间）
                        clipRepo.updateContent(record.id, content, newTitle, clearTitle = true)
                        // Reload from DB to get fresh state
                        val updated = clipRepo.getRecordById(record.id)
                        val updatedTags = updated?.let { tagRepo.getRecordTags(it.id) } ?: emptyList()
                        _uiState.value = state.copy(
                            record = updated,
                            tags = updatedTags,
                            editing = false,
                            isNew = false,
                            saved = true
                        )
                    } else {
                        // 什么都没改：不写库、不动时间，仅退出编辑态
                        _uiState.value = state.copy(
                            editing = false,
                            isNew = false,
                            saved = true
                        )
                    }
                } else {
                    // New record
                    val exist = clipRepo.findByContent(content)
                    if (exist != null) {
                        clipRepo.bumpRecordTime(exist.id)
                        if (pendingTagIds.isNotEmpty()) tagRepo.setRecordTags(exist.id, pendingTagIds)
                        val full = clipRepo.getRecordById(exist.id)
                        val tags = full?.let { tagRepo.getRecordTags(it.id) } ?: emptyList()
                        _uiState.value = state.copy(
                            record = full,
                            tags = tags,
                            editing = false,
                            isNew = false,
                            saved = true,
                            message = PaperKiteApp.instance.getString(R.string.message_content_exists)
                        )
                    } else {
                        val newId = clipRepo.insertRecord(content, state.editTitle.ifBlank { null })
                        // 手动新建也要受记录数上限约束，避免上限只在后台捕获时生效
                        clipRepo.enforceLimit(PaperKiteApp.instance.preferences.recordLimit)
                        if (pendingTagIds.isNotEmpty()) tagRepo.setRecordTags(newId, pendingTagIds)
                        val nowIso = TimeUtils.nowIso()
                        _uiState.value = state.copy(
                            record = ClipRecord(
                                id = newId,
                                title = state.editTitle.ifBlank { null },
                                content = content,
                                preview = content.take(100).replace("\n", " "),
                                createdAt = nowIso,
                                updatedAt = nowIso
                            ),
                            editing = false,
                            isNew = false,
                            saved = true
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.value = state.copy(error = PaperKiteApp.instance.getString(R.string.error_save_failed))
            }
        }
    }

    fun setRecordTags(tagIds: List<Long>) {
        val record = _uiState.value.record
        if (record == null) {
            // 新建笔记尚未落库：先暂存，save() 成功后写入关联，避免分组丢失
            pendingTagIds = tagIds.toList()
            return
        }
        viewModelScope.launch {
            tagRepo.setRecordTags(record.id, tagIds)
            val tags = tagRepo.getRecordTags(record.id)
            _uiState.value = _uiState.value.copy(tags = tags)
        }
    }

    fun refreshAllTags() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(allTags = tagRepo.getAllTags())
        }
    }

    fun clearError() {
        _uiState.value = _uiState.value.copy(error = null)
    }

    fun clearSaved() {
        _uiState.value = _uiState.value.copy(saved = false)
    }

    fun clearMessage() {
        _uiState.value = _uiState.value.copy(message = null)
    }
}
