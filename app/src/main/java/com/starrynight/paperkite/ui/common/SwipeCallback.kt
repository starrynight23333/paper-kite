package com.starrynight.paperkite.ui.common

import android.animation.ValueAnimator
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.starrynight.paperkite.R

/**
 * ItemTouchHelper callback for swipe-to-reveal action buttons + drag-to-reorder.
 *
 * Swipe: translates only the foreground card (swipe_foreground), leaving the
 * background action buttons fixed in place.  When the finger lifts:
 *   - past 40% of button area → snaps fully open, stays open
 *   - otherwise → snaps back closed
 *
 * Drag: long-press to drag-to-reorder (only when dragEnabled = true).
 */
class SwipeCallback(
    private val onDragEnd: (List<Long>) -> Unit
) : ItemTouchHelper.SimpleCallback(
    ItemTouchHelper.UP or ItemTouchHelper.DOWN,
    ItemTouchHelper.LEFT
) {

    var dragEnabled: Boolean = false

    /** Calculated px width of the 4-colour button strip (set on first draw). */
    private var maxSwipeDx = -580f
    /** Fraction of maxSwipeDx to reveal — 1.0 = full button strip. */
    private val openFraction = 1.0f

    /** The ViewHolder whose menu is currently open, if any. */
    private var swipedHolder: RecyclerView.ViewHolder? = null
    /** The translationX value of the foreground at the end of the last gesture. */
    private var swipedDx: Float = 0f

    /** True once we have handled the finger-lift snap for the current gesture. */
    private var swipeSettled = false

    // ── Drag ────────────────────────────────────────────────────────────

    private val dragPositions = mutableMapOf<Long, Int>()
    private var dragging = false
    private var dragInit = false

    override fun onMove(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        target: RecyclerView.ViewHolder
    ): Boolean {
        val from = viewHolder.adapterPosition
        val to = target.adapterPosition

        if (!dragInit) {
            val clipAdapter = recyclerView.adapter as? ClipItemAdapter
            clipAdapter?.currentList?.forEachIndexed { i, item ->
                dragPositions[item.record.id] = i
            }
            dragInit = true
        }

        val ids = dragPositions.entries.sortedBy { it.value }.map { it.key }
        val movedId = ids.getOrNull(from) ?: return false
        val newIds = ids.toMutableList()
        newIds.removeAt(from)
        newIds.add(to, movedId)
        newIds.forEachIndexed { i, id -> dragPositions[id] = i }

        recyclerView.adapter?.notifyItemMoved(from, to)
        return true
    }

    override fun onSelectedChanged(viewHolder: RecyclerView.ViewHolder?, actionState: Int) {
        super.onSelectedChanged(viewHolder, actionState)
        when (actionState) {
            ItemTouchHelper.ACTION_STATE_DRAG -> {
                dragging = true
                viewHolder?.itemView?.apply {
                    alpha = 0.85f
                    scaleX = 1.03f
                    scaleY = 1.03f
                    translationZ = 8f
                }
            }
            ItemTouchHelper.ACTION_STATE_IDLE -> {
                if (dragging) {
                    dragging = false
                    dragInit = false
                    val ordered = dragPositions.entries
                        .sortedBy { it.value }
                        .map { it.key }
                    onDragEnd(ordered)
                }
                viewHolder?.itemView?.apply {
                    alpha = 1f
                    scaleX = 1f
                    scaleY = 1f
                    translationZ = 0f
                }
            }
        }
    }

    override fun isLongPressDragEnabled(): Boolean = dragEnabled

    override fun getMovementFlags(
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder
    ): Int {
        val dragFlags = if (dragEnabled) ItemTouchHelper.UP or ItemTouchHelper.DOWN else 0
        return makeMovementFlags(dragFlags, ItemTouchHelper.LEFT)
    }

    // ── Swipe ───────────────────────────────────────────────────────────

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {
        // Handled manually — onChildDraw decides snap-open vs snap-close.
    }

    override fun getSwipeThreshold(viewHolder: RecyclerView.ViewHolder): Float = 0.25f
    override fun getSwipeEscapeVelocity(defaultValue: Float): Float = defaultValue * 3f
    override fun getSwipeVelocityThreshold(defaultValue: Float): Float = defaultValue * 0.5f

    override fun onChildDraw(
        canvas: android.graphics.Canvas,
        recyclerView: RecyclerView,
        viewHolder: RecyclerView.ViewHolder,
        dX: Float,
        dY: Float,
        actionState: Int,
        isCurrentlyActive: Boolean
    ) {
        if (actionState != ItemTouchHelper.ACTION_STATE_SWIPE) {
            // Drag — use default behaviour
            if (actionState == ItemTouchHelper.ACTION_STATE_DRAG) {
                super.onChildDraw(canvas, recyclerView, viewHolder, dX, dY, actionState, isCurrentlyActive)
            }
            return
        }

        // Update measured button width
        val bg = viewHolder.itemView.findViewById<View>(R.id.swipe_bg)
        if (bg != null && bg.width > 0) {
            maxSwipeDx = -bg.width.toFloat()
        }

        val foreground = viewHolder.itemView.findViewById<View>(R.id.swipe_foreground)

        val openDx = maxSwipeDx * openFraction  // snap-open target (less than full button width)

        if (isCurrentlyActive) {
            // ── finger is down → follow it ──
            swipeSettled = false
            val clampedDx = dX.coerceIn(openDx, 0f)
            foreground?.translationX = clampedDx
            swipedDx = clampedDx
            if (clampedDx < 0) swipedHolder = viewHolder
        } else if (!swipeSettled) {
            // ── finger just lifted → decide snap ──
            swipeSettled = true
            val threshold = openDx * 0.4f
            if (swipedDx <= threshold && swipedDx < 0) {
                // Snap open to 60% of button strip
                animateForeground(viewHolder, swipedDx, openDx)
                swipedDx = openDx
            } else {
                // Snap closed
                animateForeground(viewHolder, swipedDx, 0f)
                swipedHolder = null
                swipedDx = 0f
            }
        }
        // else: settle animation from ItemTouchHelper is running — ignore it,
        // our own animation (snap-open or snap-closed) is already in control.
    }

    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
        swipeSettled = false
    }

    // ── Helpers ─────────────────────────────────────────────────────────

    private fun animateForeground(
        holder: RecyclerView.ViewHolder,
        from: Float,
        to: Float
    ) {
        val foreground = holder.itemView.findViewById<View>(R.id.swipe_foreground) ?: return
        ValueAnimator.ofFloat(from, to).apply {
            duration = 200
            interpolator = DecelerateInterpolator()
            addUpdateListener { foreground.translationX = it.animatedValue as Float }
            start()
        }
    }

    /**
     * Close the currently open swipe menu with animation.
     */
    fun closeSwiped() {
        swipedHolder?.let { holder ->
            val foreground = holder.itemView.findViewById<View>(R.id.swipe_foreground)
            foreground?.let { fg ->
                ValueAnimator.ofFloat(fg.translationX, 0f).apply {
                    duration = 150
                    interpolator = DecelerateInterpolator()
                    addUpdateListener { fg.translationX = it.animatedValue as Float }
                    addListener(object : android.animation.AnimatorListenerAdapter() {
                        override fun onAnimationEnd(animation: android.animation.Animator) {
                            swipedHolder = null
                            swipedDx = 0f
                        }
                    })
                    start()
                }
            }
        }
    }
}
