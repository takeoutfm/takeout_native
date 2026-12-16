package com.takeoutfm.shared.model

import kotlinx.datetime.Instant
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// Takeout's music JSON. Like ApiModels.kt: PascalCase names, every field defaulted so a missing
// or newer field never breaks decoding. Dates are RFC 3339 strings ("0001-01-01T…" when unknown).

@Serializable
data class ApiArtist(
    @SerialName("ID") val id: Int = 0,
    @SerialName("Name") val name: String = "",
    @SerialName("SortName") val sortName: String = "",
    @SerialName("ARID") val arid: String = "",
    @SerialName("Disambiguation") val disambiguation: String = "",
    @SerialName("Country") val country: String = "",
    @SerialName("Area") val area: String = "",
    @SerialName("Date") val date: String = "",
    @SerialName("EndDate") val endDate: String = "",
    @SerialName("Genre") val genre: String = "",
    /** Server path of the artist's photo ("/img/fa/…"), or a full URL; may be empty. */
    @SerialName("Image") val image: String = "",
    @SerialName("Background") val background: String = "",
)

@Serializable
data class ApiRelease(
    @SerialName("ID") val id: Int = 0,
    @SerialName("Artist") val artist: String = "",
    @SerialName("Name") val name: String = "",
    @SerialName("RGID") val rgid: String = "",
    @SerialName("REID") val reid: String = "",
    @SerialName("Disambiguation") val disambiguation: String = "",
    /** MusicBrainz primary type: "Album", "Single", "EP", … */
    @SerialName("Type") val type: String = "",
    @SerialName("SecondaryType") val secondaryType: String = "",
    /** The release group's first release date. */
    @SerialName("Date") val date: String = "",
    @SerialName("ReleaseDate") val releaseDate: String = "",
    @SerialName("TrackCount") val trackCount: Int = 0,
    @SerialName("DiscCount") val discCount: Int = 0,
    @SerialName("Artwork") val artwork: Boolean = false,
    @SerialName("FrontArtwork") val frontArtwork: Boolean = false,
    @SerialName("OtherArtwork") val otherArtwork: String = "",
    @SerialName("GroupArtwork") val groupArtwork: Boolean = false,
    /** Amazon's id for the release, when MusicBrainz has one (the want list's shop links). */
    @SerialName("Asin") val asin: String = "",
    @SerialName("Country") val country: String = "",
)

/** /api/artists/{id}/wantlist: the artist's releases the library doesn't have. */
@Serializable
data class ApiWantListView(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("Releases") val releases: List<ApiRelease>? = null,
)

@Serializable
data class ApiTrack(
    @SerialName("ID") val id: Int = 0,
    @SerialName("UUID") val uuid: String = "",
    @SerialName("Artist") val artist: String = "",
    @SerialName("Release") val release: String = "",
    @SerialName("Date") val date: String = "",
    @SerialName("TrackNum") val trackNum: Int = 0,
    @SerialName("DiscNum") val discNum: Int = 0,
    @SerialName("Title") val title: String = "",
    @SerialName("ETag") val etag: String = "",
    @SerialName("TrackCount") val trackCount: Int = 0,
    @SerialName("DiscCount") val discCount: Int = 0,
    @SerialName("REID") val reid: String = "",
    @SerialName("RGID") val rgid: String = "",
    /** The disc's own name (a compilation's discs are often the original albums); "" when none. */
    @SerialName("MediaTitle") val mediaTitle: String = "",
    @SerialName("ReleaseTitle") val releaseTitle: String = "",
    /** The artist with any featured artists. */
    @SerialName("TrackArtist") val trackArtist: String = "",
    @SerialName("Artwork") val artwork: Boolean = false,
    @SerialName("FrontArtwork") val frontArtwork: Boolean = false,
    @SerialName("OtherArtwork") val otherArtwork: String = "",
    @SerialName("GroupArtwork") val groupArtwork: Boolean = false,
)

@Serializable
data class ApiArtistsView(
    @SerialName("Artists") val artists: List<ApiArtist>? = null,
)

@Serializable
data class ApiArtistView(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("Image") val image: String = "",
    @SerialName("Background") val background: String = "",
    @SerialName("Releases") val releases: List<ApiRelease>? = null,
    @SerialName("Similar") val similar: List<ApiArtist>? = null,
    @SerialName("IsFavorite") val isFavorite: Boolean = false,
)

/** /api/artists/{id}/popular */
@Serializable
data class ApiPopularView(
    @SerialName("Popular") val popular: List<ApiTrack>? = null,
)

@Serializable
data class ApiReleaseView(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("Release") val release: ApiRelease = ApiRelease(),
    @SerialName("Image") val image: String = "",
    @SerialName("Background") val background: String = "",
    @SerialName("Tracks") val tracks: List<ApiTrack>? = null,
    @SerialName("Similar") val similar: List<ApiRelease>? = null,
    /** A compilation's albums, as the server's sync matched its discs (server 0.34). */
    @SerialName("Albums") val albums: List<ApiCompilationAlbum>? = null,
)

/** An album within a compilation: the discs it spans and the release they matched. */
@Serializable
data class ApiCompilationAlbum(
    /** Its first disc in the compilation. */
    @SerialName("Disc") val disc: Int = 0,
    @SerialName("DiscCount") val discCount: Int = 0,
    @SerialName("Release") val release: ApiRelease = ApiRelease(),
)

@Serializable
data class ApiStation(
    @SerialName("ID") val id: Int = 0,
    @SerialName("Name") val name: String = "",
    @SerialName("Creator") val creator: String = "",
    @SerialName("Type") val type: String = "",
    @SerialName("Image") val image: String = "",
    @SerialName("Description") val description: String = "",
)

/** /api/radio: live stations on the air and internet radio streams, each in config order. */
@Serializable
data class ApiRadioView(
    @SerialName("Live") val live: List<ApiStation>? = null,
    @SerialName("Stream") val stream: List<ApiStation>? = null,
)

/** /api/radio/schedule and /api/radio/{id}/schedule: what's on each live station in a range. */
@Serializable
data class ApiRadioSchedule(
    /** The server's clock, epoch ms; offsets into tracks use it, not the device's. */
    @SerialName("Time") val time: Long = 0,
    @SerialName("Stations") val stations: List<ApiRadioStation>? = null,
)

@Serializable
data class ApiRadioStation(
    /** The station's ID in /api/radio. */
    @SerialName("ID") val id: Int = 0,
    @SerialName("Name") val name: String = "",
    @SerialName("Image") val image: String = "",
    @SerialName("Tracks") val tracks: List<ApiRadioTrack>? = null,
    /** The shows named by [tracks], once each. */
    @SerialName("Shows") val shows: List<ApiRadioShow>? = null,
)

@Serializable
data class ApiRadioShow(
    @SerialName("Name") val name: String = "",
    @SerialName("Image") val image: String = "",
    @SerialName("Description") val description: String = "",
)

/** /api/radio/{id}/shows: when shows air on one live station. */
@Serializable
data class ApiRadioShows(
    @SerialName("Time") val time: Long = 0,
    @SerialName("Shows") val shows: List<ApiRadioShowSlot>? = null,
)

@Serializable
data class ApiRadioShowSlot(
    @SerialName("Name") val name: String = "",
    @SerialName("Image") val image: String = "",
    @SerialName("Description") val description: String = "",
    @SerialName("Start") val start: Instant,
    @SerialName("End") val end: Instant,
)

/** A scheduled track; [id] is its track row. */
@Serializable
data class ApiRadioTrack(
    @SerialName("Start") val start: Instant,
    @SerialName("End") val end: Instant,
    @SerialName("Title") val title: String = "",
    @SerialName("Artist") val artist: String = "",
    @SerialName("Release") val release: String = "",
    @SerialName("Image") val image: String = "",
    /** The artist's background, or "" (older servers send none). */
    @SerialName("Background") val background: String = "",
    @SerialName("Location") val location: String = "",
    @SerialName("ETag") val etag: String = "",
    @SerialName("ID") val id: Int = 0,
    /** The show it's part of, or "". */
    @SerialName("Show") val show: String = "",
)

@Serializable
data class ApiPlaylistSummary(
    @SerialName("ID") val id: Int = 0,
    @SerialName("Name") val name: String = "",
    @SerialName("TrackCount") val trackCount: Int = 0,
)

@Serializable
data class ApiPlaylistsView(
    @SerialName("Playlists") val playlists: List<ApiPlaylistSummary>? = null,
)

// Spiff playlists, which every "play this" endpoint returns. Lower-case names, unlike the rest.

@Serializable
data class ApiPlaylist(
    @SerialName("playlist") val playlist: ApiSpiff = ApiSpiff(),
    @SerialName("index") val index: Int = 0,
    @SerialName("position") val position: Double = 0.0,
    @SerialName("type") val type: String = "",
)

@Serializable
data class ApiSpiff(
    @SerialName("title") val title: String = "",
    @SerialName("creator") val creator: String = "",
    @SerialName("image") val image: String = "",
    @SerialName("location") val location: String = "",
    @SerialName("track") val tracks: List<ApiSpiffEntry>? = null,
)

@Serializable
data class ApiSpiffEntry(
    @SerialName("creator") val creator: String = "",
    @SerialName("album") val album: String = "",
    @SerialName("title") val title: String = "",
    @SerialName("image") val image: String = "",
    /** The artist's background image (server path), or "". */
    @SerialName("background") val background: String = "",
    /** Stream locations; the first is used ("/api/tracks/{uuid}/location", or a full URL). */
    @SerialName("location") val location: List<String>? = null,
    /** The track's ETag first, when it has one (radio streams don't). */
    @SerialName("identifier") val identifier: List<String>? = null,
)

/** A track, release or artist with how often it was played in the requested interval. */
@Serializable
data class ApiActivityTrack(
    @SerialName("Track") val track: ApiTrack = ApiTrack(),
    @SerialName("Count") val count: Int = 0,
)

@Serializable
data class ApiActivityRelease(
    @SerialName("Release") val release: ApiRelease = ApiRelease(),
    @SerialName("Count") val count: Int = 0,
)

@Serializable
data class ApiActivityArtist(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("Count") val count: Int = 0,
)

/** GET /api/activity/tracks/{interval}/stats */
@Serializable
data class ApiTrackStatsView(
    @SerialName("Artists") val artists: List<ApiActivityArtist>? = null,
    @SerialName("Releases") val releases: List<ApiActivityRelease>? = null,
    @SerialName("Tracks") val tracks: List<ApiActivityTrack>? = null,
)

/** GET /api/activity/tracks/recent: the user's listening history, newest first. */
@Serializable
data class ApiTrackHistoryView(
    @SerialName("Tracks") val tracks: List<ApiActivityTrack>? = null,
)

/** A show on setlist.fm: Songs performed (not counting tape), Matched of them in the library. */
@Serializable
data class ApiShow(
    @SerialName("ID") val id: String = "",
    @SerialName("ArtistName") val artistName: String = "",
    @SerialName("Date") val date: String = "",
    @SerialName("Tour") val tour: String = "",
    @SerialName("Venue") val venue: String = "",
    @SerialName("City") val city: String = "",
    @SerialName("State") val state: String = "",
    @SerialName("Country") val country: String = "",
    @SerialName("URL") val url: String = "",
    @SerialName("Songs") val songs: Int = 0,
    @SerialName("Matched") val matched: Int = 0,
)

/** /api/artists/{id}/setlists: one page of the artist's shows, newest first. */
@Serializable
data class ApiSetlists(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("URL") val url: String = "",
    @SerialName("Page") val page: Int = 1,
    @SerialName("Pages") val pages: Int = 1,
    @SerialName("Total") val total: Int = 0,
    @SerialName("Shows") val shows: List<ApiShow>? = null,
)

/** A song of a setlist and its library tracks (a medley may have several, a missing song none). */
@Serializable
data class ApiSetlistSong(
    @SerialName("Num") val num: Int = 0,
    @SerialName("Name") val name: String = "",
    @SerialName("Info") val info: String = "",
    @SerialName("Tape") val tape: Boolean = false,
    @SerialName("Cover") val cover: String = "",
    @SerialName("Encore") val encore: Int = 0,
    @SerialName("Plays") val plays: Int = 0,
    @SerialName("Tracks") val tracks: List<ApiTrack>? = null,
)

/** /api/setlists/{id}: one show's songs. Artist is empty when not in the library. */
@Serializable
data class ApiSetlist(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("Image") val image: String = "",
    @SerialName("Background") val background: String = "",
    @SerialName("Show") val show: ApiShow = ApiShow(),
    @SerialName("Info") val info: String = "",
    @SerialName("Songs") val songs: List<ApiSetlistSong>? = null,
)

/** /api/artists/{id}/tour: the typical setlist of the artist's current tour. */
@Serializable
data class ApiTourSetlist(
    @SerialName("Artist") val artist: ApiArtist = ApiArtist(),
    @SerialName("Image") val image: String = "",
    @SerialName("Background") val background: String = "",
    @SerialName("Tour") val tour: String = "",
    @SerialName("Shows") val shows: Int = 0,
    @SerialName("First") val first: String = "",
    @SerialName("Last") val last: String = "",
    @SerialName("URL") val url: String = "",
    @SerialName("Songs") val songs: List<ApiSetlistSong>? = null,
    @SerialName("Total") val total: Int = 0,
    @SerialName("Matched") val matched: Int = 0,
)
