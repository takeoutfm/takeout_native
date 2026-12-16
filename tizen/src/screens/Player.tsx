import { useEffect, useRef, useState } from "preact/hooks";
import { core, isCallError } from "../core";
import { focus, focusFirst, pushScope } from "../focus";
import { interceptKeys, onBack } from "../keys";
import { close, replace } from "../nav";
import { onTv, setScreenSaver, type Key } from "../platform";
import { AvPlayEngine } from "../player/avplay";
import { music } from "../player/music";
import { pickAudio, pickSubtitles, preferredAudioLanguage, subtitlePick } from "../player/choices";
import { cleanCue } from "../player/cues";
import type { Engine, EngineAudioTrack, EngineTextTrack } from "../player/engine";
import { HtmlVideoEngine } from "../player/html";
import { languageCode, languageName } from "../player/languages";
import { streamUrl } from "../player/stream";
import { episodeLabel, type VideoDetails } from "../types";
import { Dialog } from "../ui/Dialog";

/** The shared labels for an audio track (TRACKS-2). */
interface AudioLabel {
  title: string;
  detail: string;
}

const backMs = 10_000;
const aheadMs = 30_000;
const hideAfterMs = 4000;
const saveEveryMs = 10_000;

type Menu = "audio" | "subtitles" | null;

/**
 * The video player (VIDEO and TRACKS rules), full screen over the app: resumes where the title
 * was left (or starts over), plays the best audio track and the subtitle language picked last,
 * saves progress every 10 s while playing, on pause and on leaving, reopens a stream whose URL
 * expired where it was, and goes on to a series' next episode. The controls fade after a few
 * seconds without a key; then Left and Right skip, and any other key brings them back.
 */
export function Player({ id, startOver }: { id: string; startOver: boolean }) {
  const page = useRef<HTMLDivElement>(null);
  const video = useRef<HTMLVideoElement>(null);
  const engine = useRef<Engine | null>(null);
  const [details, setDetails] = useState<VideoDetails | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [loading, setLoading] = useState(true);
  const [playing, setPlaying] = useState(false);
  const [position, setPosition] = useState(0);
  const [duration, setDuration] = useState(0);
  const [controls, setControls] = useState(true);
  const [cue, setCue] = useState("");
  const [menu, setMenu] = useState<Menu>(null);
  const [audio, setAudio] = useState<{ tracks: EngineAudioTrack[]; labels: AudioLabel[] }>({ tracks: [], labels: [] });
  const [texts, setTexts] = useState<EngineTextTrack[]>([]);
  const [subtitle, setSubtitle] = useState<number | null>(null);

  // What the callbacks need now, not when they were made.
  const state = useRef({
    details: null as VideoDetails | null,
    played: false,
    position: 0,
    subtitlesOn: true,
    subtitleIndex: null as number | null,
    audioIndex: null as number | null,
    reopening: false,
    hideTimer: 0,
    cueTimer: 0,
    controls: true,
  });

  function save() {
    const s = state.current;
    const e = engine.current;
    if (!s.details || !s.played || !e) return;
    const durationMs = e.duration();
    if (durationMs <= 0) return;
    void core.call("reportProgress", {
      etag: s.details.etag,
      positionMs: Math.round(s.position),
      durationMs: Math.round(durationMs),
    }).catch(() => {});
  }

  function showControls() {
    const s = state.current;
    s.controls = true;
    setControls(true);
    clearTimeout(s.hideTimer);
    s.hideTimer = window.setTimeout(() => {
      if (engine.current?.playing() && !menuOpen.current) {
        s.controls = false;
        setControls(false);
      }
    }, hideAfterMs);
  }
  const menuOpen = useRef(false);
  menuOpen.current = menu !== null;

  /** Leaves the player; closing it saves where it was (the effect's cleanup). */
  function leave() {
    close();
  }

  function playPause() {
    const e = engine.current;
    if (!e) return;
    if (e.playing()) {
      e.pause();
      setPlaying(false);
      save();
    } else {
      e.play();
      setPlaying(true);
    }
    showControls();
  }

  async function skip(ms: number) {
    const e = engine.current;
    if (!e) return;
    const to = Math.min(Math.max(0, e.position() + ms), Math.max(0, e.duration() - 1000));
    state.current.position = to;
    setPosition(to);
    await e.seek(to);
  }

  /** Another episode, from its start (VIDEO-6); this one's place is saved as the page goes. */
  function next(episodeId: string | null | undefined) {
    if (!episodeId) return;
    replace({ kind: "player", id: episodeId, startOver: true });
  }

  /** Audio and subtitles once playing: the best audio track and the language picked last. */
  async function chooseTracks(firstOpen: boolean) {
    const e = engine.current;
    const s = state.current;
    if (!e) return;
    const audioTracks = e.audioTracks();
    const textTracks = e.textTracks();
    setTexts(textTracks);
    if (!firstOpen) {
      // Reopened (TRACKS-11): what was playing, by the same indexes (the same file).
      if (s.audioIndex != null) e.selectAudio(s.audioIndex);
      if (s.subtitlesOn && s.subtitleIndex != null) e.selectText(s.subtitleIndex);
      return;
    }
    // TRACKS-6: the first subtitle track in the language picked last; never picked (or none
    // in it), the title's own. AVPlay says nothing of forced or bitmap tracks, so the first is it.
    const pick = subtitlePick();
    s.subtitlesOn = pick !== "off";
    if (pick && pick !== "off" && textTracks.length > 0) {
      const index = await core
        .call<number | null>("subtitleTrack", {
          tracks: textTracks.map((t) => ({ id: t.index, language: languageCode(t.language) })),
          language: pick,
        })
        .catch(() => null);
      if (index != null && engine.current === e) {
        e.selectText(index);
        s.subtitleIndex = index;
        setSubtitle(index);
      }
    }
    if (audioTracks.length === 0) return;
    // TRACKS-2, TRACKS-5: the shared labels and the best track.
    const result = await core
      .call<{ labels: AudioLabel[]; best: number }>("audioTracks", {
        tracks: audioTracks.map((t) => ({
          codec: t.codec,
          channels: t.channels,
          language: t.language,
          languageName: languageName(t.language),
        })),
        preferredLanguage: preferredAudioLanguage(),
      })
      .catch(() => null);
    if (!result || engine.current !== e) return;
    setAudio({ tracks: audioTracks, labels: result.labels });
    if (audioTracks.length > 1 && result.best >= 0) {
      e.selectAudio(audioTracks[result.best].index);
      s.audioIndex = audioTracks[result.best].index;
    } else {
      s.audioIndex = e.selectedAudio();
    }
  }

  /** Opens [videoUri] at [startMs] and plays; [firstOpen] when it's a new title, not a reopen. */
  async function openAt(videoUri: string, startMs: number, firstOpen: boolean) {
    const e = engine.current!;
    const s = state.current;
    setLoading(true);
    const url = await streamUrl(videoUri);
    await e.open(url, startMs, {
      time: (ms) => {
        s.position = ms;
        setPosition(ms);
        if (!s.played && ms > startMs) s.played = true; // VIDEO-2: it really started
      },
      ended: () => {
        // VIDEO-6 (leaving, or the next episode, saves where this one ended): an episode goes on to the next; anything else leaves the player.
        const nextId = s.details?.nextEpisodeId;
        if (nextId) next(nextId);
        else close();
      },
      error: (message, connection) => {
        if (connection && s.played && !s.reopening) void reopen();
        else {
          setError(plainly(message));
          setPlaying(false);
        }
      },
      buffering: (on) => setLoading(on),
      subtitle: (text, durationMs) => {
        if (!s.subtitlesOn) return;
        clearTimeout(s.cueTimer);
        setCue(cleanCue(text));
        s.cueTimer = window.setTimeout(() => setCue(""), durationMs > 0 ? durationMs : 4000);
      },
    });
    setDuration(e.duration());
    e.play();
    setPlaying(true);
    setLoading(false);
    showControls();
    await chooseTracks(firstOpen);
  }

  /** The stream's URL expired (a long pause): resolve it again and go on where it was. */
  async function reopen() {
    const s = state.current;
    if (!s.details) return;
    s.reopening = true;
    try {
      await openAt(s.details.videoUri, s.position, false);
    } catch (e) {
      setError(plainly(String(e)));
    } finally {
      s.reopening = false;
    }
  }

  // The title: details, where to start, the stream.
  useEffect(() => {
    engine.current = onTv ? new AvPlayEngine() : new HtmlVideoEngine(video.current!);
    const s = state.current;
    // A new title (the next episode reuses this page).
    Object.assign(s, { details: null, played: false, position: 0, subtitleIndex: null, audioIndex: null });
    setDetails(null);
    setError(null);
    setPosition(0);
    setDuration(0);
    setCue("");
    setAudio({ tracks: [], labels: [] });
    setTexts([]);
    setSubtitle(null);
    let live = true;
    setScreenSaver(false);
    document.documentElement.classList.add("video");
    music.pause(); // a video pauses the music, which stays paused (tv.md)
    (async () => {
      const d = await core.call<VideoDetails>("videoDetails", { id });
      if (!live) return;
      if (!d.videoUri) {
        setError("The server has no playable file for this title.");
        return;
      }
      s.details = d;
      setDetails(d);
      const startMs = startOver ? 0 : await core.call<number>("resumePositionMs", { etag: d.etag }).catch(() => 0);
      if (!live) return;
      await openAt(d.videoUri, startMs ?? 0, true);
    })().catch((e) => {
      if (live) setError(isCallError(e) ? `Can't load this title: ${e.message || e.kind}.` : plainly(String(e)));
    });
    return () => {
      live = false;
      save();
      clearTimeout(s.hideTimer);
      clearTimeout(s.cueTimer);
      engine.current?.close();
      engine.current = null;
      setScreenSaver(true);
      document.documentElement.classList.remove("video");
    };
  }, [id]);

  // VIDEO-1: every 10 s while playing.
  useEffect(() => {
    if (!playing) return;
    const timer = setInterval(save, saveEveryMs);
    return () => clearInterval(timer);
  }, [playing]);

  // Hidden (Art Mode stops all scripts): save, and let AVPlay let go; back, carry on.
  useEffect(() => {
    const seen = () => {
      const e = engine.current;
      if (!e) return;
      if (document.hidden) {
        save();
        e.suspend();
        setPlaying(false);
      } else {
        e.restore();
        showControls();
      }
    };
    document.addEventListener("visibilitychange", seen);
    return () => document.removeEventListener("visibilitychange", seen);
  }, []);

  // The arrows stay in the player; the remote's keys.
  useEffect(() => {
    const pop = pushScope(page.current!);
    const unback = onBack(() => {
      leave();
      return true;
    });
    const unkeys = interceptKeys((key: Key) => {
      if (menuOpen.current) return false;
      switch (key) {
        case "playPause":
          playPause();
          return true;
        case "play":
          if (!engine.current?.playing()) playPause();
          return true;
        case "pause":
          if (engine.current?.playing()) playPause();
          return true;
        case "stop":
          leave();
          return true;
        case "rewind":
          void skip(-backMs);
          showControls();
          return true;
        case "fastForward":
          void skip(aheadMs);
          showControls();
          return true;
        case "previous":
          next(state.current.details?.previousEpisodeId);
          return true;
        case "next":
          next(state.current.details?.nextEpisodeId);
          return true;
        case "back":
          return false;
      }
      // Hidden controls: Left and Right skip; any other key brings them back, on play/pause.
      if (!state.current.controls) {
        if (key === "left") void skip(-backMs);
        else if (key === "right") void skip(aheadMs);
        showControls();
        if (key !== "left" && key !== "right") {
          const button = page.current?.querySelector<HTMLElement>(".play-pause");
          if (button) focus(button);
        }
        return true;
      }
      showControls();
      return false;
    });
    focusFirst(page.current!);
    return () => {
      unkeys();
      unback();
      pop();
    };
  }, []);

  // The seek bar: Left and Right skip while it has focus.
  const bar = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = bar.current;
    if (!el) return;
    const arrow = (e: Event) => void skip((e as CustomEvent).detail === "left" ? -backMs : aheadMs);
    el.addEventListener("arrow", arrow);
    return () => el.removeEventListener("arrow", arrow);
  }, [details]);

  // Once the controls show, the play button has focus.
  useEffect(() => {
    if (!details && !error) return;
    const button = page.current?.querySelector<HTMLElement>(error ? ".error-back" : ".play-pause");
    if (button) focus(button);
  }, [details, error]);

  function chooseAudio(track: EngineAudioTrack) {
    engine.current?.selectAudio(track.index);
    state.current.audioIndex = track.index;
    pickAudio(track.language);
    setMenu(null);
  }

  function chooseSubtitle(track: EngineTextTrack | null) {
    const e = engine.current;
    const s = state.current;
    setMenu(null);
    if (!e) return;
    pickSubtitles(track ? track.language : null);
    if (!track) {
      s.subtitlesOn = false;
      s.subtitleIndex = null;
      setSubtitle(null);
      setCue("");
      return;
    }
    // Chosen while paused, AVPlay's cues come blank (phase 0): play first.
    if (!e.playing()) {
      e.play();
      setPlaying(true);
    }
    e.selectText(track.index);
    s.subtitlesOn = true;
    s.subtitleIndex = track.index;
    setSubtitle(track.index);
  }

  const episode = details?.episode;
  const title = episode ? episode.seriesTitle : details?.title ?? "";
  const subtitleLine = episode ? `${episodeLabel(episode)} · ${episode.name}` : details?.year ?? "";
  const fraction = duration > 0 ? Math.min(position / duration, 1) : 0;
  const selectedAudio = state.current.audioIndex;

  return (
    <div class="player" ref={page}>
      {onTv ? (
        <object class="av" type="application/avplayer" />
      ) : (
        <video class="av" ref={video} />
      )}
      {cue && <div class={controls ? "cue raised" : "cue"}>{cue}</div>}
      {loading && !error && <div class="spinner" />}
      {error ? (
        <div class="player-error">
          <h2>{title || "Can't play this"}</h2>
          <p>{error}</p>
          <div class="buttons">
            <button class="button focusable error-back" tabIndex={-1} onClick={leave}>
              Back
            </button>
          </div>
        </div>
      ) : (
        <div class={controls ? "controls" : "controls hidden"}>
          <div class="player-top">
            <h2>{title}</h2>
            <p class="muted">{subtitleLine}</p>
          </div>
          <div class="player-bottom">
            <div class="seek focusable" tabIndex={-1} data-arrows ref={bar}>
              <div class="seek-track">
                <div class="seek-done" style={{ width: `${fraction * 100}%` }} />
              </div>
              <div class="seek-times">
                <span>{time(position)}</span>
                <span>{duration > 0 ? `-${time(duration - position)}` : ""}</span>
              </div>
            </div>
            <div class="player-buttons">
              {details?.previousEpisodeId && (
                <button class="button focusable" tabIndex={-1} onClick={() => next(details.previousEpisodeId)}>Previous</button>
              )}
              <button class="button focusable" tabIndex={-1} onClick={() => void skip(-backMs)}>−10 s</button>
              <button class="button primary focusable play-pause" tabIndex={-1} onClick={playPause}>
                {playing ? "Pause" : "Play"}
              </button>
              <button class="button focusable" tabIndex={-1} onClick={() => void skip(aheadMs)}>+30 s</button>
              {details?.nextEpisodeId && (
                <button class="button focusable" tabIndex={-1} onClick={() => next(details.nextEpisodeId)}>Next episode</button>
              )}
              <span class="spacer" />
              {audio.tracks.length > 1 && (
                <button class="button focusable" tabIndex={-1} onClick={() => setMenu("audio")}>Audio</button>
              )}
              {texts.length > 0 && (
                <button class="button focusable" tabIndex={-1} onClick={() => setMenu("subtitles")}>Subtitles</button>
              )}
            </div>
          </div>
        </div>
      )}
      {menu === "audio" && (
        <Dialog title="Audio" onCancel={() => setMenu(null)}>
          <div class="choices">
            {audio.tracks.map((t, i) => {
              const label = audio.labels[i];
              return (
                <button key={t.index} class={`choice focusable${t.index === selectedAudio ? " chosen" : ""}`} tabIndex={-1} onClick={() => chooseAudio(t)}>
                  {label ? [label.title, label.detail].filter((x) => x).join(" — ") : `Track ${i + 1}`}
                </button>
              );
            })}
          </div>
        </Dialog>
      )}
      {menu === "subtitles" && (
        <Dialog title="Subtitles" onCancel={() => setMenu(null)}>
          <div class="choices">
            <button class={`choice focusable${subtitle === null ? " chosen" : ""}`} tabIndex={-1} onClick={() => chooseSubtitle(null)}>Off</button>
            {subtitleLabels(texts).map((label, i) => {
              const t = texts[i];
              return (
                <button key={t.index} class={`choice focusable${t.index === subtitle ? " chosen" : ""}`} tabIndex={-1} onClick={() => chooseSubtitle(t)}>
                  {label}
                </button>
              );
            })}
          </div>
        </Dialog>
      )}
    </div>
  );
}

/**
 * The subtitle menu's labels: the language, numbered when a language has several tracks
 * ("English 1", "English 2"): AVPlay gives nothing else to tell them apart.
 */
function subtitleLabels(tracks: EngineTextTrack[]): string[] {
  const names = tracks.map((t, i) => languageName(t.language) ?? `Track ${i + 1}`);
  const seen: Record<string, number> = {};
  return names.map((name) => {
    if (names.filter((n) => n === name).length < 2) return name;
    seen[name] = (seen[name] ?? 0) + 1;
    return `${name} ${seen[name]}`;
  });
}

function time(ms: number): string {
  const s = Math.max(0, Math.floor(ms / 1000));
  const two = (n: number) => String(n).padStart(2, "0");
  const h = Math.floor(s / 3600);
  return h > 0 ? `${h}:${two(Math.floor(s / 60) % 60)}:${two(s % 60)}` : `${Math.floor(s / 60)}:${two(s % 60)}`;
}

/** AVPlay's errors, said plainly. */
function plainly(message: string): string {
  if (message.indexOf("CONNECTION") >= 0) return "Can't reach the video. Check the network and try again.";
  if (message.indexOf("UNSUPPORTED") >= 0 || message.indexOf("NOT_SUPPORTED") >= 0) return "This TV can't play this video's format.";
  if (message.indexOf("media error 4") >= 0) return "This browser can't play this video (the TV can).";
  return `Can't play this: ${message}`;
}
