package com.takeoutfm.shared.music

import com.takeoutfm.shared.api.HttpException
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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlinx.coroutines.test.runTest

/** Setlists from the server's setlist.fm API, as the apps show them. */
class SetlistsTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")
    private val requests = mutableListOf<String>()

    private val show = """{"ID":"23be88f3","ArtistName":"Wilco","Date":"2024-08-17T00:00:00Z",
        "Tour":"Cousin","Venue":"Ruth Eckerd Hall","City":"Clearwater","State":"FL","Country":"US",
        "URL":"https://www.setlist.fm/setlist/wilco/2024/x.html","Songs":3,"Matched":2}"""

    private val songs = """[
        {"Name":"Intro","Tape":true,"Tracks":[{"ID":1,"Title":"Intro"}]},
        {"Num":1,"Name":"Medley","Tracks":[{"ID":2,"Title":"A"},{"ID":3,"Title":"B"}]},
        {"Num":2,"Name":"Missing","Info":"acoustic","Tracks":[]},
        {"Num":3,"Name":"Cortez","Cover":"Neil Young","Encore":1,"Plays":1,"Tracks":[{"ID":4,"Title":"Cortez"}]}
    ]"""

    private fun repository(): TakeoutMusicRepository {
        val session = TakeoutSession(store = null).apply {
            signIn("https://takeout.example", ApiTokens("access", "media", "refresh"))
        }
        val engine = MockEngine { request ->
            requests += request.url.encodedPathAndQuery
            // setlist.fm matches a city's case exactly
            if (request.url.parameters["city"] == "San diego") return@MockEngine respondError(HttpStatusCode.NotFound)
            when (request.url.encodedPath) {
                "/api/artists/7/setlists" ->
                    respond("""{"Artist":{"ID":7,"Name":"Wilco"},"Page":1,"Pages":4,"Total":61,"Shows":[$show]}""", headers = jsonHeaders)
                "/api/setlists/23be88f3" ->
                    respond("""{"Artist":{"ID":7,"Name":"Wilco"},"Show":$show,"Songs":$songs}""", headers = jsonHeaders)
                "/api/setlists/aa" ->
                    respond("""{"Show":$show,"Songs":[]}""", headers = jsonHeaders)
                "/api/artists/8/tour" -> respondError(HttpStatusCode.NotFound)
                "/api/artists/9/tour" -> respondError(HttpStatusCode.BadGateway)
                "/api/artists/7/tour" -> respond(
                    """{"Artist":{"ID":7,"Name":"Wilco"},"Tour":"Cousin","Shows":12,
                    "First":"2024-08-02T00:00:00Z","Last":"2024-09-14T00:00:00Z","Songs":$songs,"Total":3,"Matched":2}""",
                    headers = jsonHeaders,
                )
                else -> respondError(HttpStatusCode.NotFound)
            }
        }
        val api = TakeoutApi(session, "test", engine)
        return TakeoutMusicRepository(api, TakeoutLibrary(api, session, MemoryStore()), TakeoutUrls(session))
    }

    @Test
    fun showsArePagedAndSearched() = runTest {
        val page = repository().setlists("ar-7", 2, SetlistSearch(city = " St. Paul ", year = "2024"))
        assertEquals("/api/artists/7/setlists?city=St.%20Paul&year=2024&p=2", requests.single())
        assertEquals(4, page.pages)
        val s = page.shows.single()
        assertEquals("2024-08-17", s.date)
        assertEquals("Aug 17, 2024", s.dateText)
        assertEquals("Sat, Aug 17, 2024", s.dayText)
        assertEquals("Clearwater, FL, US", s.place)
    }

    @Test
    fun songsCountTheirPlaceInTheQueue() = runTest {
        val setlist = repository().setlist("23be88f3")
        assertEquals("ar-7", setlist.artistId)
        val s = setlist.songs
        // tape is listed but not played, so it has no tracks and no place in the queue
        assertEquals(listOf(-1, 0, -1, 2), s.map { it.queueIndex })
        assertEquals(listOf(0, 2, 0, 1), s.map { it.tracks.size })
        assertEquals("acoustic", s[2].detail)
        assertEquals("Neil Young cover · 1 show", s[3].detail)
    }

    @Test
    fun aSetlistByAnArtistNotInTheLibraryHasNoArtistId() = runTest {
        val setlist = repository().setlist("aa")
        assertEquals("", setlist.artistId)
        assertEquals("Wilco", setlist.artistName)
    }

    @Test
    fun theTourSetlist() = runTest {
        val music = repository()
        val tour = music.tourSetlist("ar-7")!!
        assertEquals("Aug 2, 2024 – Sep 14, 2024", tour.datesText)
        assertEquals(12, tour.shows)
        // no recent shows: none, while setlist.fm failing is an error
        assertNull(music.tourSetlist("ar-8"))
        assertEquals(502, assertFailsWith<HttpException> { music.tourSetlist("ar-9") }.code)
    }

    @Test
    fun aMissIsTriedAgainCapitalized() = runTest {
        val page = repository().setlists("ar-7", 1, SetlistSearch(city = "San diego"))
        assertEquals(1, page.shows.size)
        assertEquals(
            listOf("/api/artists/7/setlists?city=San%20diego&p=1", "/api/artists/7/setlists?city=San%20Diego&p=1"),
            requests,
        )
        assertEquals("Winston-Salem", TakeoutMusicRepository.capitalizeWords("winston-salem"))
        assertEquals("Rio De Janeiro", TakeoutMusicRepository.capitalizeWords("rio de janeiro"))
    }

    @Test
    fun unknownDates() {
        assertEquals("", TakeoutMusicRepository.showDate("0001-01-01T00:00:00Z"))
        assertEquals("", TakeoutMusicRepository.showDate(""))
    }
}
