import { useEffect, useRef, useState } from "preact/hooks";
import { core } from "../core";
import { focus, focusFirst, pushScope } from "../focus";
import { interceptKeys, onBack } from "../keys";
import { close } from "../nav";
import { onTv, setScreenSaver, type Key } from "../platform";
import { AvPlayEngine } from "../player/avplay";
import { pickAudio, pickSubtitles } from "../player/choices";
import { cleanCue } from "../player/cues";
import type { Engine, EngineAudioTrack, EngineTextTrack } from "../player/engine";
import { HtmlVideoEngine } from "../player/html";
import { music } from "../player/music";
import { streamUrl } from "../player/stream";
import { chooseFirstTracks, subtitleLabels, type AudioLabel } from "../player/tracks";
import { clockTime, programTitle, timeLeft, type LiveTune } from "../types";
import { Dialog } from "../ui/Dialog";
import { Icon } from "../ui/icons";
import { IconButton } from "../ui/IconButton";

const backMs = 10_000;
const aheadMs = 30_000;
const hideAfterMs = 5000;

type Menu = "audio" | "subtitles" | null;

/**
 * The live player (LIVE-5–12), full screen: plays what's on a channel now from where it is by the
 * server's clock (the shared `tune`), then follows the schedule, tuning again at a slot's end and
 * never before (LIVE-6: the clock is checked when the timer fires). Break music plays under an
 * up-next slate on an <audio> element (AVPlay has no volume; LIVE-5's fade needs one). Pause,
 * or rewinding, puts the viewer behind live until the program ends or Jump to Live; going ahead
 * stops at live (LIVE-8). Channel ± change channels through the lineup. A movie or episode
 * watched 10 minutes keeps its place (LIVE-11: the shared liveWatch decides).
 */
export function LivePlayer({ channel: first }: { channel: string }) {
  const page = useRef<HTMLDivElement>(null);
  const video = useRef<HTMLVideoElement>(null);
  const engine = useRef<Engine | null>(null);
  const song = useRef<HTMLAudioElement | null>(null);
  const [tuned, setTuned] = useState<LiveTune | null>(null);
  const [channel, setChannel] = useState(first);
  const [behind, setBehind] = useState(false);
  const [playing, setPlaying] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const [now, setNow] = useState(Date.now());
  const [position, setPosition] = useState(0);
  const [controls, setControls] = useState(true);
  const [cue, setCue] = useState("");
  const [menu, setMenu] = useState<Menu>(null);
  const [audio, setAudio] = useState<{ tracks: EngineAudioTrack[]; labels: AudioLabel[] }>({ tracks: [], labels: [] });
  const [texts, setTexts] = useState<EngineTextTrack[]>([]);
  const [subtitle, setSubtitle] = useState<number | null>(null);

  // What the callbacks need now, not when they were made.
  const s = useRef({
    tuned: null as LiveTune | null,
    channel: first,
    /** Bumped by each tune, so a late answer for an old one is dropped. */
    generation: 0,
    behind: false,
    /** The server's time when the tune answer came, for where live is in the media. */
    tunedAt: 0,
    /** The program's media began (liveWatch "begin" was sent). */
    watching: false,
    position: 0,
    subtitlesOn: true,
    retune: 0,
    hideTimer: 0,
    cueTimer: 0,
    controls: true,
    menu: false,
  }).current;
  s.menu = menu !== null;

  const serverNow = () => Date.now() + (s.tuned?.skewMs ?? 0);
  const playingProgram = () => s.tuned?.kind === "program";

  /** Tells the core about the program playing (LIVE-11): "begin", "save" or "leave". */
  function watch(what: "begin" | "save" | "leave", positionMs?: number) {
    if (what !== "begin" && !s.watching) return;
    if (what === "leave") s.watching = false;
    if (what === "begin") s.watching = true;
    const e = engine.current;
    void core.call("liveWatch", {
      what,
      etag: s.tuned?.program?.etag ?? "",
      positionMs: Math.round(positionMs ?? s.position),
      durationMs: Math.round(e?.duration() ?? 0),
    }).catch(() => {});
  }

  function setBehindLive(on: boolean) {
    s.behind = on;
    setBehind(on);
  }

  /** Where live is in the program's media now. */
  function liveMs(): number {
    const t = s.tuned;
    return t ? t.offsetMs + (serverNow() - s.tunedAt) : 0;
  }

  function stopSong() {
    const a = song.current;
    if (a) {
      a.pause();
      a.removeAttribute("src");
      a.load();
    }
  }

  /** Tunes again in [ms] (a second at least, five minutes at most). */
  function wait(ms: number) {
    clearTimeout(s.retune);
    s.retune = window.setTimeout(retuneDue, Math.min(Math.max(ms, 1000), 5 * 60_000));
  }

  function retuneDue() {
    // Not yet over: the timer is early or the five-minute cap; tuning now would reload what's
    // playing and start its watch over (LIVE-6, LIVE-11). Wait out the rest.
    const left = (s.tuned?.untilMs ?? 0) - serverNow();
    if (left > 0) wait(left + 20);
    else if (!(s.behind && playingProgram())) void tune();
  }

  /** Asks what's on now and plays it. */
  async function tune(name = s.channel) {
    const g = ++s.generation;
    watch("leave"); // what was playing (another channel, the slot before) is left
    setBehindLive(false);
    setError(null);
    setCue("");
    clearTimeout(s.retune);
    s.channel = name;
    setChannel(name);
    setLoading(true);
    let t: LiveTune | null = null;
    try {
      t = await core.call<LiveTune | null>("tune", { channel: name });
    } catch {
      t = null;
    }
    if (g !== s.generation) return;
    if (!t) {
      s.tuned = null;
      setTuned(null);
      engine.current?.close();
      stopSong();
      setLoading(false);
      setError("Couldn't load the guide. Trying again…");
      wait(30_000);
      return;
    }
    s.tuned = t;
    s.tunedAt = serverNow();
    setTuned(t);
    setNow(serverNow());
    showControls();
    switch (t.kind) {
      case "program": {
        stopSong();
        const p = t.program!;
        wait(t.untilMs - serverNow());
        try {
          const url = await streamUrl(p.videoUri);
          if (g !== s.generation) return;
          await openProgram(url, t.offsetMs + (serverNow() - s.tunedAt), g);
        } catch (e) {
          if (g === s.generation) {
            setLoading(false);
            setError(plainly(String(e)));
          }
        }
        break;
      }
      case "music": {
        engine.current?.close();
        setPlaying(false);
        wait(t.untilMs - serverNow());
        try {
          const url = await streamUrl(t.track!.videoUri);
          if (g !== s.generation) return;
          playSong(url, t.offsetMs + (serverNow() - s.tunedAt));
        } catch {
          // the slate shows on without its music
        }
        setLoading(false);
        break;
      }
      case "slate":
        engine.current?.close();
        stopSong();
        setPlaying(false);
        setLoading(false);
        wait(t.untilMs > 0 ? t.untilMs - serverNow() : 5 * 60_000);
        break;
      default:
        engine.current?.close();
        stopSong();
        setPlaying(false);
        setLoading(false);
        setError(`${name} isn't on right now.`);
        wait(30_000);
    }
  }

  async function openProgram(url: string, startMs: number, g: number) {
    const e = engine.current!;
    s.position = startMs;
    await e.open(url, startMs, {
      time: (ms) => {
        s.position = ms;
        setPosition(ms);
      },
      ended: () => {
        // Behind live: back to what's on now. A file shorter than its slot: the slate until the
        // slot ends (the retune is already set for then).
        if (s.behind) void tune();
        else if (playingProgram()) {
          watch("leave");
          const t = { ...s.tuned!, kind: "slate" as const, program: null };
          s.tuned = t;
          setTuned(t);
          setPlaying(false);
        }
      },
      error: (message) => {
        setError(plainly(message));
        setPlaying(false);
      },
      buffering: (on) => setLoading(on),
      subtitle: (text, durationMs) => {
        if (!s.subtitlesOn) return;
        clearTimeout(s.cueTimer);
        setCue(cleanCue(text));
        s.cueTimer = window.setTimeout(() => setCue(""), durationMs > 0 ? durationMs : 4000);
      },
    });
    if (g !== s.generation) return;
    e.play();
    setPlaying(true);
    setLoading(false);
    watch("begin", startMs);
    setTexts(e.textTracks());
    const tracks = await chooseFirstTracks(e, () => g === s.generation);
    if (g !== s.generation) return;
    s.subtitlesOn = tracks.subtitlesOn;
    setSubtitle(tracks.subtitleIndex);
    setAudio({ tracks: tracks.audio, labels: tracks.labels });
  }

  function playSong(url: string, startMs: number) {
    const a = song.current ?? (song.current = new Audio());
    a.volume = 1;
    a.onloadedmetadata = () => {
      a.currentTime = Math.max(0, startMs / 1000);
    };
    a.src = url;
    void a.play().catch(() => {});
  }

  function togglePause() {
    const e = engine.current;
    if (!e || !playingProgram()) return;
    if (e.playing()) {
      e.pause();
      setPlaying(false);
      setBehindLive(true); // LIVE-8
      watch("save");
    } else {
      e.play();
      setPlaying(true);
    }
    showControls();
  }

  /** Back puts the viewer behind live; ahead stops at live, and reaching it is being at live. */
  async function skip(ms: number) {
    const e = engine.current;
    if (!e || !playingProgram()) return;
    const live = liveMs();
    const to = Math.max(0, Math.min(e.position() + ms, live));
    setBehindLive(to < live - 2000);
    s.position = to;
    setPosition(to);
    await e.seek(to);
    showControls();
  }

  /** Channel ±: the next or previous channel in the lineup, wrapping. */
  function surf(delta: number) {
    const lineup = s.tuned?.lineup ?? [];
    if (lineup.length < 2) return;
    const i = lineup.indexOf(s.channel);
    void tune(lineup[(i + delta + lineup.length) % lineup.length]);
  }

  function showControls() {
    s.controls = true;
    setControls(true);
    clearTimeout(s.hideTimer);
    s.hideTimer = window.setTimeout(() => {
      if (engine.current?.playing() && playingProgram() && !s.menu) {
        s.controls = false;
        setControls(false);
      }
    }, hideAfterMs);
  }

  // Tune, and let go of everything on leaving.
  useEffect(() => {
    engine.current = onTv ? new AvPlayEngine() : new HtmlVideoEngine(video.current!);
    setScreenSaver(false);
    document.documentElement.classList.add("video");
    music.pause(); // as a video, live TV pauses the music
    void tune(first);
    return () => {
      watch("leave");
      s.generation++;
      clearTimeout(s.retune);
      clearTimeout(s.hideTimer);
      clearTimeout(s.cueTimer);
      engine.current?.close();
      engine.current = null;
      stopSong();
      song.current = null;
      setScreenSaver(true);
      document.documentElement.classList.remove("video");
    };
  }, []);

  // The clock (times, progress, the slate's countdown) and break music fading out over its last
  // seconds (LIVE-5); a place saved each minute while a program plays (LIVE-11: the TV can be
  // switched off with no moment to save in).
  useEffect(() => {
    let lastSecond = 0;
    let lastSave = Date.now();
    const timer = window.setInterval(() => {
      const t = s.tuned;
      const at = serverNow();
      const a = song.current;
      if (t?.kind === "music" && t.fadeFromMs > 0 && a && at >= t.fadeFromMs) {
        a.volume = Math.max(0, Math.min(1, (t.untilMs - at) / (t.untilMs - t.fadeFromMs)));
      }
      const second = Math.floor(at / 1000);
      if (second !== lastSecond) {
        lastSecond = second;
        setNow(at);
      }
      if (Date.now() - lastSave >= 60_000) {
        lastSave = Date.now();
        if (playingProgram() && engine.current?.playing()) watch("save");
      }
    }, 250);
    return () => clearInterval(timer);
  }, []);

  // Hidden (Art Mode, the TV off): save and let go. Back: at live, what's on now (what played
  // meanwhile is gone by); behind live, where it was (LIVE-8).
  useEffect(() => {
    const seen = () => {
      const e = engine.current;
      if (!e) return;
      if (document.hidden) {
        watch("save");
        if (playingProgram()) {
          e.suspend();
          setPlaying(false);
        }
        song.current?.pause();
      } else if (s.behind && playingProgram()) {
        e.restore();
        showControls();
      } else {
        void tune();
      }
    };
    document.addEventListener("visibilitychange", seen);
    return () => document.removeEventListener("visibilitychange", seen);
  }, []);

  // The remote.
  useEffect(() => {
    const pop = pushScope(page.current!);
    const unback = onBack(() => {
      close();
      return true;
    });
    const unkeys = interceptKeys((key: Key) => {
      if (s.menu) return false;
      switch (key) {
        case "playPause":
          togglePause();
          return true;
        case "play":
          if (!engine.current?.playing()) togglePause();
          return true;
        case "pause":
          if (engine.current?.playing()) togglePause();
          return true;
        case "stop":
          close();
          return true;
        case "rewind":
          void skip(-backMs);
          return true;
        case "fastForward":
          void skip(aheadMs);
          return true;
        case "channelUp":
        case "next":
          surf(1);
          return true;
        case "channelDown":
        case "previous":
          surf(-1);
          return true;
        case "back":
          return false;
      }
      // Hidden controls: Left and Right skip (back 10 s, ahead 30 s up to live); any other key
      // brings them back, on play/pause.
      if (!s.controls) {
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

  // A focusable for the remote whatever shows: play/pause, else (a slate, an error) Back.
  useEffect(() => {
    const el = page.current;
    if (!el || (document.activeElement && el.contains(document.activeElement))) return;
    const button = el.querySelector<HTMLElement>(".play-pause, .error-back");
    if (button) focus(button);
  });

  function chooseAudio(track: EngineAudioTrack) {
    engine.current?.selectAudio(track.index);
    pickAudio(track.language);
    setMenu(null);
  }

  function chooseSubtitle(track: EngineTextTrack | null) {
    const e = engine.current;
    setMenu(null);
    if (!e) return;
    pickSubtitles(track ? track.language : null);
    if (!track) {
      s.subtitlesOn = false;
      setSubtitle(null);
      setCue("");
      return;
    }
    if (!e.playing()) {
      e.play();
      setPlaying(true);
    }
    e.selectText(track.index);
    s.subtitlesOn = true;
    setSubtitle(track.index);
  }

  const t = tuned;
  const program = t?.kind === "program" ? t.program : null;
  const next = t?.next ?? null;
  const showSlate = !!t && (t.kind === "music" || t.kind === "slate") && !error;
  const title = program ? programTitle(program) : next ? `Up next: ${programTitle(next)}` : channel;
  const line = [
    channel,
    program?.block ?? "",
    program?.kind === "episode" ? program.subtitle : "",
    behind ? "Behind live" : "",
  ].filter((x) => x).join("  ·  ");
  // The slot by the clock, and where the viewer is in it (behind live, short of now).
  const slot = program ? program.endMs - program.startMs : 0;
  const liveFraction = program && slot > 0 ? Math.min(1, Math.max(0, (now - program.startMs) / slot)) : 0;
  // the media starts with its slot, so its position is the viewer's time into the slot
  const watchedFraction = program && slot > 0 && behind ? Math.min(liveFraction, Math.max(0, position / slot)) : liveFraction;

  return (
    <div class="player live-player" ref={page}>
      {onTv ? <object class="av" type="application/avplayer" /> : <video class="av" ref={video} />}
      {cue && <div class={controls ? "cue raised" : "cue"}>{cue}</div>}
      {loading && !error && t?.kind !== "slate" && <div class="spinner" />}
      {showSlate && (
        <div class="slate">
          {t!.track && (
            <div class="slate-song">
              {t!.track.imageUri && <img src={t!.track.imageUri} alt="" />}
              <div>
                <b>{t!.track.title}</b>
                <span>{t!.track.subtitle}</span>
              </div>
            </div>
          )}
          {!t!.track && t!.program && <b class="slate-off">{t!.program.kind === "reserved" ? t!.program.title : "Off Air"}</b>}
          <p class="muted">{next ? "Up next" : "Nothing scheduled yet"}</p>
          {next && <h2>{programTitle(next)}</h2>}
          {next && next.startMs > now && <p>Starts in {countdown(next.startMs - now)}</p>}
        </div>
      )}
      {error ? (
        <div class="player-error">
          <h2>{channel}</h2>
          <p>{error}</p>
          <div class="buttons">
            <button class="button focusable error-back" tabIndex={-1} onClick={() => close()}>Back</button>
          </div>
        </div>
      ) : (
        <div class={controls || !program ? "controls" : "controls hidden"}>
          <div class="player-top">
            <h2>
              {title}
              {program && !behind && playing && <span class="live-badge">LIVE</span>}
            </h2>
            <p class="muted">{line}</p>
            {program && next && <p class="muted">Next: {clockTime(next.startMs)} · {programTitle(next)}</p>}
          </div>
          <div class="player-bottom">
            {program && (
              <div class="seek live-seek">
                <div class="seek-track">
                  <div class="seek-live" style={{ width: `${liveFraction * 100}%` }} />
                  <div class="seek-done" style={{ width: `${watchedFraction * 100}%` }} />
                </div>
                <div class="seek-times">
                  <span>{clockTime(program.startMs)}</span>
                  <span>{clockTime(program.endMs)}{` · ${timeLeft(program.endMs - now)}`}</span>
                </div>
              </div>
            )}
            <div class="player-buttons">
              {program && <IconButton icon="back10" label="Back 10 s" onClick={() => void skip(-backMs)} />}
              {program && (
                <IconButton icon={playing ? "pause" : "play"} label={playing ? "Pause" : "Play"} filled primary class="play-pause" onClick={togglePause} />
              )}
              {program && behind && <IconButton icon="ahead30" label="Ahead 30 s" onClick={() => void skip(aheadMs)} />}
              {behind && (
                <button class="button with-icon focusable" tabIndex={-1} onClick={() => void tune()}>
                  <Icon name="next" filled />Jump to Live
                </button>
              )}
              {!program && (
                <button class="button with-icon focusable play-pause" tabIndex={-1} onClick={() => close()}>
                  <Icon name="guide" />Guide
                </button>
              )}
              <span class="spacer" />
              {program && audio.tracks.length > 1 && (
                <IconButton icon="audio" label="Audio" onClick={() => setMenu("audio")} />
              )}
              {program && texts.length > 0 && (
                <IconButton icon="subtitles" label="Subtitles" onClick={() => setMenu("subtitles")} />
              )}
            </div>
          </div>
        </div>
      )}
      {menu === "audio" && (
        <Dialog title="Audio" onCancel={() => setMenu(null)}>
          <div class="choices">
            {audio.tracks.map((track, i) => {
              const label = audio.labels[i];
              return (
                <button
                  key={track.index}
                  class={`choice focusable${track.index === engine.current?.selectedAudio() ? " chosen" : ""}`}
                  tabIndex={-1}
                  onClick={() => chooseAudio(track)}
                >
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
            {subtitleLabels(texts).map((label, i) => (
              <button
                key={texts[i].index}
                class={`choice focusable${texts[i].index === subtitle ? " chosen" : ""}`}
                tabIndex={-1}
                onClick={() => chooseSubtitle(texts[i])}
              >
                {label}
              </button>
            ))}
          </div>
        </Dialog>
      )}
    </div>
  );
}

function countdown(ms: number): string {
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
