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
