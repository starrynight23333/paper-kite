package com.starrynight.paperkite.service

import android.content.ClipboardManager
import android.content.Context
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.shizuku.ShizukuClipboardManager
import com.starrynight.paperkite.util.AppLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 统一剪贴板读取入口，按「常规 → Shizuku → 悬浮窗焦点」优先级回退。
 *
 * 常规读取在后台（Android 10+）返回空，因此依次尝试 Shizuku 与悬浮窗通道。
 * 结果通过 [onResult]（主线程）回调；同步命中时立即回调。
 */
object ClipboardReader {

    /** 常规 primaryClip 读取。 */
    fun readText(context: Context): String? {
        return try {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = cm.primaryClip ?: return null
            if (clip.itemCount == 0) return null
            clip.getItemAt(0).text?.toString()?.takeIf { it.isNotEmpty() }
        } catch (_: Exception) {
            null
        }
    }

    /** Shizuku 读取（若用户开启）。 */
    fun readTextViaShizuku(): String? {
        val prefs = PaperKiteApp.instance.preferences
        return if (prefs.shizukuEnabled) ShizukuClipboardManager.getPrimaryClipText() else null
    }

    /** 悬浮窗焦点读取（若用户开启）。 */
    fun readTextViaOverlay(context: Context, onResult: (String?) -> Unit) {
        val prefs = PaperKiteApp.instance.preferences
        if (prefs.overlayEnabled) {
            OverlayClipboardManager.readClipTextAsync(context, onResult)
        } else {
            onResult(null)
        }
    }

    /**
     * 按优先级回退读取。剪贴板读取与 Shizuku binder IPC 都是阻塞操作，
     * 统一放到 IO 线程，避免卡住主线程（剪贴板监听回调在主线程）。
     * [scope] 由调用方（ClipboardMonitorService）持有并在 onDestroy 取消，回调始终回主线程。
     */
    fun readTextWithFallback(context: Context, scope: CoroutineScope, onResult: (String?) -> Unit) {
        scope.launch {
            val text = withContext(Dispatchers.IO) {
                val regular = readText(context)
                if (regular != null) {
                    AppLogger.i("ClipReader", "常规读取成功 | ${regular.length}字")
                    regular
                } else {
                    val viaShizuku = readTextViaShizuku()
                    if (viaShizuku != null) AppLogger.i("ClipReader", "Shizuku读取成功 | ${viaShizuku.length}字")
                    else AppLogger.w("ClipReader", "常规/Shizuku 均为空，尝试悬浮窗")
                    viaShizuku
                }
            }
            if (text != null) {
                withContext(Dispatchers.Main) { onResult(text) }
            } else {
                withContext(Dispatchers.Main) {
                    readTextViaOverlay(context) { result ->
                        if (result != null) AppLogger.i("ClipReader", "悬浮窗读取成功 | ${result.length}字")
                        else AppLogger.w("ClipReader", "悬浮窗读取也失败")
                        onResult(result)
                    }
                }
            }
        }
    }
}
