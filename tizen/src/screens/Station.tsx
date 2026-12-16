import { useEffect, useRef, useState } from "preact/hooks";
import { core, useWatch } from "../core";
import { focus } from "../focus";
import { music, useMusic, type MusicQueue } from "../player/music";
import { clockTime, tile, type LaterRows, type RadioTrack, type ShowAiring, type StationPageData, type VideoCard } from "../types";
import { Dialog } from "../ui/Dialog";
import { Card } from "../ui/Row";
import { playAndShow } from "./Music";
import { Icon } from "../ui/icons";

/** A fresh page once the loaded schedule has less than this left. */
const refetchBelowMs = 30 * 60_000;

/**
 * A live station's page (RADIO-14), as the Android TV's: what's on now across the top over its
 * own cover blurred (the cover, ON AIR with the station and the show on, the track, how far into
 * it, Listen), then Up next as a row of covers (a show's name where it starts; more as focus
 * nears the end), then the shows coming up. A track plays alone with OK; a long press queues it
 * or ♥s it. Kept current (keeping-current.md): what's on moves on as each track ends, checked
 * against the clock every few seconds while the page is seen, at once when it's seen again, and
 * a fresh schedule when the loaded one runs short.
 */
export function StationPage({ id }: { id: string }) {
  const m = useMusic();
  const [, redraw] = useState(0);
  const s = useRef({
    page: null as StationPageData | null,
    error: null as string | null,
    loading: false,
    fetchedAt: 0,
    tracks: [] as RadioTrack[],
    shows: [] as StationPageData["schedule"]["shows"],
    later: null as LaterRows | null,
    fetchingMore: false,
    noMore: false,
    gen: 0,
  }).current;
  const [menu, setMenu] = useState<RadioTrack | null>(null);
  const listen = useRef<HTMLButtonElement>(null);
  const root = useRef<HTMLDivElement>(null);
  const skew = s.page?.schedule.skewMs ?? 0;

  function load() {
    s.loading = true;
    s.error = null;
    const gen = ++s.gen;
    core.call<StationPageData | null>("stationPage", { stationId: id }).then(
      (page) => {
        if (gen !== s.gen) return;
        s.loading = false;
        s.fetchedAt = Date.now();
        if (!page) {
          s.error = "This station has nothing scheduled.";
          redraw((n) => n + 1);
          return;
        }
        s.page = page;
        s.tracks = page.schedule.tracks;
        s.shows = page.schedule.shows;
        s.noMore = false;
        rows();
      },
      (e) => {
        if (gen !== s.gen) return;
        s.loading = false;
        s.fetchedAt = Date.now();
        s.error = e?.message || "Couldn't load this station.";
        redraw((n) => n + 1);
      },
    );
  }

  /** What's on now and the rows after it: tracks that have ended drop off. */
  function rows() {
    const now = Date.now() + (s.page?.schedule.skewMs ?? 0);
    void core
      .call<LaterRows>("laterRows", { tracks: s.tracks, shows: s.shows, comingUp: s.page?.comingUp ?? [], nowMs: now })
      .then((later) => {
        // Each card has its time, so no hour headings; a show's still marks its start.
        s.later = { ...later, rows: later.rows.filter((r) => r.kind !== "Hour") };
        redraw((n) => n + 1);
      }, () => {});
  }

  /** Keeps up with the time: a fresh page when the schedule runs short (not more than once a minute), else the rows for now. */
  function catchUp() {
    const now = Date.now() + (s.page?.schedule.skewMs ?? 0);
    const end = s.tracks.length > 0 ? s.tracks[s.tracks.length - 1].endMs : 0;
    if (!s.loading && end - now < refetchBelowMs && Date.now() - s.fetchedAt > 50_000) load();
    else rows();
  }

  /** The next hours, when focus nears the end of Up next. */
  function more() {
    if (s.fetchingMore || s.noMore || s.tracks.length === 0) return;
    s.fetchingMore = true;
    core.call<StationPageData["schedule"] | null>("stationMore", { stationId: id, afterMs: s.tracks[s.tracks.length - 1].endMs }).then(
      (more) => {
        s.fetchingMore = false;
        if (!more || more.tracks.length === 0) {
          s.noMore = true;
          return;
        }
        s.tracks = s.tracks.concat(more.tracks);
        s.shows = s.shows.concat(more.shows.filter((x) => !s.shows.some((o) => o.name === x.name)));
        rows();
      },
      () => {
        s.fetchingMore = false; // asked again as focus moves
      },
    );
  }

  useEffect(() => {
    load();
    // Every few seconds while seen: the progress bar moves, and what's on moves on once its
    // track has ended by the clock (with nothing on, once a minute).
    let timer = 0;
    let lastCatchUp = Date.now();
    const tick = () => {
      redraw((n) => n + 1);
      const on = s.later?.on;
      const skewNow = Date.now() + (s.page?.schedule.skewMs ?? 0);
      if (s.page && ((on && on.endMs <= skewNow) || (!on && Date.now() - lastCatchUp >= 60_000))) {
        lastCatchUp = Date.now();
        catchUp();
      }
    };
    const start = () => {
      clearInterval(timer);
      if (!document.hidden) timer = window.setInterval(tick, 5000);
    };
    const seen = () => {
      start();
      if (!document.hidden && s.page) {
        lastCatchUp = Date.now();
        catchUp();
      }
    };
    start();
    document.addEventListener("visibilitychange", seen);
    window.addEventListener("takeout:page-shown", seen);
    return () => {
      s.gen++;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", seen);
      window.removeEventListener("takeout:page-shown", seen);
    };
  }, [id]);

  // Listen has focus once the page is here; Down from it goes to the next song (the first card
  // of Up next, as on the Android TV), not whichever card is under it.
  const ready = !!s.page;
  useEffect(() => {
    const button = listen.current;
    if (ready && button && !document.querySelector(".scrim")) focus(button);
  }, [ready]);
  // On the root, as the hero's elements can be drawn anew (the cover arriving): the arrow event
  // doesn't bubble, so it's caught on the way down.
  useEffect(() => {
    const el = root.current;
    if (!el) return;
    const arrow = (e: Event) => {
      if ((e as CustomEvent).detail !== "down" || e.target !== listen.current) return;
      const first = el.querySelector<HTMLElement>(".station-rows .card");
      if (!first) return;
      e.preventDefault();
      focus(first);
    };
    el.addEventListener("arrow", arrow, true);
    return () => el.removeEventListener("arrow", arrow, true);
  }, []);

  const page = s.page;
  if (!page) {
    return (
      <div class="screen station" ref={root}>
        {s.error ? <p class="error pad">{s.error}</p> : null}
      </div>
    );
  }

  const on = s.later?.on ?? null;
  const show = s.later?.show ?? null;
  const later = s.later?.rows ?? [];
  const nowServer = Date.now() + skew;
  const coming = page.comingUp.filter((c) => c.startMs > nowServer);
  const cover = on?.imageUri || page.station.imageUri;
  const time = (serverMs: number) => clockTime(serverMs - skew);
  const tunedIn = m.current?.live?.stationId === id;
  const mode = !tunedIn ? "listen" : m.behindLive ? "behind" : m.playing ? "listening" : "paused";
  const trackCount = later.filter((r) => r.kind === "Track").length;
  let trackIndex = 0;

  function act() {
    if (mode === "behind") music.jumpToLive();
    else if (mode === "listening") music.pause();
    else if (mode === "paused") music.resume();
    else playAndShow("stationQueue", { stationId: id });
  }

  return (
    <div class="screen station" ref={root}>
      <img class="station-blur" src={cover} alt="" style={cover ? undefined : { visibility: "hidden" }} />
      <div class="station-hero">
        <img class="cover" src={cover} alt="" style={cover ? undefined : { visibility: "hidden" }} />
        <div class="station-text">
          <p class="station-line">
            {on && <span class="on-air">ON AIR</span>}
            {[page.station.name, show ? `${show.name} until ${time(show.endMs)}` : ""].filter((x) => x).join(" · ")}
          </p>
          <h1>{on ? on.title : page.station.description || page.station.name}</h1>
          {on && <p class="station-artist">{on.artist}</p>}
          {on && (
            <div class="station-progress">
              <div class="seek-track">
                <div class="seek-done" style={{ width: `${Math.max(0, Math.min(1, (nowServer - on.startMs) / (on.endMs - on.startMs))) * 100}%` }} />
              </div>
              <span class="muted">until {time(on.endMs)}</span>
            </div>
          )}
          <div class="buttons" data-group>
            <button ref={listen} data-arrows="all" class={`button with-icon focusable${mode === "listening" ? "" : " primary"}`} tabIndex={-1} onClick={act}>
              <Icon name={mode === "behind" ? "next" : mode === "listening" ? "playing" : "play"} filled />
              {mode === "behind" ? "Jump to Live" : mode === "listening" ? "Listening" : mode === "paused" ? "Resume" : "Listen"}
            </button>
          </div>
        </div>
      </div>
      <div class="station-rows">
        {later.length > 0 && (
          <section class="row">
            <h3>Up next</h3>
            <div class="cards" data-group>
              {later.map((r) => {
                if (r.kind === "Show" && r.show) {
                  return (
                    <div key={`show-${r.startMs}`} class="row-marker">
                      <div class="marker-name">{r.show.name}</div>
                      <div class="muted">{airing(r.show, skew)}</div>
                    </div>
                  );
                }
                const t = r.track!;
                const i = trackIndex++;
                return (
                  <Card
                    key={`t-${t.startMs}`}
                    card={trackCard(t, time(t.startMs))}
                    square
                    onFocus={() => {
                      if (i >= trackCount - 6) more();
                    }}
                    onOpen={() => playAndShow("trackQueue", { trackId: t.trackId })}
                    onMenu={() => setMenu(t)}
                  />
                );
              })}
            </div>
          </section>
        )}
        {coming.length > 0 && (
          <section class="row">
            <h3>Coming up</h3>
            <div class="cards" data-group>
              {coming.map((c) => (
                <Card key={`c-${c.name}-${c.startMs}`} card={tile(`c-${c.startMs}`, c.name, airing(c, skew), c.imageUri)} square />
              ))}
            </div>
          </section>
        )}
      </div>
      {menu && <TrackMenu track={menu} onClose={() => setMenu(null)} />}
    </div>
  );
}

function trackCard(t: RadioTrack, at: string): VideoCard {
  return tile(`t-${t.startMs}`, t.title, [at, t.artist].filter((x) => x).join(" · "), t.imageUri);
}

/** "Fri 6:00 – 9:00 PM", the day only when it isn't today. */
function airing(show: ShowAiring, skew: number): string {
  const start = new Date(show.startMs - skew);
  const today = start.toDateString() === new Date().toDateString();
  const day = today ? "" : `${["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"][start.getDay()]} `;
  return `${day}${clockTime(show.startMs - skew)} – ${clockTime(show.endMs - skew)}`;
}

/** A scheduled track's long press: play it alone, queue it, or ♥ it. */
function TrackMenu({ track, onClose }: { track: RadioTrack; onClose: () => void }) {
  const favorites = useWatch<string[]>("favoriteTracks");
  const favorite = !!track.etag && !!favorites && favorites.indexOf(track.etag) >= 0;
  const queue = (last: boolean) => {
    onClose();
    void core.call<MusicQueue>("trackQueue", { trackId: track.trackId }).then((q) => q.items[0] && music.enqueue([q.items[0]], last), () => {});
  };
  return (
    <Dialog title={track.title} onCancel={onClose}>
      <p class="muted">{[track.artist, track.album].filter((x) => x).join(" · ")}</p>
      <div class="buttons">
        <button class="button primary with-icon focusable" tabIndex={-1} onClick={() => { onClose(); playAndShow("trackQueue", { trackId: track.trackId }); }}><Icon name="play" />Play</button>
        <button class="button with-icon focusable" tabIndex={-1} onClick={() => queue(false)}><Icon name="playNext" />Play Next</button>
        <button class="button with-icon focusable" tabIndex={-1} onClick={() => queue(true)}><Icon name="addToQueue" />Add to Queue</button>
        {track.etag && (
          <button
            class="button with-icon focusable"
            tabIndex={-1}
            onClick={() => {
              onClose();
              void core.call("setTrackFavorite", { etag: track.etag, favorite: !favorite }).catch(() => {});
            }}
          >
            <Icon name="favorite" filled={favorite} />{favorite ? "Unfavorite" : "Favorite"}
          </button>
        )}
      </div>
    </Dialog>
  );
}
