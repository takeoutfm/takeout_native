package com.takeoutfm.android.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Whether the player's controls under the pages (the mini player, the play/pause button) are
 * left out: a page that is the player itself asks for it (a station's page while that station
 * is playing, RADIO-14). The page asking last owns it, so one going away as another comes
 * doesn't undo the other's.
 */
class PlayerBarHider {
    private var owner by mutableStateOf<Any?>(null)
    val hidden: Boolean get() = owner != null

    internal fun set(token: Any, hide: Boolean) {
        if (hide) owner = token else if (owner === token) owner = null
    }
}

val LocalPlayerBarHider = staticCompositionLocalOf { PlayerBarHider() }

/** Hides the player's controls under this page while [hide], and while the page is shown. */
@Composable
fun HidePlayerBar(hide: Boolean) {
    val hider = LocalPlayerBarHider.current
    val token = remember { Any() }
    DisposableEffect(hider, hide) {
        hider.set(token, hide)
        onDispose { hider.set(token, false) }
    }
}
