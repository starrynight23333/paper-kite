package com.starrynight.paperkite.shizuku

import android.content.ComponentName
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import com.starrynight.paperkite.BuildConfig
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.util.AppLogger
import rikka.shizuku.Shizuku

/**
 * Shizuku 剪贴板访问管理器（object 单例）。
 *
 * 负责：权限检查/申请、UserService 绑定、按需读取剪贴板文本。
 * 读取失败时返回 null，由调用方决定是否回退到其他通道。
 */
object ShizukuClipboardManager {

    private const val TAG = "ShizukuClipboard"
    private const val REQUEST_CODE = 10086
    // bindUserService 可能永不回调 onServiceConnected（UserService 无法实例化/进程被拒等），
    // 超时后重置 isBinding，否则一旦卡死后续永远无法再触发绑定。
    private const val BIND_TIMEOUT_MS = 5000L

    @Volatile private var clipboardService: IClipboardUserService? = null
    @Volatile private var serviceConnected = false
    @Volatile private var isBinding = false
    private val callerToken = Binder()

    private val mainHandler = Handler(Looper.getMainLooper())
    private val bindTimeout = Runnable {
        if (isBinding && !serviceConnected) {
            AppLogger.w(TAG, "bindUserService 超时未回调，重置 isBinding")
            isBinding = false
        }
    }

    private val userServiceArgs by lazy {
        Shizuku.UserServiceArgs(
            ComponentName(
                PaperKiteApp.instance.packageName,
                ClipboardUserService::class.java.name
            )
        )
            .daemon(false)
            .processNameSuffix("clipboard")
            .debuggable(BuildConfig.DEBUG)
            .version(1)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            isBinding = false
            mainHandler.removeCallbacks(bindTimeout)
            if (service != null && service.pingBinder()) {
                val userService = IClipboardUserService.Stub.asInterface(service)
                if (userService == null) {
                    AppLogger.e(TAG, "Failed to create UserService interface")
                    return
                }
                clipboardService = userService
                serviceConnected = true
                try {
                    userService.init(callerToken)
                } catch (e: Exception) {
                    AppLogger.e(TAG, "init UserService failed", e)
                    invalidate("init failed")
                }
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            isBinding = false
            mainHandler.removeCallbacks(bindTimeout)
            clipboardService = null
            serviceConnected = false
        }
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == REQUEST_CODE) {
                if (grantResult == PackageManager.PERMISSION_GRANTED) {
                    bind()
                } else {
                    // 授权被拒：回写偏好，避免「开关已开但实际未授权」的状态不一致
                    PaperKiteApp.instance.preferences.shizukuEnabled = false
                }
            }
        }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        if (hasPermission()) {
            bind()
        } else if (PaperKiteApp.instance.preferences.shizukuEnabled) {
            requestPermission()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        clipboardService = null
        serviceConnected = false
        isBinding = false
        mainHandler.removeCallbacks(bindTimeout)
    }

    init {
        try {
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
        } catch (e: Exception) {
            AppLogger.e(TAG, "Failed to register Shizuku listeners", e)
        }
    }

    fun isAvailable(): Boolean = try {
        Shizuku.pingBinder()
    } catch (_: Exception) {
        false
    }

    fun hasPermission(): Boolean = try {
        if (!Shizuku.pingBinder()) false
        else if (Shizuku.isPreV11()) {
            PaperKiteApp.instance.checkSelfPermission("moe.shizuku.manager.permission.API_V23") ==
                PackageManager.PERMISSION_GRANTED
        } else {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }
    } catch (_: Exception) {
        false
    }

    fun requestPermission() {
        try {
            if (!Shizuku.pingBinder()) return
            // 无论 Shizuku 版本都要真正发起请求；pre-v11 下若早退，hasPermission()
            // 检查的 API_V23 权限永远不会被授予，应用就不会出现在 Shizuku 授权列表。
            Shizuku.requestPermission(REQUEST_CODE)
        } catch (e: Exception) {
            AppLogger.e(TAG, "requestPermission failed", e)
        }
    }

    private fun bind() {
        if (serviceConnected || isBinding) return
        isBinding = true
        try {
            Shizuku.bindUserService(userServiceArgs, serviceConnection)
            mainHandler.removeCallbacks(bindTimeout)
            mainHandler.postDelayed(bindTimeout, BIND_TIMEOUT_MS)
        } catch (e: Exception) {
            isBinding = false
            AppLogger.e(TAG, "bindUserService failed", e)
        }
    }

    private fun invalidate(reason: String) {
        AppLogger.w(TAG, "Removing unhealthy UserService: $reason")
        clipboardService = null
        serviceConnected = false
        isBinding = false
        mainHandler.removeCallbacks(bindTimeout)
        try {
            Shizuku.unbindUserService(userServiceArgs, serviceConnection, true)
        } catch (_: Exception) {
        }
    }

    private fun isServiceHealthy(): Boolean {
        val service = clipboardService ?: return false
        if (serviceConnected) {
            val healthy = try {
                service.isClipboardServiceHealthy()
            } catch (_: Exception) {
                false
            }
            if (healthy) return true
            invalidate("health check failed")
        }
        return false
    }

    /**
     * 读取剪贴板文本。未就绪 / 未授权 / 读取失败时返回 null。
     */
    fun getPrimaryClipText(): String? {
        if (!hasPermission()) {
            AppLogger.w(TAG, "getPrimaryClipText: 未授权")
            return null
        }
        if (!isServiceHealthy()) {
            AppLogger.w(TAG, "getPrimaryClipText: 服务未就绪，触发绑定")
            bind()
            return null
        }
        return try {
            val text = clipboardService?.getPrimaryClipText()?.takeIf { it.isNotEmpty() }
            if (text == null) AppLogger.w(TAG, "getPrimaryClipText: 反射返回空")
            text
        } catch (e: Exception) {
            AppLogger.e(TAG, "getPrimaryClipText failed", e)
            null
        }
    }
}
