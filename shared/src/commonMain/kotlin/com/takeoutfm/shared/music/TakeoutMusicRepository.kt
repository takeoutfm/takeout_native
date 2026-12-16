package com.takeoutfm.shared.music

import com.takeoutfm.shared.api.TakeoutApi
import com.takeoutfm.shared.api.TakeoutUrls
import com.takeoutfm.shared.library.TakeoutLibrary
import com.takeoutfm.shared.model.ApiArtist
import com.takeoutfm.shared.model.ApiCompilationAlbum
import com.takeoutfm.shared.model.ApiPlaylist
import com.takeoutfm.shared.model.ApiRelease
import com.takeoutfm.shared.model.ApiRadioStation
import com.takeoutfm.shared.model.ApiStation
import com.takeoutfm.shared.api.HttpException
import com.takeoutfm.shared.model.ApiTrack
import com.takeoutfm.shared.model.ApiShow
import com.takeoutfm.shared.model.ApiSetlistSong
import kotlinx.datetime.LocalDate
import com.takeoutfm.shared.util.EditedState
import com.takeoutfm.shared.util.listFlow
import com.takeoutfm.shared.util.sortedByTitle
import io.ktor.http.encodeURLParameter
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable

/**
 * The server's music library for the music screens. Ids are "ar-<id>" (artists), "al-<id>"
 * (releases) and "t-<id>" (tracks); play requests return a [MusicQueue] from the server's spiff
 * playlists.
 */
class TakeoutMusicRepository(
    private val api: TakeoutApi,
    private val library: TakeoutLibrary,
    private val urls: TakeoutUrls,
    /** The device's clock (tests set it). */
    private val clock: Clock = Clock.System,
) {
    // ---- Home (shares /api/home with the video Home) ----

    fun recentlyAdded(): Flow<List<Album>> = listFlow {
        library.home().addedReleases.orEmpty().map { it.toAlbum() }
    }

    fun newReleases(): Flow<List<Album>> = listFlow {
        library.home().newReleases.orEmpty().map { it.toAlbum() }
    }

    // ---- Artists ----

    private val artistsLock = Mutex()
    private var artistsCache: Pair<Long, List<Artist>>? = null

    /** Every artist A–Z by sort name, kept for a few minutes (the list is large). */
    fun artists(): Flow<List<Artist>> = listFlow { loadArtists() }

    private suspend fun loadArtists(): List<Artist> = artistsLock.withLock {
        val cached = artistsCache
        val now = Clock.System.now().toEpochMilliseconds()
        if (cached != null && now - cached.first < ArtistsMaxAgeMs) {
            return@withLock cached.second
        }
        val list = api.artists().artists.orEmpty()
            .sortedByTitle { it.sortName.ifEmpty { it.name } }
            .map { it.toArtist() }
        artistsCache = now to list
        list
    }

    /**
     * Music Home's banner: the newest releases (else the recently added), each over its
     * artist's background (from the artist list, matched by name; one request, cached).
     */
    fun featured(): Flow<List<FeaturedAlbum>> = listFlow {
        val home = library.home()
        val releases = home.newReleases.orEmpty().ifEmpty { home.addedReleases.orEmpty() }
            .distinctBy { it.id }
            .take(FeaturedCount)
        val backgrounds = runCatching { loadArtists() }.getOrDefault(emptyList())
            .filter { it.backgroundUri.isNotEmpty() }
            .associate { it.name.lowercase() to it.backgroundUri }
        releases.map { r ->
            FeaturedAlbum(r.toAlbum(), backgrounds[r.artist.lowercase()].orEmpty())
        }
    }

    /** The artist's releases the library doesn't have, newest first (the server's Want List). */
    suspend fun wantList(artistId: String): List<WantedRelease> {
        val view = api.wantList(numericId(artistId, ArtistPrefix))
        return view.releases.orEmpty().map { r -> r.toWanted(view.artist.name.ifEmpty { r.artist }) }
            .sortedByDescending { it.year }
    }

    // ---- Setlists (setlist.fm, when the index has hasSetlists and the artist an ARID) ----

    /** A page of the artist's shows, newest first, or those matching [search]. */
    suspend fun setlists(artistId: String, page: Int = 1, search: SetlistSearch = SetlistSearch()): SetlistShows {
        val typed = SetlistSearch(search.city.trim(), search.venue.trim(), search.year.trim())
        val shows = findShows(artistId, page, typed)
        // setlist.fm matches a city's case exactly: "San diego" finds nothing, so a miss is
        // tried again with each word capitalized (not up front: "Rio de Janeiro" is right).
        val capitalized = typed.copy(city = capitalizeWords(typed.city), venue = capitalizeWords(typed.venue))
        if ((shows == null || shows.shows.isEmpty()) && capitalized != typed) {
            findShows(artistId, page, capitalized)?.let { return it }
        }
        return shows ?: throw HttpException(404)
    }

    /** A page of shows, or null when there are none (the server's 404). */
    private suspend fun findShows(artistId: String, page: Int, search: SetlistSearch): SetlistShows? {
        val view = try {
            api.setlists(
                numericId(artistId, ArtistPrefix),
                page,
                mapOf("city" to search.city, "venue" to search.venue, "year" to search.year),
            )
        } catch (e: HttpException) {
            if (e.code == 404) return null
            throw e
        }
        return SetlistShows(
            shows = view.shows.orEmpty().map { it.toShow() },
            page = view.page,
            pages = view.pages.coerceAtLeast(1),
            total = view.total,
            url = view.url,
        )
    }

    /** A show's songs, by setlist.fm's id ([SetlistShow.id]). */
    suspend fun setlist(setlistId: String): SetlistDetails {
        val view = api.setlist(setlistId)
        val inLibrary = view.artist.id != 0
        return SetlistDetails(
            show = view.show.toShow(),
            artistId = if (inLibrary) "$ArtistPrefix${view.artist.id}" else "",
            artistName = view.artist.name.ifEmpty { view.show.artistName },
            imageUri = urls.absolute(view.image),
            backgroundUri = urls.absolute(view.background),
            info = view.info,
            songs = view.songs.orEmpty().toSongs(),
        )
    }

    /** The typical setlist of the artist's current tour, or null without recent shows. */
    suspend fun tourSetlist(artistId: String): TourSetlist? {
        val view = try {
            api.tourSetlist(numericId(artistId, ArtistPrefix))
        } catch (e: HttpException) {
            if (e.code == 404) return null else throw e
        }
        val first = showDate(view.first)
        val last = showDate(view.last)
        return TourSetlist(
            artistId = artistId,
            artistName = view.artist.name,
            tour = view.tour,
            shows = view.shows,
            datesText = listOf(first, last).filter { it.isNotEmpty() }.distinct().joinToString(" – "),
            url = view.url,
            imageUri = urls.absolute(view.image),
            backgroundUri = urls.absolute(view.background),
            songs = view.songs.orEmpty().toSongs(),
            total = view.total,
            matched = view.matched,
        )
    }

    /** A show's songs that are in the library, in order, from the [startIndex]th. */
    suspend fun setlistQueue(setlistId: String, startIndex: Int = 0): MusicQueue =
        api.playlist("/api/setlists/${setlistId.encodeURLParameter()}/playlist")
            .toQueue(urls::absolute)
            .startingAt(startIndex)

    /** The artist's tour setlist's songs that are in the library, from the [startIndex]th. */
    suspend fun tourQueue(artistId: String, startIndex: Int = 0): MusicQueue =
        api.playlist("/api/artists/${numericId(artistId, ArtistPrefix)}/tour/playlist")
            .toQueue(urls::absolute)
            .startingAt(startIndex)

    suspend fun artistDetails(artistId: String): ArtistDetails = coroutineScope {
        val id = numericId(artistId, ArtistPrefix)
        val popular = async { api.artistPopular(id).popular.orEmpty() }
        val view = api.artist(id)
        val releases = view.releases.orEmpty().sortedByDescending { it.date }
        ArtistDetails(
            artist = view.artist.toArtist().copy(
                imageUri = urls.absolute(view.image.ifEmpty { view.artist.image })
            ),
            backgroundUri = urls.absolute(view.background.ifEmpty { view.artist.background }),
            albums = releases.filter { it.isStudioAlbum() }.map { it.toAlbum() },
            singles = releases.filter { it.isSingleOrEp() }.map { it.toAlbum() },
            otherReleases = releases
                .filter { !it.isStudioAlbum() && !it.isSingleOrEp() }
                .map { it.toAlbum() },
            popular = popular.await().map { it.toTrack() },
            similar = view.similar.orEmpty().map { it.toArtist() },
            isFavorite = view.isFavorite,
        ).also { details ->
            val arid = details.artist.arid
            if (arid.isNotEmpty()) {
                _favoriteArtistIds.update { if (details.isFavorite) it + arid else it - arid }
            }
        }
    }

    // ---- Albums ----

    suspend fun albumDetails(albumId: String): AlbumDetails {
        val view = api.release(numericId(albumId, AlbumPrefix))
        val album = view.release.toAlbum()
        val discTitles = view.tracks.orEmpty().groupBy { it.discNum }.mapValues { (_, t) -> t.first().mediaTitle.orEmpty() }
        return AlbumDetails(
            album = album.copy(coverUri = urls.absolute(view.image).ifEmpty { album.coverUri }),
            artistId = "$ArtistPrefix${view.artist.id}",
            backgroundUri = urls.absolute(view.background),
            tracks = view.tracks.orEmpty()
                .sortedWith(compareBy({ it.discNum }, { it.trackNum }))
                .map { it.toTrack() },
            discCount = view.release.discCount,
            similar = view.similar.orEmpty().map { it.toAlbum() },
            albums = view.albums.orEmpty().filter { it.discCount > 0 }.map {
                val r = it.release
                CompilationAlbum(
                    disc = it.disc,
                    discCount = it.discCount,
                    album = r.toAlbum().copy(
                        artist = album.artist,
                        // As the web does: the release's own front cover, else the compilation's.
                        coverUri = it.ownCover().ifEmpty { urls.absolute(view.image).ifEmpty { album.coverUri } },
                    ),
                    namedDiscs = (it.disc until it.disc + it.discCount).filter { d ->
                        d in discTitles && CompilationAlbum.namesAlbum(discTitles.getValue(d), r.name)
                    },
                )
            },
        )
    }

    // ---- Favorites ----

    private val _favoriteTrackEtags = MutableStateFlow<Set<String>>(emptySet())

    /** ETags of the user's favorite tracks, as last loaded or changed here (for ♥ buttons). */
    val favoriteTrackEtags: StateFlow<Set<String>> = _favoriteTrackEtags.asStateFlow()

    private val _favoriteArtistIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * MusicBrainz ids ([Artist.arid]) of the user's favorite artists, as last loaded ([favorites],
     * [artistDetails]) or changed here ([setArtistFavorite]): the artist page's ♥ and the
     * Favorites page follow it (decision 017).
     */
    val favoriteArtistIds: StateFlow<Set<String>> = _favoriteArtistIds.asStateFlow()

    /** Favorite artists (A–Z) and tracks (as the server orders them, which Play all follows). */
    suspend fun favorites(): MusicFavorites {
        val view = api.favorites()
        val tracks = view.tracks.orEmpty().map { it.toTrack() }
        _favoriteTrackEtags.value = tracks.map { it.etag }.filter { it.isNotEmpty() }.toSet()
        _favoriteArtistIds.value = view.artists.orEmpty().map { it.arid }.filter { it.isNotEmpty() }.toSet()
        return MusicFavorites(
            artists = view.artists.orEmpty()
                .sortedByTitle { it.sortName.ifEmpty { it.name } }
                .map { it.toArtist() },
            tracks = tracks,
        )
    }

    /** Loads the favorite track ETags if they haven't been yet. */
    suspend fun loadFavoriteTracks() {
        if (_favoriteTrackEtags.value.isEmpty()) runCatching { favorites() }
    }

    /** Updates [favoriteArtistIds] right away; reverted if the server refuses. */
    suspend fun setArtistFavorite(arid: String, favorite: Boolean) {
        val before = _favoriteArtistIds.value
        _favoriteArtistIds.value = if (favorite) before + arid else before - arid
        try {
            api.setFavorite("artists/$arid", favorite)
        } catch (e: Exception) {
            _favoriteArtistIds.value = before
            throw e
        }
    }

    /** Updates [favoriteTrackEtags] right away; reverted if the server refuses. */
    suspend fun setTrackFavorite(etag: String, favorite: Boolean) {
        val before = _favoriteTrackEtags.value
        _favoriteTrackEtags.value = if (favorite) before + etag else before - etag
        try {
            api.setFavorite("tracks/$etag", favorite)
        } catch (e: Exception) {
            _favoriteTrackEtags.value = before
            throw e
        }
    }

    // ---- Radio and playlists ----

    /** The stations by kind: live stations, then streams, each in the server's order. */
    suspend fun radio(): List<StationGroup> {
        val view = api.radio()
        return listOf(
            StationKind.Live to view.live,
            StationKind.Stream to view.stream,
        ).mapNotNull { (kind, stations) ->
            stations.orEmpty().takeIf { it.isNotEmpty() }?.let { list ->
                StationGroup(kind, list.map { it.toStation() })
            }
        }
    }

    private val radioNowLock = Mutex()

    /** Every live station's schedule as last fetched for [radioNow], kept until it runs out. */
    private var keptRadio: KeptRadio? = null

    private class KeptRadio(
        val schedules: List<RadioSchedule>,
        val skewMs: Long,
        /** Server time when the first station's fetched tracks run out. */
        val untilMs: Long,
    )

    /**
     * What's on each live station now. One schedule request covers every station for the next
     * half hour (the server's default), so what's on as tracks end comes from the one kept, and
     * it's fetched again only as that runs out: the Radio screen asks at every station's track
     * change, every 20 to 60 seconds with several stations.
     */
    suspend fun radioNow(): RadioNow = radioNowLock.withLock {
        val now = clock.now().toEpochMilliseconds()
        val kept = keptRadio?.takeIf { now + it.skewMs < it.untilMs - RadioRefetchBeforeMs }
            ?: fetchRadio(now).also { keptRadio = it }
        val serverNow = now + kept.skewMs
        val on = kept.schedules.mapNotNull { it.onNow(serverNow) }.associateBy { it.stationId }
        val firstEnd = on.values.minOfOrNull { it.track.endMs }
        RadioNow(on, if (firstEnd == null) 0 else firstEnd - kept.skewMs)
    }

    private suspend fun fetchRadio(received: Long): KeptRadio {
        val view = api.radioSchedule()
        val serverNow = if (view.time > 0) view.time else received
        val skew = serverNow - received
        val schedules = view.stations.orEmpty().map { it.toSchedule(skew) }
        val until = schedules.mapNotNull { it.tracks.lastOrNull()?.endMs }.minOrNull() ?: serverNow
        return KeptRadio(schedules, skew, until)
    }

    /**
     * Live station [stationId]'s schedule from [start] (default now) for [window]; null when
     * it's a stream (or off the air), which the server doesn't schedule.
     */
    suspend fun stationSchedule(
        stationId: String,
        start: Instant? = null,
        window: Duration = LiveWindow,
    ): RadioSchedule? {
        val received = Clock.System.now()
        val view = try {
            api.radioSchedule(
                numericId(stationId, StationPrefix),
                start,
                (start ?: received).plus(window),
            )
        } catch (e: HttpException) {
            if (e.code == 404) return null
            throw e
        }
        val serverNow = if (view.time > 0) view.time else received.toEpochMilliseconds()
        return view.stations.orEmpty().firstOrNull()?.toSchedule(serverNow - received.toEpochMilliseconds())
    }

    /**
     * Live station [stationId]'s page: the station, its schedule from now for [window] and the
     * shows coming up in the next day. Null when it's a stream or off the air.
     */
    suspend fun stationPage(stationId: String, window: Duration = StationPageWindow): StationPage? = coroutineScope {
        val station = async { radio().flatMap { it.stations }.firstOrNull { it.id == stationId } }
        val shows = async {
            try {
                api.radioShows(numericId(stationId, StationPrefix)).shows.orEmpty().map {
                    ShowAiring(it.name, urls.absolute(it.image), it.description, it.start.toEpochMilliseconds(), it.end.toEpochMilliseconds())
                }
            } catch (e: HttpException) {
                if (e.code == 404) null else throw e // a server before 0.32.2
            }
        }
        val schedule = stationSchedule(stationId, window = window) ?: return@coroutineScope null
        val now = Clock.System.now().toEpochMilliseconds() + schedule.skewMs
        StationPage(
            station = station.await() ?: Station(stationId, schedule.name, "", schedule.imageUri, live = true),
            schedule = schedule,
            comingUp = (shows.await() ?: showAirings(schedule.tracks, schedule.shows)).filter { it.endMs > now },
        )
    }

    /**
     * More of live station [stationId]'s schedule for its page: the [window] from [afterMs]
     * (server time, the last track's end) on; null when it's gone off the air.
     */
    suspend fun stationMore(stationId: String, afterMs: Long, window: Duration = StationPageWindow): RadioSchedule? =
        stationSchedule(stationId, Instant.fromEpochMilliseconds(afterMs), window)
            ?.let { s -> s.copy(tracks = s.tracks.filter { it.startMs >= afterMs }) }

    /**
     * What tuning in to live station [stationId] plays: the track on now from where it is, then
     * the next ones for [window]; null when it's a stream or nothing is on.
     */
    suspend fun liveQueue(stationId: String, window: Duration = LiveWindow): MusicQueue? {
        val schedule = stationSchedule(stationId, window = window) ?: return null
        val now = Clock.System.now().toEpochMilliseconds() + schedule.skewMs
        return schedule.toQueue(now)
    }

    /**
     * The live station's tracks after [queued]'s last one, to add to the queue (empty when it
     * has none): the schedule from now for [window], so the queue holds about that much ahead;
     * or from that track's end when it's already over (behind live), so the queue has no gap.
     */
    suspend fun liveMore(queued: List<QueueItem>, window: Duration = LiveWindow): List<QueueItem> {
        val last = queued.lastOrNull { it.live != null }?.live ?: return emptyList()
        val now = Clock.System.now().toEpochMilliseconds() + last.skewMs
        val start = if (last.endMs <= now) Instant.fromEpochMilliseconds(last.endMs) else null
        val schedule = stationSchedule(last.stationId, start, window)
            ?: return emptyList()
        return LiveRadio.after(queued, schedule.tracks.map(schedule::queueItem))
    }

    private val playlistsState = EditedState<List<MusicPlaylist>?>(null)

    /**
     * The user's playlists A–Z as last loaded ([playlists]), kept up to date by every edit made
     * through this repository: pages that show them observe this rather than reloading after an
     * edit, wherever it was made. Null until first loaded.
     */
    val currentPlaylists: StateFlow<List<MusicPlaylist>?> = playlistsState.flow

    /** Loads the user's playlists A–Z, and makes them [currentPlaylists] (unless an edit overlapped). */
    suspend fun playlists(): List<MusicPlaylist> = playlistsState.load(
        fetch = {
            api.playlists().playlists.orEmpty()
                .map { MusicPlaylist("$PlaylistPrefix${it.id}", it.name, it.trackCount) }
                .sortedPlaylists()
        },
        toState = { it },
    )

    private fun List<MusicPlaylist>.sortedPlaylists() = sortedByTitle { it.name }

    // ---- Activity ----

    /** Play counts for [interval], from the user's Takeout activity. */
    suspend fun activity(interval: ActivityInterval): ActivityStats {
        val view = api.trackStats(interval.api)
        return ActivityStats(
            artists = view.artists.orEmpty().map { Counted(it.artist.toArtist(), it.count) },
            albums = view.releases.orEmpty().map { Counted(it.release.toAlbum(), it.count) },
            tracks = view.tracks.orEmpty().map { Counted(it.track.toTrack(), it.count) },
        )
    }

    /** The user's listening history on Takeout (every device), newest first. */
    suspend fun recentTracks(): List<Track> =
        api.recentTracks().tracks.orEmpty().map { it.track.toTrack() }

    /** [tracks] as a queue (those with a known stream), starting at [startIndex]. */
    fun tracksQueue(title: String, tracks: List<Track>, startIndex: Int = 0): MusicQueue {
        val playable = tracks.filter { it.location.isNotEmpty() }
        val start = tracks.getOrNull(startIndex)?.let { playable.indexOf(it) }?.coerceAtLeast(0) ?: 0
        return MusicQueue(
            title = title,
            creator = "",
            imageUri = "",
            items = playable.map {
                QueueItem(it.title, it.artist, it.album, it.coverUri, uri = it.location, etag = it.etag)
            },
            startIndex = start,
        )
    }

    // ---- Search ----

    /**
     * Artists, releases, tracks and stations matching [query], which is passed to the server
     * as typed so its query syntax works ("artist:name", "guitar:person", plain words).
     */
    suspend fun search(query: String): MusicSearchResults {
        if (query.isBlank()) return MusicSearchResults()
        val view = api.search(query.trim())
        return MusicSearchResults(
            artists = view.artists.orEmpty().map { it.toArtist() },
            albums = view.releases.orEmpty().map { it.toAlbum() },
            tracks = view.tracks.orEmpty().map { it.toTrack() },
            stations = view.stations.orEmpty().map { it.toStation() },
        )
    }

    // ---- Play queues ----

    // ---- Playlist editing ----

    // Each edit updates [currentPlaylists] once the server has made it.

    suspend fun createPlaylist(name: String): MusicPlaylist = playlistsState.edit {
        val created = api.createPlaylist(name.trim()).let { MusicPlaylist("$PlaylistPrefix${it.id}", it.name, it.trackCount) }
        playlistsState.update { list -> list?.let { (it + created).sortedPlaylists() } }
        created
    }

    suspend fun addTrackToPlaylist(playlistId: String, trackId: String) = playlistsState.edit {
        api.addToPlaylist(numericId(playlistId, PlaylistPrefix), "/music/tracks/${numericId(trackId, TrackPrefix)}")
        changeTrackCount(playlistId) { it + 1 }
    }

    /** The album's tracks: how many only the server knows, so the playlists load again. */
    suspend fun addAlbumToPlaylist(playlistId: String, albumId: String) = playlistsState.edit {
        api.addToPlaylist(numericId(playlistId, PlaylistPrefix), "/music/releases/${numericId(albumId, AlbumPrefix)}/tracks")
        if (playlistsState.value != null) runCatching { playlists() }
        Unit
    }

    suspend fun removeFromPlaylist(playlistId: String, index: Int) = playlistsState.edit {
        api.removeFromPlaylist(numericId(playlistId, PlaylistPrefix), index)
        changeTrackCount(playlistId) { maxOf(0, it - 1) }
    }

    suspend fun deletePlaylist(playlistId: String) = playlistsState.edit {
        api.deletePlaylist(numericId(playlistId, PlaylistPrefix))
        playlistsState.update { list -> list?.filter { it.id != playlistId } }
    }

    private fun changeTrackCount(playlistId: String, change: (Int) -> Int) =
        playlistsState.update { list ->
            list?.map { if (it.id == playlistId) it.copy(trackCount = change(it.trackCount)) else it }
        }

    /** What a server search ref (see [TakeoutApi.resolveRef]) plays, titled [title]. */
    suspend fun refQueue(ref: String, title: String): MusicQueue =
        api.resolveRef(ref, title).toQueue(urls::absolute)

    /** This track first; the server follows it with similar tracks (a radio from it). */
    suspend fun trackQueue(trackId: String): MusicQueue =
        api.playlist("/api/tracks/${numericId(trackId, TrackPrefix)}/playlist").toQueue(urls::absolute)

    /** The album's tracks, starting at [startIndex]. */
    suspend fun albumQueue(albumId: String, startIndex: Int = 0): MusicQueue =
        api.playlist("/api/releases/${numericId(albumId, AlbumPrefix)}/playlist")
            .toQueue(urls::absolute)
            .startingAt(startIndex)

    /**
     * Some of an album's discs, [firstDisc] to [lastDisc], starting at their [startIndex]th track:
     * one album within a compilation, or one disc (LIB-18). Titled [title] when given, else by
     * the compilation album those discs are, else as the whole album. The album's playlist gives
     * the queue items (with their images); its release view says which are on those discs.
     */
    suspend fun discsQueue(albumId: String, firstDisc: Int, lastDisc: Int = firstDisc, startIndex: Int = 0, title: String = ""): MusicQueue =
        coroutineScope {
            val view = async { api.release(numericId(albumId, AlbumPrefix)) }
            val queue = albumQueue(albumId)
            val release = view.await()
            val etags = release.tracks.orEmpty()
                .filter { it.discNum in firstDisc..lastDisc }
                .mapTo(HashSet()) { it.etag }
            // The compilation album these discs are (or are part of: one of its discs): its
            // own cover, not the compilation's, on each track as on the album's tile.
            val album = release.albums.orEmpty()
                .firstOrNull { firstDisc >= it.disc && lastDisc <= it.disc + it.discCount - 1 }
            val cover = album?.ownCover().orEmpty()
            val items = queue.items.filter { it.etag in etags }
                .map { if (cover.isEmpty()) it else it.copy(imageUri = cover) }
            queue.copy(
                title = title.ifEmpty {
                    album?.takeIf { it.disc == firstDisc && it.disc + it.discCount - 1 == lastDisc }
                        ?.release?.name ?: queue.title
                },
                imageUri = cover.ifEmpty { queue.imageUri },
                items = items,
                startIndex = startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0)),
                startPositionMs = 0,
                location = "",
            )
        }

    /**
     * A station: a live one tuned in ([liveQueue], the next [window] of it), else its stream.
     * A live station with nothing on plays its playlist, the schedule as plain tracks.
     */
    suspend fun stationQueue(stationId: String, startIndex: Int = 0, window: Duration = LiveWindow): MusicQueue =
        liveQueue(stationId, window)
            ?: api.playlist("/api/radio/${numericId(stationId, StationPrefix)}/playlist")
                .toQueue(urls::absolute)
                .startingAt(startIndex)

    /** What replaying Recently Played [entry] plays: a live station tunes in again. */
    suspend fun replayQueue(entry: PlayedQueue): MusicQueue =
        entry.liveStationId?.let { liveQueue(it) } ?: entry.toQueue()

    suspend fun playlistQueue(playlistId: String, startIndex: Int = 0): MusicQueue =
        api.playlist("/api/playlists/${numericId(playlistId, PlaylistPrefix)}/playlist")
            .toQueue(urls::absolute)
            .startingAt(startIndex)

    // ---- Playlist covers ----

    private val coversLock = Mutex()
    private val keptCovers = mutableMapOf<String, Pair<Int, List<String>>>()

    /**
     * Up to four different album covers from playlist [playlistId], for its mosaic (four in a
     * square, else the first alone). Kept while the app runs and fetched again when its
     * [trackCount] changes, so a grid of playlists doesn't load each one on every visit.
     */
    suspend fun playlistCovers(playlistId: String, trackCount: Int): List<String> {
        if (trackCount <= 0) return emptyList()
        coversLock.withLock {
            keptCovers[playlistId]?.takeIf { it.first == trackCount }?.let { return it.second }
        }
        return keepCovers(playlistId, playlistQueue(playlistId))
    }

    /** Keeps the covers of [queue], playlist [playlistId] as its page loaded it, and returns them. */
    suspend fun keepCovers(playlistId: String, queue: MusicQueue): List<String> {
        val covers = coversOf(queue)
        coversLock.withLock { keptCovers[playlistId] = queue.items.size to covers }
        return covers
    }

    /** All favorite tracks. */
    suspend fun favoritesQueue(startIndex: Int = 0): MusicQueue =
        api.playlist("/api/favorite/tracks/playlist")
            .toQueue(urls::absolute)
            .startingAt(startIndex)

    /** One of the server's per-artist mixes, starting at [startIndex]. */
    suspend fun artistQueue(artistId: String, mix: ArtistMix, startIndex: Int = 0): MusicQueue =
        api.playlist("/api/artists/${numericId(artistId, ArtistPrefix)}/${mix.resource}/playlist")
            .toQueue(urls::absolute)
            .startingAt(startIndex)

    // ---- Mapping ----

    private fun ApiArtist.toArtist() = Artist(
        // Activity counts compilation tracks for their own artists, who may not be in the
        // library: those come with a name only (ID 0).
        id = if (id == 0) "" else "$ArtistPrefix$id",
        name = name,
        imageUri = urls.absolute(image),
        genre = genre,
        arid = arid,
        backgroundUri = urls.absolute(background),
        sortName = sortName,
    )

    /** A compilation album's own cover (its release's, not its group's), or "" when it has none. */
    private fun ApiCompilationAlbum.ownCover(): String = with(release) {
        if (artwork && (frontArtwork || otherArtwork.isNotEmpty())) {
            urls.releaseCover(reid, rgid, artwork, frontArtwork, otherArtwork, false)
        } else {
            ""
        }
    }

    private fun ApiRelease.toAlbum() = Album(
        id = "$AlbumPrefix$id",
        name = name,
        artist = artist,
        year = year(date.ifEmpty { releaseDate }),
        coverUri = urls.releaseCover(reid, rgid, artwork, frontArtwork, otherArtwork, groupArtwork),
        type = type,
        compilation = secondaryType == "Compilation" && discCount > 1,
    )

    private fun ApiRelease.toWanted(artistName: String) = WantedRelease(
        name = if (disambiguation.isEmpty()) name else "$name ($disambiguation)",
        artist = artistName,
        year = year(date.ifEmpty { releaseDate }),
        type = type,
        country = country,
        coverUri = urls.releaseCover(reid, rgid, artwork, frontArtwork, otherArtwork, groupArtwork),
        amazonUri = if (asin.isEmpty()) "" else "https://www.amazon.com/dp/$asin",
        camelUri = if (asin.isEmpty()) "" else "https://camelcamelcamel.com/product/$asin",
        musicBrainzUri = if (rgid.isEmpty()) "" else "https://musicbrainz.org/release-group/$rgid",
        searchUri = "https://www.google.com/search?q=" + "$name by $artistName".encodeURLParameter(),
    )

    private fun ApiShow.toShow() = SetlistShow(
        id = id,
        artistName = artistName,
        date = isoDate(date),
        dateText = showDate(date),
        dayText = showDate(date, weekday = true),
        tour = tour,
        venue = venue,
        place = listOf(city, state, country).filter { it.isNotEmpty() }.joinToString(", "),
        url = url,
        songs = songs,
        matched = matched,
    )

    /** Songs with their tracks; each song's queueIndex counts the tracks the server plays. */
    private fun List<ApiSetlistSong>.toSongs(): List<SetlistSong> {
        var next = 0
        return map { s ->
            val tracks = if (s.tape) emptyList() else s.tracks.orEmpty().map { it.toTrack() }
            SetlistSong(
                num = s.num,
                name = s.name,
                info = s.info,
                tape = s.tape,
                cover = s.cover,
                encore = s.encore,
                plays = s.plays,
                tracks = tracks,
                queueIndex = if (tracks.isEmpty()) -1 else next,
            ).also { next += tracks.size }
        }
    }

    private fun ApiTrack.toTrack() = Track(
        id = "$TrackPrefix$id",
        title = title,
        artist = trackArtist.ifEmpty { artist },
        album = releaseTitle.ifEmpty { release },
        trackNum = trackNum,
        discNum = discNum,
        coverUri = urls.releaseCover(reid, rgid, artwork, frontArtwork, otherArtwork, groupArtwork),
        discTitle = mediaTitle,
        etag = etag,
        location = if (uuid.isEmpty()) "" else urls.absolute("/api/tracks/$uuid/location"),
    )

    private fun ApiStation.toStation() = Station(
        id = "$StationPrefix$id",
        name = name,
        description = description,
        imageUri = urls.absolute(image),
        live = type == "live",
    )

    private fun ApiRadioStation.toSchedule(skewMs: Long) = RadioSchedule(
        stationId = "$StationPrefix$id",
        name = name,
        imageUri = urls.absolute(image),
        tracks = tracks.orEmpty().filter { it.location.isNotEmpty() }.map {
            RadioTrack(
                startMs = it.start.toEpochMilliseconds(),
                endMs = it.end.toEpochMilliseconds(),
                title = it.title,
                artist = it.artist,
                album = it.release,
                imageUri = urls.absolute(it.image),
                uri = urls.absolute(it.location),
                etag = it.etag,
                trackId = "$TrackPrefix${it.id}",
                show = it.show,
                backgroundUri = urls.absolute(it.background),
            )
        },
        shows = shows.orEmpty().map { RadioShow(it.name, urls.absolute(it.image), it.description) },
        skewMs = skewMs,
    )

    companion object {
        /** How long before a kept schedule runs out [radioNow] fetches it again. */
        const val RadioRefetchBeforeMs = 60_000L

        /** "san diego" → "San Diego", "winston-salem" → "Winston-Salem"; other letters as typed. */
        fun capitalizeWords(text: String): String = buildString {
            text.forEachIndexed { i, c ->
                append(if (i == 0 || text[i - 1] == ' ' || text[i - 1] == '-') c.uppercaseChar() else c)
            }
        }

        /** The first four different covers in [queue] (fewer when it has fewer). */
        fun coversOf(queue: MusicQueue): List<String> =
            queue.items.map { it.imageUri }.filter { it.isNotEmpty() }.distinct().take(4)

        const val ArtistPrefix = "ar-"
        const val AlbumPrefix = "al-"
        const val TrackPrefix = "t-"
        const val StationPrefix = "st-"
        const val PlaylistPrefix = "pl-"
        private const val ArtistsMaxAgeMs = 5 * 60_000L

        /** How much of a live station is queued at a time (RADIO.md: about 6–8 tracks). */
        val LiveWindow: Duration = 30.minutes

        /**
         * For devices that may lose the network (a watch, a phone in the car with Android
         * Auto), so the station plays on between fetches.
         */
        val LiveWindowAway: Duration = 60.minutes

        /** How much of a station's schedule its page loads at a time. */
        val StationPageWindow: Duration = 3.hours
        private const val FeaturedCount = 8

        fun numericId(id: String, prefix: String): Int =
            id.removePrefix(prefix).toIntOrNull()
                ?: throw IllegalArgumentException("Not a $prefix id: $id")

        /** "2024-08-17T00:00:00Z" -> "2024-08-17"; unknown ("0001-…") -> "". */
        fun isoDate(date: String): String =
            date.take(10).takeIf { runCatching { LocalDate.parse(it) }.isSuccess && !it.startsWith("0001") }
                .orEmpty()

        private val MonthNames = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
        private val DayNames = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")

        /** A show's date as the web UI has it: "Aug 17, 2024" ([weekday]: "Sat, Aug 17, 2024"), or "". */
        fun showDate(date: String, weekday: Boolean = false): String {
            val iso = isoDate(date).ifEmpty { return "" }
            val d = LocalDate.parse(iso)
            val text = "${MonthNames[d.monthNumber - 1]} ${d.dayOfMonth}, ${d.year}"
            return if (weekday) "${DayNames[d.dayOfWeek.ordinal]}, $text" else text
        }

        /** "1969-10-24T00:00:00Z" -> "1969"; MusicBrainz's "0001-…" (unknown) -> "". */
        fun year(date: String): String =
            date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) && it != "0001" }
                .orEmpty()

        private fun ApiRelease.isStudioAlbum() =
            type.equals("Album", ignoreCase = true) && secondaryType.isEmpty()

        private fun ApiRelease.isSingleOrEp() =
            type.equals("Single", ignoreCase = true) || type.equals("EP", ignoreCase = true)

        /** The queue starting at [index], kept within its items. */
        fun MusicQueue.startingAt(index: Int): MusicQueue =
            copy(startIndex = index.coerceIn(0, items.lastIndex.coerceAtLeast(0)))

        /**
         * A spiff playlist as a queue; entries without a location are dropped. An entry's first
         * location plays, the rest are its fallbacks (a stream's other sources).
         */
        fun ApiPlaylist.toQueue(absolute: (String) -> String): MusicQueue {
            val items = playlist.tracks.orEmpty().mapNotNull { entry ->
                val locations = entry.location.orEmpty().filter { it.isNotEmpty() }
                val location = locations.firstOrNull() ?: return@mapNotNull null
                QueueItem(
                    title = entry.title,
                    artist = entry.creator,
                    album = entry.album,
                    imageUri = absolute(entry.image),
                    backgroundUri = absolute(entry.background),
                    uri = absolute(location),
                    etag = entry.identifier?.firstOrNull().orEmpty(),
                    fallbackUris = locations.drop(1).map(absolute),
                )
            }
            return MusicQueue(
                title = playlist.title,
                creator = playlist.creator,
                imageUri = absolute(playlist.image),
                items = items,
                location = playlist.location,
            ).startingAt(index)
        }
    }
}

/** The server's per-artist playlists (`/api/artists/{id}/{resource}/playlist`). */
@Serializable
enum class ArtistMix(val resource: String) {
    /** All of the artist's tracks, shuffled. */
    Shuffle("shuffle"),
    Popular("popular"),
    /** Tracks by the artist and similar artists. */
    Radio("radio"),
}
