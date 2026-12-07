package com.takeoutfm.tv.presentation.screens.music.common

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.onFocusChanged
import com.takeoutfm.tv.presentation.utils.PlayingIcon
import com.takeoutfm.tv.presentation.utils.PlayingOverCover
import com.takeoutfm.tv.presentation.utils.isPlayingTrack
import com.takeoutfm.tv.presentation.utils.playingTitleColor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import com.takeoutfm.shared.music.Track
import com.takeoutfm.tv.presentation.theme.JetStreamButtonShape
import com.takeoutfm.tv.presentation.theme.JetStreamCardShape
import com.takeoutfm.tv.presentation.utils.returnFocusTarget

/**
 * A music tab's scrolling column: tells the dashboard when it's scrolled to the top (to show
 * the top bar) and scrolls back up when the top bar is shown again, like the video tabs.
 */
@Composable
fun MusicTabColumn(
    onScroll: (isTopBarVisible: Boolean) -> Unit,
    isTopBarVisible: Boolean,
    modifier: Modifier = Modifier,
    content: LazyListScope.() -> Unit,
) {
    val listState = rememberLazyListState()
    val shouldShowTopBar by remember {
        derivedStateOf {
            listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 300
        }
    }
    LaunchedEffect(shouldShowTopBar) { onScroll(shouldShowTopBar) }
    LaunchedEffect(isTopBarVisible) {
        if (isTopBarVisible) listState.animateScrollToItem(0)
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 108.dp),
        modifier = modifier.fillMaxSize(),
        content = content,
    )
}

/** A short centred message, e.g. for an empty tab. */
@Composable
fun MusicMessage(text: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(48.dp),
        )
    }
}

/** A track as a list line: small cover, title, and artist · album; a long press for its menu. */
@Composable
fun MusicTrackRow(
    track: Track,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: String? = null,
) {
    MusicListRow(
        imageUri = track.coverUri,
        placeholderKey = track.album,
        title = track.title,
        subtitle = listOf(track.artist, track.album).filter { it.isNotEmpty() }.joinToString(" · "),
        onClick = onClick,
        modifier = modifier,
        onLongClick = onLongClick,
        trailing = trailing,
        playing = isPlayingTrack(track.etag),
    )
}

/**
 * A list line: small art (none when [imageUri] is null), title, a second line, and [trailing]
 * text at the end (a play count, a time). Focusable even with nothing to do, so the D-pad can
 * scroll through a list of records (Stream History).
 */
@Composable
fun MusicListRow(
    imageUri: String?,
    placeholderKey: String,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailing: String? = null,
    /** The track playing (PLAY-13): marked over its art, its title in the accent colour. */
    playing: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        onLongClick = onLongClick,
        shape = ClickableSurfaceDefaults.shape(JetStreamButtonShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            focusedContainerColor = MaterialTheme.colorScheme.inverseSurface,
        ),
        modifier = modifier
            .returnFocusTarget()
            .onFocusChanged { focused = it.hasFocus }
            .fillMaxWidth()
            .padding(vertical = 2.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            if (imageUri != null) {
                Box(
                    Modifier
                        .padding(end = 16.dp)
                        .size(44.dp)
                        .clip(JetStreamCardShape)
                ) {
                    MusicImage(
                        url = imageUri,
                        contentDescription = null,
                        modifier = Modifier.matchParentSize(),
                        placeholderKey = placeholderKey,
                    )
                    if (playing) PlayingOverCover()
                }
            } else if (playing) {
                PlayingIcon(Modifier.padding(end = 16.dp))
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = title,
                    color = playingTitleColor(playing, focused),
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (trailing != null) {
                Text(
                    text = trailing,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 16.dp),
                )
            }
        }
    }
}
