package com.starrynight.paperkite.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.util.Constants
import com.starrynight.paperkite.util.StorageStatsUtil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class SettingsUiState(
    val autoMonitor: Boolean = true,
    val recordLimit: Int = Constants.DEFAULT_LIMIT,
    val recordLimitLabel: String = limitLabel(Constants.DEFAULT_LIMIT),
    val autoCleanDays: Int = 30,
    val autoCleanDaysLabel: String = PaperKiteApp.instance.getString(R.string.count_days, 30),
    val trashCount: Int = 0,
    val totalCount: Long = 0,
    val overlayEnabled: Boolean = false,
    val floatingEdgeEnabled: Boolean = false,
    val shizukuEnabled: Boolean = false,
    val hideFromRecents: Boolean = false,
    val themeMode: Int = Constants.DEFAULT_THEME_MODE,
    val clipboardPollInterval: Long = Constants.CLIPBOARD_POLL_INTERVAL_MS,
    val clipboardPollIntervalLabel: String = PaperKiteApp.instance.getString(R.string.count_seconds, 3),
    val cacheSizeLabel: String = "0 B",
    val logSizeLabel: String = "0 B"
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
            val limit = prefs.recordLimit
            val cleanDays = prefs.autoCleanDays
            _uiState.value = SettingsUiState(
                autoMonitor = prefs.autoMonitor,
                recordLimit = limit,
                recordLimitLabel = limitLabel(limit),
                autoCleanDays = cleanDays,
                autoCleanDaysLabel = PaperKiteApp.instance.getString(R.string.count_days, cleanDays),
                trashCount = clipRepo.getTrashCount(),
                totalCount = clipRepo.getTotalCount(),
                overlayEnabled = prefs.overlayEnabled,
                floatingEdgeEnabled = prefs.floatingEdgeEnabled,
                shizukuEnabled = prefs.shizukuEnabled,
                hideFromRecents = prefs.hideFromRecents,
                themeMode = prefs.themeMode,
                clipboardPollInterval = prefs.clipboardPollInterval,
                clipboardPollIntervalLabel = pollIntervalLabel(prefs.clipboardPollInterval)
            )
            refreshStorageInternal()
        }
    }

    fun reloadCounts() {
        viewModelScope.launch {
            // 关键：先取数、后读 _uiState.value 再 copy。
            // 若写成 _uiState.value.copy(trashCount = getTrashCount(), ...)，
            // 接收者 _uiState.value 会在挂起前就被读到旧值（loadState 尚未写回时的默认值），
            // 挂起回来后用旧值 copy 会把开关/间隔等回写成默认，导致「关后台重开设置又变回默认」。
            val trash = clipRepo.getTrashCount()
            val total = clipRepo.getTotalCount()
            _uiState.value = _uiState.value.copy(trashCount = trash, totalCount = total)
        }
    }

    fun setAutoMonitor(enabled: Boolean) {
        prefs.autoMonitor = enabled
        _uiState.value = _uiState.value.copy(autoMonitor = enabled)
    }

    fun setRecordLimit(limit: Int) {
        prefs.recordLimit = limit
        _uiState.value = _uiState.value.copy(
            recordLimit = limit,
            recordLimitLabel = limitLabel(limit)
        )
    }

    fun setAutoCleanDays(days: Int) {
        prefs.autoCleanDays = days
        _uiState.value = _uiState.value.copy(
            autoCleanDays = days,
            autoCleanDaysLabel = PaperKiteApp.instance.getString(R.string.count_days, days)
        )
    }

    fun cleanTrash() {
        viewModelScope.launch {
            clipRepo.cleanExpiredDeleted(prefs.autoCleanDays)
            loadState()
        }
    }

    fun setOverlayEnabled(enabled: Boolean) {
        prefs.overlayEnabled = enabled
        _uiState.value = _uiState.value.copy(overlayEnabled = enabled)
    }

    fun setFloatingEdgeEnabled(enabled: Boolean) {
        prefs.floatingEdgeEnabled = enabled
        _uiState.value = _uiState.value.copy(floatingEdgeEnabled = enabled)
    }

    fun setShizukuEnabled(enabled: Boolean) {
        prefs.shizukuEnabled = enabled
        _uiState.value = _uiState.value.copy(shizukuEnabled = enabled)
    }

    fun setHideFromRecents(enabled: Boolean) {
        prefs.hideFromRecents = enabled
        _uiState.value = _uiState.value.copy(hideFromRecents = enabled)
    }

    fun setThemeMode(mode: Int) {
        prefs.themeMode = mode
        _uiState.value = _uiState.value.copy(themeMode = mode)
    }

    fun setClipboardPollInterval(ms: Long) {
        prefs.clipboardPollInterval = ms
        _uiState.value = _uiState.value.copy(
            clipboardPollInterval = ms,
            clipboardPollIntervalLabel = pollIntervalLabel(ms)
        )
    }

    fun refreshStorage() {
        viewModelScope.launch { refreshStorageInternal() }
    }

    private suspend fun refreshStorageInternal() {
        val cache = withContext(Dispatchers.IO) { StorageStatsUtil.cacheSize() }
        val log = withContext(Dispatchers.IO) { StorageStatsUtil.logSize() }
        _uiState.value = _uiState.value.copy(
            cacheSizeLabel = StorageStatsUtil.formatBytes(cache),
            logSizeLabel = StorageStatsUtil.formatBytes(log)
        )
    }

    fun clearCache() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { StorageStatsUtil.clearCache() }
            refreshStorageInternal()
        }
    }

    fun clearLogs() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { StorageStatsUtil.clearLogs() }
            refreshStorageInternal()
        }
    }

    // Expose limit values for UI（标签见 strings.xml 对应 string-array）
    fun getRecordLimitValues() = Constants.RECORD_LIMIT_VALUES
    fun getCleanDaysValues() = Constants.CLEAN_DAYS_VALUES
    fun getPollIntervalValues() = Constants.POLL_INTERVAL_VALUES
}

private fun limitLabel(limit: Int): String =
    if (limit <= 0) PaperKiteApp.instance.getString(R.string.record_limit_unlimited)
    else PaperKiteApp.instance.getString(R.string.count_items, limit)

private fun pollIntervalLabel(ms: Long): String =
    PaperKiteApp.instance.getString(R.string.count_seconds, (ms / 1000L).toInt())
