package com.takeoutfm.shared.db

private var sqlJs: SqlJs? = null

actual suspend fun testDb(): TakeoutDb {
    val loaded = sqlJs ?: loadSqlJs().also { sqlJs = it }
    return JsDatabase.open(loaded, null).first
}
