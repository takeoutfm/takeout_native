import { useEffect, useRef, useState } from "preact/hooks";
import type { VideoCard } from "../types";
import { Card } from "./Row";

const columns = 6;
/** A card's height and the space under it (styles.css: .grid-cells .card, .square). */
const posterRow = 404 + 36;
const squareRow = 330 + 36;
/** Rows drawn above and below the focused one: the TV's CPU can't hold 1,000 posters. */
const before = 3;
const after = 4;

/**
 * Cards six to a row (tv.md: the shared 6-column grid), drawn only near focus: the rows
 * around the focused card, with space standing in for the rest, so Down always finds the next
 * row drawn and the page scrolls as if all were there.
 */
export function Grid({ cards, onOpen, square }: { cards: VideoCard[]; onOpen: (card: VideoCard) => void; square?: boolean }) {
  const rowHeight = square ? squareRow : posterRow;
  const [row, setRow] = useState(0);
  const rows = Math.ceil(cards.length / columns);
  const first = Math.max(0, row - before);
  const last = Math.min(rows - 1, row + after);
  const shown = cards.slice(first * columns, (last + 1) * columns);
  const box = useRef<HTMLDivElement>(null);
  useEffect(() => {
    setRow(0);
  }, [cards]);
  return (
    <div class="grid" ref={box} data-group>
      <div style={{ height: `${first * rowHeight}px` }} />
      <div class="grid-cells">
        {shown.map((card, i) => (
          <Card
            key={card.id}
            card={card}
            square={square}
            onFocus={() => setRow(Math.floor((first * columns + i) / columns))}
            onOpen={onOpen}
          />
        ))}
      </div>
      <div style={{ height: `${Math.max(0, rows - 1 - last) * rowHeight}px` }} />
    </div>
  );
}
