package com.takeoutfm.media.auto

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaConstants
import com.takeoutfm.media.toMediaItem
import com.takeoutfm.shared.music.Album
import com.takeoutfm.shared.music.Artist
import com.takeoutfm.shared.music.ArtistMix
import com.takeoutfm.shared.music.MusicHistory
import com.takeoutfm.shared.music.MusicQueue
import com.takeoutfm.shared.music.OnNow
import com.takeoutfm.shared.music.Station
import com.takeoutfm.shared.music.TakeoutMusicRepository
import com.takeoutfm.shared.podcast.EpisodeProgress
import com.takeoutfm.shared.podcast.TakeoutPodcastRepository
import kotlinx.coroutines.flow.first

/**
 * What Android Auto (and any media browser) can browse and play: Recently Played, recently
 * added releases, subscribed podcasts, new releases, radio (live streams first), playlists and
 * artists (recently played, favorites, all; each with its mixes and releases), plus search. Folders are browsable items; playable items have ids [PlayPrefix]…, which
 * [queue] expands into the whole queue they stand for (an album, a station, an episode list…).
 */
class TakeoutBrowseTree(
    private val music: TakeoutMusicRepository,
    private val podcasts: TakeoutPodcastRepository,
    private val history: MusicHistory,
    /** Titles for the root's folders (string resources live in the app). */
    private val titles: Titles,
) {
    data class Titles(
        val recent: String,
        val newReleases: String,
        val recentlyAdded: String,
        val radio: String,
        val playlists: String,
        val podcasts: String,
        val artists: String,
        val artistsRecent: String,
        val artistsFavorite: String,
        val artistsAll: String,
        val popular: String,
        val shuffle: String,
        val radioMix: String,
        /** A compilation folder's first item, which plays all of it. */
        val playAll: String,
        /** A compilation's disc that isn't an album: "Disc 3", or "Disc 3: Live" with its name. */
        val disc: (num: Int, name: String) -> String,
    )

    fun root(): MediaItem = folder(Root, "TakeoutFM", grid = false)

    suspend fun children(parentId: String): List<MediaItem> = when {
        // Android Auto shows the first few as tabs (Recent · Added · Podcasts) and the rest under
        // More.
        parentId == Root -> listOf(
            folder(Recent, titles.recent, grid = true),
            folder(Added, titles.recentlyAdded, grid = true),
            folder(Podcasts, titles.podcasts, grid = true),
            folder(New, titles.newReleases, grid = true),
            folder(Radio, titles.radio, grid = true),
            folder(Playlists, titles.playlists, grid = false),
            folder(Artists, titles.artists, grid = false),
        )
        parentId == Recent -> history.entries.value.map {
            playable("${PlayPrefix}recent:${it.id}", it.title, it.creator, it.coverUri)
        }
        parentId == New -> music.newReleases().first().map(::albumItem)
        parentId == Added -> music.recentlyAdded().first().map(::albumItem)
        parentId == Radio -> {
            val stations = music.radio().flatMap { it.stations }
            val now = if (stations.any { it.live }) runCatching { music.radioNow() }.getOrNull() else null
            radioRefreshAtMs = now?.refreshAtMs?.takeIf { it > 0 } ?: if (stations.any { it.live }) System.currentTimeMillis() + RadioRetryMs else 0
            stations.map { stationItem(it, now?.stations?.get(it.id)) }
        }
        parentId == Playlists -> music.playlists().map {
            playable("${PlayPrefix}playlist:${it.id}", it.name, "", "")
        }
        parentId == Podcasts -> podcasts.series(subscribedOnly = true).map {
            folder("$PodcastPrefix${it.id}", it.title, grid = false, subtitle = it.author, imageUri = it.imageUri)
        }
        parentId.startsWith(PodcastPrefix) -> {
            val details = podcasts.details(parentId.removePrefix(PodcastPrefix))
            details.episodes.mapIndexed { i, e ->
                playable(
                    "${PlayPrefix}episode:${details.series.id}:$i",
                    e.title,
                    details.series.title,
                    e.imageUri.ifEmpty { details.series.imageUri },
                    extras = completion(e.progress),
                )
            }
        }
        parentId == Artists -> listOf(
            folder(ArtistsRecent, titles.artistsRecent, grid = true),
            folder(ArtistsFavorite, titles.artistsFavorite, grid = true),
            folder(ArtistsAll, titles.artistsAll, grid = false),
        )
        // A compilation (LIB-18): Play all, then each album in it (and each disc that isn't
        // one), playing on its own.
        parentId.startsWith(CompilationPrefix) -> {
            val id = parentId.removePrefix(CompilationPrefix)
            val details = music.albumDetails(id)
            val album = details.album
            val discs = details.tracks.map { it.discNum }.distinct()
            listOf(playable("${PlayPrefix}album:$id", titles.playAll, album.name, album.coverUri)) +
                discs.mapNotNull { disc ->
                    val inAlbum = details.albumOf(disc)
                    when {
                        inAlbum == null -> {
                            val name = details.tracks.first { it.discNum == disc }.discTitle
                            playable("${PlayPrefix}discs:$id:$disc:$disc", titles.disc(disc, name), album.name, album.coverUri)
                        }
                        inAlbum.disc == disc -> playable(
                            "${PlayPrefix}discs:$id:${inAlbum.disc}:${inAlbum.lastDisc}",
                            inAlbum.album.name,
                            listOf(inAlbum.album.year, album.artist).filter { it.isNotEmpty() }.joinToString(" · "),
                            inAlbum.album.coverUri,
                        )
                        else -> null // a later disc of an album listed already
                    }
                }
        }
        parentId == ArtistsRecent -> recentArtists().map(::artistFolder)
        parentId == ArtistsFavorite -> music.favorites().artists.map(::artistFolder)
        // Android Auto orders long lists by title for its A–Z scroller, which would put every
        // "The …" under T; the sort name ("Beatles, The") keeps them where the list has them.
        parentId == ArtistsAll -> music.artists().first().map { artistFolder(it, it.sortName.ifEmpty { it.name }) }
        parentId.startsWith(ArtistPrefix) -> {
            val id = parentId.removePrefix(ArtistPrefix)
            val details = music.artistDetails(id)
            val image = details.artist.imageUri
            listOf(ArtistMix.Popular to titles.popular, ArtistMix.Shuffle to titles.shuffle, ArtistMix.Radio to titles.radioMix)
                .map { (mix, title) -> playable("${PlayPrefix}artist:${mix.name}:$id", title, details.artist.name, image) } +
                // Every release: compilations and live albums too (a compilation opens, LIB-18).
                (details.albums + details.singles + details.otherReleases).map(::albumItem)
        }
        else -> emptyList()
    }

    /**
     * Albums, tracks and stations matching [query] (the server's search syntax works). Stations
     * named by it come first, live ones with what's on: the server lists stations after up to its
     * search limit of tracks, past the first page Auto asks for, and "play Deep FM" by voice
     * plays the first result.
     */
    suspend fun search(query: String): List<MediaItem> {
        val named = stationsNamed(query.trim())
        val now = if (named.any { it.live }) runCatching { music.radioNow() }.getOrNull() else null
        val r = music.search(query)
        return named.map { stationItem(it, now?.stations?.get(it.id)) } +
            r.albums.map(::albumItem) +
            r.tracks.map { playable("${PlayPrefix}track:${it.id}", it.title, it.artist, it.coverUri) } +
            r.stations.filter { s -> named.none { it.id == s.id } }.map { stationItem(it, null) }
    }

    /** The queue a playable id stands for, or null when it isn't one of ours. */
    suspend fun queue(mediaId: String): MusicQueue? {
        if (!mediaId.startsWith(PlayPrefix)) return null
        val (kind, rest) = mediaId.removePrefix(PlayPrefix).split(":", limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        return when (kind) {
            "recent" -> history.find(rest)?.let { music.replayQueue(it) }
            "album" -> music.albumQueue(rest)
            // album:first:last, some of a compilation's discs (LIB-18)
            "discs" -> {
                val parts = rest.split(":")
                val first = parts.getOrNull(1)?.toIntOrNull() ?: return null
                music.discsQueue(parts[0], first, parts.getOrNull(2)?.toIntOrNull() ?: first)
            }
            "station" -> music.stationQueue(rest)
            "playlist" -> music.playlistQueue(rest)
            "track" -> music.trackQueue(rest)
            "artist" -> {
                val mix = ArtistMix.valueOf(rest.substringBefore(":"))
                music.artistQueue(rest.substringAfter(":"), mix)
            }
            "episode" -> {
                val seriesId = rest.substringBeforeLast(":")
                val index = rest.substringAfterLast(":").toIntOrNull() ?: 0
                val details = podcasts.details(seriesId)
                podcasts.episodesQueue(details.series.title, details.series.imageUri, details.episodes, index)
            }
            else -> null
        }
    }

    /**
     * The last [RecentArtists] different artists played: from the user's Takeout listening
     * history (every device), else this device's Recently Played; matched to the artist list by
     * name.
     */
    private suspend fun recentArtists(): List<Artist> {
        val names = runCatching { music.recentTracks().map { it.artist } }.getOrDefault(emptyList())
            .ifEmpty { history.entries.value.mapNotNull { it.items.getOrNull(it.index)?.artist } }
        val byName = music.artists().first().associateBy { it.name.lowercase() }
        return names.mapNotNull { byName[it.lowercase()] }.distinct().take(RecentArtists)
    }

    private fun artistFolder(artist: Artist, title: String = artist.name) =
        folder("$ArtistPrefix${artist.id}", title, grid = true, subtitle = artist.genre, imageUri = artist.imageUri)

    /** An album plays; a compilation opens, to play all of it or one album in it (LIB-18). */
    private fun albumItem(album: Album) =
        if (album.compilation) {
            folder("$CompilationPrefix${album.id}", album.name, grid = false, subtitle = album.artist, imageUri = album.coverUri)
        } else {
            playable("${PlayPrefix}album:${album.id}", album.name, album.artist, album.coverUri)
        }

    /** The car's played / unplayed marks for an episode. */
    private fun completion(progress: EpisodeProgress) = Bundle().apply {
        when (progress) {
            EpisodeProgress.NotStarted ->
                putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_NOT_PLAYED)
            is EpisodeProgress.Started -> {
                putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_PARTIALLY_PLAYED)
                putDouble(MediaConstants.EXTRAS_KEY_COMPLETION_PERCENTAGE, progress.fraction.toDouble())
            }
            EpisodeProgress.Complete ->
                putInt(MediaConstants.EXTRAS_KEY_COMPLETION_STATUS, MediaConstants.EXTRAS_VALUE_COMPLETION_STATUS_FULLY_PLAYED)
        }
    }

    /** "Play X" from the car's voice search: the server's best match, as the Takeout apps. */
    suspend fun searchQueue(query: String): MusicQueue? {
        if (query.isBlank()) return null
        // "Play Jazz FM": a station by name tunes in (a live one live), as the app's voice does.
        stationNamed(query.trim())?.let { return music.stationQueue(it.id) }
        val best = if (query.contains(':')) "" else "&m=1"
        val ref = "/music/search?q=" + encode(query.trim()) + best
        return music.refQueue(ref, query.trim()).takeIf { it.items.isNotEmpty() }
    }

    /** The station called [name], else the first whose name contains it; null for none. */
    private suspend fun stationNamed(name: String): Station? = stationsNamed(name).firstOrNull()

    /** The stations called [name], then those whose names contain it (none for a blank name). */
    private suspend fun stationsNamed(name: String): List<Station> {
        if (name.isBlank()) return emptyList()
        val stations = runCatching { music.radio().flatMap { it.stations } }.getOrNull() ?: return emptyList()
        return stations.filter { it.name.equals(name, ignoreCase = true) } +
            stations.filter { !it.name.equals(name, ignoreCase = true) && it.name.contains(name, ignoreCase = true) }
    }

    /**
     * When the Radio folder's "what's on" goes stale (device clock, epoch ms; 0 when it has no
     * live stations): the service tells browsers it changed then, so they ask again.
     */
    @Volatile
    var radioRefreshAtMs: Long = 0
        private set

    /**
     * A station: a live one as what's on, the track's cover (else the show's or station's) and
     * "Artist – Title" under the station's name (and show); a stream as its own image and
     * description.
     */
    private fun stationItem(station: Station, on: OnNow?): MediaItem {
        if (on == null) return playable("${PlayPrefix}station:${station.id}", station.name, station.description, station.imageUri)
        val cover = on.track.imageUri.ifEmpty { on.show?.imageUri.orEmpty() }.ifEmpty { station.imageUri }
        val name = listOfNotNull(station.name, on.show?.name).joinToString(" · ")
        return playable("${PlayPrefix}station:${station.id}", name, on.line, cover)
    }

    /** Records [queue] in Recently Played and gives its media items, as the app's player does. */
    fun startPlaying(queue: MusicQueue): List<MediaItem> {
        val id = history.record(queue)
        return queue.items.map { it.toMediaItem(id) }
    }

    private fun folder(id: String, title: String, grid: Boolean, subtitle: String = "", imageUri: String = "") =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle.ifEmpty { null })
                    .setArtworkUri(imageUri.ifEmpty { null }?.let(Uri::parse))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .setExtras(
                        Bundle().apply {
                            // The same style for the folder's playable items and its sub-folders.
                            val style = if (grid) MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM else MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, style)
                            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, style)
                        }
                    )
                    .build()
            )
            .build()

    private fun playable(id: String, title: String, subtitle: String, imageUri: String, extras: Bundle? = null) =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setArtist(subtitle.ifEmpty { null })
                    .setSubtitle(subtitle.ifEmpty { null })
                    .setArtworkUri(imageUri.ifEmpty { null }?.let(Uri::parse))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .setExtras(extras)
                    .build()
            )
            .build()

    private fun encode(s: String): String = buildString {
        for (b in s.encodeToByteArray()) {
            val c = b.toInt().toChar()
            if (b >= 0 && (c.isLetterOrDigit() || c in "-_.~")) append(c) else append("%%%02X".format(b.toInt() and 0xff))
        }
    }

    companion object {
        const val Root = "root"
        private const val RadioRetryMs = 60_000L
        const val Recent = "recent"
        const val New = "new"
        const val Added = "added"
        const val Radio = "radio"
        const val Playlists = "playlists"
        const val Podcasts = "podcasts"
        const val PodcastPrefix = "podcast:"
        const val Artists = "artists"
        const val ArtistsRecent = "artists:recent"
        const val ArtistsFavorite = "artists:favorite"
        const val ArtistsAll = "artists:all"
        const val ArtistPrefix = "artist:"
        const val CompilationPrefix = "compilation:"
        private const val RecentArtists = 5
        const val PlayPrefix = "play:"
    }
}
