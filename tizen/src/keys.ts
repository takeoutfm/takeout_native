// The remote's keys for the whole app: the arrows move focus (focus.ts), Enter clicks (a long
// press sends `longpress` to the focused element instead: Samsung's remote has no menu key), and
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

const interceptors: Handler[] = [];

/**
 * Every key goes first to the newest of these (the player: with its controls hidden, Left and
 * Right seek); returning true keeps it from the rest.
 */
export function interceptKeys(handler: Handler): () => void {
  interceptors.push(handler);
  return () => {
    const i = interceptors.lastIndexOf(handler);
    if (i >= 0) interceptors.splice(i, 1);
  };
}

/** What happens when an arrow finds nothing that way (Left opens the menu). */
export function onEdge(handler: (direction: Direction) => void) {
  edge = handler;
}

/** How long Enter is held for a long press. */
const longPressMs = 600;
let enterDown: { target: HTMLElement | null; long: boolean; timer: number } | null = null;

export function listen() {
  document.addEventListener("keyup", (e) => {
    if (keyOf(e) !== "enter" || !enterDown) return;
    const { target, long, timer } = enterDown;
    enterDown = null;
    clearTimeout(timer);
    if (!long && target && target === current()) target.click();
  });
  document.addEventListener("keydown", (e) => {
    const key = keyOf(e);
    if (!key) return;
    const typing = e.target instanceof HTMLInputElement;
    if (typing && (key === "left" || key === "right")) return; // moves the caret
    if (typing && key === "enter") return; // the input's own Enter
    e.preventDefault();
    const top = interceptors[interceptors.length - 1];
    if (top && !(e.repeat && key === "enter") && top(key)) return;
    // A focused element with `data-arrows` (a seek bar) takes Left and Right itself; with
    // `data-arrows="all"` (the guide grid) all four, and an arrow it leaves (doesn't
    // preventDefault) moves focus as usual.
    const focused = current();
    const arrows = focused?.getAttribute("data-arrows");
    if (focused && arrows != null && (key === "left" || key === "right" || (arrows === "all" && (key === "up" || key === "down")))) {
      const event = new CustomEvent("arrow", { detail: key, cancelable: true });
      if (!focused.dispatchEvent(event) || arrows !== "all") return;
    }
    if (key === "enter") {
      // Held, the remote repeats keydown: only the first counts. Enter acts on release, so a
      // long press can be told from a press.
      if (enterDown) return;
      const target = current();
      const held = {
        target,
        long: false,
        // A handler takes the long press by calling preventDefault; else release still clicks.
        timer: window.setTimeout(() => {
          const event = new CustomEvent("longpress", { bubbles: true, cancelable: true });
          held.long = !!target && !target.dispatchEvent(event);
        }, longPressMs),
      };
      enterDown = held;
      return;
    }
    switch (key) {
      case "up":
      case "down":
      case "left":
      case "right":
        if (!move(key)) edge(key);
        return;
      case "back":
        for (let i = backs.length - 1; i >= 0; i--) if (backs[i]()) return;
        return;
      default:
        for (let i = handlers.length - 1; i >= 0; i--) if (handlers[i](key)) return;
    }
  });
}
