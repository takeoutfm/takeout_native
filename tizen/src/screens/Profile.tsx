import { useEffect, useRef, useState } from "preact/hooks";
import { core, isCallError, useWatch } from "../core";
import { focus } from "../focus";
import type { SessionInfo } from "../types";
import { Dialog } from "../ui/Dialog";
import { Qr } from "../ui/Qr";

declare const __APP_VERSION__: string;

const listenBrainzSettings = "https://listenbrainz.org/settings/";

/**
 * The server, who is signed in (SIGN-9), Track Activity (LISTEN-4: off until turned on, as on
 * the Android TV), ListenBrainz (LISTEN-5/7/8: connect with the token, then Submit Listens and
 * Disconnect) and Sign out, asked first (SIGN-10).
 */
export function Profile({ session }: { session: SessionInfo }) {
  const [asking, setAsking] = useState(false);
  const [connecting, setConnecting] = useState(false);
  const settings = useWatch<{ reportPlays: boolean; submitListens: boolean }>("settings");
  const lbz = useWatch<{ name: string } | null>("listenBrainz");
  const activity = settings?.reportPlays ?? false;
  const submit = settings?.submitListens ?? false;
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
        <dt>Track Activity</dt>
        <dd>
          <button
            class={`button toggle focusable${activity ? " on" : ""}`}
            tabIndex={-1}
            disabled={!settings}
            onClick={() => void core.call("setSettings", { reportPlays: !activity }).catch(() => {})}
          >
            {activity ? "On" : "Off"}
          </button>
          <p class="muted note">Tells your Takeout server what you listen to here, for its Activity and stats.</p>
        </dd>
        <dt>ListenBrainz</dt>
        <dd>
          {lbz ? (
            <>
              <div class="buttons inline" data-group>
                <button
                  class={`button toggle focusable${submit ? " on" : ""}`}
                  tabIndex={-1}
                  disabled={!settings}
                  onClick={() => void core.call("setSettings", { submitListens: !submit }).catch(() => {})}
                >
                  {submit ? "On" : "Off"}
                </button>
                <button
                  class="button focusable"
                  tabIndex={-1}
                  onClick={() => {
                    void core.call("disconnectListenBrainz").catch(() => {});
                    void core.call("setSettings", { submitListens: false }).catch(() => {});
                  }}
                >
                  Disconnect
                </button>
              </div>
              <p class="muted note">Submits what you listen to here as {lbz.name}.</p>
            </>
          ) : (
            <>
              <button class="button focusable" tabIndex={-1} disabled={lbz === undefined} onClick={() => setConnecting(true)}>Connect</button>
              <p class="muted note">Submits what you listen to here to your ListenBrainz account.</p>
            </>
          )}
        </dd>
        <dt>Version</dt>
        <dd>{__APP_VERSION__}</dd>
      </dl>
      <div class="buttons">
        <button class="button focusable" tabIndex={-1} onClick={() => setAsking(true)}>Sign out</button>
      </div>
      {connecting && <ConnectListenBrainz onDone={() => setConnecting(false)} />}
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

type Check = { step: "typing"; error?: string } | { step: "checking" };

/**
 * Connecting ListenBrainz (LISTEN-7/8): the user token typed with the TV's keyboard (or a phone
 * typing into it); no page on the local network as on the Android TV, since a web app can't
 * serve one. A QR code opens the settings page that shows the token. Checked with ListenBrainz
 * first; once accepted, Submit Listens turns on, as on the Android TV.
 */
function ConnectListenBrainz({ onDone }: { onDone: () => void }) {
  const [token, setToken] = useState("");
  const [editing, setEditing] = useState(false);
  const [check, setCheck] = useState<Check>({ step: "typing" });
  const input = useRef<HTMLInputElement>(null);
  const field = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (editing) input.current?.focus();
  }, [editing]);

  function commit() {
    setToken((t) => t.trim());
    setEditing(false);
    setTimeout(() => field.current && focus(field.current));
  }

  async function connect() {
    const value = token.trim();
    if (!value || check.step === "checking") return;
    setCheck({ step: "checking" });
    try {
      const user = await core.call<{ name: string } | null>("connectListenBrainz", { token: value });
      if (!user) {
        setCheck({ step: "typing", error: "That token wasn't accepted. Copy it again from your ListenBrainz settings." });
        return;
      }
      await core.call("setSettings", { submitListens: true }).catch(() => {});
      onDone();
    } catch (e) {
      const why = isCallError(e) ? e.message || e.kind : String(e);
      setCheck({ step: "typing", error: `Can't reach ListenBrainz (${why}). Try again in a moment.` });
    }
  }

  const checking = check.step === "checking";
  return (
    <Dialog title="Connect ListenBrainz" onCancel={onDone}>
      <div class="connect-lbz">
        <div>
          <p class="muted">Enter your ListenBrainz user token. It's under “User token” at {listenBrainzSettings}</p>
          {editing ? (
            <input
              ref={input}
              class="field focusable"
              type="text"
              value={token}
              autocomplete="off"
              spellcheck={false}
              onInput={(e) => setToken((e.target as HTMLInputElement).value)}
              onKeyDown={(e) => {
                // Enter, or the TV keyboard's Done (65376) and Cancel (65385).
                if (e.keyCode === 13 || e.keyCode === 65376 || e.keyCode === 65385) commit();
              }}
              onBlur={commit}
            />
          ) : (
            <div class="field focusable token" tabIndex={-1} ref={field} onClick={() => !checking && setEditing(true)}>
              {token || <span class="muted">User token</span>}
            </div>
          )}
          {check.step === "typing" && check.error && <p class="error">{check.error}</p>}
          <div class="buttons">
            <button class="button primary focusable" tabIndex={-1} disabled={!token.trim()} onClick={() => void connect()}>
              {checking ? "Checking…" : "Connect"}
            </button>
            <button class="button focusable" tabIndex={-1} onClick={onDone}>Cancel</button>
          </div>
        </div>
        <div class="qr-box">
          <Qr text={listenBrainzSettings} size={220} />
          <p class="muted">Find it on your phone</p>
        </div>
      </div>
    </Dialog>
  );
}
