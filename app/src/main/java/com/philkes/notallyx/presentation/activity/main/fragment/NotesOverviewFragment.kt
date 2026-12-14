package com.philkes.notallyx.presentation.activity.main.fragment

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
import androidx.core.view.updatePadding
import com.philkes.notallyx.R
import com.philkes.notallyx.data.model.Folder
import com.philkes.notallyx.presentation.dp
import com.philkes.notallyx.presentation.repeatOnLifecycleScope
import com.philkes.notallyx.presentation.setCompoundDrawableTint
import com.philkes.notallyx.presentation.view.main.page
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesTypeFilter
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesViewModel
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import org.koin.androidx.viewmodel.ext.android.activityViewModel

class NotesOverviewFragment : NotesFragment() {

    private val notesViewModel: NotesViewModel by activityViewModel()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        model.setFolder(Folder.NOTES)
        val views = binding ?: return
        val bar = views.OverviewNavigation
        val tabs =
            mapOf(
                R.id.overview_filter_tasks to NotesTypeFilter.TASKS,
                R.id.overview_filter_notes to NotesTypeFilter.NOTES,
                R.id.overview_filter_all to NotesTypeFilter.ALL,
            )
        // The activity already insets the host at the bottom.
        ViewCompat.setOnApplyWindowInsetsListener(views.root) { _, insets ->
            val safe =
                insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
            bar.updatePadding(left = safe.left, right = safe.right)
            views.MainListView.updatePadding(left = 12.dp + safe.left, right = 12.dp + safe.right)
            insets
        }
        ViewCompat.requestApplyInsets(views.root)
        bar.setOnCheckedChangeListener { _, id ->
            val selected = tabs[id] ?: return@setOnCheckedChangeListener
            val current = notesViewModel.selectedTypeFilter.value
            if (selected == current) return@setOnCheckedChangeListener
            if (model.actionMode.isLoading() || model.actionMode.isEnabled()) {
                bar.check(tabs.entries.first { it.value == current }.key)
                return@setOnCheckedChangeListener
            }
            notesViewModel.selectTypeFilter(selected)
            views.MainListView.stopScroll()
            views.MainListView.scrollToPosition(0)
        }
        viewLifecycleOwner.repeatOnLifecycleScope {
            launch { model.actionMode.enabled.collect { bar.isVisible = !it } }
            launch {
                notesViewModel.selectedTypeFilter.collect { filter ->
                    val page = filter.page
                    val accent = page.accent(requireContext())
                    tabs.forEach { (id, type) ->
                        val active = filter == type
                        if (active) bar.check(id)
                        requireNotNull(bar.findViewById<RadioButton>(id)).apply {
                            val tint =
                                if (active) accent else context.getColor(R.color.design_secondary_text)
                            setBackgroundColor(
                                if (active) ColorUtils.setAlphaComponent(accent, 28)
                                else Color.TRANSPARENT
                            )
                            setTextColor(tint)
                            setCompoundDrawableTint(tint)
                            setTypeface(null, if (active) Typeface.BOLD else Typeface.NORMAL)
                        }
                    }
                    views.OverviewEmpty.apply {
                        setText(page.empty)
                        val icon = context.getDrawable(page.icon)?.mutate()
                        icon?.setBounds(0, 0, 64.dp, 64.dp)
                        icon?.setTint(accent)
                        setCompoundDrawables(null, icon, null, null)
                    }
                    views.MainListView.updatePadding(
                        bottom = if (filter == NotesTypeFilter.ALL) 160.dp else 88.dp
                    )
                    notesAdapter?.overviewPage = page
                }
            }
        }
    }

    override fun getFlow() =
        notesViewModel.baseNotes.onEach { binding?.OverviewEmpty?.isVisible = it.isEmpty() }

    override fun getBackground() = 0
}
