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
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.starrynight.paperkite.notification.NotificationHelper
import com.starrynight.paperkite.service.ClipboardMonitorService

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
            bottomNav.setupWithNavController(navController)

            // Hide bottom nav on non-tab destinations
            navController.addOnDestinationChangedListener { _, destination, _ ->
                val showBottomNav = destination.id == R.id.homeFragment ||
                        destination.id == R.id.settingsFragment
                bottomNav.visibility = if (showBottomNav) {
                    android.view.View.VISIBLE
                } else {
                    android.view.View.GONE
                }
            }

            ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
                val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
                v.setPadding(systemBars.left, 0, systemBars.right, 0)
                insets
            }

            // Start clipboard monitor if auto-capture is enabled
            startMonitorIfEnabled()
        } catch (e: Exception) {
            Log.e("PaperKite", "Failed to initialize MainActivity", e)
            throw e
        }
    }

    fun startMonitorIfEnabled() {
        val prefs = PaperKiteApp.instance.preferences
        // Both auto-monitor and notification must be on (foreground service requires visible notification)
        if (prefs.autoMonitor && prefs.showNotification) {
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
}
