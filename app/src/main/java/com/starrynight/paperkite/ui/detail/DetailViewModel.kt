package com.starrynight.paperkite.ui.detail

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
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
    val error: String? = null
)

class DetailViewModel : ViewModel() {
    private val clipRepo = PaperKiteApp.instance.clipRepository
    private val tagRepo = PaperKiteApp.instance.tagRepository

    private val _uiState = MutableStateFlow(DetailUiState())
    val uiState: StateFlow<DetailUiState> = _uiState

    // Undo/redo history — save snapshot on every significant change
    private val undoStack = mutableListOf<String>()
    private val redoStack = mutableListOf<String>()
    private var lastSavedText = ""
    private var ignoreNextChange = false

    fun loadRecord(id: Long, editMode: Boolean = false) {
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
                lastSavedText = record.content
                undoStack.clear()
                redoStack.clear()
                refreshUndoRedoState()
            }
        }
    }

    fun startNew() {
        undoStack.clear()
        redoStack.clear()
        lastSavedText = ""
        _uiState.value = DetailUiState(editing = true, isNew = true)
    }

    fun startEdit() {
        val record = _uiState.value.record ?: return
        _uiState.value = _uiState.value.copy(
            editing = true,
            editTitle = record.title ?: "",
            editText = record.content
        )
        lastSavedText = record.content
        undoStack.clear()
        redoStack.clear()
        refreshUndoRedoState()
    }

    fun newNote() {
        undoStack.clear()
        redoStack.clear()
        lastSavedText = ""
        _uiState.value = DetailUiState(editing = true, isNew = true)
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

    /**
     * Save a snapshot of current text before it changes.
     * Call this BEFORE programmatic text changes (undo/redo).
     */
    fun saveSnapshot() {
        val current = _uiState.value.editText
        if (current.isNotEmpty() && current != lastSavedText) {
            undoStack.add(lastSavedText)
            if (undoStack.size > 50) undoStack.removeAt(0)
            redoStack.clear()
        }
        lastSavedText = current
        refreshUndoRedoState()
    }

    fun pushUndoState(oldText: String, newText: String) {
        if (oldText.isEmpty() || oldText == newText) return
        undoStack.add(oldText)
        if (undoStack.size > 50) undoStack.removeAt(0)
        redoStack.clear()
        lastSavedText = newText
        refreshUndoRedoState()
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(_uiState.value.editText)
        val prev = undoStack.removeAt(undoStack.lastIndex)
        lastSavedText = prev
        ignoreNextChange = true
        _uiState.value = _uiState.value.copy(editText = prev)
        refreshUndoRedoState()
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(_uiState.value.editText)
        val next = redoStack.removeAt(redoStack.lastIndex)
        lastSavedText = next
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
            val content = state.editText.trim()
            if (content.isEmpty()) {
                _uiState.value = state.copy(error = "内容不能为空")
                return@launch
            }
            try {
                if (state.record?.id != null) {
                    // Update existing record
                    clipRepo.updateContent(state.record.id, content, state.editTitle.ifBlank { null })
                    // Reload from DB to get fresh state
                    val updated = clipRepo.getRecordById(state.record.id)
                    val updatedTags = updated?.let { tagRepo.getRecordTags(it.id) } ?: emptyList()
                    _uiState.value = state.copy(
                        record = updated,
                        tags = updatedTags,
                        editing = false,
                        isNew = false,
                        saved = true
                    )
                } else {
                    // New record
                    val exist = clipRepo.findByContent(content)
                    if (exist != null) {
                        clipRepo.bumpRecordTime(exist.id)
                        val full = clipRepo.getRecordById(exist.id)
                        val tags = full?.let { tagRepo.getRecordTags(it.id) } ?: emptyList()
                        _uiState.value = state.copy(
                            record = full,
                            tags = tags,
                            editing = false,
                            isNew = false,
                            saved = true
                        )
                    } else {
                        val newId = clipRepo.insertRecord(content, state.editTitle.ifBlank { null })
                        _uiState.value = state.copy(
                            record = ClipRecord(
                                id = newId,
                                title = state.editTitle.ifBlank { null },
                                content = content,
                                preview = content.take(100).replace("\n", " "),
                                createdAt = java.time.Instant.now().toString()
                            ),
                            editing = false,
                            isNew = false,
                            saved = true
                        )
                    }
                }
            } catch (e: Exception) {
                _uiState.value = state.copy(error = "保存失败")
            }
        }
    }

    fun setRecordTags(tagIds: List<Long>) {
        val record = _uiState.value.record ?: return
        viewModelScope.launch {
            tagRepo.setRecordTags(record.id, tagIds)
            val tags = tagRepo.getRecordTags(record.id)
            _uiState.value = _uiState.value.copy(tags = tags)
        }
    }

    fun createTag(name: String): Long {
        var id = 0L
        viewModelScope.launch {
            id = tagRepo.createTag(name)
            _uiState.value = _uiState.value.copy(allTags = tagRepo.getAllTags())
        }
        return id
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
}
