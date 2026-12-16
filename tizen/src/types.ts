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
