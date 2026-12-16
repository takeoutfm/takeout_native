package com.takeoutfm.shared.api

import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.engine.js.Js

/** fetch, in the TV's worker (and Node's, for tests). */
internal actual fun httpEngine(): HttpClientEngineFactory<*> = Js
