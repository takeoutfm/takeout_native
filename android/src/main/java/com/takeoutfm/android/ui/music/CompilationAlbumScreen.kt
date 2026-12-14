package com.takeoutfm.android.ui.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.Hyphens
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import com.takeoutfm.android.R
import com.takeoutfm.android.ui.common.Art
import com.takeoutfm.android.ui.common.LoadingOrEmpty
import com.takeoutfm.android.ui.main.CompilationAlbumRoute
import com.takeoutfm.android.ui.main.MainViewModel
import com.takeoutfm.media.offline.CacheStatus
import com.takeoutfm.shared.music.AlbumDetails
import com.takeoutfm.shared.music.CompilationAlbum
import com.takeoutfm.shared.music.TakeoutMusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** A compilation's details and the album in it that the page shows. */
data class CompilationAlbumPage(val details: AlbumDetails, val album: CompilationAlbum)

@HiltViewModel
class CompilationAlbumViewModel @Inject constructor(
    saved: SavedStateHandle,
    music: TakeoutMusicRepository,
) : ViewModel() {
    private val route = saved.toRoute<CompilationAlbumRoute>()
    /** The compilation's id. */
    val id = route.id
    private val _state = MutableStateFlow<Load<CompilationAlbumPage>>(Load.Loading)
    val state: StateFlow<Load<CompilationAlbumPage>> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                val details = music.albumDetails(id)
                // Gone if a later sync no longer finds the album on these discs.
                details.albums.firstOrNull { it.disc == route.disc }
                    ?.let { Load.Loaded(CompilationAlbumPage(details, it)) } ?: Load.Failed
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed
            }
        }
    }
}

/**
 * One album within a compilation (LIB-18): its own cover, name and year, "From <compilation>",
 * Play, Shuffle, Add to queue and Download for just its discs, and their tracks. It's made from
 * the compilation, as the matched release usually isn't in the library; its download is a group
 * of its own on the Downloads page.
 */
@Composable
fun CompilationAlbumScreen(main: MainViewModel, nav: MusicNav, viewModel: CompilationAlbumViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorites by main.favoriteEtags.collectAsStateWithLifecycle()
    val downloads by main.downloads.collectAsStateWithLifecycle()
    val playingEtag by main.playingEtag.collectAsStateWithLifecycle()
    val page = (state as? Load.Loaded)?.value
    MusicPage(title = page?.album?.album?.name.orEmpty(), onBack = nav.back) { padding ->
        if (page == null) {
            LoadingOrEmpty(state is Load.Loading, stringResource(R.string.cant_load), Modifier.padding(padding))
            return@MusicPage
        }
        val (details, album) = page
        val id = viewModel.id
        val tracks = details.tracks.filter { it.discNum in album.discs }
        val play = { index: Int, shuffle: Boolean -> main.playDiscs(id, album.disc, album.lastDisc, album.album.name, index, shuffle) }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                // Large fonts: the title goes under the cover, where it has the full width.
                val stacked = LocalDensity.current.fontScale > 1.3f
                val header = @Composable { content: @Composable () -> Unit ->
                    if (stacked) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
                    } else {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) { content() }
                    }
                }
                header {
                    Art(album.album.coverUri, album.album.name, Modifier.size(160.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            album.album.name,
                            style = MaterialTheme.typography.titleLarge.copy(hyphens = Hyphens.None, lineBreak = LineBreak.Heading),
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            details.album.artist,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.clickable(enabled = details.artistId.isNotEmpty()) { nav.openArtist(details.artistId) },
                        )
                        if (album.album.year.isNotEmpty()) Text(album.album.year, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        // Not a link: the page opens only from the compilation, so Back goes there.
                        Text(
                            stringResource(R.string.compilation_from, details.album.name),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { play(0, false) }) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.play_all), modifier = Modifier.padding(start = 6.dp))
                    }
                    FilledTonalButton(onClick = { play(0, true) }) {
                        Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(R.string.shuffle), modifier = Modifier.padding(start = 6.dp))
                    }
                    IconButton(onClick = { main.enqueueDiscs(id, album.disc, album.lastDisc) }) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = stringResource(R.string.add_to_queue))
                    }
                    // The album's tracks, whichever group they were downloaded in.
                    val allDownloaded = tracks.isNotEmpty() && tracks.all { downloads[it.etag]?.status == CacheStatus.Cached }
                    IconButton(onClick = { main.downloadDiscs(id, album.disc, album.lastDisc, album.album.name) }, enabled = !allDownloaded) {
                        Icon(
                            if (allDownloaded) Icons.Filled.DownloadDone else Icons.Filled.Download,
                            contentDescription = stringResource(if (allDownloaded) R.string.downloaded else R.string.download),
                        )
                    }
                }
            }
            tracks.forEachIndexed { index, track ->
                // An album of several discs heads each: "Disc 2 of 2", with the disc's own title
                // unless it's the album's.
                if (album.discCount > 1 && (index == 0 || tracks[index - 1].discNum != track.discNum)) {
                    item(key = "disc-${track.discNum}") {
                        val number = track.discNum - album.disc + 1
                        SectionTitle(
                            if (album.names(track.discNum) || track.discTitle.isEmpty()) {
                                stringResource(R.string.album_disc_of, number, album.discCount)
                            } else {
                                stringResource(R.string.album_disc_of_titled, number, album.discCount, track.discTitle)
                            }
                        )
                    }
                }
                item(key = track.id) {
                    TrackRow(
                        track = track,
                        favorite = track.etag in favorites,
                        downloaded = downloads[track.etag]?.status,
                        playing = track.etag.isNotEmpty() && track.etag == playingEtag,
                        onClick = { play(index, false) },
                        onFavorite = { main.setTrackFavorite(track.etag, it) },
                        onEnqueue = { last -> main.enqueueTrack(track.id, last) },
                        onAddToPlaylist = { main.addToPlaylist(com.takeoutfm.android.ui.main.AddTarget.TrackTarget(track.id)) },
                        number = track.trackNum,
                    )
                }
            }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
}
