import { useEffect, useRef, useState } from "preact/hooks";
import { core, useCall } from "../core";
import { focus } from "../focus";
import { open } from "../nav";
import { albumCard, artistCard, stationCard, tile, type Genre, type GenreMovies, type MusicSearchResults, type RecommendationSet, type VideoCard, type VideoSearchResults } from "../types";
import { openAlbum, openArtist, playAndShow, playStation } from "./Music";
import { Grid } from "../ui/Grid";
import { Row } from "../ui/Row";

const openCard = (card: VideoCard) => open({ kind: "details", id: card.id });

/** A title and its cards in the 6-column grid, or why there are none. */
function GridScreen({ title, cards, error, loading, empty, children }: {
  title: string;
  cards: VideoCard[] | undefined;
  error?: { message: string; kind: string };
  loading: boolean;
  empty: string;
  children?: preact.ComponentChildren;
}) {
  return (
    <div class="screen grid-screen">
      <div class="grid-scroll">
        <h1 class="screen-title">{title}</h1>
        {children}
        {error && !cards && <p class="error">Can't load {title}: {error.message || error.kind}.</p>}
        {!loading && cards && cards.length === 0 && <p class="muted">{empty}</p>}
        {cards && cards.length > 0 && <Grid cards={cards} onOpen={openCard} />}
      </div>
    </div>
  );
}

/** Movies A–Z, with the genres above them (tv.md, Movies). */
export function Movies() {
  const movies = useCall<VideoCard[]>("movies");
  const genres = useCall<Genre[]>("genres");
  return (
    <GridScreen title="Movies" cards={movies.value} error={movies.error} loading={movies.loading} empty="No movies.">
      {genres.value && genres.value.length > 0 && (
        <div class="chips" data-group>
          {genres.value.map((g) => (
            <button key={g.id} class="chip focusable" tabIndex={-1} onClick={() => open({ kind: "genre", id: g.id, name: g.name })}>
              {g.name}
            </button>
          ))}
        </div>
      )}
    </GridScreen>
  );
}

export function Shows() {
  const shows = useCall<VideoCard[]>("shows");
  return <GridScreen title="Shows" cards={shows.value} error={shows.error} loading={shows.loading} empty="No shows." />;
}

export function Favorites() {
  const favorites = useCall<VideoCard[]>("videoFavorites");
  return (
    <GridScreen
      title="Favorites"
      cards={favorites.value}
      error={favorites.error}
      loading={favorites.loading}
      empty="No favorites yet: Favorite a movie or show on its page."
    />
  );
}

/** A genre's movies, opened from Movies. */
export function GenrePage({ id, name }: { id: string; name: string }) {
  const genre = useCall<GenreMovies>("genre", { genreId: id }, [id]);
  return (
    <GridScreen title={name} cards={genre.value?.movies} error={genre.error} loading={genre.loading} empty="No movies in this genre." />
  );
}

/** One of the server's recommendation sets (a menu section each). */
export function Recommendation({ index, name }: { index: number; name: string }) {
  const sets = useCall<RecommendationSet[]>("recommendations");
  const set = sets.value?.[index];
  return <GridScreen title={name} cards={set?.titles} error={sets.error} loading={sets.loading} empty="Nothing here right now." />;
}

/**
 * Search (tv.md, Search): the field takes the TV's keyboard on Enter; results come as the
 * query is typed (after a pause), as rows of movies, shows and episodes.
 */
export function Search() {
  const [query, setQuery] = useState(() => sessionStorage.getItem("search") ?? "");
  const [editing, setEditing] = useState(false);
  const [results, setResults] = useState<VideoSearchResults | null>(null);
  const [musicResults, setMusicResults] = useState<MusicSearchResults | null>(null);
  const [error, setError] = useState<string | null>(null);
  const input = useRef<HTMLInputElement>(null);
  const field = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (editing) input.current?.focus();
  }, [editing]);

  useEffect(() => {
    sessionStorage.setItem("search", query);
    const q = query.trim();
    if (q.length < 2) {
      setResults(null);
      setMusicResults(null);
      return;
    }
    let live = true;
    const timer = setTimeout(() => {
      core.call<VideoSearchResults>("videoSearch", { query: q }).then(
        (r) => {
          if (!live) return;
          setResults(r);
          setError(null);
        },
        (e) => live && setError(e.message || e.kind),
      );
      // Music too (LIB-12), shown under the video once it comes.
      core.call<MusicSearchResults>("search", { query: q }).then(
        (r) => live && setMusicResults(r),
        () => live && setMusicResults(null),
      );
    }, 400);
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [query]);

  function commit() {
    setEditing(false);
    setTimeout(() => field.current && focus(field.current));
  }

  const m = musicResults;
  const musicCount = m ? m.artists.length + m.albums.length + m.tracks.length + m.stations.length : 0;
  const none = results && results.movies.length + results.shows.length + results.episodes.length + musicCount === 0;
  return (
    <div class="screen search">
      <div class="details-scroll">
        <h1 class="screen-title">Search</h1>
        <div class="search-field">
          {editing ? (
            <input
              ref={input}
              class="field focusable"
              type="search"
              value={query}
              placeholder="Movies, shows, music"
              onInput={(e) => setQuery((e.target as HTMLInputElement).value)}
              onKeyDown={(e) => {
                if (e.keyCode === 13 || e.keyCode === 65376 || e.keyCode === 65385) commit();
              }}
              onBlur={commit}
            />
          ) : (
            <div class="field focusable" tabIndex={-1} ref={field} onClick={() => setEditing(true)}>
              {query || <span class="muted">Movies, shows, music</span>}
            </div>
          )}
        </div>
        {error && <p class="error">Can't search: {error}.</p>}
        {none && <p class="muted">Nothing matches “{query.trim()}”.</p>}
        {results && results.movies.length > 0 && <Row title="Movies" cards={results.movies} onOpen={openCard} />}
        {results && results.shows.length > 0 && <Row title="Shows" cards={results.shows} onOpen={openCard} />}
        {results && results.episodes.length > 0 && <Row title="Episodes" cards={results.episodes} wide onOpen={openCard} />}
        {m && <Row title="Artists" square cards={m.artists.map(artistCard)} onOpen={openArtist} />}
        {m && <Row title="Albums" square cards={m.albums.map(albumCard)} onOpen={openAlbum} />}
        {m && (
          <Row
            title="Tracks"
            square
            cards={m.tracks.slice(0, 30).map((t) => tile(t.id, t.title, t.artist, t.coverUri))}
            onOpen={(c) => playAndShow("trackQueue", { trackId: c.id })}
          />
        )}
        {m && <Row title="Stations" square cards={m.stations.map(stationCard)} onOpen={playStation} />}
      </div>
    </div>
  );
}
