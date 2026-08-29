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
import androidx.recyclerview.widget.AsyncDifferConfig
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.data.db.entity.displayTitle
import com.starrynight.paperkite.util.Constants
import com.starrynight.paperkite.util.TextUtils
import com.starrynight.paperkite.util.TimeUtils
import java.util.concurrent.Executor

/** 同步执行器：让 diff 计算与列表提交都在调用线程完成，消除 footer 竞态。 */
private val DIRECT_EXECUTOR = Executor { it.run() }

data class ClipItemData(
    val record: ClipRecord,
    val tags: List<Tag> = emptyList(),
    val isSelected: Boolean = false
)

class ClipItemAdapter(
    private val onItemTap: (ClipRecord) -> Unit,
    private val onItemDoubleTap: ((ClipRecord) -> Unit)? = null,
    private val onItemLongPress: (ClipRecord) -> Unit,
    private var editMode: Boolean = false,
    private val onCheckToggle: ((Long) -> Unit)? = null
) : ListAdapter<ClipItemData, RecyclerView.ViewHolder>(
    // 主线程同步 diff：footer 是一行「合成项」，其位置 == 数据项数量，
    // 若用默认异步 diff，submitList 后 footer 的插入/删除会基于旧列表数量计算，产生竞态错位。
    AsyncDifferConfig.Builder(DiffCallback)
        .setMainThreadExecutor(DIRECT_EXECUTOR)
        .setBackgroundThreadExecutor(DIRECT_EXECUTOR)
        .build()
) {

    init {
        // fast scroll 拖动 thumb 需要 stable IDs 才能按 id 精确定位。
        setHasStableIds(true)
    }

    private var highlightKeyword: String = ""
    private var gridMode = false
    private val expandedIds = mutableSetOf<Long>()
    var footerText: String? = null
        set(value) {
            if (field == value) return
            val count = super.getItemCount()
            // footer 是否可见只取决于 footerText 是否为 null，而非数据条数。
            // 若把 count > 0 也作为可见条件，删除最后一条时 submitList 把数据清空后
            // footer 会「悄悄隐藏」却不通知 RecyclerView，总条数从 2 掉到 0 只通知了
            // 1 次删除，导致 Invalid view holder adapter position 崩溃。
            val hadFooter = field != null
            field = value
            val hasFooter = value != null
            // 只刷新 footer 那一项，避免整列 notifyDataSetChanged 全量重绑
            when {
                hasFooter && hadFooter -> notifyItemChanged(count)
                hasFooter && !hadFooter -> notifyItemInserted(count)
                !hasFooter && hadFooter -> notifyItemRemoved(count)
            }
        }

    companion object {
        private const val VIEW_TYPE_ITEM = 0
        private const val VIEW_TYPE_FOOTER = 1
        private const val VIEW_TYPE_GRID = 2
    }

    fun setHighlightKeyword(kw: String) { highlightKeyword = kw }
    fun setEditMode(mode: Boolean) {
        if (editMode == mode) return
        editMode = mode
        notifyDataSetChanged()
    }

    fun setGridMode(mode: Boolean) {
        if (gridMode != mode) {
            gridMode = mode
            notifyDataSetChanged()
        }
    }

    fun isFooterPosition(position: Int): Boolean =
        footerText != null && position == super.getItemCount()

    override fun getItemCount(): Int {
        val count = super.getItemCount()
        return if (footerText != null) count + 1 else count
    }

    override fun getItemId(position: Int): Long {
        // footer 合成项用固定负值 id（真实记录 id 都是正的自增主键，不会冲突）
        if (isFooterPosition(position)) return Long.MIN_VALUE
        return getItem(position).record.id
    }

    override fun getItemViewType(position: Int): Int {
        if (footerText != null && position == super.getItemCount()) return VIEW_TYPE_FOOTER
        return if (gridMode) VIEW_TYPE_GRID else VIEW_TYPE_ITEM
    }

    class ItemViewHolder(view: View) : RecyclerView.ViewHolder(view) {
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

    class GridViewHolder(view: View) : RecyclerView.ViewHolder(view) {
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

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        return if (viewType == VIEW_TYPE_FOOTER) {
            val tv = TextView(parent.context).apply {
                layoutParams = if (gridMode) {
                    // 瀑布流下 footer 需要占满整行（full span）
                    StaggeredGridLayoutManager.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { isFullSpan = true }
                } else {
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                    )
                }
                gravity = android.view.Gravity.CENTER
                setPadding(16, 24, 16, 40)
                textSize = 13f
                setTextColor(ContextCompat.getColor(parent.context, R.color.text_hint))
            }
            object : RecyclerView.ViewHolder(tv) {}
        } else if (viewType == VIEW_TYPE_GRID) {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.clip_item_grid, parent, false)
            GridViewHolder(view)
        } else {
            val view = LayoutInflater.from(parent.context)
                .inflate(R.layout.clip_item, parent, false)
            ItemViewHolder(view)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (getItemViewType(position) == VIEW_TYPE_FOOTER) {
            (holder.itemView as? TextView)?.text = footerText
            return
        }
        val item = getItem(position)
        if (holder is GridViewHolder) {
            bindGrid(holder, item)
            return
        }
        val itemHolder = holder as ItemViewHolder
        val record = item.record
        val context = itemHolder.itemView.context

        // ── Content binding ────────────────────────────────────────────
        val displayTitle = record.displayTitle()
        if (displayTitle.isNullOrBlank()) {
            itemHolder.tvTitle.visibility = View.GONE
        } else {
            itemHolder.tvTitle.visibility = View.VISIBLE
            itemHolder.tvTitle.text = highlighted(displayTitle!!, highlightKeyword, context)
        }

        itemHolder.tvContent.text = highlighted(record.content, highlightKeyword, context)
        itemHolder.tvContent.maxLines = if (record.id in expandedIds) Int.MAX_VALUE else 2
        itemHolder.tvContent.ellipsize =
            if (record.id in expandedIds) null else android.text.TextUtils.TruncateAt.END

        itemHolder.tvTime.text = TimeUtils.formatTime(context, record.updatedAt ?: record.createdAt)
        itemHolder.tvCharCount.text = context.getString(R.string.char_count, record.content.length)

        // Tags
        itemHolder.tagsContainer.removeAllViews()
        if (record.isPinned) {
            itemHolder.tagsContainer.addView(createBadge(context, context.getString(R.string.pin), R.color.accent))
        }
        if (record.isFavorite) {
            itemHolder.tagsContainer.addView(createBadge(context, context.getString(R.string.favorite), R.color.star_color))
        }
        for (tag in item.tags) {
            itemHolder.tagsContainer.addView(createTagBadge(context, tag.name))
        }

        // Expand / collapse（用 record.id 记录展开态，避免复用/重绑后状态丢失）
        itemHolder.tvExpand.text = if (record.id in expandedIds) context.getString(R.string.collapse) else context.getString(R.string.expand)
        fun setExpanded(expanded: Boolean) {
            if (expanded) expandedIds.add(record.id) else expandedIds.remove(record.id)
            itemHolder.tvContent.maxLines = if (expanded) Int.MAX_VALUE else 2
            itemHolder.tvContent.ellipsize =
                if (expanded) null else android.text.TextUtils.TruncateAt.END
            itemHolder.tvExpand.text = context.getString(if (expanded) R.string.collapse else R.string.expand)
            itemHolder.itemView.requestLayout()
        }
        itemHolder.expandRow.setOnClickListener { setExpanded(record.id !in expandedIds) }

        // ── Checkbox ──────────────────────────────────────────────────
        if (editMode) {
            itemHolder.checkboxContainer.visibility = View.VISIBLE
            itemHolder.checkbox.isChecked = item.isSelected
            itemHolder.checkboxContainer.setOnClickListener(null)
            itemHolder.checkboxContainer.isClickable = false
            itemHolder.selectionOverlay.visibility = if (item.isSelected) View.VISIBLE else View.GONE
        } else {
            itemHolder.checkboxContainer.visibility = View.GONE
            itemHolder.checkboxContainer.setOnClickListener(null)
            itemHolder.checkboxContainer.isClickable = false
            itemHolder.selectionOverlay.visibility = View.GONE
        }

        // ── Click / long-press ─────────────────────────────────────────
        // 先清掉 tag：上一次绑定遗留的「单击判定」延迟 Runnable 依赖 v.tag==now，
        // 复用后不清会误触发跳转（还带着旧 record 闭包）。双击只发生在同一 item
        // 连续两次点击之间，中间不会 rebind，因此清 tag 不影响双击检测。
        itemHolder.itemView.tag = null
        itemHolder.itemView.setOnClickListener(null)
        itemHolder.itemView.setOnClickListener { v ->
            if (editMode) {
                onCheckToggle?.invoke(record.id)
                return@setOnClickListener
            }
            // Double-tap detection
            if (onItemDoubleTap != null) {
                val lastTap = (v.tag as? Long) ?: 0L
                val now = System.currentTimeMillis()
                if (now - lastTap < Constants.DOUBLE_TAP_MS) {
                    v.tag = 0L
                    onItemDoubleTap.invoke(record)
                } else {
                    v.tag = now
                    Handler(Looper.getMainLooper()).postDelayed({
                        if ((v.tag as? Long ?: 0L) == now) {
                            v.tag = 0L
                            onItemTap(record)
                        }
                    }, Constants.DOUBLE_TAP_MS)
                }
            } else {
                onItemTap(record)
            }
        }

        itemHolder.itemView.setOnLongClickListener {
            if (!editMode) {
                onItemLongPress(record)
            }
            true
        }

        // Left border — pinned takes priority, then favorite
        val borderColorRes = when {
            record.isPinned -> R.color.accent
            record.isFavorite -> R.color.star_color
            else -> null
        }
        if (borderColorRes != null) {
            itemHolder.leftBorder.visibility = View.VISIBLE
            itemHolder.leftBorder.setBackgroundColor(ContextCompat.getColor(context, borderColorRes))
        } else {
            itemHolder.leftBorder.visibility = View.GONE
        }

        // Note: itemView.tag is used for double-tap detection — do NOT clear it here
    }

    private fun bindGrid(holder: GridViewHolder, item: ClipItemData) {
        val record = item.record
        val context = holder.itemView.context

        val displayTitle = record.displayTitle()
        if (displayTitle.isNullOrBlank()) {
            holder.tvTitle.visibility = View.GONE
        } else {
            holder.tvTitle.visibility = View.VISIBLE
            holder.tvTitle.text = highlighted(displayTitle!!, highlightKeyword, context)
        }

        holder.tvContent.text = highlighted(record.content, highlightKeyword, context)

        holder.tvTime.text = TimeUtils.formatTime(context, record.updatedAt ?: record.createdAt)
        holder.tvCharCount.text = context.getString(R.string.char_count, record.content.length)

        holder.tagsContainer.removeAllViews()
        if (record.isPinned) {
            holder.tagsContainer.addView(createBadge(context, context.getString(R.string.pin), R.color.accent))
        }
        if (record.isFavorite) {
            holder.tagsContainer.addView(createBadge(context, context.getString(R.string.favorite), R.color.star_color))
        }
        for (tag in item.tags) {
            holder.tagsContainer.addView(createTagBadge(context, tag.name))
        }

        // 展开 / 收起（用 record.id 记录展开态，收回后立即还原原始 4 行截断）
        holder.tvContent.maxLines = if (record.id in expandedIds) Int.MAX_VALUE else 4
        holder.tvContent.ellipsize =
            if (record.id in expandedIds) null else android.text.TextUtils.TruncateAt.END
        holder.tvExpand.text = if (record.id in expandedIds) context.getString(R.string.collapse) else context.getString(R.string.expand)
        fun setExpanded(expanded: Boolean) {
            if (expanded) expandedIds.add(record.id) else expandedIds.remove(record.id)
            holder.tvContent.maxLines = if (expanded) Int.MAX_VALUE else 4
            holder.tvContent.ellipsize =
                if (expanded) null else android.text.TextUtils.TruncateAt.END
            holder.tvExpand.text = context.getString(if (expanded) R.string.collapse else R.string.expand)
            notifyItemChanged(holder.adapterPosition)
        }
        holder.expandRow.setOnClickListener { setExpanded(record.id !in expandedIds) }

        if (editMode) {
            holder.checkboxContainer.visibility = View.VISIBLE
            holder.checkbox.isChecked = item.isSelected
            holder.checkboxContainer.setOnClickListener(null)
            holder.checkboxContainer.isClickable = false
            holder.selectionOverlay.visibility = if (item.isSelected) View.VISIBLE else View.GONE
        } else {
            holder.checkboxContainer.visibility = View.GONE
            holder.checkboxContainer.setOnClickListener(null)
            holder.checkboxContainer.isClickable = false
            holder.selectionOverlay.visibility = View.GONE
        }

        holder.itemView.tag = null  // 复用前清 tag，避免延迟单击误触发
        holder.itemView.setOnClickListener { v ->
            if (editMode) {
                onCheckToggle?.invoke(record.id)
                return@setOnClickListener
            }
            if (onItemDoubleTap != null) {
                val lastTap = (v.tag as? Long) ?: 0L
                val now = System.currentTimeMillis()
                if (now - lastTap < Constants.DOUBLE_TAP_MS) {
                    v.tag = 0L
                    onItemDoubleTap.invoke(record)
                } else {
                    v.tag = now
                    Handler(Looper.getMainLooper()).postDelayed({
                        if ((v.tag as? Long ?: 0L) == now) {
                            v.tag = 0L
                            onItemTap(record)
                        }
                    }, Constants.DOUBLE_TAP_MS)
                }
            } else {
                onItemTap(record)
            }
        }
        holder.itemView.setOnLongClickListener {
            if (!editMode) onItemLongPress(record)
            true
        }

        if (record.isPinned) {
            holder.leftBorder.visibility = View.VISIBLE
            holder.leftBorder.setBackgroundColor(ContextCompat.getColor(context, R.color.accent))
        } else if (record.isFavorite) {
            holder.leftBorder.visibility = View.VISIBLE
            holder.leftBorder.setBackgroundColor(ContextCompat.getColor(context, R.color.star_color))
        } else {
            holder.leftBorder.visibility = View.GONE
        }
    }

    // ── Helpers ──────────────────────────────────────────────────────

    /** 关键字高亮：accent 色 + 首行标题同样参与高亮。keyword 为空时原样返回。 */
    private fun highlighted(text: String, keyword: String, context: Context): CharSequence {
        if (keyword.isEmpty()) return SpannableString(text)
        val color = ContextCompat.getColor(context, R.color.accent)
        return TextUtils.highlight(text, keyword, color)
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
