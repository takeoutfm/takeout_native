import { useEffect, useRef, useState } from "preact/hooks";
import { core, isCallError, type CallError } from "../core";
import { focus, focusFirst } from "../focus";
import type { LinkCode } from "../types";
import { Qr } from "../ui/Qr";

declare const __DEFAULT_SERVER__: string;

// SIGN-4: the last server used, else takeout.fm (in desktop Chrome, the dev proxy's own origin;
// a development build for the TV may name another: TAKEOUT_DEFAULT_SERVER).
const lastServerKey = "lastServer";
const defaultServer = __DEFAULT_SERVER__ || (import.meta.env.DEV ? location.origin : "https://takeout.fm");

type State =
  | { step: "server"; error?: string }
  | { step: "asking" }
  | { step: "code"; code: LinkCode; until: number }
  | { step: "expired" };

/**
 * Sign-in by device code (SIGN-1, 2, 4, 5): the server, then a code to approve at
 * <server>/link (also as a QR code), its time left, and a new one once it expires. The shell
 * swaps this page for the app when the session says it's signed in.
 */
export function SignIn() {
  const [server, setServer] = useState(() => localStorage.getItem(lastServerKey) || defaultServer);
  const [editing, setEditing] = useState(false);
  const [state, setState] = useState<State>({ step: "server" });
  const [now, setNow] = useState(Date.now());
  const page = useRef<HTMLDivElement>(null);
  const input = useRef<HTMLInputElement>(null);

  // The time left ticks only while a code shows.
  const showing = state.step === "code";
  useEffect(() => {
    if (!showing) return;
    const timer = setInterval(() => setNow(Date.now()), 1000);
    return () => clearInterval(timer);
  }, [showing]);

  useEffect(() => {
    if (editing) input.current?.focus();
  }, [editing]);

  // Focus after each step's buttons are drawn.
  useEffect(() => {
    if (state.step !== "asking") focusFirst(page.current!);
  }, [state.step]);

  async function ask() {
    setState({ step: "asking" });
    try {
      const code = await core.call<LinkCode>("requestCode", { host: server });
      localStorage.setItem(lastServerKey, server);
      setState({ step: "code", code, until: Date.now() + code.expiresIn * 1000 });
      setNow(Date.now());
      const approved = await core.call<boolean>("awaitCode");
      // Approved: the session changes and the shell moves on; a newer code or Back cancels this.
      if (!approved) setState({ step: "expired" });
    } catch (e) {
      if (isCallError(e) && e.kind === "cancelled") return;
      setState({ step: "server", error: reason(e, server) });
    }
  }

  function back() {
    void core.call("cancelCode").catch(() => {});
    setState({ step: "server" });
  }

  function commit() {
    setServer((s) => s.trim());
    setEditing(false);
    const field = page.current?.querySelector<HTMLElement>(".field");
    if (field) setTimeout(() => focus(field));
  }

  return (
    <div class="signin" ref={page}>
      <h1 class="brand-large">TAKEOUT</h1>
      {(state.step === "server" || state.step === "asking") && (
        <div class="panel">
          <p class="lead">Sign in to your Takeout server.</p>
          <label class="field-label">Server</label>
          {editing ? (
            <input
              ref={input}
              class="field focusable"
              type="url"
              value={server}
              onInput={(e) => setServer((e.target as HTMLInputElement).value)}
              onKeyDown={(e) => {
                // Enter, or the TV keyboard's Done (65376) and Cancel (65385).
                if (e.keyCode === 13 || e.keyCode === 65376 || e.keyCode === 65385) commit();
              }}
              onBlur={commit}
            />
          ) : (
            <div class="field focusable" tabIndex={-1} onClick={() => setEditing(true)}>{server}</div>
          )}
          {state.step === "server" && state.error && <p class="error">{state.error}</p>}
          <div class="buttons">
            <button class="button primary focusable" tabIndex={-1} disabled={state.step === "asking"} onClick={ask}>
              {state.step === "asking" ? "Asking for a code…" : "Get a sign-in code"}
            </button>
          </div>
        </div>
      )}
      {state.step === "code" && (
        <div class="panel code-panel">
          <div>
            <p class="lead">On your phone or computer, go to</p>
            <p class="link">{state.code.link}</p>
            <p class="lead">and enter this code:</p>
            <p class="code">{state.code.code}</p>
            <p class="muted">{timeLeft(state.until - now)}</p>
            <div class="buttons">
              <button class="button focusable" tabIndex={-1} onClick={back}>Change server</button>
            </div>
          </div>
          <div class="qr-box">
            <Qr text={state.code.link} size={300} />
            <p class="muted">Or scan this</p>
          </div>
        </div>
      )}
      {state.step === "expired" && (
        <div class="panel">
          <p class="lead">The code expired before it was approved.</p>
          <div class="buttons">
            <button class="button primary focusable" tabIndex={-1} onClick={ask}>Get a new code</button>
            <button class="button focusable" tabIndex={-1} onClick={back}>Change server</button>
          </div>
        </div>
      )}
    </div>
  );
}

function timeLeft(ms: number): string {
  const s = Math.max(0, Math.round(ms / 1000));
  return `Expires in ${Math.floor(s / 60)}:${String(s % 60).padStart(2, "0")}`;
}

/** SIGN-5: why no code came, plainly. */
function reason(e: unknown, server: string): string {
  const error = e as CallError;
  if (isCallError(e) && error.kind === "http") return `${server} didn't give a sign-in code (${error.status}). Is it a Takeout server?`;
  if (isCallError(e) && error.kind === "argument") return `That isn't a server address.`;
  return `Can't reach ${server}. Check the address and the network.`;
}
