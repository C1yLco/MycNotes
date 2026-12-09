package com.philkes.notallyx.presentation.viewmodel.main.fragment

import com.philkes.notallyx.data.model.Type
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_NOTES
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.START_VIEW_TASKS

internal enum class NotesTypeFilter(private val type: Type?) {
    ALL(null),
    NOTES(Type.NOTE),
    TASKS(Type.LIST);

    /** Filter before creating list headers. Keep relative order and don't mutate note content. */
    fun <T> applyTo(items: List<T>, typeOf: (T) -> Type): List<T> =
        if (type == null) items else items.filter { typeOf(it) == type }

    companion object {
        fun restore(value: String?): NotesTypeFilter = entries.firstOrNull { it.name == value } ?: ALL

        fun onActivityStart(
            savedFilter: String?,
            useStartView: Boolean,
            startView: String,
        ): NotesTypeFilter =
            when {
                savedFilter != null || !useStartView -> restore(savedFilter)
                startView == START_VIEW_NOTES -> NOTES
                startView == START_VIEW_TASKS -> TASKS
                else -> ALL
            }
    }
}
