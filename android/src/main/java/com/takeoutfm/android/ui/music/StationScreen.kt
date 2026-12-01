package com.takeoutfm.android.ui.music

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material3.OutlinedButton
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.blur
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
import com.takeoutfm.android.ui.common.HidePlayerBar
import com.takeoutfm.android.ui.common.LoadingOrEmpty
import com.takeoutfm.android.ui.main.MainViewModel
import com.takeoutfm.android.ui.main.StationRoute
import com.takeoutfm.shared.music.RadioSchedule
import com.takeoutfm.shared.music.RadioTrack
import com.takeoutfm.shared.music.ScheduleRow
import com.takeoutfm.shared.music.ShowAiring
import com.takeoutfm.shared.music.StationPage
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.music.laterRows
import com.takeoutfm.shared.music.trackOn
import com.takeoutfm.shared.music.showOn
import com.takeoutfm.media.NowPlaying
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.Date
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** A live station's page as loaded so far, and the server's time it's drawn for. */
data class StationState(val page: StationPage, val nowMs: Long)

@HiltViewModel
class StationViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val music: TakeoutMusicRepository,
) : ViewModel() {
    val stationId = saved.toRoute<StationRoute>().id
    private val _state = MutableStateFlow<Load<StationState?>>(Load.Loading)
    val state: StateFlow<Load<StationState?>> = _state.asStateFlow()
    private val moreLock = Mutex()
    private var noMore = false
    /** When the page was last fetched (device clock), so a station with nothing on isn't asked each minute. */
    private var fetchedAt = 0L

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = fetch() ?: Load.Failed
        }
    }

    /** The page afresh, or null when that failed (a station off the air is Loaded(null)). */
    private suspend fun fetch(): Load<StationState?>? {
        fetchedAt = System.currentTimeMillis()
        return try {
            noMore = false
            Load.Loaded(music.stationPage(stationId)?.let { StationState(it, serverNow(it.schedule)) })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** The next hours of the schedule, as the list nears its end; until the server's horizon. */
    fun more() {
        viewModelScope.launch {
            moreLock.withLock {
                val current = (_state.value as? Load.Loaded)?.value ?: return@withLock
                if (noMore) return@withLock
                val last = current.page.schedule.tracks.lastOrNull() ?: return@withLock
                val more = try {
                    music.stationMore(stationId, last.endMs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@withLock // asked again as the list scrolls
                }
                if (more == null || more.tracks.isEmpty()) {
                    noMore = true
                    return@withLock
                }
                _state.update { load ->
                    val s = (load as? Load.Loaded)?.value ?: return@update load
                    val schedule = s.page.schedule
                    Load.Loaded(
                        s.copy(
                            page = s.page.copy(
                                schedule = schedule.copy(
                                    tracks = schedule.tracks + more.tracks,
                                    shows = (schedule.shows + more.shows).distinctBy { it.name },
                                )
                            )
                        )
                    )
                }
            }
        }
    }

    /**
     * Keeps the page current while it's shown (FRESH-1, FRESH-2): run from STARTED, so it
     * catches up at once when the page or the screen comes back. Moves "on now" along as each
     * track ends (a minute at most, or when nothing's on), and fetches the page afresh once the
     * loaded schedule has under 30 minutes left (left open overnight, it had ended); not more
     * than once a minute, and a failure keeps what's shown.
     */
    suspend fun follow() {
        while (true) {
            val s = (_state.value as? Load.Loaded)?.value
            if (s != null) {
                val nowMs = serverNow(s.page.schedule)
                val end = s.page.schedule.tracks.lastOrNull()?.endMs ?: 0L
                val fresh = if (end - nowMs < 30 * 60_000L && System.currentTimeMillis() - fetchedAt > 60_000L) fetch() else null
                _state.update { load ->
                    when {
                        fresh != null -> fresh
                        load is Load.Loaded && load.value != null -> Load.Loaded(load.value.copy(nowMs = serverNow(load.value.page.schedule)))
                        else -> load
                    }
                }
            } else if (_state.value is Load.Failed || _state.value == Load.Loaded(null)) {
                if (System.currentTimeMillis() - fetchedAt > 60_000L) fetch()?.let { _state.value = it }
            }
            val st = (_state.value as? Load.Loaded)?.value
            val nowMs = st?.let { serverNow(it.page.schedule) } ?: 0L
            // The next change: the end of the track on now, or the start of the next one.
            val next = st?.page?.schedule?.tracks?.firstNotNullOfOrNull { t ->
                when {
                    t.startMs > nowMs -> t.startMs
                    t.endMs > nowMs -> t.endMs
                    else -> null
                }
            }
            delay(if (next == null) 60_000L else (next - nowMs + 500).coerceIn(1_000L, 60_000L))
        }
    }

    private fun serverNow(schedule: RadioSchedule) = System.currentTimeMillis() + schedule.skewMs
}

/**
 * A live station's page (RADIO-14): the station (what it is, Listen), what's on now and until
 * when, the shows coming up, then the schedule after what's on now by hour and show, loading
 * more as it scrolls. A track can be played on its
 * own, queued or ♥'d; the station itself can only be tuned in to.
 */
@Composable
fun StationScreen(main: MainViewModel, nav: MusicNav, viewModel: StationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorites by main.favoriteEtags.collectAsStateWithLifecycle()
    val playing by main.nowPlaying.collectAsStateWithLifecycle()
    val s = (state as? Load.Loaded)?.value
    // Tuned in, the hero is the player: no mini player or play button under it (RADIO-14).
    HidePlayerBar(playing.current?.live?.stationId == viewModel.stationId)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.follow() } }
    MusicPage(title = s?.page?.station?.name.orEmpty(), onBack = nav.back) { padding ->
        if (s == null) {
            LoadingOrEmpty(state is Load.Loading, stringResource(R.string.cant_load), Modifier.padding(padding))
            return@MusicPage
        }
        val page = s.page
        val now = remember(page.schedule, s.nowMs) { trackOn(page.schedule.tracks, s.nowMs) }
        // Each track has its time, so no hour headings; a show's still marks its start.
        val rows = remember(page.schedule, s.nowMs) {
            laterRows(page.schedule.tracks, page.schedule.shows, s.nowMs).filter { it.kind != ScheduleRow.Kind.Hour }
        }
        val coming = page.comingUp.filter { it.startMs > s.nowMs }
        val list = rememberLazyListState()
        // More of the schedule as the end comes into view.
        val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 6 } == true } }
        LaunchedEffect(list) {
            snapshotFlow { nearEnd }.distinctUntilChanged().filter { it }.collect { viewModel.more() }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 96.dp)) {
            item(key = "hero") { Hero(page, now, showOn(page, s.nowMs), playing, main) }
            if (coming.isNotEmpty()) {
                item(key = "coming") {
                    SectionTitle(stringResource(R.string.coming_up))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(coming, key = { "${it.name}-${it.startMs}" }) { ShowCard(it, page.schedule.skewMs) }
                    }
                }
            }
            if (rows.isNotEmpty()) item(key = "later") { SectionTitle(stringResource(R.string.up_next)) }
            items(rows, key = { "${it.kind}-${it.startMs}" }) { row ->
                when (row.kind) {
                    ScheduleRow.Kind.Hour -> {}
                    ScheduleRow.Kind.Show -> ShowHeading(row.show!!, page.schedule.skewMs)
                    ScheduleRow.Kind.Track -> {
                        val track = row.track!!
                        ScheduleTrack(
                            track = track,
                            skewMs = page.schedule.skewMs,
                            favorite = track.etag in favorites,
                            main = main,
                        )
                    }
                }
            }
        }
    }
}

/**
 * What's on now over its own cover blurred: the cover, ON AIR with the station and the show on,
 * the track and how far into it, and Listen (or what the player is doing with the station).
 * Off the air: the station and what it is.
 */
@Composable
private fun Hero(page: StationPage, now: RadioTrack?, show: ShowAiring?, playing: NowPlaying, main: MainViewModel) {
    val cover = now?.imageUri?.ifEmpty { null } ?: page.station.imageUri
    val skew = page.schedule.skewMs
    Box(Modifier.fillMaxWidth()) {
        if (cover.isNotEmpty()) {
            Art(cover, "", Modifier.matchParentSize().blur(32.dp), RoundedCornerShape(0.dp))
        }
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.5f),
                    1f to MaterialTheme.colorScheme.surface,
                )
            )
        )
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Art(cover, now?.album ?: page.station.name, Modifier.size(128.dp), RoundedCornerShape(8.dp))
                Column(Modifier.padding(start = 16.dp).weight(1f)) {
                    if (now != null) {
                        OnAir(page.station.name, show, skew)
                        Text(
                            now.title,
                            style = MaterialTheme.typography.headlineSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                        Text(now.artist, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else if (page.station.description.isNotEmpty()) {
                        Text(page.station.description, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
            if (now != null) TrackProgress(now, skew, Modifier.padding(top = 16.dp))
            ListenButton(page.station.id, playing, main, Modifier.padding(top = 12.dp))
        }
    }
}

/** ON AIR, the station, and the show on and until when. */
@Composable
private fun OnAir(station: String, show: ShowAiring?, skew: Long) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.on_air),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            listOfNotNull(station, show?.let { it.name + " " + stringResource(R.string.until_time, clock(it.endMs, skew)) })
                .joinToString(" · "),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** How far into the track on now the station is, and until when; moves every few seconds while shown. */
@Composable
private fun TrackProgress(track: RadioTrack, skew: Long, modifier: Modifier = Modifier) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var deviceNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                deviceNow = System.currentTimeMillis()
                delay(5_000)
            }
        }
    }
    val length = (track.endMs - track.startMs).coerceAtLeast(1)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        LinearProgressIndicator(
            progress = { ((deviceNow + skew - track.startMs).toFloat() / length).coerceIn(0f, 1f) },
            modifier = Modifier.weight(1f),
            gapSize = 0.dp,
            drawStopIndicator = {},
        )
        Text(
            stringResource(R.string.until_time, clock(track.endMs, skew)),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/**
 * Listen, or what the player is doing with this station: Listening (a tap pauses), Resume, or
 * Jump to live once behind live.
 */
@Composable
private fun ListenButton(stationId: String, playing: NowPlaying, main: MainViewModel, modifier: Modifier = Modifier) {
    val tunedIn = playing.current?.live?.stationId == stationId
    when {
        !tunedIn -> Button(onClick = { main.playStation(stationId) }, modifier = modifier) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Text(stringResource(R.string.listen), modifier = Modifier.padding(start = 4.dp))
        }
        playing.behindLive -> Button(onClick = { main.jumpToLive() }, modifier = modifier) {
            Icon(Icons.Filled.SkipNext, contentDescription = null)
            Text(stringResource(R.string.jump_to_live), modifier = Modifier.padding(start = 4.dp))
        }
        // Playing, or filling to play: either way it's this station.
        playing.playWhenReady -> OutlinedButton(onClick = { main.togglePlay() }, modifier = modifier) {
            Icon(Icons.Filled.GraphicEq, contentDescription = null)
            Text(stringResource(R.string.listening), modifier = Modifier.padding(start = 4.dp))
        }
        else -> Button(onClick = { main.togglePlay() }, modifier = modifier) {
            Icon(Icons.Filled.PlayArrow, contentDescription = null)
            Text(stringResource(R.string.resume), modifier = Modifier.padding(start = 4.dp))
        }
    }
}

/** A show coming up: its image, name and when ("Fri 6:00 PM–9:00 PM"). */
@Composable
private fun ShowCard(show: ShowAiring, skewMs: Long) {
    Card(Modifier.width(200.dp)) {
        if (show.imageUri.isNotEmpty()) {
            Art(show.imageUri, show.name, Modifier.fillMaxWidth().height(112.dp), RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
        }
        Column(Modifier.padding(12.dp)) {
            Text(show.name, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(airingLabel(show, skewMs), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ShowHeading(show: ShowAiring, skewMs: Long) {
    Row(Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (show.imageUri.isNotEmpty()) {
            Art(show.imageUri, show.name, Modifier.size(48.dp), RoundedCornerShape(6.dp))
            Spacer(Modifier.width(12.dp))
        }
        Column {
            Text(show.name, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
            Text(
                listOf(airingLabel(show, skewMs), show.description).filter { it.isNotEmpty() }.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A scheduled track: when it starts, its cover, title and artist, and a menu: play it on its
 * own, play it next or add it to the queue, ♥.
 */
@Composable
private fun ScheduleTrack(track: RadioTrack, skewMs: Long, favorite: Boolean, main: MainViewModel) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { menu = true }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            clock(track.startMs, skewMs),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.width(80.dp),
        )
        Art(track.imageUri, track.album, Modifier.size(44.dp), RoundedCornerShape(6.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                track.artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (favorite) {
            Icon(Icons.Filled.Favorite, contentDescription = stringResource(R.string.favorite), tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Filled.MoreVert, contentDescription = stringResource(R.string.more_options))
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(text = { Text(stringResource(R.string.play)) }, onClick = { menu = false; main.playTrack(track.trackId) })
                DropdownMenuItem(text = { Text(stringResource(R.string.play_next)) }, onClick = { menu = false; main.enqueueTrack(track.trackId, false) })
                DropdownMenuItem(text = { Text(stringResource(R.string.add_to_queue)) }, onClick = { menu = false; main.enqueueTrack(track.trackId, true) })
                if (track.etag.isNotEmpty()) {
                    DropdownMenuItem(
                        text = { Text(stringResource(if (favorite) R.string.unfavorite else R.string.favorite)) },
                        onClick = { menu = false; main.setTrackFavorite(track.etag, !favorite) },
                    )
                }
            }
        }
    }
}

/** [serverMs] by the device's clock, as "6:04 PM" (or "18:04"). */
@Composable
private fun clock(serverMs: Long, skewMs: Long): String =
    DateFormat.getTimeFormat(LocalContext.current).format(Date(serverMs - skewMs))

/** An hour's heading: "6:00 PM", with the day when it isn't today (a wall-clock hour, not skewed). */
@Composable
private fun hourLabel(ms: Long): String {
    val flags = DateUtils.FORMAT_SHOW_TIME or (if (DateUtils.isToday(ms)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
    return DateUtils.formatDateTime(LocalContext.current, ms, flags)
}

/** "6:00 – 9:00 PM", with the day when it isn't today. */
@Composable
private fun airingLabel(show: ShowAiring, skewMs: Long): String {
    val start = show.startMs - skewMs
    val flags = DateUtils.FORMAT_SHOW_TIME or (if (DateUtils.isToday(start)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
    return DateUtils.formatDateRange(LocalContext.current, start, show.endMs - skewMs, flags)
}
