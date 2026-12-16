import { useCallback, useEffect, useRef, useState } from "preact/hooks";
import { core, useCall } from "../core";
import { open } from "../nav";
import type { LibraryIndex, RecommendationSet, VideoCard } from "../types";
import { Dialog } from "../ui/Dialog";
import { Row } from "../ui/Row";
import { MusicRows } from "./Music";

const openCard = (card: VideoCard) => open({ kind: "details", id: card.id });

/**
 * Home (docs/design/tizen.md, "The screens"): the focused title large at the top, then the
 * Android TV app's rows (tv.md, Home): Continue Watching, Recently Added, the first
 * recommendation set, New Releases; then music's (Recently Played, Recently Added Music, New
 * Music, Stream History): the one Home for everything new, Music being for browsing.
 */
export function Home({ library }: { library: LibraryIndex }) {
  const video = library.hasMovies || library.hasShows;
  const key = [library.fetchedAt];
  // Continue Watching again when a page over Home closes (the player saved progress).
  const [seen, setSeen] = useState(0);
  useEffect(() => {
    const shown = () => setSeen((n) => n + 1);
    window.addEventListener("takeout:page-shown", shown);
    return () => window.removeEventListener("takeout:page-shown", shown);
  }, []);
  const continuing = useCall<VideoCard[]>("continueWatching", undefined, [library.fetchedAt, seen]);
  const [removing, setRemoving] = useState<VideoCard | null>(null);
  const menu = useCallback((card: VideoCard) => setRemoving(card), []);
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

  if (!video && !library.hasMusic) {
    return (
      <div class="screen empty">
        <h1>Home</h1>
        <p class="muted">This library has no movies, shows or music.</p>
      </div>
    );
  }
  const shown = hero ?? continuing.value?.[0] ?? added.value?.[0] ?? null;
  const set = sets.value?.[0];
  // The rows draw together, so the first card focused is the first row's.
  // Only the first load hides them: a refresh (the library changed) keeps them, under focus.
  const first = (c: { loading: boolean; value?: unknown; error?: unknown }) => c.loading && !c.value && !c.error;
  const loading = first(continuing) || first(added) || first(releases) || first(sets);
  const failed = !loading && !added.value && added.error;
  return (
    <div class="screen home">
      <header class="hero">
        {shown?.backdropUri && <img class="backdrop" src={shown.backdropUri} alt="" />}
        <div class="hero-text">
          <h1>{shown?.title ?? (loading ? "" : "Home")}</h1>
          <p>{shown?.description || shown?.subtitle}</p>
        </div>
      </header>
      {failed && <p class="error">Can't load Home: {failed.message || failed.kind}.</p>}
      <div class="rows" data-snap>
        {!loading && video && <>
        <Row title="Continue Watching" cards={continuing.value} wide onFocus={focused} onOpen={openCard} onMenu={menu} />
        <Row title="Recently Added" cards={added.value} onFocus={focused} onOpen={openCard} />
        {set && <Row title={set.name} cards={set.titles} wide onFocus={focused} onOpen={openCard} />}
        <Row title="New Releases" cards={releases.value} onFocus={focused} onOpen={openCard} />
        </>}
        {!loading && library.hasMusic && <MusicRows onFocus={focused} />}
      </div>
      {removing && (
        // VIDEO-12: a long press on a Continue Watching card (the remote has no menu key).
        <Dialog title={removing.title} onCancel={() => setRemoving(null)}>
          <div class="buttons">
            <button
              class="button primary focusable"
              tabIndex={-1}
              onClick={() => {
                const card = removing;
                setRemoving(null);
                void core.call("forgetProgress", { etag: card.etag }).then(() => setSeen((n) => n + 1), () => {});
              }}
            >
              Remove from Continue Watching
            </button>
            <button class="button focusable" tabIndex={-1} onClick={() => setRemoving(null)}>Cancel</button>
          </div>
        </Dialog>
      )}
    </div>
  );
}
