// The shared core's types, as the bridge's JSON has them (shared/src/commonMain, bridgeMain).

export interface SessionInfo {
  signedIn: boolean;
  endpoint: string;
  user: string | null;
}

export interface LinkCode {
  code: string;
  link: string;
  /** Seconds, from when it was given. */
  expiresIn: number;
}

export interface Recommendation {
  Name: string;
}

export interface LibraryIndex {
  endpoint: string;
  hasMusic: boolean;
  hasPlaylists: boolean;
  hasPodcasts: boolean;
  hasMovies: boolean;
  hasShows: boolean;
  hasGuide: boolean;
  hasRecommendations: boolean;
  movieGenres: string[];
  recommendations: Recommendation[];
  fetchedAt: number;
}

export interface VideoCard {
  id: string;
  title: string;
  description: string;
  posterUri: string;
  backdropUri: string;
  /** 0–1 watched, when started. */
  progress: number | null;
  seriesPosterUri: string | null;
  etag: string;
  /** Under the title on square cards (an album's artist, a song's station). */
  subtitle?: string;
}

export interface RecommendationSet {
  name: string;
  titles: VideoCard[];
}

export interface CastCredit {
  personId: string;
  name: string;
  role: string;
  avatarUri: string;
}

export interface EpisodeInfo {
  id: string;
  season: number;
  episode: number;
  name: string;
  description: string;
  stillUri: string;
  runtimeMinutes: number;
}

export interface SeasonInfo {
  number: number;
  episodes: EpisodeInfo[];
}

export interface EpisodeContext {
  seriesId: string;
  seriesTitle: string;
  season: number;
  episode: number;
  name: string;
  airDate: string;
}

/** "S1E3" (the core's label isn't in its JSON). */
export function episodeLabel(e: { season: number; episode: number }): string {
  return `S${e.season}E${e.episode}`;
}

/** A movie, a series or an episode (the core's VideoDetails). */
export interface VideoDetails {
  id: string;
  kind: "Movie" | "Series" | "Episode";
  videoUri: string;
  backdropUri: string;
  title: string;
  description: string;
  tagline: string;
  rating: string;
  year: string;
  genres: string[];
  runtimeMinutes: number;
  seasonCount: number;
  cast: CastCredit[];
  similar: VideoCard[];
  voteAverage: number | null;
  etag: string;
  isFavorite: boolean;
  favoritePath: string | null;
  seasons: SeasonInfo[];
  playTarget: string | null;
  playEpisodeId: string | null;
  previousEpisodeId: string | null;
  nextEpisodeId: string | null;
  episode: EpisodeContext | null;
}

/** Where a title was left (seconds), when it's worth resuming: the server's progress entry. */
export interface Offset {
  Offset: number;
  Duration: number;
}

export interface CreditGroup {
  kind: "MoviesActing" | "MoviesDirecting" | "MoviesWriting" | "ShowsActing" | "ShowsDirecting" | "ShowsWriting";
  titles: VideoCard[];
}

export interface PersonInfo {
  id: string;
  name: string;
  photoUri: string;
  lifeSummary: string;
  bio: string;
  credits: CreditGroup[];
}

export interface Genre {
  id: string;
  name: string;
}

export interface VideoSearchResults {
  movies: VideoCard[];
  shows: VideoCard[];
  episodes: VideoCard[];
}

export interface GenreMovies {
  genre: Genre;
  movies: VideoCard[];
}

// ---- Music, radio and podcasts ----

export interface Artist {
  id: string;
  name: string;
  imageUri: string;
  genre: string;
  arid: string;
  backgroundUri: string;
}

export interface Album {
  id: string;
  name: string;
  artist: string;
  year: string;
  coverUri: string;
  type: string;
  compilation?: boolean;
}

export interface Track {
  id: string;
  title: string;
  artist: string;
  album: string;
  trackNum: number;
  discNum: number;
  coverUri: string;
  discTitle: string;
  etag: string;
  location: string;
}

export interface ArtistDetails {
  artist: Artist;
  backgroundUri: string;
  albums: Album[];
  singles: Album[];
  otherReleases: Album[];
  popular: Track[];
  similar: Artist[];
  isFavorite: boolean;
}

export interface AlbumDetails {
  album: Album;
  artistId: string;
  backgroundUri: string;
  tracks: Track[];
  discCount: number;
  similar: Album[];
  /** A compilation's albums (LIB-18), in disc order; empty for anything else. */
  albums: CompilationAlbum[];
}

/** An album within a compilation: its discs there, and the release they matched (not one to open). */
export interface CompilationAlbum {
  disc: number;
  discCount: number;
  album: Album;
  /** Its discs whose heading already names it (untitled, or titled with its name). */
  namedDiscs: number[];
}

/** The compilation album [disc] is part of, or null. */
export function albumOf(d: AlbumDetails, disc: number): CompilationAlbum | null {
  return d.albums.find((a) => disc >= a.disc && disc < a.disc + a.discCount) ?? null;
}

// ---- Live radio (RADIO-1, RADIO-14) ----

/** A track scheduled on a live station; times are the server's, in epoch ms. */
export interface RadioTrack {
  startMs: number;
  endMs: number;
  title: string;
  artist: string;
  album: string;
  imageUri: string;
  uri: string;
  etag: string;
  /** "t-<id>", for queueing it alone and ♥. */
  trackId: string;
  show: string;
  /** The artist's background for Now Playing, or "". */
  backgroundUri: string;
}

export interface RadioShow {
  name: string;
  imageUri: string;
  description: string;
}

export interface RadioSchedule {
  stationId: string;
  name: string;
  imageUri: string;
  tracks: RadioTrack[];
  shows: RadioShow[];
  /** The server's clock minus the device's when fetched. */
  skewMs: number;
}

/** One airing of a show (server times). */
export interface ShowAiring {
  name: string;
  imageUri: string;
  description: string;
  startMs: number;
  endMs: number;
}

export interface StationPageData {
  station: Station;
  schedule: RadioSchedule;
  comingUp: ShowAiring[];
}

export interface ScheduleRow {
  kind: "Hour" | "Show" | "Track";
  startMs: number;
  endMs: number;
  track: RadioTrack | null;
  show: ShowAiring | null;
}

/** What's on now and the rows after it (the core's `laterRows`). */
export interface LaterRows {
  on: RadioTrack | null;
  show: ShowAiring | null;
  rows: ScheduleRow[];
}

export interface OnNow {
  stationId: string;
  track: RadioTrack;
  offsetMs: number;
  next: RadioTrack | null;
  show: RadioShow | null;
}

/** What's on every live station (by station id), and when the first of those tracks ends (device clock). */
export interface RadioNow {
  stations: Record<string, OnNow>;
  refreshAtMs: number;
}

export interface Station {
  id: string;
  name: string;
  description: string;
  imageUri: string;
  live: boolean;
}

export interface StationGroup {
  kind: "Live" | "Stream";
  stations: Station[];
}

export interface MusicPlaylist {
  id: string;
  name: string;
  trackCount: number;
}

export interface MusicFavorites {
  artists: Artist[];
  tracks: Track[];
}

export interface MusicSearchResults {
  artists: Artist[];
  albums: Album[];
  tracks: Track[];
  stations: Station[];
}

export interface PlayedQueue {
  id: string;
  title: string;
  creator: string;
  imageUri: string;
  playedAt: number;
}

export interface HeardSong {
  station: string;
  imageUri: string;
  artist: string | null;
  song: string;
  heardAt: number;
}

export interface PodcastSeries {
  id: string;
  title: string;
  author: string;
  description: string;
  imageUri: string;
}

export type EpisodeProgress =
  | { type: "NotStarted" }
  | { type: "Started"; fraction: number; minutesLeft: number }
  | { type: "Complete" };

export interface PodcastEpisode {
  id: string;
  eid: string;
  seriesTitle: string;
  title: string;
  author: string;
  description: string;
  date: string;
  imageUri: string;
  progress: EpisodeProgress;
}

export interface PodcastDetails {
  series: PodcastSeries;
  subscribed: boolean;
  episodes: PodcastEpisode[];
}

/** Cards for the rows and grids. */
export function albumCard(a: Album): VideoCard {
  return tile(a.id, a.name, a.artist, a.coverUri);
}

export function artistCard(a: Artist): VideoCard {
  return tile(a.id, a.name, a.genre, a.imageUri);
}

export function stationCard(s: Station): VideoCard {
  return tile(s.id, s.name, s.description, s.imageUri);
}

export function tile(id: string, title: string, subtitle: string, image: string): VideoCard {
  return { id, title, subtitle, description: "", posterUri: image, backdropUri: image, progress: null, seriesPosterUri: null, etag: "" };
}

// ---- Live (the shared guide/LiveViews.kt: times in epoch ms, by the app's clock + skewMs) ----

export interface LiveProgram {
  /** movie, episode, offair, reserved or track. */
  kind: string;
  block: string;
  startMs: number;
  endMs: number;
  title: string;
  subtitle: string;
  rating: string;
  imageUri: string;
  backdropUri: string;
  videoUri: string;
  /** For details ("m-…", "e-…"), or "". */
  videoId: string;
  /** What its place is saved by (LIVE-11); "" off air. */
  etag: string;
}

export interface LiveChannel {
  name: string;
  programs: LiveProgram[];
  music: { startMs: number; endMs: number }[];
}

export interface LiveGuideView {
  channels: LiveChannel[];
  startMs: number;
  endMs: number;
  skewMs: number;
  /** Where the schedule ends; 0 until known. */
  horizonMs: number;
}

/** What plays now on a channel (`tune`). */
export interface LiveTune {
  kind: "program" | "music" | "slate" | "missing";
  channel: string;
  program: LiveProgram | null;
  track: LiveProgram | null;
  next: LiveProgram | null;
  offsetMs: number;
  /** When to ask again; 0 for unknown. */
  untilMs: number;
  /** Break music fades out from here; 0 for no fade. */
  fadeFromMs: number;
  /** "42 min left", or "". */
  left: string;
  skewMs: number;
  lineup: string[];
}

export function programTitle(p: LiveProgram): string {
  return p.kind === "offair" ? "Off Air" : p.title;
}

export function clockTime(ms: number): string {
  return new Date(ms).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" });
}

export function timeLeft(ms: number): string {
  const minutes = Math.max(1, Math.floor(ms / 60000));
  const h = Math.floor(minutes / 60);
  const m = minutes % 60;
  return h === 0 ? `${m} min left` : m === 0 ? `${h} hr left` : `${h} hr ${m} min left`;
}
