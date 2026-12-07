package com.takeoutfm.tv.presentation.utils

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import com.takeoutfm.tv.R

/**
 * The ETag of the track playing (paused too), or "" for none, a stream or live radio: track lists
 * mark the row it matches (PLAY-13). By ETag, as the same track's URL differs by queue. Provided
 * by the app around every page.
 */
val LocalPlayingEtag = compositionLocalOf { "" }

/** Whether the track with [etag] is the one playing (PLAY-13). */
@Composable
fun isPlayingTrack(etag: String): Boolean = etag.isNotEmpty() && etag == LocalPlayingEtag.current

/** A playing track's title colour: the accent, unless its row is focused (and inverted). */
@Composable
fun playingTitleColor(playing: Boolean, focused: Boolean): Color =
    if (playing && !focused) MaterialTheme.colorScheme.primary else LocalContentColor.current

/** The mark on the track playing (PLAY-13): an equalizer, in the accent colour unless [tint] says otherwise. */
@Composable
fun PlayingIcon(modifier: Modifier = Modifier, size: Dp = 24.dp, tint: Color = MaterialTheme.colorScheme.primary) {
    Icon(
        Icons.Filled.GraphicEq,
        contentDescription = stringResource(R.string.music_playing_now),
        tint = tint,
        modifier = modifier.size(size),
    )
}

/** Darkens a cover and puts the playing mark over it (PLAY-13); goes in a [Box] over the image. */
@Composable
fun BoxScope.PlayingOverCover(size: Dp = 24.dp) {
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.5f)))
    PlayingIcon(Modifier.align(Alignment.Center), size = size, tint = Color.White)
}
