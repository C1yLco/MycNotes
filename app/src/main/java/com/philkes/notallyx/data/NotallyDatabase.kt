package com.philkes.notallyx.data

import android.content.Context
import android.content.ContextWrapper
import android.os.Looper
import androidx.annotation.VisibleForTesting
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteDatabase
import com.philkes.notallyx.NotallyXApplication.Companion.isTestRunner
import com.philkes.notallyx.data.dao.BaseNoteDao
import com.philkes.notallyx.data.dao.CommonDao
import com.philkes.notallyx.data.dao.LabelDao
import com.philkes.notallyx.data.model.BaseNote
import com.philkes.notallyx.data.model.Color
import com.philkes.notallyx.data.model.Converters
import com.philkes.notallyx.data.model.Label
import com.philkes.notallyx.data.model.NoteViewMode
import com.philkes.notallyx.data.model.toColorString
import com.philkes.notallyx.presentation.viewmodel.preference.BiometricLock
import com.philkes.notallyx.presentation.viewmodel.preference.NotallyXPreferences
import com.philkes.notallyx.utils.getExternalMediaDirectory
import com.philkes.notallyx.utils.log
import com.philkes.notallyx.utils.security.isEncryptedDatabase
import com.philkes.notallyx.utils.security.isUnencryptedDatabase
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@TypeConverters(Converters::class)
@Database(entities = [BaseNote::class, Label::class], version = 11)
abstract class NotallyDatabase : RoomDatabase() {

    abstract fun getLabelDao(): LabelDao

    abstract fun getCommonDao(): CommonDao

    abstract fun getBaseNoteDao(): BaseNoteDao

    fun checkpoint() {
        getBaseNoteDao().query(SimpleSQLiteQuery("pragma wal_checkpoint(FULL)"))
    }

    internal fun checkpointForReplacement() {
        openHelper.writableDatabase.query("PRAGMA wal_checkpoint(FULL)").use {
            check(it.moveToFirst() && it.getInt(0) == 0 && it.getInt(1) == it.getInt(2)) {
                "Database WAL checkpoint did not complete"
            }
        }
    }

    fun ping() = getBaseNoteDao().query(SimpleSQLiteQuery("SELECT 1")) == 1

    companion object {

        const val DATABASE_NAME = "NotallyDatabase"

        val instance: StateFlow<NotallyDatabase?>
            field = MutableStateFlow(null)
        @Volatile private var replacementInProgress = false

        fun getCurrentDatabaseFile(context: ContextWrapper): File {
            return if (NotallyXPreferences.getInstance(context).dataInPublicFolder.value) {
                getExternalDatabaseFile(context)
            } else {
                getInternalDatabaseFile(context)
            }
        }

        fun getCurrentDatabaseFiles(context: ContextWrapper): List<File> {
            return if (NotallyXPreferences.getInstance(context).dataInPublicFolder.value) {
                getExternalDatabaseFiles(context)
            } else {
                getInternalDatabaseFiles(context)
            }
        }

        fun getExternalDatabaseFile(context: ContextWrapper): File {
            return File(context.getExternalMediaDirectory(), DATABASE_NAME)
        }

        fun getExternalDatabaseFiles(context: ContextWrapper): List<File> {
            val directory = context.getExternalMediaDirectory()
            return listOf(
                    File(directory, DATABASE_NAME),
                    File(directory, "$DATABASE_NAME-shm"),
                    File(directory, "$DATABASE_NAME-wal"),
                    File(directory, "$DATABASE_NAME-journal"),
                )
                .filter { it.exists() }
        }

        fun getInternalDatabaseFile(context: Context): File {
            return context.getDatabasePath(DATABASE_NAME)
        }

        fun getInternalDatabaseFiles(context: ContextWrapper): List<File> {
            val directory = context.getDatabasePath(DATABASE_NAME).parentFile
            return listOf(
                    File(directory, DATABASE_NAME),
                    File(directory, "$DATABASE_NAME-shm"),
                    File(directory, "$DATABASE_NAME-wal"),
                )
                .filter { it.exists() }
        }

        private fun getCurrentDatabaseName(
            context: ContextWrapper,
            dataInPublicFolder: Boolean,
        ): String {
            return if (dataInPublicFolder) {
                getExternalDatabaseFile(context).absolutePath
            } else {
                DATABASE_NAME
            }
        }

        private val openScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val startupLock = Any()
        @Volatile private var openFailed = false
        @Volatile
        internal var recoveryCopy: File? = null
            private set

        fun getDatabase(context: ContextWrapper): StateFlow<NotallyDatabase?> {
            if (instance.value == null && !replacementInProgress && !openFailed) {
                if (isTestRunner()) {
                    instance.value = getTestDatabase(context)
                } else if (Looper.myLooper() == Looper.getMainLooper()) {
                    val app = context.applicationContext as ContextWrapper
                    openScope.launch { openDatabase(app) }
                } else {
                    openDatabase(context)
                }
            }
            return instance
        }

        internal fun openDatabase(context: ContextWrapper, retry: Boolean = false): Boolean =
            synchronized(startupLock) {
                if (instance.value != null) return@synchronized true
                if (replacementInProgress || (openFailed && !retry)) return@synchronized false
                if (isTestRunner()) {
                    instance.value = getTestDatabase(context)
                    return@synchronized true
                }
                var database: NotallyDatabase? = null
                var files: DatabaseReplacementFiles? = null
                try {
                    val preferences = NotallyXPreferences.getInstance(context)
                    files = DatabaseReplacementFiles(context, getCurrentDatabaseFile(context))
                    val replacement = files.prepareStartup(preferences)
                    val encrypted = files.live.isEncryptedDatabase(context)
                    val plaintext = files.live.isUnencryptedDatabase(context)
                    val formatMatches =
                        when (replacement) {
                            DatabaseReplacement.ENCRYPT -> encrypted
                            null -> !preferences.biometricLockEncryptsDb.value || encrypted
                            // A crash after the verified device-encrypted swap but before
                            // clearing a legacy decrypt/restore marker can leave ciphertext here.
                            else -> plaintext || (encrypted && preferences.hasDeviceDatabaseKey())
                        }
                    check(formatMatches && (!files.live.exists() || encrypted || plaintext)) {
                        "Database format differs from the saved encryption setting"
                    }
                    val legacyEncryption =
                        encrypted &&
                            when (replacement) {
                                DatabaseReplacement.ENCRYPT -> true
                                null ->
                                    preferences.biometricLockEncryptsDb.value ||
                                        !preferences.hasDeviceDatabaseKey()
                                else -> false
                            }
                    if (plaintext) {
                        val key = preferences.getOrCreateDeviceDatabaseKey()
                        try {
                            migratePlaintextDatabase(context, files.live, key)
                        } finally {
                            key.fill(0)
                        }
                    }
                    database = createInstance(
                        context,
                        preferences,
                        legacyEncryption = legacyEncryption,
                    )
                    database.openHelper.writableDatabase.query("PRAGMA quick_check(1)").use {
                        check(it.moveToFirst() && it.getString(0) == "ok") {
                            "Database quick check failed"
                        }
                    }
                    if (replacement != null) {
                        files.applySettings(replacement, preferences)
                    } else if (
                        legacyEncryption &&
                            (!preferences.isLockEnabled ||
                                !preferences.biometricLockEncryptsDb.value)
                    ) {
                        files.applySettings(DatabaseReplacement.ENCRYPT, preferences)
                    }
                    files.clearMarker()
                    files.finishStartup()
                    openFailed = false
                    recoveryCopy = null
                    instance.value = database
                    true
                } catch (e: Exception) {
                    openFailed = true
                    context.log(DATABASE_NAME, "Could not open database", throwable = e)
                    runCatching { database?.close() }
                    recoveryCopy =
                        recoveryCopy
                            ?: runCatching { files?.preserve() }
                                .getOrElse {
                                    context.log(
                                        DATABASE_NAME,
                                        "Could not preserve database",
                                        throwable = it,
                                    )
                                    files?.latestSnapshot()
                                }
                    false
                }
            }

        internal fun <T> withStartupBlocked(block: () -> T): T = synchronized(startupLock, block)

        fun clearInstance() {
            synchronized(this) {
                instance.value?.let { database ->
                    instance.value = null
                    if (database.isOpen) {
                        database.close()
                    }
                }
            }
        }

        fun startReplacement() {
            replacementInProgress = true
        }

        fun endReplacement() {
            replacementInProgress = false
        }

        fun isBeingReplaced() = replacementInProgress

        private var testInstance: NotallyDatabase? = null

        private fun getTestDatabase(context: ContextWrapper): NotallyDatabase {
            return testInstance
                ?: synchronized(this) {
                    testInstance =
                        Room.inMemoryDatabaseBuilder(context, NotallyDatabase::class.java)
                            .allowMainThreadQueries()
                            .build()
                    return testInstance!!
                }
        }

        fun getFreshDatabase(
            context: ContextWrapper,
            dataInPublic: Boolean,
            biometricLock: BiometricLock,
        ): NotallyDatabase {
            return if (isTestRunner()) {
                getTestDatabase(context)
            } else {
                createInstance(
                    context,
                    NotallyXPreferences.getInstance(context),
                    dataInPublic = dataInPublic,
                    biometricLock = biometricLock,
                )
            }
        }

        private fun createInstance(
            context: ContextWrapper,
            preferences: NotallyXPreferences,
            dataInPublic: Boolean = preferences.dataInPublicFolder.value,
            biometricLock: BiometricLock = preferences.biometricLock.value,
            legacyEncryption: Boolean = preferences.biometricLockEncryptsDb.value,
        ): NotallyDatabase {
            val file =
                if (dataInPublic) getExternalDatabaseFile(context)
                else getInternalDatabaseFile(context)
            return builder(context, dataInPublic)
                .openHelperFactory(BackupOpenHelperFactory(context))
                .setupEncryption(context, preferences, biometricLock, file, legacyEncryption)
                .build()
        }

        internal fun builder(
            context: ContextWrapper,
            dataInPublic: Boolean,
        ): Builder<NotallyDatabase> =
            builderForPath(context, getCurrentDatabaseName(context, dataInPublic))

        internal fun builderForPath(
            context: ContextWrapper,
            path: String,
        ): Builder<NotallyDatabase> =
            Room.databaseBuilder(context, NotallyDatabase::class.java, path)
                .addMigrations(
                    Migration2,
                    Migration3,
                    Migration4,
                    Migration5,
                    Migration6,
                    Migration7,
                    Migration8,
                    Migration9,
                    Migration10,
                    Migration11,
                )

        @VisibleForTesting
        @Suppress("UNUSED_PARAMETER")
        internal fun Builder<NotallyDatabase>.setupEncryption(
            context: ContextWrapper,
            preferences: NotallyXPreferences,
            biometricLock: BiometricLock = preferences.biometricLock.value,
            file: File = getCurrentDatabaseFile(context),
            legacyEncryption: Boolean = preferences.biometricLockEncryptsDb.value,
        ): Builder<NotallyDatabase> = apply {
            val key =
                when {
                    !file.exists() ->
                        if (isTestRunner()) null else preferences.getOrCreateDeviceDatabaseKey()
                    file.isEncryptedDatabase(context) -> {
                        if (legacyEncryption) {
                            context.readDatabaseAccessKey(file, forceLegacyKey = true)
                        } else {
                            // Subsequent opens after a legacy decrypt/restore must prefer the
                            // newly written device ciphertext while its old flags are pending.
                            preferences.readDeviceDatabaseKey() ?: context.readDatabaseAccessKey(file)
                        }
                    }
                    else -> null
                }
            if (key != null) {
                System.loadLibrary("sqlcipher")
                openHelperFactory(CipherOpenHelperFactory(key))
            }
        }

        fun postNewInstance(
            context: ContextWrapper,
            dataInPublic: Boolean? = null,
            biometricLock: BiometricLock? = null,
        ) {
            val preferences = NotallyXPreferences.getInstance(context)
            val notallyDatabase =
                getFreshDatabase(
                    context,
                    dataInPublic ?: preferences.dataInPublicFolder.value,
                    biometricLock ?: preferences.biometricLock.value,
                )
            postInstance(notallyDatabase)
        }

        fun postInstance(notallyDatabase: NotallyDatabase) {
            synchronized(this) {
                instance.value = notallyDatabase
                replacementInProgress = false
            }
        }

        object Migration2 : Migration(1, 2) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `BaseNote` ADD COLUMN `color` TEXT NOT NULL DEFAULT 'DEFAULT'"
                )
            }
        }

        object Migration3 : Migration(2, 3) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `BaseNote` ADD COLUMN `images` TEXT NOT NULL DEFAULT `[]`")
            }
        }

        object Migration4 : Migration(3, 4) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `BaseNote` ADD COLUMN `audios` TEXT NOT NULL DEFAULT `[]`")
            }
        }

        object Migration5 : Migration(4, 5) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `BaseNote` ADD COLUMN `files` TEXT NOT NULL DEFAULT `[]`")
            }
        }

        object Migration6 : Migration(5, 6) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `BaseNote` ADD COLUMN `modifiedTimestamp` INTEGER NOT NULL DEFAULT 'timestamp'"
                )
            }
        }

        object Migration7 : Migration(6, 7) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `BaseNote` ADD COLUMN `reminders` TEXT NOT NULL DEFAULT `[]`"
                )
            }
        }

        object Migration8 : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cursor = db.query("SELECT id, color FROM BaseNote")
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(cursor.getColumnIndexOrThrow("id"))
                    val colorString = cursor.getString(cursor.getColumnIndexOrThrow("color"))
                    val color = Color.valueOfOrDefault(colorString)
                    val hexColor = color.toColorString()
                    db.execSQL(
                        "UPDATE BaseNote SET color = ? WHERE id = ?",
                        arrayOf<Any>(hexColor, id),
                    )
                }
                cursor.close()
            }
        }

        object Migration9 : Migration(8, 9) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `BaseNote` ADD COLUMN `viewMode` TEXT NOT NULL DEFAULT '${NoteViewMode.EDIT.name}'"
                )
            }
        }

        object Migration10 : Migration(9, 10) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `BaseNote` ADD COLUMN `isPinnedToStatus` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        object Migration11 : Migration(10, 11) {

            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `Label` ADD COLUMN `order` INTEGER NOT NULL DEFAULT 0")
                val cursor = db.query("SELECT value FROM Label ORDER BY value DESC")
                var order = 0
                while (cursor.moveToNext()) {
                    val value = cursor.getString(0)
                    db.execSQL(
                        "UPDATE Label SET `order` = ? WHERE value = ?",
                        arrayOf(order, value),
                    )
                    order++
                }
                cursor.close()
            }
        }
    }
}
