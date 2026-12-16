import type { Engine, EngineAudioTrack, EngineEvents, EngineTextTrack } from "./engine";

declare const webapis: any;

/**
 * Samsung's AVPlay (docs/design/tizen.md, phase 0): draws on the video plane under the page,
 * through the page's `<object type="application/avplayer">` (the player page has one), which the
 * page leaves transparent. Its track list holds only what it can play, with its own indexes.
 */
export class AvPlayEngine implements Engine {
  private av = webapis.avplay;
  private audioIndex: number | null = null;

  open(url: string, startMs: number, events: EngineEvents): Promise<void> {
    this.close();
    this.audioIndex = null;
    const av = this.av;
    av.open(url);
    av.setDisplayRect(0, 0, 1920, 1080);
    av.setDisplayMethod("PLAYER_DISPLAY_MODE_LETTER_BOX");
    av.setListener({
      onbufferingstart: () => events.buffering(true),
      onbufferingcomplete: () => events.buffering(false),
      oncurrentplaytime: (ms: number) => events.time(ms),
      onstreamcompleted: () => events.ended(),
      onerror: (type: string) => events.error(String(type), String(type).indexOf("CONNECTION") >= 0),
      onsubtitlechange: (duration: number, text: string) => events.subtitle(String(text), Number(duration)),
      onevent: () => {},
    });
    return new Promise<void>((resolve, reject) => {
      av.prepareAsync(
        () => {
          if (startMs <= 0) return resolve();
          av.seekTo(startMs, () => resolve(), () => resolve());
        },
        (e: any) => reject(new Error(String((e && e.message) || e))),
      );
    });
  }

  play() {
    this.av.play();
  }

  pause() {
    if (this.playing()) this.av.pause();
  }

  seek(ms: number): Promise<void> {
    return new Promise((resolve) => this.av.seekTo(Math.max(0, Math.round(ms)), () => resolve(), () => resolve()));
  }

  position(): number {
    return this.av.getCurrentTime();
  }

  duration(): number {
    return this.av.getDuration();
  }

  playing(): boolean {
    return this.av.getState() === "PLAYING";
  }

  private tracks(type: string): { index: number; info: any }[] {
    try {
      return (this.av.getTotalTrackInfo() as any[])
        .filter((t) => t.type === type)
        .map((t) => ({ index: Number(t.index), info: parse(t.extra_info) }));
    } catch {
      return [];
    }
  }

  audioTracks(): EngineAudioTrack[] {
    return this.tracks("AUDIO").map(({ index, info }) => ({
      index,
      codec: codecOf(String(info.fourCC ?? "")),
      channels: Number(info.channels ?? 0),
      language: String(info.language ?? "").trim(),
    }));
  }

  textTracks(): EngineTextTrack[] {
    return this.tracks("TEXT").map(({ index, info }) => ({ index, language: String(info.track_lang ?? "").trim() }));
  }

  selectedAudio(): number | null {
    if (this.audioIndex != null) return this.audioIndex;
    try {
      const current = (this.av.getCurrentStreamInfo() as any[]).find((t) => t.type === "AUDIO");
      return current ? Number(current.index) : null;
    } catch {
      return null;
    }
  }

  selectAudio(index: number) {
    this.av.setSelectTrack("AUDIO", index);
    this.audioIndex = index;
  }

  selectText(index: number) {
    try {
      this.av.setSilentSubtitle(false);
    } catch {
      // older firmware
    }
    this.av.setSelectTrack("TEXT", index);
  }

  suspend() {
    try {
      this.av.suspend();
    } catch {
      // not open
    }
  }

  restore() {
    try {
      this.av.restore();
    } catch {
      // not open
    }
  }

  close() {
    try {
      this.av.stop();
    } catch {
      // not open
    }
    try {
      this.av.close();
    } catch {
      // not open
    }
  }
}

function parse(json: string): any {
  try {
    return JSON.parse(json);
  } catch {
    return {};
  }
}

/** AVPlay's fourCC as the shared labels name codecs: it calls AAC "mpeg" (phase 0). */
function codecOf(fourCC: string): string {
  const c = fourCC.trim().toLowerCase();
  return c === "mpeg" || c === "mp4a" ? "aac" : c;
}
