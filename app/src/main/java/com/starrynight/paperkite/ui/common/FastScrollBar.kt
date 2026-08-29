package com.starrynight.paperkite.ui.common

import android.content.Context
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.starrynight.paperkite.R
import kotlin.math.roundToInt

/**
 * 常驻显示的右侧快速拖动条。
 *
 * 系统自带 fast scroll thumb 只在滚动过程中短暂显示、松手后淡出，用户期望长文本展开时
 * 右侧始终有一个可见、可拖动的滑块，因此这里自绘一个常驻 thumb：
 * - 列表可滚动时始终绘制（不可滚动时自动隐藏）；
 * - 按下 / 拖动时按「像素滚动距离」比例 scrollBy，可缓慢拖过整段内容（含超长展开条目内部）。
 *
 * 关键点：滑块位置与拖动按**像素**计算，而不是 RecyclerView 的
 * `computeVerticalScrollRange/Offset/Extent`。后者默认按当前可见项的平均高度估算，
 * 长文本展开后单条高度远超其他条目，平均值随滚动剧烈变化，会导致滑块跳动、拖到底只到一半。
 * 这里改为边滚动边记录每条目的实测高度，用「已知高度之和 + 未知条目取中位数补齐」得到
 * 接近真实的内容总高，从而精确映射滑块位置与拖动目标。
 */
class FastScrollBar @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private var recyclerView: RecyclerView? = null

    /** 拖动松手（ACTION_UP/CANCEL）时回调，参数为「拇指是否已拖到条底」。
     *  宿主可用它做触底加载等收尾逻辑：scrollBy 是程序化滚动、不触发 onScrollStateChanged，
     *  且滑块行程按实测/估算高度计算，条底未必恰好等于列表真实底部，故用「拖到底」意图而非
     *  canScrollVertically 来判定。 */
    var onDragEnd: ((atBottom: Boolean) -> Unit)? = null

    private val thumbDrawable: Drawable? =
        ContextCompat.getDrawable(context, R.drawable.fastscroll_thumb)

    private val thumbWidthPx: Int
    private val thumbHeightPx: Int

    /** 已测得的各条目高度（adapter position -> 像素高），随滚动/布局持续更新。 */
    private val itemHeights = HashMap<Int, Int>()

    init {
        val density = resources.displayMetrics.density
        thumbWidthPx = (20 * density).roundToInt()
        thumbHeightPx = (48 * density).roundToInt()
    }

    private val scrollListener = object : RecyclerView.OnScrollListener() {
        override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
            recordVisibleHeights()
            invalidate()
        }
    }

    private val layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
        recordVisibleHeights()
        invalidate()
    }

    fun attachTo(recyclerView: RecyclerView) {
        this.recyclerView = recyclerView
        recyclerView.addOnScrollListener(scrollListener)
        // 布局变化（如展开长文本、切视图模式）后刷新高度缓存，避免总高停留在旧值。
        recyclerView.addOnLayoutChangeListener(layoutListener)
        recyclerView.post {
            recordVisibleHeights()
            invalidate()
        }
    }

    /** 记录当前所有可见子项的实测高度（覆盖旧值，展开/收起后的高度变化也会被更新）。 */
    private fun recordVisibleHeights() {
        val rv = recyclerView ?: return
        for (i in 0 until rv.childCount) {
            val child = rv.getChildAt(i)
            val pos = rv.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION) continue
            val h = child.measuredHeight.takeIf { it > 0 } ?: child.height
            if (h > 0) itemHeights[pos] = h
        }
    }

    /** 未知条目的代表性高度。
     *  展开的超长条目高度远超视口，属离群值；若把它也纳入中位数，未知条目会被按
     *  展开高度补齐，导致内容总高虚高、滑块比例失真（拖一点就到底）。这里剔除
     *  「高度 >= 视口」的条目，用普通（收起）条目求中位数；全部都是展开条目时
     *  回退到全体中位数兜底。 */
    private fun typicalHeight(): Int {
        if (itemHeights.isEmpty()) return 0
        val viewport = recyclerView?.height ?: 0
        val normal = if (viewport > 0) itemHeights.values.filter { it < viewport } else itemHeights.values
        val pool = if (normal.isNotEmpty()) normal else itemHeights.values
        val sorted = pool.sorted()
        return sorted[sorted.size / 2]
    }

    /** 内容总高（像素）= 已知高度之和 + 未知条目按典型高度补齐。 */
    private fun totalHeightPx(): Int {
        val count = recyclerView?.adapter?.itemCount ?: return 0
        val typical = typicalHeight()
        if (typical <= 0) return 0
        var total = 0
        for (p in 0 until count) total += itemHeights[p] ?: typical
        return total
    }

    private fun firstVisiblePos(): Int {
        val lm = recyclerView?.layoutManager ?: return 0
        return when (lm) {
            is LinearLayoutManager -> lm.findFirstVisibleItemPosition()
            is StaggeredGridLayoutManager ->
                lm.findFirstVisibleItemPositions(null)?.minOrNull() ?: 0
            else -> 0
        }.coerceAtLeast(0)
    }

    /** 当前已滚过的像素 = 首个可见条目之前所有条目高度之和 + 首项已滚出屏幕的部分。 */
    private fun scrollOffsetPx(): Int {
        val rv = recyclerView ?: return 0
        val lm = rv.layoutManager ?: return 0
        val first = firstVisiblePos()
        val typical = typicalHeight()
        var offset = 0
        for (p in 0 until first) offset += itemHeights[p] ?: typical
        if (lm is LinearLayoutManager) {
            val firstChild = lm.findViewByPosition(first)
            if (firstChild != null) {
                offset += (rv.paddingTop - firstChild.top).coerceAtLeast(0)
            }
        }
        return offset
    }

    /** 可滚动总距离（像素）= 内容总高 - 可视高度。<= 0 表示不可滚动，滑块隐藏。 */
    private fun scrollableRange(): Int {
        val rv = recyclerView ?: return 0
        return (totalHeightPx() - rv.height).coerceAtLeast(0)
    }

    private fun thumbTop(): Float {
        val rv = recyclerView ?: return 0f
        val range = scrollableRange()
        if (range <= 0) return 0f
        val travel = height - thumbHeightPx
        if (travel <= 0) return 0f
        return (scrollOffsetPx().toFloat() / range * travel).coerceIn(0f, travel.toFloat())
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val range = scrollableRange()
        if (range <= 0) return

        val top = thumbTop().coerceIn(0f, (height - thumbHeightPx).coerceAtLeast(0).toFloat())
        thumbDrawable?.let { thumb ->
            val t = top.roundToInt()
            thumb.setBounds(0, t, thumbWidthPx, t + thumbHeightPx)
            thumb.draw(canvas)
        }
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val rv = recyclerView ?: return false
        val range = scrollableRange()
        if (range <= 0) return false

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                scrollTo(event.y, range, rv)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                scrollTo(event.y, range, rv)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                // 松手时拇指若已接近条底（一个拇指高度容差内），视为「拖到底」。
                val atBottom = event.y >= (height - thumbHeightPx * 2)
                onDragEnd?.invoke(atBottom)
                return true
            }
        }
        return false
    }

    private fun scrollTo(touchY: Float, range: Int, rv: RecyclerView) {
        val travel = (height - thumbHeightPx).coerceAtLeast(1)
        val clamped = touchY.coerceIn(0f, travel.toFloat())
        val targetOffset = (clamped / travel * range).roundToInt()
        rv.scrollBy(0, targetOffset - scrollOffsetPx())
    }
}
