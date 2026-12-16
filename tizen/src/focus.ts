// Focus for the remote: the arrows move to the nearest focusable in that direction, within the
// current scope (a dialog, the open menu, else the page). Focusables are elements with the
// `focusable` class; a `data-group` (a row, a grid) remembers its last focused element, which
// gets focus again when the group is entered from outside, as Android TV's rows do; a
// `data-remember` element (the page) gives it back when focus returns from the menu.

export type Direction = "up" | "down" | "left" | "right";

const scopes: HTMLElement[] = [];
const remembered = new WeakMap<HTMLElement, HTMLElement>();

/** Confines the arrows to [el] (a dialog, the menu) until the returned function is called. */
export function pushScope(el: HTMLElement): () => void {
  scopes.push(el);
  return () => {
    const i = scopes.lastIndexOf(el);
    if (i >= 0) scopes.splice(i, 1);
  };
}

/** The innermost scope, or null for the page itself. */
export function topScope(): HTMLElement | null {
  return scopes[scopes.length - 1] ?? null;
}

/** For the console in `npm run dev`. */
export function debugState() {
  return { scopes: scopes.map((el) => `${el.tagName}.${el.className} connected=${el.isConnected}`), current: current()?.textContent };
}

function scope(): HTMLElement {
  return scopes[scopes.length - 1] ?? document.getElementById("content") ?? document.body;
}

function focusables(within: HTMLElement): HTMLElement[] {
  return Array.from(within.querySelectorAll<HTMLElement>(".focusable")).filter(
    (el) => el.offsetParent !== null && !el.hasAttribute("disabled"),
  );
}

export function current(): HTMLElement | null {
  const el = document.activeElement as HTMLElement | null;
  return el && el.classList.contains("focusable") && scope().contains(el) ? el : null;
}

function groupOf(el: HTMLElement): HTMLElement | null {
  return el.parentElement?.closest<HTMLElement>("[data-group]") ?? null;
}

export function focus(el: HTMLElement) {
  el.focus({ preventScroll: true });
  for (let up = el.parentElement; up; up = up.parentElement) {
    if (up.hasAttribute("data-group") || up.hasAttribute("data-remember")) remembered.set(up, el);
  }
  reveal(el);
}

/**
 * Scrolls what holds [el] to show it: sideways just enough, keeping the box's padding (a row's
 * gutter) clear; down a `data-snap` box (Home's rows), the row holding it goes to the top.
 * Scroll boxes are positioned, so offsets add up to them (rects would be off under the
 * desktop's zoom).
 */
function reveal(el: HTMLElement) {
  for (let box = el.parentElement; box && box.id !== "content"; box = box.parentElement) {
    if (box.scrollWidth > box.clientWidth) {
      const margin = parseFloat(getComputedStyle(box).paddingLeft) || 0;
      const left = offsetIn(el, box).x;
      if (left - margin < box.scrollLeft) box.scrollLeft = left - margin;
      else if (left + el.offsetWidth + margin > box.scrollLeft + box.clientWidth) {
        box.scrollLeft = left + el.offsetWidth + margin - box.clientWidth;
      }
    }
    if (box.scrollHeight > box.clientHeight) {
      if (box.hasAttribute("data-snap")) {
        let child: HTMLElement = el;
        while (child.parentElement && child.parentElement !== box) child = child.parentElement;
        box.scrollTop = child.offsetTop;
      } else {
        const top = offsetIn(el, box).y;
        if (top - 24 < box.scrollTop) box.scrollTop = top - 24;
        else if (top + el.offsetHeight + 24 > box.scrollTop + box.clientHeight) {
          box.scrollTop = top + el.offsetHeight + 24 - box.clientHeight;
        }
      }
    }
  }
}

function offsetIn(el: HTMLElement, box: HTMLElement): { x: number; y: number } {
  let x = 0;
  let y = 0;
  for (let n: HTMLElement | null = el; n && n !== box; n = n.offsetParent as HTMLElement | null) {
    x += n.offsetLeft;
    y += n.offsetTop;
  }
  return { x, y };
}

/** Focuses the scope's remembered or first focusable; false when it has none. */
export function focusFirst(within: HTMLElement = scope()): boolean {
  const kept = remembered.get(within);
  const target = kept && kept.isConnected && within.contains(kept) ? kept : focusables(within)[0];
  if (!target) return false;
  focus(target);
  return true;
}

/** Moves focus; false when nothing lies that way (the caller may open the menu). */
export function move(direction: Direction): boolean {
  const from = current();
  if (!from) return focusFirst();
  const a = from.getBoundingClientRect();
  const vertical = direction === "up" || direction === "down";
  const nearest = (within: HTMLElement) => {
    const candidates = focusables(within)
      .filter((el) => el !== from)
      .map((el) => ({ el, b: el.getBoundingClientRect() }))
      .filter(({ b }) => distance(a, b, direction) < Infinity);
    // Up and Down go to the next line first (the row below, even when its cards end short of
    // this column, as on Android TV), then the nearest in it.
    let line = candidates;
    if (vertical && candidates.length > 0) {
      const edge = (b: DOMRect) => (direction === "down" ? b.top : -b.bottom);
      const first = Math.min(...candidates.map(({ b }) => edge(b)));
      line = candidates.filter(({ b }) => edge(b) < first + b.height / 2);
    }
    let found: HTMLElement | null = null;
    let bestScore = Infinity;
    for (const { el, b } of line) {
      const score = distance(a, b, direction);
      if (score < bestScore) {
        bestScore = score;
        found = el;
      }
    }
    return found;
  };
  // Sideways stays in the row (or bar) while it has more that way: what scrolled under it
  // (Music's grid under its tabs) is level with it but isn't next.
  const own = direction === "left" || direction === "right" ? groupOf(from) : null;
  let best = own ? nearest(own) : null;
  if (!best) best = nearest(scope());
  if (!best) return false;
  // Into another row or grid: where it was left, as Android TV does.
  const group = groupOf(best);
  if (group && group !== groupOf(from)) {
    const kept = remembered.get(group);
    if (kept && kept.isConnected && kept.offsetParent !== null) best = kept;
  }
  focus(best);
  return true;
}

/**
 * How far [b] is from [a] going [direction]: Infinity when it isn't that way. Left and Right
 * stay in the row (only what overlaps it); Up and Down prefer the same column, else the
 * nearest, the offset across counting twice.
 */
function distance(a: DOMRect, b: DOMRect, direction: Direction): number {
  let along: number;
  let across: number;
  let overlap: number;
  if (direction === "left" || direction === "right") {
    along = direction === "right" ? b.left - a.right : a.left - b.right;
    if ((direction === "right" ? b.left + b.width / 2 <= a.left + a.width / 2 : b.left + b.width / 2 >= a.left + a.width / 2)) return Infinity;
    overlap = Math.min(a.bottom, b.bottom) - Math.max(a.top, b.top);
    across = Math.abs(a.top + a.height / 2 - (b.top + b.height / 2));
  } else {
    along = direction === "down" ? b.top - a.bottom : a.top - b.bottom;
    // Below means starting past the middle (above, ending before it): the focused card is
    // scaled up, so its neighbours in the row would otherwise look a little below it.
    if ((direction === "down" ? b.top <= a.top + a.height / 2 : b.bottom >= a.top + a.height / 2)) return Infinity;
    overlap = Math.min(a.right, b.right) - Math.max(a.left, b.left);
    across = Math.abs(a.left + a.width / 2 - (b.left + b.width / 2));
  }
  const gap = Math.max(along, 0);
  if (overlap > 0) return gap;
  return direction === "left" || direction === "right" ? Infinity : 100_000 + gap + 2 * across;
}
