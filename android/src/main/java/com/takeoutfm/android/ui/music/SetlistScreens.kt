package com.takeoutfm.android.ui.music

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationCity
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Stadium
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.material.icons.filled.Tour
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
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
import com.takeoutfm.android.ui.main.MainViewModel
import com.takeoutfm.android.ui.main.SetlistRoute
import com.takeoutfm.android.ui.main.SetlistsRoute
import com.takeoutfm.android.ui.main.TourSetlistRoute
import com.takeoutfm.shared.api.HttpException
import com.takeoutfm.shared.music.SetlistDetails
import com.takeoutfm.shared.music.SetlistSearch
import com.takeoutfm.shared.music.SetlistShow
import com.takeoutfm.shared.music.SetlistSong
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.music.TourSetlist
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Why setlists couldn't be shown: the server's 502 (setlist.fm), 400 (a bad search), else. */
enum class SetlistProblem { Unavailable, BadSearch, Failed }

private fun Exception.setlistProblem() = when ((this as? HttpException)?.code) {
    502 -> SetlistProblem.Unavailable
    400 -> SetlistProblem.BadSearch
    else -> SetlistProblem.Failed
}

private fun SetlistProblem.text() = when (this) {
    SetlistProblem.Unavailable -> R.string.setlists_unavailable
    SetlistProblem.BadSearch -> R.string.setlists_bad_search
    SetlistProblem.Failed -> R.string.cant_load
}

/** An artist's shows: the pages loaded so far of the newest shows, or of a search. */
data class ShowsState(
    val shows: List<SetlistShow> = emptyList(),
    val page: Int = 0,
    val pages: Int = 1,
    val url: String = "",
    val search: SetlistSearch = SetlistSearch(),
    val loading: Boolean = true,
    val problem: SetlistProblem? = null,
) {
    val hasMore: Boolean get() = page in 1 until pages
}

@HiltViewModel
class SetlistsViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val music: TakeoutMusicRepository,
) : ViewModel() {
    private val route = saved.toRoute<SetlistsRoute>()
    val artistId = route.artistId
    val artistName = route.name
    private val _state = MutableStateFlow(ShowsState())
    val state: StateFlow<ShowsState> = _state.asStateFlow()
    private var job: Job? = null

    init {
        load(SetlistSearch(), 1)
    }

    /** The shows matching [search] (all of them when it's empty), from the first page. */
    fun search(search: SetlistSearch) = load(search, 1)

    /** The next page; setlist.fm is asked only when asked for more (it has a daily limit). */
    fun more() {
        val s = _state.value
        if (s.hasMore && !s.loading) load(s.search, s.page + 1)
    }

    private fun load(search: SetlistSearch, page: Int) {
        job?.cancel()
        _state.update {
            if (page == 1) ShowsState(search = search) else it.copy(loading = true, problem = null)
        }
        job = viewModelScope.launch {
            try {
                val result = music.setlists(artistId, page, search)
                _state.update {
                    it.copy(
                        shows = if (page == 1) result.shows else it.shows + result.shows,
                        page = result.page,
                        pages = result.pages,
                        url = result.url.ifEmpty { it.url },
                        loading = false,
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // 404: no shows for this artist (or none found)
                val problem = if ((e as? HttpException)?.code == 404) null else e.setlistProblem()
                _state.update { it.copy(loading = false, problem = problem) }
            }
        }
    }
}

/** A setlist page's data: a show's or the tour's. */
sealed interface SetlistLoad {
    data object Loading : SetlistLoad
    data class Show(val setlist: SetlistDetails) : SetlistLoad
    data class Tour(val tour: TourSetlist) : SetlistLoad
    /** The tour: no recent shows with setlists. */
    data object NoTour : SetlistLoad
    data class Problem(val problem: SetlistProblem) : SetlistLoad
}

@HiltViewModel
class SetlistViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val music: TakeoutMusicRepository,
) : ViewModel() {
    val id = saved.toRoute<SetlistRoute>().id
    private val _state = MutableStateFlow<SetlistLoad>(SetlistLoad.Loading)
    val state: StateFlow<SetlistLoad> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                SetlistLoad.Show(music.setlist(id))
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SetlistLoad.Problem(e.setlistProblem())
            }
        }
    }
}

@HiltViewModel
class TourSetlistViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val music: TakeoutMusicRepository,
) : ViewModel() {
    private val route = saved.toRoute<TourSetlistRoute>()
    val artistId = route.artistId
    val artistName = route.name
    private val _state = MutableStateFlow<SetlistLoad>(SetlistLoad.Loading)
    val state: StateFlow<SetlistLoad> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            _state.value = try {
                music.tourSetlist(artistId)?.let { SetlistLoad.Tour(it) } ?: SetlistLoad.NoTour
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SetlistLoad.Problem(e.setlistProblem())
            }
        }
    }
}

/**
 * An artist's shows from setlist.fm, newest first (the server's /api/artists/{id}/setlists):
 * the current tour's setlist first, a search by city, venue and year, then each show's date,
 * venue, place and tour and how many of its songs are in the library. More pages load when
 * asked for, as setlist.fm has a daily limit.
 */
@Composable
fun SetlistsScreen(nav: MusicNav, viewModel: SetlistsViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    MusicPage(
        title = viewModel.artistName,
        onBack = nav.back,
        actions = {
            IconButton(onClick = { searching = !searching }) {
                Icon(
                    if (searching) Icons.Filled.SearchOff else Icons.Filled.Search,
                    contentDescription = stringResource(R.string.setlist_search_shows),
                )
            }
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = padding) {
            item {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.tour_setlist)) },
                    supportingContent = { Text(stringResource(R.string.tour_setlist_detail)) },
                    leadingContent = { Icon(Icons.Filled.Tour, contentDescription = null) },
                    trailingContent = { Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null) },
                    modifier = Modifier.clickable { nav.openTourSetlist(viewModel.artistId, viewModel.artistName) },
                )
            }
            when {
                searching -> item(key = "search") {
                    ShowSearch(state.search) { searching = false; viewModel.search(it) }
                }
                !state.search.isEmpty -> item(key = "chip") {
                    SearchChip(state.search, onEdit = { searching = true }, onClear = { viewModel.search(SetlistSearch()) })
                }
            }
            items(state.shows, key = { it.id }) { show ->
                ShowRow(show) { nav.openSetlist(show.id) }
            }
            item {
                when {
                    state.loading -> Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    state.problem != null -> Message(stringResource(state.problem!!.text()))
                    state.shows.isEmpty() -> Message(
                        stringResource(if (state.search.isEmpty) R.string.setlists_none else R.string.setlists_none_found)
                    )
                    state.hasMore -> TextButton(onClick = viewModel::more, modifier = Modifier.padding(horizontal = 8.dp)) {
                        Text(stringResource(R.string.setlist_more))
                    }
                }
            }
            item { SetlistSource(state.url, viewModel.artistName) }
            item { Spacer(Modifier.height(96.dp)) } // clear of the play button
        }
    }
}

/**
 * The search, opened by the top bar's search button: city, venue, then the year and Search.
 * Searching closes it, leaving [SearchChip] to show the search.
 */
@Composable
private fun ShowSearch(current: SetlistSearch, onSearch: (SetlistSearch) -> Unit) {
    var city by rememberSaveable { mutableStateOf(current.city) }
    var venue by rememberSaveable { mutableStateOf(current.venue) }
    var year by rememberSaveable { mutableStateOf(current.year) }
    val focus = LocalFocusManager.current
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { first.requestFocus() }
    val search = {
        focus.clearFocus()
        onSearch(SetlistSearch(city.trim(), venue.trim(), year))
    }
    val keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Search)
    val actions = KeyboardActions(onSearch = { search() })
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            city, { city = it }, Modifier.fillMaxWidth().focusRequester(first),
            label = { Text(stringResource(R.string.setlist_city)) },
            leadingIcon = { Icon(Icons.Filled.LocationCity, contentDescription = null) },
            singleLine = true, keyboardOptions = keyboard, keyboardActions = actions,
        )
        OutlinedTextField(
            venue, { venue = it }, Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.setlist_venue)) },
            leadingIcon = { Icon(Icons.Filled.Stadium, contentDescription = null) },
            singleLine = true, keyboardOptions = keyboard, keyboardActions = actions,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                year, { y -> year = y.filter(Char::isDigit).take(4) }, Modifier.weight(1f),
                label = { Text(stringResource(R.string.setlist_year)) },
                leadingIcon = { Icon(Icons.Filled.CalendarMonth, contentDescription = null) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Search),
                keyboardActions = actions,
            )
            Button(onClick = search) {
                Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.search))
            }
        }
    }
}

/** The search shown, as a chip: tap to change it, its ✕ to clear it. */
@Composable
private fun SearchChip(search: SetlistSearch, onEdit: () -> Unit, onClear: () -> Unit) {
    InputChip(
        selected = true,
        onClick = onEdit,
        label = { Text(listOf(search.city, search.venue, search.year).filter { it.isNotEmpty() }.joinToString(" · ")) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, Modifier.size(18.dp)) },
        trailingIcon = {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.setlist_clear),
                modifier = Modifier.size(18.dp).clickable(onClick = onClear),
            )
        },
        modifier = Modifier.padding(horizontal = 16.dp),
    )
}

@Composable
private fun ShowRow(show: SetlistShow, onClick: () -> Unit) {
    ListItem(
        modifier = Modifier.clickable(onClick = onClick),
        overlineContent = { Text(show.dateText) },
        headlineContent = { Text(show.venue, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        supportingContent = {
            Text(
                listOf(show.place, show.tour).filter { it.isNotEmpty() }.joinToString(" · "),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Text(
                if (show.songs > 0) stringResource(R.string.setlist_in_library, show.matched, show.songs)
                else stringResource(R.string.setlist_no_songs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}

/** A show's songs, in order, with Play for those in the library (/api/setlists/{id}). */
@Composable
fun SetlistScreen(main: MainViewModel, nav: MusicNav, viewModel: SetlistViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val setlist = (state as? SetlistLoad.Show)?.setlist
    val playingEtag by main.playingEtag.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    // the page starts with its title: the bar shows it once that has scrolled away
    val headerGone by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    MusicPage(title = setlist?.show?.venue.orEmpty(), onBack = nav.back, titleVisible = setlist == null || headerGone) { padding ->
        if (setlist == null) {
            LoadingOrEmpty(
                state is SetlistLoad.Loading,
                stringResource(((state as? SetlistLoad.Problem)?.problem ?: SetlistProblem.Failed).text()),
                Modifier.padding(padding),
            )
            return@MusicPage
        }
        val show = setlist.show
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = padding) {
            item {
                SetlistHeader(
                    title = show.venue,
                    lines = listOf(
                        "${setlist.artistName} · ${show.dayText}",
                        listOf(show.place, show.tour).filter { it.isNotEmpty() }.joinToString(" · "),
                        setlist.info,
                    ),
                    matched = show.matched,
                    total = show.songs,
                    onPlay = { main.playSetlist(show.id) },
                )
            }
            if (show.songs == 0) {
                item { Message(stringResource(R.string.setlist_no_songs_yet)) }
            }
            setlistSongs(setlist.songs, playingEtag) { main.playSetlist(show.id, it) }
            item { SetlistSource(show.url, setlist.artistName) }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
}

/**
 * The typical setlist of the artist's current tour (/api/artists/{id}/tour): the songs played
 * at half or more of its recent shows, in their usual order, with how many played each.
 */
@Composable
fun TourSetlistScreen(main: MainViewModel, nav: MusicNav, viewModel: TourSetlistViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val tour = (state as? SetlistLoad.Tour)?.tour
    val playingEtag by main.playingEtag.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val headerGone by remember { derivedStateOf { list.firstVisibleItemIndex > 0 } }
    MusicPage(
        title = tour?.tour?.ifEmpty { null } ?: stringResource(R.string.tour_setlist),
        onBack = nav.back,
        titleVisible = tour == null || headerGone,
    ) { padding ->
        if (tour == null) {
            LoadingOrEmpty(
                state is SetlistLoad.Loading,
                stringResource(
                    if (state is SetlistLoad.NoTour) R.string.setlist_no_tour
                    else ((state as? SetlistLoad.Problem)?.problem ?: SetlistProblem.Failed).text()
                ),
                Modifier.padding(padding),
            )
            return@MusicPage
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = padding) {
            item {
                SetlistHeader(
                    title = tour.tour.ifEmpty { stringResource(R.string.tour_setlist) },
                    lines = listOf(
                        viewModel.artistName,
                        if (tour.shows == 1) stringResource(R.string.setlist_tour_one_show, tour.datesText)
                        else stringResource(R.string.setlist_tour_shows, tour.shows, tour.datesText),
                    ),
                    matched = tour.matched,
                    total = tour.total,
                    onPlay = { main.playTourSetlist(viewModel.artistId) },
                )
            }
            setlistSongs(tour.songs, playingEtag) { main.playTourSetlist(viewModel.artistId, it) }
            item { SetlistSource(tour.url, tour.artistName) }
            item { Spacer(Modifier.height(96.dp)) }
        }
    }
}

/**
 * The title and its lines, Play and how much is in the library. No artist picture: the page is
 * the show (LIB-17), so it starts with its title.
 */
@Composable
private fun SetlistHeader(
    title: String,
    lines: List<String>,
    matched: Int,
    total: Int,
    onPlay: () -> Unit,
) {
    Column {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            lines.filter { it.isNotEmpty() }.forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (total > 0) {
                Row(
                    Modifier.padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (matched > 0) {
                        Button(onClick = onPlay) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.play))
                        }
                    }
                    Text(
                        stringResource(R.string.setlist_in_library_songs, matched, total),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

/**
 * The songs, in order, each encore under its heading. A song in the library is a row per track
 * (a medley has several) that plays the setlist from there; tape and songs not in the library
 * are greyed out.
 */
private fun LazyListScope.setlistSongs(songs: List<SetlistSong>, playingEtag: String, play: (Int) -> Unit) {
    var encore = 0
    songs.forEachIndexed { i, song ->
        if (song.encore != encore) {
            encore = song.encore
            val e = encore
            item(key = "encore-$i") {
                SectionTitle(
                    if (e > 1) stringResource(R.string.setlist_encore_n, e) else stringResource(R.string.setlist_encore)
                )
            }
        }
        if (song.tracks.isEmpty()) {
            item(key = "song-$i") {
                SongRow(
                    number = song.num,
                    coverUri = null,
                    title = song.name,
                    detail = listOf(
                        stringResource(if (song.tape) R.string.setlist_tape else R.string.setlist_not_in_library),
                        song.detail,
                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                    onClick = null,
                )
            }
        } else {
            song.tracks.forEachIndexed { t, track ->
                item(key = "song-$i-$t") {
                    SongRow(
                        number = if (t == 0) song.num else 0,
                        coverUri = track.coverUri,
                        title = track.title,
                        detail = listOf(track.album, song.detail).filter { it.isNotEmpty() }.joinToString(" · "),
                        onClick = { play(song.queueIndex + t) },
                        playing = track.etag.isNotEmpty() && track.etag == playingEtag,
                    )
                }
            }
        }
    }
}

/** A setlist row: its number in the show, the cover, title and detail; null [onClick]: greyed. */
@Composable
private fun SongRow(number: Int, coverUri: String?, title: String, detail: String, onClick: (() -> Unit)?, playing: Boolean = false) {
    ListItem(
        modifier = Modifier
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier.alpha(0.55f)),
        leadingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) {
                    if (number > 0) Text("$number", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Box(Modifier.size(44.dp)) {
                    if (coverUri != null) TrackArt(coverUri, title, playing, Modifier.fillMaxSize())
                }
            }
        },
        headlineContent = { PlayingTitle(title, playing) },
        supportingContent = if (detail.isEmpty()) null else {
            { Text(detail, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        },
    )
}

/** Credit to setlist.fm, as its terms ask: a link to the source, else to the site. */
@Composable
private fun SetlistSource(url: String, artistName: String) {
    val uri = LocalUriHandler.current
    val link = url.ifEmpty { "https://www.setlist.fm" }
    Text(
        if (url.isEmpty()) stringResource(R.string.setlist_source_site)
        else stringResource(R.string.setlist_source, artistName),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(horizontal = 8.dp, vertical = 12.dp)
            .clickable { runCatching { uri.openUri(link) } }
            .padding(8.dp),
    )
}

@Composable
private fun Message(text: String) {
    Text(
        text,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
    )
}
