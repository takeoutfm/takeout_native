package com.takeoutfm.shared.store

import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json

/**
 * The TV's stores, kept as one JSON object the worker loaded from IndexedDB ([saved]) and hands
 * back whole to [save] after every change. [named] gives each user its own keys, as Linux's
 * SecretStore does. The TV has no keychain, so the "encrypted" stores (session, ListenBrainz)
 * are a second one of these: the app's storage is its own.
 */
class JsStore(saved: String?, private val save: (String) -> Unit) {
    private val serializer = MapSerializer(String.serializer(), String.serializer())
    private var values: Map<String, String> =
        saved?.let { runCatching { Json.decodeFromString(serializer, it) }.getOrNull() }.orEmpty()

    fun named(name: String): KeyValueStore = object : KeyValueStore {
        override fun getString(key: String): String? = values["$name.$key"]

        override fun putStrings(values: Map<String, String>) =
            update { it + values.mapKeys { (k, _) -> "$name.$k" } }

        override fun remove(vararg keys: String) = update { it - keys.map { k -> "$name.$k" }.toSet() }
    }

    private fun update(change: (Map<String, String>) -> Map<String, String>) {
        val updated = change(values)
        if (updated == values) return
        values = updated
        save(Json.encodeToString(serializer, updated))
    }
}
