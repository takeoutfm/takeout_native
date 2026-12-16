// The remote's keys for the whole app: the arrows move focus (focus.ts), Enter clicks, and
// Back and the media keys go to whoever registered last (a dialog over a page over the shell).

import { current, move, type Direction } from "./focus";
import { keyOf, type Key } from "./platform";

type Handler = (key: Key) => boolean;

const backs: (() => boolean)[] = [];
const handlers: Handler[] = [];
let edge: (direction: Direction) => void = () => {};

/** Back goes to the newest of these that takes it (returns true). */
export function onBack(handler: () => boolean): () => void {
  backs.push(handler);
  return () => {
    const i = backs.lastIndexOf(handler);
    if (i >= 0) backs.splice(i, 1);
  };
}

/** Any key not used for focus (the media keys) goes to the newest of these that takes it. */
export function onKey(handler: Handler): () => void {
  handlers.push(handler);
  return () => {
    const i = handlers.lastIndexOf(handler);
    if (i >= 0) handlers.splice(i, 1);
  };
}

/** What happens when an arrow finds nothing that way (Left opens the menu). */
export function onEdge(handler: (direction: Direction) => void) {
  edge = handler;
}

export function listen() {
  document.addEventListener("keydown", (e) => {
    const key = keyOf(e);
    if (!key) return;
    const typing = e.target instanceof HTMLInputElement;
    if (typing && (key === "left" || key === "right")) return; // moves the caret
    if (typing && key === "enter") return; // the input's own Enter
    e.preventDefault();
    switch (key) {
      case "up":
      case "down":
      case "left":
      case "right":
        if (!move(key)) edge(key);
        return;
      case "enter":
        current()?.click();
        return;
      case "back":
        for (let i = backs.length - 1; i >= 0; i--) if (backs[i]()) return;
        return;
      default:
        for (let i = handlers.length - 1; i >= 0; i--) if (handlers[i](key)) return;
    }
  });
}
