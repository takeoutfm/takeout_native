package com.takeoutfm.shared.tizen

import com.takeoutfm.shared.api.httpEngine
import com.takeoutfm.shared.bridge.BridgeCore
import com.takeoutfm.shared.bridge.CallError
import com.takeoutfm.shared.bridge.CoreCalls
import com.takeoutfm.shared.bridge.answer
import com.takeoutfm.shared.bridge.bridgeJson
import com.takeoutfm.shared.db.JsDatabase
import com.takeoutfm.shared.db.SqlJsDriver
import com.takeoutfm.shared.db.loadSqlJs
import com.takeoutfm.shared.store.JsStore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.khronos.webgl.Uint8Array

private external val self: dynamic

/**
 * The Samsung TV app's core (docs/design/tizen.md), run as a Web Worker: the bridge's calls over
 * messages, JSON text both ways as Linux's C API has.
 *
 * From the page:
 * - `{type: "start", userAgent, wasm?}` once: loads what was saved and starts the core; `wasm`
 *   is sql.js's module as bytes (else sql.js looks for `sql-wasm.wasm` beside this script).
 * - `{type: "call", id, name, args?}`: answered `{type: "reply", id, result?, error?}` (`result`
 *   JSON text, null for none; `error` a CallError's JSON text). Calls may come before the core
 *   has started; they wait.
 * - `{type: "watch", id, name}`: `{type: "value", id, value}` now and on every change (an unknown
 *   name gets an "unknown" error reply); `{type: "unwatch", id}` stops it.
 * - `{type: "flush"}`: save the database now (the page is being hidden: Art Mode stops scripts).
 *
 * To the page: `{type: "ready", version}` once started, or `{type: "failed", error}`.
 */
internal object CoreWorker {
    private val scope = MainScope()
    private val calls = CompletableDeferred<CoreCalls>()
    private val watches = HashMap<Int, Job>()

    /** The player's reports run one at a time, in the order sent ([CoreCalls.isOrdered]). */
    private val inOrder = Mutex()

    private var driver: SqlJsDriver? = null
    private var idb: Idb? = null
    private var saveJob: Job? = null

    fun listen() {
        self.onmessage = { e: dynamic -> receive(e.data); Unit }
    }

    private fun receive(m: dynamic) {
        when (m.type as String) {
            "start" -> scope.launch { start(m.userAgent as String, m.wasm.unsafeCast<Uint8Array?>()) }
            "call" -> scope.launch { call(m.id as Int, m.name as String, m.args as String?) }
            "watch" -> scope.launch { watch(m.id as Int, m.name as String) }
            "unwatch" -> watches.remove(m.id as Int)?.cancel()
            "flush" -> saveDb()
        }
    }

    private suspend fun start(userAgent: String, wasm: Uint8Array?) {
        try {
            val idb = Idb.open("takeoutfm").also { idb = it }
            val stores = JsStore(idb.get("stores") as String?) { idb.put("stores", it) }
            val secrets = JsStore(idb.get("secrets") as String?) { idb.put("secrets", it) }
            val (db, driver) = JsDatabase.open(loadSqlJs(wasm), idb.get("db").unsafeCast<Uint8Array?>(), ::dbChanged)
            this.driver = driver
            val core = BridgeCore(secrets::named, stores::named, db, userAgent, httpEngine().create(), reportPlaysByDefault = false)
            calls.complete(CoreCalls(core))
            post("ready", "version" to CoreCalls.BridgeVersion)
        } catch (e: Throwable) {
            post("failed", "error" to (e.message ?: e.toString()))
        }
    }

    private suspend fun call(id: Int, name: String, args: String?) {
        val core = calls.await()
        val (result, error) = if (CoreCalls.isOrdered(name)) {
            inOrder.withLock { core.answer(name, args) }
        } else {
            core.answer(name, args)
        }
        post("reply", "id" to id, "result" to result, "error" to error?.let { bridgeJson.encodeToString(CallError.serializer(), it) })
    }

    private suspend fun watch(id: Int, name: String) {
        val flow = calls.await().watchable(name)
        if (flow == null) {
            post("reply", "id" to id, "error" to bridgeJson.encodeToString(CallError.serializer(), CallError("unknown", name)))
            return
        }
        watches[id] = scope.launch {
            flow.collect { value -> post("value", "id" to id, "value" to value.toString()) }
        }
    }

    /** A write: the database is saved a second later, once the writes around it are done. */
    private fun dbChanged() {
        saveJob?.cancel()
        saveJob = scope.launch {
            delay(SaveDelayMs)
            saveDb()
        }
    }

    private fun saveDb() {
        saveJob?.cancel()
        saveJob = null
        val bytes = driver?.export() ?: return
        idb?.put("db", bytes)
    }

    private fun post(type: String, vararg fields: Pair<String, Any?>) {
        val message: dynamic = js("{}")
        message.type = type
        for ((name, value) in fields) message[name] = value
        self.postMessage(message)
    }

    private const val SaveDelayMs = 1_000L
}

/** The worker's entry: listens for the page's messages (and does nothing outside a worker, as in tests). */
fun main() {
    val inWorker = js("typeof WorkerGlobalScope !== 'undefined' && self instanceof WorkerGlobalScope") as Boolean
    if (inWorker) CoreWorker.listen()
}
