// The pages opened over the sections (details, a person, a genre, the players, music pages): a stack. Back
// closes the top one, and focus goes back to what opened it (tv.md: focus returns to the card
// that was opened).

import { useEffect, useState } from "preact/hooks";
import { focus } from "./focus";

export type Page =
  | { kind: "details"; id: string }
  | { kind: "person"; id: string }
  | { kind: "genre"; id: string; name: string }
  | { kind: "player"; id: string; startOver: boolean }
  | { kind: "artist"; id: string }
  | { kind: "album"; id: string }
  | { kind: "compilationAlbum"; id: string; disc: number }
  | { kind: "station"; id: string }
  | { kind: "playlist"; id: string; name: string }
  | { kind: "podcast"; id: string }
  | { kind: "episode"; seriesId: string; episodeId: string }
  | { kind: "nowPlaying" }
  | { kind: "live"; channel: string };

interface Entry {
  page: Page;
  /** What had focus when it was opened. */
  opener: HTMLElement | null;
}

let stack: Entry[] = [];
const listeners = new Set<() => void>();

function changed() {
  listeners.forEach((l) => l());
}

export function open(page: Page) {
  stack = [...stack, { page, opener: document.activeElement as HTMLElement | null }];
  changed();
}

/** Replaces the top page (the player going on to the next episode). */
export function replace(page: Page) {
  if (stack.length === 0) return open(page);
  const top = stack[stack.length - 1];
  stack = [...stack.slice(0, -1), { page, opener: top.opener }];
  changed();
}

/** Closes the top page; the element that opened it gets focus again, once drawn. */
export function close() {
  const top = stack[stack.length - 1];
  if (!top) return;
  stack = stack.slice(0, -1);
  changed();
  const opener = top.opener;
  setTimeout(() => {
    if (opener && opener.isConnected) focus(opener);
    // The page under it is seen again: progress and favorites may have changed.
    window.dispatchEvent(new Event("takeout:page-shown"));
  });
}

export function closeAll() {
  stack = [];
  changed();
}

export function usePages(): Page[] {
  const [, setVersion] = useState(0);
  useEffect(() => {
    const l = () => setVersion((v) => v + 1);
    listeners.add(l);
    return () => {
      listeners.delete(l);
    };
  }, []);
  return stack.map((e) => e.page);
}
