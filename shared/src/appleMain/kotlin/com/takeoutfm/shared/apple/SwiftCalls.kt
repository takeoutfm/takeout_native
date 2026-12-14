package com.takeoutfm.shared.apple

import kotlin.coroutines.cancellation.CancellationException
import com.takeoutfm.shared.offline.RoomPlan
import com.takeoutfm.shared.offline.CachePolicy
import com.takeoutfm.shared.offline.CachePlan
import com.takeoutfm.shared.offline.CacheLimit
import com.takeoutfm.shared.offline.CacheEntry
import com.takeoutfm.shared.guide.GuideLoader
import com.takeoutfm.shared.guide.LiveGuideView
import com.takeoutfm.shared.guide.LiveTune
import com.takeoutfm.shared.guide.page
import com.takeoutfm.shared.guide.tuneLive
import com.takeoutfm.shared.listen.ListenBrainzUser
import com.takeoutfm.shared.listen.ListenSession
import com.takeoutfm.shared.music.Album
import com.takeoutfm.shared.music.AlbumDetails
import com.takeoutfm.shared.music.Artist
import com.takeoutfm.shared.music.ArtistDetails
import com.takeoutfm.shared.music.ArtistMix
import com.takeoutfm.shared.music.ActivityInterval
import com.takeoutfm.shared.music.ActivityStats
import com.takeoutfm.shared.music.LiveRadio
import com.takeoutfm.shared.music.LiveSlot
import com.takeoutfm.shared.music.LiveStart
import com.takeoutfm.shared.music.MusicFavorites
import com.takeoutfm.shared.music.MusicPlaylist
import com.takeoutfm.shared.music.MusicQueue
import com.takeoutfm.shared.music.MusicSearchResults
import com.takeoutfm.shared.music.PlayedQueue
import com.takeoutfm.shared.music.QueueItem
import com.takeoutfm.shared.music.RadioNow
import com.takeoutfm.shared.music.RadioSchedule
import com.takeoutfm.shared.music.RadioShow
import com.takeoutfm.shared.music.RadioTrack
import com.takeoutfm.shared.music.ScheduleRow
import com.takeoutfm.shared.music.ShowAiring
import com.takeoutfm.shared.music.StationPage
import com.takeoutfm.shared.music.StationGroup
import com.takeoutfm.shared.music.Track
import com.takeoutfm.shared.music.WantedRelease
import com.takeoutfm.shared.api.HttpException
import com.takeoutfm.shared.music.SetlistDetails
import com.takeoutfm.shared.music.SetlistSearch
import com.takeoutfm.shared.music.SetlistShows
import com.takeoutfm.shared.music.TourSetlist
import com.takeoutfm.shared.model.ApiOffset
import com.takeoutfm.shared.podcast.EpisodeProgress
import com.takeoutfm.shared.podcast.PodcastDetails
import com.takeoutfm.shared.podcast.PodcastEpisode
import com.takeoutfm.shared.podcast.PodcastSeries
import com.takeoutfm.shared.podcast.TakeoutPodcastRepository
import com.takeoutfm.shared.progress.LiveWatch
import com.takeoutfm.shared.progress.ProgressRules
import com.takeoutfm.shared.settings.ThemeMode
import com.takeoutfm.shared.video.PersonInfo
import com.takeoutfm.shared.video.VideoCard
import com.takeoutfm.shared.video.VideoDetails
import com.takeoutfm.shared.video.VideoSearchResults
import kotlinx.coroutines.flow.first
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant

/**
 * The shared calls the Swift app makes. Swift sees suspend functions as `async throws`, but a
 * Kotlin throwable not covered by @Throws crashes the app instead of throwing, so every call
 * that can fail (network, missing title) goes through here, declaring Throwable: an Error
 * isn't an Exception.
 */
class SwiftCalls(private val core: TakeoutCore) {
    @Throws(Throwable::class)
    suspend fun refreshLibrary() = core.library.refresh(maxAgeMs = 60_000)

    /**
     * Pull to refresh / Reload (LIB-15): kept responses are asked for again and the library
     * index is fetched afresh, as the phone's Reload does.
     */
    @Throws(Throwable::class)
    suspend fun reload() {
        core.api.forgetKept()
        core.library.refresh()
    }

    @Throws(Throwable::class)
    suspend fun recentlyAdded(): List<Album> = core.music.recentlyAdded().first()

    @Throws(Throwable::class)
    suspend fun newReleases(): List<Album> = core.music.newReleases().first()

    @Throws(Throwable::class)
    suspend fun albumDetails(albumId: String): AlbumDetails = core.music.albumDetails(albumId)

    @Throws(Throwable::class)
    suspend fun albumQueue(albumId: String, startIndex: Int): MusicQueue =
        core.music.albumQueue(albumId, startIndex)

    /** Discs [firstDisc] to [lastDisc] of an album: one album within a compilation, or one disc. */
    @Throws(Throwable::class)
    suspend fun discsQueue(albumId: String, firstDisc: Int, lastDisc: Int, startIndex: Int, title: String): MusicQueue =
        core.music.discsQueue(albumId, firstDisc, lastDisc, startIndex, title)

    /** Every artist, A–Z. */
    @Throws(Throwable::class)
    suspend fun artists(): List<Artist> = core.music.artists().first()

    @Throws(Throwable::class)
    suspend fun artistDetails(artistId: String): ArtistDetails = core.music.artistDetails(artistId)

    /** An artist's Want List (LIB-16): the releases the library doesn't have, and where to look. */
    @Throws(Throwable::class)
    suspend fun wantList(artistId: String): List<WantedRelease> = core.music.wantList(artistId)

    /** A page of an artist's shows from setlist.fm (LIB-17), newest first, or those matching [search]. */
    @Throws(Throwable::class)
    suspend fun setlists(artistId: String, page: Int, search: SetlistSearch): SetlistShows =
        core.music.setlists(artistId, page, search)

    /** A show's songs, by setlist.fm's id. */
    @Throws(Throwable::class)
    suspend fun setlist(setlistId: String): SetlistDetails = core.music.setlist(setlistId)

    /** The typical setlist of the artist's current tour; null without recent shows. */
    @Throws(Throwable::class)
    suspend fun tourSetlist(artistId: String): TourSetlist? = core.music.tourSetlist(artistId)

    @Throws(Throwable::class)
    suspend fun setlistQueue(setlistId: String, startIndex: Int): MusicQueue =
        core.music.setlistQueue(setlistId, startIndex)

    @Throws(Throwable::class)
    suspend fun tourQueue(artistId: String, startIndex: Int): MusicQueue =
        core.music.tourQueue(artistId, startIndex)

    /**
     * The server's HTTP status for a failed call's [error] (Swift gets it as the NSError's
     * "KotlinException"), or 0 when it wasn't one: setlists tell 502 (setlist.fm) and 400 apart.
     */
    fun httpStatus(error: Throwable): Int = (error as? HttpException)?.code ?: 0

    @Throws(Throwable::class)
    suspend fun artistQueue(artistId: String, mix: ArtistMix): MusicQueue =
        core.music.artistQueue(artistId, mix)

    @Throws(Throwable::class)
    suspend fun setArtistFavorite(arid: String, favorite: Boolean) =
        core.music.setArtistFavorite(arid, favorite)

    /** [query] in the server's search syntax ("artist:Beck", plain words). */
    @Throws(Throwable::class)
    suspend fun search(query: String): MusicSearchResults = core.music.search(query)

    /** The track, followed by similar tracks. */
    @Throws(Throwable::class)
    suspend fun trackQueue(trackId: String): MusicQueue = core.music.trackQueue(trackId)

    /** [tracks] as they're listed, starting at [startIndex]. */
    fun tracksQueue(title: String, tracks: List<Track>, startIndex: Int): MusicQueue =
        core.music.tracksQueue(title, tracks, startIndex)

    @Throws(Throwable::class)
    suspend fun radio(): List<StationGroup> = core.music.radio()

    /** A station: a live one tuned in (the track on now, from where it is), else its stream. */
    @Throws(Throwable::class)
    suspend fun stationQueue(stationId: String): MusicQueue = core.music.stationQueue(stationId)

    /** What's on each live station now (RADIO-1). */
    @Throws(Throwable::class)
    suspend fun radioNow(): RadioNow = core.music.radioNow()

    /** Live station [stationId]'s page (RADIO-14); null when it's a stream or off the air. */
    @Throws(Throwable::class)
    suspend fun stationPage(stationId: String): StationPage? = core.music.stationPage(stationId)

    /** The next hours of [stationId]'s schedule from [afterMs] (server time), for its page. */
    @Throws(Throwable::class)
    suspend fun stationMore(stationId: String, afterMs: Long): RadioSchedule? = core.music.stationMore(stationId, afterMs)

    /** A station page's list after the track on at [nowMs] (server time): hours, shows, tracks. */
    fun laterRows(tracks: List<RadioTrack>, shows: List<RadioShow>, nowMs: Long): List<ScheduleRow> =
        com.takeoutfm.shared.music.laterRows(tracks, shows, nowMs)

    /** The show on at [nowMs] (server time), with its whole airing, or null. */
    fun showOn(tracks: List<RadioTrack>, shows: List<RadioShow>, comingUp: List<ShowAiring>, nowMs: Long): ShowAiring? =
        com.takeoutfm.shared.music.showOn(tracks, shows, comingUp, nowMs)

    /** The track on at [nowMs] (server time), or null. */
    fun trackOn(tracks: List<RadioTrack>, nowMs: Long): RadioTrack? =
        com.takeoutfm.shared.music.trackOn(tracks, nowMs)

    /** Replaying Recently Played [entry]: a live station tunes in again. */
    @Throws(Throwable::class)
    suspend fun replayQueue(entry: PlayedQueue): MusicQueue = core.music.replayQueue(entry)

    /** The live station's tracks after [queued]'s last one, to append (RADIO-9). */
    @Throws(Throwable::class)
    suspend fun liveMore(queued: List<QueueItem>): List<QueueItem> = core.music.liveMore(queued)

    /** As live [slot] starts playing at [positionMs]: what the player does (`LiveRadio.check`). */
    fun liveCheck(slot: LiveSlot, positionMs: Long, behindLive: Boolean): LiveMove =
        when (val start = LiveRadio.check(slot, positionMs, nowMs(), behindLive)) {
            LiveStart.AsIs -> LiveMove(LiveStep.AsIs)
            is LiveStart.SeekTo -> LiveMove(LiveStep.Seek, start.positionMs)
            LiveStart.JumpToLive -> LiveMove(LiveStep.Jump)
        }

    /** Resuming live [slot] at [positionMs] after a pause: live, behind live, or jump (RADIO-12). */
    fun liveResume(slot: LiveSlot, positionMs: Long): LiveStep {
        val behind = LiveRadio.behindMs(slot, positionMs, nowMs())
        return when {
            behind <= LiveRadio.DriftMs -> LiveStep.AsIs
            LiveRadio.keepBehind(slot, positionMs, behind) -> LiveStep.Behind
            else -> LiveStep.Jump
        }
    }

    private fun nowMs() = Clock.System.now().toEpochMilliseconds()

    @Throws(Throwable::class)
    suspend fun playlists(): List<MusicPlaylist> = core.music.playlists()

    @Throws(Throwable::class)
    suspend fun playlistQueue(playlistId: String): MusicQueue = core.music.playlistQueue(playlistId)

    /** A new, empty playlist named [name] (trimmed). */
    @Throws(Throwable::class)
    suspend fun createPlaylist(name: String): MusicPlaylist = core.music.createPlaylist(name)

    @Throws(Throwable::class)
    suspend fun deletePlaylist(playlistId: String) = core.music.deletePlaylist(playlistId)

    @Throws(Throwable::class)
    suspend fun addTrackToPlaylist(playlistId: String, trackId: String) = core.music.addTrackToPlaylist(playlistId, trackId)

    @Throws(Throwable::class)
    suspend fun addAlbumToPlaylist(playlistId: String, albumId: String) = core.music.addAlbumToPlaylist(playlistId, albumId)

    /** Removes the track at [index] (0-based, as the playlist lists them). */
    @Throws(Throwable::class)
    suspend fun removeFromPlaylist(playlistId: String, index: Int) = core.music.removeFromPlaylist(playlistId, index)

    @Throws(Throwable::class)
    suspend fun favorites(): MusicFavorites = core.music.favorites()

    /** The server's play stats for [interval] (LIB-14): artists, releases and tracks, most played first. */
    @Throws(Throwable::class)
    suspend fun activity(interval: ActivityInterval): ActivityStats = core.music.activity(interval)

    @Throws(Throwable::class)
    suspend fun favoritesQueue(startIndex: Int): MusicQueue = core.music.favoritesQueue(startIndex)

    /** Loads the favorite track ETags (core.music.favoriteTrackEtags) if they haven't been. */
    @Throws(Throwable::class)
    suspend fun loadFavoriteTracks() = core.music.loadFavoriteTracks()

    @Throws(Throwable::class)
    suspend fun setTrackFavorite(etag: String, favorite: Boolean) =
        core.music.setTrackFavorite(etag, favorite)

    // ---- Podcasts ----

    /** Every podcast (A–Z), or only the subscribed ones. */
    @Throws(Throwable::class)
    suspend fun podcasts(subscribedOnly: Boolean): List<PodcastSeries> = core.podcasts.series(subscribedOnly)

    @Throws(Throwable::class)
    suspend fun podcastDetails(seriesId: String): PodcastDetails = core.podcasts.details(seriesId)

    @Throws(Throwable::class)
    suspend fun setSubscribed(seriesId: String, subscribed: Boolean) =
        core.podcasts.setSubscribed(seriesId, subscribed)

    /** [episodes] from [startIndex], resuming the first where it was left. */
    @Throws(Throwable::class)
    suspend fun episodesQueue(title: String, imageUri: String, episodes: List<PodcastEpisode>, startIndex: Int): MusicQueue =
        core.podcasts.episodesQueue(title, imageUri, episodes, startIndex)

    /** Where an episode stands, from its offset in `TakeoutProgress.offsets` (none: not started). */
    fun episodeProgress(offset: ApiOffset?): EpisodeProgress = TakeoutPodcastRepository.episodeProgress(offset)

    /** Marks the episode with GUID [eid] played (Complete) or not played. */
    @Throws(Throwable::class)
    suspend fun markPlayed(eid: String, played: Boolean) {
        val (offset, duration) = TakeoutPodcastRepository.playedMark(core.podcasts.offset(eid), played)
        core.progress.report(eid, offset * 1000L, duration * 1000L)
    }

    // ---- Linking another device (SIGN-11) ----

    /**
     * Approves another device's sign-in [code] with this account's [user], [password] and
     * [passcode] (empty when the account has none), on the server this app is signed in to:
     * true when it accepted them, false when it refused the code or the account. Throws when the
     * server can't be reached.
     */
    @Throws(Throwable::class)
    suspend fun link(code: String, user: String, password: String, passcode: String): Boolean =
        core.api.link(core.session.endpoint, code, user, password, passcode)

    // ---- Video ----

    /** Started-but-unfinished movies and episodes, most recently watched first. */
    @Throws(Throwable::class)
    suspend fun continueWatching(): List<VideoCard> = core.video.continueWatching(ProgressRules.AllTime)

    @Throws(Throwable::class)
    suspend fun videoRecentlyAdded(): List<VideoCard> = core.video.recentlyAdded()

    @Throws(Throwable::class)
    suspend fun videoNewReleases(): List<VideoCard> = core.video.newReleases()

    @Throws(Throwable::class)
    suspend fun recentShows(): List<VideoCard> = core.video.recentShows()

    /** Every movie, A–Z. */
    @Throws(Throwable::class)
    suspend fun movies(): List<VideoCard> = core.video.movies()

    /** Every TV series, A–Z. */
    @Throws(Throwable::class)
    suspend fun shows(): List<VideoCard> = core.video.shows()

    /** A movie ("m-"), series ("s-") or episode ("e-"). */
    @Throws(Throwable::class)
    suspend fun videoDetails(id: String): VideoDetails = core.video.details(id)

    @Throws(Throwable::class)
    suspend fun person(personId: String): PersonInfo = core.video.person(personId)

    @Throws(Throwable::class)
    suspend fun videoSearch(query: String): VideoSearchResults = core.video.search(query)

    @Throws(Throwable::class)
    suspend fun setVideoFavorite(path: String, favorite: Boolean) = core.video.setFavorite(path, favorite)

    /** Where to resume the video with [etag], in ms; 0 to start from the beginning. */
    @Throws(Throwable::class)
    suspend fun resumePositionMs(etag: String): Long = core.progress.resumePositionMs(etag)

    /** Saves watch progress (kept on the device until the server has it). */
    fun reportProgress(etag: String, positionMs: Long, durationMs: Long) =
        core.progress.report(etag, positionMs, durationMs)

    /** Forgets where [etag] was (VIDEO-12), so it leaves Continue Watching and starts over. */
    fun forgetProgress(etag: String) = core.progress.forget(etag)

    /** The live player's program, for keeping its place (LIVE-11). */
    private val liveWatch = LiveWatch(core.progress)

    /** A live program's media ([etag]) started playing from [positionMs] (LIVE-11). */
    fun liveWatchBegin(etag: String, positionMs: Long) = liveWatch.begin(etag, positionMs)

    /** Saves the live program's place if it's been watched long enough: on pause, sleep, each minute. */
    fun liveWatchSave(positionMs: Long, durationMs: Long) = liveWatch.save(positionMs, durationMs)

    /** Saves and forgets the live program: the next slot, another channel, the player closed. */
    fun liveWatchLeave(positionMs: Long, durationMs: Long) = liveWatch.leave(positionMs, durationMs)

    /** Starts [queue] in Recently Played; returns its entry id. */
    fun recordPlayed(queue: MusicQueue): String = core.history.record(queue)

    /** Where Recently Played entry [id] got to, so replaying it resumes there. */
    fun playedProgress(id: String, index: Int, positionMs: Long) =
        core.history.progress(id, index, positionMs)

    /** Recently Played, newest first. */
    fun recentlyPlayed(): List<PlayedQueue> = core.history.entries.value

    fun clearRecentlyPlayed() = core.history.clear()

    /** A song started on the live stream [station] (its ICY [title]): kept in Stream History (RADIO-5). */
    fun streamSongHeard(station: String, imageUri: String, title: String) =
        core.streamHistory.heard(station, imageUri, title)

    /** Clears Recently Played and Stream History on this device, as the phone's Clear does. */
    fun clearHistory() {
        core.history.clear()
        core.streamHistory.clear()
    }

    /** Decides listens for the player, reporting them per the Music settings. */
    fun listenSession(): ListenSession = ListenSession(core.listenReporter)

    /** Resends listens kept from earlier failures (offline, server down). */
    fun retryListens() = core.listenReporter.retry()

    /** Track Activity: report plays to the Takeout server. */
    var reportPlays: Boolean
        get() = core.settings.reportPlays.value
        set(value) = core.settings.setReportPlays(value)

    /** Playback Caching: keep what plays (the Mac keeps tracks played to their end). */
    var playbackCaching: Boolean
        get() = core.settings.playbackCaching.value
        set(value) = core.settings.setPlaybackCaching(value)

    // ---- Cache size (Playback Caching's purge, PLAN.md §4.11; MediaCache runs it) ----

    /** The cache size set: 0 for Auto, else bytes. */
    var cacheLimitBytes: Long
        get() = (core.settings.cacheLimit.value as? CacheLimit.Fixed)?.bytes ?: 0
        set(value) = core.settings.setCacheLimit(if (value > 0) CacheLimit.Fixed(value) else CacheLimit.Auto)

    /** The sizes to choose from: 0 for Auto, then bytes. */
    val cacheChoices: List<Long> get() = CachePolicy.Choices.map { (it as? CacheLimit.Fixed)?.bytes ?: 0 }

    /** What size [limitBytes] (0 Auto) comes to on a volume of [totalBytes]. */
    fun cacheLimitFor(limitBytes: Long, totalBytes: Long): Long =
        CachePolicy.limitBytes(if (limitBytes > 0) CacheLimit.Fixed(limitBytes) else CacheLimit.Auto, totalBytes)

    /** What to purge from [entries] (all the downloads) at the cache size set. */
    fun cachePlan(entries: List<CacheEntry>, totalBytes: Long, freeBytes: Long): CachePlan =
        CachePolicy.plan(entries, core.settings.cacheLimit.value, totalBytes, freeBytes)

    /** Room for a download of [needBytes] (a movie): cached entries to remove first, or not enough. */
    fun cacheRoom(entries: List<CacheEntry>, totalBytes: Long, freeBytes: Long, needBytes: Long): RoomPlan =
        CachePolicy.makeRoom(entries, totalBytes, freeBytes, needBytes)

    /**
     * Which of [episodes] (podcast GUIDs) and [videos] (ETags) were played to their end, by
     * the progress the server and this device have; empty when it can't be had.
     */
    @Throws(Throwable::class)
    suspend fun finishedEtags(episodes: List<String>, videos: List<String>): List<String> {
        if (episodes.isEmpty() && videos.isEmpty()) return emptyList()
        val latest = try {
            core.progress.latest()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return emptyList()
        }
        fun finished(etags: List<String>, endPercent: Int) =
            etags.filter { latest[it]?.let { o -> ProgressRules.isFinished(o, endPercent) } == true }
        return finished(episodes, ProgressRules.PodcastEndPercent) + finished(videos, ProgressRules.VideoEndPercent)
    }

    /** Submit listens to ListenBrainz (when an account is connected). */
    var submitListens: Boolean
        get() = core.settings.submitListens.value
        set(value) = core.settings.setSubmitListens(value)

    /** Repeat All kept for every queue played (Repeat One isn't kept). */
    var repeatAll: Boolean
        get() = core.settings.repeatAll.value
        set(value) = core.settings.setRepeatAll(value)

    /** System, Light or Dark. */
    var theme: ThemeMode
        get() = core.settings.theme.value
        set(value) = core.settings.setTheme(value)

    /** Checks [token] with ListenBrainz and keeps it (in the Keychain); null if it's refused. */
    @Throws(Throwable::class)
    suspend fun connectListenBrainz(token: String): ListenBrainzUser? = core.listenBrainz.connect(token)

    fun disconnectListenBrainz() = core.listenBrainz.disconnect()

    /** "Bearer <media token>" for a stream on the signed-in server, else null. */
    fun mediaAuthorization(url: String): String? = core.session.mediaAuthorization(url)

    val isSignedIn: Boolean get() = core.session.state.value.isLoggedIn

    // ---- Live (as Linux's guideReload, guideEnsure and tune calls) ----

    /**
     * The Live page's guide from now: starts over, fetching the window with now in it and the
     * next. Everything fetched so far, or null when the reload failed: not the guide from before,
     * which would look fetched (woken before the network, yesterday's stayed up 30 minutes), so the
     * page keeps what it shows and tries again.
     */
    @Throws(Throwable::class)
    suspend fun guideReload(): LiveGuideView? {
        val loader = core.guideLoader
        if (!loader.reload()) return null
        val now = loader.guide.value!!.now()
        loader.ensure(now, now + GuideLoader.Block)
        return loader.page()
    }

    /** Fetches the guide from [fromMs] to [untilMs] (epoch ms) where it isn't yet; all of it. */
    @Throws(Throwable::class)
    suspend fun guideEnsure(fromMs: Long, untilMs: Long): LiveGuideView? {
        val loader = core.guideLoader
        loader.ensure(Instant.fromEpochMilliseconds(fromMs), Instant.fromEpochMilliseconds(untilMs))
        return loader.page()
    }

    /** What the live player plays on [channel] now (the shared `tune`). */
    @Throws(Throwable::class)
    suspend fun tune(channel: String): LiveTune = core.liveGuide.get().tuneLive(channel)
}

/** What the Swift player does next on a live station. */
enum class LiveStep { AsIs, Seek, Jump, Behind }

/** A [LiveStep], with where to seek to for [LiveStep.Seek]. */
class LiveMove(val step: LiveStep, val positionMs: Long = 0)
