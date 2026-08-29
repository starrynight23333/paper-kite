package com.starrynight.paperkite.service

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * 隐形焦点窗口：通过一个 1×1 透明悬浮窗短暂获取窗口焦点，
 * 从而在后台也能读取剪贴板（Android 10+ 限制的变通方案）。
 *
 * 复用持久窗口，读完立即释放焦点，不常驻占用。
 */
object OverlayClipboardManager {

    private const val TAG = "OverlayClipboard"
    private const val RETRY_DELAY_MS = 10L
    private const val MAX_RETRIES = 5

    private var persistentView: View? = null
    private var persistentWm: WindowManager? = null
    private var persistentParams: WindowManager.LayoutParams? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun canDrawOverlays(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(context)
        } else {
            true
        }

    fun openOverlaySettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
        }
    }

    /** 移除常驻 1×1 焦点窗口，释放窗口资源。用户关闭悬浮窗捕获后调用。 */
    fun release() {
        mainHandler.post {
            persistentView?.let { v ->
                try { persistentWm?.removeView(v) } catch (_: Exception) {}
            }
            persistentView = null
            persistentWm = null
            persistentParams = null
        }
    }

    /**
     * 异步读取剪贴板文本，结果通过 [onResult]（主线程）回调；读取失败返回 null。
     */
    fun readClipTextAsync(context: Context, onResult: (String?) -> Unit) {
        if (!canDrawOverlays(context)) {
            onResult(null)
            return
        }
        mainHandler.post {
            val view = persistentView
            val wm = persistentWm
            val params = persistentParams

            if (view != null && wm != null && params != null) {
                // 复用持久窗口：临时获取焦点 → 读取 → 释放焦点
                try {
                    params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                    wm.updateViewLayout(view, params)
                    view.requestLayout()

                    readClipWithRetry(context, 0) { clip ->
                        try {
                            params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            wm.updateViewLayout(view, params)
                        } catch (_: Exception) {
                        }
                        onResult(extractText(clip))
                    }
                } catch (_: Exception) {
                    try {
                        params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        wm.updateViewLayout(view, params)
                    } catch (_: Exception) {
                    }
                    onResult(null)
                }
            } else {
                // 首次：创建临时 1px 窗口做焦点技巧
                val tempWm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val tempView = View(context).apply {
                    isFocusable = true
                    isFocusableInTouchMode = true
                }
                val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                } else {
                    @Suppress("DEPRECATION")
                    WindowManager.LayoutParams.TYPE_PHONE
                }
                val tempParams = WindowManager.LayoutParams(
                    1, 1, layoutType,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT
                ).apply {
                    alpha = 0f
                    gravity = Gravity.START or Gravity.TOP
                    x = 0
                    y = 0
                }

                try {
                    tempWm.addView(tempView, tempParams)
                    persistentView = tempView
                    persistentWm = tempWm
                    persistentParams = tempParams

                    tempView.post {
                        tempParams.flags = tempParams.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
                        try {
                            tempWm.updateViewLayout(tempView, tempParams)
                        } catch (_: Exception) {
                        }
                        tempView.requestLayout()

                        readClipWithRetry(context, 0) { clip ->
                            try {
                                tempParams.flags = tempParams.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                                tempWm.updateViewLayout(tempView, tempParams)
                            } catch (_: Exception) {
                            }
                            onResult(extractText(clip))
                        }
                    }
                } catch (e: Exception) {
                    persistentView = null
                    persistentWm = null
                    persistentParams = null
                    onResult(null)
                }
            }
        }
    }

    private fun readClipWithRetry(context: Context, attempt: Int, callback: (ClipData?) -> Unit) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        val clip = cm.primaryClip
        // 非 null 但 itemCount==0 的空 ClipData 也算读取失败（与 extractText/readText 一致），
        // 否则焦点未生效时返回空 clip 会立即终止重试，悬浮窗兜底通道失效。
        if ((clip != null && clip.itemCount > 0) || attempt >= MAX_RETRIES) {
            callback(clip)
        } else {
            mainHandler.postDelayed({ readClipWithRetry(context, attempt + 1, callback) }, RETRY_DELAY_MS)
        }
    }

    private fun extractText(clip: ClipData?): String? {
        if (clip == null || clip.itemCount == 0) return null
        return clip.getItemAt(0).text?.toString()?.takeIf { it.isNotEmpty() }
    }
}
