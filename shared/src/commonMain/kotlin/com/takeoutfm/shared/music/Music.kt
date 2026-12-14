package com.takeoutfm.shared.music

import kotlinx.serialization.Serializable

// Music entities for the screens. Ids are prefixed by kind, like video's "m-"/"s-"/"e-":
// artists "ar-<id>", albums (releases) "al-<id>", tracks "t-<id>". Image URIs are full URLs,
// or "" when the server has none.

@Serializable
data class Artist(
    /** "ar-<id>", or "" for an artist not in the library (a compilation's, in Activity). */
    val id: String,
    val name: String,
    val imageUri: String,
    val genre: String = "",
    /** MusicBrainz artist id, which favorites are keyed by. */
    val arid: String = "",
    /** The artist's wide background image, or "". */
    val backgroundUri: String = "",
    /** The name as sorted ("Beatles, The"), or "" when the server has none. */
    val sortName: String = "",
)

/** A Music Home banner slide: a new album over its artist's background. */
@Serializable
data class FeaturedAlbum(
    val album: Album,
    /** The artist's background, or "" (the banner then uses the cover). */
    val backgroundUri: String,
)

@Serializable
data class Album(
    val id: String,
    val name: String,
    val artist: String,
    /** "1969", or "" when unknown. */
    val year: String,
    val coverUri: String,
    /** MusicBrainz type, e.g. "Album", "Single", "EP". */
    val type: String = "",
    /**
     * A multi-disc compilation, which the server may have unpacked into albums (LIB-18): Android
     * Auto opens it as a folder (PLAT-1). Its details' [AlbumDetails.albums] say which.
     */
    val compilation: Boolean = false,
)

/**
 * A release the library doesn't have, from the artist's Want List: what it is and where to look
 * for it (the Flutter app's links: Amazon and its price tracker when there's an ASIN, MusicBrainz,
 * a web search).
 */
@Serializable
data class WantedRelease(
    val name: String,
    val artist: String,
    /** "1969", or "" when unknown. */
    val year: String,
    val type: String,
    val country: String,
    val coverUri: String,
    /** Empty when MusicBrainz has no ASIN for it. */
    val amazonUri: String,
    val camelUri: String,
    val musicBrainzUri: String,
    val searchUri: String,
)

/** An artist's shows from setlist.fm to search by; empty fields aren't searched. */
@Serializable
data class SetlistSearch(
    val city: String = "",
    val venue: String = "",
    /** "2024"; the server takes 1900 to next year. */
    val year: String = "",
) {
    val isEmpty: Boolean get() = city.isBlank() && venue.isBlank() && year.isBlank()
}

/** A concert on setlist.fm. Upcoming shows have no songs yet. */
@Serializable
data class SetlistShow(
    /** setlist.fm's id, for [TakeoutMusicRepository.setlist]. */
    val id: String,
    /** The artist as setlist.fm names them. */
    val artistName: String,
    /** "2024-08-17", or "" when unknown. */
    val date: String,
    /** "Aug 17, 2024". */
    val dateText: String,
    /** "Sat, Aug 17, 2024". */
    val dayText: String,
    val tour: String,
    val venue: String,
    /** "Tampa, FL, US": city, state code and country code, those there are. */
    val place: String,
    /** The show on setlist.fm (credit it), or "" to link setlist.fm itself. */
    val url: String,
    /** Songs performed, not counting tape. */
    val songs: Int,
    /** How many of [songs] are in the library. */
    val matched: Int,
)

/** One page of an artist's shows, newest first. */
@Serializable
data class SetlistShows(
    val shows: List<SetlistShow>,
    val page: Int,
    val pages: Int,
    val total: Int,
    /** The artist's setlists on setlist.fm, or "". */
    val url: String,
)

/**
 * A song of a setlist with its library [tracks]: none when it's not in the library or is tape
 * (intro music, listed but not played), several for a medley.
 */
@Serializable
data class SetlistSong(
    /** Its place in the show as setlist.fm numbers it; 0 for tape. */
    val num: Int,
    val name: String,
    /** setlist.fm's note, like "acoustic" or "with Joe Walsh". */
    val info: String,
    val tape: Boolean,
    /** The original artist, when a cover. */
    val cover: String,
    /** 0 for the main set, 1 for the first encore, … */
    val encore: Int,
    /** In a tour setlist, how many of its shows played it; else 0. */
    val plays: Int,
    val tracks: List<Track>,
    /** The index of its first track in the setlist's queue (its playable tracks), or -1. */
    val queueIndex: Int,
) {
    /** As the web UI: "Neil Young cover · acoustic · 12 shows", or "". */
    val detail: String get() = listOf(
        if (cover.isEmpty()) "" else "$cover cover",
        info,
        when (plays) { 0 -> ""; 1 -> "1 show"; else -> "$plays shows" },
    ).filter { it.isNotEmpty() }.joinToString(" · ")
}

/** One show's songs. */
@Serializable
data class SetlistDetails(
    val show: SetlistShow,
    /** The library artist ("ar-12"), or "" when the artist isn't in the library. */
    val artistId: String,
    val artistName: String,
    val imageUri: String,
    val backgroundUri: String,
    /** setlist.fm's note on the show, or "". */
    val info: String,
    val songs: List<SetlistSong>,
)

/**
 * The typical setlist of an artist's current tour: the songs played at half or more of the
 * most recent [shows], up to 20, in their usual order; each song's plays is how many.
 */
@Serializable
data class TourSetlist(
    val artistId: String,
    val artistName: String,
    /** The tour's name, or "". */
    val tour: String,
    val shows: Int,
    /** "Aug 2, 2024 – Sep 14, 2024", or one date. */
    val datesText: String,
    val url: String,
    val imageUri: String,
    val backgroundUri: String,
    val songs: List<SetlistSong>,
    val total: Int,
    val matched: Int,
)

@Serializable
data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val trackNum: Int,
    val discNum: Int,
    val coverUri: String,
    /** The disc's own name, as the web UI shows it ("Disc 2: Tyr"); "" when none. */
    val discTitle: String = "",
    /** Favorites are keyed by it. */
    val etag: String = "",
    /** The full stream URL, so lists of tracks can be played as they are; "" when unknown. */
    val location: String = "",
)

/** A play count, from the user's Takeout activity. */
@Serializable
data class Counted<T>(val item: T, val count: Int)

/** Which period Activity covers (the server's interval names). */
@Serializable
enum class ActivityInterval(val api: String) { Recent("recent"), LastWeek("lastweek"), LastMonth("lastmonth"), ThisMonth("month") }

/** What was played in an [ActivityInterval], most played first. */
@Serializable
data class ActivityStats(
    val artists: List<Counted<Artist>> = emptyList(),
    val albums: List<Counted<Album>> = emptyList(),
    val tracks: List<Counted<Track>> = emptyList(),
)

/**
 * A radio station ("st-<id>"): a live station, scheduled from the library, or an internet radio
 * stream.
 */
@Serializable
data class Station(
    val id: String,
    val name: String,
    val description: String,
    val imageUri: String,
    /** A live station: tuning in plays the track on now, mid-song, and follows the schedule. */
    val live: Boolean = false,
)

/** Stations of one kind, as a titled row on the Radio tab. */
@Serializable
data class StationGroup(
    val kind: StationKind,
    val stations: List<Station>,
)

@Serializable
enum class StationKind { Live, Stream }

/** One of the user's playlists ("pl-<id>"). */
@Serializable
data class MusicPlaylist(
    val id: String,
    val name: String,
    val trackCount: Int,
)

@Serializable
data class MusicFavorites(
    val artists: List<Artist>,
    val tracks: List<Track>,
)

@Serializable
data class ArtistDetails(
    val artist: Artist,
    val backgroundUri: String,
    /** Studio albums, newest first. */
    val albums: List<Album>,
    /** Singles and EPs, newest first. */
    val singles: List<Album>,
    /** Live albums, compilations and the rest, newest first. */
    val otherReleases: List<Album>,
    val popular: List<Track>,
    val similar: List<Artist>,
    val isFavorite: Boolean,
)

@Serializable
data class AlbumDetails(
    val album: Album,
    val artistId: String,
    val backgroundUri: String,
    /** In disc and track order. */
    val tracks: List<Track>,
    val discCount: Int,
    val similar: List<Album>,
    /** A compilation's albums (LIB-18), in disc order; empty for anything else. */
    val albums: List<CompilationAlbum> = emptyList(),
) {
    /** The album [disc] is part of, or null. */
    fun albumOf(disc: Int): CompilationAlbum? = albums.firstOrNull { disc in it.discs }

    /** Where [disc]'s tracks start in [tracks]. */
    fun discStart(disc: Int): Int = tracks.indexOfFirst { it.discNum == disc }.coerceAtLeast(0)
}

/**
 * An album within a compilation: its discs (Anno Domini's disc 2 is TYR), and the release they
 * matched, which gives its name, year and cover. That release usually isn't in the library, so
 * it plays from the compilation's tracks and isn't opened.
 */
@Serializable
data class CompilationAlbum(
    /** Its first disc in the compilation. */
    val disc: Int,
    val discCount: Int,
    /** The matched release: its id isn't one to open. The cover is the compilation's when it has none. */
    val album: Album,
    /**
     * Its discs whose heading already names it: untitled, or titled with its name ("Desperado";
     * "Tyr (2024 remaster)" for Tyr). Their heading carries the album, "Disc 2: Desperado ·
     * 1973", with no line of its own under it; other discs keep the album's line (LIB-18).
     */
    val namedDiscs: List<Int> = emptyList(),
) {
    val discs: IntRange get() = disc until disc + discCount
    val lastDisc: Int get() = disc + discCount - 1

    /** Whether [disc]'s heading names this album: see [namedDiscs]. */
    fun names(disc: Int): Boolean = disc in namedDiscs

    companion object {
        /**
         * Whether a disc titled [discTitle] names the album [albumName]: no title, or the same
         * name ignoring case, spacing, trailing "(…)" / "[…]" ("Tyr (2024 remaster)" is Tyr) and a
         * trailing disc number ("Long Road out of Eden CD1", "… - Disc 2").
         */
        fun namesAlbum(discTitle: String, albumName: String): Boolean =
            discTitle.isBlank() || bareName(discTitle) == bareName(albumName)

        private val trailingBrackets = Regex("""\s*[(\[][^()\[\]]*[)\]]\s*$""")
        private val spaces = Regex("""\s+""")
        private val trailingDisc = Regex("""\s*[-–:,]?\s*\b(cd|disc|disk)\s*\d+$""", RegexOption.IGNORE_CASE)

        private fun bareName(name: String): String {
            var s = name.trim()
            while (true) {
                val t = s.replace(trailingBrackets, "").replace(trailingDisc, "")
                if (t == s || t.isEmpty()) break
                s = t
            }
            return s.replace(spaces, " ").lowercase()
        }
    }
}

/** Music matches for a search (the server's query syntax, e.g. "artist:Beck" or "guitar:…"). */
@Serializable
data class MusicSearchResults(
    val artists: List<Artist> = emptyList(),
    val albums: List<Album> = emptyList(),
    val tracks: List<Track> = emptyList(),
    val stations: List<Station> = emptyList(),
) {
    val isEmpty: Boolean
        get() = artists.isEmpty() && albums.isEmpty() && tracks.isEmpty() && stations.isEmpty()
}

/** One playable entry of a queue, from a spiff playlist. */
@Serializable
data class QueueItem(
    val title: String,
    val artist: String,
    val album: String,
    val imageUri: String,
    /** The artist's background image, or "". */
    val backgroundUri: String = "",
    /** Full stream URL. */
    val uri: String,
    /** The track's ETag; "" for radio streams. For podcast episodes, the episode's GUID. */
    val etag: String,
    /** A podcast episode: its position is saved as progress, and it isn't a listen. */
    val podcast: Boolean = false,
    /** A track scheduled on a live station: where it is in the schedule. Null otherwise. */
    val live: LiveSlot? = null,
    /**
     * A stream's other locations, in order, to try when [uri] fails (RADIO-2): the server lists
     * a station in several formats or places. Empty for anything else.
     */
    val fallbackUris: List<String> = emptyList(),
)

/**
 * Where a [QueueItem] is on a live station's schedule. The player follows the schedule with it:
 * no skipping or seeking, the next tracks fetched as these play, and back to live after a long
 * pause (see `LiveRadio.kt`).
 */
@Serializable
data class LiveSlot(
    /** The station ("st-<id>"). */
    val stationId: String,
    val stationName: String,
    /** The show this track is part of, or "". */
    val show: String = "",
    /** When it's on, server time in epoch ms. */
    val startMs: Long,
    val endMs: Long,
    /** The server's clock minus the device's when this was fetched, so now = device + skew. */
    val skewMs: Long = 0,
) {
    /** "Jazz FM", or "Jazz FM · Jazz at Night" while a show is on. */
    val label: String get() = if (show.isEmpty()) stationName else "$stationName · $show"
    val lengthMs: Long get() = endMs - startMs
}

/** What a "play this" request returns: a titled list of tracks and where to start. */
@Serializable
data class MusicQueue(
    val title: String,
    val creator: String,
    val imageUri: String,
    val items: List<QueueItem>,
    val startIndex: Int = 0,
    /** Where to start in the start track, e.g. resuming from Recently Played. */
    val startPositionMs: Long = 0,
    /** The server's id for this playlist ("/api/releases/12/playlist", "/api/stations/3"). */
    val location: String = "",
)
