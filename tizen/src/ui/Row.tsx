import { memo } from "preact/compat";
import type { VideoCard } from "../types";

/** One card: a poster (2:3) or, [wide], a backdrop (16:9) with the title under it. */
export function Card({ card, wide, onFocus, onOpen }: {
  card: VideoCard;
  wide?: boolean;
  onFocus?: (card: VideoCard) => void;
  onOpen?: (card: VideoCard) => void;
}) {
  const image = wide ? card.backdropUri || card.posterUri : card.seriesPosterUri || card.posterUri;
  return (
    <div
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
export const Row = memo(function Row({ title, cards, wide, onFocus, onOpen }: {
  title: string;
  cards: VideoCard[] | undefined;
  wide?: boolean;
  onFocus?: (card: VideoCard) => void;
  onOpen?: (card: VideoCard) => void;
}) {
  if (!cards || cards.length === 0) return null;
  return (
    <section class="row">
      <h3>{title}</h3>
      <div class="cards" data-group>
        {cards.map((card) => (
          <Card key={card.id} card={card} wide={wide} onFocus={onFocus} onOpen={onOpen} />
        ))}
      </div>
    </section>
  );
});
