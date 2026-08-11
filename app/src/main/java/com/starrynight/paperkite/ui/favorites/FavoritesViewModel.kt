package com.starrynight.paperkite.ui.favorites

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class FavoritesUiState(
    val records: List<ClipRecord> = emptyList(),
    val recordTags: Map<Long, List<Tag>> = emptyMap(),
    val tags: List<Tag> = emptyList()
)

class FavoritesViewModel : ViewModel() {
    private val clipRepo = PaperKiteApp.instance.clipRepository
    private val tagRepo = PaperKiteApp.instance.tagRepository

    private val _uiState = MutableStateFlow(FavoritesUiState())
    val uiState: StateFlow<FavoritesUiState> = _uiState

    fun load() {
        viewModelScope.launch {
            val records = clipRepo.getFavorites()
            val ids = records.map { it.id }
            val tagMap = tagRepo.batchGetRecordTags(ids)
            val tags = tagRepo.getAllTags()
            _uiState.value = FavoritesUiState(records = records, recordTags = tagMap, tags = tags)
        }
    }

    fun unfavorite(id: Long) {
        viewModelScope.launch {
            clipRepo.toggleFavorite(id, false)
            load()
        }
    }

    fun batchUnfavorite(ids: List<Long>) {
        viewModelScope.launch {
            clipRepo.batchToggleFavorite(ids, false)
            load()
        }
    }

    fun softDelete(id: Long) {
        viewModelScope.launch {
            clipRepo.softDelete(id)
            load()
        }
    }

    fun batchSoftDelete(ids: List<Long>) {
        viewModelScope.launch {
            clipRepo.batchSoftDelete(ids)
            load()
        }
    }
}
