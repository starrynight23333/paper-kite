package com.starrynight.paperkite.ui.settings

import android.Manifest
import android.content.DialogInterface
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.starrynight.paperkite.MainActivity
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.notification.NotificationHelper
import com.starrynight.paperkite.service.ClipboardMonitorService
import com.starrynight.paperkite.service.FloatingEdgeService
import com.starrynight.paperkite.service.OverlayClipboardManager
import com.starrynight.paperkite.shizuku.ShizukuClipboardManager
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {

    private val viewModel: SettingsViewModel by viewModels()
    private val exportViewModel: com.starrynight.paperkite.ui.export.ExportViewModel by viewModels()

    // 记录「刚进过系统权限页」，onResume 里据此刷新一次权限状态；
    // 避免每次回到设置页（含 tab 切换/对话框关闭）都重查权限，造成状态一直闪烁刷新。
    private var pendingPermissionRefresh = false

    // 程序化回写开关时置 true，抑制 setOnCheckedChangeListener 被误触发。
    // 否则 collect 把持久化状态写回 Switch 时会走用户级动作（弹权限框/跳系统页）。
    private var bindingSwitches = false

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // 系统授权弹窗返回，需要刷新一次权限状态
        pendingPermissionRefresh = true
        if (!granted) {
            Toast.makeText(requireContext(), getString(R.string.need_notification_permission), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // Capture section
        val switchAuto = view.findViewById<SwitchMaterial>(R.id.switch_monitor)
        switchAuto.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            viewModel.setAutoMonitor(isChecked)
            if (isChecked) {
                startMonitorService()
            } else {
                stopMonitorService()
            }
        }

        view.findViewById<View>(R.id.row_limit).setOnClickListener { showRecordLimitPicker() }
        view.findViewById<View>(R.id.row_poll_interval).setOnClickListener { showPollIntervalPicker() }

        // Capture method switches
        val switchShizuku = view.findViewById<SwitchMaterial>(R.id.switch_shizuku)
        switchShizuku.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            viewModel.setShizukuEnabled(isChecked)
            if (isChecked) {
                pendingPermissionRefresh = true
                // 统一走 onShizukuRowClick：区分「未运行/未授权/已授权」，语义更准确
                onShizukuRowClick()
            }
        }

        val switchOverlay = view.findViewById<SwitchMaterial>(R.id.switch_overlay)
        switchOverlay.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            viewModel.setOverlayEnabled(isChecked)
            if (isChecked && !OverlayClipboardManager.canDrawOverlays(requireContext())) {
                pendingPermissionRefresh = true
                OverlayClipboardManager.openOverlaySettings(requireContext())
            } else if (!isChecked) {
                // 关闭悬浮窗捕获后释放常驻的 1×1 焦点窗口
                OverlayClipboardManager.release()
            }
        }

        val switchEdge = view.findViewById<SwitchMaterial>(R.id.switch_floating_edge)
        switchEdge.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            if (isChecked && !OverlayClipboardManager.canDrawOverlays(requireContext())) {
                viewModel.setFloatingEdgeEnabled(false)
                switchEdge.isChecked = false
                pendingPermissionRefresh = true
                OverlayClipboardManager.openOverlaySettings(requireContext())
                Toast.makeText(requireContext(), getString(R.string.need_overlay_permission), Toast.LENGTH_SHORT).show()
            } else {
                viewModel.setFloatingEdgeEnabled(isChecked)
                if (isChecked) {
                    FloatingEdgeService.start(requireContext())
                } else {
                    FloatingEdgeService.stop(requireContext())
                }
            }
        }

        val switchHide = view.findViewById<SwitchMaterial>(R.id.switch_hide_recents)
        switchHide.setOnCheckedChangeListener { _, isChecked ->
            if (bindingSwitches) return@setOnCheckedChangeListener
            viewModel.setHideFromRecents(isChecked)
            (activity as? MainActivity)?.applyHideFromRecents()
        }

        view.findViewById<View>(R.id.row_edge_customize).setOnClickListener { showGestureBarSettings() }

        // Permission management
        view.findViewById<View>(R.id.row_perm_notification).setOnClickListener {
            pendingPermissionRefresh = true
            openNotificationSettings()
        }
        view.findViewById<View>(R.id.row_perm_overlay).setOnClickListener {
            pendingPermissionRefresh = true
            OverlayClipboardManager.openOverlaySettings(requireContext())
        }
        view.findViewById<View>(R.id.row_perm_shizuku).setOnClickListener {
            pendingPermissionRefresh = true
            onShizukuRowClick()
        }
        view.findViewById<View>(R.id.row_perm_battery).setOnClickListener {
            pendingPermissionRefresh = true
            openBatterySettings()
        }

        // Storage usage
        view.findViewById<View>(R.id.btn_storage_refresh).setOnClickListener {
            viewModel.refreshStorage()
            Toast.makeText(requireContext(), getString(R.string.refreshed), Toast.LENGTH_SHORT).show()
        }
        view.findViewById<View>(R.id.btn_clear_cache).setOnClickListener {
            viewModel.clearCache()
            Toast.makeText(requireContext(), getString(R.string.cache_cleared), Toast.LENGTH_SHORT).show()
        }
        view.findViewById<View>(R.id.btn_clear_logs).setOnClickListener {
            viewModel.clearLogs()
            Toast.makeText(requireContext(), getString(R.string.logs_cleared), Toast.LENGTH_SHORT).show()
        }

        // Storage section
        view.findViewById<View>(R.id.row_clean_days).setOnClickListener { showCleanDaysPicker() }
        view.findViewById<View>(R.id.row_theme_mode).setOnClickListener { showThemeModePicker() }

        // Data management section
        view.findViewById<View>(R.id.btn_backup).setOnClickListener {
            findNavController().navigate(R.id.exportFragment)
        }
        view.findViewById<View>(R.id.btn_export_logs).setOnClickListener {
            exportViewModel.exportLogs(requireContext())
        }

        // About section
        view.findViewById<View>(R.id.btn_bilibili).setOnClickListener {
            openUrl("https://space.bilibili.com/390167273")
        }
        view.findViewById<View>(R.id.btn_github).setOnClickListener {
            openUrl("https://github.com/starrynight/paperkite")
        }

        // Observe export state (toasts)
        viewLifecycleOwner.lifecycleScope.launch {
            exportViewModel.uiState.collect { state ->
                state.message?.let { msg ->
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    exportViewModel.clearMessage()
                }
            }
        }

        // Observe state
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                // 回写期间抑制监听器，防止「状态持久化 → 写回开关 → 误触发用户级动作」
                bindingSwitches = true
                switchAuto.isChecked = state.autoMonitor
                switchShizuku.isChecked = state.shizukuEnabled
                switchOverlay.isChecked = state.overlayEnabled
                switchEdge.isChecked = state.floatingEdgeEnabled
                switchHide.isChecked = state.hideFromRecents
                bindingSwitches = false
                view.findViewById<TextView>(R.id.tv_limit).text = state.recordLimitLabel
                view.findViewById<TextView>(R.id.tv_clean_days).text = state.autoCleanDaysLabel
                view.findViewById<TextView>(R.id.tv_poll_interval).text = state.clipboardPollIntervalLabel
                view.findViewById<TextView>(R.id.tv_theme_mode).text = themeModeLabel(state.themeMode)
                view.findViewById<TextView>(R.id.tv_status).text = buildCaptureStatus(state)
                view.findViewById<TextView>(R.id.tv_cache_size).text = state.cacheSizeLabel
                view.findViewById<TextView>(R.id.tv_log_size).text = state.logSizeLabel
            }
        }

        // 首次进入设置页即填充一次权限状态，避免显示旧值/占位符；
        // 之后仅在真正进出过系统权限页后（onResume 里）刷新。
        refreshPermissionStatus()
    }

    private fun buildCaptureStatus(state: SettingsUiState): String {
        if (!state.autoMonitor) return getString(R.string.status_stopped)
        val lastCapture = ClipboardMonitorService.lastCaptureTime
        return if (lastCapture > 0) {
            val ago = (System.currentTimeMillis() - lastCapture) / 1000
            getString(R.string.status_last_capture, formatAgo(ago))
        } else {
            getString(R.string.status_waiting)
        }
    }

    private fun formatAgo(seconds: Long): String = when {
        seconds < 60 -> getString(R.string.ago_seconds, seconds.toInt())
        seconds < 3600 -> getString(R.string.ago_minutes, (seconds / 60).toInt())
        else -> getString(R.string.ago_hours, (seconds / 3600).toInt())
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadCounts()
        // 仅在刚进出过权限设置页（系统弹窗/系统设置页）后刷新一次，避免反复重查
        if (pendingPermissionRefresh) {
            pendingPermissionRefresh = false
            refreshPermissionStatus()
        }
    }

    private fun showPollIntervalPicker() {
        val values = viewModel.getPollIntervalValues()
        val labels = resources.getStringArray(R.array.poll_interval_labels)
        val current = viewModel.uiState.value.clipboardPollInterval
        val presetIndex = values.indexOf(current)
        val itemLabels = Array(labels.size + 1) { i ->
            if (i < labels.size) labels[i] else getString(R.string.poll_interval_custom)
        }
        val checkedIndex = if (presetIndex >= 0) presetIndex else itemLabels.size - 1

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.poll_interval)
            .setSingleChoiceItems(itemLabels, checkedIndex) { dialog, which ->
                dialog.dismiss()
                if (which < values.size) {
                    applyPollInterval(values[which])
                } else {
                    showCustomPollIntervalDialog()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showCustomPollIntervalDialog() {
        val input = android.widget.EditText(requireContext()).apply {
            hint = getString(R.string.poll_interval_input_hint)
            inputType = android.text.InputType.TYPE_CLASS_NUMBER
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.poll_interval_custom)
            .setView(input)
            .setPositiveButton(R.string.done) { _, _ ->
                val sec = input.text.toString().toLongOrNull()
                if (sec == null || sec < 1L) {
                    Toast.makeText(requireContext(), getString(R.string.poll_interval_invalid), Toast.LENGTH_SHORT).show()
                } else {
                    applyPollInterval(sec * 1000L)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun applyPollInterval(ms: Long) {
        viewModel.setClipboardPollInterval(ms)
        // 不重启服务（重启会短暂空窗并可能重捕剪贴板残留），改为按新间隔重排轮询立即生效
        ClipboardMonitorService.reschedulePoll()
    }

    private fun showRecordLimitPicker() {
        val labels = resources.getStringArray(R.array.record_limit_labels)
        val values = viewModel.getRecordLimitValues()
        val state = viewModel.uiState.value
        val currentIndex = values.indexOf(state.recordLimit).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.record_limit_title))
            .setSingleChoiceItems(Array(labels.size) { labels[it] }, currentIndex) { dialog: DialogInterface, which: Int ->
                viewModel.setRecordLimit(values[which])
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel)) { _, _ -> }
            .show()
    }

    private fun showCleanDaysPicker() {
        val labels = resources.getStringArray(R.array.clean_days_labels)
        val values = viewModel.getCleanDaysValues()
        val state = viewModel.uiState.value
        val currentIndex = values.indexOf(state.autoCleanDays).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.auto_clean_title))
            .setSingleChoiceItems(Array(labels.size) { labels[it] }, currentIndex) { dialog: DialogInterface, which: Int ->
                viewModel.setAutoCleanDays(values[which])
                dialog.dismiss()
            }
            .setNegativeButton(getString(R.string.cancel)) { _, _ -> }
            .show()
    }

    private fun showThemeModePicker() {
        val labels = arrayOf(
            getString(R.string.theme_follow_system),
            getString(R.string.theme_light),
            getString(R.string.theme_dark)
        )
        val values = intArrayOf(
            Constants.THEME_MODE_FOLLOW_SYSTEM, Constants.THEME_MODE_LIGHT, Constants.THEME_MODE_DARK
        )
        val currentIndex = values.indexOf(viewModel.uiState.value.themeMode).coerceAtLeast(0)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.theme_mode))
            .setSingleChoiceItems(labels, currentIndex) { dialog, which ->
                val mode = values[which]
                viewModel.setThemeMode(mode)
                PaperKiteApp.instance.applyThemeMode()
                dialog.dismiss()
                activity?.recreate()
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun themeModeLabel(mode: Int): String = getString(when (mode) {
        Constants.THEME_MODE_LIGHT -> R.string.theme_light
        Constants.THEME_MODE_DARK -> R.string.theme_dark
        else -> R.string.theme_follow_system
    })

    private fun openUrl(url: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
        startActivity(intent)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun startMonitorService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!NotificationHelper.hasPermission(requireContext())) {
                requestNotificationPermission()
            }
        }
        ClipboardMonitorService.start(requireContext())
    }

    private fun stopMonitorService() {
        ClipboardMonitorService.stop(requireContext())
    }

    private fun refreshPermissionStatus() {
        val v = view ?: return
        v.findViewById<TextView>(R.id.tv_perm_notification).text =
            if (NotificationHelper.hasPermission(requireContext())) getString(R.string.perm_granted)
            else getString(R.string.perm_not_granted)
        v.findViewById<TextView>(R.id.tv_perm_overlay).text =
            if (OverlayClipboardManager.canDrawOverlays(requireContext())) getString(R.string.perm_granted)
            else getString(R.string.perm_not_granted)
        v.findViewById<TextView>(R.id.tv_perm_shizuku).text = when {
            !ShizukuClipboardManager.isAvailable() -> getString(R.string.perm_shizuku_unavailable)
            ShizukuClipboardManager.hasPermission() -> getString(R.string.perm_granted)
            else -> getString(R.string.perm_not_granted)
        }
        v.findViewById<TextView>(R.id.tv_perm_battery).text =
            if (isIgnoringBatteryOptimizations()) getString(R.string.perm_granted)
            else getString(R.string.perm_not_granted)
    }

    private fun openNotificationSettings() {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName)
        try {
            startActivity(intent)
        } catch (_: Exception) {
        }
    }

    private fun onShizukuRowClick() {
        when {
            !ShizukuClipboardManager.isAvailable() ->
                Toast.makeText(
                    requireContext(),
                    getString(R.string.shizuku_unavailable),
                    Toast.LENGTH_LONG
                ).show()
            !ShizukuClipboardManager.hasPermission() -> {
                ShizukuClipboardManager.requestPermission()
                Toast.makeText(requireContext(), getString(R.string.shizuku_requested), Toast.LENGTH_SHORT).show()
            }
            else -> Toast.makeText(requireContext(), getString(R.string.shizuku_authorized), Toast.LENGTH_SHORT).show()
        }
    }

    private fun openBatterySettings() {
        if (isIgnoringBatteryOptimizations()) {
            Toast.makeText(requireContext(), getString(R.string.battery_ignored), Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                .setData(Uri.parse("package:${requireContext().packageName}"))
            startActivity(intent)
        } catch (_: Exception) {
            try {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            } catch (_: Exception) {
            }
        }
    }

    private fun isIgnoringBatteryOptimizations(): Boolean {
        val pm = requireContext().getSystemService(android.content.Context.POWER_SERVICE) as PowerManager
        return pm.isIgnoringBatteryOptimizations(requireContext().packageName)
    }

    private fun showGestureBarSettings() {
        val prefs = PaperKiteApp.instance.preferences
        val view = LayoutInflater.from(requireContext())
            .inflate(R.layout.dialog_edge_settings, null)
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.customize_gesture_bar)
            .setView(view)
            .setNegativeButton(R.string.cancel, null)
            .create()

        val sideGroup = view.findViewById<LinearLayout>(R.id.side_group)
        val seekStyleW = view.findViewById<SeekBar>(R.id.seek_style_width)
        val tvStyleW = view.findViewById<TextView>(R.id.tv_style_width_val)
        val seekStyleH = view.findViewById<SeekBar>(R.id.seek_style_height)
        val tvStyleH = view.findViewById<TextView>(R.id.tv_style_height_val)
        val seekTriggerW = view.findViewById<SeekBar>(R.id.seek_trigger_width)
        val tvTriggerW = view.findViewById<TextView>(R.id.tv_trigger_width_val)
        val seekTriggerH = view.findViewById<SeekBar>(R.id.seek_trigger_height)
        val tvTriggerH = view.findViewById<TextView>(R.id.tv_trigger_height_val)
        val seekOpacity = view.findViewById<SeekBar>(R.id.seek_opacity)
        val tvOpacity = view.findViewById<TextView>(R.id.tv_opacity_val)
        val seekPanelW = view.findViewById<SeekBar>(R.id.seek_panel_width)
        val tvPanelW = view.findViewById<TextView>(R.id.tv_panel_width_val)
        val seekPanelH = view.findViewById<SeekBar>(R.id.seek_panel_height)
        val tvPanelH = view.findViewById<TextView>(R.id.tv_panel_height_val)
        val colorGroup = view.findViewById<LinearLayout>(R.id.color_group)
        val btnResetSide = view.findViewById<View>(R.id.btn_reset_side)
        val btnResetStyleW = view.findViewById<View>(R.id.btn_reset_style_width)
        val btnResetStyleH = view.findViewById<View>(R.id.btn_reset_style_height)
        val btnResetTriggerW = view.findViewById<View>(R.id.btn_reset_trigger_width)
        val btnResetTriggerH = view.findViewById<View>(R.id.btn_reset_trigger_height)
        val btnResetOpacity = view.findViewById<View>(R.id.btn_reset_opacity)
        val btnResetPanelW = view.findViewById<View>(R.id.btn_reset_panel_width)
        val btnResetPanelH = view.findViewById<View>(R.id.btn_reset_panel_height)
        val btnResetColor = view.findViewById<View>(R.id.btn_reset_color)

        // 位置：自动/左侧/右侧
        val sideValues = listOf(0, 1, 2)
        val sideLabels = listOf(getString(R.string.side_auto), getString(R.string.side_left), getString(R.string.side_right))
        val sideChips = sideLabels.mapIndexed { i, label ->
            TextView(requireContext()).apply {
                text = label
                textSize = 14f
                setPadding(dp(16), dp(8), dp(16), dp(8))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8) }
            }
        }
        sideChips.forEachIndexed { i, chip ->
            chip.setOnClickListener {
                prefs.edgeTriggerSide = sideValues[i]
                refreshSideChips(sideChips, sideValues, prefs.edgeTriggerSide)
                notifyStyleChanged()
            }
        }
        sideChips.forEach { sideGroup.addView(it) }

        // 颜色：预置色板（更丰富的选择）
        val colors = intArrayOf(
            0xFF007AFF.toInt(), 0xFF5856D6.toInt(), 0xFFAF52DE.toInt(), 0xFFFF2D55.toInt(),
            0xFFFF3B30.toInt(), 0xFFFF9500.toInt(), 0xFFFFCC00.toInt(), 0xFF34C759.toInt(),
            0xFF00C7BE.toInt(), 0xFF30B0C7.toInt(), 0xFFA2845E.toInt(), 0xFF8E8E93.toInt(),
            0xFF1C1C1E.toInt(), 0xFFFFFFFF.toInt()
        )
        val swatches = colors.map { c ->
            View(requireContext()).apply {
                layoutParams = LinearLayout.LayoutParams(dp(32), dp(32)).apply {
                    marginEnd = dp(10)
                    bottomMargin = dp(10)
                }
            }
        }
        swatches.forEachIndexed { i, sw ->
            sw.setOnClickListener {
                prefs.edgeColor = colors[i]
                refreshSwatches(swatches, colors, prefs.edgeColor)
                notifyStyleChanged()
            }
        }
        // 每行最多 7 个色块，超出自动换行
        var swatchRow: LinearLayout? = null
        swatches.forEachIndexed { i, sw ->
            if (i % 7 == 0) {
                swatchRow = LinearLayout(requireContext()).apply { orientation = LinearLayout.HORIZONTAL }
                colorGroup.addView(swatchRow)
            }
            swatchRow?.addView(sw)
        }

        // 滑块：id -> (标签值, 范围, 单位, getter, setter)
        val seekDefs: List<Triple<SeekBar, TextView, Pair<Int, Int>>> = listOf(
            Triple(seekStyleW, tvStyleW, 2 to 24),
            Triple(seekStyleH, tvStyleH, 20 to 300),
            Triple(seekTriggerW, tvTriggerW, 8 to 80),
            Triple(seekTriggerH, tvTriggerH, 24 to 400),
            Triple(seekOpacity, tvOpacity, 20 to 255),
            Triple(seekPanelW, tvPanelW, 240 to 500),
            Triple(seekPanelH, tvPanelH, 280 to 800)
        )
        val units = listOf("dp", "dp", "dp", "dp", "", "dp", "dp")
        val getters = listOf(
            { prefs.edgeStyleWidth }, { prefs.edgeStyleHeight },
            { prefs.edgeTriggerWidth }, { prefs.edgeTriggerHeight }, { prefs.edgeOpacity },
            { prefs.edgePanelWidth }, { prefs.edgePanelHeight }
        )
        val setters = listOf(
            { v: Int -> prefs.edgeStyleWidth = v },
            { v: Int -> prefs.edgeStyleHeight = v },
            { v: Int -> prefs.edgeTriggerWidth = v },
            { v: Int -> prefs.edgeTriggerHeight = v },
            { v: Int -> prefs.edgeOpacity = v },
            { v: Int -> prefs.edgePanelWidth = v },
            { v: Int -> prefs.edgePanelHeight = v }
        )
        seekDefs.forEachIndexed { i, (seek, tv, range) ->
            seek.max = range.second - range.first
            seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar, progress: Int, fromUser: Boolean) {
                    val v = range.first + progress
                    tv.text = "$v${units[i]}"
                    if (fromUser) {
                        setters[i](v)
                        notifyStyleChanged()
                    }
                }
                override fun onStartTrackingTouch(sb: SeekBar) {}
                override fun onStopTrackingTouch(sb: SeekBar) {}
            })
        }

        // 动作设置：手势 -> 动作
        val actionLabels = listOf(
            getString(R.string.action_toggle),
            getString(R.string.action_copy_latest),
            getString(R.string.action_open_app),
            getString(R.string.action_none)
        )
        val actionValues = listOf(
            Constants.EDGE_ACTION_TOGGLE, Constants.EDGE_ACTION_COPY_LATEST,
            Constants.EDGE_ACTION_OPEN_APP, Constants.EDGE_ACTION_NONE
        )
        fun actionLabel(v: Int): String =
            actionLabels[actionValues.indexOf(v).coerceAtLeast(0)]

        class GestureRow(
            val rowId: Int, val tvId: Int, val resetId: Int,
            val get: () -> Int, val set: (Int) -> Unit, val default: Int
        )
        val gestureRows = listOf(
            GestureRow(R.id.row_gesture_swipe_in, R.id.tv_gesture_swipe_in, R.id.btn_reset_gesture_swipe_in,
                { prefs.actionSwipeIn }, { prefs.actionSwipeIn = it }, Constants.DEFAULT_ACTION_SWIPE_IN),
            GestureRow(R.id.row_gesture_swipe_up, R.id.tv_gesture_swipe_up, R.id.btn_reset_gesture_swipe_up,
                { prefs.actionSwipeUp }, { prefs.actionSwipeUp = it }, Constants.DEFAULT_ACTION_SWIPE_UP),
            GestureRow(R.id.row_gesture_swipe_down, R.id.tv_gesture_swipe_down, R.id.btn_reset_gesture_swipe_down,
                { prefs.actionSwipeDown }, { prefs.actionSwipeDown = it }, Constants.DEFAULT_ACTION_SWIPE_DOWN),
            GestureRow(R.id.row_gesture_single_tap, R.id.tv_gesture_single_tap, R.id.btn_reset_gesture_single_tap,
                { prefs.actionSingleTap }, { prefs.actionSingleTap = it }, Constants.DEFAULT_ACTION_SINGLE_TAP),
            GestureRow(R.id.row_gesture_double_tap, R.id.tv_gesture_double_tap, R.id.btn_reset_gesture_double_tap,
                { prefs.actionDoubleTap }, { prefs.actionDoubleTap = it }, Constants.DEFAULT_ACTION_DOUBLE_TAP)
        )
        fun refreshAll() {
            seekDefs.forEachIndexed { i, (seek, tv, range) ->
                val cur = getters[i]()
                seek.progress = (cur - range.first).coerceIn(0, seek.max)
                tv.text = "$cur${units[i]}"
            }
            refreshSideChips(sideChips, sideValues, prefs.edgeTriggerSide)
            refreshSwatches(swatches, colors, prefs.edgeColor)
            gestureRows.forEach { g ->
                view.findViewById<TextView>(g.tvId).text = actionLabel(g.get())
            }
        }

        gestureRows.forEach { g ->
            view.findViewById<View>(g.rowId).setOnClickListener {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(getString(R.string.choose_action))
                    .setSingleChoiceItems(
                        actionLabels.toTypedArray(),
                        actionValues.indexOf(g.get()).coerceAtLeast(0)
                    ) { d, which ->
                        g.set(actionValues[which])
                        refreshAll()
                        notifyStyleChanged()
                        d.dismiss()
                    }
                    .setNegativeButton(R.string.cancel, null)
                    .show()
            }
            view.findViewById<View>(g.resetId).setOnClickListener {
                g.set(g.default)
                refreshAll()
                notifyStyleChanged()
            }
        }
        refreshAll()

        val seekDefaults = listOf(
            Constants.DEFAULT_EDGE_STYLE_WIDTH, Constants.DEFAULT_EDGE_STYLE_HEIGHT,
            Constants.DEFAULT_EDGE_TRIGGER_WIDTH, Constants.DEFAULT_EDGE_TRIGGER_HEIGHT,
            Constants.DEFAULT_EDGE_OPACITY,
            Constants.DEFAULT_EDGE_PANEL_WIDTH, Constants.DEFAULT_EDGE_PANEL_HEIGHT
        )
        val resetBtns = listOf(
            btnResetStyleW, btnResetStyleH, btnResetTriggerW, btnResetTriggerH, btnResetOpacity,
            btnResetPanelW, btnResetPanelH
        )
        resetBtns.forEachIndexed { i, btn ->
            btn.setOnClickListener {
                setters[i](seekDefaults[i])
                refreshAll()
                notifyStyleChanged()
            }
        }
        btnResetSide.setOnClickListener {
            prefs.edgeTriggerSide = Constants.DEFAULT_EDGE_TRIGGER_SIDE
            refreshAll()
            notifyStyleChanged()
        }
        btnResetColor.setOnClickListener {
            prefs.edgeColor = Constants.DEFAULT_EDGE_COLOR
            refreshAll()
            notifyStyleChanged()
        }

        view.findViewById<View>(R.id.btn_edge_reset).setOnClickListener {
            prefs.resetEdgeSettings()
            refreshAll()
            notifyStyleChanged()
        }

        prefs.edgePreview = true
        notifyStyleChanged()
        dialog.setOnDismissListener {
            prefs.edgePreview = false
            notifyStyleChanged()
        }
        dialog.show()
    }

    private fun notifyStyleChanged() {
        if (PaperKiteApp.instance.preferences.floatingEdgeEnabled) {
            FloatingEdgeService.restyle(requireContext())
        }
    }

    private fun refreshSideChips(chips: List<TextView>, values: List<Int>, current: Int) {
        chips.forEachIndexed { i, chip ->
            val selected = values[i] == current
            chip.background = GradientDrawable().apply {
                setColor(ContextCompat.getColor(requireContext(), if (selected) R.color.accent else R.color.divider_color))
                cornerRadius = dp(16).toFloat()
            }
            chip.setTextColor(ContextCompat.getColor(requireContext(), if (selected) R.color.white else R.color.text_secondary))
        }
    }

    private fun refreshSwatches(swatches: List<View>, colors: IntArray, current: Int) {
        swatches.forEachIndexed { i, sw ->
            val selected = colors[i] == current
            sw.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colors[i])
                if (selected) setStroke(dp(3), ContextCompat.getColor(requireContext(), R.color.text_primary))
                else setStroke(dp(1), ContextCompat.getColor(requireContext(), R.color.border_color))
            }
        }
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()
}
