package com.takeoutfm.shared.music

import com.takeoutfm.shared.api.TakeoutApi
import com.takeoutfm.shared.api.TakeoutSession
import com.takeoutfm.shared.api.TakeoutUrls
import com.takeoutfm.shared.library.TakeoutLibrary
import com.takeoutfm.shared.model.ApiTokens
import com.takeoutfm.shared.store.MemoryStore
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

/** A compilation's albums (LIB-18): the release view's Albums, and playing some of its discs. */
class CompilationAlbumsTest {
    private val jsonHeaders = headersOf(HttpHeaders.ContentType, "application/json")

    // Disc 1 is titled with its album's name and a suffix, disc 2 with another name, disc 3 not.
    private val discTitles = mapOf(1 to "Tyr (2024 remaster)", 2 to "Live at the Forum")

    private fun track(disc: Int, num: Int) =
        """{"ID":${disc * 10 + num},"UUID":"u$disc$num","DiscNum":$disc,"TrackNum":$num,"Title":"T$disc.$num","ETag":"e$disc$num",""" +
            """"MediaTitle":"${discTitles[disc].orEmpty()}"}"""

    private fun entry(disc: Int, num: Int) =
        """{"title":"T$disc.$num","location":["/api/tracks/u$disc$num/location"],"identifier":["e$disc$num"]}"""

    /**
     * Release 5: three discs, 2 tracks each. Disc 1 is TYR (own cover), discs 2–3 are one album
     * without a cover of its own. [albums] false: a release from an older server, without Albums.
     */
    private fun repository(albums: Boolean = true): TakeoutMusicRepository {
        val session = TakeoutSession(store = null).apply {
            signIn("https://takeout.example", ApiTokens("access", "media", "refresh"))
        }
        val tracks = (1..3).flatMap { d -> (1..2).map { track(d, it) } }.joinToString(",")
        val entries = (1..3).flatMap { d -> (1..2).map { entry(d, it) } }.joinToString(",")
        val albumsJson = if (!albums) "" else ""","Albums":[
            {"Disc":1,"DiscCount":1,"Release":{"ID":40,"Name":"TYR","Date":"1990-08-20T00:00:00Z","REID":"r-tyr","Artwork":true,"FrontArtwork":true}},
            {"Disc":2,"DiscCount":2,"Release":{"ID":41,"Name":"Long Road","Date":"2007-10-30T00:00:00Z","REID":"r-long","Artwork":false}}]"""
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/releases/5" -> respond(
                    """{"Artist":{"ID":3,"Name":"Black Sabbath"},
                        "Release":{"ID":5,"Name":"Anno Domini","Artist":"Black Sabbath","DiscCount":3,"SecondaryType":"Compilation"},
                        "Image":"/img/comp.jpg","Tracks":[$tracks]$albumsJson}""",
                    headers = jsonHeaders,
                )
                "/api/releases/5/playlist" ->
                    respond("""{"playlist":{"title":"Anno Domini","location":"/api/releases/5/playlist","track":[$entries]}}""", headers = jsonHeaders)
                else -> respond("{}", headers = jsonHeaders)
            }
        }
        val api = TakeoutApi(session, "test", engine)
        return TakeoutMusicRepository(api, TakeoutLibrary(api, session, MemoryStore()), TakeoutUrls(session))
    }

    @Test
    fun albumsComeWithTheirDiscsAndCovers() = runTest {
        val details = repository().albumDetails("al-5")
        assertEquals(listOf("TYR 1990 1..1", "Long Road 2007 2..3"), details.albums.map { "${it.album.name} ${it.album.year} ${it.discs}" })
        assertTrue(details.albums[0].album.coverUri.contains("r-tyr"), details.albums[0].album.coverUri)
        // no cover of its own: the compilation's
        assertEquals("https://takeout.example/img/comp.jpg", details.albums[1].album.coverUri)
        assertEquals("Black Sabbath", details.albums[1].album.artist)
        assertEquals("Long Road", details.albumOf(3)?.album?.name)
        assertEquals(4, details.discStart(3))
        // Disc 1's title names TYR, disc 3 has none; disc 2's names something else.
        assertEquals(listOf(1), details.albums[0].namedDiscs)
        assertEquals(listOf(3), details.albums[1].namedDiscs)
    }

    @Test
    fun aDiscTitleNamesItsAlbum() {
        val names = CompilationAlbum.Companion::namesAlbum
        assertTrue(names("Desperado", "Desperado"))
        assertTrue(names("", "Desperado"))
        assertTrue(names("Tyr (2024 remaster)", "TYR"))
        assertTrue(names("Long Road Out of Eden [Disc 2] (Live)", "Long  Road Out of Eden"))
        assertTrue(names("Hotel California", "Hotel California (40th anniversary)"))
        assertTrue(names("Long Road out of Eden CD1", "Long Road Out of Eden"))
        assertTrue(names("Long Road Out of Eden - Disc 2", "Long Road Out of Eden"))
        assertTrue(names("Long Road Out of Eden (CD 2)", "Long Road Out of Eden"))
        assertFalse(names("Live at the Forum", "Long Road Out of Eden"))
        assertFalse(names("Discography", "Disco"))
        assertFalse(names("Desperado Live", "Desperado"))
        assertFalse(names("(Untitled)", "Desperado"))
    }

    @Test
    fun anOlderServerHasNoAlbums() = runTest {
        val details = repository(albums = false).albumDetails("al-5")
        assertEquals(emptyList(), details.albums)
        assertNull(details.albumOf(1))
    }

    @Test
    fun someDiscsPlayOnTheirOwn() = runTest {
        val music = repository()
        val album = music.discsQueue("al-5", firstDisc = 2, lastDisc = 3, startIndex = 1, title = "Long Road")
        assertEquals(listOf("T2.1", "T2.2", "T3.1", "T3.2"), album.items.map { it.title })
        assertEquals(1, album.startIndex)
        assertEquals("Long Road", album.title)
        // not the whole compilation's playlist, so it isn't replayed as one
        assertEquals("", album.location)

        // Long Road has no cover of its own: the tracks keep the playlist's
        assertTrue(album.items.none { "r-long" in it.imageUri })

        val disc = music.discsQueue("al-5", firstDisc = 1)
        // TYR's own cover, on the queue and each track, not the compilation's
        assertTrue(disc.items.all { "r-tyr" in it.imageUri }, disc.items.map { it.imageUri }.toString())
        assertTrue("r-tyr" in disc.imageUri)
        assertEquals(listOf("T1.1", "T1.2"), disc.items.map { it.title })
        assertEquals("TYR", disc.title)
        assertEquals("Anno Domini", music.discsQueue("al-5", firstDisc = 2).title)
    }
}
