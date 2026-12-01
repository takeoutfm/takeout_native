package com.takeoutfm.android.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.takeoutfm.android.R
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

/** A grid tile: a square cover (music) or a 2:3 poster (movies, TV). */
data class Tile(
    val id: String,
    val title: String,
    val subtitle: String,
    val imageUri: String,
    val poster: Boolean = false,
    /** Watched fraction 0–1, shown as a bar under the art (Continue Watching); null for none. */
    val progress: Float? = null,
    /** Its media's ETag on Continue Watching's tiles, for their menu (VIDEO-12); else "". */
    val etag: String = "",
)

/**
 * Tiles sized by a maximum width (more columns on wider screens, as the Flutter app's grids),
 * titles under the art.
 */
@Composable
fun TileGrid(
    tiles: List<Tile>,
    onClick: (Tile) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(12.dp),
    /** Continue Watching: a tile with an ETag gets a menu (⋮, or a long press) to remove it. */
    onRemove: ((Tile) -> Unit)? = null,
) {
    val poster = tiles.firstOrNull()?.poster == true
    val minWidth: Dp = if (poster) 112.dp else 150.dp
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minWidth),
        modifier = modifier.fillMaxSize(),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        items(tiles, key = { it.id }) { tile -> TileItem(tile, onClick, onRemove.takeIf { tile.etag.isNotEmpty() }) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TileItem(tile: Tile, onClick: (Tile) -> Unit, onRemove: ((Tile) -> Unit)? = null) {
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .combinedClickable(
                onClick = { onClick(tile) },
                onLongClick = onRemove?.let { { menu = true } },
            )
    ) {
        Art(tile.imageUri, tile.title, Modifier.fillMaxWidth().aspectRatio(if (tile.poster) 2f / 3f else 1f))
        tile.progress?.let { fraction ->
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
        }
        Row {
            Column(Modifier.weight(1f)) {
                Text(
                    tile.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
                if (tile.subtitle.isNotEmpty()) {
                    Text(
                        tile.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onRemove != null) Box {
                IconButton(onClick = { menu = true }, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.remove_from_continue_watching)) },
                        onClick = {
                            menu = false
                            onRemove(tile)
                        },
                    )
                }
            }
        }
    }
}

/** Artwork, or [title] on a tinted tile when there's none. */
@Composable
fun Art(uri: String, title: String, modifier: Modifier, shape: RoundedCornerShape = RoundedCornerShape(8.dp)) {
    Box(
        modifier
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (uri.isEmpty()) {
            Text(
                title,
                style = MaterialTheme.typography.titleSmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 3,
                modifier = Modifier.padding(8.dp),
            )
        } else {
            AsyncImage(
                model = uri,
                // Decorative: the title is always shown beside it, so TalkBack reads it once.
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/** A loading spinner or, once loaded with nothing to show, [empty]. */
@Composable
fun LoadingOrEmpty(loading: Boolean, empty: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        if (loading) {
            CircularProgressIndicator()
        } else {
            Text(empty, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}
