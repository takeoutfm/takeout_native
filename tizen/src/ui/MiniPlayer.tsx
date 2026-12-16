import { open } from "../nav";
import { music, useMusic } from "../player/music";
import { Icon } from "./icons";

/**
 * The mini player (tv.md): at the bottom right of the sections while anything is queued, as on
 * the Android TV: the cover, title and artist (OK opens Now Playing), Play/Pause, and ✕ to stop
 * the music and close it. Reached with the arrows like any row. The remote's media keys work too.
 */
export function MiniPlayer() {
  const m = useMusic();
  if (!m.current) return null;
  return (
    <div class="mini-player" data-group>
      <div class="mini-card focusable" tabIndex={-1} onClick={() => open({ kind: "nowPlaying" })}>
        {m.current.imageUri ? <img src={m.current.imageUri} alt="" /> : <div class="mini-art" />}
        <div class="mini-text">
          <div class="mini-title">{m.title}</div>
          <div class="mini-artist">{m.subtitle}</div>
        </div>
      </div>
      <button class="mini-button focusable" tabIndex={-1} aria-label={m.playing ? "Pause" : "Play"} onClick={() => music.togglePlay()}>
        <Icon name={m.playing ? "pause" : "play"} filled />
      </button>
      <button class="mini-button focusable" tabIndex={-1} aria-label="Stop" onClick={() => music.stop()}>
        <Icon name="close" />
      </button>
    </div>
  );
}

/** The remote's media keys for the music wherever it's not taken (the video player takes them). */
export function musicKey(key: string): boolean {
  if (!music.state().current) return false;
  switch (key) {
    case "playPause":
      music.togglePlay();
      return true;
    case "play":
      music.resume();
      return true;
    case "pause":
      music.pause();
      return true;
    case "next":
      music.next();
      return true;
    case "previous":
      music.previous();
      return true;
    case "rewind":
      music.skipBy(-10_000);
      return true;
    case "fastForward":
      music.skipBy(30_000);
      return true;
    case "stop":
      music.pause();
      return true;
  }
  return false;
}
