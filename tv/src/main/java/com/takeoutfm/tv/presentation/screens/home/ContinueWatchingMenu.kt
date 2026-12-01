package com.takeoutfm.tv.presentation.screens.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.SurfaceDefaults
import androidx.tv.material3.Text
import com.takeoutfm.tv.R
import com.takeoutfm.tv.data.entities.Movie
import com.takeoutfm.tv.presentation.screens.music.common.MusicButton
import com.takeoutfm.tv.presentation.theme.JetStreamCardShape
import com.takeoutfm.tv.presentation.utils.ignoreHeldSelect

/**
 * A Continue Watching card's menu, opened by a long press (VIDEO-12): remove it from the row
 * (its place forgotten, so it starts over).
 */
@Composable
fun ContinueWatchingMenu(
    movie: Movie,
    onRemove: () -> Unit,
    onDismissRequest: () -> Unit,
) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = onDismissRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = JetStreamCardShape,
            colors = SurfaceDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        ) {
            // Opened by a long press: the select key still held doesn't press the first item.
            Column(Modifier.ignoreHeldSelect().padding(24.dp)) {
                Text(
                    text = movie.name,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    modifier = Modifier.padding(top = 24.dp),
                ) {
                    MusicButton(
                        text = stringResource(R.string.remove_from_continue_watching),
                        icon = Icons.Default.Clear,
                        primary = true,
                        onClick = { onRemove(); onDismissRequest() },
                        modifier = Modifier.focusRequester(first),
                    )
                }
            }
        }
        LaunchedEffect(Unit) { first.requestFocus() }
    }
}
