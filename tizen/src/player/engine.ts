// What the video player needs from a media engine: AVPlay on the TV (avplay.ts), a <video>
// element in desktop Chrome (html.ts), which can't play most of the library but lets the
// screens be worked on without the TV.

export interface EngineAudioTrack {
  /** The engine's own index (AVPlay's leaves out what it can't play: not the file's). */
  index: number;
  codec: string;
  channels: number;
  /** As the file gives it: "eng". */
  language: string;
}

export interface EngineTextTrack {
  index: number;
  /** As the file gives it, trimmed: "en", "fr". */
  language: string;
}

export interface EngineEvents {
  /** The position moved (ms); about once a second while playing. */
  time: (ms: number) => void;
  ended: () => void;
  /** Playback failed; [connection] when the stream couldn't be reached (an expired URL). */
  error: (message: string, connection: boolean) => void;
  buffering: (on: boolean) => void;
  /** A subtitle cue to show for [durationMs]; the engine leaves drawing it to the app. */
  subtitle: (text: string, durationMs: number) => void;
}

export interface Engine {
  /** Opens [url] ready to play at [startMs]; resolves once it can play. */
  open(url: string, startMs: number, events: EngineEvents): Promise<void>;
  play(): void;
  pause(): void;
  seek(ms: number): Promise<void>;
  position(): number;
  duration(): number;
  playing(): boolean;
  audioTracks(): EngineAudioTrack[];
  textTracks(): EngineTextTrack[];
  selectedAudio(): number | null;
  selectAudio(index: number): void;
  /** Only while playing on AVPlay (docs/design/tizen.md: chosen paused, the cues come blank). */
  selectText(index: number): void;
  /** The page is hidden (Art Mode) or shown again. */
  suspend(): void;
  restore(): void;
  close(): void;
}
