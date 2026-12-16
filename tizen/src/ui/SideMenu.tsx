import { useEffect, useRef } from "preact/hooks";
import { focus, focusFirst, pushScope } from "../focus";
import { Icon, type IconName } from "./icons";

export interface Section {
  id: string;
  label: string;
  icon: IconName;
}

/**
 * The rail of section icons on the left (docs/design/tizen.md, "A side menu"): the current
 * one in the accent colour. [open], it widens over the page with the labels, the page dims and
 * the arrows stay in it; Right or Back closes it (the shell's keys).
 */
export function SideMenu({ sections, profile, current, open, onPick }: {
  sections: Section[];
  profile: Section;
  current: string;
  open: boolean;
  onPick: (id: string) => void;
}) {
  const ref = useRef<HTMLElement>(null);
  useEffect(() => {
    if (!open) return;
    const pop = pushScope(ref.current!);
    const here = ref.current!.querySelector<HTMLElement>(`[data-id="${current}"]`);
    if (here) focus(here);
    else focusFirst(ref.current!);
    return pop;
  }, [open]);

  const item = (s: Section) => (
    <div
      key={s.id}
      data-id={s.id}
      class={`entry${s.id === current ? " current" : ""}${open ? " focusable" : ""}`}
      tabIndex={-1}
      onClick={() => onPick(s.id)}
    >
      <Icon name={s.icon} filled={s.id === current} />
      <span class="label">{s.label}</span>
    </div>
  );

  return (
    <nav class={open ? "menu open" : "menu"} ref={ref}>
      <div class="brand">TAKEOUT</div>
      <div class="entries">{sections.map(item)}</div>
      <div class="entries bottom">{item(profile)}</div>
    </nav>
  );
}
