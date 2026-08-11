package com.starrynight.paperkite.ui.favorites

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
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

class FavoritesFragment : Fragment() {
    private val viewModel = FavoritesViewModel()
    private lateinit var adapter: ClipItemAdapter
    private var editMode = false
    private val selectedIds = mutableSetOf<Long>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_favorites, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val rv = view.findViewById<RecyclerView>(R.id.rv_records)
        rv.layoutManager = LinearLayoutManager(requireContext())

        adapter = ClipItemAdapter(
            onItemTap = { record ->
                if (!editMode) {
                    val bundle = Bundle()
                    bundle.putLong("record_id", record.id)
                    findNavController().navigate(R.id.detailActivity, bundle)
                }
            },
            onItemDoubleTap = { record -> if (!editMode) copyRecord(record) },
            onItemLongPress = { record -> if (!editMode) showItemMenu(record) },
            onCheckToggle = { id -> toggleSelection(view, id) }
        )
        rv.adapter = adapter

        view.findViewById<View>(R.id.btn_edit_mode).setOnClickListener {
            toggleEditMode(view)
        }

        // Batch actions
        view.findViewById<View>(R.id.btn_unfav_batch).setOnClickListener {
            if (selectedIds.isNotEmpty()) {
                viewModel.batchUnfavorite(selectedIds.toList())
                Toast.makeText(requireContext(), "已取消收藏 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
                toggleEditMode(view)
            }
        }
        view.findViewById<View>(R.id.btn_delete_batch).setOnClickListener {
            if (selectedIds.isNotEmpty()) {
                viewModel.batchSoftDelete(selectedIds.toList())
                Toast.makeText(requireContext(), "已移至回收站 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
                toggleEditMode(view)
            }
        }

        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                val items = state.records.map { r ->
                    ClipItemData(
                        record = r,
                        tags = state.recordTags[r.id] ?: emptyList(),
                        isSelected = selectedIds.contains(r.id)
                    )
                }
                adapter.submitList(items)
                adapter.setEditMode(editMode)
            }
        }
    }

    private fun copyRecord(record: ClipRecord) {
        if (editMode) return
        val clipboard = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText("clipboard", record.content))
        Toast.makeText(requireContext(), "已复制", Toast.LENGTH_SHORT).show()
    }

    private fun showItemMenu(record: ClipRecord) {
        if (editMode) return
        val items = arrayOf("复制", "取消收藏", "编辑", "删除")
        MaterialAlertDialogBuilder(requireContext())
            .setItems(items) { _, which ->
                lifecycleScope.launch {
                    when (which) {
                        0 -> copyRecord(record)
                        1 -> {
                            viewModel.unfavorite(record.id)
                            Toast.makeText(requireContext(), "已取消收藏", Toast.LENGTH_SHORT).show()
                        }
                        2 -> {
                            val bundle = Bundle()
                            bundle.putLong("record_id", record.id)
                            bundle.putBoolean("edit_mode", true)
                            findNavController().navigate(R.id.detailActivity, bundle)
                        }
                        3 -> {
                            viewModel.softDelete(record.id)
                            Toast.makeText(requireContext(), "已移至回收站", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun toggleEditMode(view: View) {
        editMode = !editMode
        selectedIds.clear()
        view.findViewById<TextView>(R.id.btn_edit_mode).text = if (editMode) "完成" else "编辑"
        adapter.setEditMode(editMode)
        view.findViewById<View>(R.id.batch_actions).visibility =
            if (editMode) View.VISIBLE else View.GONE
        refreshList()
    }

    private fun toggleSelection(view: View, id: Long) {
        if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
        // Refresh list so DiffUtil picks up isSelected changes
        refreshList()
    }

    private fun refreshList() {
        val state = viewModel.uiState.value
        val items = state.records.map { r ->
            ClipItemData(
                record = r,
                tags = state.recordTags[r.id] ?: emptyList(),
                isSelected = selectedIds.contains(r.id)
            )
        }
        adapter.submitList(items)
        adapter.setEditMode(editMode)
    }

    override fun onResume() {
        super.onResume()
        viewModel.load()
    }
}
