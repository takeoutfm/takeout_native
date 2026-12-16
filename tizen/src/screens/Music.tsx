import { useEffect, useRef, useState } from "preact/hooks";
import { core, useCall, useWatch } from "../core";
import { open } from "../nav";
import { music, playQueue, useMusic, type MusicQueue } from "../player/music";
import {
  albumCard,
  artistCard,
  stationCard,
  tile,
  type Album,
  type AlbumDetails,
  type Artist,
  type ArtistDetails,
  type HeardSong,
  type MusicFavorites,
  type MusicPlaylist,
  type PlayedQueue,
  type StationGroup,
  type Track,
  type VideoCard,
} from "../types";
import { Grid } from "../ui/Grid";
import { Row } from "../ui/Row";
import { TrackList, trackItem, type TrackRow } from "../ui/TrackList";

type Tab = "artists" | "favorites" | "playlists" | "radio";

const tabs: { id: Tab; label: string }[] = [
  { id: "artists", label: "Artists" },
  { id: "favorites", label: "Favorites" },
  { id: "playlists", label: "Playlists" },
  { id: "radio", label: "Radio" },
];

export const openAlbum = (card: VideoCard) => open({ kind: "album", id: card.id });
export const openArtist = (card: VideoCard) => open({ kind: "artist", id: card.id });

/** Plays a queue call's answer and shows Now Playing. */
export function playAndShow(name: string, args: object, shuffled = false) {
  void playQueue(name, args, shuffled).then(() => open({ kind: "nowPlaying" }), () => {});
}

export function playStation(card: VideoCard) {
  playAndShow("stationQueue", { stationId: card.id });
}

/**
 * Music (docs/design/tizen.md, "Music"): browsing the collection, with its own tabs in a bar
 * across the top: Artists, Favorites, Playlists (with playlists), Radio. What's new (Recently
 * Played, Recently Added, New Releases, Stream History) is on the app's one Home, and Podcasts
 * keeps its place in the side menu. A tab opens when focus rests on it (as the Android TV app's
 * top bar), or with OK; Up from the content reaches the bar.
 */
export function MusicSection({ hasPlaylists }: { hasPlaylists: boolean }) {
  const shown = tabs.filter((t) => t.id !== "playlists" || hasPlaylists);
  const [tab, setTab] = useState<Tab>(() => {
    const saved = sessionStorage.getItem("musicTab");
    return shown.some((t) => t.id === saved) ? (saved as Tab) : "artists";
  });
  useEffect(() => sessionStorage.setItem("musicTab", tab), [tab]);
  const settle = useRef(0);
  useEffect(() => () => clearTimeout(settle.current), []);
  const rest = (id: Tab) => {
    clearTimeout(settle.current);
    settle.current = window.setTimeout(() => setTab(id), 300);
  };
  return (
    <div class="screen grid-screen music">
      <nav class="topnav" data-group>
        {shown.map((t) => (
          <button
            key={t.id}
            class={`tab focusable${t.id === tab ? " chosen" : ""}`}
            tabIndex={-1}
            onFocus={() => rest(t.id)}
            onClick={() => setTab(t.id)}
          >
            {t.label}
          </button>
        ))}
      </nav>
      <div class="details-scroll">
        {tab === "artists" && <Artists />}
        {tab === "favorites" && <Favorites />}
        {tab === "playlists" && <Playlists />}
        {tab === "radio" && <Radio />}
      </div>
    </div>
  );
}

/**
 * Music's rows on the app's Home, after the video ones: Recently Played, Recently Added, New
 * Releases, Stream History (tv.md, Music Home).
 */
export function MusicRows({ onFocus }: { onFocus?: (card: VideoCard) => void }) {
  const recent = useWatch<PlayedQueue[]>("recentlyPlayed");
  const added = useCall<Album[]>("recentlyAdded");
  const releases = useCall<Album[]>("newReleases");
  const heard = useWatch<HeardSong[]>("streamHistory");
  useMinutes(); // "5 min ago" stays true
  const replay = (card: VideoCard) => playAndShow("replayQueue", { id: card.id });
  return (
    <>
      <Row title="Recently Played" square cards={recent?.map((q) => tile(q.id, q.title, q.creator, q.imageUri))} onFocus={onFocus} onOpen={replay} />
      <Row title="Recently Added Music" square cards={added.value?.map(albumCard)} onFocus={onFocus} onOpen={openAlbum} />
      <Row title="New Music" square cards={releases.value?.map(albumCard)} onFocus={onFocus} onOpen={openAlbum} />
      {/* RADIO-5: a record only; nothing to open. */}
      <Row
        title="Stream History"
        square
        onFocus={onFocus}
        cards={heard?.slice(0, 25).map((h, i) => tile(`heard-${i}`, h.song, [h.artist, h.station, ago(h.heardAt)].filter((x) => x).join(" · "), h.imageUri))}
      />
    </>
  );
}

function Artists() {
  const artists = useCall<Artist[]>("artists");
  if (artists.error && !artists.value) return <p class="error pad">Can't load artists: {artists.error.message || artists.error.kind}.</p>;
  return artists.value ? <Grid square cards={artists.value.map(artistCard)} onOpen={openArtist} /> : null;
}

function Favorites() {
  const favorites = useCall<MusicFavorites>("favorites");
  const playing = useMusic().current?.etag ?? null;
  const f = favorites.value;
  if (favorites.error && !f) return <p class="error pad">Can't load favorites: {favorites.error.message || favorites.error.kind}.</p>;
  if (!f) return null;
  if (f.artists.length === 0 && f.tracks.length === 0) return <p class="muted pad">No favorites yet: favorite an artist on their page, or the playing track on Now Playing.</p>;
  return (
    <>
      {f.tracks.length > 0 && (
        <div class="buttons pad" data-group>
          <button class="button primary focusable" tabIndex={-1} onClick={() => playAndShow("favoritesQueue", { startIndex: 0 })}>Play All</button>
        </div>
      )}
      <Row title="Artists" square cards={f.artists.map(artistCard)} onOpen={openArtist} />
      {f.tracks.length > 0 && <h3 class="pad">Tracks</h3>}
      <TrackList rows={trackRows(f.tracks, false)} playingKey={playing} onPlay={(i) => playAndShow("favoritesQueue", { startIndex: i })} />
    </>
  );
}

function Playlists() {
  const playlists = useCall<MusicPlaylist[]>("playlists");
  if (playlists.error && !playlists.value) return <p class="error pad">Can't load playlists: {playlists.error.message || playlists.error.kind}.</p>;
  if (!playlists.value) return null;
  if (playlists.value.length === 0) return <p class="muted pad">No playlists.</p>;
  return (
    <Grid
      square
      cards={playlists.value.map((p) => tile(p.id, p.name, `${p.trackCount} track${p.trackCount === 1 ? "" : "s"}`, ""))}
      onOpen={(c) => open({ kind: "playlist", id: c.id, name: c.title })}
    />
  );
}

function Radio() {
  const groups = useCall<StationGroup[]>("radio");
  if (groups.error && !groups.value) return <p class="error pad">Can't load radio: {groups.error.message || groups.error.kind}.</p>;
  return (
    <>
      {groups.value?.map((g) => (
        <Row key={g.kind} title={g.kind === "Live" ? "Live Radio" : "Stations"} square cards={g.stations.map(stationCard)} onOpen={playStation} />
      ))}
    </>
  );
}

/** Rows for tracks; [numbered] shows the track number (an album), else the album. */
function trackRows(tracks: Track[], numbered: boolean, albumArtist?: string): TrackRow[] {
  return tracks.map((t) => ({
    key: t.id,
    number: numbered ? String(t.trackNum) : undefined,
    title: t.title,
    detail: numbered ? (t.artist !== albumArtist ? t.artist : "") : [t.artist, t.album].filter((x) => x).join(" · "),
    etag: t.etag,
    item: trackItem(t.id),
  }));
}

/** An artist (tv.md, Artist page): Shuffle, Popular, Radio, Favorite; popular tracks; releases; similar. */
export function ArtistPage({ id }: { id: string }) {
  const [version, setVersion] = useState(0);
  const details = useCall<ArtistDetails>("artistDetails", { artistId: id }, [id, version]);
  const playing = useMusic().current?.etag ?? null;
  const d = details.value;
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this artist: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  const mix = (m: "Shuffle" | "Popular" | "Radio", startIndex = 0) => playAndShow("artistQueue", { artistId: id, mix: m, startIndex });
  return (
    <div class="screen details music-page">
      {(d.backgroundUri || d.artist.backgroundUri) && <img class="backdrop" src={d.backgroundUri || d.artist.backgroundUri} alt="" />}
      <div class="details-scroll">
        <div class="details-head">
          <h1>{d.artist.name}</h1>
          {d.artist.genre && <p class="facts-line">{d.artist.genre}</p>}
          <div class="buttons" data-group>
            <button class="button primary focusable" tabIndex={-1} onClick={() => mix("Shuffle")}>Shuffle</button>
            <button class="button focusable" tabIndex={-1} onClick={() => mix("Popular")}>Popular</button>
            <button class="button focusable" tabIndex={-1} onClick={() => mix("Radio")}>Radio</button>
            {d.artist.arid && (
              <button
                class="button focusable"
                tabIndex={-1}
                onClick={() =>
                  void core.call("setArtistFavorite", { arid: d.artist.arid, favorite: !d.isFavorite }).then(() => setVersion((v) => v + 1), () => {})
                }
              >
                {d.isFavorite ? "Unfavorite" : "Favorite"}
              </button>
            )}
          </div>
        </div>
        {d.popular.length > 0 && (
          <>
            <h3 class="pad">Popular</h3>
            <TrackList rows={trackRows(d.popular.slice(0, 10), false)} playingKey={playing} onPlay={(i) => mix("Popular", i)} />
          </>
        )}
        <Row title="Albums" square cards={d.albums.map(albumCard)} onOpen={openAlbum} />
        <Row title="Singles & EPs" square cards={d.singles.map(albumCard)} onOpen={openAlbum} />
        <Row title="Live, Compilations & More" square cards={d.otherReleases.map(albumCard)} onOpen={openAlbum} />
        <Row title="Similar Artists" square cards={d.similar.map(artistCard)} onOpen={openArtist} />
      </div>
    </div>
  );
}

/** An album (tv.md, Album page): cover, facts, Play, Shuffle, Artist; tracks by disc; similar. */
export function AlbumPage({ id }: { id: string }) {
  const details = useCall<AlbumDetails>("albumDetails", { albumId: id }, [id]);
  const playing = useMusic().current?.etag ?? null;
  const d = details.value;
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this album: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  const a = d.album;
  const headings: Record<number, string> = {};
  if (d.discCount > 1) {
    d.tracks.forEach((t, i) => {
      if (i === 0 || d.tracks[i - 1].discNum !== t.discNum) headings[i] = t.discTitle || `Disc ${t.discNum}`;
    });
  }
  const facts = [a.artist, a.year, a.type, `${d.tracks.length} track${d.tracks.length === 1 ? "" : "s"}`].filter((x) => x);
  return (
    <div class="screen details music-page">
      {d.backgroundUri && <img class="backdrop" src={d.backgroundUri} alt="" />}
      <div class="details-scroll">
        <div class="album-head">
          {a.coverUri && <img class="cover" src={a.coverUri} alt="" />}
          <div>
            <h1>{a.name}</h1>
            <p class="facts-line">{facts.join("  ·  ")}</p>
            <div class="buttons" data-group>
              <button class="button primary focusable" tabIndex={-1} onClick={() => playAndShow("albumQueue", { albumId: id, startIndex: 0 })}>Play</button>
              <button class="button focusable" tabIndex={-1} onClick={() => playAndShow("albumQueue", { albumId: id, startIndex: 0 }, true)}>Shuffle</button>
              {d.artistId && (
                <button class="button focusable" tabIndex={-1} onClick={() => open({ kind: "artist", id: d.artistId })}>{a.artist}</button>
              )}
            </div>
          </div>
        </div>
        <TrackList
          rows={trackRows(d.tracks, true, a.artist)}
          headings={headings}
          playingKey={playing}
          onPlay={(i) => playAndShow("albumQueue", { albumId: id, startIndex: i })}
        />
        <Row title="Similar Albums" square cards={d.similar.map(albumCard)} onOpen={openAlbum} />
      </div>
    </div>
  );
}

/** A playlist's tracks (LIB-13): Play, then the tracks; OK plays from one. */
export function PlaylistPage({ id, name }: { id: string; name: string }) {
  const queue = useCall<MusicQueue>("playlistQueue", { playlistId: id, startIndex: 0 }, [id]);
  const playing = useMusic().current?.etag ?? null;
  const q = queue.value;
  if (queue.error && !q) return <div class="screen"><p class="error">Can't load this playlist: {queue.error.message || queue.error.kind}.</p></div>;
  if (!q) return <div class="screen" />;
  const play = (index: number) => {
    music.play(q, index);
    open({ kind: "nowPlaying" });
  };
  const rows: TrackRow[] = q.items.map((item, i) => ({
    key: `${i}-${item.etag}`,
    number: String(i + 1),
    title: item.title,
    detail: [item.artist, item.album].filter((x) => x).join(" · "),
    etag: item.etag,
    item: () => Promise.resolve(item),
  }));
  return (
    <div class="screen details music-page">
      <div class="details-scroll">
        <div class="album-head">
          {q.imageUri && <img class="cover" src={q.imageUri} alt="" />}
          <div>
            <h1>{q.title || name}</h1>
            <p class="facts-line">{`${q.items.length} track${q.items.length === 1 ? "" : "s"}`}</p>
            {q.items.length > 0 && (
              <div class="buttons" data-group>
                <button class="button primary focusable" tabIndex={-1} onClick={() => play(0)}>Play</button>
              </div>
            )}
          </div>
        </div>
        <TrackList rows={rows} playingKey={playing} onPlay={play} />
      </div>
    </div>
  );
}

/** "5 minutes ago"; kept current by whoever draws it again. */
export function ago(ms: number): string {
  const minutes = Math.floor((Date.now() - ms) / 60_000);
  if (minutes < 1) return "just now";
  if (minutes < 60) return `${minutes} min ago`;
  const hours = Math.floor(minutes / 60);
  if (hours < 24) return `${hours} h ago`;
  return `${Math.floor(hours / 24)} d ago`;
}

/**
 * Draws again each minute while the page is seen, and on being seen again (keeping-current.md:
 * "5 minutes ago" stays true; the TV runs no scripts in Art Mode).
 */
export function useMinutes() {
  const [, setTick] = useState(0);
  useEffect(() => {
    let timer = 0;
    const start = () => {
      clearInterval(timer);
      if (!document.hidden) timer = window.setInterval(() => setTick((n) => n + 1), 60_000);
    };
    const seen = () => {
      setTick((n) => n + 1);
      start();
    };
    start();
    document.addEventListener("visibilitychange", seen);
    return () => {
      clearInterval(timer);
      document.removeEventListener("visibilitychange", seen);
    };
  }, []);
}
