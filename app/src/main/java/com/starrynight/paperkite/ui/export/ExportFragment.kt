package com.starrynight.paperkite.ui.export

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.starrynight.paperkite.R
import kotlinx.coroutines.launch

class ExportFragment : Fragment() {

    private val viewModel = ExportViewModel()

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let { viewModel.importJson(requireContext(), it) }
    }

    private var selectedTagId: Long? = null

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
            val tagId = if (chipGroup.checkedChipId == R.id.chip_tag) selectedTagId else null
            viewModel.exportTxt(requireContext(), tagId)
        }

        view.findViewById<View>(R.id.btn_export_json).setOnClickListener {
            val tagId = if (chipGroup.checkedChipId == R.id.chip_tag) selectedTagId else null
            viewModel.exportJson(requireContext(), tagId)
        }

        view.findViewById<View>(R.id.btn_export_logs).setOnClickListener {
            viewModel.exportLogs(requireContext())
        }

        view.findViewById<View>(R.id.btn_import).setOnClickListener {
            importLauncher.launch(arrayOf("application/json"))
        }

        lifecycleScope.launch {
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

    private fun rebuildTagChips(container: ViewGroup, state: ExportUiState) {
        container.removeAllViews()
        for (tag in state.allTags) {
            val chip = Chip(requireContext()).apply {
                text = tag.name
                isCheckable = true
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
}
