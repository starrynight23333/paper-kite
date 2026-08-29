package com.starrynight.paperkite.ui.home

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.StaggeredGridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.PaperKiteApp
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.data.db.entity.Tag
import com.starrynight.paperkite.ui.common.ClipItemAdapter
import com.starrynight.paperkite.ui.common.ClipItemData
import com.starrynight.paperkite.ui.common.FastScrollBar
import com.starrynight.paperkite.util.ClipboardUtils
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.launch

class HomeFragment : Fragment() {

    private val viewModel: HomeViewModel by viewModels()
    private lateinit var adapter: ClipItemAdapter
    private var editMode = false
    private var gridMode = false
    private val selectedIds = mutableSetOf<Long>()
    private var lastChipSignature: String? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_home, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        // 切 tab 回来时 View 会重建（tag_container 是新的空容器），
        // 重置签名，强制下次 updateUI 重新构建 chips，避免「全部/分组」消失。
        lastChipSignature = null
        // 复位编辑态与选中集：View 重建后旧字段仍残留，会导致编辑按钮文字
        // 与勾选框状态不一致（如按钮显示「编辑」但列表却在编辑态）。
        editMode = false
        selectedIds.clear()

        val rvRecords = view.findViewById<RecyclerView>(R.id.rv_records)
        gridMode = PaperKiteApp.instance.preferences.homeViewMode == Constants.VIEW_MODE_GRID

        adapter = ClipItemAdapter(
            onItemTap = { record -> navigateToDetail(record.id) },
            onItemDoubleTap = { record -> copyRecord(record) },
            onItemLongPress = { record -> showRecordActions(record) },
            onCheckToggle = { id -> toggleSelection(id) }
        )

        rvRecords.adapter = adapter
        applyLayoutManager(rvRecords)
        view.findViewById<FastScrollBar>(R.id.fast_scroll_bar).attachTo(rvRecords)

        // 滚动停止（含 fast scroll 拖到底松手）且已触底时，一次性加载剩余全部。
        // 配合快速滑动条，避免逐页触底滑动；loadAll 内部按 hasMore/isLoading 防重入。
        rvRecords.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                super.onScrollStateChanged(recyclerView, newState)
                if (newState == RecyclerView.SCROLL_STATE_IDLE && !recyclerView.canScrollVertically(1)) {
                    viewModel.loadAll()
                }
            }
        })

        // FastScrollBar 用 scrollBy 程序化滚动，不会触发 onScrollStateChanged(IDLE)；
        // 滑块行程按实测/估算高度计算，条底未必恰好等于列表真实底部。这里不依赖
        // canScrollVertically，而是以「拇指拖到条底」这一用户意图触发一次性加载全部，
        // 保证拖到底也能加载剩余记录（loadAll 内部按 hasMore/isLoading 防重入）。
        view.findViewById<FastScrollBar>(R.id.fast_scroll_bar).onDragEnd = { atBottom ->
            if (atBottom) {
                viewModel.loadAll()
            }
        }

        // Observe state
        viewLifecycleOwner.lifecycleScope.launch {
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
        view.findViewById<TextView>(R.id.btn_view_mode).apply {
            applyViewModeIcon(this)
            setOnClickListener { toggleViewMode() }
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

        // Tag filter chips（仅标签集合或选中分组变化时才重建，避免每次状态刷新全量重建）
        val chipSignature = state.tags.joinToString(",") { "${it.id}:${it.name}" } + "|" + state.activeTagId
        if (chipSignature != lastChipSignature) {
            lastChipSignature = chipSignature
            val tagContainer = view.findViewById<ViewGroup>(R.id.tag_filter_container)
            tagContainer.removeAllViews()
            // "All" chip
            tagContainer.addView(createChip(getString(R.string.all), state.activeTagId == 0L) {
                viewModel.switchTag(0)
            })
            for (tag in state.tags) {
                tagContainer.addView(createChip(tag.name, state.activeTagId == tag.id) {
                    viewModel.switchTag(tag.id)
                })
            }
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

        // Footer status (shown as last item in RecyclerView)
        if (state.isLoading) {
            adapter.footerText = getString(R.string.footer_loading)
        } else if (!state.hasMore && state.records.isNotEmpty()) {
            adapter.footerText = getString(R.string.footer_all_loaded, state.records.size)
        } else {
            adapter.footerText = null
        }

        // 首屏内容未填满时无法向下滚动触发 onScrolled，主动在布局完成后补一页；
        // loadMore 内部会按最新 hasMore/isLoading 再 guard 一次，避免重复加载。
        val rv = view.findViewById<RecyclerView>(R.id.rv_records)
        rv.post {
            if (state.hasMore && !state.isLoading && !rv.canScrollVertically(1)) {
                viewModel.loadMore()
            }
        }

        // Empty state：加载完成后列表为空时显示占位，加载中不显示
        view.findViewById<View>(R.id.empty_view).visibility =
            if (!state.isLoading && state.records.isEmpty()) View.VISIBLE else View.GONE

        // Trash count
        val tvTrashCount = view.findViewById<TextView>(R.id.tv_trash_count)
        if (state.trashCount > 0) {
            tvTrashCount.visibility = View.VISIBLE
            tvTrashCount.text = state.trashCount.toString()
        } else {
            tvTrashCount.visibility = View.GONE
        }

        // 排序按钮反映当前排序，而非固定 ⇅ 图标
        view.findViewById<TextView>(R.id.btn_sort).text = state.sortLabel

        // Batch toolbar
        val batchToolbar = view.findViewById<View>(R.id.batch_toolbar)
        if (editMode && selectedIds.isNotEmpty()) {
            batchToolbar.visibility = View.VISIBLE
            view.findViewById<TextView>(R.id.tv_selected_count).text = getString(R.string.selected_count, selectedIds.size)
            view.findViewById<TextView>(R.id.btn_select_all).text =
                if (selectedIds.size == state.records.size) getString(R.string.deselect_all) else getString(R.string.select_all)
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
        ClipboardUtils.copyFromHistory(requireContext(), record.content, "clipboard")
        Toast.makeText(requireContext(), getString(R.string.copied), Toast.LENGTH_SHORT).show()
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
            Toast.makeText(requireContext(), if (!record.isFavorite) getString(R.string.favorited) else getString(R.string.unfavorited), Toast.LENGTH_SHORT).show()
        }
    }

    private fun togglePin(id: Long) {
        lifecycleScope.launch {
            val repo = com.starrynight.paperkite.PaperKiteApp.instance.clipRepository
            val record = viewModel.uiState.value.records.find { it.id == id } ?: return@launch
            repo.togglePin(id, !record.isPinned)
            viewModel.refresh()
            Toast.makeText(requireContext(), if (!record.isPinned) getString(R.string.pinned) else getString(R.string.unpinned), Toast.LENGTH_SHORT).show()
        }
    }

    private fun softDeleteById(id: Long) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.move_to_trash))
            .setMessage(getString(R.string.delete_record_msg))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                lifecycleScope.launch {
                    com.starrynight.paperkite.PaperKiteApp.instance.clipRepository.softDelete(id)
                    viewModel.refresh()
                    Toast.makeText(requireContext(), getString(R.string.moved_to_trash), Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showRecordActions(record: ClipRecord) {
        val items = arrayOf(getString(R.string.copy), getString(R.string.group), getString(R.string.edit), getString(R.string.favorite), getString(R.string.pin), getString(R.string.delete))
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                when (which) {
                    0 -> copyRecord(record)
                    1 -> showTagPicker(record)
                    2 -> navigateToDetail(record.id, edit = true)
                    3 -> toggleFavorite(record.id)
                    4 -> togglePin(record.id)
                    5 -> softDeleteById(record.id)
                }
            }
            .show()
    }

    private fun showTagPicker(record: ClipRecord) {
        val tags = viewModel.uiState.value.tags
        val recordTags = viewModel.uiState.value.recordTags[record.id] ?: emptyList()
        val selectedTagIds = recordTags.map { it.id }.toMutableSet()
        val ctx = requireContext()

        val bottomSheet = BottomSheetDialog(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 8)
        }

        // Header
        root.addView(TextView(ctx).apply {
            text = getString(R.string.select_group)
            textSize = 18f
            setTextColor(ctx.getColor(R.color.text_primary))
            setPadding(24, 16, 24, 8)
        })
        root.addView(TextView(ctx).apply {
            text = record.title ?: record.content.take(40)
            textSize = 13f
            setTextColor(ctx.getColor(R.color.text_hint))
            setPadding(24, 0, 24, 12)
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
        })

        // Tag list container（可重建，避免新建分组后丢勾选）
        val tagContainer = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(tagContainer)

        fun renderTags(allTags: List<Tag>) {
            tagContainer.removeAllViews()
            if (allTags.isEmpty()) {
                tagContainer.addView(TextView(ctx).apply {
                    text = getString(R.string.no_groups_hint)
                    textSize = 14f
                    setTextColor(ctx.getColor(R.color.text_hint))
                    setPadding(24, 24, 24, 24)
                    gravity = android.view.Gravity.CENTER
                })
            } else {
                for (tag in allTags) {
                    val row = LinearLayout(ctx).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = android.view.Gravity.CENTER_VERTICAL
                        setPadding(8, 4, 8, 4)
                        setOnClickListener {
                            // Read current state from the set, NOT a captured val
                            val wasSelected = tag.id in selectedTagIds
                            if (wasSelected) selectedTagIds.remove(tag.id) else selectedTagIds.add(tag.id)
                            (getChildAt(0) as? android.widget.CheckBox)?.isChecked = !wasSelected
                        }
                    }
                    row.addView(android.widget.CheckBox(ctx).apply {
                        isChecked = tag.id in selectedTagIds
                        buttonTintMode = android.graphics.PorterDuff.Mode.MULTIPLY
                        isClickable = false; isFocusable = false
                    })
                    row.addView(TextView(ctx).apply {
                        text = tag.name
                        textSize = 15f
                        setTextColor(ctx.getColor(R.color.text_primary))
                        setPadding(4, 14, 24, 14)
                    })
                    tagContainer.addView(row)
                }
            }
        }
        renderTags(tags)

        // Buttons
        val btnRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.END
            setPadding(12, 8, 12, 8)
        }
        btnRow.addView(TextView(ctx).apply {
            text = getString(R.string.new_tag)
            textSize = 14f
            setTextColor(ctx.getColor(R.color.accent))
            setPadding(24, 12, 24, 12)
            setOnClickListener {
                // 不关闭面板：新建成功后保留已勾选，并把新分组回填到列表
                showCreateTagDialog { createdId ->
                    if (createdId > 0) {
                        selectedTagIds.add(createdId)
                        lifecycleScope.launch {
                            val fresh = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository.getAllTags()
                            renderTags(fresh)
                        }
                    }
                }
            }
        })
        btnRow.addView(TextView(ctx).apply {
            text = getString(R.string.done)
            textSize = 14f
            setTextColor(ctx.getColor(R.color.white))
            setBackgroundColor(ctx.getColor(R.color.accent))
            setPadding(24, 12, 24, 12)
            setOnClickListener {
                lifecycleScope.launch {
                    com.starrynight.paperkite.PaperKiteApp.instance.tagRepository
                        .setRecordTags(record.id, selectedTagIds.toList())
                    viewModel.refresh()
                }
                bottomSheet.dismiss()
            }
        })
        root.addView(btnRow)

        bottomSheet.setContentView(root)
        bottomSheet.show()
    }

    private fun showTagActionSheet(tag: Tag) {
        MaterialAlertDialogBuilder(requireContext())
            .setItems(arrayOf(getString(R.string.rename_group), getString(R.string.delete_group))) { _, which ->
                when (which) {
                    0 -> showRenameTagDialog(tag)
                    1 -> {
                        MaterialAlertDialogBuilder(requireContext())
                            .setTitle(getString(R.string.delete_group))
                            .setMessage(getString(R.string.delete_group_msg, tag.name))
                            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                                viewModel.deleteTag(tag.id)
                            }
                            .setNegativeButton(getString(R.string.cancel), null)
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
            .setTitle(getString(R.string.rename_group))
            .setView(input)
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                val newName = input.text.toString().trim()
                if (newName.isNotEmpty() && newName != tag.name) {
                    lifecycleScope.launch {
                        // 预检重名：DB 层已用 CONFLICT_IGNORE 兜底，这里给出明确提示
                        val existing = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository.findByName(newName)
                        if (existing != null) {
                            Toast.makeText(requireContext(), getString(R.string.group_name_exists, newName), Toast.LENGTH_SHORT).show()
                        } else {
                            viewModel.renameTag(tag.id, newName)
                        }
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showCreateTagDialog(onCreated: (Long) -> Unit) {
        val input = android.widget.EditText(requireContext())
        input.hint = getString(R.string.input_group_name)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.new_tag))
            .setView(input)
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    lifecycleScope.launch {
                        val id = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository.createTag(name)
                        viewModel.refresh()
                        onCreated(id)
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showSortPicker() {
        val items = arrayOf(getString(R.string.sort_newest), getString(R.string.sort_oldest), getString(R.string.sort_length_desc), getString(R.string.sort_length_asc))
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                when (which) {
                    0 -> viewModel.setSort(Constants.SORT_FIELD_CREATED, Constants.SORT_ORDER_DESC)
                    1 -> viewModel.setSort(Constants.SORT_FIELD_CREATED, Constants.SORT_ORDER_ASC)
                    2 -> viewModel.setSort(Constants.SORT_FIELD_LENGTH, Constants.SORT_ORDER_DESC)
                    3 -> viewModel.setSort(Constants.SORT_FIELD_LENGTH, Constants.SORT_ORDER_ASC)
                }
            }
            .show()
    }

    private fun showCreateSheet() {
        MaterialAlertDialogBuilder(requireContext())
            .setItems(arrayOf(getString(R.string.new_text), getString(R.string.new_tag))) { _, which ->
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
        btnEdit.text = if (editMode) getString(R.string.done) else getString(R.string.edit)
        adapter.setEditMode(editMode)
        updateUI(viewModel.uiState.value)
    }

    /** 视图模式按钮图标化，避免「⊞/≡」字形在不同设备字体下渲染不一致。 */
    private fun applyViewModeIcon(btn: TextView) {
        val iconRes = if (gridMode) R.drawable.ic_view_list else R.drawable.ic_view_grid
        val icon = ContextCompat.getDrawable(requireContext(), iconRes) ?: return
        DrawableCompat.setTint(icon, ContextCompat.getColor(requireContext(), R.color.text_secondary))
        btn.setCompoundDrawablesWithIntrinsicBounds(icon, null, null, null)
        btn.text = ""
    }

    private fun applyLayoutManager(rv: RecyclerView) {
        if (gridMode) {
            // 用瀑布流替代 GridLayoutManager：每条高度独立，展开/收起某条时该列立即伸缩重排，
            // 不受同行另一条高度影响（GridLayoutManager 按行对齐，同行一条仍展开时下方会留白）。
            val sglm = StaggeredGridLayoutManager(2, StaggeredGridLayoutManager.VERTICAL)
            sglm.gapStrategy = StaggeredGridLayoutManager.GAP_HANDLING_NONE
            rv.layoutManager = sglm
        } else {
            rv.layoutManager = LinearLayoutManager(requireContext())
        }
        adapter.setGridMode(gridMode)
    }

    private fun toggleViewMode() {
        gridMode = !gridMode
        PaperKiteApp.instance.preferences.homeViewMode =
            if (gridMode) Constants.VIEW_MODE_GRID else Constants.VIEW_MODE_LIST
        val v = view ?: return
        applyLayoutManager(v.findViewById(R.id.rv_records))
        applyViewModeIcon(v.findViewById(R.id.btn_view_mode))
    }

    private fun toggleSelection(id: Long) {
        if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
        updateUI(viewModel.uiState.value)
    }

    private fun setupBatchActions(view: View, state: HomeUiState) {
        val actionsContainer = view.findViewById<ViewGroup>(R.id.batch_actions)
        actionsContainer.removeAllViews()

        val actions = mutableListOf<Pair<String, () -> Unit>>()
        actions.add(getString(R.string.copy) to { batchCopy(state) })
        actions.add(getString(R.string.join) to { showJoinSheet(state) })
        if (selectedIds.size >= 2) {
            actions.add(getString(R.string.merge) to { showMergeSheet(state) })
        }
        actions.add(getString(R.string.favorite) to { batchFav(state) })
        actions.add(getString(R.string.delete) to { batchDelete(state) })
        actions.add(getString(R.string.cancel) to { toggleEditMode() })

        for ((label, action) in actions) {
            val btn = TextView(requireContext()).apply {
                text = label
                textSize = 14f
                setTextColor(
                    if (label == getString(R.string.delete)) requireContext().getColor(R.color.danger)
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

    /**
     * 校验当前列表里是否还有可见的选中项。切换标签后 selectedIds 可能已被过滤掉，
     * 批量操作前先拦截，避免「合并」对空列表取 first() 崩溃、或对错误对象执行操作。
     */
    private fun guardSelection(state: HomeUiState): Boolean {
        if (state.records.any { it.id in selectedIds }) return true
        Toast.makeText(requireContext(), getString(R.string.selection_filtered), Toast.LENGTH_SHORT).show()
        toggleEditMode()
        return false
    }

    private fun batchCopy(state: HomeUiState) {
        if (!guardSelection(state)) return
        val texts = state.records.filter { it.id in selectedIds }
            .map { it.content.trimEnd('\n', '\r') }
            .joinToString("\n")
        ClipboardUtils.copy(requireContext(), texts, "clipboard")
        Toast.makeText(requireContext(), getString(R.string.copied_count, selectedIds.size), Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun batchFav(state: HomeUiState) {
        if (!guardSelection(state)) return
        val selected = state.records.filter { it.id in selectedIds }
        val allFav = selected.all { it.isFavorite }
        viewModel.batchToggleFavorite(selectedIds.toList(), !allFav)
        Toast.makeText(requireContext(), if (!allFav) getString(R.string.favorited_count, selectedIds.size) else getString(R.string.unfavorited_count, selectedIds.size), Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun batchDelete(state: HomeUiState) {
        if (!guardSelection(state)) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.confirm_delete))
            .setMessage(getString(R.string.delete_selected_msg, selectedIds.size))
            .setPositiveButton(getString(R.string.delete)) { _, _ ->
                viewModel.batchSoftDelete(selectedIds.toList())
                toggleEditMode()
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showJoinSheet(state: HomeUiState) {
        val items = arrayOf(getString(R.string.join_space), getString(R.string.join_comma), getString(R.string.join_custom))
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
        val items = arrayOf(getString(R.string.merge_newline), getString(R.string.merge_space), getString(R.string.merge_comma), getString(R.string.join_custom))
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
        input.hint = getString(R.string.input_separator_hint)
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.input_separator_title))
            .setView(input)
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                callback(input.text.toString())
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun doJoin(state: HomeUiState, sep: String) {
        if (!guardSelection(state)) return
        val texts = state.records.filter { it.id in selectedIds }
            .map { it.content.trimEnd('\n', '\r') }
            .joinToString(sep)
        ClipboardUtils.copy(requireContext(), texts, "clipboard")
        Toast.makeText(requireContext(), getString(R.string.joined_count, selectedIds.size), Toast.LENGTH_SHORT).show()
        toggleEditMode()
    }

    private fun doMerge(state: HomeUiState, sep: String) {
        if (!guardSelection(state)) return
        lifecycleScope.launch {
            val items = state.records.filter { it.id in selectedIds }
                .sortedBy { it.createdAt }
            if (items.isEmpty()) return@launch  // guardSelection 已拦截，双保险
            val contents = items.map { it.content.trimEnd('\n', '\r') }
            val merged = contents.joinToString(sep)
            val title = if (items.first().title != null) items.first().title + getString(R.string.title_merged_suffix, items.size) else ""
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
            val msg = if (exist != null) getString(R.string.merged_exists) else getString(R.string.merged_count, items.size)
            Toast.makeText(requireContext(), msg, Toast.LENGTH_SHORT).show()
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
