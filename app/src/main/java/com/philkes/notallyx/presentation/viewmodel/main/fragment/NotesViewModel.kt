package com.philkes.notallyx.presentation.viewmodel.main.fragment

import android.app.Application
import androidx.lifecycle.viewModelScope
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.Folder
import com.philkes.notallyx.data.model.Item
import com.philkes.notallyx.presentation.createItemsFromNotes
import com.philkes.notallyx.presentation.viewmodel.BaseViewModel
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class NotesViewModel(app: Application, preferences: NotallyXPreferences) :
    BaseViewModel(app, preferences) {

    private val typeFilter = MutableStateFlow(NotesTypeFilter.ALL)
    internal val selectedTypeFilter: StateFlow<NotesTypeFilter> = typeFilter

    internal fun selectTypeFilter(filter: NotesTypeFilter) {
        typeFilter.value = filter
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val baseNotes: StateFlow<List<Item>> =
        combine(
                databaseStateFlow,
                preferences.labelsHidden.flow,
            ) { database, labelsHidden ->
                Pair(database, labelsHidden)
            }
            .flatMapLatest { (database, labelsHidden) ->
                database?.getBaseNoteDao()?.getByFolder(Folder.NOTES)?.map { list ->
                    list.filter { baseNote -> baseNote.labels.none { labelsHidden.contains(it) } }
                } ?: flowOf(emptyList<BaseNote>())
            }
            .combine(typeFilter) { notes, filter ->
                app.createItemsFromNotes(filter.applyTo(notes, BaseNote::type))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5000),
                initialValue = emptyList(),
            )
}
