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
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.ui.common.ClipItemAdapter
import com.starrynight.paperkite.ui.common.ClipItemData
import kotlinx.coroutines.launch

class SearchFragment : Fragment() {

    private val viewModel = SearchViewModel()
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

        // Observe state
        lifecycleScope.launch {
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
        for (item in history.take(20)) {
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
            }
            container?.addView(chip)
        }
    }

    private fun copyRecord(record: ClipRecord) {
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("clipboard", record.content))
        Toast.makeText(requireContext(), "已复制", Toast.LENGTH_SHORT).show()
    }

    private fun showItemMenu(record: ClipRecord) {
        val items = arrayOf("复制", "编辑", "收藏", "管理标签", "删除")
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
                            Toast.makeText(requireContext(), if (!record.isFavorite) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                        }
                        3 -> {} // TODO: tag picker
                        4 -> {
                            repo.softDelete(record.id)
                            viewModel.doSearch(viewModel.uiState.value.keyword)
                            Toast.makeText(requireContext(), "已移至回收站", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
    }
}
