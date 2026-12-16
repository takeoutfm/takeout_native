import type { Engine, EngineEvents } from "./engine";

/**
 * A <video> element standing in for AVPlay in desktop Chrome (`npm run dev`): enough to work on
 * the player's screens. It has no track lists and plays what Chrome plays (H.264 in MP4 or
 * Matroska), so most of the library won't.
 */
export class HtmlVideoEngine implements Engine {
  constructor(private readonly video: HTMLVideoElement) {}

  open(url: string, startMs: number, events: EngineEvents): Promise<void> {
    const v = this.video;
    v.ontimeupdate = () => events.time(v.currentTime * 1000);
    v.onended = () => events.ended();
    v.onwaiting = () => events.buffering(true);
    v.onplaying = () => events.buffering(false);
    v.onerror = () => events.error(v.error ? `media error ${v.error.code}` : "media error", v.error?.code === 2);
    return new Promise((resolve, reject) => {
      v.onloadedmetadata = () => {
        v.currentTime = startMs / 1000;
        resolve();
      };
      const failed = () => reject(new Error(v.error ? `media error ${v.error.code}` : "can't load"));
      v.addEventListener("error", failed, { once: true });
      v.src = url;
      v.load();
    });
  }

  play() {
    void this.video.play().catch(() => {});
  }
  pause() {
    this.video.pause();
  }
  seek(ms: number): Promise<void> {
    this.video.currentTime = Math.max(0, ms / 1000);
    return Promise.resolve();
  }
  position() {
    return this.video.currentTime * 1000;
  }
  duration() {
    return Number.isFinite(this.video.duration) ? this.video.duration * 1000 : 0;
  }
  playing() {
    return !this.video.paused && !this.video.ended;
  }
  audioTracks() {
    return [];
  }
  textTracks() {
    return [];
  }
  selectedAudio() {
    return null;
  }
  selectAudio() {}
  selectText() {}
  suspend() {
    this.video.pause();
  }
  restore() {}
  close() {
    this.video.removeAttribute("src");
    this.video.load();
  }
}
