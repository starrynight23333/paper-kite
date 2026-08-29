package com.starrynight.paperkite.ui.detail

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.MotionEvent
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.switchmaterial.SwitchMaterial
import com.google.android.flexbox.FlexboxLayout
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.displayTitle
import com.starrynight.paperkite.util.ClipboardUtils
import com.starrynight.paperkite.util.Constants
import com.starrynight.paperkite.util.WordSegmentUtils
import kotlinx.coroutines.launch

class DetailActivity : AppCompatActivity() {

    // 用 by viewModels() 而不是直接 new：旋转/配置变更后复用同一 ViewModel，
    // 正在编辑的文本、标题、撤销栈都能保留，不会因 Activity 重建而丢失。
    private val viewModel: DetailViewModel by viewModels()
    private val tagRepo get() = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository
    private var textWatcher: android.text.TextWatcher? = null
    private var titleWatcher: android.text.TextWatcher? = null
    private var suppressContentWatcher = false

    // 缓存 updateUI 反复用到的控件，避免每次状态刷新都 findViewById 遍历视图树
    private val editorToolbar by lazy { findViewById<View>(R.id.editor_toolbar) }
    private val previewMode by lazy { findViewById<View>(R.id.preview_mode) }
    private val editMode by lazy { findViewById<View>(R.id.edit_mode) }
    private val previewActions by lazy { findViewById<View>(R.id.preview_actions) }
    private val etTitle by lazy { findViewById<EditText>(R.id.et_title) }
    private val etContent by lazy { findViewById<EditText>(R.id.et_content) }
    private val btnUndo by lazy { findViewById<View>(R.id.btn_undo) }
    private val btnRedo by lazy { findViewById<View>(R.id.btn_redo) }
    private val tvTitle by lazy { findViewById<TextView>(R.id.tv_title_preview) }
    private val dividerTitle by lazy { findViewById<View>(R.id.divider_title) }
    private val tvContentPreview by lazy { findViewById<TextView>(R.id.tv_content_preview) }
    private val tagsContainer by lazy { findViewById<View>(R.id.tags_preview) as android.view.ViewGroup }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_detail)

        val recordId = intent.getLongExtra("record_id", -1)
        val editMode = intent.getBooleanExtra("edit_mode", false)
        val newMode = intent.getBooleanExtra("new_mode", false)

        // Setup toolbar
        findViewById<View>(R.id.btn_undo).setOnClickListener { undoWithSnapshot() }
        findViewById<View>(R.id.btn_redo).setOnClickListener {
            if (viewModel.uiState.value.canRedo) viewModel.redo()
        }
        findViewById<View>(R.id.btn_save).setOnClickListener { viewModel.save() }
        findViewById<View>(R.id.btn_new_note).setOnClickListener {
            val state = viewModel.uiState.value
            if (hasUnsavedChanges(state)) {
                MaterialAlertDialogBuilder(this)
                    .setTitle(getString(R.string.tip))
                    .setMessage(getString(R.string.unsaved_new_msg))
                    .setPositiveButton(getString(R.string.confirm_new)) { _, _ -> viewModel.newNote() }
                    .setNegativeButton(getString(R.string.continue_edit), null)
                    .show()
            } else {
                viewModel.newNote()
            }
        }

        // Preview actions
        findViewById<View>(R.id.btn_copy).setOnClickListener {
            val content = viewModel.uiState.value.record?.content ?: ""
            ClipboardUtils.copyFromHistory(this, content, "clipboard")
            Toast.makeText(this, getString(R.string.copied), Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btn_tag).setOnClickListener { showTagPicker() }
        findViewById<View>(R.id.btn_word_pick).setOnClickListener {
            val content = viewModel.uiState.value.record?.content ?: ""
            when {
                content.isBlank() ->
                    Toast.makeText(this, getString(R.string.no_content), Toast.LENGTH_SHORT).show()
                content.length > WordSegmentUtils.MAX_TOKENIZE_LENGTH ->
                    Toast.makeText(this, getString(R.string.text_too_long), Toast.LENGTH_SHORT).show()
                else -> showWordPicker(content)
            }
        }
        findViewById<View>(R.id.btn_edit).setOnClickListener { viewModel.startEdit() }
        findViewById<View>(R.id.btn_share).setOnClickListener { shareRecord() }

        // Preview content tap to edit
        findViewById<View>(R.id.preview_mode).setOnClickListener {
            if (!viewModel.uiState.value.editing) viewModel.startEdit()
        }

        // Observe state
        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                updateUI(state)
            }
        }

        // 旋转重建时 ViewModel 已被保留：不要重复 load/start，避免覆盖未保存编辑
        if (!viewModel.isInitialized) {
            if (newMode) {
                viewModel.startNew()
            } else if (recordId > 0) {
                viewModel.loadRecord(recordId, editMode)
            }
        }
    }

    private fun undoWithSnapshot() {
        val state = viewModel.uiState.value
        if (state.canUndo) {
            viewModel.undo()
        }
    }

    private fun shareRecord() {
        val content = viewModel.uiState.value.record?.content ?: ""
        if (content.isBlank()) return
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(android.content.Intent.EXTRA_TEXT, content)
        }
        startActivity(android.content.Intent.createChooser(send, getString(R.string.share_to)))
    }

    private fun updateUI(state: DetailUiState) {
        if (state.editing || state.isNew) {
            editorToolbar.visibility = View.VISIBLE
            previewMode.visibility = View.GONE
            editMode.visibility = View.VISIBLE
            previewActions.visibility = View.GONE

            // Title — set text without triggering watcher, then add watcher once
            if (etTitle.text.toString() != state.editTitle) {
                etTitle.setText(state.editTitle)
            }
            if (titleWatcher == null) {
                titleWatcher = object : android.text.TextWatcher {
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        viewModel.onTitleChanged(s?.toString() ?: "")
                    }
                    override fun afterTextChanged(s: android.text.Editable?) {}
                }
                etTitle.addTextChangedListener(titleWatcher)
            }

            if (etContent.text.toString() != state.editText) {
                suppressContentWatcher = true
                etContent.setText(state.editText)
                etContent.setSelection(state.editText.length)
                suppressContentWatcher = false
            }
            // Only add TextWatcher once
            if (textWatcher == null) {
                textWatcher = object : android.text.TextWatcher {
                    private val handler = Handler(Looper.getMainLooper())
                    private var baseline: String? = null
                    private var pendingRunnable: Runnable? = null

                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                        // 记录本次连续输入开始前的文本，作为 undo 快照
                        if (baseline == null) baseline = s?.toString() ?: ""
                    }
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        viewModel.onTextChanged(s?.toString() ?: "")
                    }
                    override fun afterTextChanged(s: android.text.Editable?) {
                        // 程序化 setText（撤销/重做/初始化）时不要污染撤销栈
                        if (suppressContentWatcher) {
                            // 同时取消尚未落库的 debounce 快照，避免撤销/重做后延迟入栈污染历史
                            pendingRunnable?.let { handler.removeCallbacks(it) }
                            pendingRunnable = null
                            baseline = null
                            return
                        }
                        pendingRunnable?.let { handler.removeCallbacks(it) }
                        val runnable = Runnable {
                            val newText = s?.toString() ?: ""
                            val old = baseline
                            baseline = null
                            pendingRunnable = null
                            // 输入停顿后才入栈，undo 回退整段而非逐字符
                            // old 为空也要入栈：否则从空内容开始输入第一个字无法撤回回空初始态
                            if (old != null && old != newText) {
                                viewModel.pushUndoState(old, newText)
                            }
                        }
                        pendingRunnable = runnable
                        handler.postDelayed(runnable, Constants.UNDO_DEBOUNCE_MS)
                    }
                }
                etContent.addTextChangedListener(textWatcher)
            }

            btnUndo.alpha = if (state.canUndo) 1f else 0.4f
            btnRedo.alpha = if (state.canRedo) 1f else 0.4f
        } else {
            editorToolbar.visibility = View.GONE
            previewMode.visibility = View.VISIBLE
            editMode.visibility = View.GONE
            previewActions.visibility = View.VISIBLE

            // Reload record tags when entering preview mode
            if (state.record != null) {
                // Show title: explicit title always; auto-extract only when content is multi-line
                val titleToShow = state.record.displayTitle()
                if (titleToShow.isNullOrBlank()) {
                    tvTitle.visibility = View.GONE
                    dividerTitle.visibility = View.GONE
                } else {
                    tvTitle.visibility = View.VISIBLE
                    tvTitle.text = titleToShow
                    dividerTitle.visibility = View.VISIBLE
                }
                tvContentPreview.text = state.record.content

                // Tags
                tagsContainer.removeAllViews()
                for (tag in state.tags) {
                    val chip = TextView(this).apply {
                        text = tag.name
                        textSize = 11f
                        setTextColor(getColor(R.color.text_secondary))
                        background = getDrawable(R.drawable.bg_tag)
                        setPadding(20, 4, 20, 4)
                        val params = android.view.ViewGroup.MarginLayoutParams(
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                            android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                        )
                        params.marginEnd = 12
                        layoutParams = params
                    }
                    tagsContainer.addView(chip)
                }
            }
        }

        // Error
        if (state.error != null) {
            Toast.makeText(this, state.error, Toast.LENGTH_SHORT).show()
            viewModel.clearError()
        }

        // Saved — show once then clear
        if (state.saved) {
            Toast.makeText(this, getString(R.string.saved), Toast.LENGTH_SHORT).show()
            viewModel.clearSaved()
        }

        // Message — show once then clear（如「内容已存在，已更新到最新」）
        if (state.message != null) {
            Toast.makeText(this, state.message, Toast.LENGTH_SHORT).show()
            viewModel.clearMessage()
        }
    }

    private fun showTagPicker() {
        val record = viewModel.uiState.value.record ?: return
        val allTags = viewModel.uiState.value.allTags
        val recordTags = viewModel.uiState.value.tags
        val selectedIds = recordTags.map { it.id }.toMutableSet()
        val ctx = this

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

        // Tag list
        if (allTags.isEmpty()) {
            root.addView(TextView(ctx).apply {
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
                        val wasSelected = tag.id in selectedIds
                        if (wasSelected) selectedIds.remove(tag.id) else selectedIds.add(tag.id)
                        (getChildAt(0) as? android.widget.CheckBox)?.isChecked = !wasSelected
                        viewModel.setRecordTags(selectedIds.toList())
                    }
                }
                row.addView(android.widget.CheckBox(ctx).apply {
                    isChecked = tag.id in selectedIds
                    buttonTintMode = android.graphics.PorterDuff.Mode.MULTIPLY
                    isClickable = false; isFocusable = false
                })
                row.addView(TextView(ctx).apply {
                    text = tag.name
                    textSize = 15f
                    setTextColor(ctx.getColor(R.color.text_primary))
                    setPadding(4, 14, 24, 14)
                })
                root.addView(row)
            }
        }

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
                bottomSheet.dismiss()
                showCreateTagDialog { createdId ->
                    if (createdId > 0) {
                        selectedIds.add(createdId)
                        viewModel.setRecordTags(selectedIds.toList())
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
            setOnClickListener { bottomSheet.dismiss() }
        })
        root.addView(btnRow)

        bottomSheet.setContentView(root)
        bottomSheet.show()
    }

    private fun showCreateTagDialog(onCreated: (Long) -> Unit) {
        val input = EditText(this)
        input.hint = getString(R.string.input_group_name)
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.new_tag))
            .setView(input)
            .setPositiveButton(getString(R.string.confirm)) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    lifecycleScope.launch {
                        val id = tagRepo.createTag(name)
                        viewModel.refreshAllTags()
                        onCreated(id)
                    }
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }

    private fun showWordPicker(sourceText: String) {
        val ctx = this
        val tokens = WordSegmentUtils.tokenizeWords(sourceText).toMutableList()
        val selectedIndices = mutableSetOf<Int>()

        val bottomSheet = BottomSheetDialog(ctx)
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 8)
        }

        // Header: title + 逐字 Switch
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(24, 16, 16, 12)
        }
        header.addView(TextView(ctx).apply {
            text = getString(R.string.word_pick)
            textSize = 18f
            setTextColor(ctx.getColor(R.color.text_primary))
            (layoutParams as? LinearLayout.LayoutParams)?.weight = 1f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        header.addView(TextView(ctx).apply {
            text = getString(R.string.word_picker_by_char)
            textSize = 13f
            setTextColor(ctx.getColor(R.color.text_secondary))
            setPadding(0, 0, 6, 0)
        })
        val charSwitch = SwitchMaterial(ctx).apply {
            isChecked = false
            setOnCheckedChangeListener { _, isChecked ->
                val newTokens = if (isChecked) {
                    WordSegmentUtils.tokenizeByChar(sourceText)
                } else {
                    WordSegmentUtils.tokenizeWords(sourceText)
                }
                tokens.clear()
                tokens.addAll(newTokens)
                selectedIndices.clear()
                rebuildTokens(root, tokens, selectedIndices)
            }
        }
        header.addView(charSwitch)
        root.addView(header)

        // Token chips area with long-press batch selection
        val handler = Handler(Looper.getMainLooper())
        val swipeState = object {
            var batchMode = false      // true after long-press
            var selectMode = false     // true=select, false=deselect
            val touched = mutableSetOf<Int>()
            var startX = 0f; var startY = 0f
        }
        var longPressRunnable: Runnable? = null

        // Toggle a single token (tap behavior)
        fun toggleIndex(i: Int) {
            if (i in selectedIndices) selectedIndices.remove(i) else selectedIndices.add(i)
            rebuildTokens(root, tokens, selectedIndices)
        }

        val scrollView = ScrollView(ctx).apply {
            val lp = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1f
            )
            layoutParams = lp
            setPadding(16, 8, 16, 8)
        }
        val flexbox = FlexboxLayout(ctx).apply {
            flexDirection = com.google.android.flexbox.FlexDirection.ROW
            flexWrap = com.google.android.flexbox.FlexWrap.WRAP
            alignItems = com.google.android.flexbox.AlignItems.CENTER
        }
        for ((index, token) in tokens.withIndex()) {
            flexbox.addView(createTokenChip(ctx, token, index, selectedIndices))
        }

        // Touch handler: tap toggles single, long-press enters batch select, vertical scroll passes through
        flexbox.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    swipeState.startX = event.x; swipeState.startY = event.y
                    swipeState.batchMode = false
                    swipeState.touched.clear()
                    val child = findChipAt(flexbox, event.x, event.y)
                    val downIdx = child?.let { flexbox.indexOfChild(it) } ?: -1

                    // Start long-press timer
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    val r = Runnable {
                        if (downIdx >= 0) {
                            swipeState.batchMode = true
                            swipeState.selectMode = downIdx !in selectedIndices
                            swipeState.touched.add(downIdx)
                            if (swipeState.selectMode) selectedIndices.add(downIdx) else selectedIndices.remove(downIdx)
                            (child as? TextView)?.let { applyChipStyle(it, downIdx in selectedIndices) }
                            // Claim gesture so ScrollView won't scroll during drag-select
                            v.parent.requestDisallowInterceptTouchEvent(true)
                        }
                    }
                    longPressRunnable = r
                    handler.postDelayed(r, Constants.WORD_PICKER_LONG_PRESS_MS)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!swipeState.batchMode) {
                        // Not yet long-pressed: if moved, cancel long-press (let ScrollView scroll)
                        val dx = Math.abs(event.x - swipeState.startX)
                        val dy = Math.abs(event.y - swipeState.startY)
                        if (dx > 20f || dy > 20f) {
                            longPressRunnable?.let { handler.removeCallbacks(it) }
                            longPressRunnable = null
                        }
                        return@setOnTouchListener true
                    }
                    // Batch select: highlight chips the finger passes over
                    val child = findChipAt(flexbox, event.x, event.y)
                    if (child != null) {
                        val idx = flexbox.indexOfChild(child)
                        if (idx >= 0 && idx !in swipeState.touched) {
                            swipeState.touched.add(idx)
                            if (swipeState.selectMode) selectedIndices.add(idx) else selectedIndices.remove(idx)
                            (child as? TextView)?.let { applyChipStyle(it, idx in selectedIndices) }
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressRunnable?.let { handler.removeCallbacks(it) }
                    longPressRunnable = null
                    val wasBatch = swipeState.batchMode
                    swipeState.batchMode = false
                    swipeState.touched.clear()
                    v.parent.requestDisallowInterceptTouchEvent(false)

                    if (wasBatch) {
                        // End of batch selection
                        rebuildTokens(root, tokens, selectedIndices)
                    } else {
                        // It was a tap (no long-press, no significant movement)
                        val dx = Math.abs(event.x - swipeState.startX)
                        val dy = Math.abs(event.y - swipeState.startY)
                        if (dx < 20f && dy < 20f) {
                            val child = findChipAt(flexbox, event.x, event.y)
                            val idx = child?.let { flexbox.indexOfChild(it) } ?: -1
                            if (idx >= 0) toggleIndex(idx)
                        }
                    }
                    true
                }
                else -> true
            }
        }
        scrollView.addView(flexbox)
        root.addView(scrollView)

        // Bottom bar
        val bottomBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER
            setPadding(16, 12, 16, 20)
        }
        bottomBar.addView(buildBottomButton(ctx, getString(R.string.word_picker_select_all), false) {
            selectedIndices.clear()
            selectedIndices.addAll(tokens.indices)
            rebuildTokens(root, tokens, selectedIndices)
        })
        bottomBar.addView(buildBottomButton(ctx, getString(R.string.word_picker_clear), false) {
            selectedIndices.clear()
            rebuildTokens(root, tokens, selectedIndices)
        })
        bottomBar.addView(buildBottomButton(ctx, getString(R.string.word_picker_copy), true) {
            val selectedText = tokens.filterIndexed { i, _ -> i in selectedIndices }.joinToString("")
            if (selectedText.isNotEmpty()) {
                ClipboardUtils.copy(ctx, selectedText, "word_pick")
                Toast.makeText(ctx, getString(R.string.word_picker_copied), Toast.LENGTH_SHORT).show()
                bottomSheet.dismiss()
            }
        })
        root.addView(bottomBar)

        bottomSheet.setContentView(root)

        // Disable drag-to-dismiss to prevent scroll conflict
        bottomSheet.setOnShowListener { dialog ->
            val sheet = (dialog as BottomSheetDialog).findViewById<View>(
                com.google.android.material.R.id.design_bottom_sheet
            )
            sheet?.let {
                val behavior = BottomSheetBehavior.from(it)
                behavior.isDraggable = false
            }
        }
        bottomSheet.show()
    }

    private fun createTokenChip(
        ctx: android.content.Context,
        token: String,
        index: Int,
        selectedIndices: MutableSet<Int>
    ): TextView {
        val isSelected = index in selectedIndices
        return TextView(ctx).apply {
            text = token
            textSize = 15f
            setTextColor(if (isSelected) ctx.getColor(R.color.white) else ctx.getColor(R.color.text_primary))
            background = if (isSelected) ctx.getDrawable(R.drawable.bg_chip_selected)
                else ctx.getDrawable(R.drawable.bg_chip)
            setPadding(16, 8, 16, 8)
            val params = FlexboxLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                setMargins(4, 6, 4, 6)
            }
            layoutParams = params
            // Not clickable — tap/long-press handled by the FlexboxLayout touch listener
            isClickable = false
        }
    }

    private fun rebuildTokens(root: LinearLayout, tokens: List<String>, selectedIndices: MutableSet<Int>) {
        val scrollView = root.getChildAt(1) as? ScrollView ?: return
        val flexbox = scrollView.getChildAt(0) as? FlexboxLayout ?: return
        flexbox.removeAllViews()
        val ctx = root.context
        for ((index, token) in tokens.withIndex()) {
            flexbox.addView(createTokenChip(ctx, token, index, selectedIndices))
        }
    }

    /** Update a single chip's appearance without recreating views. */
    private fun applyChipStyle(chip: TextView, isSelected: Boolean) {
        chip.setTextColor(
            if (isSelected) chip.context.getColor(R.color.white)
            else chip.context.getColor(R.color.text_primary)
        )
        chip.background = if (isSelected) chip.context.getDrawable(R.drawable.bg_chip_selected)
            else chip.context.getDrawable(R.drawable.bg_chip)
    }

    /** Find the chip child view at the given (x, y) within the FlexboxLayout. */
    private fun findChipAt(flexbox: FlexboxLayout, x: Float, y: Float): View? {
        for (i in 0 until flexbox.childCount) {
            val child = flexbox.getChildAt(i)
            if (x >= child.left && x <= child.right && y >= child.top && y <= child.bottom) {
                return child
            }
        }
        return null
    }

    private fun buildBottomButton(
        ctx: android.content.Context,
        label: String,
        isAccent: Boolean,
        onClick: () -> Unit
    ): TextView {
        return TextView(ctx).apply {
            text = label
            textSize = 15f
            gravity = android.view.Gravity.CENTER
            setTextColor(if (isAccent) ctx.getColor(R.color.white) else ctx.getColor(R.color.accent))
            if (isAccent) {
                setBackgroundColor(ctx.getColor(R.color.accent))
            } else {
                background = ctx.getDrawable(R.drawable.bg_chip)
            }
            setPadding(24, 12, 24, 12)
            val params = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f
            ).apply {
                setMargins(6, 0, 6, 0)
            }
            layoutParams = params
            setOnClickListener { onClick() }
        }
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        handleBackPress()
    }

    private fun handleBackPress() {
        val state = viewModel.uiState.value
        if (state.editing && hasUnsavedChanges(state)) {
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.tip))
                .setMessage(getString(R.string.unsaved_back_msg))
                .setPositiveButton(getString(R.string.confirm_back)) { _, _ -> onBackPressedDispatcher.onBackPressed() }
                .setNegativeButton(getString(R.string.continue_edit), null)
                .show()
        } else {
            onBackPressedDispatcher.onBackPressed()
        }
    }

    /** 是否有未保存改动：内容或标题任一与库内不同（含清空内容/标题）。 */
    private fun hasUnsavedChanges(state: DetailUiState): Boolean =
        state.editText != (state.record?.content ?: "") ||
            state.editTitle != (state.record?.title ?: "")
}
