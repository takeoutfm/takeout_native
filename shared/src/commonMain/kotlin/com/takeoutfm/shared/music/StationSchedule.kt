package com.takeoutfm.shared.music

import kotlinx.datetime.Instant
import kotlinx.datetime.LocalDateTime
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toInstant
import kotlinx.datetime.toLocalDateTime
import kotlinx.serialization.Serializable

// A live station's page: what's on, what's on later today and the shows coming up. Every app
// draws the same rows (scheduleRows), so they read alike.

/** One airing of a show on a live station; times are the server's, in epoch ms. */
@Serializable
data class ShowAiring(
    val name: String,
    val imageUri: String = "",
    val description: String = "",
    val startMs: Long,
    val endMs: Long,
)

/** A live station's page: the station, its schedule from now, and the shows coming up. */
@Serializable
data class StationPage(
    val station: Station,
    /** From the track on now, for the first few hours; more comes with `stationMore`. */
    val schedule: RadioSchedule,
    /** The next day's shows, in order (only those in [schedule] on servers before 0.33). */
    val comingUp: List<ShowAiring>,
)

/** A row of a station's schedule: an hour's heading, a show's heading, or a track. */
@Serializable
data class ScheduleRow(
    val kind: Kind,
    /** The hour's, show's or track's start (server time, epoch ms). */
    val startMs: Long,
    val endMs: Long = 0,
    val track: RadioTrack? = null,
    val show: ShowAiring? = null,
) {
    @Serializable
    enum class Kind { Hour, Show, Track }
}

/**
 * [tracks] (in start order) as rows from the one on at [nowMs]: a track in a show comes under
 * the show's heading, for as long as it runs; the rest under their hour's heading (by the clock
 * in [zone]). [shows] gives a show's image and description.
 */
fun scheduleRows(
    tracks: List<RadioTrack>,
    shows: List<RadioShow>,
    nowMs: Long,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): List<ScheduleRow> {
    val rows = mutableListOf<ScheduleRow>()
    val upcoming = tracks.filter { it.endMs > nowMs }
    var show = ""
    var hour: Long? = null
    upcoming.forEachIndexed { i, track ->
        if (track.show.isNotEmpty() && track.show != show) {
            // The show runs as long as its tracks are back to back.
            var end = track.endMs
            for (next in upcoming.drop(i + 1)) {
                if (next.show != track.show || next.startMs > end) break
                end = next.endMs
            }
            val info = shows.firstOrNull { it.name == track.show }
            rows += ScheduleRow(
                ScheduleRow.Kind.Show, track.startMs, end,
                show = ShowAiring(track.show, info?.imageUri.orEmpty(), info?.description.orEmpty(), track.startMs, end),
            )
            hour = hourStart(track.startMs, zone)
        } else if (track.show.isEmpty()) {
            val h = hourStart(track.startMs, zone)
            if (show.isNotEmpty() || h != hour) {
                rows += ScheduleRow(ScheduleRow.Kind.Hour, h)
                hour = h
            }
        }
        show = track.show
        rows += ScheduleRow(ScheduleRow.Kind.Track, track.startMs, track.endMs, track = track)
    }
    return rows
}

/** The track on at [nowMs] (server time), or null when nothing is (off the air, or a gap). */
fun trackOn(tracks: List<RadioTrack>, nowMs: Long): RadioTrack? =
    tracks.firstOrNull { it.startMs <= nowMs && it.endMs > nowMs }

/**
 * A station page's schedule list (RADIO-14): [scheduleRows] after the track on now, which the
 * page shows on its own above. A heading left with no tracks under it goes too; the heading of
 * a show that's on stays while more of it is to come, with the show's own start.
 */
fun laterRows(
    tracks: List<RadioTrack>,
    shows: List<RadioShow>,
    nowMs: Long,
    zone: TimeZone = TimeZone.currentSystemDefault(),
): List<ScheduleRow> {
    val on = trackOn(tracks, nowMs)
    val rows = scheduleRows(tracks, shows, nowMs, zone)
        .filterNot { it.kind == ScheduleRow.Kind.Track && it.track == on }
    return rows.filterIndexed { i, row ->
        row.kind == ScheduleRow.Kind.Track || rows.getOrNull(i + 1)?.kind == ScheduleRow.Kind.Track
    }
}

/** The start of the hour (by the clock in [zone]) that [ms] is in. */
fun hourStart(ms: Long, zone: TimeZone = TimeZone.currentSystemDefault()): Long {
    val t = Instant.fromEpochMilliseconds(ms).toLocalDateTime(zone)
    return LocalDateTime(t.year, t.month, t.dayOfMonth, t.hour, 0).toInstant(zone).toEpochMilliseconds()
}

/** The airings of the shows in [tracks] (in start order): back-to-back tracks of a show are one. */
fun showAirings(tracks: List<RadioTrack>, shows: List<RadioShow>): List<ShowAiring> {
    val airings = mutableListOf<ShowAiring>()
    for (t in tracks) {
        if (t.show.isEmpty()) continue
        val last = airings.lastOrNull()
        if (last != null && last.name == t.show && t.startMs <= last.endMs) {
            airings[airings.lastIndex] = last.copy(endMs = t.endMs)
        } else {
            val info = shows.firstOrNull { it.name == t.show }
            airings += ShowAiring(t.show, info?.imageUri.orEmpty(), info?.description.orEmpty(), t.startMs, t.endMs)
        }
    }
    return airings
}
