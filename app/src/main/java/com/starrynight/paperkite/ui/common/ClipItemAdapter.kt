package com.starrynight.paperkite.ui.common

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.text.SpannableString
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import android.animation.ObjectAnimator
import android.view.animation.DecelerateInterpolator
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.util.TextUtils
import com.starrynight.paperkite.util.TimeUtils

data class ClipItemData(
    val record: ClipRecord,
    val tags: List<Tag> = emptyList(),
    val dateLabel: String = "",
    val isSelected: Boolean = false
)

class ClipItemAdapter(
    private val onItemTap: (ClipRecord) -> Unit,
    private val onItemDoubleTap: ((ClipRecord) -> Unit)? = null,
    private val onItemLongPress: (ClipRecord) -> Unit,
    private var editMode: Boolean = false,
    private val onCheckToggle: ((Long) -> Unit)? = null
) : ListAdapter<ClipItemData, ClipItemAdapter.ViewHolder>(DiffCallback) {

    private var highlightKeyword: String = ""
    var onItemMoved: ((fromPos: Int, toPos: Int) -> Unit)? = null
    var onSwipeCopy: ((Long) -> Unit)? = null
    var onSwipeEdit: ((Long) -> Unit)? = null
    var onSwipeFavorite: ((Long) -> Unit)? = null
    var onSwipeDelete: ((Long) -> Unit)? = null

    // ── Open-item tracking ────────────────────────────────────────────
    private var openItemId: Long? = null
    private var openForeground: View? = null

    fun setHighlightKeyword(kw: String) { highlightKeyword = kw }
    fun setEditMode(mode: Boolean) {
        if (mode) closeOpenItem()
        editMode = mode
    }

    fun onItemMove(fromPos: Int, toPos: Int) {
        val list = currentList.toMutableList()
        val item = list.removeAt(fromPos)
        list.add(toPos, item)
        submitList(list)
        onItemMoved?.invoke(fromPos, toPos)
    }

    /** Programmatically close the currently open swipe menu. */
    fun closeOpenItem() {
        openForeground?.let { fg ->
            springTo(fg, 0f)
            (fg.parent as? SwipeItemLayout)?.isOpen = false
        }
        openItemId = null
        openForeground = null
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val swipeRoot: SwipeItemLayout = view.findViewById(R.id.swipe_root)
        val swipeBg: View = view.findViewById(R.id.swipe_bg)
        val swipeForeground: View = view.findViewById(R.id.swipe_foreground)
        val swipeCopy: View = view.findViewById(R.id.swipe_copy)
        val swipeEdit: View = view.findViewById(R.id.swipe_edit)
        val swipeFav: View = view.findViewById(R.id.swipe_fav)
        val swipeDelete: View = view.findViewById(R.id.swipe_delete)
        val tvTitle: TextView = view.findViewById(R.id.tv_title)
        val tvContent: TextView = view.findViewById(R.id.tv_content)
        val tvTime: TextView = view.findViewById(R.id.tv_time)
        val tagsContainer: ViewGroup = view.findViewById(R.id.tags_container)
        val expandRow: View = view.findViewById(R.id.expand_row)
        val tvExpand: TextView = view.findViewById(R.id.tv_expand)
        val tvCharCount: TextView = view.findViewById(R.id.tv_char_count)
        val checkboxContainer: View = view.findViewById(R.id.checkbox_container)
        val checkbox: android.widget.CheckBox = view.findViewById(R.id.checkbox)
        val leftBorder: View = view.findViewById(R.id.left_border)
        val selectionOverlay: View = view.findViewById(R.id.selection_overlay)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.clip_item, parent, false)
        return ViewHolder(view)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = getItem(position)
        val record = item.record
        val context = holder.itemView.context

        // ── Reset foreground (for recycled views) ──────────────────────
        if (openItemId == record.id) {
            // This item was the open one — keep its state
        } else {
            holder.swipeForeground.translationX = 0f
        }

        // ── SwipeItemLayout handlers ───────────────────────────────────
        var swipeStartX = 0f
        var maxSwipeDx = 0f

        holder.swipeRoot.swipeEnabled = !editMode
        holder.swipeRoot.onSwipeStart = {
            // Close previously open item
            if (openItemId != null && openItemId != record.id) {
                closeOpenItem()
            }
            swipeStartX = holder.swipeForeground.translationX
            if (maxSwipeDx == 0f && holder.swipeBg.width > 0) {
                maxSwipeDx = -holder.swipeBg.width.toFloat()
            }
        }
        holder.swipeRoot.onSwipeMove = { dx ->
            if (maxSwipeDx == 0f && holder.swipeBg.width > 0) {
                maxSwipeDx = -holder.swipeBg.width.toFloat()
            }
            if (maxSwipeDx < 0f) {
                val x = (swipeStartX + dx).coerceIn(maxSwipeDx, 0f)
                holder.swipeForeground.translationX = x
            }
        }
        holder.swipeRoot.onSwipeEnd = {
            if (maxSwipeDx == 0f && holder.swipeBg.width > 0) {
                maxSwipeDx = -holder.swipeBg.width.toFloat()
            }
            if (maxSwipeDx < 0f) {
                val currentX = holder.swipeForeground.translationX
                val threshold = maxSwipeDx * 0.4f
                if (currentX <= threshold) {
                    springTo(holder.swipeForeground, maxSwipeDx)
                    openItemId = record.id
                    openForeground = holder.swipeForeground
                    holder.swipeRoot.isOpen = true
                } else {
                    springTo(holder.swipeForeground, 0f)
                    openItemId = null
                    openForeground = null
                    holder.swipeRoot.isOpen = false
                }
            }
        }

        // ── Content binding ────────────────────────────────────────────
        val firstLine = record.content.lines().firstOrNull { it.isNotBlank() }?.trim()
        val rest = record.content.trimStart().removePrefix(firstLine ?: "").trimStart('\n', '\r', ' ')
        val displayTitle = when {
            record.title?.isNotBlank() == true -> record.title
            firstLine != null && rest.isNotEmpty() -> firstLine.take(100)
            else -> null
        }
        if (displayTitle.isNullOrBlank()) {
            holder.tvTitle.visibility = View.GONE
        } else {
            holder.tvTitle.visibility = View.VISIBLE
            holder.tvTitle.text = displayTitle
        }

        val displayContent = if (highlightKeyword.isNotEmpty()) {
            val highlighted = TextUtils.highlightText(record.content, highlightKeyword)
            SpannableString(
                android.text.Html.fromHtml(highlighted, android.text.Html.FROM_HTML_MODE_LEGACY)
            )
        } else {
            SpannableString(record.content)
        }
        holder.tvContent.text = displayContent
        holder.tvContent.maxLines = 2

        holder.tvTime.text = TimeUtils.formatTime(record.createdAt)
        holder.tvCharCount.text = "${record.content.length}字"

        // Tags
        holder.tagsContainer.removeAllViews()
        if (record.isPinned) {
            holder.tagsContainer.addView(createBadge(context, "置顶", R.color.pin_color))
        }
        if (record.isFavorite) {
            holder.tagsContainer.addView(createBadge(context, "收藏", R.color.star_color))
        }
        for (tag in item.tags) {
            holder.tagsContainer.addView(createTagBadge(context, tag.name))
        }

        // Expand
        holder.expandRow.setOnClickListener {
            if (holder.tvContent.maxLines == 2) {
                holder.tvContent.maxLines = Int.MAX_VALUE
                holder.tvExpand.text = "收起"
            } else {
                holder.tvContent.maxLines = 2
                holder.tvExpand.text = "展开"
            }
        }

        // Checkbox
        if (editMode) {
            holder.checkboxContainer.visibility = View.VISIBLE
            holder.checkbox.isChecked = item.isSelected
            holder.checkbox.setOnCheckedChangeListener(null)
            holder.checkbox.setOnCheckedChangeListener { _, _ ->
                onCheckToggle?.invoke(record.id)
            }
            holder.selectionOverlay.visibility = if (item.isSelected) View.VISIBLE else View.GONE
        } else {
            holder.checkboxContainer.visibility = View.GONE
            holder.selectionOverlay.visibility = View.GONE
        }

        // ── Swipe button clicks ────────────────────────────────────────
        holder.swipeCopy.setOnClickListener {
            if (holder.swipeForeground.translationX < -10f) {
                onSwipeCopy?.invoke(record.id)
                closeOpenItem()
            }
        }
        holder.swipeEdit.setOnClickListener {
            if (holder.swipeForeground.translationX < -10f) {
                onSwipeEdit?.invoke(record.id)
                closeOpenItem()
            }
        }
        holder.swipeFav.setOnClickListener {
            if (holder.swipeForeground.translationX < -10f) {
                onSwipeFavorite?.invoke(record.id)
                closeOpenItem()
            }
        }
        holder.swipeDelete.setOnClickListener {
            if (holder.swipeForeground.translationX < -10f) {
                onSwipeDelete?.invoke(record.id)
                closeOpenItem()
            }
        }

        // ── Click / long-press ─────────────────────────────────────────
        holder.itemView.setOnClickListener(null)
        holder.itemView.setOnClickListener { v ->
            if (holder.swipeForeground.translationX < -10f) {
                // Menu is open — tap to close
                closeOpenItem()
                return@setOnClickListener
            }
            if (editMode) {
                onCheckToggle?.invoke(record.id)
            } else if (onItemDoubleTap != null) {
                val lastTap = (v.tag as? Long) ?: 0L
                val now = System.currentTimeMillis()
                if (now - lastTap < 350) {
                    onItemDoubleTap.invoke(record)
                    v.tag = 0L
                } else {
                    v.tag = now
                    Handler(Looper.getMainLooper()).postDelayed({
                        if ((v.tag as? Long ?: 0L) == now) {
                            v.tag = 0L
                            onItemTap(record)
                        }
                    }, 360)
                }
            } else {
                onItemTap(record)
            }
        }

        holder.itemView.setOnLongClickListener {
            if (!editMode) {
                onItemLongPress(record)
            }
            true
        }

        // Left border
        val hasBorder = record.isPinned || record.isFavorite
        val borderColorRes = when {
            record.isPinned && record.isFavorite -> R.color.accent
            record.isPinned -> R.color.pin_color
            record.isFavorite -> R.color.star_color
            else -> android.R.color.transparent
        }
        if (hasBorder) {
            holder.leftBorder.visibility = View.VISIBLE
            holder.leftBorder.setBackgroundColor(ContextCompat.getColor(context, borderColorRes))
        } else {
            holder.leftBorder.visibility = View.GONE
        }
        val card = (holder.swipeForeground as? ViewGroup)?.getChildAt(0) as? com.google.android.material.card.MaterialCardView
        card?.strokeWidth = 0

        // Store SwipeCallback reference on itemView (used by buttons to close)
        holder.itemView.tag = null
    }

    override fun onViewRecycled(holder: ViewHolder) {
        super.onViewRecycled(holder)
        if (openForeground === holder.swipeForeground) {
            openItemId = null
            openForeground = null
        }
        holder.swipeForeground.translationX = 0f
        holder.swipeRoot.isOpen = false
        // Clear callbacks to prevent leaks
        holder.swipeRoot.onSwipeStart = null
        holder.swipeRoot.onSwipeMove = null
        holder.swipeRoot.onSwipeEnd = null
    }

    // ── Helpers ──────────────────────────────────────────────────────

    private fun springTo(view: View, target: Float) {
        view.animate()
            .translationX(target)
            .setDuration(200)
            .setInterpolator(DecelerateInterpolator())
            .start()
    }

    private fun createBadge(context: Context, text: String, bgColorRes: Int): TextView {
        val tv = TextView(context)
        tv.text = text
        tv.textSize = 10f
        tv.setTextColor(ContextCompat.getColor(context, android.R.color.white))
        tv.setBackgroundColor(ContextCompat.getColor(context, bgColorRes))
        tv.setPadding(6, 1, 6, 1)
        val params = ViewGroup.MarginLayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.marginStart = 6
        tv.layoutParams = params
        return tv
    }

    private fun createTagBadge(context: Context, text: String): TextView {
        val tv = TextView(context)
        tv.text = text
        tv.textSize = 10f
        tv.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        tv.background = ContextCompat.getDrawable(context, R.drawable.bg_tag)
        tv.setPadding(10, 1, 10, 1)
        val params = ViewGroup.MarginLayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.marginStart = 6
        tv.layoutParams = params
        return tv
    }

    object DiffCallback : DiffUtil.ItemCallback<ClipItemData>() {
        override fun areItemsTheSame(oldItem: ClipItemData, newItem: ClipItemData): Boolean =
            oldItem.record.id == newItem.record.id

        override fun areContentsTheSame(oldItem: ClipItemData, newItem: ClipItemData): Boolean =
            oldItem == newItem
    }
}
