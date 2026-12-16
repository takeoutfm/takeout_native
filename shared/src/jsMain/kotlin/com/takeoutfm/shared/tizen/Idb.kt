package com.takeoutfm.shared.tizen

import kotlinx.coroutines.await
import kotlin.js.Promise

/**
 * The worker's saved state in IndexedDB (workers have no localStorage): one object store of
 * values by key: "stores" and "secrets" (JSON text), "db" (the database file's bytes).
 */
internal class Idb private constructor(private val db: dynamic) {
    suspend fun get(key: String): dynamic = request { db.transaction(Store).objectStore(Store).get(key) }

    /** Saved in the order asked (IndexedDB runs one store's transactions in order). */
    fun put(key: String, value: Any?) {
        db.transaction(Store, "readwrite").objectStore(Store).put(value, key)
    }

    companion object {
        private const val Store = "values"

        suspend fun open(name: String): Idb {
            var db = openVersion(name, null)
            // A database left without the store (an interrupted first start) gets it now.
            if (!(db.objectStoreNames.contains(Store) as Boolean)) {
                val version = (db.version as Number).toInt() + 1
                db.close()
                db = openVersion(name, version)
            }
            return Idb(db)
        }

        private suspend fun openVersion(name: String, version: Int?): dynamic = request {
            val factory: dynamic = js("self.indexedDB")
            val req = if (version == null) factory.open(name) else factory.open(name, version)
            req.onupgradeneeded = { _: dynamic ->
                val db = req.result
                if (!(db.objectStoreNames.contains(Store) as Boolean)) db.createObjectStore(Store)
                Unit
            }
            req
        }

        private suspend fun request(make: () -> dynamic): dynamic = Promise<dynamic> { resolve, reject ->
            val req = make()
            req.onsuccess = { _: dynamic -> resolve(req.result); Unit }
            req.onerror = { _: dynamic -> reject(Error("IndexedDB: ${req.error}")); Unit }
        }.await()
    }
}
