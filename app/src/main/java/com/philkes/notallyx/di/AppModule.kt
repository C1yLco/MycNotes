package com.philkes.notallyx.di

import android.content.ContextWrapper
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.presentation.viewmodel.edit.EditActivityViewModel
import com.philkes.notallyx.presentation.viewmodel.edit.NoteModel
import com.philkes.notallyx.presentation.viewmodel.main.MainActivityViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.ArchivedViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.DeletedViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.DisplayLabelViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.LabelsViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesFragmentViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.NotesViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.RemindersViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.SettingsViewModel
import com.philkes.notallyx.presentation.viewmodel.main.fragment.UnlabeledViewModel
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.AutoRemoveDeletedNotesWorker
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.dsl.module
import org.koin.plugin.module.dsl.viewModel

val storageModule = module {
    single { NotallyXPreferences.getInstance(androidContext() as ContextWrapper) }
    single { NotallyDatabase.getDatabase(androidContext() as ContextWrapper) }
}

val workerModule = module { workerOf(::AutoRemoveDeletedNotesWorker) }

val viewModelModule = module {
    viewModel<MainActivityViewModel>()
    viewModel<NotesFragmentViewModel>()
    viewModel<NotesViewModel>()
    viewModel<ArchivedViewModel>()
    viewModel<DeletedViewModel>()
    viewModel<DisplayLabelViewModel>()
    viewModel<LabelsViewModel>()
    viewModel<RemindersViewModel>()
    viewModel<SettingsViewModel>()
    viewModel<UnlabeledViewModel>()
    viewModel<NoteModel>()
    viewModel<EditActivityViewModel>()
}

val appModules = listOf(storageModule, workerModule, viewModelModule)
