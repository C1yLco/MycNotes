package com.philkes.notallyx.presentation.activity.main.fragment

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.Folder
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesTypeFilter
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesViewModel
import org.koin.androidx.viewmodel.ext.android.viewModel

class NotesOverviewFragment : NotesFragment() {

    private companion object {
        const val SAVED_TYPE_FILTER = "overview_type_filter"
    }

    private val notesViewModel: NotesViewModel by viewModel()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (savedInstanceState != null) {
            notesViewModel.selectTypeFilter(
                NotesTypeFilter.restore(savedInstanceState.getString(SAVED_TYPE_FILTER))
            )
        }
        super.onViewCreated(view, savedInstanceState)
        model.setFolder(Folder.NOTES)
        bindNotesTypeFilter()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(SAVED_TYPE_FILTER, notesViewModel.selectedTypeFilter.value.name)
    }

    private fun bindNotesTypeFilter() {
        val views = binding ?: return
        val group = views.OverviewTypeFilter
        val chips =
            mapOf(
                R.id.overview_filter_all to NotesTypeFilter.ALL,
                R.id.overview_filter_notes to NotesTypeFilter.NOTES,
                R.id.overview_filter_tasks to NotesTypeFilter.TASKS,
            )
        fun checkedId() =
            chips.entries.first { it.value == notesViewModel.selectedTypeFilter.value }.key
        group.check(checkedId())
        group.visibility = View.VISIBLE
        val margins = group.layoutParams as ViewGroup.MarginLayoutParams
        val baseStart = margins.marginStart
        val baseEnd = margins.marginEnd
        ViewCompat.setOnApplyWindowInsetsListener(group) { view, insets ->
            val safe =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            val rtl = view.layoutDirection == View.LAYOUT_DIRECTION_RTL
            val start = baseStart + if (rtl) safe.right else safe.left
            val end = baseEnd + if (rtl) safe.left else safe.right
            val current = view.layoutParams as ViewGroup.MarginLayoutParams
            if (current.marginStart != start || current.marginEnd != end) {
                view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                    marginStart = start
                    marginEnd = end
                }
            }
            insets
        }
        ViewCompat.requestApplyInsets(group)
        group.setOnCheckedStateChangeListener { _, checked ->
            val selected = checked.singleOrNull()?.let(chips::get)
            when {
                selected == null || model.actionMode.isLoading() -> group.check(checkedId())
                selected == notesViewModel.selectedTypeFilter.value -> Unit
                else -> {
                    if (model.actionMode.isEnabled()) model.actionMode.close(true)
                    notesViewModel.selectTypeFilter(selected)
                    views.MainListView.stopScroll()
                    views.MainListView.scrollToPosition(0)
                }
            }
        }
    }

    override fun getFlow() = notesViewModel.baseNotes

    override fun getBackground() = R.drawable.notebook
}
