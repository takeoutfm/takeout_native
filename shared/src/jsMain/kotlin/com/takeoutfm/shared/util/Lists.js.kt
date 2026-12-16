package com.takeoutfm.shared.util

internal actual fun decompose(s: String): String = s.asDynamic().normalize("NFD") as String
