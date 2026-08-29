package com.starrynight.paperkite.ui.export

import android.app.Activity
import android.app.Dialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.starrynight.paperkite.R
import com.starrynight.paperkite.util.ExportUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class ExportFragment : Fragment() {

    private val viewModel: ExportViewModel by viewModels()

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importJson(requireContext(), it) }
    }

    private val txtFileLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { loadTxtIntoDialog(it) }
    }

    private var selectedTagId: Long? = null
    private var importDialog: Dialog? = null

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_export, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val chipGroup = view.findViewById<ChipGroup>(R.id.chip_scope)
        val tagContainer = view.findViewById<ViewGroup>(R.id.tag_chip_container)
        chipGroup.check(R.id.chip_all)

        chipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            tagContainer.visibility = if (checkedIds.contains(R.id.chip_tag)) View.VISIBLE else View.GONE
            if (!checkedIds.contains(R.id.chip_tag)) selectedTagId = null
        }

        view.findViewById<View>(R.id.btn_export_txt).setOnClickListener {
            val scope = resolveScope() ?: return@setOnClickListener
            viewModel.exportTxt(requireContext(), scope.first, scope.second)
        }

        view.findViewById<View>(R.id.btn_export_json).setOnClickListener {
            val scope = resolveScope() ?: return@setOnClickListener
            viewModel.exportJson(requireContext(), scope.first, scope.second)
        }

        view.findViewById<View>(R.id.btn_import).setOnClickListener {
            importLauncher.launch(arrayOf("application/json"))
        }

        view.findViewById<View>(R.id.btn_import_text).setOnClickListener {
            showImportTextDialog(null)
        }

        view.findViewById<View>(R.id.btn_import_txt).setOnClickListener {
            txtFileLauncher.launch(arrayOf("text/plain"))
        }

        view.findViewById<View>(R.id.btn_open_dir).setOnClickListener {
            ExportUtils.openDownloadsDirectory(requireContext())
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                if (state.message != null) {
                    Toast.makeText(requireContext(), state.message, Toast.LENGTH_LONG).show()
                    viewModel.clearMessage()
                }
                // Rebuild tag chips when tags load
                if (state.allTags.isNotEmpty()) {
                    rebuildTagChips(tagContainer, state)
                }
            }
        }
    }

    /** 读取 txt 文件内容后填充进导入对话框，让用户确认拆分方式再导入。 */
    private fun loadTxtIntoDialog(uri: Uri) {
        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val text = withContext(Dispatchers.IO) {
                    val stream = requireContext().contentResolver.openInputStream(uri)
                        ?: throw Exception(getString(R.string.cannot_read_file))
                    stream.bufferedReader().use { it.readText() }
                }
                showImportTextDialog(text)
            } catch (e: Exception) {
                Toast.makeText(requireContext(), getString(R.string.import_failed, e.message), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** 弹出批量文本导入对话框：粘贴/预填文本 → 选拆分方式 → 预览条数 → 确认导入。 */
    private fun showImportTextDialog(prefill: String?) {
        val dialogView = layoutInflater.inflate(R.layout.dialog_import_text, null)
        val editText = dialogView.findViewById<EditText>(R.id.edit_text)
        val chipGroup = dialogView.findViewById<ChipGroup>(R.id.chip_split)
        val editSeparator = dialogView.findViewById<EditText>(R.id.edit_separator)
        val textPreview = dialogView.findViewById<TextView>(R.id.text_preview)

        editText.setText(prefill ?: "")

        fun currentMode(): ExportUtils.TextSplitMode = when (chipGroup.checkedChipId) {
            R.id.chip_custom -> ExportUtils.TextSplitMode.CUSTOM
            R.id.chip_blank -> ExportUtils.TextSplitMode.BLANK
            else -> ExportUtils.TextSplitMode.LINE
        }

        fun updatePreview() {
            val mode = currentMode()
            val sep = editSeparator.text?.toString()
            val count = ExportUtils.splitTextToItems(editText.text?.toString() ?: "", mode, sep).size
            textPreview.text = getString(R.string.will_import_count, count)
        }

        chipGroup.setOnCheckedStateChangeListener { _, _ ->
            editSeparator.visibility = if (chipGroup.checkedChipId == R.id.chip_custom) View.VISIBLE else View.GONE
            updatePreview()
        }
        editText.doAfterTextChanged { updatePreview() }
        editSeparator.doAfterTextChanged { updatePreview() }

        val dialog = Dialog(requireContext())
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)
        dialog.setContentView(dialogView)
        dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        importDialog = dialog
        dialog.setOnDismissListener { importDialog = null }

        dialogView.findViewById<View>(R.id.btn_cancel).setOnClickListener { dialog.dismiss() }
        dialogView.findViewById<View>(R.id.btn_confirm).setOnClickListener {
            val text = editText.text?.toString() ?: ""
            val mode = currentMode()
            val sep = editSeparator.text?.toString()
            viewModel.importText(text, mode, sep)
            dialog.dismiss()
        }
        dialog.show()
        updatePreview()
    }

    /** 根据选中的范围 chip 返回 (tagId, favoritesOnly)；选了「按分组」却未选具体分组时返回 null 并提示。 */
    private fun resolveScope(): Pair<Long?, Boolean>? {
        val checkedId = view?.findViewById<ChipGroup>(R.id.chip_scope)?.checkedChipId
        return when (checkedId) {
            R.id.chip_tag -> {
                if (selectedTagId == null) {
                    Toast.makeText(requireContext(), getString(R.string.select_group_first), Toast.LENGTH_SHORT).show()
                    null
                } else {
                    selectedTagId to false
                }
            }
            R.id.chip_favorites -> null to true
            else -> null to false
        }
    }

    private fun rebuildTagChips(container: ViewGroup, state: ExportUiState) {
        container.removeAllViews()
        for (tag in state.allTags) {
            val chip = Chip(requireContext()).apply {
                text = tag.name
                isCheckable = true
                // 导出/导入后 collect 会重建 chip，这里按 selectedTagId 恢复选中态，
                // 避免「视觉未选中但 selectedTagId 残留」导致后续导出范围与 UI 不符。
                isChecked = (selectedTagId == tag.id)
                setOnCheckedChangeListener { _, isChecked ->
                    selectedTagId = if (isChecked) tag.id else null
                }
            }
            container.addView(chip)
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.loadTags()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        // 对话框持有 Activity 上下文，不随 View 销毁而自动关闭，手动 dismiss 防旋转/销毁泄漏
        importDialog?.dismiss()
        importDialog = null
    }
}
