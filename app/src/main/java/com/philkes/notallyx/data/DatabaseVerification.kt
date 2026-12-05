package com.philkes.notallyx.data

import androidx.sqlite.db.SupportSQLiteDatabase

internal data class DatabaseContents(val version: Int, val rows: Map<String, Long>)

internal fun SupportSQLiteDatabase.verifyContents(): DatabaseContents {
    query("PRAGMA integrity_check").use {
        check(it.moveToFirst() && it.getString(0) == "ok" && !it.moveToNext()) {
            "Database integrity check failed"
        }
    }
    val tables =
        query("SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'")
            .use { cursor ->
                buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
            }
    check("BaseNote" in tables && "Label" in tables) { "Missing notes or labels table" }
    return DatabaseContents(
        version,
        tables.associateWith { table ->
            val quoted = table.replace("\"", "\"\"")
            query("SELECT count(*) FROM \"$quoted\"").use {
                check(it.moveToFirst())
                it.getLong(0)
            }
        },
    )
}
