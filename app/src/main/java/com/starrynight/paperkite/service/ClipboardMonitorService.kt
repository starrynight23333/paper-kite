package com.starrynight.paperkite.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import com.starrynight.paperkite.MainActivity
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.notification.NotificationHelper
import com.starrynight.paperkite.util.AppLogger
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.*

/**
 * Event-driven clipboard monitor.
 *
 * Uses [ClipboardManager.OnPrimaryClipChangedListener] — the system notifies us
 * immediately when clipboard content changes. Zero battery cost when idle.
 *
 * On Android 10+ the listener fires but [ClipboardManager.primaryClip] may return
 * empty in the background; [ClipboardReader] falls back to Shizuku / overlay.
 *
 * No polling, no WakeLock — the listener is purely event-driven.
 */
class ClipboardMonitorService : Service() {

    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var processing = false
    // 处理进行中又收到新变化时置位，处理完成后补读一次，避免快速连续复制漏掉最新值。
    @Volatile private var pending = false
    private var clipboardManager: ClipboardManager? = null
    private val TAG = "ClipboardMonitor"

    // ── Background polling fallback ───────────────────────────────────────
    // Android 10+ 后台时 OnPrimaryClipChangedListener 不回调，需轮询兜底。
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (Companion.running) {
                // 前台时事件监听器已能捕获（primaryClip 可直接读），跳过轮询省电；
                // 退后台（监听器不回调）再恢复轮询兜底。
                if (!PaperKiteApp.instance.isForeground) {
                    handleClipboardChange()
                }
                // 每轮读最新间隔，设置页修改后下一轮即可生效
                mainHandler.postDelayed(this, PaperKiteApp.instance.preferences.clipboardPollInterval)
            }
        }
    }

    // ── Event-driven listener ─────────────────────────────────────────────
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener {
        handleClipboardChange()
    }

    override fun onCreate() {
        super.onCreate()
        Companion.instance = this
        clipboardManager = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        NotificationHelper.createChannel(this)
        scheduleWatchdog()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val notification = NotificationHelper.buildMonitorNotification(this)
        startForeground(Constants.NOTIFICATION_ID, notification)

        val prefs = PaperKiteApp.instance.preferences
        if (!prefs.autoMonitor) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        Companion.running = true
        clipboardManager?.addPrimaryClipChangedListener(clipListener)
        mainHandler.removeCallbacks(pollRunnable)
        mainHandler.postDelayed(pollRunnable, PaperKiteApp.instance.preferences.clipboardPollInterval)
        AppLogger.i("ClipSvc", "剪贴板监听已注册")

        // 启动时按设定天数清理回收站过期记录
        scope.launch {
            try {
                val app = PaperKiteApp.instance
                app.clipRepository.cleanExpiredDeleted(app.preferences.autoCleanDays)
            } catch (_: Exception) {}
        }

        return START_STICKY
    }

    // ── Core — read clipboard on main thread, dispatch DB work on IO ──────

    private fun handleClipboardChange() {
        if (processing) {
            pending = true
            return
        }
        processing = true

        // 常规读取 → Shizuku → 悬浮窗焦点 逐级回退（解决 Android 10+ 后台返回空的问题）
        ClipboardReader.readTextWithFallback(this, scope) { text ->
            processing = false
            if (text != null) persist(text)
            if (pending) {
                pending = false
                handleClipboardChange()
            }
        }
    }

    private fun persist(text: String) {
        if (text.isEmpty() || text == Companion.lastText) return

        scope.launch {
            try {
                val app = PaperKiteApp.instance
                val repo = app.clipRepository

                repo.insertOrBump(text)
                // 入库成功后才更新 lastText/捕获时间，避免 DB 异常时
                // lastText 已被占位、后续相同内容被跳过而永久丢失。
                Companion.lastText = text
                Companion.updateLastCaptureTime()
                // 不记剪贴板明文（可能含密码/token），只记长度
                AppLogger.i("ClipSvc", "捕获入库(查重) | ${text.length}字")

                val limit = app.preferences.recordLimit
                if (limit > 0) {
                    val cleaned = repo.enforceLimit(limit)
                    if (cleaned > 0) {
                        AppLogger.i("ClipSvc", "已按上限清理 $cleaned 条最旧记录")
                        mainHandler.post {
                            Toast.makeText(this@ClipboardMonitorService, getString(R.string.cleaned_toast, cleaned), Toast.LENGTH_SHORT).show()
                        }
                    }
                }

            } catch (e: Exception) {
                AppLogger.e("ClipSvc", "分发失败", e)
            }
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

    private fun cancelWatchdog() {
        val alarmManager = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val intent = Intent(this, WatchdogReceiver::class.java)
        val pending = PendingIntent.getBroadcast(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        try {
            alarmManager.cancel(pending)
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
        Companion.running = false
        Companion.instance = null
        clipboardManager?.removePrimaryClipChangedListener(clipListener)
        mainHandler.removeCallbacks(pollRunnable)
        cancelWatchdog()
        // 释放常驻 1×1 焦点窗口，避免服务退出后残留透明悬浮窗占用资源。
        OverlayClipboardManager.release()
        scope.cancel()
        NotificationHelper.cancel(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        @Volatile
        var lastCaptureTime: Long = 0
            private set

        /** 服务当前是否在运行（本进程内）。用于 watchdog 判断，避免健康服务被反复重启。 */
        @Volatile
        var running: Boolean = false
            private set

        /**
         * 最后一次捕获/「App 内复制」的文本。跨服务实例保留：
         * 重启服务后剪贴板残留的相同内容不会再次入库或置顶。
         */
        @Volatile
        var lastText: String = ""
            private set

        @Volatile
        private var instance: ClipboardMonitorService? = null

        /** 标记「App 内复制」的内容，监控服务据此跳过捕获，避免复制历史又把记录置顶。 */
        fun markAppCopied(text: String) {
            lastText = text
        }

        /**
         * 设置页修改轮询间隔后调用：无需重启服务（重启会短暂空窗），
         * 直接取消旧调度并按新间隔重排，立即生效。
         */
        fun reschedulePoll() {
            val svc = instance ?: return
            if (!running) return
            svc.mainHandler.post {
                svc.mainHandler.removeCallbacks(svc.pollRunnable)
                svc.mainHandler.postDelayed(svc.pollRunnable, PaperKiteApp.instance.preferences.clipboardPollInterval)
            }
        }

        fun start(context: Context) {
            val intent = Intent(context, ClipboardMonitorService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // Android 12+ 后台广播启动 FGS 会被限制并抛异常；
                // 前台（Activity）启动不受影响。这里兜底，静默等待下一次合法时机。
                AppLogger.e("ClipSvc", "启动监控服务失败(可能后台限制)", e)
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
 * Starts the monitor (and edge bar, if enabled) after device boot.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            val prefs = PaperKiteApp.instance.preferences
            if (prefs.autoMonitor) {
                ClipboardMonitorService.start(context)
            }
            if (prefs.floatingEdgeEnabled) {
                FloatingEdgeService.start(context)
            }
        }
    }
}

/**
 * Periodic health-check — only restarts when the service is confirmed NOT running.
 * 事件驱动监听：没有捕获不代表服务死了，因此绝不能用「最后一次捕获时间」判断存活。
 */
class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = PaperKiteApp.instance.preferences
        if (!prefs.autoMonitor) return
        if (!ClipboardMonitorService.running) {
            ClipboardMonitorService.start(context)
        }
    }
}

/**
 * Restart after onTaskRemoved delay (fallback；stopWithTask=false 下服务通常还在运行)。
 */
class RestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val prefs = PaperKiteApp.instance.preferences
        if (prefs.autoMonitor && !ClipboardMonitorService.running) {
            ClipboardMonitorService.start(context)
        }
    }
}
