package com.takeoutfm.shared.music

import com.takeoutfm.shared.model.ApiPlaylist
import com.takeoutfm.shared.model.ApiSpiff
import com.takeoutfm.shared.model.ApiSpiffEntry
import com.takeoutfm.shared.music.TakeoutMusicRepository.Companion.toQueue
import kotlin.test.Test
import kotlin.test.assertEquals

/** A stream's sources: the first plays, the rest are tried when it fails (RADIO-2). */
class StreamSourcesTest {
    private fun queue(vararg locations: String) = ApiPlaylist(
        playlist = ApiSpiff(tracks = listOf(ApiSpiffEntry(title = "BAGeL Radio", location = locations.toList()))),
    ).toQueue { if (it.startsWith("/")) "https://takeout.example$it" else it }

    @Test
    fun theOtherSourcesAreFallbacks() {
        val item = queue(
            "http://ais-sa3.cdnstream1.com/2606_128.mp3",
            "",
            "http://ais-sa3.cdnstream1.com/2606_128.aac",
        ).items.single()
        assertEquals("http://ais-sa3.cdnstream1.com/2606_128.mp3", item.uri)
        assertEquals(listOf("http://ais-sa3.cdnstream1.com/2606_128.aac"), item.fallbackUris)
    }

    @Test
    fun aTrackHasNone() {
        val item = queue("/api/tracks/x/location").items.single()
        assertEquals("https://takeout.example/api/tracks/x/location", item.uri)
        assertEquals(emptyList(), item.fallbackUris)
    }
}
