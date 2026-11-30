package com.takeoutfm.shared.music

import com.takeoutfm.shared.music.MusicHistory.Companion.MaxEntries
import com.takeoutfm.shared.music.MusicHistory.Companion.recorded
import kotlin.test.Test
import kotlin.test.assertEquals

class MusicHistoryTest {
    private fun queue(location: String, title: String = location, first: String = "u-$title") =
        MusicQueue(
            title = title,
            creator = "",
            imageUri = "",
            items = listOf(QueueItem(title, "", "", "", "", first, "")),
            location = location,
        )

    @Test
    fun newestFirstAndReplayMovesToFront() {
        var list = emptyList<PlayedQueue>()
        list = recorded(list, queue("/a"), 1).first
        list = recorded(list, queue("/b"), 2).first
        val (again, id) = recorded(list, queue("/a"), 3)
        assertEquals(listOf("/a", "/b"), again.map { it.location })
        assertEquals("h1", id) // keeps its id, so a route to it still works
    }

    @Test
    fun withoutLocationMatchesByTitleAndFirstTrack() {
        var list = recorded(emptyList(), queue("", "Mix", "x"), 1).first
        list = recorded(list, queue("", "Mix", "x"), 2).first
        assertEquals(1, list.size)
        list = recorded(list, queue("", "Mix", "y"), 3).first
        assertEquals(2, list.size)
    }

    @Test
    fun cappedAtMaxEntries() {
        var list = emptyList<PlayedQueue>()
        repeat(MaxEntries + 5) { list = recorded(list, queue("/$it"), it.toLong()).first }
        assertEquals(MaxEntries, list.size)
        assertEquals("/${MaxEntries + 4}", list.first().location)
    }

    @Test
    fun coverIsTheQueuesThenTheTrackLeftOnThenAnyTracks() {
        val items = listOf(
            PlayedItem("a", uri = "/a"),
            PlayedItem("b", imageUri = "/b.jpg", uri = "/b"),
            PlayedItem("c", imageUri = "/c.jpg", uri = "/c"),
        )
        assertEquals("/q.jpg", PlayedQueue("h1", "Q", imageUri = "/q.jpg", items = items).coverUri)
        assertEquals("/c.jpg", PlayedQueue("h1", "Q", items = items, index = 2).coverUri)
        // A live station whose first track has no cover.
        assertEquals("/b.jpg", PlayedQueue("h1", "Q", items = items).coverUri)
        assertEquals("", PlayedQueue("h1", "Q", items = items.take(1)).coverUri)
    }
}
