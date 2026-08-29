package com.starrynight.paperkite.ui.search

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SearchUiState(
    val keyword: String = "",
    val results: List<ClipRecord> = emptyList(),
    val recordTags: Map<Long, List<Tag>> = emptyMap(),
    val tags: List<Tag> = emptyList(),
    val history: List<String> = emptyList(),
    val isSearching: Boolean = false
)

class SearchViewModel : ViewModel() {
    private val clipRepo = PaperKiteApp.instance.clipRepository
    private val tagRepo = PaperKiteApp.instance.tagRepository
    private val prefs = PaperKiteApp.instance.preferences

    private val _uiState = MutableStateFlow(SearchUiState())
    val uiState: StateFlow<SearchUiState> = _uiState

    private var searchJob: Job? = null

    init {
        _uiState.value = _uiState.value.copy(history = prefs.getSearchHistory())
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(tags = tagRepo.getAllTags())
        }
    }

    fun onKeywordChanged(keyword: String) {
        _uiState.value = _uiState.value.copy(keyword = keyword)
        if (keyword.isBlank()) {
            _uiState.value = _uiState.value.copy(results = emptyList())
            return
        }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(Constants.SEARCH_DEBOUNCE_MS.toLong())
            if (keyword == _uiState.value.keyword) {
                // 输入防抖触发的搜索不写历史，避免半截关键词（pap/pape…）污染历史
                doSearch(keyword, recordHistory = false)
            }
        }
    }

    /** @param recordHistory 仅显式提交（回车/点历史 chip）时写入搜索历史。 */
    fun doSearch(keyword: String, recordHistory: Boolean = true) {
        _uiState.value = _uiState.value.copy(keyword = keyword)
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            performSearch(keyword, recordHistory)
        }
    }

    private suspend fun performSearch(keyword: String, recordHistory: Boolean) {
        if (keyword.isBlank()) {
            _uiState.value = _uiState.value.copy(results = emptyList())
            return
        }
        _uiState.value = _uiState.value.copy(isSearching = true)
        if (recordHistory) {
            prefs.addSearchHistory(keyword)
            _uiState.value = _uiState.value.copy(history = prefs.getSearchHistory())
        }
        try {
            val results = clipRepo.searchRecords(keyword.trim())
            val ids = results.map { it.id }
            val tagMap = tagRepo.batchGetRecordTags(ids)
            _uiState.value = _uiState.value.copy(
                results = results,
                recordTags = tagMap,
                isSearching = false
            )
        } catch (_: Exception) {
            _uiState.value = _uiState.value.copy(isSearching = false)
        }
    }

    fun clearHistory() {
        prefs.clearSearchHistory()
        _uiState.value = _uiState.value.copy(history = emptyList())
    }

    fun removeHistoryItem(keyword: String) {
        // 用固定顺序整体替换，避免逐个 addSearchHistory 把顺序倒过来
        val newHistory = prefs.getSearchHistory().filter { it != keyword }
        prefs.setSearchHistory(newHistory)
        _uiState.value = _uiState.value.copy(history = newHistory)
    }

    fun refreshTags() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(tags = tagRepo.getAllTags())
        }
    }
}
