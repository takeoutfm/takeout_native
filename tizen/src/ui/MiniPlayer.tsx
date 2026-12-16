import { open } from "../nav";
import { music, useMusic } from "../player/music";
import { Icon } from "./icons";

/**
 * The mini player (tv.md): a card at the bottom right of the sections while anything is queued:
 * cover, title, artist; OK opens Now Playing. Reached with the arrows like any card. Play and
 * pause are the remote's media keys (the shell's).
 */
export function MiniPlayer() {
  const m = useMusic();
  if (!m.current) return null;
  return (
    <div class="mini-player focusable" tabIndex={-1} onClick={() => open({ kind: "nowPlaying" })}>
      {m.current.imageUri ? <img src={m.current.imageUri} alt="" /> : <div class="mini-art" />}
      <div class="mini-text">
        <div class="mini-title"><Icon name={m.playing ? "playing" : "pause"} size={26} filled />{m.title}</div>
        <div class="mini-artist">{m.subtitle}</div>
      </div>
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
