import { useState } from "preact/hooks";
import { core } from "../core";
import type { SessionInfo } from "../types";
import { Dialog } from "../ui/Dialog";

declare const __APP_VERSION__: string;

/** The server, who is signed in (SIGN-9) and Sign out, asked first (SIGN-10). */
export function Profile({ session }: { session: SessionInfo }) {
  const [asking, setAsking] = useState(false);
  return (
    <div class="screen profile">
      <h1>Profile</h1>
      <dl class="facts">
        <dt>Server</dt>
        <dd>{session.endpoint}</dd>
        {session.user && (
          <>
            <dt>Connected as</dt>
            <dd>{session.user}</dd>
          </>
        )}
        <dt>Version</dt>
        <dd>{__APP_VERSION__}</dd>
      </dl>
      <div class="buttons">
        <button class="button focusable" tabIndex={-1} onClick={() => setAsking(true)}>Sign out</button>
      </div>
      {asking && (
        <Dialog title={`Sign out of ${session.endpoint}?`} onCancel={() => setAsking(false)}>
          <p class="muted">You'll need a new sign-in code to come back.</p>
          <div class="buttons">
            <button class="button focusable" tabIndex={-1} onClick={() => setAsking(false)}>Cancel</button>
            <button class="button danger focusable" tabIndex={-1} onClick={() => void core.call("signOut")}>Sign out</button>
          </div>
        </Dialog>
      )}
    </div>
  );
}
