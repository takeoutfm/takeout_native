package com.takeoutfm.shared.music

import com.takeoutfm.shared.api.TakeoutApi
import com.takeoutfm.shared.api.TakeoutSession
import com.takeoutfm.shared.api.TakeoutUrls
import com.takeoutfm.shared.library.TakeoutLibrary
import com.takeoutfm.shared.model.ApiTokens
import com.takeoutfm.shared.store.MemoryStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.engine.mock.respondError
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.Instant

class LiveRadioTest {
    private val server = "https://takeout.example"
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    // The server's now: 10:01:00, a minute into "So What" (10:00–10:09).
    private val t0 = Instant.parse("2026-11-26T10:00:00Z").toEpochMilliseconds()
    private val serverNow = t0 + 60_000

    private fun at(ms: Long) = Instant.fromEpochMilliseconds(ms).toString()

    private fun track(start: Long, end: Long, title: String, id: Int, show: String = "") =
        """{"Start":"${at(start)}","End":"${at(end)}","Title":"$title","Artist":"Miles Davis",
            "Release":"Kind of Blue","Image":"/img/$id","Location":"/api/tracks/u$id/location",
            "ETag":"e$id","ID":$id${if (show.isEmpty()) "" else ""","Show":"$show""""}}"""

    private val jazz = """{"ID":41,"Name":"Jazz FM","Image":"/img/jazz","Tracks":[
        ${track(t0 - 300_000, t0, "Freddie Freeloader", 1)},
        ${track(t0, t0 + 540_000, "So What", 2)},
        ${track(t0 + 540_000, t0 + 900_000, "Blue in Green", 3, show = "Jazz at Night")}],
        "Shows":[{"Name":"Jazz at Night","Image":"/img/show"}]}"""

    private val seen = mutableListOf<String>()

    /** False for a server before 0.32.2, which has no /api/radio/{id}/shows. */
    private var showsRoute = true

    /** The device's clock: the server's by default (no skew). */
    private var deviceNow = serverNow
    private val clock = object : kotlinx.datetime.Clock {
        override fun now() = Instant.fromEpochMilliseconds(deviceNow)
    }

    private fun repository(): TakeoutMusicRepository {
        val session = TakeoutSession(store = null).apply { signIn(server, ApiTokens("access", "media", "refresh")) }
        val engine = MockEngine { request ->
            val path = request.url.encodedPath
            seen += request.url.encodedPathAndQuery
            when (path) {
                "/api/radio" -> respond(
                    """{"Live":[{"ID":41,"Name":"Jazz FM","Type":"live","Creator":"Takeout"}],
                        "Stream":[{"ID":7,"Name":"KEXP","Type":"stream","Image":"https://kexp/img"}]}""",
                    headers = jsonHeaders,
                )
                "/api/radio/schedule" -> respond("""{"Time":$serverNow,"Stations":[$jazz]}""", headers = jsonHeaders)
                "/api/radio/41/schedule" -> respond("""{"Time":$serverNow,"Stations":[$jazz]}""", headers = jsonHeaders)
                "/api/radio/41/shows" -> if (showsRoute) {
                    respond(
                        """{"Time":$serverNow,"Shows":[
                            {"Name":"Jazz at Night","Image":"/img/show","Start":"${at(t0 + 540_000)}","End":"${at(t0 + 4 * 3_600_000)}"},
                            {"Name":"Morning Bop","Start":"${at(t0 + 20 * 3_600_000)}","End":"${at(t0 + 22 * 3_600_000)}"}]}""",
                        headers = jsonHeaders,
                    )
                } else {
                    respondError(HttpStatusCode.NotFound)
                }
                "/api/radio/7/schedule" -> respondError(HttpStatusCode.NotFound)
                "/api/radio/7/playlist" -> respond(
                    """{"playlist":{"title":"KEXP","location":"/api/radio/7",
                        "track":[{"title":"KEXP","location":["https://kexp/stream"]}]}}""",
                    headers = jsonHeaders,
                )
                else -> respondError(HttpStatusCode.NotFound)
            }
        }
        val api = TakeoutApi(session, "test", engine)
        return TakeoutMusicRepository(api, TakeoutLibrary(api, session, MemoryStore()), TakeoutUrls(session), clock)
    }

    @Test
    fun stationsAreLiveThenStreams() = runTest {
        val groups = repository().radio()
        assertEquals(listOf(StationKind.Live, StationKind.Stream), groups.map { it.kind })
        assertEquals(listOf(true, false), groups.flatMap { it.stations }.map { it.live })
        assertEquals("st-41", groups[0].stations[0].id)
    }

    @Test
    fun tuningInPlaysTheTrackOnNowFromWhereItIs() = runTest {
        val queue = repository().stationQueue("st-41")
        assertEquals(listOf("So What", "Blue in Green"), queue.items.map { it.title })
        assertEquals(0, queue.startIndex)
        // a minute in, give or take the test's own time
        assertTrue(abs(queue.startPositionMs - 60_000) < 5_000, "${queue.startPositionMs}")
        assertEquals("/api/radio/41", queue.location)
        val slot = queue.items[1].live!!
        assertEquals("st-41", slot.stationId)
        assertEquals("Jazz FM · Jazz at Night", slot.label)
        assertEquals(t0 + 540_000, slot.startMs)
        assertEquals("e2", queue.items[0].etag)
        assertEquals("$server/api/tracks/u2/location", queue.items[0].uri)
        assertTrue(seen.single().startsWith("/api/radio/41/schedule?"))
    }

    @Test
    fun aStreamPlaysItsPlaylist() = runTest {
        val queue = repository().stationQueue("st-7")
        assertEquals(listOf("https://kexp/stream"), queue.items.map { it.uri })
        assertNull(queue.items[0].live)
    }

    @Test
    fun moreIsFetchedFromNowSoTheQueueHoldsAWindow() = runTest {
        val music = repository()
        val queue = music.stationQueue("st-41")
        seen.clear()
        // only "So What" queued, on now: "Blue in Green" comes after it; nothing before
        val more = music.liveMore(queue.items.take(1))
        assertEquals(listOf("Blue in Green"), more.map { it.title })
        // from now (the default), not from So What's end, or each fetch would add a window
        assertTrue(!seen.single().contains("start="), seen.single())
    }

    @Test
    fun behindLiveMoreIsFetchedFromTheLastTracksEnd() = runTest {
        val music = repository()
        // "Freddie Freeloader" queued, which ended before now: from its end, so there's no gap
        val freddie = music.stationSchedule("st-41", window = 30.minutes)!!.let { it.queueItem(it.tracks[0]) }
        seen.clear()
        val more = music.liveMore(listOf(freddie))
        assertEquals(listOf("So What", "Blue in Green"), more.map { it.title })
        val start = at(t0).replace(":", "%3A")
        assertTrue(seen.single().startsWith("/api/radio/41/schedule?start=$start"), seen.single())
    }

    @Test
    fun onNowForTheRadioScreen() = runTest {
        val now = repository().radioNow()
        val on = now.stations.getValue("st-41")
        assertEquals("So What", on.track.title)
        assertEquals("Miles Davis – So What", on.line)
        assertEquals("Blue in Green", on.next?.title)
        assertNull(on.show)
        assertTrue(now.refreshAtMs > 0)
    }

    @Test
    fun whatsOnComesFromTheKeptScheduleUntilItRunsOut() = runTest {
        val music = repository()
        assertEquals("So What", music.radioNow().stations.getValue("st-41").track.title)
        // 10:10: "Blue in Green" is on, from the schedule fetched at 10:01
        deviceNow = t0 + 600_000
        assertEquals("Blue in Green", music.radioNow().stations.getValue("st-41").track.title)
        assertEquals(1, seen.count { it.startsWith("/api/radio/schedule") })
        // 10:14:30: the schedule (to 10:15) is about to run out, so it's fetched again
        deviceNow = t0 + 870_000
        music.radioNow()
        assertEquals(2, seen.count { it.startsWith("/api/radio/schedule") })
    }

    @Test
    fun replayingALiveStationTunesInAgain() = runTest {
        val music = repository()
        val played = MusicHistory.recorded(emptyList(), music.stationQueue("st-41"), 0).first.single()
        assertEquals("st-41", played.liveStationId)
        seen.clear()
        assertEquals("So What", music.replayQueue(played).items.first().title)
        assertEquals(1, seen.size)
    }

    // ---- The station page ----

    @Test
    fun aStationsPageHasItsScheduleAndTheShowsComingUp() = runTest {
        val page = repository().stationPage("st-41")!!
        assertEquals("Jazz FM", page.station.name)
        assertEquals(listOf("Freddie Freeloader", "So What", "Blue in Green"), page.schedule.tracks.map { it.title })
        assertEquals(listOf("Jazz at Night", "Morning Bop"), page.comingUp.map { it.name })
        assertEquals("$server/img/show", page.comingUp[0].imageUri)
    }

    @Test
    fun anOlderServersShowsComeFromTheSchedule() = runTest {
        showsRoute = false
        val page = repository().stationPage("st-41")!!
        assertEquals(listOf(ShowAiring("Jazz at Night", "$server/img/show", "", t0 + 540_000, t0 + 900_000)), page.comingUp)
    }

    @Test
    fun aStreamHasNoPage() = runTest {
        assertNull(repository().stationPage("st-7"))
    }

    @Test
    fun rowsAreTracksUnderTheirHourOrShow() {
        val zone = kotlinx.datetime.TimeZone.UTC
        val h = 3_600_000L
        fun t(start: Long, end: Long, title: String, show: String = "") =
            RadioTrack(t0 + start, t0 + end, title, "A", "", "", "u", "e", "t-1", show)
        val tracks = listOf(
            t(-5 * 60_000, 0, "Over"), // ended before now: left out
            t(0, 40 * 60_000, "One"),
            t(40 * 60_000, 70 * 60_000, "Two"), // starts in the 10:00 hour, runs into 11:00
            t(70 * 60_000, 80 * 60_000, "Three"), // 11:10: a new hour
            t(80 * 60_000, 2 * h, "Four", show = "Night"),
            t(2 * h, 3 * h, "Five", show = "Night"),
            t(3 * h, 3 * h + 60_000, "Six"),
        )
        val rows = scheduleRows(tracks, listOf(RadioShow("Night", "night.png")), t0 + 60_000, zone)
        assertEquals(
            listOf("Hour 10", "One", "Two", "Hour 11", "Three", "Show Night", "Four", "Five", "Hour 13", "Six"),
            rows.map {
                when (it.kind) {
                    ScheduleRow.Kind.Hour -> "Hour " + kotlinx.datetime.Instant.fromEpochMilliseconds(it.startMs).toString().substring(11, 13)
                    ScheduleRow.Kind.Show -> "Show " + it.show!!.name
                    ScheduleRow.Kind.Track -> it.track!!.title
                }
            },
        )
        val show = rows.first { it.kind == ScheduleRow.Kind.Show }.show!!
        assertEquals(t0 + 80 * 60_000 to t0 + 3 * h, show.startMs to show.endMs)
        assertEquals("night.png", show.imageUri)
    }

    @Test
    fun laterRowsStartAfterTheTrackOnNow() {
        val zone = kotlinx.datetime.TimeZone.UTC
        val h = 3_600_000L
        fun t(start: Long, end: Long, title: String, show: String = "") =
            RadioTrack(t0 + start, t0 + end, title, "A", "", "", "u", "e", "t-1", show)
        fun names(rows: List<ScheduleRow>) = rows.map {
            when (it.kind) {
                ScheduleRow.Kind.Hour -> "Hour " + Instant.fromEpochMilliseconds(it.startMs).toString().substring(11, 13)
                ScheduleRow.Kind.Show -> "Show " + it.show!!.name
                ScheduleRow.Kind.Track -> it.track!!.title
            }
        }
        val tracks = listOf(
            t(0, 40 * 60_000, "One"), // the 10:00 hour has only the track on now
            t(70 * 60_000, 80 * 60_000, "Two"), // after a gap
            t(80 * 60_000, 2 * h, "Three", show = "Night"),
            t(2 * h, 3 * h, "Four", show = "Night"),
        )
        // On now: One; its hour goes with it.
        assertEquals("One", trackOn(tracks, t0 + 60_000)?.title)
        assertEquals(listOf("Hour 11", "Two", "Show Night", "Three", "Four"), names(laterRows(tracks, emptyList(), t0 + 60_000, zone)))
        // In the gap nothing is on, and the list starts with what's next.
        assertNull(trackOn(tracks, t0 + 50 * 60_000))
        assertEquals("Two", names(laterRows(tracks, emptyList(), t0 + 50 * 60_000, zone))[1])
        // The rest of the show on now is listed by the hour, not under the show's name.
        assertEquals(listOf("Hour 12", "Four"), names(laterRows(tracks, emptyList(), t0 + 90 * 60_000, zone)))
        // Before the show, it has its heading.
        assertEquals(listOf("Show Night", "Three", "Four"), names(laterRows(tracks, emptyList(), t0 + 75 * 60_000, zone)))
        // The show on now: from the shows coming up when they have it, else from its tracks.
        val schedule = RadioSchedule("st-1", "Jazz FM", "", tracks, listOf(RadioShow("Night", description = "Late")), 0)
        val page = StationPage(Station("st-1", "Jazz FM", "", "", live = true), schedule, emptyList())
        assertEquals(ShowAiring("Night", "", "Late", t0 + 80 * 60_000, t0 + 3 * h), showOn(page, t0 + 90 * 60_000))
        val aired = ShowAiring("Night", "n.png", "All night", t0 + 60 * 60_000, t0 + 4 * h)
        assertEquals(aired, showOn(page.copy(comingUp = listOf(aired)), t0 + 90 * 60_000))
        assertNull(showOn(page, t0 + 75 * 60_000))
        // Its last track on now: nothing later in the loaded hours.
        assertEquals(emptyList(), laterRows(tracks, emptyList(), t0 + 2 * h + 60_000, zone))
    }

    // ---- The player's rules ----

    private val slot = LiveSlot("st-41", "Jazz FM", startMs = 100_000, endMs = 400_000, skewMs = 1_000)

    @Test
    fun aTrackOnTimePlaysAsItIs() {
        // device 99 s + 1 s skew = the track's start
        assertEquals(LiveStart.AsIs, LiveRadio.check(slot, 0, 99_000, behindLive = false))
        assertEquals(LiveStart.AsIs, LiveRadio.check(slot, 0, 103_000, behindLive = false))
    }

    @Test
    fun aTrackOffTheScheduleSeeksToTheStation() {
        assertEquals(LiveStart.SeekTo(20_000), LiveRadio.check(slot, 0, 119_000, behindLive = false))
        assertEquals(LiveStart.SeekTo(30_000), LiveRadio.check(slot, 10_000, 129_000, behindLive = false))
    }

    @Test
    fun aStaleTrackJumpsToLive() {
        assertEquals(LiveStart.JumpToLive, LiveRadio.check(slot, 0, 500_000, behindLive = false))
        // behind live plays on, until the schedule has gone
        assertEquals(LiveStart.AsIs, LiveRadio.check(slot, 0, 500_000, behindLive = true))
        assertEquals(LiveStart.JumpToLive, LiveRadio.check(slot, 0, 100_000 + LiveRadio.StaleMs + 1, behindLive = true))
    }

    @Test
    fun aShortPauseResumesBehindLive() {
        assertTrue(LiveRadio.keepBehind(slot, 0, behindMs = 4 * 60_000L))
        // longer than 5 minutes but within what the paused track had left
        assertTrue(LiveRadio.keepBehind(slot, 0, behindMs = 290_000L))
        assertTrue(!LiveRadio.keepBehind(slot, 200_000, behindMs = 6 * 60_000L))
    }

    @Test
    fun onlyLaterTracksAreAdded() {
        val schedule = RadioSchedule(
            "st-41", "Jazz FM", "",
            listOf(
                RadioTrack(0, 10, "A", "", "", "", "a", "ea", "t-1"),
                RadioTrack(10, 20, "B", "", "", "", "b", "eb", "t-2"),
                RadioTrack(20, 30, "C", "", "", "", "c", "ec", "t-3"),
            ),
        )
        val items = schedule.tracks.map(schedule::queueItem)
        assertEquals(listOf("C"), LiveRadio.after(items.take(2), items).map { it.title })
        assertEquals(1, onNowIndex(schedule.tracks, 15))
        assertEquals(-1, onNowIndex(schedule.tracks, 30))
    }
}
