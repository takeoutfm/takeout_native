package com.takeoutfm.android.ui.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.unit.Constraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.takeoutfm.android.R
import com.takeoutfm.android.ui.common.Art
import com.takeoutfm.shared.music.Album
import com.takeoutfm.shared.music.Artist
import com.takeoutfm.shared.music.Track

/** Where the music pages can go; each tab's NavHost provides one. */
class MusicNav(
    val openArtist: (String) -> Unit,
    val openAlbum: (String) -> Unit,
    /** An album within a compilation (LIB-18): (compilation id, the album's first disc). */
    val openCompilationAlbum: (String, Int) -> Unit,
    val openQueue: (kind: String, id: String, title: String) -> Unit,
    val openPlaylists: () -> Unit,
    val openRecentTracks: () -> Unit,
    val openActivity: () -> Unit,
    val openPodcast: (String) -> Unit,
    /** A podcast episode's page: (series id, episode id). */
    val openEpisode: (String, String) -> Unit,
    val openDownloads: () -> Unit,
    val openSearch: () -> Unit,
    /** An artist's Want List: (artist id, name). */
    val openWantList: (String, String) -> Unit,
    /** An artist's shows from setlist.fm: (artist id, name). */
    val openSetlists: (String, String) -> Unit,
    /** A show's setlist, by setlist.fm's id. */
    val openSetlist: (String) -> Unit,
    /** An artist's current tour setlist: (artist id, name). */
    val openTourSetlist: (String, String) -> Unit,
    /** A live station's page (its schedule), by station id. */
    val openStation: (String) -> Unit,
    val back: () -> Unit,
)

/** A pushed page: a back arrow and title over [content]. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MusicPage(
    title: String,
    onBack: () -> Unit,
    actions: @Composable () -> Unit = {},
    /** False while the page shows the title itself (an artist's header): it fades in when true. */
    titleVisible: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    val titleAlpha by animateFloatAsState(if (titleVisible) 1f else 0f, label = "title")
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            TopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.alpha(titleAlpha)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }
                },
                actions = { actions() },
            )
        },
        content = content,
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp),
    )
}

/** A horizontal row of album covers. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun AlbumShelf(
    title: String,
    albums: List<Album>,
    /** A long press's menu: (label, action) for each item; none for an empty list. */
    menu: List<Pair<String, (Album) -> Unit>> = emptyList(),
    onClick: (Album) -> Unit,
) {
    if (albums.isEmpty()) return
    SectionTitle(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(albums, key = { it.id }) { album ->
            var open by remember { mutableStateOf(false) }
            Column(
                Modifier
                    .width(140.dp)
                    .combinedClickable(
                        onClick = { onClick(album) },
                        onLongClick = if (menu.isEmpty()) null else ({ open = true }),
                    )
            ) {
                if (menu.isNotEmpty()) {
                    DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                        menu.forEach { (label, act) ->
                            DropdownMenuItem(text = { Text(label) }, onClick = { open = false; act(album) })
                        }
                    }
                }
                Art(album.coverUri, album.name, Modifier.size(140.dp))
                Text(album.name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                Text(
                    listOf(album.year, album.artist).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** A horizontal row of artist portraits. */
@Composable
fun ArtistShelf(title: String, artists: List<Artist>, onClick: (Artist) -> Unit) {
    if (artists.isEmpty()) return
    SectionTitle(title)
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(artists, key = { it.id }) { artist ->
            Column(
                Modifier
                    .width(104.dp)
                    .clickable { onClick(artist) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Art(artist.imageUri, artist.name, Modifier.size(96.dp), RoundedCornerShape(50))
                Text(
                    artist.name,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }
    }
}

/**
 * A track: its number (album pages) or cover, title and artist, a ♥ and a menu with Play next
 * and Add to queue.
 */
@Composable
fun TrackRow(
    track: Track,
    favorite: Boolean,
    onClick: () -> Unit,
    onFavorite: (Boolean) -> Unit,
    onEnqueue: (last: Boolean) -> Unit,
    onAddToPlaylist: (() -> Unit)? = null,
    number: Int? = null,
    showAlbum: Boolean = false,
    /** On the device (or downloading). */
    downloaded: com.takeoutfm.media.offline.CacheStatus? = null,
    /** The track playing (PLAY-13): marked in place of its number, or over its cover. */
    playing: Boolean = false,
) {
    var menu by remember { mutableStateOf(false) }
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        leadingContent = {
            if (number != null) {
                Box(Modifier.width(32.dp), contentAlignment = Alignment.Center) {
                    if (playing) PlayingIcon() else Text("$number", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                TrackArt(track.coverUri, track.album, playing, Modifier.size(48.dp).aspectRatio(1f))
            }
        },
        headlineContent = { PlayingTitle(track.title, playing) },
        supportingContent = {
            Text(
                if (showAlbum) listOf(track.artist, track.album).filter { it.isNotEmpty() }.joinToString(" · ") else track.artist,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                DownloadBadge(downloaded)
                if (track.etag.isNotEmpty()) {
                    IconButton(onClick = { onFavorite(!favorite) }) {
                        Icon(
                            if (favorite) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            contentDescription = stringResource(if (favorite) R.string.unfavorite else R.string.favorite),
                            tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                Box {
                    IconButton(onClick = { menu = true }) {
                        Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
                    }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.play_next)) }, onClick = { menu = false; onEnqueue(false) })
                        DropdownMenuItem(text = { Text(stringResource(R.string.add_to_queue)) }, onClick = { menu = false; onEnqueue(true) })
                        if (onAddToPlaylist != null) {
                            DropdownMenuItem(text = { Text(stringResource(R.string.add_to_playlist)) }, onClick = { menu = false; onAddToPlaylist() })
                        }
                    }
                }
            }
        },
    )
}

/** The mark on the track playing in a list (PLAY-13): an equalizer in the accent colour. */
@Composable
fun PlayingIcon(modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    Icon(Icons.Filled.GraphicEq, contentDescription = stringResource(R.string.playing_now), tint = tint, modifier = modifier)
}

/** A track's title in a list; the one playing (PLAY-13) in the accent colour. */
@Composable
fun PlayingTitle(title: String, playing: Boolean) {
    Text(
        title,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        color = if (playing) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Unspecified,
    )
}

/** A track's cover in a list, with the playing mark (PLAY-13) over it when it's the one playing. */
@Composable
fun TrackArt(uri: String, title: String, playing: Boolean, modifier: Modifier) {
    val shape = RoundedCornerShape(6.dp)
    Box(modifier, contentAlignment = Alignment.Center) {
        Art(uri, title, Modifier.matchParentSize(), shape)
        if (playing) {
            Box(Modifier.matchParentSize().clip(shape).background(Color.Black.copy(alpha = 0.5f)))
            PlayingIcon(tint = Color.White)
        }
    }
}

/** A button in an [ActionRow]: what it shows, and what it does. */
data class PageAction(val icon: ImageVector, val label: String, val onClick: () -> Unit)

/**
 * A page's actions in one row (LIB-6), in order: as many as fit as buttons, the rest in a ⋯ menu
 * at its end, so the row never wraps and more can be added. When dropping the buttons' icons lets
 * more of them fit (a 360 dp phone: Shuffle, Radio and Setlists, not just two), they go without.
 * The buttons shown share out the room left over, filling the row edge to edge.
 */
@Composable
fun ActionRow(actions: List<PageAction>, modifier: Modifier = Modifier) {
    SubcomposeLayout(modifier.fillMaxWidth()) { constraints ->
        val gap = 6.dp.roundToPx()
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, maxWidth = Constraints.Infinity)
        val moreWidth = subcompose("measure-more") { MoreButton(emptyList()) }.single().maxIntrinsicWidth(constraints.maxHeight)
        // how many fit, and the width they take, at the buttons' natural widths
        fun fitting(natural: List<Int>): Pair<Int, Int> {
            val all = natural.sum() + gap * (natural.size - 1)
            if (all <= width) return natural.size to all
            var used = moreWidth
            var fit = 0
            while (fit < natural.size && used + gap + natural[fit] <= width) {
                used += gap + natural[fit]
                fit++
            }
            return fit to used
        }
        val withIcons = actions.mapIndexed { i, action -> subcompose("icon-$i") { ActionButton(action, icon = true) }.single() }
        // natural widths from intrinsics: a button is measured once, below, at its share
        val iconWidths = withIcons.map { it.maxIntrinsicWidth(constraints.maxHeight) }
        var (fit, used) = fitting(iconWidths)
        var buttons = withIcons
        var natural = iconWidths
        if (fit < actions.size) {
            val plain = actions.mapIndexed { i, action -> subcompose("plain-$i") { ActionButton(action, icon = false) }.single() }
            val plainWidths = plain.map { it.maxIntrinsicWidth(constraints.maxHeight) }
            val (plainFit, plainUsed) = fitting(plainWidths)
            if (plainFit > fit) {
                fit = plainFit
                used = plainUsed
                buttons = plain
                natural = plainWidths
            }
        }
        val more = if (fit < actions.size) subcompose("more") { MoreButton(actions.drop(fit)) }.single().measure(loose) else null
        // the room left, shared out among the buttons shown (the last gets the odd pixels)
        val extra = if (fit > 0) (width - used).coerceAtLeast(0) else 0
        val shown = (0 until fit).map { i ->
            val share = extra / fit + if (i == fit - 1) extra % fit else 0
            buttons[i].measure(Constraints.fixedWidth(natural[i] + share))
        } + listOfNotNull(more)
        val height = shown.maxOfOrNull { it.height } ?: 0
        layout(width, height) {
            var x = 0
            shown.forEach {
                it.place(x, (height - it.height) / 2)
                x += it.width + gap
            }
        }
    }
}

@Composable
private fun ActionButton(action: PageAction, icon: Boolean) {
    FilledTonalButton(onClick = action.onClick, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)) {
        if (icon) {
            Icon(action.icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(action.label, maxLines = 1, softWrap = false)
    }
}

/** ⋯ with the actions that didn't fit. */
@Composable
private fun MoreButton(actions: List<PageAction>) {
    var open by remember { mutableStateOf(false) }
    Box {
        FilledTonalIconButton(onClick = { open = true }) {
            Icon(Icons.Filled.MoreHoriz, contentDescription = stringResource(R.string.more_options))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { action ->
                DropdownMenuItem(
                    text = { Text(action.label) },
                    leadingIcon = { Icon(action.icon, contentDescription = null) },
                    onClick = {
                        open = false
                        action.onClick()
                    },
                )
            }
        }
    }
}
