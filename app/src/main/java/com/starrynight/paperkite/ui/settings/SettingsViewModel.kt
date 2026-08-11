package com.starrynight.paperkite.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

data class SettingsUiState(
    val autoMonitor: Boolean = true,
    val monitorInterval: Long = 5000,
    val monitorIntervalLabel: String = "5秒",
    val recordLimit: Int = 500,
    val recordLimitLabel: String = "500条",
    val showNotification: Boolean = false,
    val autoCleanDays: Int = 30,
    val autoCleanDaysLabel: String = "30天",
    val trashCount: Int = 0,
    val totalCount: Long = 0
)

class SettingsViewModel : ViewModel() {
    private val prefs = PaperKiteApp.instance.preferences
    private val clipRepo = PaperKiteApp.instance.clipRepository

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState

    init {
        loadState()
    }

    private fun loadState() {
        viewModelScope.launch {
            val interval = prefs.monitorInterval
            val limit = prefs.recordLimit
            val cleanDays = prefs.autoCleanDays
            _uiState.value = SettingsUiState(
                autoMonitor = prefs.autoMonitor,
                monitorInterval = interval,
                monitorIntervalLabel = intervalLabel(interval),
                recordLimit = limit,
                recordLimitLabel = "${limit}条",
                showNotification = prefs.showNotification,
                autoCleanDays = cleanDays,
                autoCleanDaysLabel = "${cleanDays}天",
                trashCount = clipRepo.getTrashCount(),
                totalCount = clipRepo.getTotalCount()
            )
        }
    }

    fun reloadCounts() {
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(
                trashCount = clipRepo.getTrashCount(),
                totalCount = clipRepo.getTotalCount()
            )
        }
    }

    fun setAutoMonitor(enabled: Boolean) {
        prefs.autoMonitor = enabled
        _uiState.value = _uiState.value.copy(autoMonitor = enabled)
    }

    fun setMonitorInterval(ms: Long) {
        prefs.monitorInterval = ms
        _uiState.value = _uiState.value.copy(
            monitorInterval = ms,
            monitorIntervalLabel = intervalLabel(ms)
        )
    }

    fun setRecordLimit(limit: Int) {
        prefs.recordLimit = limit
        _uiState.value = _uiState.value.copy(
            recordLimit = limit,
            recordLimitLabel = "${limit}条"
        )
    }

    fun setShowNotification(show: Boolean) {
        prefs.showNotification = show
        _uiState.value = _uiState.value.copy(showNotification = show)
    }

    fun setAutoCleanDays(days: Int) {
        prefs.autoCleanDays = days
        _uiState.value = _uiState.value.copy(
            autoCleanDays = days,
            autoCleanDaysLabel = "${days}天"
        )
    }

    fun cleanTrash() {
        viewModelScope.launch {
            clipRepo.cleanExpired()
            loadState()
        }
    }

    private fun intervalLabel(ms: Long): String {
        val index = Constants.INTERVAL_VALUES.indexOf(ms)
        return if (index >= 0) Constants.INTERVAL_LABELS[index] else "${ms / 1000}秒"
    }

    // Expose interval values/labels for UI
    fun getIntervalValues() = Constants.INTERVAL_VALUES
    fun getIntervalLabels() = Constants.INTERVAL_LABELS
    fun getRecordLimitValues() = Constants.RECORD_LIMIT_VALUES
    fun getRecordLimitLabels() = Constants.RECORD_LIMIT_LABELS
    fun getCleanDaysValues() = Constants.CLEAN_DAYS_VALUES
    fun getCleanDaysLabels() = Constants.CLEAN_DAYS_LABELS
}
