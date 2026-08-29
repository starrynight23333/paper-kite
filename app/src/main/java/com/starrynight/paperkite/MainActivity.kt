package com.starrynight.paperkite

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.navigation.NavController
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.navOptions
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.starrynight.paperkite.notification.NotificationHelper
import com.starrynight.paperkite.service.ClipboardMonitorService
import com.starrynight.paperkite.service.FloatingEdgeService

class MainActivity : AppCompatActivity() {

    private lateinit var navController: NavController

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        Log.d("PaperKite", "Notification permission: $granted")
        if (granted) {
            // Start service now that we have permission
            startMonitorIfEnabled()
        }
        // If denied, don't restart — avoid infinite permission loop
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            setContentView(R.layout.activity_main)
        } catch (e: Exception) {
            Log.e("PaperKite", "Failed to set content view", e)
            throw e
        }

        try {
            val navHostFragment = supportFragmentManager
                .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
            navController = navHostFragment.navController

            val bottomNav = findViewById<BottomNavigationView>(R.id.bottom_nav)
            // 手动管理底部导航：用 saveState/restoreState 保留每个 tab 的
            // ViewModel 与滚动位置，切换时不重建、不重新加载，避免页面闪烁。
            bottomNav.setOnItemSelectedListener { item ->
                navigateToTab(item.itemId)
                true
            }

            // Hide bottom nav on non-tab destinations
            navController.addOnDestinationChangedListener { _, destination, _ ->
                val showBottomNav = destination.id == R.id.homeFragment ||
                        destination.id == R.id.settingsFragment
                bottomNav.visibility = if (showBottomNav) {
                    android.view.View.VISIBLE
                } else {
                    android.view.View.GONE
                }
                if (showBottomNav && bottomNav.selectedItemId != destination.id) {
                    bottomNav.selectedItemId = destination.id
                }
            }

            ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(systemBars.left, 0, systemBars.right, 0)
                insets
            }

            // Start clipboard monitor if auto-capture is enabled
            startMonitorIfEnabled()
            // 悬浮边栏若已开启则重启：进程被强杀（如从最近任务划掉）后前台服务不会自动恢复
            if (PaperKiteApp.instance.preferences.floatingEdgeEnabled) {
                FloatingEdgeService.start(this)
            }
        } catch (e: Exception) {
            Log.e("PaperKite", "Failed to initialize MainActivity", e)
            throw e
        }
    }

    /** 切换到指定 tab：保留/恢复目标页的状态，避免重复创建与数据重载。 */
    private fun navigateToTab(itemId: Int) {
        if (navController.currentDestination?.id == itemId) return
        navController.navigate(
            itemId,
            null,
            navOptions {
                popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        )
    }

    fun startMonitorIfEnabled() {
        val prefs = PaperKiteApp.instance.preferences
        if (prefs.autoMonitor) {
            // Check notification permission on Android 13+
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val hasPermission = ContextCompat.checkSelfPermission(
                    this, Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!hasPermission) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    return  // Wait for permission callback before starting service
                }
            }
            ClipboardMonitorService.start(this)
            Log.d("PaperKite", "Clipboard monitor started")
        }
    }

    fun stopMonitor() {
        ClipboardMonitorService.stop(this)
        Log.d("PaperKite", "Clipboard monitor stopped")
    }

    override fun onSupportNavigateUp(): Boolean {
        return navController.navigateUp() || super.onSupportNavigateUp()
    }

    override fun onResume() {
        super.onResume()
        applyHideFromRecents()
    }

    /** 应用「隐藏后台任务」偏好：开启后 App 不出现在最近任务列表。 */
    fun applyHideFromRecents() {
        val hide = PaperKiteApp.instance.preferences.hideFromRecents
        try {
            val am = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
            am.appTasks.forEach { it.setExcludeFromRecents(hide) }
        } catch (e: Exception) {
            Log.e("PaperKite", "applyHideFromRecents failed", e)
        }
    }
}
