package com.starrynight.paperkite.ui.recycle

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.starrynight.paperkite.R
import com.starrynight.paperkite.data.db.entity.ClipRecord
import com.starrynight.paperkite.ui.common.ClipItemAdapter
import com.starrynight.paperkite.ui.common.ClipItemData
import com.starrynight.paperkite.ui.common.FastScrollBar
import kotlinx.coroutines.launch

class RecycleBinFragment : Fragment() {
    private val viewModel: RecycleBinViewModel by viewModels()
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
        view.findViewById<FastScrollBar>(R.id.fast_scroll_bar).attachTo(rv)

        view.findViewById<TextView>(R.id.btn_clear_all).setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(getString(R.string.clear_trash))
                .setMessage(getString(R.string.clear_trash_msg))
                .setPositiveButton(getString(R.string.clear_all)) { _, _ ->
                    lifecycleScope.launch {
                        viewModel.clearAll()
                        Toast.makeText(requireContext(), getString(R.string.trash_cleared), Toast.LENGTH_SHORT).show()
                    }
                }
                .setNegativeButton(getString(R.string.cancel), null)
                .show()
        }

        view.findViewById<TextView>(R.id.btn_edit_mode).setOnClickListener {
            toggleEditMode(view)
        }

        viewLifecycleOwner.lifecycleScope.launch {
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
        view.findViewById<TextView>(R.id.btn_edit_mode).text = if (editMode) getString(R.string.done) else getString(R.string.edit)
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
                Toast.makeText(requireContext(), getString(R.string.restored_count, selectedIds.size), Toast.LENGTH_SHORT).show()
                toggleEditMode(view)
            }
        }
        view.findViewById<View>(R.id.btn_delete_all).setOnClickListener {
            if (selectedIds.isNotEmpty()) {
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle(getString(R.string.confirm_hard_delete))
                    .setMessage(getString(R.string.hard_delete_selected_msg, selectedIds.size))
                    .setPositiveButton(getString(R.string.delete)) { _, _ ->
                        viewModel.batchHardDelete(selectedIds.toList())
                        Toast.makeText(requireContext(), getString(R.string.hard_deleted_count, selectedIds.size), Toast.LENGTH_SHORT).show()
                        toggleEditMode(view)
                    }
                    .setNegativeButton(getString(R.string.cancel), null)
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
            .setItems(arrayOf(getString(R.string.restore), getString(R.string.restore_keep_position), getString(R.string.hard_delete))) { _, which ->
                lifecycleScope.launch {
                    when (which) {
                        0 -> {
                            viewModel.restore(record.id)
                            Toast.makeText(requireContext(), getString(R.string.restored), Toast.LENGTH_SHORT).show()
                        }
                        1 -> {
                            viewModel.restoreKeepPosition(record.id)
                            Toast.makeText(requireContext(), getString(R.string.restored_keep_position), Toast.LENGTH_SHORT).show()
                        }
                        2 -> {
                            MaterialAlertDialogBuilder(requireContext())
                                .setTitle(getString(R.string.confirm_hard_delete))
                                .setMessage(getString(R.string.hard_delete_confirm_msg))
                                .setPositiveButton(getString(R.string.delete)) { _, _ ->
                                    viewModel.hardDelete(record.id)
                                    Toast.makeText(requireContext(), getString(R.string.hard_deleted), Toast.LENGTH_SHORT).show()
                                }
                                .setNegativeButton(getString(R.string.cancel), null)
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
