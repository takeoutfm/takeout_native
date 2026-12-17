package com.takeoutfm.shared.api

import com.takeoutfm.shared.model.ApiAccessCode
import com.takeoutfm.shared.model.ApiActivityEvents
import com.takeoutfm.shared.model.ApiArtistView
import com.takeoutfm.shared.model.ApiWantListView
import com.takeoutfm.shared.model.ApiSetlist
import com.takeoutfm.shared.model.ApiSetlists
import com.takeoutfm.shared.model.ApiTourSetlist
import com.takeoutfm.shared.model.ApiCodeCheck
import com.takeoutfm.shared.model.ApiArtistsView
import com.takeoutfm.shared.model.ApiFavoriteView
import com.takeoutfm.shared.model.ApiGenreView
import com.takeoutfm.shared.model.ApiGuideView
import com.takeoutfm.shared.model.ApiHomeView
import com.takeoutfm.shared.model.ApiIndexView
import com.takeoutfm.shared.model.ApiLink
import com.takeoutfm.shared.model.ApiLogin
import com.takeoutfm.shared.model.ApiMe
import com.takeoutfm.shared.model.ApiMovieView
import com.takeoutfm.shared.model.ApiMoviesView
import com.takeoutfm.shared.model.ApiOffsets
import com.takeoutfm.shared.model.ApiPlaylist
import com.takeoutfm.shared.model.ApiPlaylistSummary
import com.takeoutfm.shared.model.ApiPlaylistsView
import com.takeoutfm.shared.model.ApiPodcastEpisodeView
import com.takeoutfm.shared.model.ApiPodcastSeriesView
import com.takeoutfm.shared.model.ApiPodcastsView
import com.takeoutfm.shared.model.ApiPopularView
import com.takeoutfm.shared.model.ApiProfileView
import com.takeoutfm.shared.model.ApiRadioSchedule
import com.takeoutfm.shared.model.ApiRadioShows
import com.takeoutfm.shared.model.ApiRadioView
import com.takeoutfm.shared.model.ApiRefreshTokens
import com.takeoutfm.shared.model.ApiReleaseView
import com.takeoutfm.shared.model.ApiSearchView
import com.takeoutfm.shared.model.ApiTokens
import com.takeoutfm.shared.model.ApiTrackHistoryView
import com.takeoutfm.shared.model.ApiTrackStatsView
import com.takeoutfm.shared.model.ApiTvEpisodeView
import com.takeoutfm.shared.model.ApiTvListView
import com.takeoutfm.shared.model.ApiTvSeriesView
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLParameter
import io.ktor.http.isSuccess
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.Instant
import kotlinx.io.IOException
import kotlinx.serialization.KSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A Takeout server response other than 2xx. */
class HttpException(val code: Int) : IOException("HTTP $code")

/** The platform's HTTP engine (OkHttp on Android, Darwin on Apple). */
internal expect fun httpEngine(): HttpClientEngineFactory<*>

/**
 * Thin client for the Takeout server API. Auth: bearer access token, refreshed on 401.
 * [userAgent] names the app, e.g. "TakeoutFM-TV/1.0 (takeoutfm.com; Android 14)".
 */
class TakeoutApi internal constructor(
    private val session: TakeoutSession,
    private val userAgent: String,
    engine: HttpClientEngine,
) {
    constructor(session: TakeoutSession, userAgent: String) :
        this(session, userAgent, httpEngine().create())

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
        allowSpecialFloatingPointValues = true
    }

    private val http = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = 30_000
            socketTimeoutMillis = 30_000
        }
    }

    private val refreshLock = Mutex()

    /** JSON decoding off the main thread; /api/movies for a big library is large. */
    private suspend fun <T> decode(serializer: KSerializer<T>, text: String): T =
        withContext(Dispatchers.Default) { json.decodeFromString(serializer, text) }

    /** The response body; throws [HttpException] for non-2xx statuses. */
    private suspend fun execute(
        url: String,
        method: HttpMethod = HttpMethod.Get,
        bearer: String? = null,
        body: String? = null,
    ): String {
        val response = http.request(url) {
            this.method = method
            header(HttpHeaders.Accept, "application/json")
            header(HttpHeaders.UserAgent, userAgent)
            if (bearer != null) header(HttpHeaders.Authorization, "Bearer $bearer")
            if (body != null) setBody(TextContent(body, ContentType.Application.Json))
        }
        val text = response.bodyAsText()
        if (!response.status.isSuccess()) throw HttpException(response.status.value)
        return text
    }

    // ---- Authentication ----

    /**
     * Signs in with a user name and password (and the account's [passcode], when it has
     * two-factor auth); returns the tokens, or null when the server rejects them. Throws on
     * network errors.
     */
    suspend fun login(endpoint: String, user: String, password: String, passcode: String?): ApiTokens? {
        val body = json.encodeToString(
            ApiLogin.serializer(),
            ApiLogin(user, password, passcode?.trim()?.ifEmpty { null }),
        )
        return try {
            val text = execute("$endpoint/api/token", HttpMethod.Post, body = body)
            decode(ApiTokens.serializer(), text).takeIf { it.isValid() }
        } catch (e: HttpException) {
            if (e.code == 401 || e.code == 403) null else throw e
        }
    }

    /**
     * Signs in the device showing [code] (a TV, or a new phone) by approving it with this
     * account's user, password and [passcode]; true when the server accepted it, false when it
     * rejected the code or credentials. Throws on network errors.
     */
    suspend fun link(endpoint: String, code: String, user: String, password: String, passcode: String?): Boolean {
        val body = json.encodeToString(
            ApiLink.serializer(),
            ApiLink(code.trim().uppercase(), user, password, passcode?.trim()?.ifEmpty { null }),
        )
        return try {
            execute("$endpoint/api/link", HttpMethod.Post, body = body)
            true
        } catch (e: HttpException) {
            if (e.code in 400..499) false else throw e
        }
    }

    // ---- Device-code flow ----

    /** Asks [endpoint] for a code for the user to approve at <endpoint>/link. */
    suspend fun requestCode(endpoint: String): DeviceCode {
        val code = decode(ApiAccessCode.serializer(), execute("$endpoint/api/code"))
        if (code.code.isEmpty() || code.accessToken.isEmpty()) throw IOException("Server returned no code")
        return DeviceCode(endpoint, code, now())
    }

    /**
     * Checks [code] every [DeviceCode.intervalMs] until the user approves it, returning the
     * tokens, or until it expires or the server no longer knows it (401), returning null.
     * Network errors are retried; a 429 slows the checks down by 5 s, as RFC 8628's slow_down.
     */
    suspend fun awaitCode(code: DeviceCode): ApiTokens? {
        val body = json.encodeToString(ApiCodeCheck.serializer(), ApiCodeCheck(code.code))
        var wait = code.intervalMs
        while (true) {
            val left = code.expiresAtMs - now()
            if (left <= 0) return null
            delay(minOf(wait, left))
            if (now() >= code.expiresAtMs) return null
            try {
                val text = execute("${code.endpoint}/api/code", HttpMethod.Post, code.accessToken, body)
                decode(ApiTokens.serializer(), text).takeIf { it.isValid() }?.let { return it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: HttpException) {
                when (e.code) {
                    401 -> return null // expired or unknown
                    429 -> wait += 5_000
                    else -> {} // 403: not approved yet
                }
            } catch (e: Exception) {
                // network error: keep checking
            }
        }
    }

    private suspend fun refreshTokens(staleAccessToken: String?): Boolean {
        return refreshLock.withLock {
            val state = session.state.value
            val tokens = state.tokens ?: return@withLock false
            // Another request already refreshed while we waited for the lock.
            if (tokens.accessToken != staleAccessToken) return@withLock true
            try {
                val text = execute("${state.endpoint}/api/token", bearer = tokens.refreshToken)
                val result = decode(ApiRefreshTokens.serializer(), text)
                if (result.accessToken.isNotEmpty() && result.refreshToken.isNotEmpty()) {
                    session.updateTokens(result.accessToken, result.refreshToken)
                    true
                } else {
                    false
                }
            } catch (e: HttpException) {
                if (e.code == 401) session.signOut() // refresh token no longer valid
                false
            }
        }
    }

    // ---- Authenticated requests ----

    private suspend fun authed(
        path: String,
        method: HttpMethod = HttpMethod.Get,
        body: String? = null,
    ): String {
        val state = session.state.value
        val token = state.tokens?.accessToken ?: throw IllegalStateException("Not signed in")
        val text = try {
            execute(state.endpoint + path, method, token, body)
        } catch (e: HttpException) {
            if (e.code == 401 && refreshTokens(token)) {
                val fresh = session.state.value.tokens?.accessToken
                    ?: throw IllegalStateException("Not signed in")
                execute(state.endpoint + path, method, fresh, body)
            } else {
                throw e
            }
        }
        // Kept pages may show what changed (a movie's ♥, a playlist's tracks).
        if (method != HttpMethod.Get && EditPrefixes.any { path.startsWith(it) }) forgetKept()
        return text
    }

    /**
     * Where GET responses are kept: a recent one answers without asking the server (see
     * [keepFor]; the library rarely changes), and a request that can't reach the server (not one
     * it refuses) answers with the last one kept. Null keeps nothing.
     */
    var responseCache: ResponseCache? = null

    /** Kept responses saved at or before this (epoch ms) are only used offline; see [forgetKept]. */
    private var keptAfter = 0L

    /** Epoch ms, as [ResponseCache] stamps responses; tests replace it. */
    internal var now: () -> Long = { Clock.System.now().toEpochMilliseconds() }

    /**
     * Asks the server again for everything (a manual Reload), as after the user changes a
     * favorite, playlist or subscription, which kept pages may show. Kept responses still answer
     * offline.
     */
    fun forgetKept() {
        keptAfter = now()
    }

    /**
     * How long a kept response for [path] answers without asking the server: 0 for what changes
     * as the user plays and edits (progress, activity, favorites, playlists and mixes,
     * subscriptions, search, the library index), less for podcast episode lists (new episodes),
     * else [KeepLibraryMs].
     */
    private fun keepFor(path: String): Long = when {
        path == "/api/index" ||
            path == "/api/podcasts/subscribed" ||
            path.endsWith("/playlist") ||
            VolatilePrefixes.any { path.startsWith(it) } -> 0
        path.startsWith("/api/series/") -> KeepPodcastMs
        else -> KeepLibraryMs
    }

    private suspend fun getText(path: String): String {
        val key = session.endpoint + path
        val cache = responseCache
        val keep = keepFor(path)
        if (cache != null && keep > 0) {
            val kept = withContext(Dispatchers.Default) { cache.get(key) }
            if (kept != null && kept.savedAt > keptAfter && now() - kept.savedAt < keep) return kept.body
        }
        return try {
            authed(path).also { cache?.put(key, it) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: HttpException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e // not signed in
        } catch (e: Exception) {
            cache?.let { withContext(Dispatchers.Default) { it.get(key) } }?.body ?: throw e
        }
    }

    // ---- Endpoints ----

    /** The signed-in user (never kept: it's only shown, and older servers lack it). */
    suspend fun me(): ApiMe =
        decode(ApiMe.serializer(), authed("/api/me"))

    suspend fun index(): ApiIndexView =
        decode(ApiIndexView.serializer(), getText("/api/index"))

    /**
     * [path] is "movies/<imid>", "shows/<tvid>", "artists/<arid>" or "tracks/<etag>"; PUT adds
     * the favorite, DELETE removes it.
     */
    suspend fun setFavorite(path: String, favorite: Boolean) {
        authed("/api/favorite/$path", if (favorite) HttpMethod.Put else HttpMethod.Delete)
    }

    suspend fun favorites(): ApiFavoriteView =
        decode(ApiFavoriteView.serializer(), getText("/api/favorite"))

    suspend fun home(): ApiHomeView =
        decode(ApiHomeView.serializer(), getText("/api/home"))

    suspend fun movies(): ApiMoviesView =
        decode(ApiMoviesView.serializer(), getText("/api/movies"))

    suspend fun movie(id: Int): ApiMovieView =
        decode(ApiMovieView.serializer(), getText("/api/movies/$id"))

    suspend fun genre(name: String): ApiGenreView = decode(
        ApiGenreView.serializer(), getText("/api/movie-genres/${name.encodeURLParameter()}")
    )

    /** Recently added series and episodes. */
    suspend fun tvList(): ApiTvListView =
        decode(ApiTvListView.serializer(), getText("/api/tv"))

    suspend fun tvShows(): ApiTvListView =
        decode(ApiTvListView.serializer(), getText("/api/tv/series"))

    suspend fun tvSeries(id: Int): ApiTvSeriesView =
        decode(ApiTvSeriesView.serializer(), getText("/api/tv/series/$id"))

    suspend fun tvEpisode(id: Int): ApiTvEpisodeView =
        decode(ApiTvEpisodeView.serializer(), getText("/api/tv/episodes/$id"))

    /** A person and their movie and TV credits; [peid] is the TMDB person id. */
    suspend fun profile(peid: Int): ApiProfileView =
        decode(ApiProfileView.serializer(), getText("/api/profiles/$peid"))

    suspend fun search(query: String): ApiSearchView = decode(
        ApiSearchView.serializer(), getText("/api/search?q=${query.encodeURLParameter()}")
    )

    // ---- Music ----

    suspend fun artists(): ApiArtistsView =
        decode(ApiArtistsView.serializer(), getText("/api/artists"))

    suspend fun artist(id: Int): ApiArtistView =
        decode(ApiArtistView.serializer(), getText("/api/artists/$id"))

    /** The artist's releases the library doesn't have (the server's Want List). */
    suspend fun wantList(artistId: Int): ApiWantListView =
        decode(ApiWantListView.serializer(), getText("/api/artists/$artistId/wantlist"))

    /**
     * A page of the artist's shows from setlist.fm, newest first; [search] holds the server's
     * search parameters (city, venue, year, …). 404 when the server has no setlists for them.
     */
    suspend fun setlists(artistId: Int, page: Int, search: Map<String, String>): ApiSetlists {
        val query = (search.filterValues { it.isNotEmpty() } + ("p" to "$page"))
            .entries.joinToString("&") { (k, v) -> "$k=${v.encodeURLParameter()}" }
        return decode(ApiSetlists.serializer(), getText("/api/artists/$artistId/setlists?$query"))
    }

    /** A show's songs, by setlist.fm's id. */
    suspend fun setlist(id: String): ApiSetlist =
        decode(ApiSetlist.serializer(), getText("/api/setlists/${id.encodeURLParameter()}"))

    /** The typical setlist of the artist's current tour; 404 without recent shows. */
    suspend fun tourSetlist(artistId: Int): ApiTourSetlist =
        decode(ApiTourSetlist.serializer(), getText("/api/artists/$artistId/tour"))

    suspend fun artistPopular(id: Int): ApiPopularView =
        decode(ApiPopularView.serializer(), getText("/api/artists/$id/popular"))

    suspend fun release(id: Int): ApiReleaseView =
        decode(ApiReleaseView.serializer(), getText("/api/releases/$id"))

    /** Radio stations, live and stream. */
    suspend fun radio(): ApiRadioView =
        decode(ApiRadioView.serializer(), getText("/api/radio"))

    /**
     * What's on live stations from [start] (default now) to [end] (default start + 30 minutes):
     * every station's, or only station [stationId]'s (an [HttpException] 404 when it's a stream
     * or not on the air). Never kept: it's about now.
     */
    /**
     * When shows air on live station [stationId] from now to the server's horizon (24 hours).
     * Servers before 0.32.2 don't have it: an [HttpException] 404, as for a stream.
     */
    suspend fun radioShows(stationId: Int): ApiRadioShows =
        decode(ApiRadioShows.serializer(), authed("/api/radio/$stationId/shows"))

    suspend fun radioSchedule(stationId: Int? = null, start: Instant? = null, end: Instant? = null): ApiRadioSchedule {
        val query = listOfNotNull(
            start?.let { "start=${it.toString().encodeURLParameter()}" },
            end?.let { "end=${it.toString().encodeURLParameter()}" },
        ).joinToString("&")
        val path = if (stationId == null) "/api/radio/schedule" else "/api/radio/$stationId/schedule"
        return decode(ApiRadioSchedule.serializer(), authed(if (query.isEmpty()) path else "$path?$query"))
    }

    /** The user's playlists (names and track counts). */
    suspend fun playlists(): ApiPlaylistsView =
        decode(ApiPlaylistsView.serializer(), getText("/api/playlists"))

    /**
     * A spiff playlist for any "play this" [path], e.g. "/api/releases/12/playlist" or
     * "/api/artists/3/shuffle/playlist".
     */
    suspend fun playlist(path: String): ApiPlaylist =
        decode(ApiPlaylist.serializer(), getText(path))

    /** Play counts by artist, release and track for an [interval] like "recent" or "lastweek". */
    suspend fun trackStats(interval: String): ApiTrackStatsView =
        decode(ApiTrackStatsView.serializer(), getText("/api/activity/tracks/$interval/stats"))

    /** The user's listening history (Takeout activity), newest first. */
    suspend fun recentTracks(): ApiTrackHistoryView =
        decode(ApiTrackHistoryView.serializer(), getText("/api/activity/tracks/recent"))

    /**
     * The tracks (or station) a server search ref like `/music/search?q=artist:"Beck"&radio=1`
     * resolves to, by putting it in the user's own server playlist (as the Takeout apps do for
     * voice requests). Empty when nothing matches.
     */
    suspend fun resolveRef(ref: String, title: String): ApiPlaylist {
        val patch = buildJsonArray {
            add(op("replace", "/playlist/title", JsonPrimitive(title)))
            add(op("replace", "/playlist/creator", JsonPrimitive("")))
            add(op("replace", "/type", JsonPrimitive("music")))
            add(op("replace", "/playlist/track", JsonArray(emptyList())))
            add(op("add", "/playlist/track/-", buildJsonObject { put("\$ref", ref) }))
            add(op("replace", "/index", JsonPrimitive(0)))
            add(op("replace", "/position", JsonPrimitive(0.0)))
        }
        val text = authed("/api/playlist", HttpMethod.Patch, patch.toString())
        // 204: the same tracks as last time, so the playlist is unchanged; fetch it.
        return decode(ApiPlaylist.serializer(), text.ifBlank { authed("/api/playlist") })
    }

    // ---- Playlist editing ----

    /** Creates an empty playlist named [title]. */
    suspend fun createPlaylist(title: String): ApiPlaylistSummary {
        val body = buildJsonObject {
            put("playlist", buildJsonObject {
                put("title", title)
                put("track", JsonArray(emptyList()))
            })
        }
        return decode(ApiPlaylistSummary.serializer(), authed("/api/playlists", HttpMethod.Post, body.toString()))
    }

    /** Adds what server [ref] stands for ("/music/tracks/12", "/music/releases/3/tracks") at the end. */
    suspend fun addToPlaylist(playlistId: Int, ref: String) {
        val patch = buildJsonArray { add(op("add", "/playlist/track/-", buildJsonObject { put("\$ref", ref) })) }
        authed("/api/playlists/$playlistId/playlist", HttpMethod.Patch, patch.toString())
    }

    /** Removes the track at [index] (0-based, as listed). */
    suspend fun removeFromPlaylist(playlistId: Int, index: Int) {
        val patch = buildJsonArray { add(buildJsonObject { put("op", "remove"); put("path", "/playlist/track/$index") }) }
        authed("/api/playlists/$playlistId/playlist", HttpMethod.Patch, patch.toString())
    }

    suspend fun deletePlaylist(playlistId: Int) {
        authed("/api/playlists/$playlistId", HttpMethod.Delete)
    }

    private fun op(op: String, path: String, value: JsonElement) = buildJsonObject {
        put("op", op)
        put("path", path)
        put("value", value)
    }

    // ---- Podcasts ----

    suspend fun podcasts(): ApiPodcastsView =
        decode(ApiPodcastsView.serializer(), getText("/api/podcasts"))

    suspend fun subscribedPodcasts(): ApiPodcastsView =
        decode(ApiPodcastsView.serializer(), getText("/api/podcasts/subscribed"))

    /** A podcast and its latest episodes (as many as the server is configured to list). */
    suspend fun podcastSeries(id: Int): ApiPodcastSeriesView =
        decode(ApiPodcastSeriesView.serializer(), getText("/api/series/$id"))

    /** One podcast episode, with its audio's own address ([ApiPodcastEpisode.url]). */
    suspend fun podcastEpisode(id: Int): ApiPodcastEpisodeView =
        decode(ApiPodcastEpisodeView.serializer(), getText("/api/episodes/$id"))

    suspend fun setSubscribed(seriesId: Int, subscribed: Boolean) {
        authed("/api/series/$seriesId/subscribed", if (subscribed) HttpMethod.Put else HttpMethod.Delete)
    }

    /** Records plays in the user's Takeout activity (listening stats). */
    suspend fun postActivity(events: ApiActivityEvents) {
        authed(
            "/api/activity", HttpMethod.Post,
            json.encodeToString(ApiActivityEvents.serializer(), events),
        )
    }

    /**
     * The channel guide from [start] to [end] (the server defaults to now and 3 hours on). Never
     * kept, not even for offline: its `Time` sets the app's idea of the server's clock, and a
     * kept answer's is as old as the answer. Woken before the network was back, the guide was
     * answered from last night's and ran 12 hours behind. A failed fetch leaves the guide the
     * app already has.
     */
    suspend fun guide(start: Instant? = null, end: Instant? = null): ApiGuideView {
        val query = listOfNotNull(
            start?.let { "start=${it.toString().encodeURLParameter()}" },
            end?.let { "end=${it.toString().encodeURLParameter()}" },
        ).joinToString("&")
        return decode(
            ApiGuideView.serializer(),
            authed(if (query.isEmpty()) "/api/guide" else "/api/guide?$query"),
        )
    }

    /** All of the user's watch offsets. */
    suspend fun progress(): ApiOffsets =
        decode(ApiOffsets.serializer(), getText("/api/progress"))

    suspend fun updateProgress(offsets: ApiOffsets) {
        authed(
            "/api/progress", HttpMethod.Post,
            json.encodeToString(ApiOffsets.serializer(), offsets),
        )
    }

    companion object {
        /** How long kept library responses are reused without asking the server. */
        const val KeepLibraryMs = 60 * 60_000L

        /** The same for a podcast's episode list, which gains episodes. */
        const val KeepPodcastMs = 15 * 60_000L

        /** Always asked for: they change as the user plays and edits. */
        private val VolatilePrefixes = listOf(
            "/api/progress", "/api/activity", "/api/favorite", "/api/playlists", "/api/search",
        )

        /** Writes after which kept responses are asked for again ([forgetKept]). */
        private val EditPrefixes = listOf("/api/favorite", "/api/playlists", "/api/series")

        /** "takeout.fm/" -> "https://takeout.fm" */
        fun normalizeEndpoint(raw: String): String {
            var e = raw.trim().trimEnd('/')
            if (e.isNotEmpty() && !e.startsWith("http://") && !e.startsWith("https://")) {
                e = "https://$e"
            }
            return e
        }
    }
}
