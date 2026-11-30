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
import com.takeoutfm.android.ui.common.LoadingOrEmpty
import com.takeoutfm.android.ui.main.MainViewModel
import com.takeoutfm.android.ui.main.StationRoute
import com.takeoutfm.shared.music.RadioSchedule
import com.takeoutfm.shared.music.RadioTrack
import com.takeoutfm.shared.music.ScheduleRow
import com.takeoutfm.shared.music.ShowAiring
import com.takeoutfm.shared.music.StationPage
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.music.scheduleRows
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

    init {
        load()
    }

    fun load() {
        viewModelScope.launch {
            _state.value = try {
                Load.Loaded(music.stationPage(stationId)?.let { StationState(it, serverNow(it.schedule)) })
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Load.Failed
            }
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

    /** Moves "on now" along as tracks end, while the page is shown. */
    suspend fun followNow() {
        while (true) {
            val s = (_state.value as? Load.Loaded)?.value
            val nowMs = s?.let { serverNow(it.page.schedule) } ?: return
            val ends = s.page.schedule.tracks.firstOrNull { it.endMs > nowMs }?.endMs ?: return
            delay((ends - nowMs).coerceAtLeast(1_000L) + 500)
            _state.update { load ->
                val st = (load as? Load.Loaded)?.value ?: return@update load
                Load.Loaded(st.copy(nowMs = serverNow(st.page.schedule)))
            }
        }
    }

    private fun serverNow(schedule: RadioSchedule) = System.currentTimeMillis() + schedule.skewMs
}

/**
 * A live station's page (RADIO-14): Listen, what's on now and until when, the shows coming up,
 * then the schedule by hour and show, loading more as it scrolls. A track can be played on its
 * own, queued or ♥'d; the station itself can only be tuned in to.
 */
@Composable
fun StationScreen(main: MainViewModel, nav: MusicNav, viewModel: StationViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val favorites by main.favoriteEtags.collectAsStateWithLifecycle()
    val s = (state as? Load.Loaded)?.value
    LaunchedEffect(s != null) { if (s != null) viewModel.followNow() }
    MusicPage(title = s?.page?.station?.name.orEmpty(), onBack = nav.back) { padding ->
        if (s == null) {
            LoadingOrEmpty(state is Load.Loading, stringResource(R.string.cant_load), Modifier.padding(padding))
            return@MusicPage
        }
        val page = s.page
        val rows = remember(page.schedule, s.nowMs) {
            scheduleRows(page.schedule.tracks, page.schedule.shows, s.nowMs)
        }
        val now = rows.firstOrNull { it.kind == ScheduleRow.Kind.Track }?.track
        val coming = page.comingUp.filter { it.startMs > s.nowMs }
        val list = rememberLazyListState()
        // More of the schedule as the end comes into view.
        val nearEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index?.let { it >= list.layoutInfo.totalItemsCount - 6 } == true } }
        LaunchedEffect(list) {
            snapshotFlow { nearEnd }.distinctUntilChanged().filter { it }.collect { viewModel.more() }
        }
        LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(top = padding.calculateTopPadding(), bottom = 96.dp)) {
            item(key = "header") {
                StationHeader(page, now, onListen = { main.playStation(page.station.id) })
            }
            if (coming.isNotEmpty()) {
                item(key = "coming") {
                    SectionTitle(stringResource(R.string.coming_up))
                    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(coming, key = { "${it.name}-${it.startMs}" }) { ShowCard(it, page.schedule.skewMs) }
                    }
                }
            }
            item(key = "later") { SectionTitle(stringResource(R.string.later_today)) }
            items(rows, key = { "${it.kind}-${it.startMs}" }) { row ->
                when (row.kind) {
                    ScheduleRow.Kind.Hour -> Text(
                        hourLabel(row.startMs),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
                    )
                    ScheduleRow.Kind.Show -> ShowHeading(row.show!!, page.schedule.skewMs)
                    ScheduleRow.Kind.Track -> {
                        val track = row.track!!
                        ScheduleTrack(
                            track = track,
                            skewMs = page.schedule.skewMs,
                            onNow = track == now,
                            favorite = track.etag in favorites,
                            main = main,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StationHeader(page: StationPage, now: RadioTrack?, onListen: () -> Unit) {
    Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        val cover = now?.imageUri?.ifEmpty { null } ?: page.station.imageUri
        Art(cover, page.station.name, Modifier.size(112.dp), RoundedCornerShape(8.dp))
        Column(Modifier.padding(start = 16.dp).weight(1f)) {
            Text(stringResource(R.string.on_now), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
            if (now != null) {
                Text(now.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(now.artist, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(now.show.ifEmpty { null }, stringResource(R.string.until_time, clock(now.endMs, page.schedule.skewMs)))
                        .joinToString(" · "),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (page.station.description.isNotEmpty()) {
                Text(
                    page.station.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Button(onClick = onListen, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Text(stringResource(R.string.listen), modifier = Modifier.padding(start = 4.dp))
            }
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
private fun ScheduleTrack(track: RadioTrack, skewMs: Long, onNow: Boolean, favorite: Boolean, main: MainViewModel) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { menu = true }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            if (onNow) stringResource(R.string.now) else clock(track.startMs, skewMs),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (onNow) FontWeight.Bold else null,
            color = if (onNow) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(72.dp),
        )
        Art(track.imageUri, track.album, Modifier.size(44.dp), RoundedCornerShape(6.dp))
        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (onNow) FontWeight.SemiBold else null)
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
