package com.takeoutfm.shared.settings

import com.takeoutfm.shared.store.MemoryStore
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlaySettingsTest {
    @Test
    fun trackActivityIsOnByDefault() {
        assertTrue(PlaySettings(MemoryStore()).reportPlays.value)
    }

    @Test
    fun trackActivityIsOffByDefaultOnATv() {
        assertFalse(PlaySettings(MemoryStore(), reportPlaysByDefault = false).reportPlays.value)
    }

    @Test
    fun aChoiceOutlastsTheDefault() {
        val store = MemoryStore()
        PlaySettings(store, reportPlaysByDefault = false).setReportPlays(true)
        assertTrue(PlaySettings(store, reportPlaysByDefault = false).reportPlays.value)
    }
}
