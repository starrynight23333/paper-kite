package com.starrynight.paperkite.service

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.CheckBox
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.starrynight.paperkite.MainActivity
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.util.AppLogger
import com.starrynight.paperkite.util.ClipboardUtils
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.animation.AccelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.view.inputmethod.InputMethodManager
import android.widget.HorizontalScrollView
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.data.db.entity.displayTitle
import android.content.res.Configuration
import android.widget.Switch
import com.google.android.flexbox.FlexboxLayout
import com.starrynight.paperkite.util.WordSegmentUtils

/**
 * 悬浮边栏：一条可自由拖动的细线，单击/横滑展开最近剪贴板面板。
 */
class FloatingEdgeService : Service() {

    companion object {
        private const val TAG = "FloatingEdge"
        private const val GESTURE_NONE = 0
        private const val GESTURE_IN = 1
        private const val GESTURE_OUT = 2
        private const val GESTURE_UP = 3
        private const val GESTURE_DOWN = 4
        private const val ACTION_RESTYLE = "com.starrynight.paperkite.action.RESTYLE_EDGE"

        fun start(context: Context) {
            val intent = Intent(context, FloatingEdgeService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                // Android 12+ 后台限制 FGS 启动等场景，兜底不崩溃
                AppLogger.e(TAG, "启动悬浮边栏失败", e)
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingEdgeService::class.java))
        }

        /** 重新应用边栏样式（颜色/宽高/透明度等）。 */
        fun restyle(context: Context) {
            val intent = Intent(context, FloatingEdgeService::class.java).setAction(ACTION_RESTYLE)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (e: Exception) {
                AppLogger.e(TAG, "悬浮边栏 restyle 失败", e)
            }
        }
    }

    private lateinit var wm: WindowManager
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val handler = Handler(Looper.getMainLooper())

    private var lineView: View? = null
    private var lineParams: WindowManager.LayoutParams? = null
    private var lineStrip: View? = null
    private var panelView: View? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var wordPickerView: View? = null
    private var wordPickerParams: WindowManager.LayoutParams? = null
    private var panelRecords: List<com.starrynight.paperkite.data.db.entity.ClipRecord> = emptyList()
    private var panelList: LinearLayout? = null
    private var currentQuery: String = ""
    private var panelAnimator: ValueAnimator? = null
    private var panelTags: List<Tag> = emptyList()
    private var recordTagMap: Map<Long, List<Tag>> = emptyMap()
    private var panelHasMore = false
    private var panelLoadingMore = false
    private var listShowingEmpty = false
    private var currentTagId: Long? = null
    private var expanding = false
    private var destroyed = false
    private var activePopup: PopupWindow? = null
    private var lastLineX = 0
    private var lineOnLeft = false
    private var stripOnLeft = true

    // 手势状态
    private var dragging = false
    private var swipeDir = GESTURE_NONE
    private var lastTapTime = 0L
    private var singleTapRunnable: Runnable? = null
    private var startRawX = 0f
    private var startRawY = 0f
    private var startParamX = 0
    private var startParamY = 0
    private var startParamW = 0
    private var startParamH = 0
    private var longPressRunnable: Runnable? = null
    private var touchSlop = 0

    // 面板/弹窗均为程序化构建，不能写死浅色。Service 不经过 AppCompat 的
    // setDefaultNightMode 覆盖，需按主题模式手动套用 night 配置再取主题色。
    private val themeContext: Context
        get() = when (PaperKiteApp.instance.preferences.themeMode) {
            Constants.THEME_MODE_LIGHT -> withNightMode(Configuration.UI_MODE_NIGHT_NO)
            Constants.THEME_MODE_DARK -> withNightMode(Configuration.UI_MODE_NIGHT_YES)
            else -> this
        }

    private fun withNightMode(nightMode: Int): Context {
        val config = Configuration(resources.configuration)
        config.uiMode = (config.uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or nightMode
        return createConfigurationContext(config)
    }

    private val colorCardBg get() = ContextCompat.getColor(themeContext, R.color.card_bg)
    private val colorBgPrimary get() = ContextCompat.getColor(themeContext, R.color.bg_primary)
    private val colorTextPrimary get() = ContextCompat.getColor(themeContext, R.color.text_primary)
    private val colorTextSecondary get() = ContextCompat.getColor(themeContext, R.color.text_secondary)
    private val colorTextHint get() = ContextCompat.getColor(themeContext, R.color.text_hint)
    private val colorDivider get() = ContextCompat.getColor(themeContext, R.color.divider_color)
    private val colorAccent get() = ContextCompat.getColor(themeContext, R.color.accent)

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(Constants.NOTIFICATION_ID_EDGE, buildNotification())
        if (intent?.action == ACTION_RESTYLE) {
            if (lineView != null) restyleLine()
            if (panelView != null) restylePanel()
            if (lineView == null && panelView == null) showLine()
        } else {
            showLine()
        }
        return START_STICKY
    }

    override fun onDestroy() {
        destroyed = true
        scope.cancel()
        singleTapRunnable?.let { handler.removeCallbacks(it) }
        singleTapRunnable = null
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
        dismissActivePopup()
        removeLine()
        removePanel()
        removeWordPicker()
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        // 横竖屏切换后：延迟到下一帧让显示尺寸更新，再让触发区（细线靠边）重新吸附到所在侧，
        // 纵向保留用户拖动的位置（钳制到新屏幕高度），避免每次旋转都跳回垂直居中。
        handler.post {
            if (lineView != null) {
                lineParams?.let { p ->
                    snapToEdge(p, force = true)
                    val ry = restoreLineY(p.height)
                    p.y = if (ry >= 0) ry else p.y.coerceIn(0, screenHeight() - p.height)
                    try { wm.updateViewLayout(lineView, p) } catch (_: Exception) {}
                    PaperKiteApp.instance.preferences.edgeLineX = p.x
                    saveLineY(p)
                }
            }
            if (panelView != null) restylePanel()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private data class LineDims(val styleW: Int, val styleH: Int, val triggerW: Int, val triggerH: Int)

    private fun lineDimensions(): LineDims {
        val prefs = PaperKiteApp.instance.preferences
        val styleW = dp(prefs.edgeStyleWidth.toFloat()).coerceAtLeast(dp(2f))
        val styleH = dp(prefs.edgeStyleHeight.toFloat()).coerceAtLeast(dp(20f))
        val triggerW = dp(prefs.edgeTriggerWidth.toFloat()).coerceAtLeast(dp(8f))
        val triggerH = dp(prefs.edgeTriggerHeight.toFloat()).coerceAtLeast(dp(24f))
        return LineDims(styleW, styleH, triggerW, triggerH)
    }

    // ── 细线 ─────────────────────────────────────────────────────────────

    private fun showLine() {
        if (destroyed) return
        if (lineView != null) return
        // 无悬浮窗权限时静默放弃，避免 addView 抛异常后边栏失效
        if (!canDrawOverlays()) return
        val prefs = PaperKiteApp.instance.preferences
        val d = lineDimensions()
        val styleW = d.styleW
        val styleH = d.styleH
        val triggerW = d.triggerW
        val triggerH = d.triggerH
        val color = prefs.edgeColor
        val opacity = prefs.edgeOpacity.coerceIn(0, 255)
        val layoutType = overlayType()

        // 触发区外边缘贴屏幕边，向内延伸「触发宽度」；细线靠屏幕边缘一侧
        val savedX = prefs.edgeLineX
        val savedY = prefs.edgeLineY
        val x = if (savedX >= 0) savedX.coerceIn(edgeGap(), screenWidth() - triggerW - edgeGap()) else defaultTriggerX(triggerW)
        val ratioY = restoreLineY(triggerH)
        val y = when {
            ratioY >= 0 -> ratioY
            savedY >= 0 -> savedY.coerceIn(0, screenHeight() - triggerH)
            else -> (screenHeight() - triggerH) / 2
        }
        lineOnLeft = (x + triggerW / 2) < screenWidth() / 2

        val container = FrameLayout(this).apply {
            background = if (prefs.edgePreview) triggerBackground(color) else null
        }
        val strip = View(this).apply {
            background = GradientDrawable().apply {
                setColor(color)
                cornerRadius = styleW / 2f
                alpha = opacity
            }
        }
        container.addView(strip, FrameLayout.LayoutParams(styleW, styleH, stripGravity(lineOnLeft)))
        container.setOnTouchListener { _, event -> onLineTouch(event) }

        val p = WindowManager.LayoutParams(
            triggerW, triggerH, layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        p.x = x
        p.y = y

        try {
            wm.addView(container, p)
        } catch (e: Exception) {
            AppLogger.e(TAG, "addView line failed", e)
            return
        }
        lineView = container
        lineParams = p
        lineStrip = strip
        stripOnLeft = lineOnLeft
        lastLineX = p.x
    }

    /** 保存细线纵向位置：同时记录绝对 Y 与相对屏幕高度的比例，横竖屏切换时按比例还原。 */
    private fun saveLineY(p: WindowManager.LayoutParams) {
        val prefs = PaperKiteApp.instance.preferences
        prefs.edgeLineY = p.y
        val h = screenHeight().toFloat()
        prefs.edgeLineYRatio = if (h > 0f) ((p.y + p.height / 2f) / h).coerceIn(0f, 1f) else -1f
    }

    /** 按已保存比例还原纵向位置；无比例时返回 -1，交由调用方钳制当前 Y。 */
    private fun restoreLineY(height: Int): Int {
        val ratio = PaperKiteApp.instance.preferences.edgeLineYRatio
        if (ratio < 0f) return -1
        val h = screenHeight()
        return ((ratio * h) - height / 2f).toInt().coerceIn(0, h - height)
    }

    /** 触发区贴边时离屏幕边缘保留的小空隙。 */
    private fun edgeGap(): Int = dp(7f)

    /** 触发区内侧边缘的屏幕 x 坐标（面板锚点）。 */
    private fun triggerInnerEdge(): Int = edgeGap() + lineDimensions().triggerW

    /** 细线在触发区内靠屏幕边缘一侧的布局 gravity。 */
    private fun stripGravity(onLeft: Boolean): Int =
        if (onLeft) Gravity.START or Gravity.CENTER_VERTICAL
        else Gravity.END or Gravity.CENTER_VERTICAL

    /** 更新细线尺寸与贴边侧（[scale] 用于长按放大/还原）。 */
    private fun applyStripLayout(onLeft: Boolean, scale: Float = 1f) {
        val strip = lineStrip ?: return
        val d = lineDimensions()
        val w = (d.styleW * scale).toInt()
        val h = (d.styleH * scale).toInt()
        strip.layoutParams = FrameLayout.LayoutParams(w, h, stripGravity(onLeft))
        strip.requestLayout()
        stripOnLeft = onLeft
    }

    private fun defaultTriggerX(width: Int): Int =
        when (PaperKiteApp.instance.preferences.edgeTriggerSide) {
            1 -> edgeGap()
            2 -> screenWidth() - width - edgeGap()
            else -> screenWidth() - width - edgeGap()
        }

    private fun triggerBackground(color: Int): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            alpha = 80
            cornerRadius = dp(6f).toFloat()
        }

    /** 原地更新边栏样式（颜色/尺寸/透明度/贴边），不重新 addView。 */
    private fun restyleLine() {
        val container = lineView ?: return
        val p = lineParams ?: return
        val prefs = PaperKiteApp.instance.preferences
        val d = lineDimensions()
        val styleW = d.styleW
        val triggerW = d.triggerW
        val triggerH = d.triggerH
        val color = prefs.edgeColor
        val opacity = prefs.edgeOpacity.coerceIn(0, 255)

        container.background =
            if (prefs.edgePreview) triggerBackground(color) else null
        lineStrip?.background = GradientDrawable().apply {
            setColor(color)
            cornerRadius = styleW / 2f
            alpha = opacity
        }

        p.width = triggerW
        p.height = triggerH
        p.x = when (prefs.edgeTriggerSide) {
            1 -> edgeGap()
            2 -> screenWidth() - triggerW - edgeGap()
            else -> p.x.coerceIn(edgeGap(), screenWidth() - triggerW - edgeGap())
        }
        p.y = p.y.coerceIn(0, screenHeight() - triggerH)
        lineOnLeft = (p.x + triggerW / 2) < screenWidth() / 2
        applyStripLayout(lineOnLeft)
        try { wm.updateViewLayout(container, p) } catch (_: Exception) {}
        lastLineX = p.x
        prefs.edgeLineX = p.x
        saveLineY(p)
    }

    /** 面板展开时实时更新其尺寸（设置里调面板宽高时同步生效）。 */
    private fun restylePanel() {
        val root = panelView ?: return
        val p = panelParams ?: return
        val prefs = PaperKiteApp.instance.preferences
        val screenW = screenWidth()
        val panelW = dp(prefs.edgePanelWidth.toFloat()).coerceIn(dp(240f), screenW - dp(16f))
        val panelH = dp(prefs.edgePanelHeight.toFloat()).coerceIn(dp(280f), screenHeight() - dp(80f))
        val inner = triggerInnerEdge()
        p.width = panelW
        p.height = panelH
        p.x = if (lineOnLeft) inner else screenW - inner - panelW
        p.y = if (screenW > screenHeight()) (screenHeight() - panelH) / 2 else dp(80f)
        try { wm.updateViewLayout(root, p) } catch (_: Exception) {}
    }

    private fun onLineTouch(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                swipeDir = GESTURE_NONE
                // 新触摸开始：取消上一次单击判定挂起的 Runnable，
                // 避免「先单击再快速拖动」时误触发单击动作。
                singleTapRunnable?.let { handler.removeCallbacks(it) }
                singleTapRunnable = null
                startRawX = event.rawX
                startRawY = event.rawY
                lineParams?.let {
                    startParamX = it.x
                    startParamY = it.y
                }
                longPressRunnable = Runnable { startDrag() }.also {
                    handler.postDelayed(it, Constants.EDGE_LONG_PRESS_MS)
                }
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val p = lineParams ?: return true
                if (dragging) {
                    // 长按拖动：移动触发区（细线靠边跟随），并实时记忆位置
                    p.x = (startParamX + (event.rawX - startRawX).toInt())
                        .coerceIn(edgeGap(), screenWidth() - p.width - edgeGap())
                    p.y = (startParamY + (event.rawY - startRawY).toInt())
                        .coerceIn(0, screenHeight() - p.height)
                    lineOnLeft = (p.x + p.width / 2) < screenWidth() / 2
                    if (stripOnLeft != lineOnLeft) applyStripLayout(lineOnLeft, 1.6f)
                    lastLineX = p.x
                    PaperKiteApp.instance.preferences.edgeLineX = p.x
                    saveLineY(p)
                    lineView?.let { try { wm.updateViewLayout(it, p) } catch (_: Exception) {} }
                } else {
                    val dx = event.rawX - startRawX
                    val dy = event.rawY - startRawY
                    val adx = Math.abs(dx)
                    val ady = Math.abs(dy)
                    // 未长按前若滑动较大，取消长按，判定为滑动手势。
                    // 阈值用系统 touch slop（约 24dp），比硬编码 10dp 更能避免手指抖动误触发。
                    if ((adx > touchSlop || ady > touchSlop) && swipeDir == GESTURE_NONE) {
                        cancelLongPress()
                        if (adx > ady) {
                            // 水平滑动：仅「向内」（朝屏幕中心）才算展开手势
                            val onLeft = (p.x + p.width / 2) < screenWidth() / 2
                            val inward = if (onLeft) dx > 0 else dx < 0
                            swipeDir = if (inward) GESTURE_IN else GESTURE_OUT
                        } else {
                            swipeDir = if (dy < 0) GESTURE_UP else GESTURE_DOWN
                        }
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                cancelLongPress()
                if (dragging) {
                    endDrag()
                } else {
                    when (swipeDir) {
                        GESTURE_IN -> performAction(PaperKiteApp.instance.preferences.actionSwipeIn)
                        GESTURE_UP -> performAction(PaperKiteApp.instance.preferences.actionSwipeUp)
                        GESTURE_DOWN -> performAction(PaperKiteApp.instance.preferences.actionSwipeDown)
                        GESTURE_OUT -> { /* 向外滑动：不动作 */ }
                        GESTURE_NONE -> handleTap()
                    }
                }
                dragging = false
                swipeDir = GESTURE_NONE
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                // 系统取消（下拉通知栏/被其他悬浮窗抢焦点）不应触发单击动作，
                // 否则会误复制/误开应用；这里仅复位手势状态。
                cancelLongPress()
                if (dragging) restoreStrip()
                dragging = false
                swipeDir = GESTURE_NONE
                return true
            }
        }
        return false
    }

    /** 长按触发：进入拖动模式并放大细线作为反馈。 */
    private fun startDrag() {
        dragging = true
        applyStripLayout(lineOnLeft, 1.6f)
    }

    /** 拖动结束：靠近边缘自动吸附，否则自由停靠；保存位置并恢复细线尺寸。 */
    private fun endDrag() {
        val p = lineParams
        if (p != null) {
            if (!snapToEdge(p)) {
                // 自由停靠：记录所在半屏，便于横竖屏切换后保持同侧
                lineOnLeft = (p.x + p.width / 2) < screenWidth() / 2
            }
            PaperKiteApp.instance.preferences.edgeLineX = p.x
            saveLineY(p)
            lineView?.let { try { wm.updateViewLayout(it, p) } catch (_: Exception) {} }
        }
        restoreStrip()
    }

    /**
     * 边缘吸附：[force] 为 true 时按 [lineOnLeft] 强吸附到同侧（横竖屏切换用）；
     * 否则仅在距离左右边缘较近时吸附（拖动结束用）。返回是否吸附。
     */
    private fun snapToEdge(p: WindowManager.LayoutParams, force: Boolean = false): Boolean {
        val sw = screenWidth()
        val leftTarget = edgeGap()
        val rightTarget = sw - p.width - edgeGap()
        val snapDist = dp(48f)
        return when {
            force -> {
                p.x = if (lineOnLeft) leftTarget else rightTarget
                true
            }
            Math.abs(p.x - leftTarget) < snapDist -> {
                p.x = leftTarget
                lineOnLeft = true
                true
            }
            Math.abs(p.x - rightTarget) < snapDist -> {
                p.x = rightTarget
                lineOnLeft = false
                true
            }
            else -> false
        }
    }

    private fun restoreStrip() {
        applyStripLayout(lineOnLeft, 1f)
    }

    private fun cancelLongPress() {
        longPressRunnable?.let { handler.removeCallbacks(it) }
        longPressRunnable = null
    }

    private fun handleTap() {
        val now = System.currentTimeMillis()
        if (now - lastTapTime < Constants.DOUBLE_TAP_MS) {
            singleTapRunnable?.let { handler.removeCallbacks(it) }
            singleTapRunnable = null
            lastTapTime = 0L
            performAction(PaperKiteApp.instance.preferences.actionDoubleTap)
        } else {
            lastTapTime = now
            singleTapRunnable?.let { handler.removeCallbacks(it) }
            singleTapRunnable = Runnable {
                singleTapRunnable = null
                performAction(PaperKiteApp.instance.preferences.actionSingleTap)
            }.also { handler.postDelayed(it, Constants.DOUBLE_TAP_MS) }
        }
    }

    private fun performAction(action: Int) {
        when (action) {
            Constants.EDGE_ACTION_TOGGLE -> togglePanel()
            Constants.EDGE_ACTION_COPY_LATEST -> copyLatest()
            Constants.EDGE_ACTION_OPEN_APP -> openApp()
            else -> { /* 无动作 */ }
        }
    }

    private fun openApp() {
        try {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (_: Exception) {
        }
    }

    private fun copyLatest() {
        scope.launch {
            val latest = withContext(Dispatchers.IO) {
                try { PaperKiteApp.instance.clipRepository.getLatestActiveRecord() }
                catch (_: Exception) { null }
            }
            if (latest == null) {
                Toast.makeText(applicationContext, getString(R.string.edge_no_record), Toast.LENGTH_SHORT).show()
            } else {
                ClipboardUtils.copyFromHistory(applicationContext, latest.content, "text")
                Toast.makeText(applicationContext, getString(R.string.copied), Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun removeLine() {
        lineView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        lineView = null
        lineParams = null
        lineStrip = null
    }

    // ── 面板 ─────────────────────────────────────────────────────────────

    private fun togglePanel() {
        if (panelView != null) collapse() else expand()
    }

    private fun expand() {
        // 防竞态：加载期间重复点击会开两个面板；用 expanding 锁存，
        // 加载完成后再判 panelView 是否仍为空，避免面板已被收起时又弹出来。
        if (expanding || panelView != null) return
        expanding = true
        scope.launch {
            try {
                // 多取一条探测是否还有更多，配合滚动到底部继续加载，让面板能查看全部记录
                val fetched = withContext(Dispatchers.IO) {
                    try {
                        PaperKiteApp.instance.clipRepository.getActiveRecordsPaged(Constants.EDGE_RECENT_LIMIT + 1, 0)
                    } catch (e: Exception) {
                        AppLogger.e(TAG, "load records failed", e)
                        emptyList()
                    }
                }
                val records = fetched.take(Constants.EDGE_RECENT_LIMIT)
                panelHasMore = fetched.size > Constants.EDGE_RECENT_LIMIT
                val tags = withContext(Dispatchers.IO) {
                    try { PaperKiteApp.instance.tagRepository.getAllTags() } catch (_: Exception) { emptyList() }
                }
                val map = if (records.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
                    try {
                        PaperKiteApp.instance.tagRepository.batchGetRecordTags(records.map { it.id })
                    } catch (_: Exception) {
                        emptyMap()
                    }
                }
                if (panelView == null) buildPanel(records, tags, map, lineOnLeft)
            } finally {
                expanding = false
            }
        }
    }

    /** 面板列表滚动到底部时继续加载更多记录，直到取完，让悬浮窗能查看全部剪贴板内容。 */
    private fun loadMorePanel() {
        if (panelLoadingMore || !panelHasMore || panelView == null) return
        panelLoadingMore = true
        scope.launch {
            try {
                val fetched = withContext(Dispatchers.IO) {
                    try {
                        PaperKiteApp.instance.clipRepository.getActiveRecordsPaged(
                            Constants.EDGE_RECENT_LIMIT + 1, panelRecords.size
                        )
                    } catch (_: Exception) { emptyList() }
                }
                if (fetched.isEmpty()) {
                    panelHasMore = false
                    return@launch
                }
                val rows = fetched.take(Constants.EDGE_RECENT_LIMIT)
                panelHasMore = fetched.size > Constants.EDGE_RECENT_LIMIT
                val newIds = rows.map { it.id }
                val tagMap = withContext(Dispatchers.IO) {
                    try { PaperKiteApp.instance.tagRepository.batchGetRecordTags(newIds) }
                    catch (_: Exception) { emptyMap() }
                }
                panelRecords = panelRecords + rows
                recordTagMap = recordTagMap + tagMap
                appendFilteredRows(rows)
            } finally {
                panelLoadingMore = false
            }
        }
    }

    /** 追加新加载且符合当前筛选的记录到列表末尾，避免整表重绘导致滚动位置跳回顶部。 */
    private fun appendFilteredRows(rows: List<ClipRecord>) {
        val list = panelList ?: return
        if (listShowingEmpty) {
            list.removeAllViews()
            listShowingEmpty = false
        }
        for (r in rows) {
            val matchTag = currentTagId == null ||
                recordTagMap[r.id]?.any { it.id == currentTagId } == true
            val matchQuery = currentQuery.isBlank() ||
                r.content.contains(currentQuery, ignoreCase = true) ||
                r.preview.contains(currentQuery, ignoreCase = true)
            if (!matchTag || !matchQuery) continue
            list.addView(buildItem(r, currentQuery))
            list.addView(View(this).apply {
                setBackgroundColor(colorDivider)
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
            })
        }
    }

    private fun buildPanel(
        records: List<ClipRecord>,
        tags: List<Tag>,
        recordTags: Map<Long, List<Tag>>,
        fromLeft: Boolean
    ) {
        panelRecords = records
        panelTags = tags
        recordTagMap = recordTags
        currentTagId = null
        val screenW = screenWidth()
        val prefs = PaperKiteApp.instance.preferences
        val panelW = dp(prefs.edgePanelWidth.toFloat()).coerceIn(dp(240f), screenW - dp(16f))
        val panelH = dp(prefs.edgePanelHeight.toFloat()).coerceIn(dp(280f), screenHeight() - dp(80f))

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colorCardBg)
                cornerRadius = dp(14f).toFloat()
            }
            setPadding(dp(12f), dp(6f), dp(12f), dp(12f))
        }

        // 标题栏（可拖动）
        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))
        }
        val grip = TextView(this).apply {
            text = "≡"
            textSize = 18f
            setTextColor(colorTextHint)
            setPadding(0, 0, dp(8f), 0)
        }
        val title = TextView(this).apply {
            text = getString(R.string.edge_panel_title)
            textSize = 15f
            setTextColor(colorTextPrimary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val close = TextView(this).apply {
            text = "×"
            textSize = 22f
            setTextColor(colorTextSecondary)
            setPadding(dp(12f), 0, 0, 0)
            setOnClickListener { collapse() }
        }
        titleRow.addView(grip)
        titleRow.addView(title)
        titleRow.addView(close)
        root.addView(titleRow)

        // 分组栏：全部 + 各分组
        val tabScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }
        val tabRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 0, 0, dp(4f))
        }
        tabScroll.addView(tabRow)
        root.addView(tabScroll)
        renderTabs(tabRow)

        // 搜索框
        val search = EditText(this).apply {
            hint = getString(R.string.search_hint)
            textSize = 14f
            setSingleLine(true)
            setTextColor(colorTextPrimary)
            setHintTextColor(colorTextHint)
            setPadding(dp(10f), 0, dp(10f), 0)
            background = GradientDrawable().apply {
                setColor(colorBgPrimary)
                cornerRadius = dp(8f).toFloat()
            }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(40f)
            ).apply {
                topMargin = dp(4f)
                bottomMargin = dp(4f)
            }
        }
        root.addView(search)

        root.addView(View(this).apply {
            setBackgroundColor(colorDivider)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
        })

        // 列表
        val scroll = ScrollView(this)
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(list)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        scroll.setOnScrollChangeListener { _, _, scrollY, _, oldScrollY ->
            // 下滑到底部附近时继续加载更多，让列表能滚动查看全部内容
            if (scrollY > oldScrollY && panelHasMore && !panelLoadingMore) {
                val child = scroll.getChildAt(0)
                if (child != null && scrollY + scroll.height >= child.height - dp(40f)) {
                    loadMorePanel()
                }
            }
        }

        // 底部：左右两个角落拉伸手柄 + 中间上滑关闭手柄
        val footer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val leftHandle = TextView(this).apply {
            text = "◤"
            textSize = 18f
            setTextColor(colorTextHint)
            setPadding(0, dp(4f), dp(12f), 0)
            setOnTouchListener { _, event -> onResizeDrag(event, true) }
        }
        val closeHandle = TextView(this).apply {
            text = "▬"
            textSize = 16f
            setTextColor(colorTextHint)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            setOnTouchListener { _, event -> onCloseDrag(event) }
        }
        val rightHandle = TextView(this).apply {
            text = "◢"
            textSize = 18f
            setTextColor(colorTextHint)
            setPadding(dp(12f), dp(4f), 0, 0)
            setOnTouchListener { _, event -> onResizeDrag(event, false) }
        }
        footer.addView(leftHandle)
        footer.addView(closeHandle)
        footer.addView(rightHandle)
        root.addView(footer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val layoutType = overlayType()
        // 面板从细线内侧滑出：细线在左→面板在右，细线在右→面板在左
        val inner = triggerInnerEdge()
        val targetX = if (fromLeft) inner else screenW - inner - panelW
        val startX = if (fromLeft) -panelW else screenW
        val params = WindowManager.LayoutParams(
            panelW,
            panelH,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = startX
            // 横屏时垂直居中，竖屏从顶部 80dp 起
            y = if (screenW > screenHeight()) (screenHeight() - panelH) / 2 else dp(80f)
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

        try {
            wm.addView(root, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "addView panel failed", e)
            showLine()
            return
        }
        panelView = root
        panelParams = params
        panelList = list
        currentQuery = ""

        renderList(list, "")

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                renderList(list, s?.toString() ?: "")
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        titleRow.setOnTouchListener { _, event -> onPanelDrag(event) }

        // 从细线所在侧滑入（简单流畅）
        root.alpha = 0f
        panelAnimator?.cancel()
        panelAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 180
            interpolator = DecelerateInterpolator()
            addUpdateListener { va ->
                params.x = va.animatedValue as Int
                panelView?.let { try { wm.updateViewLayout(it, params) } catch (_: Exception) {} }
            }
        }
        panelAnimator?.start()
        root.animate().alpha(1f).setDuration(150).start()
    }

    private fun onPanelDrag(event: MotionEvent): Boolean {
        val p = panelParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = event.rawX
                startRawY = event.rawY
                startParamX = p.x
                startParamY = p.y
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val newX = startParamX + (event.rawX - startRawX).toInt()
                val newY = startParamY + (event.rawY - startRawY).toInt()
                // 钳制在屏幕内，避免面板被拖出边界后无法再抓住
                p.x = newX.coerceIn(0, screenWidth() - p.width)
                p.y = newY.coerceIn(0, screenHeight() - p.height)
                panelView?.let { try { wm.updateViewLayout(it, p) } catch (_: Exception) {} }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    private fun renderList(list: LinearLayout, query: String) {
        currentQuery = query
        list.removeAllViews()
        val filtered = panelRecords.filter { r ->
            val matchTag = currentTagId == null ||
                recordTagMap[r.id]?.any { it.id == currentTagId } == true
            val matchQuery = query.isBlank() ||
                r.content.contains(query, ignoreCase = true) ||
                r.preview.contains(query, ignoreCase = true)
            matchTag && matchQuery
        }
        if (filtered.isEmpty()) {
            listShowingEmpty = true
            list.addView(TextView(this).apply {
                text = if (query.isBlank()) getString(R.string.edge_no_record) else getString(R.string.edge_no_match)
                textSize = 13f
                setTextColor(colorTextSecondary)
                setPadding(dp(4f), dp(16f), dp(4f), dp(16f))
            })
        } else {
            listShowingEmpty = false
            filtered.forEach { r ->
                list.addView(buildItem(r, query))
                list.addView(View(this).apply {
                    setBackgroundColor(colorDivider)
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(1f))
                })
            }
        }
    }

    private fun renderTabs(tabRow: LinearLayout) {
        tabRow.removeAllViews()
        val tabs: List<Pair<Long?, String>> =
            listOf(null to getString(R.string.all)) + panelTags.map { it.id to it.name }
        for ((id, name) in tabs) {
            val selected = currentTagId == id
            tabRow.addView(TextView(this).apply {
                text = name
                textSize = 13f
                setTextColor(if (selected) 0xFFFFFFFF.toInt() else colorTextSecondary)
                setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
                background = GradientDrawable().apply {
                    setColor(if (selected) colorAccent else colorDivider)
                    cornerRadius = dp(14f).toFloat()
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = dp(8f) }
                setOnClickListener {
                    currentTagId = id
                    renderTabs(tabRow)
                    panelList?.let { renderList(it, currentQuery) }
                }
            })
        }
    }

    private fun buildItem(record: com.starrynight.paperkite.data.db.entity.ClipRecord, query: String): View {
        // 与首页一致：首行加粗标题 + 灰色内容预览；置顶/收藏角标在最上方
        val title = record.displayTitle()

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(6f), dp(8f), dp(6f), dp(8f))
            setOnClickListener { copyAndCollapse(record.content) }
            setOnLongClickListener {
                showItemMenu(record, this)
                true
            }
        }

        val badgesRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (record.isPinned) badgesRow.addView(badge(getString(R.string.pin), R.color.accent))
        if (record.isFavorite) badgesRow.addView(badge(getString(R.string.favorite), R.color.star_color))
        if (badgesRow.childCount > 0) container.addView(badgesRow)

        if (!title.isNullOrBlank()) {
            container.addView(TextView(this).apply {
                text = highlight(title, query)
                textSize = 14f
                setTypeface(null, android.graphics.Typeface.BOLD)
                setTextColor(colorTextPrimary)
                setSingleLine(true)
                ellipsize = android.text.TextUtils.TruncateAt.END
            })
        }

        val display = record.preview.ifBlank { record.content.take(50) }
        container.addView(TextView(this).apply {
            text = highlight(display, query)
            textSize = if (title.isNullOrBlank()) 14f else 12f
            setTextColor(if (title.isNullOrBlank()) colorTextPrimary else colorTextSecondary)
            setSingleLine(true)
            ellipsize = android.text.TextUtils.TruncateAt.END
        })
        return container
    }

    private fun badge(text: String, colorRes: Int): TextView =
        TextView(this).apply {
            this.text = text
            textSize = 10f
            setTextColor(0xFFFFFFFF.toInt())
            setBackgroundColor(ContextCompat.getColor(this@FloatingEdgeService, colorRes))
            setPadding(dp(6f), dp(1f), dp(6f), dp(1f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(6f) }
        }

    /** 在文本中高亮所有匹配 [query] 的片段。 */
    private fun highlight(text: String, query: String): CharSequence {
        if (query.isBlank()) return text
        val spannable = SpannableString(text)
        var start = 0
        while (true) {
            val idx = text.indexOf(query, start, ignoreCase = true)
            if (idx < 0) break
            spannable.setSpan(
                ForegroundColorSpan(colorAccent),
                idx, idx + query.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            start = idx + query.length
        }
        return spannable
    }

    // ── 长按菜单 ─────────────────────────────────────────────────────────

    private fun showItemMenu(record: com.starrynight.paperkite.data.db.entity.ClipRecord, anchor: View) {
        val menuContent = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(4f), 0, dp(4f))
        }
        val menuRoot = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            background = GradientDrawable().apply {
                setColor(colorCardBg)
                cornerRadius = dp(10f).toFloat()
            }
            addView(menuContent)
        }

        var popup: PopupWindow? = null

        fun addOption(label: String, action: () -> Unit) {
            menuContent.addView(TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(colorTextPrimary)
                setPadding(dp(22f), dp(13f), dp(22f), dp(13f))
                setOnClickListener {
                    action()
                    popup?.dismiss()
                }
            })
        }

        addOption(getString(R.string.copy)) { copyAndCollapse(record.content) }
        addOption(getString(R.string.group)) { showTagPicker(record, anchor) }
        addOption(getString(R.string.edit)) { showEditOverlay(record) }
        addOption(getString(R.string.word_pick)) {
            if (record.content.length > WordSegmentUtils.MAX_TOKENIZE_LENGTH) {
                Toast.makeText(this, getString(R.string.text_too_long), Toast.LENGTH_SHORT).show()
            } else {
                showWordPickerOverlay(record.content)
            }
        }
        addOption(if (record.isFavorite) getString(R.string.unfavorite) else getString(R.string.favorite)) { toggleFavorite(record) }
        addOption(if (record.isPinned) getString(R.string.unpinned) else getString(R.string.pin)) { togglePin(record) }
        addOption(getString(R.string.delete)) { deleteRecord(record) }

        // 测量内容尺寸，高度限制在屏幕可用范围内，超出可滚动（横屏也能选到全部）
        menuContent.measure(
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        )
        val contentW = menuContent.measuredWidth
        val contentH = menuContent.measuredHeight
        val popupH = contentH.coerceAtMost(screenHeight() - dp(16f))

        popup = PopupWindow(menuRoot, contentW, popupH, true).apply {
            isOutsideTouchable = true
            elevation = dp(10f).toFloat()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                setWindowLayoutType(overlayType())
            }
        }
        dismissActivePopup()
        activePopup = popup

        // 居中显示，横竖屏都不会被裁剪（showAsDropDown 在横屏易溢出）
        try {
            popup?.showAtLocation(panelView, Gravity.CENTER, 0, 0)
        } catch (_: Exception) {
        }
    }

    private fun toggleFavorite(record: com.starrynight.paperkite.data.db.entity.ClipRecord) {
        val repo = PaperKiteApp.instance.clipRepository
        scope.launch {
            withContext(Dispatchers.IO) { repo.toggleFavorite(record.id, !record.isFavorite) }
            Toast.makeText(
                applicationContext,
                if (!record.isFavorite) getString(R.string.favorited) else getString(R.string.unfavorited),
                Toast.LENGTH_SHORT
            ).show()
            reloadPanelRecords()
        }
    }

    private fun togglePin(record: com.starrynight.paperkite.data.db.entity.ClipRecord) {
        val repo = PaperKiteApp.instance.clipRepository
        scope.launch {
            withContext(Dispatchers.IO) { repo.togglePin(record.id, !record.isPinned) }
            Toast.makeText(
                applicationContext,
                if (!record.isPinned) getString(R.string.pinned) else getString(R.string.unpinned),
                Toast.LENGTH_SHORT
            ).show()
            reloadPanelRecords()
        }
    }

    private fun deleteRecord(record: com.starrynight.paperkite.data.db.entity.ClipRecord) {
        val repo = PaperKiteApp.instance.clipRepository
        scope.launch {
            withContext(Dispatchers.IO) { repo.softDelete(record.id) }
            panelRecords = panelRecords.filter { it.id != record.id }
            val list = panelList
            if (list != null) renderList(list, currentQuery)
            Toast.makeText(applicationContext, getString(R.string.moved_to_trash), Toast.LENGTH_SHORT).show()
        }
    }

    // ── 分词弹窗（悬浮 overlay）────────────────────────────────────────────

    private fun showWordPickerOverlay(sourceText: String) {
        removeWordPicker()
        val tokens = WordSegmentUtils.tokenizeWords(sourceText).toMutableList()
        val selectedIndices = mutableSetOf<Int>()

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colorCardBg)
                cornerRadius = dp(14f).toFloat()
            }
            setPadding(dp(12f), dp(6f), dp(12f), dp(12f))
        }

        val scrollView = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
            setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
        }
        val flexbox = FlexboxLayout(this).apply {
            flexDirection = com.google.android.flexbox.FlexDirection.ROW
            flexWrap = com.google.android.flexbox.FlexWrap.WRAP
            alignItems = com.google.android.flexbox.AlignItems.CENTER
        }
        scrollView.addView(flexbox)

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(6f), 0, dp(6f))
        }
        titleRow.addView(TextView(this).apply {
            text = getString(R.string.word_pick)
            textSize = 15f
            setTextColor(colorTextPrimary)
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        titleRow.addView(TextView(this).apply {
            text = getString(R.string.word_picker_by_char)
            textSize = 13f
            setTextColor(colorTextSecondary)
            setPadding(0, 0, dp(6f), 0)
        })
        val charSwitch = Switch(this).apply { isChecked = false }
        titleRow.addView(charSwitch)
        titleRow.addView(TextView(this).apply {
            text = "×"
            textSize = 22f
            setTextColor(colorTextSecondary)
            setPadding(dp(12f), 0, 0, 0)
            setOnClickListener { removeWordPicker() }
        })
        root.addView(titleRow)
        root.addView(scrollView)

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(dp(4f), dp(10f), dp(4f), dp(4f))
        }
        fun bottomBtn(label: String, accent: Boolean, action: () -> Unit): TextView {
            return TextView(this).apply {
                text = label
                textSize = 15f
                gravity = Gravity.CENTER
                setTextColor(if (accent) 0xFFFFFFFF.toInt() else colorAccent)
                background = GradientDrawable().apply {
                    if (accent) setColor(colorAccent) else setColor(colorDivider)
                    cornerRadius = dp(18f).toFloat()
                }
                setPadding(dp(20f), dp(10f), dp(20f), dp(10f))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(4f); marginEnd = dp(4f)
                }
                setOnClickListener { action() }
            }
        }
        bottomBar.addView(bottomBtn(getString(R.string.select_all), false) {
            selectedIndices.clear()
            selectedIndices.addAll(tokens.indices)
            rebuildTokenChips(flexbox, tokens, selectedIndices)
        })
        bottomBar.addView(bottomBtn(getString(R.string.word_picker_clear), false) {
            selectedIndices.clear()
            rebuildTokenChips(flexbox, tokens, selectedIndices)
        })
        bottomBar.addView(bottomBtn(getString(R.string.copy), true) {
            val selectedText = tokens.filterIndexed { i, _ -> i in selectedIndices }.joinToString("")
            if (selectedText.isNotEmpty()) {
                ClipboardUtils.copy(applicationContext, selectedText, "word_pick")
                Toast.makeText(applicationContext, getString(R.string.word_picker_copied), Toast.LENGTH_SHORT).show()
                removeWordPicker()
            }
        })
        root.addView(bottomBar)

        charSwitch.setOnCheckedChangeListener { _, checked ->
            val newTokens = if (checked) WordSegmentUtils.tokenizeByChar(sourceText)
            else WordSegmentUtils.tokenizeWords(sourceText)
            tokens.clear()
            tokens.addAll(newTokens)
            selectedIndices.clear()
            rebuildTokenChips(flexbox, tokens, selectedIndices)
        }

        rebuildTokenChips(flexbox, tokens, selectedIndices)

        val screenW = screenWidth()
        val screenH = screenHeight()
        val pw = dp(340f).coerceAtMost(screenW - dp(24f))
        val ph = (screenH * 0.62f).toInt().coerceAtLeast(dp(300f))
        val params = WindowManager.LayoutParams(
            pw, ph,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }
        try {
            wm.addView(root, params)
        } catch (e: Exception) {
            AppLogger.e(TAG, "addView wordpicker failed", e)
            return
        }
        wordPickerView = root
        wordPickerParams = params
    }

    private fun rebuildTokenChips(flexbox: FlexboxLayout, tokens: List<String>, selectedIndices: MutableSet<Int>) {
        flexbox.removeAllViews()
        for ((index, token) in tokens.withIndex()) {
            val selected = index in selectedIndices
            val chip = TextView(this).apply {
                text = token
                textSize = 15f
                setTextColor(if (selected) 0xFFFFFFFF.toInt() else colorTextPrimary)
                background = GradientDrawable().apply {
                    setColor(if (selected) colorAccent else colorDivider)
                    cornerRadius = dp(16f).toFloat()
                }
                setPadding(dp(14f), dp(7f), dp(14f), dp(7f))
                layoutParams = FlexboxLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(dp(3f), dp(5f), dp(3f), dp(5f)) }
                setOnClickListener {
                    if (selected) selectedIndices.remove(index) else selectedIndices.add(index)
                    rebuildTokenChips(flexbox, tokens, selectedIndices)
                }
            }
            flexbox.addView(chip)
        }
    }

    private fun removeWordPicker() {
        wordPickerView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        wordPickerView = null
        wordPickerParams = null
    }

    private fun showEditOverlay(record: ClipRecord) {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(colorCardBg)
                cornerRadius = dp(14f).toFloat()
            }
            setPadding(dp(16f), dp(16f), dp(16f), dp(12f))
        }
        root.addView(TextView(this).apply {
            text = getString(R.string.edit_text)
            textSize = 15f
            setTextColor(colorTextPrimary)
            setPadding(0, 0, 0, dp(8f))
        })
        val edit = EditText(this).apply {
            setText(record.content)
            textSize = 15f
            setTextColor(colorTextPrimary)
            gravity = Gravity.TOP
            minLines = 4
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            background = GradientDrawable().apply {
                setColor(colorBgPrimary)
                cornerRadius = dp(8f).toFloat()
            }
        }
        root.addView(edit)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.END
            setPadding(0, dp(10f), 0, 0)
        }
        root.addView(btnRow)

        val popup = PopupWindow(
            root,
            dp(300f),
            WindowManager.LayoutParams.WRAP_CONTENT,
            true
        ).apply {
            isOutsideTouchable = true
            elevation = dp(10f).toFloat()
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) setWindowLayoutType(overlayType())
        }
        dismissActivePopup()
        activePopup = popup

        fun addBtn(label: String, accent: Boolean, action: () -> Unit) {
            btnRow.addView(TextView(this).apply {
                text = label
                textSize = 14f
                setTextColor(if (accent) colorAccent else colorTextSecondary)
                setPadding(dp(16f), dp(6f), dp(4f), dp(6f))
                setOnClickListener { action() }
            })
        }

        addBtn(getString(R.string.cancel), false) { popup.dismiss() }
        addBtn(getString(R.string.save), true) {
            val text = edit.text.toString()
            scope.launch {
                withContext(Dispatchers.IO) {
                    PaperKiteApp.instance.clipRepository.updateContent(record.id, text)
                }
                Toast.makeText(applicationContext, getString(R.string.saved), Toast.LENGTH_SHORT).show()
                reloadPanelRecords()
            }
            popup.dismiss()
        }

        try {
            popup.showAtLocation(panelView, Gravity.CENTER, 0, 0)
        } catch (_: Exception) {
        }
        edit.post {
            edit.requestFocus()
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.showSoftInput(edit, InputMethodManager.SHOW_IMPLICIT)
        }
    }

    private fun reloadPanelRecords() {
        scope.launch {
            val fetched = withContext(Dispatchers.IO) {
                try { PaperKiteApp.instance.clipRepository.getActiveRecordsPaged(Constants.EDGE_RECENT_LIMIT + 1, 0) }
                catch (_: Exception) { emptyList() }
            }
            val records = fetched.take(Constants.EDGE_RECENT_LIMIT)
            panelHasMore = fetched.size > Constants.EDGE_RECENT_LIMIT
            panelRecords = records
            val map = if (records.isEmpty()) emptyMap() else withContext(Dispatchers.IO) {
                try { PaperKiteApp.instance.tagRepository.batchGetRecordTags(records.map { it.id }) }
                catch (_: Exception) { emptyMap() }
            }
            recordTagMap = map
            panelList?.let { renderList(it, currentQuery) }
        }
    }

    private fun showTagPicker(record: com.starrynight.paperkite.data.db.entity.ClipRecord, anchor: View) {
        val tagRepo = PaperKiteApp.instance.tagRepository
        scope.launch {
            val tags = withContext(Dispatchers.IO) { tagRepo.getAllTags() }
            val recordTags = withContext(Dispatchers.IO) { tagRepo.getRecordTags(record.id) }
            val selected = recordTags.map { it.id }.toMutableSet()
            val ctx = this@FloatingEdgeService

            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    setColor(colorCardBg)
                    cornerRadius = dp(10f).toFloat()
                }
                setPadding(0, dp(4f), 0, dp(4f))
            }

            val popup = PopupWindow(
                root,
                dp(260f),
                WindowManager.LayoutParams.WRAP_CONTENT,
                true
            ).apply {
                isOutsideTouchable = true
                elevation = dp(10f).toFloat()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) setWindowLayoutType(overlayType())
            }
            dismissActivePopup()
            activePopup = popup

            root.addView(TextView(ctx).apply {
                text = getString(R.string.select_group)
                textSize = 16f
                setTextColor(colorTextPrimary)
                setPadding(dp(20f), dp(12f), dp(20f), dp(4f))
            })

            if (tags.isEmpty()) {
                root.addView(TextView(ctx).apply {
                    text = getString(R.string.no_groups)
                    textSize = 13f
                    setTextColor(colorTextSecondary)
                    setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
                })
            } else {
                for (tag in tags) {
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(8f), 0, dp(8f), 0)
                        setOnClickListener {
                            val was = tag.id in selected
                            if (was) selected.remove(tag.id) else selected.add(tag.id)
                            (getChildAt(0) as? CheckBox)?.isChecked = !was
                        }
                    }
                    row.addView(CheckBox(ctx).apply {
                        isChecked = tag.id in selected
                        isClickable = false
                        isFocusable = false
                    })
                    row.addView(TextView(ctx).apply {
                        text = tag.name
                        textSize = 15f
                        setTextColor(colorTextPrimary)
                        setPadding(dp(8f), dp(12f), dp(24f), dp(12f))
                    })
                    root.addView(row)
                }
            }

            root.addView(TextView(ctx).apply {
                text = getString(R.string.done)
                textSize = 14f
                setTextColor(0xFFFFFFFF.toInt())
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    setColor(colorAccent)
                    cornerRadius = dp(6f).toFloat()
                }
                setPadding(dp(16f), dp(10f), dp(16f), dp(10f))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    setMargins(dp(16f), dp(8f), dp(16f), dp(8f))
                }
                setOnClickListener {
                    scope.launch {
                        withContext(Dispatchers.IO) { tagRepo.setRecordTags(record.id, selected.toList()) }
                        Toast.makeText(applicationContext, getString(R.string.groups_updated), Toast.LENGTH_SHORT).show()
                        reloadPanelRecords()
                    }
                    popup.dismiss()
                }
            })

            try {
                popup.showAtLocation(anchor, Gravity.CENTER, 0, 0)
            } catch (_: Exception) {
            }
        }
    }

    // ── 角落拉伸手柄 ─────────────────────────────────────────────────────

    private fun onResizeDrag(event: MotionEvent, isLeft: Boolean): Boolean {
        val p = panelParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawX = event.rawX
                startRawY = event.rawY
                startParamX = p.x
                startParamY = p.y
                startParamW = p.width
                startParamH = p.height
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val dw = (event.rawX - startRawX).toInt()
                val dh = (event.rawY - startRawY).toInt()
                val minW = dp(240f)
                val maxW = screenWidth() - dp(16f)
                val minH = dp(280f)
                val maxH = screenHeight() - dp(80f)
                p.height = (startParamH + dh).coerceIn(minH, maxH)
                if (isLeft) {
                    // 左下角：右边沿固定，左移变宽
                    val rightEdge = startParamX + startParamW
                    val newW = (startParamW - dw).coerceIn(minW, maxW)
                    p.width = newW
                    p.x = (rightEdge - newW).coerceIn(0, screenWidth() - newW)
                } else {
                    p.width = (startParamW + dw).coerceIn(minW, maxW)
                }
                panelView?.let { try { wm.updateViewLayout(it, p) } catch (_: Exception) {} }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> return true
        }
        return false
    }

    /** 底部中间手柄：上滑关闭面板。 */
    private fun onCloseDrag(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val dy = event.rawY - startRawY
                if (dy < -dp(Constants.EDGE_CLOSE_DRAG_DP.toFloat())) collapse()
                return true
            }
        }
        return false
    }

    private fun copyAndCollapse(text: String) {
        ClipboardUtils.copyFromHistory(this, text, "text")
        collapse()
        Toast.makeText(applicationContext, getString(R.string.copied), Toast.LENGTH_SHORT).show()
    }

    private fun collapse() {
        val root = panelView
        val p = panelParams
        if (root == null || p == null) {
            removePanel()
            showLine()
            return
        }
        // 向面板中心缩小淡出退出
        panelAnimator?.cancel()
        root.pivotX = root.width / 2f
        root.pivotY = root.height / 2f
        root.animate()
            .scaleX(0.6f)
            .scaleY(0.6f)
            .alpha(0f)
            .setDuration(160)
            .setInterpolator(AccelerateInterpolator())
            .setListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    // 先置为不可见，再移除，避免动画结束到 removeView 之间闪现一帧原始面板
                    root.visibility = View.INVISIBLE
                    removePanel()
                    showLine()
                }
            })
            .start()
    }

    private fun dismissActivePopup() {
        activePopup?.dismiss()
        activePopup = null
    }

    private fun removePanel() {
        panelAnimator?.cancel()
        panelAnimator = null
        dismissActivePopup()
        panelView?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        panelView = null
        panelParams = null
        panelList = null
        panelHasMore = false
        panelLoadingMore = false
        listShowingEmpty = false
    }

    // ── 工具 ─────────────────────────────────────────────────────────────

    private fun dp(value: Float): Int = (value * resources.displayMetrics.density).toInt()

    @Suppress("DEPRECATION")
    private fun screenWidth(): Int {
        val m = android.util.DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return m.widthPixels
    }

    @Suppress("DEPRECATION")
    private fun screenHeight(): Int {
        val m = android.util.DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(m)
        return m.heightPixels
    }

    private fun canDrawOverlays(): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Settings.canDrawOverlays(this)
        } else {
            true
        }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                Constants.NOTIFICATION_CHANNEL_EDGE_ID, getString(R.string.notification_channel_edge_name), NotificationManager.IMPORTANCE_LOW
            ).apply { setShowBadge(false) }
            val nm = getSystemService(NotificationManager::class.java)
            nm?.createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): android.app.Notification {
        val tapIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, Constants.NOTIFICATION_CHANNEL_EDGE_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.edge_running))
            .setContentText(getString(R.string.edge_running_desc))
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(tapIntent)
            .build()
    }
}
