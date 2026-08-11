package com.starrynight.paperkite.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.data.repository.ClipRepository
import com.starrynight.paperkite.data.repository.TagRepository
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class HomeUiState(
    val records: List<ClipRecord> = emptyList(),
    val tags: List<Tag> = emptyList(),
    val recordTags: Map<Long, List<Tag>> = emptyMap(),
    val activeTagId: Long = 0,
    val isLoading: Boolean = false,
    val hasMore: Boolean = true,
    val trashCount: Int = 0,
    val sortField: String = Constants.DEFAULT_SORT_FIELD,
    val sortOrder: String = Constants.DEFAULT_SORT_ORDER,
    val sortLabel: String = "最新优先"
)

class HomeViewModel : ViewModel() {
    private val clipRepo: ClipRepository = PaperKiteApp.instance.clipRepository
    private val tagRepo: TagRepository = PaperKiteApp.instance.tagRepository
    private val prefs = PaperKiteApp.instance.preferences

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState

    private var page = 0

    init {
        loadInitial()
    }

    fun loadInitial() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isLoading = true)
            loadTags()
            loadRecords()
            loadTrashCount()
            _uiState.value = _uiState.value.copy(isLoading = false)
        }
    }

    fun refresh() {
        page = 0
        viewModelScope.launch {
            val state = _uiState.value
            val sortField = prefs.sortField
            val sortOrder = prefs.sortOrder
            _uiState.value = state.copy(records = emptyList(), hasMore = true, sortField = sortField, sortOrder = sortOrder, sortLabel = getSortLabel(sortField, sortOrder))
            loadTags()
            loadRecords()
            loadTrashCount()
        }
    }

    fun switchTag(tagId: Long) {
        page = 0
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(activeTagId = tagId, records = emptyList(), hasMore = true)
            loadRecords()
        }
    }

    fun loadMore() {
        val state = _uiState.value
        if (!state.hasMore || state.isLoading) return
        viewModelScope.launch {
            val sortField = _uiState.value.sortField
            val sortOrder = _uiState.value.sortOrder
            if (sortField == Constants.SORT_FIELD_LENGTH || sortOrder == Constants.SORT_ORDER_ASC) return@launch
            _uiState.value = _uiState.value.copy(isLoading = true)
            val offset = page * Constants.PAGE_SIZE
            val tagId = _uiState.value.activeTagId
            val rows = if (tagId > 0) {
                clipRepo.getActiveRecordsByTagPaged(tagId, Constants.PAGE_SIZE, offset)
            } else {
                clipRepo.getActiveRecordsPaged(Constants.PAGE_SIZE, offset)
            }
            if (rows.isNotEmpty()) {
                val newIds = rows.map { it.id }
                val tagMap = tagRepo.batchGetRecordTags(newIds)
                val mergedMap = _uiState.value.recordTags.toMutableMap()
                mergedMap.putAll(tagMap)
                _uiState.value = _uiState.value.copy(
                    records = _uiState.value.records + rows,
                    recordTags = mergedMap,
                    hasMore = rows.size >= Constants.PAGE_SIZE,
                    isLoading = false
                )
                page++
            } else {
                _uiState.value = _uiState.value.copy(hasMore = false, isLoading = false)
            }
        }
    }

    fun onNewClipboardContent(content: String) {
        viewModelScope.launch {
            try {
                val exist = clipRepo.findByContent(content)
                if (exist != null) {
                    clipRepo.bumpRecordTime(exist.id)
                    if (page <= 1 && _uiState.value.activeTagId == 0L) {
                        refresh()
                    }
                } else {
                    clipRepo.insertRecord(content)
                    if (page <= 1 && _uiState.value.activeTagId == 0L) {
                        refresh()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    private suspend fun loadRecords() {
        val sortField = _uiState.value.sortField
        val sortOrder = _uiState.value.sortOrder
        val tagId = _uiState.value.activeTagId

        val rows: List<ClipRecord>
        if (sortField == Constants.SORT_FIELD_LENGTH || sortOrder == Constants.SORT_ORDER_ASC) {
            var all = clipRepo.getAllActiveRecords()
            if (tagId > 0) {
                val tagRecords = clipRepo.getRecordsByTag(tagId)
                val tagIds = tagRecords.map { it.id }.toSet()
                all = all.filter { it.id in tagIds }
            }
            if (sortField == Constants.SORT_FIELD_LENGTH) {
                all = if (sortOrder == Constants.SORT_ORDER_DESC) {
                    all.sortedByDescending { it.content.length }
                } else {
                    all.sortedBy { it.content.length }
                }
            } else {
                all = all.sortedBy { it.createdAt }
            }
            rows = all
            _uiState.value = _uiState.value.copy(hasMore = false, isLoading = false)
        } else {
            rows = if (tagId > 0) {
                clipRepo.getActiveRecordsByTagPaged(tagId, Constants.PAGE_SIZE, 0)
            } else {
                clipRepo.getActiveRecordsPaged(Constants.PAGE_SIZE, 0)
            }
            page = 1
            _uiState.value = _uiState.value.copy(hasMore = rows.size >= Constants.PAGE_SIZE, isLoading = false)
        }

        val ids = rows.map { it.id }
        val tagMap = tagRepo.batchGetRecordTags(ids)
        _uiState.value = _uiState.value.copy(records = rows, recordTags = tagMap)
    }

    private suspend fun loadTags() {
        _uiState.value = _uiState.value.copy(tags = tagRepo.getAllTags())
    }

    private suspend fun loadTrashCount() {
        _uiState.value = _uiState.value.copy(trashCount = clipRepo.getTrashCount())
    }

    // Batch operations
    fun batchSoftDelete(ids: List<Long>) {
        viewModelScope.launch {
            clipRepo.batchSoftDelete(ids)
            refresh()
        }
    }

    fun batchToggleFavorite(ids: List<Long>, fav: Boolean) {
        viewModelScope.launch {
            clipRepo.batchToggleFavorite(ids, fav)
            refresh()
        }
    }

    fun batchTogglePin(ids: List<Long>, pinned: Boolean) {
        viewModelScope.launch {
            clipRepo.batchTogglePin(ids, pinned)
            refresh()
        }
    }

    fun deleteTag(tagId: Long) {
        viewModelScope.launch {
            tagRepo.deleteTag(tagId)
            if (_uiState.value.activeTagId == tagId) {
                switchTag(0)
            } else {
                loadTags()
            }
        }
    }

    fun renameTag(tagId: Long, name: String) {
        viewModelScope.launch {
            tagRepo.renameTag(tagId, name)
            loadTags()
        }
    }

    fun createTag(name: String) {
        viewModelScope.launch {
            tagRepo.createTag(name)
            loadTags()
        }
    }

    fun setSort(field: String, order: String) {
        prefs.sortField = field
        prefs.sortOrder = order
        page = 0
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                sortField = field,
                sortOrder = order,
                sortLabel = getSortLabel(field, order),
                records = emptyList(),
                hasMore = true
            )
            loadRecords()
        }
    }

    private fun getSortLabel(field: String, order: String): String = when {
        field == Constants.SORT_FIELD_CREATED && order == Constants.SORT_ORDER_DESC -> "最新优先"
        field == Constants.SORT_FIELD_CREATED && order == Constants.SORT_ORDER_ASC -> "最早优先"
        field == Constants.SORT_FIELD_LENGTH && order == Constants.SORT_ORDER_DESC -> "长→短"
        field == Constants.SORT_FIELD_LENGTH && order == Constants.SORT_ORDER_ASC -> "短→长"
        field == "manual" -> "手动排序"
        else -> "最新优先"
    }

    fun setManualSort() {
        viewModelScope.launch {
            // Initialize sort_order from current display order before switching
            val currentRecords = _uiState.value.records
            if (currentRecords.isNotEmpty()) {
                val orders = mutableMapOf<Long, Int>()
                for ((i, r) in currentRecords.withIndex()) {
                    orders[r.id] = currentRecords.size - i  // higher = top
                }
                com.starrynight.paperkite.PaperKiteApp.instance.dbHelper.batchUpdateSortOrder(orders)
            }

            _uiState.value = _uiState.value.copy(
                sortField = "manual", sortOrder = "desc",
                sortLabel = "手动排序", records = emptyList(), hasMore = true
            )
            val rows = clipRepo.getAllActiveRecordsManualSort()
            val ids = rows.map { it.id }
            val tagMap = tagRepo.batchGetRecordTags(ids)
            _uiState.value = _uiState.value.copy(records = rows, recordTags = tagMap, hasMore = false)
        }
    }

    suspend fun getAllActiveRecordsManualSort(): List<ClipRecord> =
        com.starrynight.paperkite.PaperKiteApp.instance.dbHelper.getAllActiveRecordsManualSort()

    fun updateSortOrder(id: Long, order: Int) {
        viewModelScope.launch {
            com.starrynight.paperkite.PaperKiteApp.instance.dbHelper.updateSortOrder(id, order)
        }
    }

    fun batchUpdateSortOrders(orders: Map<Long, Int>) {
        viewModelScope.launch {
            com.starrynight.paperkite.PaperKiteApp.instance.dbHelper.batchUpdateSortOrder(orders)
        }
    }
}
