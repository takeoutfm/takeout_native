// What the TV gives the page (Samsung's webapis and tizen objects), with desktop stand-ins so
// the app also runs in Chrome (`npm run dev`).

declare const tizen: any;
declare const webapis: any;

export const onTv = typeof tizen !== "undefined";

/** The remote's keys, by what they do. */
export type Key =
  | "up" | "down" | "left" | "right" | "enter" | "back"
  | "playPause" | "play" | "pause" | "stop" | "rewind" | "fastForward" | "previous" | "next"
  | "channelUp" | "channelDown";

// Tizen's key codes (docs/design/tizen.md, phase 0), and the desktop's for `npm run dev`.
const codes: Record<number, Key> = {
  37: "left", 38: "up", 39: "right", 40: "down", 13: "enter",
  10009: "back", 27: "back", 8: "back",
  10252: "playPause", 415: "play", 19: "pause", 413: "stop",
  412: "rewind", 417: "fastForward", 10232: "previous", 10233: "next",
  427: "channelUp", 428: "channelDown", 33: "channelUp", 34: "channelDown",
};

/** The media keys arrive only when registered; the arrows, Enter and Back always do. */
const mediaKeys = [
  "MediaPlayPause", "MediaPlay", "MediaPause", "MediaStop",
  "MediaRewind", "MediaFastForward", "MediaTrackPrevious", "MediaTrackNext",
  "ChannelUp", "ChannelDown",
];

export function registerKeys() {
  if (!onTv) return;
  try {
    tizen.tvinputdevice.registerKeyBatch(mediaKeys);
  } catch (e) {
    console.warn("media keys", e);
  }
}

export function keyOf(e: KeyboardEvent): Key | undefined {
  // Backspace is Back on the desktop, but not while typing.
  if (e.keyCode === 8 && e.target instanceof HTMLInputElement) return undefined;
  return codes[e.keyCode];
}

/** The screen saver stays off while something plays (it would dim a film). */
export function setScreenSaver(on: boolean) {
  if (!onTv) return;
  try {
    const state = webapis.appcommon.AppCommonScreenSaverState;
    webapis.appcommon.setScreenSaver(on ? state.SCREEN_SAVER_ON : state.SCREEN_SAVER_OFF);
  } catch (e) {
    console.warn("screen saver", e);
  }
}

/** Leaves the app (Back from the menu on Home). */
export function exitApp() {
  if (onTv) tizen.application.getCurrentApplication().exit();
  else console.info("exit");
}
