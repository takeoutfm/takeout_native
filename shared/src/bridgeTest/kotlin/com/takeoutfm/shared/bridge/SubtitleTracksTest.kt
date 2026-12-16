package com.takeoutfm.shared.bridge

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SubtitleTracksTest {
    @Test
    fun languagesMatchHoweverTheFileWritesThem() {
        val tracks = listOf(PlayerSubtitleTrack(1, "spa"), PlayerSubtitleTrack(2, "eng"))
        assertEquals(2, subtitleTrack(tracks, "en"))
        assertEquals(1, subtitleTrack(listOf(PlayerSubtitleTrack(1, "es"), PlayerSubtitleTrack(2, "en")), "spa"))
    }

    @Test
    fun forcedTracksAreSkippedUnlessTheyAreAllThereIs() {
        val tracks = listOf(
            PlayerSubtitleTrack(3, "eng", forced = true),
            PlayerSubtitleTrack(4, "eng"),
            PlayerSubtitleTrack(5, "fre", forced = true),
        )
        assertEquals(4, subtitleTrack(tracks, "eng"))
        assertEquals(5, subtitleTrack(tracks, "fr"))
    }

    @Test
    fun noneInTheLanguageLeavesTheTitlesOwn() {
        assertNull(subtitleTrack(listOf(PlayerSubtitleTrack(1, "eng"), PlayerSubtitleTrack(2, null)), "de"))
        assertNull(subtitleTrack(listOf(PlayerSubtitleTrack(1, "eng")), ""))
    }
}
