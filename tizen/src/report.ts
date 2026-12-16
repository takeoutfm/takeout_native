// Development only, built in when TAKEOUT_REPORT names a listener on this PC
// (tizen/scripts/listen.py): the TV has no working inspector, so the app posts its errors and
// key events there, and runs the JavaScript the listener hands it (to press keys, read state;
// `core` is the worker's client, `nav` the page stack, `music` the music player).
// A build without TAKEOUT_REPORT has none of this.

import { core } from "./core";
import * as nav from "./nav";
import { music } from "./player/music";

declare const __REPORT_URL__: string;

export function startReports() {
  const url = __REPORT_URL__;
  if (!url) return;
  const post = (line: string) => {
    void fetch(`${url}/r`, { method: "POST", body: line }).catch(() => {});
  };
  Object.assign(window, { report: post, core, nav, music });
  window.addEventListener("error", (e) => post(`error: ${e.message} @${e.filename}:${e.lineno}`));
  window.addEventListener("unhandledrejection", (e) => post(`rejection: ${JSON.stringify(e.reason)}`));
  const error = console.error.bind(console);
  console.error = (...args: unknown[]) => {
    post(`console.error: ${args.map(String).join(" ")}`);
    error(...args);
  };
  document.addEventListener("keydown", (e) => post(`key ${e.keyCode}`), true);
  post(`started: ${navigator.userAgent}`);
  const poll = () => {
    fetch(`${url}/cmd`)
      .then((r) => (r.status === 200 ? r.text() : ""))
      .then((code) => {
        if (code) {
          try {
            post(`= ${String((0, eval)(code))}`);
          } catch (e) {
            post(`! ${String(e)}`);
          }
        }
      })
      .catch(() => new Promise((r) => setTimeout(r, 5000)))
      .then(poll);
  };
  poll();
}
