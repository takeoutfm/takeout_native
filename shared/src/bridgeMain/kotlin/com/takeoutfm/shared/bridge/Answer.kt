package com.takeoutfm.shared.bridge

import com.takeoutfm.shared.api.HttpException
import kotlinx.coroutines.CancellationException
import kotlinx.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** Why a call failed, as the apps see it: kind "unknown", "cancelled", "http" (with [status]), "network", "argument" or "failed". */
@Serializable
data class CallError(val kind: String, val message: String = "", val status: Int = 0)

/**
 * Runs call [name] with [argsJson] (an object; null for none): its result's JSON (null for
 * none), or why it failed. The same for every transport (Linux's C, the TV's worker).
 */
suspend fun CoreCalls?.answer(name: String, argsJson: String?): Pair<String?, CallError?> = try {
    val calls = this ?: throw IllegalStateException("the core wasn't started")
    val parsed = argsJson?.let { bridgeJson.parseToJsonElement(it).jsonObject } ?: JsonObject(emptyMap())
    val value = calls.invoke(name, parsed)
    if (value == null) null to CallError("unknown", name) else value.toString() to null
} catch (e: CancellationException) {
    null to CallError("cancelled")
} catch (e: HttpException) {
    null to CallError("http", e.message.orEmpty(), e.code)
} catch (e: IOException) {
    null to CallError("network", e.message.orEmpty())
} catch (e: SerializationException) {
    null to CallError("argument", e.message.orEmpty())
} catch (e: IllegalArgumentException) {
    null to CallError("argument", e.message.orEmpty())
} catch (e: Throwable) {
    null to CallError("failed", e.message ?: e::class.simpleName.orEmpty())
}
