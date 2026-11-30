package com.takeoutfm.tv.presentation.utils

import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type

/**
 * For a screen a long press opens: the select key still held from that press (its repeats and
 * its release) is ignored until a fresh press, so it doesn't click what the screen focuses first
 * (a station page's Listen started playing).
 */
fun Modifier.ignoreHeldSelect(): Modifier = composed {
    var fresh by remember { mutableStateOf(false) }
    onPreviewKeyEvent { event ->
        val code = event.nativeKeyEvent.keyCode
        val select = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER ||
            code == KeyEvent.KEYCODE_NUMPAD_ENTER
        if (!select || fresh) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) {
            fresh = true
            false
        } else {
            true
        }
    }
}
