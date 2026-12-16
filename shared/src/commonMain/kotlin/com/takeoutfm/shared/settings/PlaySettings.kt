package com.takeoutfm.shared.settings

import com.takeoutfm.shared.offline.CacheLimit
import com.takeoutfm.shared.store.KeyValueStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable

/** The app's colour theme. */
@Serializable
enum class ThemeMode { System, Light, Dark }

/**
 * Repeat All kept for every queue played until it's turned off. Repeat One isn't kept: it's
 * for the track playing, and a new queue goes back to this.
 */
interface RepeatSetting {
    val repeatAll: StateFlow<Boolean>

    fun setRepeatAll(on: Boolean)
}

/**
 * Per-device settings for the phone, watch, Mac/iOS and Linux apps (the TV keeps its own),
 * with the Flutter app's defaults; [reportPlaysByDefault] is false on a TV (LISTEN-4).
 */
class PlaySettings(
    private val store: KeyValueStore,
    reportPlaysByDefault: Boolean = true,
) : RepeatSetting {
    private fun flag(key: String, default: Boolean) =
        MutableStateFlow(store.getString(key)?.toBooleanStrictOrNull() ?: default)

    private val _reportPlays = flag(KEY_REPORT_PLAYS, reportPlaysByDefault)

    /** Track Activity: add what's played here to the Takeout server's listening history. */
    val reportPlays: StateFlow<Boolean> = _reportPlays.asStateFlow()

    fun setReportPlays(on: Boolean) = set(_reportPlays, KEY_REPORT_PLAYS, on)

    private val _submitListens = flag(KEY_SUBMIT_LISTENS, true)

    /** Submit what's played here to ListenBrainz (once an account is connected). */
    val submitListens: StateFlow<Boolean> = _submitListens.asStateFlow()

    fun setSubmitListens(on: Boolean) = set(_submitListens, KEY_SUBMIT_LISTENS, on)

    private val _playbackCaching = flag(KEY_PLAYBACK_CACHING, false)

    /** Playback Caching: keep tracks as they're streamed so later plays are local. */
    val playbackCaching: StateFlow<Boolean> = _playbackCaching.asStateFlow()

    fun setPlaybackCaching(on: Boolean) = set(_playbackCaching, KEY_PLAYBACK_CACHING, on)

    private val _mobileData = flag(KEY_MOBILE_DATA, false)

    /** Watch: stream over the watch's own mobile data too, not only Wi‑Fi, to start songs sooner. */
    val streamOverMobileData: StateFlow<Boolean> = _mobileData.asStateFlow()

    fun setStreamOverMobileData(on: Boolean) = set(_mobileData, KEY_MOBILE_DATA, on)

    private val _cacheLimit = MutableStateFlow(
        store.getString(KEY_CACHE_LIMIT)?.toLongOrNull()?.let { CacheLimit.Fixed(it) } ?: CacheLimit.Auto
    )

    /** How much Playback Caching may keep before the least useful goes (`CachePolicy`). */
    val cacheLimit: StateFlow<CacheLimit> = _cacheLimit.asStateFlow()

    fun setCacheLimit(limit: CacheLimit) {
        _cacheLimit.value = limit
        store.putString(KEY_CACHE_LIMIT, if (limit is CacheLimit.Fixed) limit.bytes.toString() else "auto")
    }

    private val _repeatAll = flag(KEY_REPEAT_ALL, false)

    override val repeatAll: StateFlow<Boolean> = _repeatAll.asStateFlow()

    override fun setRepeatAll(on: Boolean) = set(_repeatAll, KEY_REPEAT_ALL, on)

    private val _theme = MutableStateFlow(
        store.getString(KEY_THEME)?.let { name -> ThemeMode.entries.firstOrNull { it.name == name } } ?: ThemeMode.System
    )

    /** Light, dark, or following the system. */
    val theme: StateFlow<ThemeMode> = _theme.asStateFlow()

    fun setTheme(mode: ThemeMode) {
        _theme.value = mode
        store.putString(KEY_THEME, mode.name)
    }

    /** The list Home last showed for a media type (Subscribed podcasts, say), by name; null if none. */
    fun homeList(type: String): String? = store.getString(KEY_HOME_LIST + type)

    fun setHomeList(type: String, list: String) = store.putString(KEY_HOME_LIST + type, list)

    /**
     * The language of the audio track last picked by hand in a video or live player ("en"),
     * which the best-track ranking prefers; null if none was.
     */
    val audioLanguage: String? get() = store.getString(KEY_AUDIO_LANGUAGE)

    fun setAudioLanguage(language: String) = store.putString(KEY_AUDIO_LANGUAGE, language)

    /**
     * The subtitles last picked in a video or live player, for the titles after: a language,
     * "" for off, or null if never (each title has its own default).
     */
    val subtitleLanguage: String? get() = store.getString(KEY_SUBTITLE_LANGUAGE)

    fun setSubtitleLanguage(language: String) = store.putString(KEY_SUBTITLE_LANGUAGE, language)

    private fun set(flow: MutableStateFlow<Boolean>, key: String, on: Boolean) {
        flow.value = on
        store.putString(key, on.toString())
    }

    private companion object {
        const val KEY_REPORT_PLAYS = "reportPlays"
        const val KEY_SUBMIT_LISTENS = "submitListens"
        const val KEY_PLAYBACK_CACHING = "playbackCaching"
        const val KEY_THEME = "theme"
        const val KEY_MOBILE_DATA = "streamOverMobileData"
        const val KEY_REPEAT_ALL = "repeatAll"
        const val KEY_HOME_LIST = "homeList."
        const val KEY_AUDIO_LANGUAGE = "audioLanguage"
        const val KEY_CACHE_LIMIT = "cacheLimit"
        const val KEY_SUBTITLE_LANGUAGE = "subtitleLanguage"
    }
}
