# TakeoutFM for Samsung TVs (Tizen)

The app for Samsung TVs from Tizen 5.5 (2020) on: a TypeScript and Preact page over the shared
core, which runs in a Web Worker (`:shared`'s JS target). Design and phases:
[docs/design/tizen.md](../docs/design/tizen.md); why: decision
[019](../docs/decisions/019-samsung-tv.md).

## Needs

- **Node.js and npm**: any recent one; Gradle's own (`~/.gradle/nodejs/node-v22.0.0-linux-x64/bin`)
  will do. `npm install` here once.
- **JDK 17** for the core's Gradle build (`JAVA_HOME`, as in `CLAUDE.md`).
- **Tizen Studio** in `~/tizen-studio` (`TIZEN_STUDIO` elsewhere) with the TV extension, and a
  **Samsung certificate profile** (`TakeoutFM`; `PROFILE` for another) whose distributor
  certificate lists the TV's DUID. Tizen Studio's installer and package manager need GNU `cp`
  first on `PATH` on Ubuntu (its uutils `cp` trips them); packaging and installing the app
  don't.
- **The TV in Developer Mode** with this PC's address (Apps, type 12345), then
  `~/tizen-studio/tools/sdb connect <tv address>`.

## Commands

```
npm run dev        # the core (Gradle), then Vite at http://127.0.0.1:5173 in desktop Chrome
npm run typecheck
npm run build      # dist/: the core downleveled for Chromium 69, the page, config.xml
npm run package    # build, then TakeoutFM.wgt signed with the certificate profile
npm run tv         # package, then install and start on the TV (TV=<address:port> picks one)
```

`npm run dev` proxies `/api` and the other server paths to `TAKEOUT_SERVER` (default the dev
server, `~/takeout-dev`, run with `takeout serve --listen 127.0.0.1:3001`), so the page and the
API share an origin; the layout is drawn for 1920×1080 and scaled to the window. Sign in with
the device code: approve it at the server's `/link`.

## Developing on the TV

The TV's web inspector doesn't attach (`sdb shell 0 debug` hangs). Instead, a development
build reports to a listener on this PC:

```
scripts/listen.py <pc address>:8765 report.txt cmd &
TAKEOUT_REPORT=http://<pc address>:8765 TAKEOUT_DEFAULT_SERVER=http://<server> npm run tv
```

The app posts its errors, unhandled rejections, `console.error` and key codes to `report.txt`,
and runs the JavaScript in the oldest `cmd/*.js` (the result comes back as a `=` line). A build
without `TAKEOUT_REPORT` has none of this. `TAKEOUT_DEFAULT_SERVER` fills the sign-in's server
field, so a development build can sign in to a dev server on the LAN without typing on the TV.

## Layout

| Path | What |
|---|---|
| `config.xml` | The Tizen manifest: ids, privileges, the access policy; `@VERSION@` from `gradle.properties` |
| `scripts/` | `core.mjs` (the core's worker into `public/core/`), `config.mjs`, `package.sh`, `install.sh`, `listen.py` |
| `src/core.ts` | The worker: calls and watches, `useCall`, `useWatch` |
| `src/focus.ts`, `src/keys.ts`, `src/platform.ts` | The remote: focus by direction, Back and the media keys, Samsung's APIs |
| `src/App.tsx` | The sign-in gate and the shell: the side menu and the sections |
| `src/nav.ts` | The pages opened over the sections (details, a person, a genre, the player): Back closes the top one |
| `src/player/` | The video player's engine (AVPlay; a `<video>` stand-in in desktop Chrome), the stream URL, track picks, subtitle cues; the music player (`music.ts`, one `<audio>`) and radio titles (`icy.ts`) |
| `src/screens/`, `src/ui/` | Screens; cards, rows, the windowed grid, pages, the menu, dialogs, the QR code |
