import type { ComponentChildren } from "preact";
import { useEffect, useRef } from "preact/hooks";
import { current, focusFirst, pushScope, topScope } from "../focus";
import { onBack } from "../keys";
import { close } from "../nav";

/**
 * A page opened over the sections (nav.ts): its own focus scope, and Back closes it. Its
 * content arrives after it draws and can change under focus (Play becomes Resume once the
 * offset comes): whenever it's the top page and nothing in it has focus, its remembered or
 * first focusable gets it.
 */
export function Page({ children, class: extra, top }: { children: ComponentChildren; class?: string; top: boolean }) {
  const ref = useRef<HTMLDivElement>(null);
  useEffect(() => {
    const el = ref.current!;
    const pop = pushScope(el);
    const unback = onBack(() => {
      close();
      return true;
    });
    const refocus = () => {
      if (topScope() === el && !current()) focusFirst(el);
    };
    refocus();
    const watcher = new MutationObserver(refocus);
    watcher.observe(el, { childList: true, subtree: true });
    return () => {
      watcher.disconnect();
      unback();
      pop();
    };
  }, []);
  return (
    <div class={`page${top ? "" : " under"}${extra ? " " + extra : ""}`} ref={ref} data-remember>
      {children}
    </div>
  );
}
