package com.philkes.notallyx

import android.app.Activity
import android.app.Application
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Log
import androidx.appcompat.app.AppCompatDelegate
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import cat.ereza.customactivityoncrash.config.CaocConfig
import com.philkes.notallyx.NotallyXApplication.Companion.AUTO_REMOVE_DELETED_NOTES
import com.philkes.notallyx.NotallyXApplication.Companion.TAG
import com.philkes.notallyx.data.NotallyDatabase
import com.philkes.notallyx.di.appModules
import com.philkes.notallyx.presentation.appearance.applyRandomAccent
import com.philkes.notallyx.presentation.setEnabledSecureFlag
import com.philkes.notallyx.presentation.viewmodel.preference.BiometricLock
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences.Companion.EMPTY_PATH
import com.philkes.notallyx.presentation.viewmodel.preference.Theme
import com.philkes.notallyx.presentation.viewmodel.preference.withPrevious
import com.philkes.notallyx.presentation.widget.WidgetProvider
import com.philkes.notallyx.utils.AutoRemoveDeletedNotesWorker
import com.philkes.notallyx.utils.PidCrashDataCollector
import com.philkes.notallyx.utils.PinnedNotificationManager
import com.philkes.notallyx.utils.backup.AUTO_BACKUP_WORK_NAME
import com.philkes.notallyx.utils.backup.autoBackupOnSave
import com.philkes.notallyx.utils.backup.autoBackupOnSaveFileExists
import com.philkes.notallyx.utils.backup.cancelAutoBackup
import com.philkes.notallyx.utils.backup.containsNonCancelled
import com.philkes.notallyx.utils.backup.createBackup
import com.philkes.notallyx.utils.backup.isEqualTo
import com.philkes.notallyx.utils.backup.modifiedNoteBackupExists
import com.philkes.notallyx.utils.backup.remote.RemoteBackupWork
import com.philkes.notallyx.utils.backup.scheduleAutoBackup
import com.philkes.notallyx.utils.backup.updateAutoBackup
import com.philkes.notallyx.utils.isSystemInDarkMode
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.oversizedRepairMarker
import com.philkes.notallyx.utils.security.UnlockReceiver
import com.philkes.notallyx.utils.security.scheduleAttachmentMigration
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.koin.android.ext.koin.androidContext
import org.koin.android.ext.koin.androidLogger
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.GlobalContext
import org.koin.core.context.startKoin
import org.koin.core.logger.Level

class NotallyXApplication : Application(), Application.ActivityLifecycleCallbacks {

    private val applicationScope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private lateinit var preferences: NotallyXPreferences
    private var unlockReceiver: UnlockReceiver? = null
    private var systemDark = false

    val locked = MutableStateFlow(true)

    override fun onCreate() {
        super.onCreate()
        if (GlobalContext.getOrNull() == null) {
            startKoin {
                androidLogger(Level.DEBUG)
                androidContext(this@NotallyXApplication)
                workManagerFactory()
                modules(appModules)
            }
        }
        CaocConfig.Builder.create().customCrashDataCollector(PidCrashDataCollector()).apply()
        // Defer recovery until the database is unlocked. Never save editor state on a crash.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        if (previous != null && !isTestRunner()) {
            Thread.setDefaultUncaughtExceptionHandler { thread, error ->
                try {
                    if (error is android.database.sqlite.SQLiteBlobTooBigException ||
                        error.cause is android.database.sqlite.SQLiteBlobTooBigException
                    ) runCatching { oversizedRepairMarker.createNewFile() }
                } finally {
                    previous.uncaughtException(thread, error)
                }
            }
        }
        registerActivityLifecycleCallbacks(this)
        preferences = NotallyXPreferences.getInstance(this)
        systemDark = isSystemInDarkMode()
        setTheme(R.style.AppTheme)
        if (!isTestRunner()) setNightMode(preferences.theme.value)
        if (isTestRunner()) return
        applicationScope.launch {
            try {
                scheduleAttachmentMigration(this@NotallyXApplication, ExistingWorkPolicy.KEEP)
            } catch (e: IllegalStateException) {
                Log.w(TAG, "Could not schedule attachment maintenance", e)
            }
        }
        applicationScope.launch {
            try {
                RemoteBackupWork.reconcile(this@NotallyXApplication)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                Log.w(TAG, "Could not schedule remote backups")
            }
        }
        restorePinnedNotifications()

        applicationScope.launch {
            combine(preferences.theme.flow, preferences.oledBlack.flow, ::Pair)
                .withPrevious()
                .collect { (previous, current) ->
                    val mode = current.first
                    if (previous?.first != mode) setNightMode(mode)
                    if (previous != null) updateThemeWidgets()
                }
        }

        applicationScope.launch {
            preferences.backupsFolder.flow.withPrevious().collect {
                (backupFolderBefore, backupFolder) ->
                checkUpdatePeriodicBackup(
                    backupFolderBefore,
                    backupFolder,
                    preferences.periodicBackups.value.periodInDays.toLong(),
                    execute = true,
                )
                checkUpdateAutoBackupOnSave(backupFolderBefore, backupFolder)
            }
        }

        applicationScope.launch {
            preferences.periodicBackups.flow.collect { value ->
                val backupFolder = preferences.backupsFolder.value
                checkUpdatePeriodicBackup(backupFolder, backupFolder, value.periodInDays.toLong())
            }
        }

        applicationScope.launch {
            preferences.autoRemoveDeletedNotesAfterDays.flow.collect { value ->
                checkUpdateAutoRemoveOldDeletedNotes(value)
            }
        }

        val filter = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF) }
        applicationScope.launch {
            preferences.biometricLock.flow.collect { biometricLock ->
                if (biometricLock == BiometricLock.ENABLED) {
                    if (unlockReceiver == null) {
                        unlockReceiver = UnlockReceiver(this@NotallyXApplication)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            registerReceiver(unlockReceiver, filter, RECEIVER_NOT_EXPORTED)
                        } else {
                            registerReceiver(unlockReceiver, filter)
                        }
                    }
                } else {
                    unlockReceiver?.let { unregisterReceiver(it) }
                    unlockReceiver = null
                    if (locked.value) {
                        locked.value = false
                    }
                }
            }
        }

        applicationScope.launch {
            locked.collect { isLocked ->
                WidgetProvider.updateWidgets(
                    this@NotallyXApplication,
                    locked = preferences.isLockEnabled && isLocked,
                )
            }
        }

        applicationScope.launch {
            preferences.backupPassword.flow.withPrevious().collect {
                (previousBackupPassword, backupPassword) ->
                if (preferences.backupOnSave.value) {
                    val backupPath = preferences.backupsFolder.value
                    if (backupPath != EMPTY_PATH) {
                        if (
                            !modifiedNoteBackupExists(backupPath) ||
                                (previousBackupPassword != null &&
                                    previousBackupPassword != backupPassword)
                        ) {
                            runOnIODispatcher {
                                autoBackupOnSave(
                                    backupPath,
                                    savedNote = null,
                                    password = backupPassword,
                                    previousPassword = previousBackupPassword ?: backupPassword,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun folderChanged(folderBefore: String?, folderAfter: String): Boolean {
        if (folderBefore == null || folderAfter == EMPTY_PATH) {
            return false
        }
        return folderBefore != folderAfter
    }

    internal fun restorePinnedNotifications() {
        runOnIODispatcher {
            val database =
                NotallyDatabase.getDatabase(this@NotallyXApplication).value
                    ?: return@runOnIODispatcher
            val allPinnedToStatusNotes =
                try {
                    database.getBaseNoteDao().getAllPinnedToStatusNotes()
                } catch (e: Exception) {
                    log(TAG, "Could not restore pinned notifications", throwable = e)
                    return@runOnIODispatcher
                }
            allPinnedToStatusNotes.forEach { note ->
                if (note.isPinnedToStatus) {
                    PinnedNotificationManager.notify(this@NotallyXApplication, note)
                }
            }
            Log.d(TAG, "Restored ${allPinnedToStatusNotes.size} pinned notifications")
        }
    }

    private fun checkUpdatePeriodicBackup(
        backupFolderBefore: String?,
        backupFolder: String,
        periodInDays: Long,
        execute: Boolean = false,
    ) {
        val workManager = getWorkManagerSafe() ?: return
        applicationScope.launch {
            val workInfos = workManager.getWorkInfosForUniqueWorkFlow(AUTO_BACKUP_WORK_NAME).first()
            if (backupFolder == EMPTY_PATH || periodInDays < 1) {
                if (workInfos?.containsNonCancelled() == true) {
                    workManager.cancelAutoBackup()
                }
            } else if (
                workInfos.isNullOrEmpty() ||
                    workInfos.all { it.state == WorkInfo.State.CANCELLED } ||
                    folderChanged(backupFolderBefore, backupFolder)
            ) {
                workManager.scheduleAutoBackup(this@NotallyXApplication, periodInDays)
                if (execute) {
                    runOnIODispatcher { createBackup() }
                }
            } else if (
                workInfos.first().periodicityInfo?.isEqualTo(periodInDays, TimeUnit.DAYS) == false
            ) {
                workManager.updateAutoBackup(workInfos, periodInDays)
                if (execute) {
                    runOnIODispatcher { createBackup() }
                }
            }
        }
    }

    private fun checkUpdateAutoBackupOnSave(backupFolderBefore: String?, backupFolder: String) {
        if (!preferences.backupOnSave.value || backupFolder == EMPTY_PATH) {
            return
        }
        val initialBackupMissing =
            backupFolderBefore == null && !autoBackupOnSaveFileExists(backupFolder)
        if (initialBackupMissing || folderChanged(backupFolderBefore, backupFolder)) {
            runOnIODispatcher {
                autoBackupOnSave(backupFolder, preferences.backupPassword.value, null)
            }
        }
    }

    private fun checkUpdateAutoRemoveOldDeletedNotes(days: Int) {
        val workManager = getWorkManagerSafe() ?: return
        if (days > 0) {
            workManager.scheduleAutoRemoveOldDeletedNotes(this)
        } else {
            workManager.cancelAutoRemoveOldDeletedNotes()
        }
    }

    private fun getWorkManagerSafe(): WorkManager? {
        return try {
            WorkManager.getInstance(this)
        } catch (e: Exception) {
            // TODO: Happens when ErrorActivity is launched
            null
        }
    }

    private fun <T> runOnIODispatcher(block: suspend CoroutineScope.() -> T) {
        MainScope().launch { withContext(Dispatchers.IO, block) }
    }

    private fun setNightMode(theme: Theme) {
        val mode =
            when (theme) {
                Theme.LIGHT -> AppCompatDelegate.MODE_NIGHT_NO
                Theme.DARK -> AppCompatDelegate.MODE_NIGHT_YES
                Theme.FOLLOW_SYSTEM -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
        AppCompatDelegate.setDefaultNightMode(mode)
    }

    private fun updateThemeWidgets() {
        WidgetProvider.updateWidgets(this, locked = preferences.isLockEnabled && locked.value)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val dark = newConfig.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
        if (dark != systemDark) {
            systemDark = dark
            if (::preferences.isInitialized && preferences.theme.value == Theme.FOLLOW_SYSTEM && !isTestRunner()) {
                updateThemeWidgets()
            }
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
        activity.applyRandomAccent(preferences.randomAccent.value)
        activity.setEnabledSecureFlag(preferences.secureFlag.value)
    }

    override fun onActivityStarted(activity: Activity) {}

    override fun onActivityResumed(activity: Activity) {}

    override fun onActivityPaused(activity: Activity) {}

    override fun onActivityStopped(activity: Activity) {}

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

    override fun onActivityDestroyed(activity: Activity) {}

    companion object {
        const val TAG = "NotallyXApplication"
        const val AUTO_REMOVE_DELETED_NOTES = "com.philkes.notallyx.AutoRemoveDeletedNotes"

        fun isTestRunner(): Boolean {
            return Build.FINGERPRINT.equals("robolectric", ignoreCase = true)
        }
    }
}

fun WorkManager.scheduleAutoRemoveOldDeletedNotes(context: ContextWrapper) {
    Log.d(TAG, "Scheduling auto removal of old deleted notes")
    val request =
        PeriodicWorkRequest.Builder(AutoRemoveDeletedNotesWorker::class.java, 1, TimeUnit.DAYS)
            .build()
    try {
        enqueueUniquePeriodicWork(
            AUTO_REMOVE_DELETED_NOTES,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    } catch (e: IllegalStateException) {
        // only happens in Unit-Tests
        context.log(TAG, "Scheduling auto removal of old deleted notes failed", throwable = e)
    }
}

fun WorkManager.cancelAutoRemoveOldDeletedNotes() {
    Log.d(TAG, "Cancelling auto removal of old deleted notes")
    cancelUniqueWork(AUTO_REMOVE_DELETED_NOTES)
}
