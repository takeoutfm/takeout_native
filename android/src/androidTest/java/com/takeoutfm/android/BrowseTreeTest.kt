package com.takeoutfm.android

import android.content.ComponentName
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaBrowser
import androidx.media3.session.SessionToken
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.takeoutfm.android.playback.MusicService
import com.takeoutfm.shared.util.sortKey
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Browses the music service like Android Auto does, against the signed-in debug app (run with
 * `am instrument` so the app and its sign-in stay installed). Plays one album for a few
 * seconds, under any listen rule.
 */
@RunWith(AndroidJUnit4::class)
class BrowseTreeTest {
    private lateinit var browser: MediaBrowser
    private val main = InstrumentationRegistry.getInstrumentation()

    @Before
    fun connect() {
        val context = main.targetContext
        val token = SessionToken(context, ComponentName(context, MusicService::class.java))
        browser = onMain { MediaBrowser.Builder(context, token).buildAsync() }.get(10, TimeUnit.SECONDS)
    }

    @After
    fun release() = onMain {
        browser.pause()
        browser.release()
    }

    private fun <T> onMain(block: () -> T): T {
        var result: T? = null
        main.runOnMainSync { result = block() }
        @Suppress("UNCHECKED_CAST")
        return result as T
    }

    private fun children(id: String): List<MediaItem> =
        onMain { browser.getChildren(id, 0, 200, null) }.get(30, TimeUnit.SECONDS).value.orEmpty()

    @Test
    fun theTreeHasTheTakeoutFolders() {
        val root = onMain { browser.getLibraryRoot(null) }.get(10, TimeUnit.SECONDS).value!!
        val folders = children(root.mediaId)
        assertEquals(listOf("recent", "added", "podcasts", "new", "radio", "playlists", "artists"), folders.map { it.mediaId })
        assertTrue(folders.all { it.mediaMetadata.isBrowsable == true })
        val radio = children("radio")
        assertTrue("stations", radio.isNotEmpty())
        assertTrue(radio.all { it.mediaMetadata.isPlayable == true && it.mediaId.startsWith("play:station:") })
        // Live stations show what's on: "Artist – Title" under the station, with the track's cover.
        assertTrue("what's on", radio.any { it.mediaMetadata.subtitle?.contains(" – ") == true && it.mediaMetadata.artworkUri != null })
        assertTrue("new releases", children("new").isNotEmpty())
    }

    @Test
    fun artistsHaveMixesAndReleases() {
        assertEquals(listOf("artists:recent", "artists:favorite", "artists:all"), children("artists").map { it.mediaId })
        assertTrue("at most 5 recent", children("artists:recent").size <= 5)
        val all = children("artists:all")
        assertTrue("artists", all.isNotEmpty())
        // Titled by sort name, so Android Auto's A–Z ordering by title keeps the list's order.
        val keys = all.map { sortKey(it.mediaMetadata.title.toString()) }
        assertEquals(keys.sorted(), keys)
        val items = children(all.first().mediaId)
        assertEquals(3, items.count { it.mediaId.startsWith("play:artist:") })
        // Releases play, except compilations, which open (LIB-18).
        assertTrue(items.all { it.mediaMetadata.isPlayable == true || it.mediaId.startsWith("compilation:") })
    }

    @Test
    fun searchFindsMusic() {
        onMain { browser.search("beck", null) }.get(10, TimeUnit.SECONDS)
        val results = onMain { browser.getSearchResult("beck", 0, 50, null) }.get(30, TimeUnit.SECONDS).value.orEmpty()
        assertTrue("results", results.isNotEmpty())
    }

    @Test
    fun playingAnAlbumQueuesAllOfIt() {
        val album = children("new").first { it.mediaMetadata.isPlayable == true }
        onMain {
            browser.setMediaItem(album)
            browser.prepare()
            browser.play()
        }
        var count = 0
        repeat(20) {
            Thread.sleep(250)
            count = onMain { browser.mediaItemCount }
            if (count > 1) return@repeat
        }
        assertTrue("queue of $count", count > 1)
    }

    @Test
    fun aCompilationOpensToPlayAllAndItsAlbums() {
        // This library's Anno Domini: 1989–1995, four discs the server matched to four albums.
        onMain { browser.search("anno domini", null) }.get(10, TimeUnit.SECONDS)
        val results = onMain { browser.getSearchResult("anno domini", 0, 50, null) }.get(30, TimeUnit.SECONDS).value.orEmpty()
        val compilation = results.first { it.mediaId.startsWith("compilation:") }
        assertTrue(compilation.mediaMetadata.isBrowsable == true && compilation.mediaMetadata.isPlayable != true)
        val items = children(compilation.mediaId)
        assertTrue("play all: ${items.firstOrNull()?.mediaId}", items.first().mediaId.startsWith("play:album:"))
        val albums = items.drop(1)
        assertEquals(listOf("Headless Cross", "Tyr", "Cross Purposes", "Forbidden"), albums.map { it.mediaMetadata.title.toString() })
        assertTrue(albums.all { it.mediaId.startsWith("play:discs:") && it.mediaMetadata.isPlayable == true })
    }

    @Test
    fun anArtistsCompilationsAreInTheirFolder() {
        // This library's Eagles: Legacy is a compilation, listed with their other releases.
        val all = children("artists:all")
        val eagles = all.first { it.mediaMetadata.title.toString() == "Eagles" }
        val items = children(eagles.mediaId)
        assertTrue(items.map { it.mediaId to it.mediaMetadata.title }.toString(), items.any { it.mediaId.startsWith("compilation:") && it.mediaMetadata.title.toString() == "Legacy" })
    }

    @Test
    fun searchFindsAStationByName() {
        onMain { browser.search("deep fm", null) }.get(10, TimeUnit.SECONDS)
        val results = onMain { browser.getSearchResult("deep fm", 0, 50, null) }.get(30, TimeUnit.SECONDS).value.orEmpty()
        assertTrue("results: ${results.map { it.mediaId to it.mediaMetadata.title }}", results.any { it.mediaId.startsWith("play:station:") })
    }

    @Test
    fun playingByVoiceTunesInToAStation() {
        // As a car's "play Deep FM on TakeoutFM": an item with only the search query.
        val voice = MediaItem.Builder()
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("deep fm").build())
            .build()
        onMain {
            browser.setMediaItem(voice)
            browser.prepare()
            browser.play()
        }
        var title: CharSequence? = null
        repeat(40) {
            Thread.sleep(250)
            title = onMain { browser.currentMediaItem?.mediaMetadata?.title }
            if (title != null) return@repeat
        }
        val error = onMain { browser.playerError }
        assertTrue("playing: $title, error: $error", title != null && error == null)
    }

    @Test
    fun playFromSearchTunesInToAStation() {
        // As Android Auto's voice does it: the platform's browser and transport controls.
        val context = main.targetContext
        val connected = java.util.concurrent.CountDownLatch(1)
        lateinit var platform: android.media.browse.MediaBrowser
        onMain {
            platform = android.media.browse.MediaBrowser(
                context,
                ComponentName(context, MusicService::class.java),
                object : android.media.browse.MediaBrowser.ConnectionCallback() {
                    override fun onConnected() = connected.countDown()
                },
                null,
            )
            platform.connect()
        }
        assertTrue("connected", connected.await(10, TimeUnit.SECONDS))
        val controller = onMain { android.media.session.MediaController(context, platform.sessionToken) }
        onMain { controller.transportControls.playFromSearch("deep fm", android.os.Bundle()) }
        var title: CharSequence? = null
        repeat(40) {
            Thread.sleep(250)
            title = onMain { controller.metadata?.description?.title }
            if (title != null && controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING) return@repeat
        }
        val state = onMain { controller.playbackState }
        onMain {
            controller.transportControls.pause()
            platform.disconnect()
        }
        assertTrue("playing: $title, state: $state", state?.state == android.media.session.PlaybackState.STATE_PLAYING && state.errorMessage == null)
    }
}
