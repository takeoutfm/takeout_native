import type { ComponentChildren } from "preact";
import { useEffect, useRef } from "preact/hooks";
import { focusFirst, pushScope } from "../focus";
import { onBack } from "../keys";

/** A question over the page: the arrows stay in it, Back is [onCancel]. */
export function Dialog({ title, children, onCancel }: {
  title: string;
  children: ComponentChildren;
  onCancel: () => void;
}) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const before = document.activeElement as HTMLElement | null;
    const pop = pushScope(ref.current!);
    focusFirst(ref.current!);
    const unback = onBack(() => {
      onCancel();
      return true;
    });
    return () => {
      unback();
      pop();
      before?.focus({ preventScroll: true });
    };
  }, []);
  return (
    <div class="scrim">
      <div class="dialog" ref={ref} role="dialog">
        <h2>{title}</h2>
        {children}
      </div>
    </div>
  );
}
