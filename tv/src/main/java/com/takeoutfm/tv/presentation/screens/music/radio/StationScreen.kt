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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.takeoutfm.shared.music.scheduleRows
import com.takeoutfm.tv.R
import com.takeoutfm.tv.presentation.common.Error
import com.takeoutfm.tv.presentation.common.MusicHomeSkeleton
import com.takeoutfm.tv.presentation.screens.music.common.MusicImage
import com.takeoutfm.tv.presentation.screens.music.common.MusicMessage
import com.takeoutfm.tv.presentation.screens.music.player.QueueRef
import com.takeoutfm.tv.presentation.theme.JetStreamCardShape
import com.takeoutfm.tv.presentation.utils.focusOnInitialVisibility
import com.takeoutfm.tv.presentation.utils.ignoreHeldSelect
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
) : ViewModel() {
    val stationId: String = checkNotNull(saved[StationScreen.StationIdBundleKey])
    private val _state = MutableStateFlow<StationState>(StationState.Loading)
    val state: StateFlow<StationState> = _state.asStateFlow()
    private val moreLock = Mutex()
    private var noMore = false

    init {
        load()
    }

    fun load() {
        _state.value = StationState.Loading
        viewModelScope.launch {
            _state.value = try {
                music.stationPage(stationId)?.let { StationState.Ready(it, now(it)) } ?: StationState.Gone
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                StationState.Error
            }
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

    /** Moves "on now" along as tracks end, while the screen is shown. */
    suspend fun followNow() {
        while (true) {
            val s = _state.value as? StationState.Ready ?: return
            val nowMs = now(s.page)
            val ends = s.page.schedule.tracks.firstOrNull { it.endMs > nowMs }?.endMs ?: return
            delay((ends - nowMs).coerceAtLeast(1_000L) + 500)
            _state.update { st -> if (st is StationState.Ready) st.copy(nowMs = now(st.page)) else st }
        }
    }

    private fun now(page: StationPage) = System.currentTimeMillis() + page.schedule.skewMs
}

/**
 * A live station's page (RADIO-14), from a long press on its card: the station and what's on
 * (Listen focused), then the shows coming up and the schedule by hour and show, loading more as
 * it scrolls.
 */
@Composable
fun StationScreen(
    onPlay: (QueueRef) -> Unit,
    onBackPressed: () -> Unit,
    viewModel: StationViewModel = hiltViewModel(),
) {
    BackHandler(onBack = onBackPressed)
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val s = state) {
        StationState.Loading -> MusicHomeSkeleton(Modifier.fillMaxSize())
        StationState.Error -> Error(Modifier.fillMaxSize(), onRetry = viewModel::load)
        StationState.Gone -> MusicMessage(stringResource(R.string.music_no_stations))
        is StationState.Ready -> {
            LaunchedEffect(Unit) { viewModel.followNow() }
            // Opened by a long press: the select key still held doesn't press Listen.
            Box(Modifier.ignoreHeldSelect()) {
                StationContent(s, onListen = { onPlay(QueueRef.Station(viewModel.stationId)) }, onNearEnd = viewModel::more)
            }
        }
    }
}

@Composable
private fun StationContent(s: StationState.Ready, onListen: () -> Unit, onNearEnd: () -> Unit) {
    val page = s.page
    val skew = page.schedule.skewMs
    val rows = remember(page.schedule, s.nowMs) { scheduleRows(page.schedule.tracks, page.schedule.shows, s.nowMs) }
    val now = rows.firstOrNull { it.kind == ScheduleRow.Kind.Track }?.track
    val coming = page.comingUp.filter { it.startMs > s.nowMs }
    Row(Modifier.fillMaxSize().padding(horizontal = 48.dp, vertical = 32.dp)) {
        Column(Modifier.width(320.dp)) {
            MusicImage(
                url = now?.imageUri?.ifEmpty { null } ?: page.station.imageUri,
                contentDescription = page.station.name,
                modifier = Modifier.size(260.dp).clip(JetStreamCardShape),
                placeholderKey = page.station.id,
                fallbackText = page.station.name,
            )
            Text(page.station.name, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 16.dp))
            if (now != null) {
                Text(stringResource(R.string.music_on_now), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                Text("${now.artist} – ${now.title}", style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(now.show.ifEmpty { null }, stringResource(R.string.music_until, clock(now.endMs, skew))).joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
                )
            }
            val focused = remember { mutableStateOf(false) }
            Button(onClick = onListen, modifier = Modifier.padding(top = 16.dp).focusOnInitialVisibility(focused)) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Text(stringResource(R.string.music_listen), modifier = Modifier.padding(start = 8.dp))
            }
        }
        val list = rememberLazyListState()
        val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 6 } == true } }
        LaunchedEffect(list) { snapshotFlow { nearEnd }.distinctUntilChanged().filter { it }.collect { onNearEnd() } }
        LazyColumn(
            state = list,
            modifier = Modifier.fillMaxHeight().weight(1f).padding(start = 48.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (coming.isNotEmpty()) {
                item(key = "coming") { Heading(stringResource(R.string.music_coming_up)) }
                items(coming, key = { "c-${it.name}-${it.startMs}" }) { show -> ShowLine(show, skew) }
            }
            item(key = "later") { Heading(stringResource(R.string.music_later_today)) }
            items(rows, key = { "${it.kind}-${it.startMs}" }) { row ->
                when (row.kind) {
                    ScheduleRow.Kind.Hour -> Text(
                        hourLabel(row.startMs),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                    )
                    ScheduleRow.Kind.Show -> ShowLine(row.show!!, skew)
                    ScheduleRow.Kind.Track -> TrackLine(row.track!!, skew, onNow = row.track == now)
                }
            }
        }
    }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp, bottom = 8.dp))
}

/** A show: its image, name, when and what it is; focusable so the list scrolls through it. */
@Composable
private fun ShowLine(show: ShowAiring, skew: Long) {
    Focusable { focused ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (show.imageUri.isNotEmpty()) {
                MusicImage(show.imageUri, show.name, Modifier.size(56.dp).clip(JetStreamCardShape), placeholderKey = show.name)
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text(show.name, style = MaterialTheme.typography.titleSmall, color = if (focused) MaterialTheme.colorScheme.inverseOnSurface else MaterialTheme.colorScheme.primary)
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

@Composable
private fun TrackLine(track: RadioTrack, skew: Long, onNow: Boolean) {
    Focusable { _ ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                if (onNow) stringResource(R.string.music_now) else clock(track.startMs, skew),
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(88.dp),
            )
            MusicImage(track.imageUri, track.album, Modifier.size(40.dp).clip(JetStreamCardShape), placeholderKey = track.album)
            Column(Modifier.padding(start = 12.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(track.artist, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A row the D-pad can stop on (so the list scrolls), drawn inverted while focused. */
@Composable
private fun Focusable(content: @Composable (focused: Boolean) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        Modifier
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
private fun hourLabel(ms: Long): String {
    val flags = DateUtils.FORMAT_SHOW_TIME or (if (DateUtils.isToday(ms)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
    return DateUtils.formatDateTime(LocalContext.current, ms, flags)
}

@Composable
private fun airingLabel(show: ShowAiring, skew: Long): String {
    val start = show.startMs - skew
    val flags = DateUtils.FORMAT_SHOW_TIME or (if (DateUtils.isToday(start)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY)
    return DateUtils.formatDateRange(LocalContext.current, start, show.endMs - skew, flags)
}
