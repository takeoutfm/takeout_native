package com.takeoutfm.shared.progress

import com.takeoutfm.shared.model.ApiOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class LiveProgressTest {
    private val min = 60_000L
    private val film = 120 * min // a 2-hour film: finished in its last ~10 minutes

    private fun place(watched: Long, position: Long, saved: ApiOffset? = null) =
        LiveProgressRules.placeToSave(watched, position, film, saved)

    private fun saved(offsetMin: Int) = ApiOffset("e", offsetMin * 60, (film / 1000).toInt(), "2026-11-30T20:00:00Z")

    @Test
    fun watchedLongEnoughSavesWhereItWas() {
        assertEquals(70 * min, place(watched = 25 * min, position = 70 * min))
    }

    @Test
    fun flickingPastSavesNothing() {
        assertNull(place(watched = 9 * min, position = 70 * min))
        assertEquals(70 * min, place(watched = 10 * min, position = 70 * min))
    }

    @Test
    fun playedToTheEndSavesNothing() {
        assertNull(place(watched = 40 * min, position = 115 * min))
    }

    @Test
    fun neverMovesASavedPlaceBack() {
        assertNull(place(watched = 20 * min, position = 70 * min, saved = saved(90)))
        assertEquals(70 * min, place(watched = 20 * min, position = 70 * min, saved = saved(50)))
    }

    @Test
    fun aFinishedTitleWatchedAgainIsSaved() {
        assertEquals(70 * min, place(watched = 20 * min, position = 70 * min, saved = saved(118)))
    }

    @Test
    fun unknownLengthStillSaves() {
        assertEquals(70 * min, LiveProgressRules.placeToSave(20 * min, 70 * min, 0, null))
    }
}
