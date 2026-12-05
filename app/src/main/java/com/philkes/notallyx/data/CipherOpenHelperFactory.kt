package com.philkes.notallyx.data

import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper

/** SQLCipher's stock SupportHelper installs a corruption handler that deletes files. */
internal class CipherOpenHelperFactory(private val key: ByteArray) :
    SupportSQLiteOpenHelper.Factory {
    override fun create(config: SupportSQLiteOpenHelper.Configuration): SupportSQLiteOpenHelper {
        val callback = config.callback
        val helper =
            object :
                SQLiteOpenHelper(
                    config.context,
                    config.name,
                    key,
                    null,
                    callback.version,
                    0,
                    { _, cause ->
                        throw IllegalStateException("SQLCipher reported database corruption", cause)
                    },
                    null,
                    false,
                ) {
                override fun onConfigure(db: SQLiteDatabase) = callback.onConfigure(db)

                override fun onCreate(db: SQLiteDatabase) = callback.onCreate(db)

                override fun onUpgrade(db: SQLiteDatabase, from: Int, to: Int) =
                    callback.onUpgrade(db, from, to)

                override fun onDowngrade(db: SQLiteDatabase, from: Int, to: Int) =
                    callback.onDowngrade(db, from, to)

                override fun onOpen(db: SQLiteDatabase) = callback.onOpen(db)
            }
        return object : SupportSQLiteOpenHelper {
            override val databaseName: String?
                get() = config.name

            override val writableDatabase: SupportSQLiteDatabase
                get() = helper.writableDatabase

            override val readableDatabase: SupportSQLiteDatabase
                get() = helper.readableDatabase

            override fun setWriteAheadLoggingEnabled(enabled: Boolean) {
                helper.setWriteAheadLoggingEnabled(enabled)
            }

            override fun close() {
                try {
                    helper.close()
                } finally {
                    key.fill(0)
                }
            }
        }
    }
}
