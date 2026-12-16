package com.takeoutfm.shared.db

import app.cash.sqldelight.Query
import app.cash.sqldelight.Transacter
import app.cash.sqldelight.db.QueryResult
import app.cash.sqldelight.db.SqlCursor
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.db.SqlPreparedStatement
import kotlinx.coroutines.await
import org.khronos.webgl.Int8Array
import org.khronos.webgl.Uint8Array
import kotlin.js.Promise

@JsModule("sql.js")
@JsNonModule
private external fun initSqlJs(config: dynamic): Promise<dynamic>

/**
 * sql.js: SQLite compiled to WebAssembly, loaded once. [wasm] is the module's bytes (the TV app
 * passes them in: a worker's `file://` fetch isn't assumed to work); null lets sql.js find
 * `sql-wasm.wasm` itself, as it does on Node.
 */
suspend fun loadSqlJs(wasm: Uint8Array? = null): SqlJs {
    val config: dynamic = js("{}")
    if (wasm != null) config.wasmBinary = wasm
    return SqlJs(initSqlJs(config).await())
}

/** The loaded sql.js module: makes databases. */
class SqlJs internal constructor(private val module: dynamic) {
    /** A database from [bytes] (an exported file), or a new empty one. */
    internal fun database(bytes: Uint8Array?): dynamic {
        val ctor = module.Database
        return if (bytes == null) js("new ctor()") else js("new ctor(bytes)")
    }
}

/**
 * A synchronous [SqlDriver] over a sql.js database, for the core in the TV's worker
 * (docs/design/tizen.md): sql.js runs in the calling thread, so the generated queries stay
 * synchronous, as on every other platform. The database lives in memory; [onWrite] is called
 * after each change outside a transaction, and when a transaction commits, so the app can save
 * [export] (debounced).
 */
class SqlJsDriver internal constructor(
    private val db: dynamic,
    private val onWrite: () -> Unit = {},
) : SqlDriver {
    private val statements = HashMap<Int, dynamic>()
    private val listeners = HashMap<String, MutableSet<Query.Listener>>()
    private var transaction: Transaction? = null

    /**
     * The whole database as an SQLite file. sql.js's export frees every prepared statement and
     * reopens the database, so the kept ones go too (reusing a freed one failed every later
     * query, and the TV's calls never answered). Never inside a transaction: export would end
     * it, and SQLDelight's transactions are synchronous, so the debounced save can't land in one.
     */
    fun export(): Uint8Array {
        check(transaction == null) { "export inside a transaction" }
        statements.clear()
        return sqlJs { db.export().unsafeCast<Uint8Array>() }
    }

    override fun <R> executeQuery(
        identifier: Int?,
        sql: String,
        mapper: (SqlCursor) -> QueryResult<R>,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<R> = sqlJs {
        withStatement(identifier, sql, parameters, binders) { stmt -> mapper(Cursor(stmt)) }
    }

    override fun execute(
        identifier: Int?,
        sql: String,
        parameters: Int,
        binders: (SqlPreparedStatement.() -> Unit)?,
    ): QueryResult<Long> {
        val changed = sqlJs {
            withStatement(identifier, sql, parameters, binders) { stmt ->
                while (stmt.step() as Boolean) { /* a statement that returns rows: drain it */ }
            }
            (db.getRowsModified() as Number).toLong()
        }
        if (transaction == null) onWrite()
        return QueryResult.Value(changed)
    }

    private inline fun <T> withStatement(
        identifier: Int?,
        sql: String,
        parameters: Int,
        noinline binders: (SqlPreparedStatement.() -> Unit)?,
        use: (dynamic) -> T,
    ): T {
        val cached = identifier?.let { statements[it] }
        val stmt = cached ?: db.prepare(sql)
        try {
            if (binders != null) {
                val bound = Binder(parameters)
                bound.binders()
                stmt.bind(bound.values)
            }
            return use(stmt)
        } finally {
            if (identifier != null) {
                stmt.reset()
                if (cached == null) statements[identifier] = stmt
            } else {
                stmt.free()
            }
        }
    }

    override fun newTransaction(): QueryResult<Transacter.Transaction> {
        val enclosing = transaction
        val t = Transaction(enclosing)
        transaction = t
        if (enclosing == null) sqlJs { db.run("BEGIN TRANSACTION") }
        return QueryResult.Value(t)
    }

    override fun currentTransaction(): Transacter.Transaction? = transaction

    private inner class Transaction(
        override val enclosingTransaction: Transaction?,
    ) : Transacter.Transaction() {
        override fun endTransaction(successful: Boolean): QueryResult<Unit> {
            if (enclosingTransaction == null) {
                sqlJs { db.run(if (successful) "END TRANSACTION" else "ROLLBACK TRANSACTION") }
                if (successful) onWrite()
            }
            transaction = enclosingTransaction
            return QueryResult.Unit
        }
    }

    override fun addListener(vararg queryKeys: String, listener: Query.Listener) {
        queryKeys.forEach { listeners.getOrPut(it) { LinkedHashSet() }.add(listener) }
    }

    override fun removeListener(vararg queryKeys: String, listener: Query.Listener) {
        queryKeys.forEach { listeners[it]?.remove(listener) }
    }

    override fun notifyListeners(vararg queryKeys: String) {
        queryKeys.flatMap { listeners[it].orEmpty() }.toSet().forEach { it.queryResultsChanged() }
    }

    override fun close() {
        statements.values.forEach { it.free() }
        statements.clear()
        db.close()
    }

    /**
     * Runs sql.js code, turning what it throws into a [SqlJsException]: sql.js throws plain
     * strings ("Statement closed") and JS errors, and a string isn't a Throwable, so a coroutine
     * couldn't carry it and the call waiting on it never answered. Kotlin's own exceptions and
     * errors (from a mapper) pass through.
     */
    private inline fun <T> sqlJs(block: () -> T): T {
        try {
            return block()
        } catch (e: Exception) {
            throw e
        } catch (e: Error) {
            throw e
        } catch (e: dynamic) {
            throw SqlJsException(e?.message as? String ?: e.toString())
        }
    }

    /** The parameters of one statement, in order (SQLDelight's indexes start at 0). */
    private class Binder(parameters: Int) : SqlPreparedStatement {
        val values: Array<Any?> = arrayOfNulls(parameters)

        override fun bindBytes(index: Int, bytes: ByteArray?) {
            values[index] = bytes?.let { b ->
                val i8 = b.unsafeCast<Int8Array>()
                Uint8Array(i8.buffer, i8.byteOffset, i8.length)
            }
        }

        // sql.js takes JS numbers: exact to 2^53, past any millisecond time or count we keep.
        override fun bindLong(index: Int, long: Long?) { values[index] = long?.toDouble() }
        override fun bindDouble(index: Int, double: Double?) { values[index] = double }
        override fun bindString(index: Int, string: String?) { values[index] = string }
        override fun bindBoolean(index: Int, boolean: Boolean?) { values[index] = boolean?.let { if (it) 1 else 0 } }
    }

    private class Cursor(private val stmt: dynamic) : SqlCursor {
        private var row: Array<dynamic> = emptyArray()

        override fun next(): QueryResult<Boolean> {
            val more = stmt.step() as Boolean
            if (more) row = stmt.get().unsafeCast<Array<dynamic>>()
            return QueryResult.Value(more)
        }

        private fun value(index: Int): dynamic = row[index]

        override fun getString(index: Int): String? = value(index)?.toString()
        override fun getLong(index: Int): Long? = (value(index) as Number?)?.toLong()
        override fun getDouble(index: Int): Double? = (value(index) as Number?)?.toDouble()
        override fun getBoolean(index: Int): Boolean? = getLong(index)?.let { it != 0L }

        override fun getBytes(index: Int): ByteArray? = value(index)?.let { v ->
            val u8 = v.unsafeCast<Uint8Array>()
            Int8Array(u8.buffer, u8.byteOffset, u8.length).unsafeCast<ByteArray>()
        }
    }
}

/** An error from sql.js. */
class SqlJsException(message: String) : RuntimeException(message)
