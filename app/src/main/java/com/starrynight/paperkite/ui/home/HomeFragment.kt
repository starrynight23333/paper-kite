package com.starrynight.paperkite.ui.home

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.ui.common.ClipItemAdapter
import com.starrynight.paperkite.ui.common.ClipItemData
import com.starrynight.paperkite.ui.common.SwipeCallback
import com.starrynight.paperkite.util.Constants
import com.starrynight.paperkite.util.TimeUtils
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private val viewModel = HomeViewModel()
    private lateinit var adapter: ClipItemAdapter
    private lateinit var swipeCallback: SwipeCallback
    private var editMode = false
    private val selectedIds = mutableSetOf<Long>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val rvRecords = view.findViewById<RecyclerView>(R.id.rv_records)
        rvRecords.layoutManager = LinearLayoutManager(requireContext())

        adapter = ClipItemAdapter(
            onItemTap = { record -> navigateToDetail(record.id) },
            onItemDoubleTap = { record -> copyRecord(record) },
            onItemLongPress = { /* swipe replaces long-press */ },
            onCheckToggle = { id -> toggleSelection(id) }
        )
        // Swipe action button callbacks
        adapter.onSwipeCopy = { id -> copyRecordById(id) }
        adapter.onSwipeEdit = { id -> navigateToDetail(id, edit = true) }
        adapter.onSwipeFavorite = { id -> toggleFavorite(id) }
        adapter.onSwipeDelete = { id -> softDeleteById(id) }
        // Attach ItemTouchHelper for swipe actions + drag reorder
        swipeCallback = SwipeCallback(onDragEnd = { orderedIds ->
            val orders = mutableMapOf<Long, Int>()
            for ((i, id) in orderedIds.withIndex()) {
                orders[id] = orderedIds.size - i
            }
            viewModel.batchUpdateSortOrders(orders)
        })
        val touchHelper = ItemTouchHelper(swipeCallback)
        touchHelper.attachToRecyclerView(rvRecords)

        rvRecords.adapter = adapter

        // Load more
        rvRecords.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                super.onScrolled(recyclerView, dx, dy)
                if (dy > 0) {
                    val layoutManager = recyclerView.layoutManager as LinearLayoutManager
                    val totalItemCount = layoutManager.itemCount
                    val lastVisibleItem = layoutManager.findLastVisibleItemPosition()
                    if (totalItemCount <= lastVisibleItem + 3) {
                        viewModel.loadMore()
                    }
                }
            }
        })

        // Observe state
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                updateUI(state)
            }
        }

        // Navigation buttons
        view.findViewById<View>(R.id.btn_search).setOnClickListener {
            findNavController().navigate(R.id.searchFragment)
        }
        view.findViewById<View>(R.id.btn_favorites).setOnClickListener {
            findNavController().navigate(R.id.favoritesFragment)
        }
        view.findViewById<View>(R.id.btn_recycle).setOnClickListener {
            findNavController().navigate(R.id.recycleBinFragment)
        }
        view.findViewById<TextView>(R.id.btn_sort).setOnClickListener {
            showSortPicker()
        }
        view.findViewById<View>(R.id.btn_edit_mode).setOnClickListener {
            toggleEditMode()
        }
        view.findViewById<View>(R.id.btn_new_menu).setOnClickListener {
            showCreateSheet()
        }
    }

    private fun updateUI(state: HomeUiState) {
        val view = view ?: return

        // Enable drag only in manual sort mode
        swipeCallback.dragEnabled = state.sortField == "manual"

        // Tag filter chips
        val tagContainer = view.findViewById<ViewGroup>(R.id.tag_filter_container)
        tagContainer.removeAllViews()
        // "All" chip
        tagContainer.addView(createChip("全部", state.activeTagId == 0L) {
            viewModel.switchTag(0)
        })
        for (tag in state.tags) {
            tagContainer.addView(createChip(tag.name, state.activeTagId == tag.id) {
                viewModel.switchTag(tag.id)
            })
        }

        // List
        val items = state.records.map { r ->
            ClipItemData(
                record = r,
                tags = state.recordTags[r.id] ?: emptyList(),
                isSelected = selectedIds.contains(r.id)
            )
        }
        adapter.submitList(items)
        adapter.setEditMode(editMode)

        // Load status
        val tvLoadStatus = view.findViewById<TextView>(R.id.tv_load_status)
        if (state.records.isEmpty() && !state.isLoading) {
            tvLoadStatus.visibility = View.GONE
        } else if (!state.hasMore) {
            tvLoadStatus.visibility = View.VISIBLE
            tvLoadStatus.text = "已加载全部 (${state.records.size} 条)"
        } else if (state.isLoading) {
            tvLoadStatus.visibility = View.VISIBLE
            tvLoadStatus.text = "加载中..."
        } else {
            tvLoadStatus.visibility = View.GONE
        }

        // Trash count
        val tvTrashCount = view.findViewById<TextView>(R.id.tv_trash_count)
        if (state.trashCount > 0) {
            tvTrashCount.visibility = View.VISIBLE
            tvTrashCount.text = state.trashCount.toString()
        } else {
            tvTrashCount.visibility = View.GONE
        }

        // Sort label
        view.findViewById<TextView>(R.id.btn_sort).text = state.sortLabel

        // Batch toolbar
        val batchToolbar = view.findViewById<View>(R.id.batch_toolbar)
        if (editMode && selectedIds.isNotEmpty()) {
            batchToolbar.visibility = View.VISIBLE
            view.findViewById<TextView>(R.id.tv_selected_count).text = "已选 ${selectedIds.size} 项"
            view.findViewById<TextView>(R.id.btn_select_all).text =
                if (selectedIds.size == state.records.size) "取消全选" else "全选"
            setupBatchActions(view, state)
        } else {
            batchToolbar.visibility = View.GONE
        }
    }

    private fun createChip(
        text: String,
        isActive: Boolean,
        onClick: () -> Unit
    ): TextView {
        val tv = TextView(requireContext())
        tv.text = text
        tv.textSize = 13f
        tv.setTextColor(
            if (isActive) android.graphics.Color.WHITE
            else requireContext().getColor(R.color.text_secondary)
        )
        tv.background = if (isActive)
            requireContext().getDrawable(R.drawable.bg_chip_active)
        else
            requireContext().getDrawable(R.drawable.bg_chip)
        tv.setPadding(28, 8, 28, 8)
        val params = ViewGroup.MarginLayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        params.marginEnd = 16
        tv.layoutParams = params
        tv.setOnClickListener { onClick() }
        tv.setOnLongClickListener {
            if (!isActive) {
                val tag = viewModel.uiState.value.tags.find { t -> t.name == text }
                if (tag != null) showTagActionSheet(tag)
            }
            true
        }
        return tv
    }

    private fun copyRecord(record: ClipRecord) {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = android.content.ClipData.newPlainText("clipboard", record.content)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(requireContext(), "已复制", Toast.LENGTH_SHORT).show()
    }

    private fun copyRecordById(id: Long) {
        val record = viewModel.uiState.value.records.find { it.id == id } ?: return
        copyRecord(record)
    }

    private fun toggleFavorite(id: Long) {
        lifecycleScope.launch {
            val repo = com.starrynight.paperkite.PaperKiteApp.instance.clipRepository
            val record = viewModel.uiState.value.records.find { it.id == id } ?: return@launch
            repo.toggleFavorite(id, !record.isFavorite)
            viewModel.refresh()
            Toast.makeText(requireContext(), if (!record.isFavorite) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
        }
    }

    private fun softDeleteById(id: Long) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("移至回收站")
            .setMessage("确定要删除这条记录吗？")
            .setPositiveButton("删除") { _, _ ->
                lifecycleScope.launch {
                    com.starrynight.paperkite.PaperKiteApp.instance.clipRepository.softDelete(id)
                    viewModel.refresh()
                    Toast.makeText(requireContext(), "已移至回收站", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showTagPicker(record: ClipRecord) {
        val tags = viewModel.uiState.value.tags
        val recordTags = viewModel.uiState.value.recordTags[record.id] ?: emptyList()
        val selectedTagIds = recordTags.map { it.id }.toMutableSet()

        val bottomSheet = BottomSheetDialog(requireContext())
        val sheetView = layoutInflater.inflate(R.layout.empty_state, null)
        // Build tag picker programmatically
        val container = sheetView as ViewGroup
        container.removeAllViews()

        val title = TextView(requireContext()).apply {
            text = "管理标签"
            textSize = 13f
            setTextColor(requireContext().getColor(R.color.text_hint))
            gravity = android.view.Gravity.CENTER
            setPadding(0, 16, 0, 24)
        }
        container.addView(title)

        for (tag in tags) {
            val row = TextView(requireContext()).apply {
                text = if (tag.id in selectedTagIds) "[x] ${tag.name}" else "[ ] ${tag.name}"
                textSize = 16f
                setTextColor(requireContext().getColor(R.color.text_primary))
                setPadding(40, 28, 40, 28)
                setOnClickListener {
                    if (tag.id in selectedTagIds) selectedTagIds.remove(tag.id)
                    else selectedTagIds.add(tag.id)
                    text = if (tag.id in selectedTagIds) "[x] ${tag.name}" else "[ ] ${tag.name}"
                }
            }
            container.addView(row)
            val divider = View(requireContext()).apply {
                setBackgroundColor(requireContext().getColor(R.color.divider_color))
                layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
            }
            container.addView(divider)
        }

        val createBtn = TextView(requireContext()).apply {
            text = "新建标签"
            textSize = 16f
            setTextColor(requireContext().getColor(R.color.accent))
            setPadding(40, 28, 40, 28)
            setOnClickListener {
                bottomSheet.dismiss()
                showCreateTagDialog { createdId ->
                    if (createdId > 0) selectedTagIds.add(createdId)
                }
            }
        }
        container.addView(createBtn)

        val doneBtn = TextView(requireContext()).apply {
            text = "完成"
            textSize = 16f
            setTextColor(requireContext().getColor(R.color.text_primary))
            gravity = android.view.Gravity.CENTER
            setPadding(40, 32, 40, 32)
            setBackgroundColor(requireContext().getColor(R.color.bg_primary))
            setOnClickListener {
                lifecycleScope.launch {
                    com.starrynight.paperkite.PaperKiteApp.instance.tagRepository
                        .setRecordTags(record.id, selectedTagIds.toList())
                    viewModel.refresh()
                }
                bottomSheet.dismiss()
            }
        }
        container.addView(doneBtn)

        bottomSheet.setContentView(sheetView)
        bottomSheet.show()
    }

    private fun showTagActionSheet(tag: Tag) {
        MaterialAlertDialogBuilder(requireContext())
            .setItems(arrayOf("重命名", "删除")) { _, which ->
                when (which) {
                    0 -> showRenameTagDialog(tag)
                    1 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle("删除标签")
                            .setMessage("确定删除标签「${tag.name}」吗？")
                            .setPositiveButton("删除") { _, _ ->
                                viewModel.deleteTag(tag.id)
                            }
                            .setNegativeButton("取消", null)
                            .show()
                    }
                }
            }
            .show()
    }

    private fun showRenameTagDialog(tag: Tag) {
        val input = android.widget.EditText(requireContext())
        input.setText(tag.name)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("重命名标签")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && newName != tag.name) {
                    viewModel.renameTag(tag.id, newName)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showCreateTagDialog(onCreated: (Long) -> Unit) {
        val input = android.widget.EditText(requireContext())
        input.hint = "输入标签名称"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("新建标签")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    lifecycleScope.launch {
                        val id = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository.createTag(name)
                        viewModel.refresh()
                        onCreated(id)
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showSortPicker() {
        val items = arrayOf("最新优先", "最早优先", "长→短", "短→长", "手动排序")
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                when (which) {
                    0 -> viewModel.setSort(Constants.SORT_FIELD_CREATED, Constants.SORT_ORDER_DESC)
                    1 -> viewModel.setSort(Constants.SORT_FIELD_CREATED, Constants.SORT_ORDER_ASC)
                    2 -> viewModel.setSort(Constants.SORT_FIELD_LENGTH, Constants.SORT_ORDER_DESC)
                    3 -> viewModel.setSort(Constants.SORT_FIELD_LENGTH, Constants.SORT_ORDER_ASC)
                    4 -> viewModel.setManualSort()
                }
            }
            .show()
    }

    private fun showCreateSheet() {
        MaterialAlertDialogBuilder(requireContext())
            .setItems(arrayOf("新建文本", "新建标签")) { _, which ->
                when (which) {
                    0 -> navigateToDetail(null, edit = true)
                    1 -> showCreateTagDialog { viewModel.refresh() }
                }
            }
            .show()
    }

    private fun toggleEditMode() {
        editMode = !editMode
        selectedIds.clear()
        val view = view ?: return
        val btnEdit = view.findViewById<TextView>(R.id.btn_edit_mode)
        btnEdit.text = if (editMode) "完成" else "编辑"
        adapter.setEditMode(editMode)
        updateUI(viewModel.uiState.value)
    }

    private fun toggleSelection(id: Long) {
        if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
        updateUI(viewModel.uiState.value)
    }

    private fun setupBatchActions(view: View, state: HomeUiState) {
        val actionsContainer = view.findViewById<ViewGroup>(R.id.batch_actions)
        actionsContainer.removeAllViews()

        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add("复制" to { batchCopy(state) })
        actions.add("拼接" to { showJoinSheet(state) })
        if (selectedIds.size >= 2) {
            actions.add("合并" to { showMergeSheet(state) })
        }
        actions.add("收藏" to { batchFav(state) })
        actions.add("置顶" to { batchPin(state) })
        actions.add("删除" to { batchDelete(state) })
        actions.add("取消" to { toggleEditMode() })

        for ((label, action) in actions) {
            val btn = TextView(requireContext()).apply {
                text = label
                textSize = 14f
                setTextColor(
                    if (label == "删除") requireContext().getColor(R.color.danger)
                    else requireContext().getColor(R.color.accent)
                )
                setPadding(8, 4, 8, 4)
                setOnClickListener { action() }
            }
            actionsContainer.addView(btn)
        }

        view.findViewById<TextView>(R.id.btn_select_all).setOnClickListener {
            val allIds = state.records.map { it.id }.toSet()
            if (selectedIds.size == allIds.size) selectedIds.clear()
            else { selectedIds.clear(); selectedIds.addAll(allIds) }
            updateUI(state)
        }
    }

    private fun batchCopy(state: HomeUiState) {
        val texts = state.records.filter { it.id in selectedIds }
            .map { it.content.trimEnd('\n', '\r') }
            .joinToString("\n")
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("clipboard", texts))
        Toast.makeText(requireContext(), "已复制 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun batchFav(state: HomeUiState) {
        val selected = state.records.filter { it.id in selectedIds }
        val allFav = selected.all { it.isFavorite }
        viewModel.batchToggleFavorite(selectedIds.toList(), !allFav)
        Toast.makeText(requireContext(), if (!allFav) "已收藏 ${selectedIds.size} 条" else "已取消收藏 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun batchPin(state: HomeUiState) {
        val selected = state.records.filter { it.id in selectedIds }
        val allPinned = selected.all { it.isPinned }
        viewModel.batchTogglePin(selectedIds.toList(), !allPinned)
        Toast.makeText(requireContext(), if (!allPinned) "已置顶 ${selectedIds.size} 条" else "已取消置顶 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun batchDelete(state: HomeUiState) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("确认删除")
            .setMessage("确定要删除选中的 ${selectedIds.size} 条记录吗？")
            .setPositiveButton("删除") { _, _ ->
                viewModel.batchSoftDelete(selectedIds.toList())
                toggleEditMode()
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun showJoinSheet(state: HomeUiState) {
        val items = arrayOf("空格", "逗号", "自定义分隔符")
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                val sep = when (which) { 0 -> " "; 1 -> ","; else -> null }
                if (sep != null) {
                    doJoin(state, sep)
                } else {
                    showCustomSepDialog { custom -> doJoin(state, custom) }
                }
            }
            .show()
    }

    private fun showMergeSheet(state: HomeUiState) {
        val items = arrayOf("换行分隔", "空格分隔", "逗号分隔", "自定义分隔符")
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                val sep = when (which) { 0 -> "\n"; 1 -> " "; 2 -> ","; else -> null }
                if (sep != null) {
                    doMerge(state, sep)
                } else {
                    showCustomSepDialog { custom -> doMerge(state, custom) }
                }
            }
            .show()
    }

    private fun showCustomSepDialog(callback: (String) -> Unit) {
        val input = android.widget.EditText(requireContext())
        input.hint = "输入分隔字符"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("输入分隔符")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                callback(input.text.toString())
            }
            .setNegativeButton("取消", null)
            .show()
    }

    private fun doJoin(state: HomeUiState, sep: String) {
        val texts = state.records.filter { it.id in selectedIds }
            .map { it.content.trimEnd('\n', '\r') }
            .joinToString(sep)
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("clipboard", texts))
        Toast.makeText(requireContext(), "已拼接 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun doMerge(state: HomeUiState, sep: String) {
        lifecycleScope.launch {
            val items = state.records.filter { it.id in selectedIds }
                .sortedBy { it.createdAt }
            val contents = items.map { it.content.trimEnd('\n', '\r') }
            val merged = contents.joinToString(sep)
            val title = if (items.first().title != null) "${items.first().title} 等 ${items.size} 条合并" else ""
            val tagIds = items.flatMap { state.recordTags[it.id] ?: emptyList() }.map { it.id }.distinct()

            val clipRepo = com.starrynight.paperkite.PaperKiteApp.instance.clipRepository
            val tagRepo = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository

            val exist = clipRepo.findByContent(merged)
            if (exist != null) {
                clipRepo.bumpRecordTime(exist.id)
                for (tid in tagIds) tagRepo.addTagToRecord(exist.id, tid)
            } else {
                val newId = clipRepo.insertRecord(merged, title)
                if (tagIds.isNotEmpty()) tagRepo.setRecordTags(newId, tagIds)
            }
            clipRepo.batchSoftDelete(items.map { it.id })
            Toast.makeText(requireContext(), "已合并 ${items.size} 条记录", Toast.LENGTH_SHORT).show()
            toggleEditMode()
            viewModel.refresh()
        }
    }

    private fun navigateToDetail(id: Long?, edit: Boolean = false) {
        val bundle = Bundle()
        if (id != null) {
            bundle.putLong("record_id", id)
            bundle.putBoolean("edit_mode", edit)
        } else {
            bundle.putBoolean("new_mode", true)
        }
        findNavController().navigate(R.id.detailActivity, bundle)
    }

    override fun onResume() {
        super.onResume()
        viewModel.refresh()
    }
}
