// Music, radio and podcasts on one <audio> element (phase 0: a second one pauses the first),
// ported from the Linux app's Player (linux/src/core/Player.cpp): the queue, the shared
// ListenSession told what plays (it reports listens and Track Activity), Recently Played's
// place, podcast episodes' positions, live streams' ICY titles (icy.ts), a stream's other
// sources (RADIO-2) and live stations' schedules (the shared LiveRadio rules, via the core).
// The TV joins tracks with a short gap (phase 0: about 740 ms): no gapless.

import { useEffect, useState } from "preact/hooks";
import { core } from "../core";
import { followIcy, splitStreamTitle } from "./icy";
import { streamUrl } from "./stream";

export interface LiveSlot {
  stationId: string;
  stationName: string;
  show: string;
  startMs: number;
  endMs: number;
  skewMs: number;
}

export interface QueueItem {
  title: string;
  artist: string;
  album: string;
  imageUri: string;
  backgroundUri: string;
  uri: string;
  /** "" for radio streams; an episode's GUID for podcasts. */
  etag: string;
  podcast: boolean;
  live: LiveSlot | null;
  fallbackUris: string[];
}

export interface MusicQueue {
  title: string;
  creator: string;
  imageUri: string;
  items: QueueItem[];
  startIndex: number;
  startPositionMs: number;
  location: string;
}

export type Repeat = "off" | "all" | "one";

export interface MusicState {
  items: QueueItem[];
  queueTitle: string;
  index: number;
  current: QueueItem | null;
  playing: boolean;
  /** ms */
  position: number;
  duration: number;
  /** A stream with no end (radio). */
  live: boolean;
  /** A live station's track: play / pause only. */
  liveRadio: boolean;
  behindLive: boolean;
  streamTitle: string;
  /** What to show: the ICY song over the station when there is one. */
  title: string;
  subtitle: string;
  repeat: Repeat;
  /** PLAY-12: the item that couldn't play, said plainly; cleared by the next that does. */
  error: string | null;
}

/** A presigned URL is good for 15 minutes; one resolved ahead is used within 10. */
const urlTtlMs = 10 * 60_000;

class MusicPlayer {
  private audio = new Audio();
  private items: QueueItem[] = [];
  private queueTitle = "";
  private index = -1;
  private generation = 0;
  private historyId = "";
  private paused = true;
  private idle = true;
  private playing = false;
  private position = 0;
  private duration = 0;
  private streamTitle = "";
  private repeat: Repeat = "off";
  private repeatRestored = false;
  private behindLive = false;
  private livePausedAt = 0;
  private liveFetching = false;
  private error: string | null = null;
  private stopIcy: (() => void) | null = null;
  private ticker = 0;
  private savedAt = 0;
  private episodeSavedAt = 0;
  private resolved = new Map<string, { url: string; at: number }>();
  private listeners = new Set<() => void>();
  private snapshot: MusicState = this.makeState();
  private lastPositionEmit = 0;

  constructor() {
    const a = this.audio;
    a.preload = "auto";
    a.addEventListener("playing", () => {
      this.paused = false;
      this.idle = false;
      this.livePaused(false);
      this.updatePlaying();
    });
    a.addEventListener("pause", () => {
      if (a.ended) return;
      this.paused = true;
      this.livePaused(true);
      this.updatePlaying();
    });
    a.addEventListener("timeupdate", () => {
      this.position = a.currentTime * 1000;
      // About once a second is enough for the screens (the TV's CPU).
      const now = Date.now();
      if (now - this.lastPositionEmit >= 900) {
        this.lastPositionEmit = now;
        this.emit();
      }
    });
    a.addEventListener("durationchange", () => {
      this.duration = Number.isFinite(a.duration) && !this.isStream() ? a.duration * 1000 : 0;
      this.emit();
    });
    a.addEventListener("ended", () => this.ended());
    a.addEventListener("error", () => this.failed());
    core.watch<{ repeatAll: boolean }>("settings", (s) => this.restoreRepeat(s));
  }

  // ---- What the screens see ----

  state(): MusicState {
    return this.snapshot;
  }

  subscribe(listener: () => void): () => void {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  }

  private emit() {
    this.snapshot = this.makeState();
    this.listeners.forEach((l) => l());
  }

  private current(): QueueItem | null {
    return this.items[this.index] ?? null;
  }

  private makeState(): MusicState {
    const item = this.items?.[this.index] ?? null;
    const song = this.streamTitle ? splitStreamTitle(this.streamTitle) : null;
    const title = !this.streamTitle ? item?.title ?? "" : song ? song.title : this.streamTitle;
    const subtitle = !this.streamTitle ? item?.artist ?? "" : song ? `${song.artist} · ${item?.title ?? ""}` : item?.title ?? "";
    return {
      items: this.items ?? [],
      queueTitle: this.queueTitle,
      index: this.index,
      current: item,
      playing: this.playing,
      position: this.position,
      duration: this.duration,
      live: !!item && item.etag === "" && !this.idle,
      liveRadio: !!item?.live,
      behindLive: this.behindLive,
      streamTitle: this.streamTitle,
      title,
      subtitle,
      repeat: this.repeat,
      error: this.error,
    };
  }

  // ---- Playing ----

  /** Plays [queue] from its start track (and position), or from [start] when given. */
  play(queue: MusicQueue, start?: number) {
    this.saveProgress();
    this.saveEpisode();
    if (this.repeat === "one") this.setRepeat(this.savedRepeat);
    const generation = ++this.generation;
    const index = start ?? queue.startIndex ?? 0;
    const seconds = start != null ? 0 : (queue.startPositionMs ?? 0) / 1000;
    if (index < 0 || index >= queue.items.length) return;
    this.historyId = "";
    this.behindLive = false;
    this.livePausedAt = 0;
    void core.call<string>("recordPlayed", { queue }).then(
      (id) => {
        if (generation === this.generation) this.historyId = id;
      },
      () => {},
    );
    this.items = queue.items.map((i) => ({ ...i, fallbackUris: i.fallbackUris ?? [] }));
    this.queueTitle = queue.title;
    this.load(index, seconds);
  }

  /** Adds [items] after the playing one, or at the end ([last]); plays them if nothing is queued. */
  enqueue(items: QueueItem[], last: boolean) {
    if (items.length === 0) return;
    if (this.items.length === 0) {
      this.play({ title: items[0].title, creator: "", imageUri: "", items, startIndex: 0, startPositionMs: 0, location: "" });
      return;
    }
    const at = last ? this.items.length : this.index + 1;
    this.items = [...this.items.slice(0, at), ...items, ...this.items.slice(at)];
    this.emit();
  }

  private load(index: number, seconds: number) {
    const generation = ++this.generation;
    this.index = index;
    this.idle = false;
    this.position = seconds * 1000;
    this.duration = 0;
    this.streamTitle = "";
    this.stopIcy?.();
    this.stopIcy = null;
    this.episodeSavedAt = Date.now(); // an episode's first save comes 10 s in
    this.report("listenTrack", { item: this.current() });
    this.emit();
    const item = this.current();
    if (!item) return;
    void this.urlFor(item).then(
      (url) => {
        if (generation !== this.generation) return;
        const a = this.audio;
        a.loop = this.repeat === "one";
        a.src = url;
        if (seconds > 0) {
          a.addEventListener("loadedmetadata", () => (a.currentTime = seconds), { once: true });
        }
        void a.play().catch(() => {});
        if (item.etag === "") this.stopIcy = followIcy(url, (title) => this.streamTitleChanged(title));
        if (item.live) this.liveStarted(seconds);
        this.prefetch(index + 1);
      },
      () => {
        if (generation === this.generation) this.failed();
      },
    );
  }

  /** The item's playable URL: the server's streams resolved to their presigned address. */
  private async urlFor(item: QueueItem): Promise<string> {
    const kept = this.resolved.get(item.uri);
    if (kept && Date.now() - kept.at < urlTtlMs) return kept.url;
    // Radio streams play from where they are; a podcast episode from its feed's address, which
    // the server's location redirects to (a fetch can't read a redirect to another site: no CORS).
    const direct = item.podcast ? await core.call<string | null>("episodeUrl", { uri: item.uri }).catch(() => null) : null;
    const url = item.etag === "" ? item.uri : direct || (await streamUrl(item.uri));
    this.resolved.set(item.uri, { url, at: Date.now() });
    return url;
  }

  /** The next track's address ahead of time, to shorten the gap between tracks. */
  private prefetch(index: number) {
    const item = this.items[index];
    if (item && item.etag !== "" && !item.live) void this.urlFor(item).catch(() => {});
  }

  togglePlay() {
    if (this.playing) this.pause();
    else this.resume();
  }

  resume() {
    if (this.items.length === 0) return;
    // Played to the end: the last item again; stopped at an error: that one again.
    if (this.idle || this.error) this.load(Math.max(0, Math.min(this.index, this.items.length - 1)), this.error && !this.current()?.live ? this.position / 1000 : 0);
    else void this.audio.play().catch(() => {});
  }

  pause() {
    this.audio.pause();
  }

  next() {
    if (this.current()?.live) return;
    if (this.index + 1 < this.items.length) this.skipTo(this.index + 1);
  }

  previous() {
    if (this.current()?.live) return;
    if (this.position > 3000 || this.index <= 0) this.seek(0);
    else this.skipTo(this.index - 1);
  }

  skipTo(index: number) {
    if (this.current()?.live) return;
    if (index < 0 || index >= this.items.length) return;
    this.saveEpisode();
    this.load(index, 0);
  }

  seek(ms: number) {
    if (this.current()?.live || this.isStream()) return;
    const to = Math.max(0, Math.min(ms, this.duration > 0 ? this.duration - 500 : ms));
    this.audio.currentTime = to / 1000;
    this.position = to;
    this.emit();
  }

  /** Back 10 s / ahead 30 s (podcasts, and the remote's rewind and fast-forward). */
  skipBy(ms: number) {
    this.seek(this.position + ms);
  }

  cycleRepeat() {
    this.setRepeat(this.repeat === "off" ? "all" : this.repeat === "all" ? "one" : "off");
  }

  private savedRepeat: Repeat = "off";

  private setRepeat(mode: Repeat) {
    if (mode === this.repeat) return;
    this.repeat = mode;
    this.audio.loop = mode === "one";
    // Off and All are kept for later queues and launches; One lasts for this queue.
    if (mode !== "one" && mode !== this.savedRepeat) {
      this.savedRepeat = mode;
      this.report("setSettings", { repeatAll: mode === "all" });
    }
    this.emit();
  }

  private restoreRepeat(settings: { repeatAll: boolean } | null) {
    if (!settings) return;
    this.savedRepeat = settings.repeatAll ? "all" : "off";
    if (this.repeatRestored) return;
    this.repeatRestored = true;
    this.setRepeat(this.savedRepeat);
  }

  /** Signing out, or nothing left to play. */
  stop() {
    this.saveProgress();
    this.saveEpisode();
    ++this.generation;
    this.audio.pause();
    this.audio.removeAttribute("src");
    this.audio.load();
    this.stopIcy?.();
    this.stopIcy = null;
    this.items = [];
    this.queueTitle = "";
    this.index = -1;
    this.idle = true;
    this.historyId = "";
    this.streamTitle = "";
    this.behindLive = false;
    this.livePausedAt = 0;
    this.error = null;
    this.report("listenTrack", { item: null });
    this.updatePlaying();
    this.emit();
  }

  // ---- What happens ----

  private isStream(): boolean {
    const item = this.current();
    return !!item && item.etag === "";
  }

  private updatePlaying() {
    const playing = !this.paused && !this.idle && this.items.length > 0;
    if (playing === this.playing) return;
    this.playing = playing;
    if (playing) this.error = null;
    this.report("listenPlaying", { playing, durationMs: Math.round(this.duration) });
    clearInterval(this.ticker);
    if (playing) {
      this.ticker = window.setInterval(() => this.tick(), 1000);
    } else {
      this.saveProgress();
      this.saveEpisode();
    }
    this.emit();
  }

  private tick() {
    this.report("listenTick", { durationMs: Math.round(this.duration) });
    const now = Date.now();
    if (now - this.savedAt > 5000) this.saveProgress();
    if (now - this.episodeSavedAt > 10_000) this.saveEpisode();
  }

  private ended() {
    const item = this.current();
    // An episode played to its end is complete.
    if (item?.podcast && this.duration > 0) {
      this.report("reportProgress", { etag: item.etag, positionMs: Math.round(this.duration), durationMs: Math.round(this.duration) });
    }
    if (this.index + 1 < this.items.length) {
      this.load(this.index + 1, 0); // a live track checks the schedule as it loads
    } else if (this.repeat === "all" && this.items.length > 0 && !item?.live) {
      this.load(0, 0);
    } else {
      // Played to the end: stay on the last item.
      this.idle = true;
      this.paused = true;
      this.updatePlaying();
      this.emit();
    }
  }

  private failed() {
    const index = this.index;
    const item = this.current();
    if (!item) return;
    // A stream tries its other locations first (RADIO-2).
    if (item.fallbackUris.length > 0) {
      const [uri, ...rest] = item.fallbackUris;
      this.items = this.items.map((it, i) => (i === index ? { ...it, uri, fallbackUris: rest } : it));
      this.load(index, 0);
      return;
    }
    this.report("listenStopped", {});
    const code = this.audio.error?.code;
    this.error =
      code === 4
        ? `Can't play “${item.title}”: the TV can't play its format.`
        : `Can't play “${item.title}”: it couldn't be fetched.`;
    // Stops there, saying why (the user's choice: going on with the next ran a podcast's
    // every episode into the same error); play tries it again.
    this.paused = true;
    this.updatePlaying();
    this.emit();
  }

  private streamTitleChanged(title: string) {
    if (!title || title === this.streamTitle) return;
    this.streamTitle = title;
    const item = this.current();
    this.report("listenStreamTitle", { title });
    this.report("streamSongHeard", { station: item?.title ?? "", imageUri: item?.imageUri ?? "", title });
    this.emit();
  }

  /** Where Recently Played resumes this queue (a live stream starts afresh). */
  private saveProgress() {
    if (!this.historyId || this.index < 0) return;
    this.savedAt = Date.now();
    this.report("playedProgress", {
      id: this.historyId,
      index: this.index,
      positionMs: this.isStream() ? 0 : Math.round(this.position),
    });
  }

  /** Where a podcast episode got to (music tracks are left to the listen session). */
  private saveEpisode() {
    const item = this.current();
    if (!item?.podcast || !item.etag || this.position <= 0) return;
    this.episodeSavedAt = Date.now();
    this.report("reportProgress", { etag: item.etag, positionMs: Math.round(this.position), durationMs: Math.round(this.duration) });
  }

  private report(name: string, args: object) {
    void core.call(name, args).catch(() => {});
  }

  // ---- Live radio (the shared LiveRadio rules, through the core) ----

  private liveStarted(seconds: number) {
    const slot = this.current()?.live;
    if (!slot) return;
    const generation = this.generation;
    const index = this.index;
    void core
      .call<{ action: string; positionMs?: number }>("liveCheck", {
        slot,
        positionMs: Math.round(seconds * 1000),
        behindLive: this.behindLive,
      })
      .then((result) => {
        if (generation !== this.generation || index !== this.index) return;
        if (result.action === "jump") return this.jumpToLive();
        if (result.action === "seek" && result.positionMs != null) this.audio.currentTime = result.positionMs / 1000;
        this.fetchMoreLive();
      }, () => {});
  }

  private livePaused(paused: boolean) {
    const slot = this.current()?.live;
    if (!slot || this.idle) return;
    if (paused) {
      if (this.livePausedAt === 0) this.livePausedAt = Date.now();
      return;
    }
    if (this.livePausedAt === 0) return;
    this.livePausedAt = 0;
    const generation = this.generation;
    void core.call<{ action: string }>("liveResume", { slot, positionMs: Math.round(this.position) }).then((result) => {
      if (generation !== this.generation) return;
      if (result.action === "jump") this.jumpToLive();
      else if (result.action === "behind") {
        this.behindLive = true;
        this.emit();
      }
    }, () => {});
  }

  private fetchMoreLive() {
    if (this.liveFetching) return;
    const live = this.items.filter((i) => i.live);
    if (live.length === 0) return;
    this.liveFetching = true;
    const generation = this.generation;
    void core.call<QueueItem[]>("liveMore", { items: live }).then(
      (more) => {
        this.liveFetching = false;
        // A failure plays on; the next track asks again.
        if (generation !== this.generation || this.items.length === 0) return;
        let added = false;
        for (const item of more) {
          const last = this.items[this.items.length - 1].live;
          if (!item.live || !last || item.live.stationId !== last.stationId || item.live.startMs <= last.startMs) continue;
          this.items = [...this.items, { ...item, fallbackUris: item.fallbackUris ?? [] }];
          added = true;
        }
        if (added) this.emit();
      },
      () => {
        this.liveFetching = false;
      },
    );
  }

  /** Tunes in to the playing live station again, at what's on now. */
  jumpToLive() {
    const slot = this.current()?.live;
    if (!slot) return;
    const generation = this.generation;
    void core.call<MusicQueue | null>("stationQueue", { stationId: slot.stationId }).then((queue) => {
      if (generation !== this.generation || !queue) return;
      this.behindLive = false;
      this.livePausedAt = 0;
      this.play(queue);
    }, () => {});
  }
}

export const music = new MusicPlayer();

/** The music player's state, kept current. */
export function useMusic(): MusicState {
  const [state, setState] = useState(music.state());
  useEffect(() => {
    setState(music.state());
    return music.subscribe(() => setState(music.state()));
  }, []);
  return state;
}

/** Plays what a queue call answers ("albumQueue" {albumId, startIndex}…). */
export async function playQueue(name: string, args: object, shuffled = false): Promise<void> {
  const queue = await core.call<MusicQueue>(name, args);
  if (shuffled) {
    const items = [...queue.items];
    for (let i = items.length - 1; i > 0; i--) {
      const j = Math.floor(Math.random() * (i + 1));
      [items[i], items[j]] = [items[j], items[i]];
    }
    music.play({ ...queue, items, startIndex: 0, startPositionMs: 0 });
  } else {
    music.play(queue);
  }
}
