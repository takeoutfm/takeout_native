import { useEffect, useRef, useState } from "preact/hooks";
import { core, useWatch } from "../core";
import { focus } from "../focus";
import { interceptKeys } from "../keys";
import { setScreenSaver } from "../platform";
import { music, useMusic } from "../player/music";
import { open } from "../nav";
import { Dialog } from "../ui/Dialog";
import { Icon } from "../ui/icons";
import { IconButton } from "../ui/IconButton";

const hideAfterMs = 6000;

/**
 * Now Playing as a picture on the wall (docs/design/tizen.md): a large cover over the artist's
 * background, the titles and a thin progress line; the controls fade after a few seconds without
 * a key and come back with any, and what stays slides down over 1.2 s to sit centred beside the
 * cover (PLAY-17). Music: previous, play, next, repeat, queue, favorite. A podcast:
 * back 10 s, play, ahead 30 s. A live station: play / pause only, and Jump to Live when behind.
 * Back leaves the music playing.
 */
export function NowPlaying() {
  const m = useMusic();
  const page = useRef<HTMLDivElement>(null);
  const [controls, setControls] = useState(true);
  // How far what stays slides down as the controls fade, to sit centred beside the cover.
  const [shift, setShift] = useState(0);
  const text = useRef<HTMLDivElement>(null);
  const [queue, setQueue] = useState(false);
  const favorites = useWatch<string[]>("favoriteTracks");
  const hide = useRef(0);
  const item = m.current;
  const podcast = !!item?.podcast;
  const liveRadio = m.liveRadio;
  const stream = m.live;
  const favorite = !!item?.etag && !!favorites && favorites.indexOf(item.etag) >= 0;

  function show() {
    setControls(true);
    clearTimeout(hide.current);
    hide.current = window.setTimeout(() => setControls(false), hideAfterMs);
  }

  // Any key brings the controls back; the screen saver stays off while it plays.
  useEffect(() => {
    show();
    const off = interceptKeys(() => {
      show();
      return false;
    });
    return () => {
      off();
      clearTimeout(hide.current);
    };
  }, []);
  useEffect(() => {
    setScreenSaver(!m.playing);
    return () => setScreenSaver(true);
  }, [m.playing]);
  useEffect(() => {
    if (!controls) {
      // Half of what fades: from the last line that stays to the bottom of the text.
      // In layout pixels: the page is drawn at 1920×1080 and scaled to the window (on the TV, 1:1).
      const box = text.current;
      const kept = box?.querySelector(".np-controls")?.previousElementSibling?.getBoundingClientRect();
      if (box && kept) {
        const r = box.getBoundingClientRect();
        const scale = box.offsetHeight > 0 ? r.height / box.offsetHeight : 1;
        setShift(Math.max(0, r.bottom - kept.bottom) / scale / 2);
      }
      // Hidden: focus waits on play, so the next OK pauses or plays.
      const play = page.current?.querySelector<HTMLElement>(".play-pause");
      if (play) focus(play);
    }
  }, [controls]);

  if (!item) {
    return (
      <div class="screen now-playing" ref={page}>
        <p class="muted">Nothing is playing.</p>
      </div>
    );
  }
  const background = item.backgroundUri || item.imageUri;
  const fraction = m.duration > 0 ? Math.min(m.position / m.duration, 1) : 0;
  const upNext = !liveRadio && m.items[m.index + 1];
  return (
    <div class={`now-playing${controls ? "" : " quiet"}`} ref={page}>
      {background && <img class={item.backgroundUri ? "np-background" : "np-background dim"} src={background} alt="" />}
      <div class="np-shade" />
      <div class="np-main">
        {item.imageUri && <img class="np-cover" src={item.imageUri} alt="" />}
        <div class="np-text" ref={text} style={{ transform: controls ? "translateY(0)" : `translateY(${shift}px)` }}>
          <h1>{m.title}</h1>
          <p class="np-artist">{m.subtitle}</p>
          {!stream && item.album && <p class="muted">{item.album}</p>}
          {liveRadio && item.live && <p class="muted">{item.live.show ? `${item.live.stationName} · ${item.live.show}` : item.live.stationName}</p>}
          {m.error && <p class="error">{m.error}</p>}
          {!stream && (
            <div class="np-progress">
              <div class="seek-track"><div class="seek-done" style={{ width: `${fraction * 100}%` }} /></div>
              <div class="seek-times">
                <span>{time(m.position)}</span>
                <span>{m.duration > 0 ? time(m.duration) : ""}</span>
              </div>
            </div>
          )}
          {stream && !liveRadio && <p class="muted live-tag">LIVE</p>}
          <div class={controls ? "np-controls" : "np-controls hidden"}>
            <div class="buttons" data-group>
              {!liveRadio && !stream && !podcast && <IconButton icon="previous" label="Previous" filled onClick={() => music.previous()} />}
              {podcast && <IconButton icon="back10" label="Back 10 s" onClick={() => music.skipBy(-10_000)} />}
              <IconButton
                icon={m.playing ? "pause" : "play"}
                label={m.playing ? "Pause" : "Play"}
                filled
                primary
                class="play-pause"
                onClick={() => music.togglePlay()}
              />
              {podcast && <IconButton icon="ahead30" label="Ahead 30 s" onClick={() => music.skipBy(30_000)} />}
              {!liveRadio && !stream && !podcast && <IconButton icon="next" label="Next" filled onClick={() => music.next()} />}
              {m.behindLive && (
                <button class="button with-icon focusable" tabIndex={-1} onClick={() => music.jumpToLive()}>
                  <Icon name="next" filled />Jump to Live
                </button>
              )}
              {!liveRadio && !stream && !podcast && (
                <IconButton
                  icon={m.repeat === "one" ? "repeatOne" : "repeat"}
                  label={m.repeat === "off" ? "Repeat: Off" : m.repeat === "all" ? "Repeat: All" : "Repeat: One"}
                  active={m.repeat !== "off"}
                  onClick={() => music.cycleRepeat()}
                />
              )}
              {liveRadio && item.live && (
                // RADIO-14: the station's page, from its name here.
                <button class="button focusable" tabIndex={-1} onClick={() => open({ kind: "station", id: item.live!.stationId })}>
                  {item.live.stationName}
                </button>
              )}
              {m.items.length > 1 && <IconButton icon="queue" label="Queue" onClick={() => setQueue(true)} />}
              {item.etag && !podcast && (
                <IconButton
                  icon="favorite"
                  label={favorite ? "Unfavorite" : "Favorite"}
                  filled={favorite}
                  active={favorite}
                  onClick={() => void core.call("setTrackFavorite", { etag: item.etag, favorite: !favorite }).catch(() => {})}
                />
              )}
            </div>
            {upNext && <p class="muted up-next">Up next: {[upNext.artist, upNext.title].filter((x) => x).join(" – ")}</p>}
          </div>
        </div>
      </div>
      {queue && <QueueDialog onClose={() => setQueue(false)} />}
    </div>
  );
}

/** The queue as a list, opened on the playing track; OK plays one and closes it. */
function QueueDialog({ onClose }: { onClose: () => void }) {
  const m = useMusic();
  const list = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const playing = list.current?.querySelector<HTMLElement>(".choice.chosen");
    if (playing) setTimeout(() => focus(playing));
  }, []);
  return (
    <Dialog title={m.queueTitle || "Queue"} onCancel={onClose}>
      <div class="choices queue" ref={list}>
        {m.items.map((item, i) => (
          <button
            key={i}
            class={`choice focusable${i === m.index ? " chosen" : ""}`}
            tabIndex={-1}
            onClick={() => {
              music.skipTo(i);
              onClose();
            }}
          >
            {i + 1}. {item.title}{item.artist ? ` · ${item.artist}` : ""}
          </button>
        ))}
      </div>
    </Dialog>
  );
}

export function time(ms: number): string {
  const s = Math.max(0, Math.floor(ms / 1000));
  const two = (n: number) => String(n).padStart(2, "0");
  const h = Math.floor(s / 3600);
  return h > 0 ? `${h}:${two(Math.floor(s / 60) % 60)}:${two(s % 60)}` : `${Math.floor(s / 60)}:${two(s % 60)}`;
}
