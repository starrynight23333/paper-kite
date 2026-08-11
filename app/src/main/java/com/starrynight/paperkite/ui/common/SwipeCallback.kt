package com.starrynight.paperkite.ui.common

import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView

/**
 * ItemTouchHelper callback that only handles drag-to-reorder.
 * Swipe is handled entirely by [SwipeItemLayout] — no more
 * ItemTouchHelper swipe conflicts.
 */
class SwipeCallback(
    private val onDragEnd: (List<Long>) -> Unit
) : ItemTouchHelper.SimpleCallback(
    ItemTouchHelper.UP or ItemTouchHelper.DOWN,
    0  // swipe disabled — SwipeItemLayout handles it
) {

    var dragEnabled: Boolean = false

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
            val a = recyclerView.adapter as? ClipItemAdapter
            a?.currentList?.forEachIndexed { i, it -> dragPositions[it.record.id] = i }
            dragInit = true
        }
        val ids = dragPositions.entries.sortedBy { it.value }.map { it.key }
        val movedId = ids.getOrNull(from) ?: return false
        val newIds = ids.toMutableList().also { it.removeAt(from); it.add(to, movedId) }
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
                    alpha = 0.85f; scaleX = 1.03f; scaleY = 1.03f; translationZ = 8f
                }
            }
            ItemTouchHelper.ACTION_STATE_IDLE -> {
                if (dragging) {
                    dragging = false; dragInit = false
                    onDragEnd(dragPositions.entries.sortedBy { it.value }.map { it.key })
                }
                viewHolder?.itemView?.apply {
                    alpha = 1f; scaleX = 1f; scaleY = 1f; translationZ = 0f
                }
            }
        }
    }

    override fun isLongPressDragEnabled(): Boolean = dragEnabled

    override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
        val d = if (dragEnabled) ItemTouchHelper.UP or ItemTouchHelper.DOWN else 0
        return makeMovementFlags(d, 0)
    }

    override fun onSwiped(viewHolder: RecyclerView.ViewHolder, direction: Int) {}
    override fun clearView(recyclerView: RecyclerView, viewHolder: RecyclerView.ViewHolder) {
        super.clearView(recyclerView, viewHolder)
    }
}
