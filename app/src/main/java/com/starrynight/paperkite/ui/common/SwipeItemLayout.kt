package com.starrynight.paperkite.ui.common

import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.widget.FrameLayout

/**
 * A FrameLayout that intercepts horizontal swipe gestures and delegates
 * them to [onSwipe*] callbacks.  Vertical scrolls and taps pass through
 * to child views normally — **except** when [isOpen] is true: the layout
 * then pre-emptively blocks the parent RecyclerView from scrolling so
 * the user can swipe right to close from anywhere on the item.
 *
 * This replaces ItemTouchHelper-based swipe entirely, eliminating the
 * settle-animation conflicts and adjacent-item interference.
 */
class SwipeItemLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    /** Called when a horizontal swipe begins. */
    var onSwipeStart: (() -> Unit)? = null

    /** Called every move frame – delta (px) from the initial touch. */
    var onSwipeMove: ((deltaX: Float) -> Unit)? = null

    /** Called on finger lift – the owner decides open / close. */
    var onSwipeEnd: (() -> Unit)? = null

    /** Disable swipe entirely (e.g. during edit mode). */
    var swipeEnabled: Boolean = true

    /**
     * Set by the owner when the menu is currently open on this item.
     * When true the layout blocks the parent RecyclerView from scrolling
     * the instant a new touch begins, guaranteeing that the next
     * horizontal swipe is seen by this layout, not by the list.
     */
    var isOpen: Boolean = false

    private var startX = 0f
    private var startY = 0f
    private var tracking = false
    private val touchSlop by lazy { ViewConfiguration.get(context).scaledTouchSlop }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
        if (!swipeEnabled || onSwipeMove == null) return false

        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                startX = ev.rawX
                startY = ev.rawY
                tracking = false

                // While the menu is open, block the parent RecyclerView from
                // stealing the gesture — the user is almost certainly trying
                // to interact with this item (close the menu or tap a button).
                if (isOpen) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                }
            }

            MotionEvent.ACTION_MOVE -> {
                if (tracking) return true

                val dx = ev.rawX - startX
                val dy = ev.rawY - startY
                val adx = Math.abs(dx)
                val ady = Math.abs(dy)

                // Intercept once we're confident this is a horizontal swipe
                if (adx > touchSlop && adx > ady * 0.4f) {
                    tracking = true
                    parent?.requestDisallowInterceptTouchEvent(true)
                    onSwipeStart?.invoke()
                    return true
                }

                // If this was a vertical swipe on an open menu, release the
                // disallow so the parent RecyclerView can scroll normally.
                if (isOpen && ady > touchSlop && ady > adx) {
                    parent?.requestDisallowInterceptTouchEvent(false)
                }
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val wasTracking = tracking
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                if (wasTracking) {
                    onSwipeEnd?.invoke()
                    return true
                }
            }
        }
        return false
    }

    override fun onTouchEvent(ev: MotionEvent): Boolean {
        if (!tracking) return false

        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                onSwipeMove?.invoke(ev.rawX - startX)
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                parent?.requestDisallowInterceptTouchEvent(false)
                onSwipeEnd?.invoke()
                return true
            }
        }
        return tracking
    }
}
