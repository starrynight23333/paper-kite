package com.starrynight.paperkite.ui.recycle

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.data.db.entity.ClipRecord
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class RecycleBinUiState(
    val records: List<ClipRecord> = emptyList(),
    val cleanDays: Int = 30
)

class RecycleBinViewModel : ViewModel() {
    private val clipRepo = PaperKiteApp.instance.clipRepository
    private val prefs = PaperKiteApp.instance.preferences

    private val _uiState = MutableStateFlow(RecycleBinUiState())
    val uiState: StateFlow<RecycleBinUiState> = _uiState

    fun load() {
        viewModelScope.launch {
            _uiState.value = RecycleBinUiState(
                records = clipRepo.getDeletedRecords(),
                cleanDays = prefs.autoCleanDays
            )
        }
    }

    fun restore(id: Long) {
        viewModelScope.launch {
            clipRepo.restoreRecord(id)
            load()
        }
    }

    fun restoreKeepPosition(id: Long) {
        viewModelScope.launch {
            clipRepo.restoreRecordKeepPosition(id)
            load()
        }
    }

    fun batchRestore(ids: List<Long>) {
        viewModelScope.launch {
            clipRepo.batchRestore(ids)
            load()
        }
    }

    fun hardDelete(id: Long) {
        viewModelScope.launch {
            val record = clipRepo.getRecordById(id)
            if (record != null) clipRepo.hardDelete(record)
            load()
        }
    }

    fun batchHardDelete(ids: List<Long>) {
        viewModelScope.launch {
            clipRepo.batchHardDelete(ids)
            load()
        }
    }

    fun clearAll() {
        viewModelScope.launch {
            val ids = clipRepo.getDeletedRecords().map { it.id }
            clipRepo.batchHardDelete(ids)
            load()
        }
    }
}
