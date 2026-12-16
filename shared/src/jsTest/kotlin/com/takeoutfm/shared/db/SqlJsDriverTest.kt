package com.takeoutfm.shared.db

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class SqlJsDriverTest {
    /**
     * Saving the database (export) frees sql.js's prepared statements; the same queries must
     * still work after it, as the TV saves a second after every write.
     */
    @Test
    fun queriesWorkAfterExport() = runTest {
        val (db, driver) = JsDatabase.open(loadSqlJs(), null)
        db.responseCacheQueries.put("a", "first", 1)
        assertEquals("first", db.responseCacheQueries.getKept("a").executeAsOne().body)

        val saved = driver.export()

        db.responseCacheQueries.put("b", "second", 2)
        assertEquals("first", db.responseCacheQueries.getKept("a").executeAsOne().body)
        assertEquals("second", db.responseCacheQueries.getKept("b").executeAsOne().body)

        // And the saved file opens with what it had then.
        val (reopened, _) = JsDatabase.open(loadSqlJs(), saved)
        assertEquals("first", reopened.responseCacheQueries.getKept("a").executeAsOne().body)
        assertEquals(null, reopened.responseCacheQueries.getKept("b").executeAsOneOrNull())
    }

    /**
     * What sql.js throws (strings, JS errors: here "out of memory" on a closed database) comes
     * out as an exception.
     */
    @Test
    fun sqlJsErrorsAreExceptions() = runTest {
        val (db, driver) = JsDatabase.open(loadSqlJs(), null)
        driver.close()
        assertFailsWith<SqlJsException> { db.responseCacheQueries.getKept("a").executeAsOneOrNull() }
    }
}
