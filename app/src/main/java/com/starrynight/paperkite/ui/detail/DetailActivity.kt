package com.starrynight.paperkite.ui.detail

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.R
import kotlinx.coroutines.launch

class DetailActivity : AppCompatActivity() {

    private val viewModel = DetailViewModel()
    private val tagRepo get() = com.starrynight.paperkite.PaperKiteApp.instance.tagRepository
    private var textWatcher: android.text.TextWatcher? = null
    private var titleWatcher: android.text.TextWatcher? = null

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
            if (state.editText.isNotEmpty() && state.editText != state.record?.content) {
                MaterialAlertDialogBuilder(this)
                    .setTitle("提示")
                    .setMessage("当前编辑内容尚未保存，确定要新建吗？")
                    .setPositiveButton("确定新建") { _, _ -> viewModel.newNote() }
                    .setNegativeButton("继续编辑", null)
                    .show()
            } else {
                viewModel.newNote()
            }
        }

        // Preview actions
        findViewById<View>(R.id.btn_copy).setOnClickListener {
            val content = viewModel.uiState.value.record?.content ?: ""
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("clipboard", content))
            Toast.makeText(this, "已复制", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.btn_tag).setOnClickListener { showTagPicker() }
        findViewById<View>(R.id.btn_edit).setOnClickListener { viewModel.startEdit() }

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

        if (newMode) {
            viewModel.startNew()
        } else if (recordId > 0) {
            viewModel.loadRecord(recordId, editMode)
        }
    }

    private fun undoWithSnapshot() {
        val state = viewModel.uiState.value
        if (state.canUndo) {
            viewModel.undo()
        }
    }

    private fun updateUI(state: DetailUiState) {
        val editorToolbar = findViewById<View>(R.id.editor_toolbar)
        val previewMode = findViewById<View>(R.id.preview_mode)
        val editMode = findViewById<View>(R.id.edit_mode)
        val previewActions = findViewById<View>(R.id.preview_actions)

        if (state.editing || state.isNew) {
            editorToolbar.visibility = View.VISIBLE
            previewMode.visibility = View.GONE
            editMode.visibility = View.VISIBLE
            previewActions.visibility = View.GONE

            // Title — set text without triggering watcher, then add watcher once
            val etTitle = findViewById<EditText>(R.id.et_title)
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

            val etContent = findViewById<EditText>(R.id.et_content)
            if (etContent.text.toString() != state.editText) {
                etContent.setText(state.editText)
                etContent.setSelection(state.editText.length)
            }
            // Only add TextWatcher once
            if (textWatcher == null) {
                textWatcher = object : android.text.TextWatcher {
                    private var beforeText = ""
                    override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {
                        beforeText = s?.toString() ?: ""
                    }
                    override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                        viewModel.onTextChanged(s?.toString() ?: "")
                    }
                    override fun afterTextChanged(s: android.text.Editable?) {
                        val newText = s?.toString() ?: ""
                        if (beforeText != newText && beforeText.isNotEmpty()) {
                            viewModel.pushUndoState(beforeText, newText)
                        }
                    }
                }
                etContent.addTextChangedListener(textWatcher)
            }

            findViewById<View>(R.id.btn_undo).alpha = if (state.canUndo) 1f else 0.4f
            findViewById<View>(R.id.btn_redo).alpha = if (state.canRedo) 1f else 0.4f
        } else {
            editorToolbar.visibility = View.GONE
            previewMode.visibility = View.VISIBLE
            editMode.visibility = View.GONE
            previewActions.visibility = View.VISIBLE

            // Reload record tags when entering preview mode
            if (state.record != null) {
                val tvTitle = findViewById<TextView>(R.id.tv_title_preview)
                val dividerTitle = findViewById<View>(R.id.divider_title)
                // Show title: explicit title always; auto-extract only when content is multi-line
                val content = state.record.content
                val firstLine = content.lines().firstOrNull { it.isNotBlank() }?.trim()
                val rest = content.trimStart().removePrefix(firstLine ?: "").trimStart('\n', '\r', ' ')
                val titleToShow = when {
                    state.record.title?.isNotBlank() == true -> state.record.title
                    firstLine != null && rest.isNotEmpty() -> firstLine.take(100)
                    else -> null
                }
                if (titleToShow.isNullOrBlank()) {
                    tvTitle.visibility = View.GONE
                    dividerTitle.visibility = View.GONE
                } else {
                    tvTitle.visibility = View.VISIBLE
                    tvTitle.text = titleToShow
                    dividerTitle.visibility = View.VISIBLE
                }
                findViewById<TextView>(R.id.tv_content_preview).text = state.record.content

                // Tags
                val tagsContainer = findViewById<View>(R.id.tags_preview) as android.view.ViewGroup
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
            Toast.makeText(this, "已保存", Toast.LENGTH_SHORT).show()
            viewModel.clearSaved()
        }
    }

    private fun showTagPicker() {
        val record = viewModel.uiState.value.record ?: return
        val allTags = viewModel.uiState.value.allTags
        val recordTags = viewModel.uiState.value.tags
        val selectedIds = recordTags.map { it.id }.toMutableSet()

        val builder = AlertDialog.Builder(this)
        builder.setTitle("管理标签")

        val items = allTags.map { tag ->
            if (tag.id in selectedIds) "[x] ${tag.name}" else "[ ] ${tag.name}"
        }.toMutableList()
        items.add("+ 新建标签")

        builder.setItems(Array(items.size) { items[it] }) { _, which ->
            if (which == allTags.size) {
                showCreateTagDialog {
                    if (it > 0) selectedIds.add(it)
                    showTagPicker()
                }
            } else {
                val tag = allTags[which]
                if (tag.id in selectedIds) selectedIds.remove(tag.id) else selectedIds.add(tag.id)
                viewModel.setRecordTags(selectedIds.toList())
            }
        }
        builder.show()
    }

    private fun showCreateTagDialog(onCreated: (Long) -> Unit) {
        val input = EditText(this)
        input.hint = "输入标签名称"
        MaterialAlertDialogBuilder(this)
            .setTitle("新建标签")
            .setView(input)
            .setPositiveButton("确定") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    lifecycleScope.launch {
                        val id = tagRepo.createTag(name)
                        viewModel.refreshAllTags()
                        onCreated(id)
                    }
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() {
        handleBackPress()
    }

    private fun handleBackPress() {
        val state = viewModel.uiState.value
        if (state.editing && state.editText.isNotEmpty() &&
            state.editText != (state.record?.content ?: "")) {
            MaterialAlertDialogBuilder(this)
                .setTitle("提示")
                .setMessage("当前编辑内容尚未保存，确定要返回吗？")
                .setPositiveButton("确定返回") { _, _ -> onBackPressedDispatcher.onBackPressed() }
                .setNegativeButton("继续编辑", null)
                .show()
        } else {
            onBackPressedDispatcher.onBackPressed()
        }
    }
}
