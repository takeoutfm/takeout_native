import { memo } from "preact/compat";
import { useEffect, useRef } from "preact/hooks";
import type { VideoCard } from "../types";

/**
 * One card: a poster (2:3) or, [wide], a backdrop (16:9) with the title under it. [onMenu] is
 * its long press (VIDEO-12: Samsung's remote has no menu key).
 */
export function Card({ card, wide, square, onFocus, onOpen, onMenu }: {
  card: VideoCard;
  wide?: boolean;
  /** 1:1 art (albums, artists, stations, podcasts) with the title and subtitle under it. */
  square?: boolean;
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
      class={`card${wide ? " wide" : ""}${square ? " square" : ""} focusable`}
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
      {(wide || square) && <div class="caption">{card.title}</div>}
      {square && card.subtitle && <div class="caption sub">{card.subtitle}</div>}
    </div>
  );
}

/**
 * A titled row of cards that scrolls sideways; empty rows aren't shown. Memoized, so Home's
 * hero changing doesn't redraw every card.
 */
export const Row = memo(function Row({ title, cards, wide, square, onFocus, onOpen, onMenu }: {
  title: string;
  cards: VideoCard[] | undefined;
  wide?: boolean;
  square?: boolean;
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
          <Card key={card.id} card={card} wide={wide} square={square} onFocus={onFocus} onOpen={onOpen} onMenu={onMenu} />
        ))}
      </div>
    </section>
  );
});
