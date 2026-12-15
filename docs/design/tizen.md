# The Samsung TV app (Tizen) — plan

**Status:** planned, nothing built (2026-12-14). A TakeoutFM app for the Samsung Frame TV
(and other Samsung TVs from about 2021 on), at the level of the Android TV app
([tv.md](tv.md)): movies and shows, music, radio, podcasts and live TV. No downloads, like the
Android TV app.

This is a plan: the phases, what each must prove, and the choices still open. As phases land,
the parts that describe how it's built stay here as its design doc, and the requirements'
status tables gain a **Samsung TV** column.

## What the platform gives us

| | |
|---|---|
| App type | A packaged **Tizen web app** (`.wgt`: HTML, JS, `config.xml`), run by the TV's Chromium-based web engine. Samsung's .NET apps exist but web is the platform's main road. |
| Web engine | Chromium **M94** on Tizen 7.0 (2023 TVs), **M108** on Tizen 8.0 (2024), about **M120** on Tizen 9.0 (2025; 2024 TVs got it from mid-2025). Older years are older still. The Frame's model year sets our floor (phase 0). |
| Video | **AVPlay** (`webapis.avplay`), Samsung's native player: MKV, HEVC 10-bit, E-AC-3/AC-3 in hardware; its own track list (`getTotalTrackInfo`, `setSelectTrack('AUDIO'|'TEXT', i)`). Embedded subtitle text arrives through `onsubtitlechange` and the app draws it. No DTS since the 2018 TVs. |
| Music | HTML5 `<audio>` (MP3, AAC, FLAC, Opus in Chromium), or AVPlay. |
| Input | The remote: arrows, Enter, Back (key 10009), and media keys once registered (`tizen.tvinputdevice.registerKey`). |
| Storage | `localStorage`, IndexedDB. No keychain. |
| Install | Developer Mode on the TV (Apps, then 1 2 3 4 5, the PC's address), `sdb connect`, `tizen install`; signed with our own Samsung certificate (author + distributor, the distributor tied to the TV's DUID). |

Known risks, each a phase-0 check:

- **Cross-origin requests.** A packaged app's requests carry `Origin: file://` (or `null`);
  `config.xml`'s `<access origin="*"/>` isn't always enough, and the Takeout server sends no
  CORS headers today. If it fails, the way out is a server change (CORS for the app's origin,
  or the server hosting the app so it's same-origin): **a Go change, reviewed before it's made.**
- **AVPlay's track list on MKV**: reported to drop tracks on files with many subtitle or audio
  tracks.
- **Expired stream URLs**: `…/location` redirects to a 15-minute presigned URL
  ([server-api.md](server-api.md)); AVPlay can't send our headers, and there's no local proxy
  as on Apple ([015](../decisions/015-apple-stream-proxy.md)). The plan is Android's: give the
  player the storage URL and, when it's refused after a long pause or a late seek, resolve again
  and reopen at the position.
- **ICY titles for radio** (RADIO rules): `<audio>` doesn't expose ICY metadata. Reading the
  stream with `fetch` and `Icy-MetaData: 1` may work if the stream's server allows it.

## Architecture

The same shape as the Linux app ([006](../decisions/006-linux-native.md)): the Kotlin core
behind a small call/watch API of JSON, the UI and playback native to the platform.

```
 tizen/ (TypeScript UI)                    :shared  (Kotlin/JS, js target)
 ┌──────────────────────────┐  postMessage  ┌───────────────────────────────┐
 │ screens, focus, remote   │ ── call ────▶ │ bridge: the call table        │
 │ AVPlay (video, live)     │ ◀─ reply ──── │ (today's LinuxCalls, shared)  │
 │ <audio> (music, radio)   │ ◀─ watch ──── │ TakeoutApi (Ktor Js), repos,  │
 │ subtitles drawn in HTML  │               │ progress, listens, SQLDelight │
 └──────────────────────────┘               └───────────────────────────────┘
        main thread                               a Web Worker
```

- **A `js` target in `:shared`** (Kotlin/JS IR, browser, ES2015). Not Kotlin/Wasm: WasmGC
  needs Chromium 119, so only 2025 TVs.
- **The core runs in a Web Worker.** JS has one thread per worker, so `Dispatchers.Default`
  is the caller's thread there; the core's rule "never heavy work on the caller's thread"
  (library sorts, large JSON) is met by keeping the whole core off the UI's thread. The
  worker boundary is the same JSON call/watch API the Linux C API has, so:
- **The call table is shared with Linux.** `linuxMain/linux/LinuxCalls.kt` is plain Kotlin
  apart from its C entry points (`Bridge.kt`). Move the table into a `bridgeMain` source set
  that `linuxMain` and `jsMain` both depend on; Linux keeps its C transport, JS gets a
  `postMessage` one. A call added for one app is there for the other.
- **`jsMain` actuals**: `httpEngine()` → Ktor's Js engine (fetch); `decompose` →
  `String.normalize("NFD")`; `KeyValueStore` → IndexedDB (plain and "encrypted" are the same
  store: the TV has no keychain; the app's storage is its own); `SecretStore` likewise.
- **The database**: SQLDelight's web driver is asynchronous, which would make every generated
  query `suspend` on every platform. Instead, a small **synchronous `SqlDriver` over sql.js**
  (SQLite compiled to Wasm, synchronous in a worker), loaded from IndexedDB before the core
  starts and written back after `DbWriter`'s writes (debounced). Same schema, same migrations,
  `MigrationTest` unchanged. The response cache stays in it with a size cap.
- **Playback stays in the UI**, as on Linux (where position never crosses the bridge): the UI
  plays, then tells the core what it needs (progress saves, listens, `liveWatch`).
- **UI: TypeScript, Preact and Vite**, with a focus manager of our own (spatial navigation by
  rows and grids, and Android TV's focus return, `FocusMemory`). Built to the TV's engine
  (phase 0 sets the browser target). Runs in desktop Chrome against the dev server
  (`~/takeout-dev`) with a stand-in player, so most work doesn't need the TV.
- **Repository**: `tizen/` (the app: `config.xml`, `src/`, `package.json`), built by npm with
  the core's JS from Gradle (`:shared:jsBrowserProductionLibraryDistribution`), as
  `linux/` gets `libtakeout.so`.

### The screens

The Android TV app's screens and behaviour ([tv.md](tv.md) is the spec: the same rows, grids,
details, person pages, players and Live guide; focus returns to the card that was opened; Back
goes up one level), with Samsung's navigation and a look for the Frame. Mockup (private canvas):
<https://claude.ai/artifact/45Aek9Nnwgi1nhQvBKTDSk>.

- **A side menu, not top tabs** (chosen 2026-12-15), as Samsung's own apps do: a rail of
  icons on the left, the current section's icon in the accent colour. Left from the content's
  first column opens it over the content (labels, the TAKEOUT name; the content dims, nothing
  moves); Right or Back closes it. Entries: Search, Home, Movies, Shows, Music, Podcasts, Live,
  then one per recommendation set; Profile at the bottom. Which entries show follows
  `TakeoutLibrary`, as the Android TV tabs do. The menu is on the sections only: details pages
  and the players are full screen.
- **Home**: the focused item large at the top (title, what's left), then the rows.
- **Details**: Resume / Start over, Favorite and a visible **More** button (Samsung's remote has
  no menu key; a long press of Enter on a card opens the same menu); progress, the audio and
  subtitle choices, cast.
- **Now Playing as a picture on the wall**: a large cover on a background taken from the
  cover's colour; the controls (previous, back 10 s, play/pause, ahead 30 s, next, queue) and
  Up next fade after a few seconds without a key, leaving the cover, the titles and a thin
  progress line. Radio and podcasts the same.
- **The look**: dark, one amber accent, Space Grotesk headings, Inter text; large type and
  darker greys than JetStream's for the Frame's matte screen (checked on the TV in phase 2).
  Focus is a white outline and a small scale. No large blurs or heavy animation: the TV's CPU
  is slower than the Chromecast's.

### Ruled out (to become decision records when phase 1 starts)

- **The UI in Kotlin (Compose HTML)**: one language, but a heavier bundle, weaker TV focus
  libraries and a slower edit loop; the JSON bridge already gives the UI the core.
- **Kotlin/Wasm**: 2025 TVs only (WasmGC).
- **SQLDelight's async web driver**: every query `suspend` in every app.
- **Tizen .NET**: Samsung's secondary road; no reuse of the core.
- **Android TV's top tabs**: fewer presses and the sections always in sight, but a crowded row
  with several recommendation sets, and not what Samsung's apps do.
- **A hosted web app from the start**: needs the server to serve it; kept as the answer to
  CORS if phase 0 needs one.

## Phases

### 0. The TV and the risks (spike, nothing kept)

1. Find the Frame's model year and Tizen version (Settings › Support › About This TV, or the
   app's user agent). Sets the engine floor and the build target.
2. Toolchain on this machine: Tizen Studio's CLI (`tizen`, `sdb`), the Samsung Certificate
   Extension, a certificate profile with the TV's DUID; Developer Mode on the TV; a hello-world
   `.wgt` installed and launched. Write the steps into `tizen/README.md`.
3. From that app, prove each, with the result written here:
   - `fetch` to the Takeout server: GET and POST with a bearer token, and the device-code
     sign-in. If refused: decide CORS or hosting with the user, before any Go change.
   - A Kotlin/JS build of a piece of the core runs in a worker on the TV; sql.js loads there.
   - AVPlay: an H.264 title (Godzilla 1954), a 10-bit HEVC one (Superman 2025), a Breaking Bad
     episode's audio and subtitle tracks against what mpv lists; seek; a 20-minute pause then
     play and a late seek (the expired URL); the track list's `extra_info` (language, codec,
     channels) for the shared ranking.
   - `<audio>`: a FLAC and an MP3 track from presigned URLs; the next track ready before the
     end; radio streams, and ICY titles by `fetch`.
   - The app hidden (Home, Art Mode, the TV off): which events arrive (`visibilitychange`),
     whether playback is stopped, how long it survives.

**Done when** each check has a result here and the go/no-go on CORS is settled.

### 1. The core on JS

- `js` target, `jsMain` actuals, the sql.js driver, the worker transport.
- Move the call table to `bridgeMain`; Linux still passes `ctest` and `linuxX64Test`.
- `commonTest` runs on JS too (`jsTest`, headless Chrome or Node); added to the Testing list in
  `PLAN.md`.

**Done when** `:shared:jsTest`, `linuxX64Test` and `testDebugUnitTest` pass and a JS page in
desktop Chrome signs in to `~/takeout-dev` and lists movies through the bridge.

### 2. The app shell

- `tizen/`: config.xml (privileges: internet, tv.inputdevice; the access policy from phase 0),
  icon and Frame-friendly branding, version from `gradle.properties`.
- Focus manager, Back key, media keys; screen-saver off during playback
  (`webapis.appcommon.setScreenSaver`).
- Sign-in by device code with a QR code for `<server>/link` (SIGN-IN rules); the Profile screen
  with server, user and Sign out.
- The top bar and library-driven tabs from `TakeoutLibrary`, as on Android TV.
- Scripts: build, package (signed), install on the TV (`sdb -s <serial>`).

### 3. Video

The Android TV app's video screens ([tv.md](tv.md) §Screens): Home with Continue Watching,
Movies, Shows, Genres, recommendation tabs, Search, Favorites, details (Resume / Start over /
Favorite, seasons and episodes, cast), person pages. Poster grids lazy and quick on a TV CPU.

The player on AVPlay: progress and resume (`TakeoutProgress`, saved on pause, every minute and
when hidden), track choices by the shared rules (TRACKS; DTS ranked unplayable), subtitles drawn
in HTML, the expired-URL reopen, next episode (VIDEO rules), errors said plainly.

### 4. Music, radio and podcasts

Browse (artists, albums with LIB-18's album pages, playlists, favorites, search), the shared
`MusicQueue`, Now Playing with Back 10 s / ahead 30 s, play next and add to queue; listens and
ListenBrainz (LISTEN rules: test with the dev server, never the user's real account); radio and
Stream History (ICY titles as phase 0 found); podcasts with episode progress and subscribe.

### 5. Live TV

The guide and player from the shared `guide/` (`GuideLoader`, `tune`, `LiveWatch`), on AVPlay.
Keeping current ([keeping-current.md](../requirements/keeping-current.md)): a minute tick only
while visible; catch up on `visibilitychange` and on a clock jump (the TV sleeping in Art
Mode); never act on a timer without checking the clock.

### 6. Requirements and release

- A **Samsung TV** column in every requirements status table, with the rules that don't apply
  marked — (downloads and the cache, Android Auto, …); the open cells go into `PLAN.md`'s gaps.
- A row for the app in `PLAN.md` and `architecture.md`, `CLAUDE.md`'s commands and devices.
- Distribution: sideloaded with our certificate (Developer Mode). The Samsung store (Seller
  Office review) only if wanted later.
- The Frame's Art Mode showing covers or posters is out of scope: third-party apps have no
  Art Mode API (only an unofficial LAN one).

## Open questions for the user

1. The Frame's model year (phase 0 finds it if not known).
2. If the TV refuses cross-origin calls: CORS headers in the server, or the server hosting the
   TV app?
3. The UI in TypeScript (planned) or in Kotlin?
4. Sideload only, or the Samsung store some day?
