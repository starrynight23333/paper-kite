package com.starrynight.paperkite.ui.recycle

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.ui.common.ClipItemAdapter
import com.starrynight.paperkite.ui.common.ClipItemData
import kotlinx.coroutines.launch

class RecycleBinFragment : Fragment() {
    private val viewModel = RecycleBinViewModel()
    private lateinit var adapter: ClipItemAdapter
    private var editMode = false
    private val selectedIds = mutableSetOf<Long>()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_recycle, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val rv = view.findViewById<RecyclerView>(R.id.rv_records)
        rv.layoutManager = LinearLayoutManager(requireContext())

        adapter = ClipItemAdapter(
            onItemTap = { record -> if (!editMode) showItemAction(record) },
            onItemLongPress = { record -> showItemAction(record) },
            onCheckToggle = { id -> toggleSelection(id) }
        )
        rv.adapter = adapter

        view.findViewById<TextView>(R.id.btn_edit_mode).setOnClickListener {
            toggleEditMode(view)
        }

        lifecycleScope.launch {
            viewModel.uiState.collect { state ->
                val items = state.records.map { r ->
                    ClipItemData(record = r, isSelected = selectedIds.contains(r.id))
                }
                adapter.submitList(items)
                adapter.setEditMode(editMode)
            }
        }
    }

    private fun toggleEditMode(view: View) {
        editMode = !editMode
        selectedIds.clear()
        view.findViewById<TextView>(R.id.btn_edit_mode).text = if (editMode) "完成" else "编辑"
        adapter.setEditMode(editMode)

        if (editMode) {
            view.findViewById<View>(R.id.batch_actions).visibility = View.VISIBLE
        } else {
            view.findViewById<View>(R.id.batch_actions).visibility = View.GONE
        }
        refreshList()

        // Wire batch buttons
        view.findViewById<View>(R.id.btn_restore_all).setOnClickListener {
            if (selectedIds.isNotEmpty()) {
                viewModel.batchRestore(selectedIds.toList())
                Toast.makeText(requireContext(), "已恢复 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
                toggleEditMode(view)
            }
        }
        view.findViewById<View>(R.id.btn_delete_all).setOnClickListener {
            if (selectedIds.isNotEmpty()) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("确认彻底删除")
                    .setMessage("彻底删除 ${selectedIds.size} 条记录？无法恢复。")
                    .setPositiveButton("删除") { _, _ ->
                        viewModel.batchHardDelete(selectedIds.toList())
                        Toast.makeText(requireContext(), "已彻底删除 ${selectedIds.size} 条", Toast.LENGTH_SHORT).show()
                        toggleEditMode(view)
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
    }

    private fun toggleSelection(id: Long) {
        if (selectedIds.contains(id)) selectedIds.remove(id) else selectedIds.add(id)
        // Refresh list so DiffUtil picks up isSelected changes
        refreshList()
    }

    private fun refreshList() {
        val state = viewModel.uiState.value
        val items = state.records.map { r ->
            ClipItemData(record = r, isSelected = selectedIds.contains(r.id))
        }
        adapter.submitList(items)
        adapter.setEditMode(editMode)
    }

    private fun showItemAction(record: ClipRecord) {
        MaterialAlertDialogBuilder(requireContext())
            .setItems(arrayOf("恢复", "彻底删除")) { _, which ->
                lifecycleScope.launch {
                    when (which) {
                        0 -> {
                            viewModel.restore(record.id)
                            Toast.makeText(requireContext(), "已恢复", Toast.LENGTH_SHORT).show()
                        }
                        1 -> {
                            MaterialAlertDialogBuilder(requireContext())
                                .setTitle("确认彻底删除")
                                .setMessage("彻底删除后无法恢复，确定继续吗？")
                                .setPositiveButton("删除") { _, _ ->
                                    viewModel.hardDelete(record.id)
                                    Toast.makeText(requireContext(), "已彻底删除", Toast.LENGTH_SHORT).show()
                                }
                                .setNegativeButton("取消", null)
                                .show()
                        }
                    }
                }
            }
            .show()
    }

    override fun onResume() {
        super.onResume()
        viewModel.load()
    }
}
