@file:OptIn(ExperimentalStdlibApi::class, ExperimentalJsExport::class)

package com.takeoutfm.shared.util

@JsModule("@js-joda/timezone")
@JsNonModule
private external object JsJodaTimeZoneModule

/**
 * The IANA time-zone rules for kotlinx-datetime: on JS it has none of its own, so without them
 * `TimeZone.of` and the system's zone fail. Loaded when the module is.
 */
@EagerInitialization
private val timeZones: dynamic = JsJodaTimeZoneModule
