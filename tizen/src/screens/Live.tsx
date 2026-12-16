import { useEffect, useRef, useState } from "preact/hooks";
import { core } from "../core";
import { focus } from "../focus";
import { onKey } from "../keys";
import { open } from "../nav";
import { clockTime, programTitle, timeLeft, type LiveChannel, type LiveGuideView, type LiveProgram } from "../types";

const minuteMs = 60_000;
const halfHour = 30 * minuteMs;
const hour = 60 * minuteMs;
const day = 24 * hour;
/** Pixels per minute across the grid (30 minutes: 240 px). */
const px = 8;
const rowHeight = 96;

const half = (ms: number) => Math.floor(ms / halfHour) * halfHour;

function midnight(ms: number): number {
  const d = new Date(ms);
  d.setHours(0, 0, 0, 0);
  return d.getTime();
}

/** On [channel] at [t]: the program on, else the next to start, else the last (GuideGrid.kt's focusAt). */
function focusAt(channel: LiveChannel, t: number): LiveProgram | null {
  const ps = channel.programs;
  return ps.find((p) => t >= p.startMs && t < p.endMs) ?? ps.find((p) => p.startMs > t) ?? ps.filter((p) => p.endMs <= t).pop() ?? null;
}

interface Model {
  guide: LiveGuideView | null;
  error: string | null;
  loading: boolean;
  /** The server's time (ms), as of the last tick. */
  now: number;
  /** When the guide was last fetched (the app's clock); 0: never, or the last reload failed. */
  fetchedAt: number;
  /** The grid's first half hour: now's, and it doesn't go back. */
  start: number;
  /** The time at the grid's left edge. */
  viewStart: number;
  /** The first channel row shown. */
  top: number;
  /** The selected channel (index) and program. */
  channel: number;
  program: LiveProgram | null;
  /** The remote's time in the grid: Up and Down land on what overlaps it. */
  anchor: number;
}

/**
 * Live (LIVE-1–4; tv.md, "Live (channels)"): the focused program large at the top with the
 * clock, the days up to the end of the schedule, then the channels by time. The grid is one
 * focusable taking the arrows itself: focus is a channel and a time, so Up and Down land on what
 * overlaps that time without scrolling sideways, and Left and Right step program by program. OK
 * on a program that's on tunes it; on a later one, its details; a long press, the details of
 * either. Fetched in windows as it scrolls; kept current while seen (keeping-current.md).
 */
export function Live() {
  const m = useRef<Model>({
    guide: null, error: null, loading: false, now: Date.now(), fetchedAt: 0,
    start: 0, viewStart: 0, top: 0, channel: 0, program: null, anchor: 0,
  }).current;
  const [, draw] = useState(0);
  const redraw = () => draw((n) => n + 1);
  const grid = useRef<HTMLDivElement>(null);
  const area = useRef<HTMLDivElement>(null);
  const alive = useRef(true);
  // How much the grid shows, measured once it's laid out.
  const size = useRef({ width: 1400, rows: 5 });

  const viewLength = () => (size.current.width / px) * minuteMs;
  const serverNow = () => Date.now() + (m.guide?.skewMs ?? 0);
  const channels = () => m.guide?.channels ?? [];

  function load() {
    m.loading = true;
    core.call<LiveGuideView | null>("guideReload").then(
      (g) => {
        if (!alive.current) return;
        m.loading = false;
        if (g) {
          m.guide = g;
          m.error = null;
          m.fetchedAt = Date.now();
          m.now = serverNow();
          if (m.start === 0) {
            m.start = half(m.now);
            m.viewStart = m.start;
            m.anchor = m.now;
          }
          if (!m.program) select(0, channels()[0] ? focusAt(channels()[0], m.now) : null);
          ensureView();
        } else if (!m.guide) {
          m.error = "Can't load the guide. Trying again in a minute.";
        }
        redraw();
      },
      (e) => {
        if (!alive.current) return;
        m.loading = false;
        if (!m.guide) m.error = `Can't load the guide: ${e.message || e.kind}.`;
        redraw();
      },
    );
  }

  /** Fetches what the view (and 6 hours past it) needs, if it isn't fetched yet. */
  function ensureView() {
    if (!m.guide) return;
    const from = m.viewStart;
    const until = m.viewStart + viewLength() + 6 * hour;
    core.call<LiveGuideView | null>("guideEnsure", { fromMs: Math.floor(from), untilMs: Math.ceil(until) }).then(
      (g) => {
        if (g && alive.current) {
          m.guide = g;
          redraw();
        }
      },
      () => {},
    );
  }

  /**
   * Keeps up with the time (LIVE-4): the clock, a fresh guide once it's 30 minutes old (a failed
   * reload is tried again next minute), the grid's start at now's half hour (a view in the past
   * comes to now), the remote's time not falling behind, and a selected program that has ended
   * giving way to what's on now on its channel.
   */
  function catchUp() {
    m.now = serverNow();
    if (!m.loading && Date.now() - m.fetchedAt > 30 * minuteMs) load();
    const h = half(m.now);
    if (m.start !== 0 && h > m.start) {
      m.start = h;
      if (m.viewStart < h) {
        m.viewStart = h;
        ensureView();
      }
    }
    m.anchor = Math.max(m.anchor, m.now);
    const c = channels()[m.channel];
    if (m.program && m.program.endMs <= m.now && c) m.program = focusAt(c, m.now);
    redraw();
  }

  function select(channel: number, program: LiveProgram | null) {
    if (!program) return;
    m.channel = channel;
    m.program = program;
  }

  function revealRow(i: number) {
    const rows = size.current.rows;
    if (i < m.top) m.top = i;
    else if (i >= m.top + rows) m.top = i - rows + 1;
  }

  /** Scrolls so [p]'s start (or now, if it's on) is in view. */
  function reveal(p: LiveProgram) {
    const from = Math.max(p.startMs, m.now);
    const before = m.viewStart;
    if (from < m.viewStart) m.viewStart = Math.max(m.start, half(from));
    else if (from >= m.viewStart + viewLength() - halfHour) m.viewStart = Math.max(m.start, half(from) - halfHour);
    if (m.viewStart !== before) ensureView();
    revealRow(m.channel);
  }

  /** Left and Right: the program before or after; false when there's none that way. */
  function moveProgram(delta: number): boolean {
    const c = channels()[m.channel];
    const p = m.program;
    if (!c || !p) return false;
    const to = delta > 0
      ? c.programs.find((q) => q.startMs > p.startMs)
      // the guide doesn't go back in time
      : c.programs.filter((q) => q.startMs < p.startMs && q.endMs > m.now).pop();
    if (!to) {
      // nothing fetched past the edge yet: it's on its way
      if (delta > 0) {
        void core.call<LiveGuideView | null>("guideEnsure", { fromMs: p.endMs, untilMs: p.endMs + 6 * hour }).then((g) => {
          if (g && alive.current) {
            m.guide = g;
            redraw();
          }
        }, () => {});
        return true;
      }
      return false;
    }
    select(m.channel, to);
    m.anchor = Math.max(to.startMs, m.now);
    reveal(to);
    redraw();
    return true;
  }

  /** Up and Down: the program on the next channel at the remote's time; false past the ends. */
  function moveChannel(delta: number): boolean {
    const i = Math.min(Math.max(m.channel + delta, 0), channels().length - 1);
    if (i === m.channel) return false;
    const p = focusAt(channels()[i], Math.max(m.anchor, m.now));
    if (!p) return false;
    select(i, p);
    // as most guides: the time across stays put, unless the program is out of view
    if (p.endMs <= m.viewStart || p.startMs >= m.viewStart + viewLength()) reveal(p);
    else revealRow(i);
    redraw();
    return true;
  }

  /** To [t] on the selected channel: the view there, and the program at it. */
  function goTo(t: number) {
    m.anchor = Math.max(t, m.now);
    m.viewStart = Math.max(m.start, half(m.anchor));
    ensureView();
    const c = channels()[m.channel];
    if (c) select(m.channel, focusAt(c, m.anchor));
    redraw();
  }

  function act(details: boolean) {
    const p = m.program;
    const c = channels()[m.channel];
    if (!p || !c) return;
    const on = m.now >= p.startMs && m.now < p.endMs;
    if (on && !details && p.kind !== "reserved") open({ kind: "live", channel: c.name });
    else if (p.videoId) open({ kind: "details", id: p.videoId });
  }

  // The guide, and the clock: a minute tick only while seen; caught up at once when seen again
  // and after a clock jump (Art Mode stops scripts; the tick finds the time moved on).
  useEffect(() => {
    alive.current = true;
    load();
    let timer = 0;
    const start = () => {
      clearInterval(timer);
      clearTimeout(timer);
      if (document.hidden) return;
      // at the minute, then each minute (repeating: a tick that goes wrong can't stop it)
      timer = window.setTimeout(() => {
        catchUp();
        timer = window.setInterval(catchUp, minuteMs);
      }, minuteMs - (Date.now() % minuteMs) + 50);
    };
    const seen = () => {
      if (!document.hidden) catchUp();
      start();
    };
    start();
    document.addEventListener("visibilitychange", seen);
    window.addEventListener("takeout:page-shown", seen);
    return () => {
      alive.current = false;
      clearInterval(timer);
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", seen);
      window.removeEventListener("takeout:page-shown", seen);
    };
  }, []);

  // The grid's keys: the arrows (data-arrows="all"), OK, a long press, Channel ± by the page.
  useEffect(() => {
    const el = grid.current;
    if (!el) return;
    const arrow = (e: Event) => {
      const key = (e as CustomEvent).detail as string;
      const used = key === "left" ? moveProgram(-1) : key === "right" ? moveProgram(1)
        : key === "up" ? moveChannel(-1) : moveChannel(1) || true; // nothing under the last channel
      if (used) e.preventDefault();
    };
    const long = (e: Event) => {
      e.preventDefault();
      act(true);
    };
    el.addEventListener("arrow", arrow);
    el.addEventListener("longpress", long);
    const off = onKey((key) => {
      if (document.activeElement !== el) return false;
      if (key === "channelUp") return moveChannel(-size.current.rows) || true;
      if (key === "channelDown") return moveChannel(size.current.rows) || true;
      return false;
    });
    return () => {
      el.removeEventListener("arrow", arrow);
      el.removeEventListener("longpress", long);
      off();
    };
  }, [!!m.guide]);

  // Measure the grid once it's there; the first time, focus it.
  useEffect(() => {
    if (!m.guide || !area.current) return;
    const width = area.current.clientWidth;
    const rows = Math.max(1, Math.floor((area.current.clientHeight - 48) / rowHeight));
    if (width !== size.current.width || rows !== size.current.rows) {
      size.current = { width, rows };
      ensureView();
      redraw();
    }
  }, [!!m.guide]);
  useEffect(() => {
    // the grid, not the first day, unless the side menu has focus
    const active = document.activeElement as HTMLElement | null;
    if (m.guide && grid.current && !(active && active.closest("nav.menu, .menu"))) focus(grid.current);
  }, [!!m.guide]);

  const g = m.guide;
  if (!g) {
    return (
      <div class="screen">
        <h1>Live</h1>
        {m.error ? <p class="error">{m.error}</p> : <div class="spinner" />}
      </div>
    );
  }
  if (g.channels.length === 0) {
    return (
      <div class="screen">
        <h1>Live</h1>
        <p class="muted">No channels.</p>
      </div>
    );
  }

  const now = m.now;
  const viewStart = m.viewStart;
  const viewEnd = viewStart + viewLength();
  const x = (t: number) => ((t - viewStart) / minuteMs) * px;
  const p = m.program;
  const channel = g.channels[m.channel];
  const on = !!p && now >= p.startMs && now < p.endMs;
  const dayLabel = (ms: number) => {
    const days = Math.round((midnight(ms) - midnight(now)) / day);
    if (days === 0) return "Today";
    if (days === 1) return "Tomorrow";
    const d = new Date(ms);
    return `${["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"][d.getDay()]} ${d.getDate()}`;
  };
  const last = g.horizonMs || g.endMs;
  const days: number[] = [];
  for (let d = midnight(now); d < last && days.length < 14; d = midnight(d + day + 2 * hour)) days.push(d);
  const halves: number[] = [];
  for (let t = viewStart; t < viewEnd; t += halfHour) halves.push(t);
  const rows = g.channels.slice(m.top, m.top + size.current.rows);
  const cell = (from: number, to: number) => {
    const left = Math.max(0, x(from));
    const right = Math.min(size.current.width, x(to));
    return { left: `${left}px`, width: `${Math.max(0, right - left - 4)}px` };
  };

  return (
    <div class="screen live">
      <header class="live-head">
        {p && (p.backdropUri || p.imageUri) && <img class="live-art" src={p.backdropUri || p.imageUri} alt="" />}
        <div class="live-shade" />
        <div class="live-clock">{clockTime(now)}</div>
        {p && (
          <div class="live-text">
            {p.block && p.kind !== "reserved" && <p class="live-block">{p.block}</p>}
            <h1>{programTitle(p)}</h1>
            <p class="live-sub">{p.kind === "reserved" ? p.subtitle || "Programs announced the day before" : p.subtitle}</p>
            <p class="muted">
              {[channel?.name, `${dayLabel(p.startMs)} ${clockTime(p.startMs)} – ${clockTime(p.endMs)}`, p.rating, on ? timeLeft(p.endMs - now) : ""]
                .filter((s) => s)
                .join("  ·  ")}
            </p>
          </div>
        )}
      </header>
      <div class="chips live-days" data-group>
        {days.map((d) => (
          <button
            key={d}
            class={`chip focusable${midnight(Math.max(viewStart, now)) === d ? " chosen" : ""}`}
            tabIndex={-1}
            onClick={() => {
              // this time of day on that day (today: now)
              goTo(d === midnight(now) ? now : d + (now - midnight(now)));
              if (grid.current) focus(grid.current);
            }}
          >
            {dayLabel(d)}
          </button>
        ))}
      </div>
      <div class="guide">
        <div class="guide-names">
          {rows.map((c, i) => (
            <div key={c.name} class={`guide-name${m.top + i === m.channel ? " current" : ""}`}>{c.name}</div>
          ))}
        </div>
        <div
          class="guide-grid focusable"
          tabIndex={-1}
          data-arrows="all"
          ref={(el) => {
            grid.current = el;
            area.current = el;
          }}
          onClick={() => act(false)}
        >
          <div class="guide-ruler">
            {halves.map((t) => (
              <span key={t} style={{ left: `${x(t)}px` }} class={midnight(t) === t ? "day" : ""}>
                {midnight(t) === t ? dayLabel(t) : clockTime(t)}
              </span>
            ))}
          </div>
          {rows.map((c, i) => (
            <div key={c.name} class="guide-row" style={{ top: `${48 + i * rowHeight}px` }}>
              {c.music
                .filter((b) => b.endMs > viewStart && b.startMs < viewEnd)
                .map((b) => (
                  <div key={`m${b.startMs}`} class="guide-cell music" style={cell(b.startMs, b.endMs)}>
                    <b>Music</b>
                    <span>{clockTime(b.startMs)}</span>
                  </div>
                ))}
              {c.programs
                .filter((q) => q.endMs > viewStart && q.startMs < viewEnd)
                .map((q) => {
                  const selected = m.top + i === m.channel && p?.startMs === q.startMs;
                  const cls = [
                    "guide-cell",
                    q.block ? "special" : "",
                    q.kind === "offair" || q.endMs <= now ? "dim" : "",
                    selected ? "selected" : "",
                  ].filter((s) => s).join(" ");
                  return (
                    <div key={q.startMs} class={cls} style={cell(q.startMs, q.endMs)}>
                      <b>{(q.startMs < viewStart ? "‹ " : "") + programTitle(q)}</b>
                      <span>{q.kind === "reserved" || q.kind === "episode" ? q.subtitle : q.block || clockTime(q.startMs)}</span>
                    </div>
                  );
                })}
            </div>
          ))}
          {now >= viewStart && now < viewEnd && <div class="guide-now" style={{ left: `${x(now)}px` }} />}
        </div>
      </div>
    </div>
  );
}
