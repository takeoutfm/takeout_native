import type { ComponentChildren } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import { core, useCall, useWatch } from "../core";
import { open } from "../nav";
import { music, playQueue, useMusic, type MusicQueue } from "../player/music";
import {
  albumCard,
  albumOf,
  artistCard,
  stationCard,
  tile,
  type Album,
  type AlbumDetails,
  type Artist,
  type ArtistDetails,
  type CompilationAlbum,
  type HeardSong,
  type MusicFavorites,
  type MusicPlaylist,
  type PlayedQueue,
  type RadioNow,
  type Station,
  type StationGroup,
  type Track,
  type VideoCard,
} from "../types";
import { Dialog } from "../ui/Dialog";
import { Grid } from "../ui/Grid";
import { Row } from "../ui/Row";
import { TrackList, TrackMenu, trackItem, type TrackRow } from "../ui/TrackList";
import { Icon } from "../ui/icons";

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
          <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => playAndShow("favoritesQueue", { startIndex: 0 })}><Icon name="play" />Play All</button>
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

/**
 * Radio (RADIO-1): Live Radio, then Stations. A live station's card is what's on: the track's
 * cover, the station (and show) and "Artist – Title", fetched again as the first of those tracks
 * ends; a long press opens its page (RADIO-14).
 */
function Radio() {
  const groups = useCall<StationGroup[]>("radio");
  const onNow = useRadioNow(!!groups.value?.some((g) => g.kind === "Live" && g.stations.length > 0));
  if (groups.error && !groups.value) return <p class="error pad">Can't load radio: {groups.error.message || groups.error.kind}.</p>;
  const card = (s: Station) => {
    const on = onNow?.stations[s.id];
    if (!on) return stationCard(s);
    const line = on.track.artist ? `${on.track.artist} – ${on.track.title}` : on.track.title;
    return tile(s.id, [s.name, on.show?.name].filter((x) => x).join(" · "), line, on.track.imageUri || on.show?.imageUri || s.imageUri);
  };
  return (
    <>
      {groups.value?.map((g) => (
        <Row
          key={g.kind}
          title={g.kind === "Live" ? "Live Radio" : "Stations"}
          square
          cards={g.stations.map(card)}
          onOpen={playStation}
          onMenu={g.kind === "Live" ? openStation : undefined}
        />
      ))}
    </>
  );
}

export const openStation = (card: VideoCard) => open({ kind: "station", id: card.id });

/**
 * What's on every live station, fetched again when the first of those tracks ends (a minute
 * after a failure), only while the page is seen, and at once when it's seen again.
 */
function useRadioNow(wanted: boolean): RadioNow | null {
  const [now, setNow] = useState<RadioNow | null>(null);
  useEffect(() => {
    if (!wanted) return;
    let timer = 0;
    let gone = false;
    const fetch = () => {
      clearTimeout(timer);
      if (document.hidden) return;
      core.call<RadioNow>("radioNow").then(
        (r) => {
          if (gone) return;
          setNow(r);
          const wait = r.refreshAtMs > 0 ? r.refreshAtMs - Date.now() : 60_000;
          timer = window.setTimeout(fetch, Math.max(2000, Math.min(wait, 10 * 60_000)));
        },
        () => {
          if (!gone) timer = window.setTimeout(fetch, 60_000);
        },
      );
    };
    fetch();
    document.addEventListener("visibilitychange", fetch);
    window.addEventListener("takeout:page-shown", fetch);
    return () => {
      gone = true;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", fetch);
      window.removeEventListener("takeout:page-shown", fetch);
    };
  }, [wanted]);
  return now;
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

/**
 * An artist (tv.md, Artist page): the photo, name and genre; Shuffle, Popular, Radio, Favorite; popular tracks as a row of
 * covers, as on the Android TV (OK plays Popular from that one, a long press offers Play Next and
 * Add to Queue); releases; similar.
 */
export function ArtistPage({ id }: { id: string }) {
  const [version, setVersion] = useState(0);
  const [menu, setMenu] = useState<TrackRow | null>(null);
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
        <div class="album-head">
          {d.artist.imageUri && <img class="cover" src={d.artist.imageUri} alt="" />}
          <div>
            <h1>{d.artist.name}</h1>
            {d.artist.genre && <p class="facts-line">{d.artist.genre}</p>}
            <div class="buttons" data-group>
              <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => mix("Shuffle")}><Icon name="shuffle" />Shuffle</button>
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => mix("Popular")}><Icon name="popular" />Popular</button>
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => mix("Radio")}><Icon name="radio" />Radio</button>
              {d.artist.arid && (
                <button
                  class="button with-icon focusable"
                  tabIndex={-1}
                  onClick={() =>
                    void core.call("setArtistFavorite", { arid: d.artist.arid, favorite: !d.isFavorite }).then(() => setVersion((v) => v + 1), () => {})
                  }
                >
                  <Icon name="favorite" filled={d.isFavorite} />{d.isFavorite ? "Unfavorite" : "Favorite"}
                </button>
              )}
            </div>
          </div>
        </div>
        <Row
          title="Popular"
          square
          cards={d.popular.map((t) => ({ ...tile(t.id, t.title, t.album, t.coverUri), etag: t.etag }))}
          playingKey={playing}
          onOpen={(card) => mix("Popular", Math.max(0, d.popular.findIndex((t) => t.id === card.id)))}
          onMenu={(card) => {
            const t = d.popular.find((x) => x.id === card.id);
            if (t) setMenu(trackRows([t], false)[0]);
          }}
        />
        <Row title="Albums" square cards={d.albums.map(albumCard)} onOpen={openAlbum} />
        <Row title="Singles & EPs" square cards={d.singles.map(albumCard)} onOpen={openAlbum} />
        <Row title="Live, Compilations & More" square cards={d.otherReleases.map(albumCard)} onOpen={openAlbum} />
        <Row title="Similar Artists" square cards={d.similar.map(artistCard)} onOpen={openArtist} />
      </div>
      {menu && <TrackMenu row={menu} onClose={() => setMenu(null)} />}
    </div>
  );
}

/**
 * An album (tv.md, Album page): cover, facts, Play, Shuffle, Artist; tracks by disc; similar.
 * A compilation (LIB-18) has an Albums row after the header: each card opens the album's page,
 * a long press plays, shuffles or queues it. Its disc headings name the album a disc is part of
 * ("Disc 2: Desperado · 1973"); a disc outside an album has Play Disc; a track plays on to the
 * end of its album, or its disc, not into the next.
 */
export function AlbumPage({ id }: { id: string }) {
  const details = useCall<AlbumDetails>("albumDetails", { albumId: id }, [id]);
  const playing = useMusic().current?.etag ?? null;
  const [menu, setMenu] = useState<CompilationAlbum | null>(null);
  const d = details.value;
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this album: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  const a = d.album;
  const albums = d.albums ?? [];
  const compilation = albums.length > 0;
  const headings: Record<number, ComponentChildren> = {};
  if (d.discCount > 1) {
    d.tracks.forEach((t, i) => {
      if (i > 0 && d.tracks[i - 1].discNum === t.discNum) return;
      headings[i] = compilation ? <DiscHeading d={d} disc={t.discNum} title={t.discTitle} albumId={id} /> : t.discTitle || `Disc ${t.discNum}`;
    });
  }
  const playTrack = (i: number) => {
    if (!compilation) return playAndShow("albumQueue", { albumId: id, startIndex: i });
    const disc = d.tracks[i].discNum;
    const inAlbum = albumOf(d, disc);
    const first = inAlbum ? inAlbum.disc : disc;
    const last = inAlbum ? inAlbum.disc + inAlbum.discCount - 1 : disc;
    playAndShow("discsQueue", { albumId: id, firstDisc: first, lastDisc: last, startIndex: i - Math.max(0, d.tracks.findIndex((t) => t.discNum === first)) });
  };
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
              <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => playAndShow("albumQueue", { albumId: id, startIndex: 0 })}><Icon name="play" />Play</button>
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => playAndShow("albumQueue", { albumId: id, startIndex: 0 }, true)}><Icon name="shuffle" />Shuffle</button>
              {d.artistId && (
                <button class="button with-icon focusable" tabIndex={-1} onClick={() => open({ kind: "artist", id: d.artistId })}>
                  <Icon name="profile" />Artist
                </button>
              )}
            </div>
          </div>
        </div>
        {compilation && (
          <Row
            title="Albums"
            square
            cards={albums.map((c) => tile(String(c.disc), c.album.name, c.album.year, c.album.coverUri || a.coverUri))}
            onOpen={(card) => open({ kind: "compilationAlbum", id, disc: Number(card.id) })}
            onMenu={(card) => setMenu(albums.find((c) => String(c.disc) === card.id) ?? null)}
          />
        )}
        <TrackList rows={trackRows(d.tracks, true, a.artist)} headings={headings} playingKey={playing} onPlay={playTrack} />
        <Row title="Similar Albums" square cards={d.similar.map(albumCard)} onOpen={openAlbum} />
      </div>
      {menu && <DiscsMenu albumId={id} album={menu} onClose={() => setMenu(null)} />}
    </div>
  );
}

/**
 * A compilation's disc heading (LIB-18): a disc whose title is its album's (or untitled) says the
 * album in the heading ("Disc 2: Desperado · 1973", "Disc 4: Long Road Out of Eden · disc 2 of 2");
 * a differently titled one keeps the album's line under it; a disc outside an album has Play Disc.
 */
function DiscHeading({ d, disc, title, albumId }: { d: AlbumDetails; disc: number; title: string; albumId: string }) {
  const inAlbum = albumOf(d, disc);
  const named = !!inAlbum && inAlbum.namedDiscs.indexOf(disc) >= 0;
  const part = inAlbum && inAlbum.discCount > 1 ? `disc ${disc - inAlbum.disc + 1} of ${inAlbum.discCount}` : "";
  let heading: string;
  if (named && inAlbum) {
    const base = `Disc ${disc}: ${title || inAlbum.album.name}`;
    heading = part ? `${base} · ${part}` : inAlbum.album.year ? `${base} · ${inAlbum.album.year}` : base;
  } else {
    heading = title ? `Disc ${disc}: ${title}` : `Disc ${disc}`;
  }
  const line = inAlbum && !named ? [[inAlbum.album.name, inAlbum.album.year].filter((x) => x).join(" · "), part].filter((x) => x).join(" · ") : "";
  return (
    <div class="disc-head">
      <h3 class="disc">
        {heading}
        {!inAlbum && (
          <button
            class="button small with-icon focusable"
            tabIndex={-1}
            onClick={() => playAndShow("discsQueue", { albumId, firstDisc: disc, lastDisc: disc, startIndex: 0 })}
          >
            <Icon name="play" size={28} />Play Disc
          </button>
        )}
      </h3>
      {line && <p class="muted disc-line">{line}</p>}
    </div>
  );
}

/** A compilation album card's long press: Play, Shuffle, Add to Queue. */
function DiscsMenu({ albumId, album, onClose }: { albumId: string; album: CompilationAlbum; onClose: () => void }) {
  const args = { albumId, firstDisc: album.disc, lastDisc: album.disc + album.discCount - 1, startIndex: 0, title: album.album.name };
  const go = (f: () => void) => {
    onClose();
    f();
  };
  return (
    <Dialog title={album.album.name} onCancel={onClose}>
      <p class="muted">{[album.album.artist, album.album.year].filter((x) => x).join(" · ")}</p>
      <div class="buttons">
        <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => go(() => playAndShow("discsQueue", args))}><Icon name="play" />Play</button>
        <button class="button with-icon focusable" tabIndex={-1} onClick={() => go(() => playAndShow("discsQueue", args, true))}><Icon name="shuffle" />Shuffle</button>
        <button class="button with-icon focusable" tabIndex={-1} onClick={() => go(() => enqueueDiscs(args))}><Icon name="addToQueue" />Add to Queue</button>
      </div>
    </Dialog>
  );
}

function enqueueDiscs(args: object) {
  void core.call<MusicQueue>("discsQueue", args).then((q) => q.items.length > 0 && music.enqueue(q.items, true), () => {});
}

/**
 * One album within a compilation (LIB-18): its own cover, name and year, the artist, "From
 * <compilation>", Play, Shuffle and Add to Queue for just its discs, and their tracks ("Disc 1
 * of 2" headings when it spans several). Made from the compilation's details, as the matched
 * release usually isn't in the library.
 */
export function CompilationAlbumPage({ id, disc }: { id: string; disc: number }) {
  const details = useCall<AlbumDetails>("albumDetails", { albumId: id }, [id]);
  const playing = useMusic().current?.etag ?? null;
  const d = details.value;
  if (details.error && !d) return <div class="screen"><p class="error">Can't load this album: {details.error.message || details.error.kind}.</p></div>;
  if (!d) return <div class="screen" />;
  const shown = (d.albums ?? []).find((c) => c.disc === disc);
  if (!shown) return <div class="screen"><p class="error">This album isn't on the compilation any more.</p></div>;
  const last = shown.disc + shown.discCount - 1;
  const tracks = d.tracks.filter((t) => t.discNum >= disc && t.discNum <= last);
  const args = (startIndex: number) => ({ albumId: id, firstDisc: disc, lastDisc: last, startIndex, title: shown.album.name });
  const headings: Record<number, string> = {};
  if (shown.discCount > 1) {
    tracks.forEach((t, i) => {
      if (i > 0 && tracks[i - 1].discNum === t.discNum) return;
      const number = `Disc ${t.discNum - disc + 1} of ${shown.discCount}`;
      headings[i] = shown.namedDiscs.indexOf(t.discNum) >= 0 || !t.discTitle ? number : `${number}: ${t.discTitle}`;
    });
  }
  const artist = d.album.artist || shown.album.artist;
  return (
    <div class="screen details music-page">
      {d.backgroundUri && <img class="backdrop" src={d.backgroundUri} alt="" />}
      <div class="details-scroll">
        <div class="album-head">
          {(shown.album.coverUri || d.album.coverUri) && <img class="cover" src={shown.album.coverUri || d.album.coverUri} alt="" />}
          <div>
            <h1>{shown.album.name}</h1>
            <p class="facts-line">{[artist, shown.album.year, `${tracks.length} track${tracks.length === 1 ? "" : "s"}`].filter((x) => x).join("  ·  ")}</p>
            <p class="muted">From {d.album.name}</p>
            <div class="buttons" data-group>
              <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => playAndShow("discsQueue", args(0))}><Icon name="play" />Play</button>
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => playAndShow("discsQueue", args(0), true)}><Icon name="shuffle" />Shuffle</button>
              <button class="button with-icon focusable" tabIndex={-1} onClick={() => enqueueDiscs(args(0))}><Icon name="addToQueue" />Add to Queue</button>
              {d.artistId && (
                <button class="button with-icon focusable" tabIndex={-1} onClick={() => open({ kind: "artist", id: d.artistId })}>
                  <Icon name="profile" />Artist
                </button>
              )}
            </div>
          </div>
        </div>
        <TrackList rows={trackRows(tracks, true, artist)} headings={headings} playingKey={playing} onPlay={(i) => playAndShow("discsQueue", args(i))} />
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
                <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => play(0)}><Icon name="play" />Play</button>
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
