import { Icon, type IconName } from "./icons";

/**
 * A player's round button showing only its symbol, as the Android TV's; its name shows under it
 * while focused, since the symbol alone may not say what it does.
 */
export function IconButton({ icon, label, onClick, filled, primary, active, class: extra }: {
  icon: IconName;
  label: string;
  onClick: () => void;
  filled?: boolean;
  /** Play/Pause: the accent colour. */
  primary?: boolean;
  /** On (Repeat, a ♥): the symbol in the accent colour. */
  active?: boolean;
  class?: string;
}) {
  const cls = ["button", "icon-button", "focusable", primary && "primary", active && "active", extra].filter((x) => x).join(" ");
  return (
    <button class={cls} tabIndex={-1} aria-label={label} onClick={onClick}>
      <Icon name={icon} size={48} filled={filled} />
      <span class="tip">{label}</span>
    </button>
  );
}
