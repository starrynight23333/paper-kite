package com.starrynight.paperkite.ui.search

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.ui.common.ClipItemAdapter
import com.starrynight.paperkite.ui.common.ClipItemData
import com.starrynight.paperkite.ui.common.FastScrollBar
import com.starrynight.paperkite.util.ClipboardUtils
import com.starrynight.paperkite.util.Constants
import kotlinx.coroutines.launch

class SearchFragment : Fragment() {

    private val viewModel: SearchViewModel by viewModels()
    private lateinit var adapter: ClipItemAdapter

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_search, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val etSearch = view.findViewById<EditText>(R.id.et_search)
        val ivClear = view.findViewById<View>(R.id.iv_clear)
        val btnCancel = view.findViewById<View>(R.id.btn_cancel)
        val historySection = view.findViewById<View>(R.id.history_section)
        val rvResults = view.findViewById<RecyclerView>(R.id.rv_results)

        rvResults.layoutManager = LinearLayoutManager(requireContext())
        adapter = ClipItemAdapter(
            onItemTap = { record -> copyRecord(record) },
            onItemLongPress = { record -> showItemMenu(record) }
        )
        rvResults.adapter = adapter
        view.findViewById<FastScrollBar>(R.id.fast_scroll_bar).attachTo(rvResults)

        // Search input
        etSearch.requestFocus()
        etSearch.setOnEditorActionListener { _, _, _ ->
            val kw = etSearch.text.toString()
            if (kw.isNotBlank()) viewModel.doSearch(kw)
            true
        }

        // Watch text changes
        lifecycleScope.launch {
            // Simple approach: observe every keystroke
            etSearch.addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                    val kw = s?.toString() ?: ""
                    viewModel.onKeywordChanged(kw)
                    ivClear.visibility = if (kw.isNotEmpty()) View.VISIBLE else View.GONE
                }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }

        btnCancel.setOnClickListener { findNavController().navigateUp() }

        // 清除输入框（之前只控制图标显隐，没绑点击）
        ivClear.setOnClickListener {
            etSearch.setText("")
            etSearch.requestFocus()
        }

        // 清空搜索历史（之前布局里有按钮但从未绑定）
        view.findViewById<View>(R.id.btn_clear_history).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.clear_search_history_title))
                .setMessage(getString(R.string.clear_search_history_msg))
                .setPositiveButton(getString(R.string.clear_history)) { _, _ -> viewModel.clearHistory() }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }

        // Observe state
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                adapter.setHighlightKeyword(state.keyword)

                if (state.keyword.isNotEmpty()) {
                    historySection.visibility = View.GONE
                    rvResults.visibility = View.VISIBLE
                    val items = state.results.map { r ->
                        ClipItemData(
                            record = r,
                            tags = state.recordTags[r.id] ?: emptyList()
                        )
                    }
                    adapter.submitList(items)
                    adapter.footerText =
                        if (state.results.size >= Constants.SEARCH_RESULT_LIMIT)
                            getString(R.string.search_limit_hint) else null
                } else {
                    rvResults.visibility = View.GONE
                    historySection.visibility = if (state.history.isNotEmpty()) View.VISIBLE else View.GONE
                    updateHistoryUI(view, state.history)
                }
            }
        }
    }

    private fun updateHistoryUI(view: View, history: List<String>) {
        val container = view.findViewById<com.google.android.flexbox.FlexboxLayout>(R.id.history_container)
        container?.removeAllViews()
        for (item in history.take(Constants.SEARCH_HISTORY_MAX)) {
            val chip = TextView(requireContext()).apply {
                text = item
                textSize = 13f
                setTextColor(requireContext().getColor(R.color.text_secondary))
                background = requireContext().getDrawable(R.drawable.bg_chip)
                setPadding(24, 8, 24, 8)
                val params = com.google.android.flexbox.FlexboxLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
                params.setMargins(0, 0, 16, 16)
                layoutParams = params
                setOnClickListener {
                    viewModel.doSearch(item)
                    val etSearch = view.findViewById<EditText>(R.id.et_search)
                    etSearch.setText(item)
                }
                setOnLongClickListener {
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle(getString(R.string.delete_search_history_title))
                        .setMessage(getString(R.string.delete_search_history_msg, item))
                        .setPositiveButton(getString(R.string.delete)) { _, _ -> viewModel.removeHistoryItem(item) }
                        .setNegativeButton(getString(R.string.cancel), null)
                        .show()
                    true
                }
            }
            container?.addView(chip)
        }
    }

    private fun copyRecord(record: ClipRecord) {
        ClipboardUtils.copyFromHistory(requireContext(), record.content, "clipboard")
        Toast.makeText(requireContext(), getString(R.string.copied), Toast.LENGTH_SHORT).show()
    }

    private fun showItemMenu(record: ClipRecord) {
        val items = arrayOf(getString(R.string.copy), getString(R.string.edit), getString(R.string.favorite), getString(R.string.manage_tags), getString(R.string.delete))
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                lifecycleScope.launch {
                    val repo = com.starrynight.paperkite.PaperKiteApp.instance.clipRepository
                    when (which) {
                        0 -> copyRecord(record)
                        1 -> {
                            val bundle = Bundle()
                            bundle.putLong("record_id", record.id)
                            bundle.putBoolean("edit_mode", true)
                            findNavController().navigate(R.id.detailActivity, bundle)
                        }
                        2 -> {
                            repo.toggleFavorite(record.id, !record.isFavorite)
                            viewModel.doSearch(viewModel.uiState.value.keyword)
                            Toast.makeText(requireContext(), if (!record.isFavorite) getString(R.string.favorited) else getString(R.string.unfavorited), Toast.LENGTH_SHORT).show()
                        }
                        3 -> showTagPicker(record)
                        4 -> {
                            repo.softDelete(record.id)
                            viewModel.doSearch(viewModel.uiState.value.keyword)
                            Toast.makeText(requireContext(), getString(R.string.moved_to_trash), Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
    }

    /** 多选分组弹窗：勾选即生效，点「完成」后一次性落库并刷新结果。 */
    private fun showTagPicker(record: ClipRecord) {
        val tags = viewModel.uiState.value.tags
        if (tags.isEmpty()) {
            Toast.makeText(requireContext(), getString(R.string.no_groups_hint), Toast.LENGTH_SHORT).show()
            return
        }
        val selected = viewModel.uiState.value.recordTags[record.id]?.map { it.id }?.toMutableSet()
            ?: mutableSetOf()
        val names = tags.map { it.name }.toTypedArray()
        val checked = BooleanArray(tags.size) { tags[it].id in selected }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.manage_tags))
            .setMultiChoiceItems(names, checked) { _, which, isChecked ->
                val tag = tags[which]
                if (isChecked) selected.add(tag.id) else selected.remove(tag.id)
            }
            .setPositiveButton(getString(R.string.done)) { _, _ ->
                lifecycleScope.launch {
                    com.starrynight.paperkite.PaperKiteApp.instance.tagRepository
                        .setRecordTags(record.id, selected.toList())
                    viewModel.refreshTags()
                    viewModel.doSearch(viewModel.uiState.value.keyword, recordHistory = false)
                }
            }
            .setNegativeButton(getString(R.string.cancel), null)
            .show()
    }
}
