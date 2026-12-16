import { memo } from "preact/compat";
import { useEffect, useRef } from "preact/hooks";
import type { VideoCard } from "../types";

/**
 * One card: a poster (2:3) or, [wide], a backdrop (16:9) with the title under it. [onMenu] is
 * its long press (VIDEO-12: Samsung's remote has no menu key).
 */
export function Card({ card, wide, onFocus, onOpen, onMenu }: {
  card: VideoCard;
  wide?: boolean;
  onFocus?: (card: VideoCard) => void;
  onOpen?: (card: VideoCard) => void;
  onMenu?: (card: VideoCard) => void;
}) {
  const image = wide ? card.backdropUri || card.posterUri : card.seriesPosterUri || card.posterUri;
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = ref.current;
    if (!el || !onMenu) return;
    const menu = (e: Event) => {
      e.preventDefault();
      onMenu(card);
    };
    el.addEventListener("longpress", menu);
    return () => el.removeEventListener("longpress", menu);
  }, [card, onMenu]);
  return (
    <div
      ref={ref}
      class={wide ? "card wide focusable" : "card focusable"}
      tabIndex={-1}
      onFocus={() => onFocus?.(card)}
      onClick={() => onOpen?.(card)}
    >
      <div class="art">
        {image ? <img src={image} loading="lazy" alt="" /> : <span class="placeholder">{card.title}</span>}
        {card.progress != null && card.progress > 0 && (
          <div class="progress"><div style={{ width: `${Math.min(card.progress, 1) * 100}%` }} /></div>
        )}
      </div>
      {wide && <div class="caption">{card.title}</div>}
    </div>
  );
}

/**
 * A titled row of cards that scrolls sideways; empty rows aren't shown. Memoized, so Home's
 * hero changing doesn't redraw every card.
 */
export const Row = memo(function Row({ title, cards, wide, onFocus, onOpen, onMenu }: {
  title: string;
  cards: VideoCard[] | undefined;
  wide?: boolean;
  onFocus?: (card: VideoCard) => void;
  onOpen?: (card: VideoCard) => void;
  onMenu?: (card: VideoCard) => void;
}) {
  if (!cards || cards.length === 0) return null;
  return (
    <section class="row">
      <h3>{title}</h3>
      <div class="cards" data-group>
        {cards.map((card) => (
          <Card key={card.id} card={card} wide={wide} onFocus={onFocus} onOpen={onOpen} onMenu={onMenu} />
        ))}
      </div>
    </section>
  );
});
