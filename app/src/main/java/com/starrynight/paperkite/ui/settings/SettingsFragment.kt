package com.starrynight.paperkite.ui.settings

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.DialogInterface
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityManager
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.starrynight.paperkite.R
import com.starrynight.paperkite.service.ClipboardMonitorService
import kotlinx.coroutines.launch

class SettingsFragment : Fragment() {

    private val viewModel = SettingsViewModel()
    private val exportViewModel = com.starrynight.paperkite.ui.export.ExportViewModel()

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            val switchNotify = view?.findViewById<SwitchMaterial>(R.id.switch_notification)
            switchNotify?.isChecked = false
            viewModel.setShowNotification(false)
            Toast.makeText(requireContext(), "需要通知权限才能显示常驻通知", Toast.LENGTH_SHORT).show()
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
            viewModel.setAutoMonitor(isChecked)
            if (isChecked) {
                startMonitorService()
            } else {
                stopMonitorService()
            }
        }

        view.findViewById<View>(R.id.row_interval).setOnClickListener { showIntervalPicker() }
        view.findViewById<View>(R.id.row_limit).setOnClickListener { showRecordLimitPicker() }

        // Notification section
        val switchNotify = view.findViewById<SwitchMaterial>(R.id.switch_notification)
        switchNotify.setOnCheckedChangeListener { _, isChecked ->
            if (isChecked) {
                if (!hasNotificationPermission()) {
                    requestNotificationPermission()
                } else {
                    viewModel.setShowNotification(isChecked)
                }
            } else {
                viewModel.setShowNotification(isChecked)
                // Stop service if notification is off
                stopMonitorService()
            }
        }

        // Storage section
        view.findViewById<View>(R.id.row_clean_days).setOnClickListener { showCleanDaysPicker() }

        // Data management section
        view.findViewById<View>(R.id.btn_backup).setOnClickListener {
            findNavController().navigate(R.id.exportFragment)
        }
        view.findViewById<View>(R.id.btn_export_logs).setOnClickListener {
            exportViewModel.exportLogs(requireContext())
        }

        // Accessibility
        view.findViewById<View>(R.id.row_accessibility).setOnClickListener {
            openAccessibilitySettings()
        }

        // About section
        view.findViewById<View>(R.id.btn_bilibili).setOnClickListener {
            openUrl("https://space.bilibili.com/390167273")
        }
        view.findViewById<View>(R.id.btn_github).setOnClickListener {
            openUrl("https://github.com/starrynight/paperkite")
        }

        // Observe export state (toasts)
        lifecycleScope.launch {
            exportViewModel.uiState.collect { state ->
                state.message?.let { msg ->
                    Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
                    exportViewModel.clearMessage()
                }
            }
        }

        // Observe state
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                switchAuto.isChecked = state.autoMonitor
                switchNotify.isChecked = state.showNotification
                view.findViewById<TextView>(R.id.tv_interval).text = state.monitorIntervalLabel
                view.findViewById<TextView>(R.id.tv_limit).text = state.recordLimitLabel
                view.findViewById<TextView>(R.id.tv_clean_days).text = state.autoCleanDaysLabel
                view.findViewById<TextView>(R.id.tv_status).text = buildCaptureStatus(state)
                view.findViewById<TextView>(R.id.tv_accessibility_status).text =
                    if (isAccessibilityEnabled()) "已开启" else "未开启"
            }
        }
    }

    private fun buildCaptureStatus(state: SettingsUiState): String {
        if (!state.autoMonitor) return "已停止"
        val sb = StringBuilder()
        val lastCapture = ClipboardMonitorService.lastCaptureTime
        if (lastCapture > 0) {
            val ago = (System.currentTimeMillis() - lastCapture) / 1000
            sb.appendLine("上次捕获: ${formatAgo(ago)}")
        } else {
            sb.appendLine("等待首次捕获...")
        }
        sb.append("间隔: ${state.monitorIntervalLabel}")
        return sb.toString()
    }

    private fun formatAgo(seconds: Long): String = when {
        seconds < 60 -> "${seconds}秒前"
        seconds < 3600 -> "${seconds / 60}分钟前"
        else -> "${seconds / 3600}小时前"
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadCounts()
    }

    private fun showIntervalPicker() {
        val labels = viewModel.getIntervalLabels()
        val values = viewModel.getIntervalValues()
        val state = viewModel.uiState.value
        val currentIndex = values.indexOf(state.monitorInterval).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("捕获间隔")
            .setSingleChoiceItems(Array(labels.size) { labels[it] }, currentIndex) { dialog: DialogInterface, which: Int ->
                viewModel.setMonitorInterval(values[which])
                dialog.dismiss()
            }
            .setNegativeButton("取消") { _, _ -> }
            .show()
    }

    private fun showRecordLimitPicker() {
        val labels = viewModel.getRecordLimitLabels()
        val values = viewModel.getRecordLimitValues()
        val state = viewModel.uiState.value
        val currentIndex = values.indexOf(state.recordLimit).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("记录上限")
            .setSingleChoiceItems(Array(labels.size) { labels[it] }, currentIndex) { dialog: DialogInterface, which: Int ->
                viewModel.setRecordLimit(values[which])
                dialog.dismiss()
            }
            .setNegativeButton("取消") { _, _ -> }
            .show()
    }

    private fun showCleanDaysPicker() {
        val labels = viewModel.getCleanDaysLabels()
        val values = viewModel.getCleanDaysValues()
        val state = viewModel.uiState.value
        val currentIndex = values.indexOf(state.autoCleanDays).coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("自动清理")
            .setSingleChoiceItems(Array(labels.size) { labels[it] }, currentIndex) { dialog: DialogInterface, which: Int ->
                viewModel.setAutoCleanDays(values[which])
                dialog.dismiss()
            }
            .setNegativeButton("取消") { _, _ -> }
            .show()
    }

    private fun openUrl(url: String) {
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, Uri.parse(url))
        startActivity(intent)
    }

    private fun hasNotificationPermission(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return ContextCompat.checkSelfPermission(
                requireContext(), Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        }
        return true
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun startMonitorService() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (!hasNotificationPermission()) {
                requestNotificationPermission()
            }
        }
        ClipboardMonitorService.start(requireContext())
    }

    private fun stopMonitorService() {
        ClipboardMonitorService.stop(requireContext())
    }

    private fun isAccessibilityEnabled(): Boolean {
        val am = requireContext().getSystemService(android.content.Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val services = am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_GENERIC
        )
        return services.any { it.resolveInfo.serviceInfo.packageName == requireContext().packageName }
    }

    private fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
        startActivity(intent)
        Toast.makeText(requireContext(), "在列表中找到「纸鸢」并开启", Toast.LENGTH_LONG).show()
    }
}
