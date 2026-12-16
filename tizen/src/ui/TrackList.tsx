import { Fragment, type ComponentChildren } from "preact";
import { useEffect, useRef, useState } from "preact/hooks";
import { core } from "../core";
import { music, type MusicQueue, type QueueItem } from "../player/music";
import { Dialog } from "./Dialog";
import { Icon } from "./icons";

/** A row of a track list: what it shows, and how to get it alone for Play Next. */
export interface TrackRow {
  key: string;
  /** Its number, or a mark (an episode played). */
  number?: ComponentChildren;
  title: string;
  detail: string;
  /** Marks the playing one (the playing item's ETag). */
  etag?: string;
  /** The track as a queue item, for Play Next / Add to Queue (PLAY-4). */
  item: () => Promise<QueueItem | null>;
  /** Another choice in its long-press menu (an episode's Mark as Played, POD-7). */
  extra?: { label: string; run: () => void };
}

/** A track as a queue item, alone (the first item of its track queue). */
export function trackItem(trackId: string): () => Promise<QueueItem | null> {
  return () => core.call<MusicQueue>("trackQueue", { trackId }).then((q) => q.items[0] ?? null, () => null);
}

/**
 * Tracks as a list: OK plays from that one ([onPlay]); a long press offers Play Next and Add to
 * Queue (PLAY-4; Samsung's remote has no menu key), and the row's [TrackRow.extra]. [headings] are drawn above the rows at
 * those indexes (an album's discs). The playing one is marked.
 */
export function TrackList({ rows, onPlay, headings, playingKey }: {
  rows: TrackRow[];
  onPlay: (index: number) => void;
  /** A string is drawn as a disc heading; anything else as it is. */
  headings?: Record<number, ComponentChildren>;
  playingKey?: string | null;
}) {
  const [menu, setMenu] = useState<TrackRow | null>(null);
  return (
    <div class="tracks" data-group>
      {rows.map((row, i) => (
        <Fragment key={row.key}>
          {headings?.[i] != null && (typeof headings[i] === "string" ? <h3 class="disc">{headings[i]}</h3> : headings[i])}
          <Row row={row} playing={!!row.etag && row.etag === playingKey} onPlay={() => onPlay(i)} onMenu={() => setMenu(row)} />
        </Fragment>
      ))}
      {menu && (
        <Dialog title={menu.title} onCancel={() => setMenu(null)}>
          <p class="muted">{menu.detail}</p>
          <div class="buttons">
            <button class="button primary focusable" tabIndex={-1} onClick={() => queue(menu, false, () => setMenu(null))}>Play Next</button>
            <button class="button focusable" tabIndex={-1} onClick={() => queue(menu, true, () => setMenu(null))}>Add to Queue</button>
            {menu.extra && (
              <button class="button focusable" tabIndex={-1} onClick={() => { setMenu(null); menu.extra!.run(); }}>{menu.extra.label}</button>
            )}
          </div>
        </Dialog>
      )}
    </div>
  );
}

function queue(row: TrackRow, last: boolean, done: () => void) {
  done();
  void row.item().then((item) => item && music.enqueue([item], last));
}

function Row({ row, playing, onPlay, onMenu }: { row: TrackRow; playing: boolean; onPlay: () => void; onMenu: () => void }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = ref.current!;
    const menu = (e: Event) => {
      e.preventDefault();
      onMenu();
    };
    el.addEventListener("longpress", menu);
    return () => el.removeEventListener("longpress", menu);
  }, [row]);
  return (
    <div ref={ref} class={`track focusable${playing ? " playing" : ""}`} tabIndex={-1} onClick={onPlay}>
      <span class="number">{playing ? <Icon name="playing" size={32} /> : row.number ?? ""}</span>
      <span class="title">{row.title}</span>
      <span class="detail">{row.detail}</span>
    </div>
  );
}
