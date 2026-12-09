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
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** Activity's play stats (LIB-14), as the apps show them. */
class ActivityTest {
    private fun repository(): TakeoutMusicRepository {
        val session = TakeoutSession(store = null).apply {
            signIn("https://takeout.example", ApiTokens("access", "media", "refresh"))
        }
        val engine = MockEngine { request ->
            when (request.url.encodedPath) {
                "/api/activity/tracks/recent/stats" -> respond(
                    """{"Artists":[
                        {"Artist":{"ID":7,"Name":"Beck"},"Count":4},
                        {"Artist":{"ID":0,"Name":"Colfax Abbey"},"Count":3}
                    ],
                    "Tracks":[{"Track":{"ID":1,"Artist":"Various Artists","TrackArtist":"Colfax Abbey",
                        "Release":"Southeast of Saturn","Title":"Feel"},"Count":3}]}""",
                    headers = headersOf(HttpHeaders.ContentType, "application/json"),
                )
                else -> respondError(HttpStatusCode.NotFound)
            }
        }
        val api = TakeoutApi(session, "test", engine)
        return TakeoutMusicRepository(api, TakeoutLibrary(api, session, MemoryStore()), TakeoutUrls(session))
    }

    @Test
    fun artistsNotInTheLibraryHaveNoId() = runTest {
        val stats = repository().activity(ActivityInterval.Recent)
        assertEquals(listOf("ar-7" to "Beck", "" to "Colfax Abbey"), stats.artists.map { it.item.id to it.item.name })
        assertEquals(listOf(4, 3), stats.artists.map { it.count })
    }

    @Test
    fun compilationTracksShowTheirOwnArtist() = runTest {
        assertEquals("Colfax Abbey", repository().activity(ActivityInterval.Recent).tracks.single().item.artist)
    }
}
