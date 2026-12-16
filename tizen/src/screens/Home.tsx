import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import { useCall } from "../core";
import type { LibraryIndex, RecommendationSet, VideoCard } from "../types";
import { Row } from "../ui/Row";

/**
 * Home (docs/design/tizen.md, "The screens"): the focused title large at the top, then the
 * Android TV app's rows (tv.md, Home): Continue Watching, Recently Added, the first
 * recommendation set, New Releases.
 */
export function Home({ library }: { library: LibraryIndex }) {
  const video = library.hasMovies || library.hasShows;
  const key = [library.fetchedAt];
  const continuing = useCall<VideoCard[]>("continueWatching", undefined, key);
  const added = useCall<VideoCard[]>("videoRecentlyAdded", undefined, key);
  const releases = useCall<VideoCard[]>("videoNewReleases", undefined, key);
  const sets = useCall<RecommendationSet[]>("recommendations", undefined, key);
  const [hero, setHero] = useState<VideoCard | null>(null);
  // The hero follows focus once it settles, so a held key doesn't decode a backdrop per card.
  const settle = useRef<number>();
  const focused = useCallback((card: VideoCard) => {
    clearTimeout(settle.current);
    settle.current = window.setTimeout(() => setHero(card), 200);
  }, []);
  useEffect(() => () => clearTimeout(settle.current), []);

  if (!video) {
    return (
      <div class="screen empty">
        <h1>Home</h1>
        <p class="muted">This library has no movies or shows. Music, radio and podcasts arrive in phase 4.</p>
      </div>
    );
  }
  const shown = hero ?? continuing.value?.[0] ?? added.value?.[0] ?? null;
  const set = sets.value?.[0];
  // The rows draw together, so the first card focused is the first row's.
  const loading = continuing.loading || added.loading || releases.loading || sets.loading;
  const failed = !loading && !added.value && added.error;
  return (
    <div class="screen home">
      <header class="hero">
        {shown?.backdropUri && <img class="backdrop" src={shown.backdropUri} alt="" />}
        <div class="hero-text">
          <h1>{shown?.title ?? (loading ? "" : "Home")}</h1>
          <p>{shown?.description}</p>
        </div>
      </header>
      {failed && <p class="error">Can't load Home: {failed.message || failed.kind}.</p>}
      <div class="rows" data-snap>
        {!loading && <>
        <Row title="Continue Watching" cards={continuing.value} wide onFocus={focused} />
        <Row title="Recently Added" cards={added.value} onFocus={focused} />
        {set && <Row title={set.name} cards={set.titles} wide onFocus={focused} />}
        <Row title="New Releases" cards={releases.value} onFocus={focused} />
        </>}
      </div>
    </div>
  );
}
