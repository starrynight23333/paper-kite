package com.starrynight.paperkite.service

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import android.os.SystemClock
import android.util.Log
import android.view.accessibility.AccessibilityManager
import com.starrynight.paperkite.MainActivity
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.notification.NotificationHelper
import com.starrynight.paperkite.util.AppLogger
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.*

/**
 * Event-driven clipboard monitor — fallback when AccessibilityService is not enabled.
 *
 * Uses [ClipboardManager.OnPrimaryClipChangedListener] — the system notifies us
 * immediately when clipboard content changes. Zero battery cost when idle.
 *
 * LIMITATION on Android 10+: the listener fires but [ClipboardManager.primaryClip]
 * returns empty when the app is in the background. For full background capture,
 * users should enable [ClipboardAccessibilityService].
 *
 * No polling, no WakeLock — the listener is purely event-driven.
 */
class ClipboardMonitorService : Service() {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private var lastText: String = ""
    @Volatile private var processing = false
    private var clipboardManager: ClipboardManager? = null
    private val TAG = "ClipboardMonitor"

    // ── Event-driven listener ─────────────────────────────────────────────
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        handleClipboardChange()
    }

    override fun onCreate() {
        super.onCreate()
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        NotificationHelper.createChannel(this)
        scheduleWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationHelper.buildMonitorNotification(this, null)
        startForeground(Constants.NOTIFICATION_ID, notification)

        val prefs = PaperKiteApp.instance.preferences
        if (!prefs.showNotification || !prefs.autoMonitor) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        val a11yEnabled = isAccessibilityServiceEnabled()
        AppLogger.i("ClipSvc", "剪切板监听已注册 | 无障碍=$a11yEnabled")
        Log.d(TAG, "Clipboard listener registered (accessibility=$a11yEnabled)")

        return START_STICKY
    }

    // ── Core — read clipboard on main thread, dispatch DB work on IO ──────

    private fun handleClipboardChange() {
        if (processing) return
        processing = true

        try {
            val clip = clipboardManager?.primaryClip ?: return
            if (clip.itemCount == 0) return
            val text = clip.getItemAt(0).text?.toString() ?: return
            if (text.isEmpty() || text == lastText) return

            lastText = text

            scope.launch {
                try {
                    val app = PaperKiteApp.instance
                    val repo = app.clipRepository

                    val existing = repo.findByContent(text)
                    val action: String
                    if (existing != null) {
                        repo.bumpRecordTime(existing.id)
                        action = "更新时间(bump)"
                    } else {
                        repo.insertRecord(text)
                        action = "新增记录"
                    }
                    Companion.updateLastCaptureTime()
                    AppLogger.i("ClipSvc", "$action | 来源=Listener | ${text.take(80)}...")

                    val limit = app.preferences.recordLimit
                    if (limit > 0) repo.enforceLimit(limit)

                    if (app.preferences.showNotification) {
                        NotificationHelper.updateNotification(this@ClipboardMonitorService, text)
                    }
                } catch (e: Exception) {
                    AppLogger.e("ClipSvc", "分发失败", e)
                    Log.e(TAG, "Dispatch failed", e)
                }
            }
        } finally {
            processing = false
        }
    }

    // ── Watchdog (AlarmManager every 15 min — restart if killed) ──────────

    private fun scheduleWatchdog() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, WatchdogReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.setInexactRepeating(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                AlarmManager.INTERVAL_FIFTEEN_MINUTES,
                pending
            )
        } catch (_: Exception) {}
    }

    // ── Persistence ──────────────────────────────────────────────────────

    override fun onTaskRemoved(rootIntent: Intent?) {
        super.onTaskRemoved(rootIntent)
        // Restart after swipe-away from recents
        val alarm = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, RestartReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            this, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarm.set(
                AlarmManager.ELAPSED_REALTIME_WAKEUP,
                SystemClock.elapsedRealtime() + 1000L,
                pending
            )
        } catch (_: Exception) {}
        Log.d(TAG, "onTaskRemoved — scheduling restart")
    }

    override fun onDestroy() {
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        scope.cancel()
        NotificationHelper.cancel(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun isAccessibilityServiceEnabled(): Boolean {
        val am = getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
        val services = am.getEnabledAccessibilityServiceList(
            AccessibilityServiceInfo.FEEDBACK_GENERIC
        )
        return services.any { it.resolveInfo.serviceInfo.packageName == packageName }
    }

    companion object {
        @Volatile
        var lastCaptureTime: Long = 0
            private set

        fun start(context: Context) {
            val intent = Intent(context, ClipboardMonitorService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, ClipboardMonitorService::class.java))
        }

        fun updateLastCaptureTime() {
            lastCaptureTime = System.currentTimeMillis()
        }
    }
}

// ── Receivers ──────────────────────────────────────────────────────────────

/**
 * Starts the monitor after device boot, if user has it enabled.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = PaperKiteApp.instance.preferences
            if (prefs.autoMonitor && prefs.showNotification) {
                ClipboardMonitorService.start(context)
            }
        }
    }
}

/**
 * Periodic health-check — restarts service if it appears to be dead.
 */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = PaperKiteApp.instance.preferences
        if (prefs.autoMonitor && prefs.showNotification) {
            val elapsed = System.currentTimeMillis() - ClipboardMonitorService.lastCaptureTime
            val interval = prefs.monitorInterval
            if (elapsed > interval * 5) {
                // No captures for 5 intervals — service might be dead
                try {
                    ClipboardMonitorService.stop(context)
                } catch (_: Exception) {}
                ClipboardMonitorService.start(context)
            }
        }
    }
}

/**
 * Restart after onTaskRemoved delay.
 */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = PaperKiteApp.instance.preferences
        if (prefs.autoMonitor && prefs.showNotification) {
            ClipboardMonitorService.start(context)
        }
    }
}
