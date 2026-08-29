package com.starrynight.paperkite.ui.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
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
    val sortLabel: String = PaperKiteApp.instance.getString(R.string.sort_newest)
)

class HomeViewModel : ViewModel() {
    private val clipRepo: ClipRepository = PaperKiteApp.instance.clipRepository
    private val tagRepo: TagRepository = PaperKiteApp.instance.tagRepository
    private val prefs = PaperKiteApp.instance.preferences

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState

    private var page = 0
    // 加载代次：切分组/刷新/改排序时自增，loadMore 据此丢弃过期结果，避免把旧分组的行追加进新列表。
    private var loadGeneration = 0

    fun refresh() {
        loadGeneration++
        viewModelScope.launch {
            val state = _uiState.value
            val sortField = prefs.sortField
            val sortOrder = prefs.sortOrder
            // 保留旧列表，新数据加载完成后由 DiffUtil 平滑替换，避免页面闪空；
            // 首次加载（列表为空）时置 isLoading 显示“加载中”。
            _uiState.value = state.copy(
                isLoading = state.records.isEmpty(),
                hasMore = true,
                sortField = sortField,
                sortOrder = sortOrder,
                sortLabel = getSortLabel(sortField, sortOrder)
            )
            loadTags()
            loadRecords()
            loadTrashCount()
        }
    }

    fun switchTag(tagId: Long) {
        page = 0
        loadGeneration++
        viewModelScope.launch {
            // 不立即清空 records：切分组时保留旧列表，待新分组加载完成再由 DiffUtil 替换，避免闪空
            _uiState.value = _uiState.value.copy(activeTagId = tagId, hasMore = true)
            loadRecords()
        }
    }

    fun loadMore() {
        val state = _uiState.value
        if (!state.hasMore || state.isLoading) return
        loadPages(loadAll = false)
    }

    /** 滚动到底后一次性加载剩余全部：配合 fast scroll，避免逐页触底滑动。 */
    fun loadAll() {
        val state = _uiState.value
        if (!state.hasMore || state.isLoading) return
        loadPages(loadAll = true)
    }

    private fun loadPages(loadAll: Boolean) {
        val gen = loadGeneration
        viewModelScope.launch {
            // 长度排序/升序排序在 loadRecords 里已一次性取全，无需分页
            if (_uiState.value.sortField == Constants.SORT_FIELD_LENGTH ||
                _uiState.value.sortOrder == Constants.SORT_ORDER_ASC
            ) return@launch
            _uiState.value = _uiState.value.copy(isLoading = true)
            try {
                while (true) {
                    val offset = page * Constants.PAGE_SIZE
                    val tagId = _uiState.value.activeTagId
                    // 多取一条用于探测是否还有下一页，避免整页满载时 hasMore 误判为 true。
                    val fetched = if (tagId > 0) {
                        clipRepo.getActiveRecordsByTagPaged(tagId, Constants.PAGE_SIZE + 1, offset)
                    } else {
                        clipRepo.getActiveRecordsPaged(Constants.PAGE_SIZE + 1, offset)
                    }
                    // 查询期间若切分组/刷新/改排序，丢弃过期结果，避免把旧分组的行追加进新列表。
                    if (gen != loadGeneration) return@launch
                    val rows = fetched.take(Constants.PAGE_SIZE)
                    if (rows.isEmpty()) {
                        _uiState.value = _uiState.value.copy(hasMore = false)
                        break
                    }
                    val newIds = rows.map { it.id }
                    val tagMap = tagRepo.batchGetRecordTags(newIds)
                    val mergedMap = _uiState.value.recordTags.toMutableMap()
                    mergedMap.putAll(tagMap)
                    _uiState.value = _uiState.value.copy(
                        records = _uiState.value.records + rows,
                        recordTags = mergedMap,
                        hasMore = fetched.size > Constants.PAGE_SIZE
                    )
                    page++
                    if (!loadAll || !_uiState.value.hasMore) break
                }
            } finally {
                if (gen == loadGeneration) {
                    _uiState.value = _uiState.value.copy(isLoading = false)
                }
            }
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
                // 最早优先：与「最新优先」用同一时间口径（最近更新时间），只是升序。
                // 若按 createdAt 排，编辑后 updated_at 变了但 createdAt 不变，记录不会重排。
                all = all.sortedBy { it.updatedAt ?: it.createdAt }
            }
            rows = all
            _uiState.value = _uiState.value.copy(hasMore = false, isLoading = false)
        } else {
            // 保持已加载页数：refresh 不清 page，返回首页/刷新时加载到当前已加载数量，
            // 避免列表从多页缩水回第一页（丢滚动位置）。切分组/改排序会显式 page=0 重来。
            val pageCount = if (page > 0) page else 1
            val limit = pageCount * Constants.PAGE_SIZE
            // 多取一条探测下一页，整页满载时 hasMore 才准确。
            val fetched = if (tagId > 0) {
                clipRepo.getActiveRecordsByTagPaged(tagId, limit + 1, 0)
            } else {
                clipRepo.getActiveRecordsPaged(limit + 1, 0)
            }
            rows = fetched.take(limit)
            page = pageCount
            _uiState.value = _uiState.value.copy(hasMore = fetched.size > limit, isLoading = false)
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
        loadGeneration++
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

    private fun getSortLabel(field: String, order: String): String {
        val ctx = PaperKiteApp.instance
        return when {
            field == Constants.SORT_FIELD_CREATED && order == Constants.SORT_ORDER_DESC -> ctx.getString(R.string.sort_newest)
            field == Constants.SORT_FIELD_CREATED && order == Constants.SORT_ORDER_ASC -> ctx.getString(R.string.sort_oldest)
            field == Constants.SORT_FIELD_LENGTH && order == Constants.SORT_ORDER_DESC -> ctx.getString(R.string.sort_length_desc)
            field == Constants.SORT_FIELD_LENGTH && order == Constants.SORT_ORDER_ASC -> ctx.getString(R.string.sort_length_asc)
            else -> ctx.getString(R.string.sort_newest)
        }
    }
}
