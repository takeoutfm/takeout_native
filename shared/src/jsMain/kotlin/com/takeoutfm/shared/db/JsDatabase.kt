package com.takeoutfm.shared.db

import org.khronos.webgl.Uint8Array

object JsDatabase {
    /**
     * The TV's on-device database, from [saved] (the bytes the app kept in IndexedDB) or new,
     * created or migrated to the current schema as the other platforms' drivers do (SQLite's
     * `user_version`). [onWrite] is called after each change, for the app to save
     * [SqlJsDriver.export].
     */
    fun open(sqlJs: SqlJs, saved: Uint8Array?, onWrite: () -> Unit = {}): Pair<TakeoutDb, SqlJsDriver> {
        val driver = SqlJsDriver(sqlJs.database(saved), onWrite)
        val schema = TakeoutDb.Schema
        val version = driver.executeQuery(null, "PRAGMA user_version", { c ->
            c.next()
            app.cash.sqldelight.db.QueryResult.Value(c.getLong(0) ?: 0L)
        }, 0).value
        if (version == 0L) {
            schema.create(driver)
            driver.execute(null, "PRAGMA user_version = ${schema.version}", 0)
        } else if (version < schema.version) {
            schema.migrate(driver, version, schema.version)
            driver.execute(null, "PRAGMA user_version = ${schema.version}", 0)
        }
        return TakeoutDb(driver) to driver
    }
}
