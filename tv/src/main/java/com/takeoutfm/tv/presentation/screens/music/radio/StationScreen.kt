package com.takeoutfm.tv.presentation.screens.music.radio

import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.SkipNext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.blur
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.takeoutfm.shared.music.RadioTrack
import com.takeoutfm.shared.music.ScheduleRow
import com.takeoutfm.shared.music.ShowAiring
import com.takeoutfm.shared.music.StationPage
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.music.laterRows
import com.takeoutfm.shared.music.trackOn
import com.takeoutfm.shared.music.showOn
import com.takeoutfm.media.MusicPlayer
import com.takeoutfm.media.NowPlaying
import com.takeoutfm.tv.R
import com.takeoutfm.tv.presentation.common.Error
import com.takeoutfm.tv.presentation.common.MusicHomeSkeleton
import com.takeoutfm.tv.presentation.screens.music.common.MusicImage
import com.takeoutfm.tv.presentation.screens.music.common.MusicMessage
import com.takeoutfm.tv.presentation.screens.music.player.QueueRef
import com.takeoutfm.tv.presentation.theme.JetStreamCardShape
import com.takeoutfm.tv.presentation.utils.focusOnInitialVisibility
import com.takeoutfm.tv.presentation.utils.ignoreHeldSelect
import com.takeoutfm.tv.presentation.utils.HidePlayerBar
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

object StationScreen {
    const val StationIdBundleKey = "stationId"
}

sealed interface StationState {
    data object Loading : StationState
    data object Error : StationState
    /** A stream, or off the air. */
    data object Gone : StationState
    data class Ready(val page: StationPage, val nowMs: Long) : StationState
}

@HiltViewModel
class StationViewModel @Inject constructor(
    saved: SavedStateHandle,
    private val music: TakeoutMusicRepository,
    private val player: MusicPlayer,
) : ViewModel() {
    val stationId: String = checkNotNull(saved[StationScreen.StationIdBundleKey])
    /** What the player is doing, for Listen (Listening, Resume, Jump to live while it's this station). */
    val playing: StateFlow<NowPlaying> = player.state
    fun togglePlay() = player.playPause()
    fun jumpToLive() = player.jumpToLive()
    /** When the page was last fetched (device clock), so a station with nothing on isn't asked each minute. */
    private var fetchedAt = 0L
    private val _state = MutableStateFlow<StationState>(StationState.Loading)
    val state: StateFlow<StationState> = _state.asStateFlow()
    private val moreLock = Mutex()
    private var noMore = false

    init {
        load()
    }

    fun load() {
        _state.value = StationState.Loading
        viewModelScope.launch { _state.value = fetch() ?: StationState.Error }
    }

    /** The page afresh, or null when that failed. */
    private suspend fun fetch(): StationState? {
        fetchedAt = System.currentTimeMillis()
        return try {
            noMore = false
            music.stationPage(stationId)?.let { StationState.Ready(it, now(it)) } ?: StationState.Gone
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        }
    }

    /** The next hours of the schedule, as the list nears its end. */
    fun more() {
        viewModelScope.launch {
            moreLock.withLock {
                val s = _state.value as? StationState.Ready ?: return@withLock
                if (noMore) return@withLock
                val last = s.page.schedule.tracks.lastOrNull() ?: return@withLock
                val more = try {
                    music.stationMore(stationId, last.endMs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    return@withLock
                }
                if (more == null || more.tracks.isEmpty()) {
                    noMore = true
                    return@withLock
                }
                _state.update { st ->
                    if (st !is StationState.Ready) return@update st
                    val schedule = st.page.schedule
                    st.copy(
                        page = st.page.copy(
                            schedule = schedule.copy(
                                tracks = schedule.tracks + more.tracks,
                                shows = (schedule.shows + more.shows).distinctBy { it.name },
                            )
                        )
                    )
                }
            }
        }
    }

    /**
     * Keeps the page current while it's shown (FRESH-1, FRESH-2): run from STARTED, so it
     * catches up at once when the screen or the app comes back. Moves "on now" along as each
     * track ends (a minute at most, or when nothing's on), and fetches the page afresh once the
     * loaded schedule has under 30 minutes left; not more than once a minute, and a failure
     * keeps what's shown.
     */
    suspend fun follow() {
        while (true) {
            val s = _state.value
            if (s is StationState.Ready) {
                val end = s.page.schedule.tracks.lastOrNull()?.endMs ?: 0L
                val fresh = if (end - now(s.page) < 30 * 60_000L && System.currentTimeMillis() - fetchedAt > 50_000L) fetch() else null
                _state.update { st -> fresh ?: if (st is StationState.Ready) st.copy(nowMs = now(st.page)) else st }
            } else if (s is StationState.Gone && System.currentTimeMillis() - fetchedAt > 50_000L) {
                fetch()?.let { _state.value = it }
            }
            val st = _state.value as? StationState.Ready
            val nowMs = st?.let { now(it.page) } ?: 0L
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

    private fun now(page: StationPage) = System.currentTimeMillis() + page.schedule.skewMs
}

/**
 * A live station's page (RADIO-14), from a long press on its card: the station (what it is,
 * Listen focused), then what's on now, the shows coming up and the schedule after what's on now
 * by hour and show, loading more as it scrolls.
 */
@Composable
fun StationScreen(
    onPlay: (QueueRef) -> Unit,
    onBackPressed: () -> Unit,
    viewModel: StationViewModel = hiltViewModel(),
) {
    BackHandler(onBack = onBackPressed)
    val state by viewModel.state.collectAsStateWithLifecycle()
    val playing by viewModel.playing.collectAsStateWithLifecycle()
    // Tuned in, the hero is the player: no mini player over it (RADIO-14).
    HidePlayerBar(playing.current?.live?.stationId == viewModel.stationId)
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(lifecycle) { lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.follow() } }
    when (val s = state) {
        StationState.Loading -> MusicHomeSkeleton(Modifier.fillMaxSize())
        StationState.Error -> Error(Modifier.fillMaxSize(), onRetry = viewModel::load)
        StationState.Gone -> MusicMessage(stringResource(R.string.music_no_stations))
        is StationState.Ready -> {
            // Opened by a long press: the select key still held doesn't press Listen.
            Box(Modifier.ignoreHeldSelect()) {
                StationContent(
                    s,
                    listen = {
                        ListenButton(viewModel.stationId, playing, it, onListen = { onPlay(QueueRef.Station(viewModel.stationId)) }, viewModel)
                    },
                    onNearEnd = viewModel::more,
                )
            }
        }
    }
}

/**
 * The page as a hero band and rows: what's on now across the top, over its own cover dimmed and
 * blurred (the cover, the station and show on air, the track, how far into it, Listen); then
 * the tracks up next in a row, and the shows coming up in another.
 */
@Composable
private fun StationContent(s: StationState.Ready, listen: @Composable (Modifier) -> Unit, onNearEnd: () -> Unit) {
    val page = s.page
    val skew = page.schedule.skewMs
    val now = remember(page.schedule, s.nowMs) { trackOn(page.schedule.tracks, s.nowMs) }
    val show = remember(page, s.nowMs) { showOn(page, s.nowMs) }
    // Across the row each card has its time, so no hour headings; a show's still marks its start.
    val rows = remember(page.schedule, s.nowMs) {
        laterRows(page.schedule.tracks, page.schedule.shows, s.nowMs).filter { it.kind != ScheduleRow.Kind.Hour }
    }
    val coming = page.comingUp.filter { it.startMs > s.nowMs }
    // Down from Listen goes to the next song (the first in Up next), not the card under it.
    val upNext = rememberLazyListState()
    val nextSong = remember { FocusRequester() }
    val firstTrack = rows.indexOfFirst { it.kind == ScheduleRow.Kind.Track }
    val scope = rememberCoroutineScope()
    val downToNextSong = Modifier.onPreviewKeyEvent { event ->
        if (firstTrack < 0 || event.key != Key.DirectionDown) return@onPreviewKeyEvent false
        if (event.type == KeyEventType.KeyDown) {
            scope.launch {
                upNext.scrollToItem(firstTrack)
                withFrameNanos {}
                runCatching { nextSong.requestFocus() }
            }
        }
        true
    }
    // The hero stays put (Listen focused in a scrolling list scrolled the page down); the rows
    // below scroll.
    Column(Modifier.fillMaxSize()) {
    Hero(page, now, show, skew, listen, downToNextSong)
    LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 48.dp)) {
        if (rows.isNotEmpty()) {
            item(key = "later") {
                RowTitle(stringResource(R.string.music_station_up_next))
                val list = upNext
                val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 6 } == true } }
                LaunchedEffect(list) { snapshotFlow { nearEnd }.distinctUntilChanged().filter { it }.collect { onNearEnd() } }
                LazyRow(
                    state = list,
                    contentPadding = PaddingValues(horizontal = 48.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(rows, key = { _, row -> "${row.kind}-${row.startMs}" }) { i, row ->
                        when (row.kind) {
                            ScheduleRow.Kind.Hour -> {}
                            ScheduleRow.Kind.Show -> RowMarker(row.show!!.name, airingLabel(row.show!!, skew))
                            ScheduleRow.Kind.Track -> TrackCard(
                                row.track!!,
                                skew,
                                if (i == firstTrack) Modifier.focusRequester(nextSong) else Modifier,
                            )
                        }
                    }
                }
            }
        }
        if (coming.isNotEmpty()) {
            item(key = "coming") {
                RowTitle(stringResource(R.string.music_coming_up))
                LazyRow(contentPadding = PaddingValues(horizontal = 48.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    items(coming, key = { "c-${it.name}-${it.startMs}" }) { ShowCard(it, skew) }
                }
            }
        }
    }
    }
}

/** What's on now, over its own cover dimmed and blurred; else the station and Listen. */
@Composable
private fun Hero(page: StationPage, now: RadioTrack?, show: ShowAiring?, skew: Long, listen: @Composable (Modifier) -> Unit, down: Modifier = Modifier) {
    val cover = now?.imageUri?.ifEmpty { null } ?: page.station.imageUri
    Box(Modifier.fillMaxWidth().height(292.dp)) {
        if (cover.isNotEmpty()) {
            MusicImage(cover, null, Modifier.matchParentSize().blur(40.dp), placeholderKey = page.station.id)
        }
        // Dark enough for white text on any cover, fading into the page below.
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                    1f to MaterialTheme.colorScheme.surface,
                )
            )
        )
        Row(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(horizontal = 48.dp, vertical = 16.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            MusicImage(
                url = cover,
                contentDescription = now?.album ?: page.station.name,
                modifier = Modifier.size(252.dp).clip(JetStreamCardShape),
                placeholderKey = page.station.id,
                fallbackText = page.station.name,
            )
            Column(Modifier.weight(1f).padding(start = 32.dp, end = 32.dp)) {
                if (now != null) {
                    OnAir(page.station.name, show, skew)
                    Text(
                        now.title,
                        style = MaterialTheme.typography.displaySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                    Text(
                        now.artist,
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    TrackProgress(now, skew, Modifier.padding(top = 16.dp).width(480.dp))
                } else {
                    Text(page.station.name, style = MaterialTheme.typography.displaySmall)
                    if (page.station.description.isNotEmpty()) {
                        Text(page.station.description, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            val focused = remember { mutableStateOf(false) }
            listen(Modifier.focusOnInitialVisibility(focused).then(down))
        }
    }
}

@Composable
private fun RowTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(start = 48.dp, top = 8.dp, bottom = 8.dp))
}

/** A later track: its cover, when it starts, the title and artist. */
@Composable
private fun TrackCard(track: RadioTrack, skew: Long, modifier: Modifier = Modifier) {
    Focusable(modifier) { focused ->
        Column(Modifier.width(120.dp)) {
            MusicImage(track.imageUri, track.album, Modifier.size(120.dp).clip(JetStreamCardShape), placeholderKey = track.album)
            Text(
                clock(track.startMs, skew),
                style = MaterialTheme.typography.labelLarge,
                // The theme's colour reads on the page, not on the focused card's light fill.
                color = if (focused) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Where an hour or a show starts in the row: its name (and when a show airs), beside the tracks. */
@Composable
private fun RowMarker(title: String, detail: String?) {
    Column(Modifier.width(120.dp).padding(top = 40.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** A show coming up: its image (if any), name and when it airs. */
@Composable
private fun ShowCard(show: ShowAiring, skew: Long) {
    Focusable { _ ->
        Row(Modifier.width(360.dp), verticalAlignment = Alignment.CenterVertically) {
            if (show.imageUri.isNotEmpty()) {
                MusicImage(show.imageUri, show.name, Modifier.size(72.dp).clip(JetStreamCardShape), placeholderKey = show.name)
                Spacer(Modifier.width(12.dp))
            }
            Column {
                Text(show.name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOf(airingLabel(show, skew), show.description).filter { it.isNotEmpty() }.joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * Listen, or what the player is doing with this station: Listening (select pauses), Resume, or
 * Jump to live once behind live.
 */
@Composable
private fun ListenButton(stationId: String, playing: NowPlaying, modifier: Modifier, onListen: () -> Unit, viewModel: StationViewModel) {
    val tunedIn = playing.current?.live?.stationId == stationId
    val (icon, label, action) = when {
        !tunedIn -> Triple(Icons.Default.PlayArrow, R.string.music_listen, onListen)
        playing.behindLive -> Triple(Icons.Default.SkipNext, R.string.music_jump_to_live, viewModel::jumpToLive)
        // Playing, or filling to play: either way it's this station.
        playing.playWhenReady -> Triple(Icons.Default.GraphicEq, R.string.music_listening, viewModel::togglePlay)
        else -> Triple(Icons.Default.PlayArrow, R.string.music_resume, viewModel::togglePlay)
    }
    Button(onClick = action, modifier = modifier) {
        Icon(icon, contentDescription = null)
        Text(stringResource(label), modifier = Modifier.padding(start = 8.dp))
    }
}

/**
 * How far into the track on now the station is, and until when: a thin bar that moves along
 * every few seconds while the screen is shown.
 */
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
    val done = ((deviceNow + skew - track.startMs).toFloat() / length).coerceIn(0f, 1f)
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .weight(1f)
                .height(4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.2f))
        ) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(done).background(MaterialTheme.colorScheme.primary))
        }
        Text(
            stringResource(R.string.music_until, clock(track.endMs, skew)),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

/** Where what's on comes from: ON AIR, the station, and the show on and until when. */
@Composable
private fun OnAir(station: String, show: ShowAiring?, skew: Long, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.music_on_air),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(MaterialTheme.colorScheme.primary)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            listOfNotNull(
                station,
                show?.let { it.name + " " + stringResource(R.string.music_until, clock(it.endMs, skew)) },
            ).joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

/** A row the D-pad can stop on (so the list scrolls), drawn inverted while focused. */
@Composable
private fun Focusable(modifier: Modifier = Modifier, content: @Composable (focused: Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(if (focused) MaterialTheme.colorScheme.inverseSurface else Color.Transparent)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.tv.material3.LocalContentColor provides if (focused) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.onSurface,
        ) { content(focused) }
    }
}

@Composable
private fun clock(serverMs: Long, skew: Long): String = DateFormat.getTimeFormat(LocalContext.current).format(Date(serverMs - skew))

@Composable
private fun airingLabel(show: ShowAiring, skew: Long): String {
    val start = show.startMs - skew
    val flags = DateUtils.FORMAT_SHOW_TIME or (if (DateUtils.isToday(start)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
    return DateUtils.formatDateRange(LocalContext.current, start, show.endMs - skew, flags)
}
