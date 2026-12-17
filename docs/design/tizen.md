# The Samsung TV app (Tizen) — plan

**Status:** built, phases 0–6 (2026-12-15); sideloaded on the Frame. A TakeoutFM app for the Samsung Frame TV
(and other Samsung TVs from 2020 on), at the level of the Android TV app
([tv.md](tv.md)): movies and shows, music, radio, podcasts and live TV. No downloads, like the
Android TV app.

It began as a plan: the phases, what each had to prove, and the choices then open. The parts
that describe how it's built stay here as its design doc; what it does, rule by rule, is in the
requirements' **Samsung TV** columns.

## What the platform gives us

| | |
|---|---|
| App type | A packaged **Tizen web app** (`.wgt`: HTML, JS, `config.xml`), run by the TV's Chromium-based web engine. Samsung's .NET apps exist but web is the platform's main road. |
| Web engine | Chromium **M94** on Tizen 7.0 (2023 TVs), **M108** on Tizen 8.0 (2024), about **M120** on Tizen 9.0 (2025; 2024 TVs got it from mid-2025). **M69** on Tizen 5.5 (2020), M76 on 6.0 (2021), M85 on 6.5 (2022). 2020 TVs stay on 5.5. |
| Our TV | The Frame **QN50LS03TAFXZA**: 2020, Tizen 5.5, Chromium **M69** (the user agent says `69.0.3497.106/5.5`). This is the floor every build targets. |
| Video | **AVPlay** (`webapis.avplay`), Samsung's native player: MKV, HEVC 10-bit, E-AC-3/AC-3 in hardware; its own track list (`getTotalTrackInfo`, `setSelectTrack('AUDIO'|'TEXT', i)`). Embedded subtitle text arrives through `onsubtitlechange` and the app draws it. No DTS since the 2018 TVs. |
| Music | HTML5 `<audio>` (MP3, AAC, FLAC, Opus in Chromium), one at a time; or AVPlay. |
| Input | The remote: arrows, Enter, Back (key 10009), and media keys once registered (`tizen.tvinputdevice.registerKey`). |
| Storage | `localStorage`, IndexedDB. No keychain. |
| Install | Developer Mode on the TV (Apps, then 1 2 3 4 5, the PC's address), `sdb connect`, `tizen install`; signed with our own Samsung certificate (author + distributor, the distributor tied to the TV's DUID). |

Known risks, each a phase-0 check:

- ~~**Cross-origin requests.**~~ Settled on the Frame (2026-12-15): the app's origin is
  `file://` and the server sends no CORS headers, yet with `<access origin="*"/>` in
  `config.xml` every call got through: plain GETs, a redirect, and preflighted ones (a
  `Bearer` header, a JSON POST), by `fetch` and `XMLHttpRequest`. No server change. The
  catch: responses are still filtered, so only the CORS-safelisted headers can be read
  (`content-type`, not `ETag`, `Content-Range` or `icy-metaint`). The core reads no response
  headers (its ETags are in the bodies), so that costs nothing.
- **AVPlay's track list on MKV**: it leaves out what it can't play, so its indexes are not
  the file's. Superman (2025): 5 of 11 (no TrueHD, none of the five PGS subtitle tracks).
  Breaking Bad: all 11. Text subtitles work (the app draws them; never chosen while paused);
  bitmap ones (DVD, PGS) don't. See phase 0.
- ~~**Expired stream URLs**~~: `…/location` redirects to a 15-minute presigned URL
  ([server-api.md](server-api.md)); AVPlay can't send our headers, and there's no local proxy
  as on Apple ([015](../decisions/015-apple-stream-proxy.md)). Android's way works (phase 0):
  AVPlay fails with `PLAYER_ERROR_CONNECTION_FAILED`; resolve again and reopen at the
  position, about 4 s.
- ~~**ICY titles for radio**~~ (RADIO rules): `<audio>` doesn't expose ICY metadata, and the
  `icy-metaint` header can't be read (above), but `fetch` with `Icy-MetaData: 1` works: the
  title block is found by scanning for `StreamTitle=` (SomaFM: at byte 45001, in 384 ms),
  which gives the interval for the rest.

## Architecture

The same shape as the Linux app ([006](../decisions/006-linux-native.md)): the Kotlin core
behind a small call/watch API of JSON, the UI and playback native to the platform.

```
 tizen/ (TypeScript UI)                    :shared  (Kotlin/JS, js target)
 ┌──────────────────────────┐  postMessage  ┌───────────────────────────────┐
 │ screens, focus, remote   │ ── call ────▶ │ bridge: the call table        │
 │ AVPlay (video, live)     │ ◀─ reply ──── │ (CoreCalls, shared with Linux)│
 │ <audio> (music, radio)   │ ◀─ watch ──── │ TakeoutApi (Ktor Js), repos,  │
 │ subtitles drawn in HTML  │               │ progress, listens, SQLDelight │
 └──────────────────────────┘               └───────────────────────────────┘
        main thread                               a Web Worker
```

- **A `js` target in `:shared`** (Kotlin/JS IR, browser, ES2015: M69 has all of
  it). Not Kotlin/Wasm: WasmGC needs Chromium 119, years past our Frame.
- **The core runs in a Web Worker.** JS has one thread per worker, so `Dispatchers.Default`
  is the caller's thread there; the core's rule "never heavy work on the caller's thread"
  (library sorts, large JSON) is met by keeping the whole core off the UI's thread. The
  worker boundary is the same JSON call/watch API the Linux C API has, so:
- **The call table is shared with Linux.** `bridgeMain` (a source set over `linuxMain` and
  `jsMain`) holds `CoreCalls` and `BridgeCore`, the core's parts; `answer` maps a call's
  failure to the same `CallError` for both transports. Linux keeps its C transport and adds
  downloads, the cache and mpv's tracks (`LinuxCore`, `LinuxCalls`); JS has a `postMessage`
  one (`tizen/CoreWorker.kt`). A call added for one app is there for the other.
- **`jsMain` actuals**: `httpEngine()` → Ktor's Js engine (fetch); `decompose` →
  `String.normalize("NFD")`; the stores → `JsStore`, one JSON object each for the plain and
  the "encrypted" ones, kept in IndexedDB by the worker (workers have no `localStorage`; the TV
  has no keychain, and the app's storage is its own). kotlinx-datetime needs the time-zone
  rules from `@js-joda/timezone` (most of the bundle's 2.2 MB).
- **The database**: SQLDelight's web driver is asynchronous, which would make every generated
  query `suspend` on every platform. Instead, a small **synchronous `SqlDriver` over sql.js**
  (SQLite compiled to Wasm, synchronous in a worker), loaded from IndexedDB before the core
  starts and written back after `DbWriter`'s writes (debounced). Same schema, same migrations,
  `MigrationTest` unchanged. The response cache stays in it with a size cap. Built:
  `SqlJsDriver` and `JsDatabase` (`user_version` as the other drivers); saved one second
  after the last write, and at once on the page's `flush`. sql.js's `export` (the save) frees
  every prepared statement, so the driver drops the ones it keeps; and sql.js throws plain
  strings, which the driver turns into exceptions (a string can't travel through a coroutine,
  and the call waiting on it never answered: Home stayed empty on the TV).
- **Playback stays in the UI**, as on Linux (where position never crosses the bridge): the UI
  plays, then tells the core what it needs (progress saves, listens, `liveWatch`).
- **UI: TypeScript, Preact and Vite**, with a focus manager of our own (spatial navigation by
  rows and grids, and Android TV's focus return, `FocusMemory`). Built for Chromium 69
  (see below). Runs in desktop Chrome against the dev server
  (`~/takeout-dev`) with a stand-in player, so most work doesn't need the TV.
- **Repository**: `tizen/` (the app: `config.xml`, `src/`, `package.json`), built by npm with
  the core's worker from Gradle (`:shared:jsBrowserProductionWebpack`:
  `takeout-core.js`, plus sql.js's `sql-wasm.wasm`), as `linux/` gets `libtakeout.so`.

### Building for Chromium 69

What the 2020 Frame's engine lacks, so the build and the code avoid it:

- **Syntax**: no optional chaining or `??` (M80). Vite builds to `chrome69`, so esbuild
  rewrites them. Kotlin/JS's "ES2015" output is **not** fine: Kotlin 2.1 emits `??`, so the
  core's bundle goes through the same downlevel step (the spike used `tsc --allowJs --target
  ES2018`; it then parses as ES2017).
- **`globalThis`** (M71): Kotlin/JS and Ktor use it; one line first in the worker (`if
  (typeof globalThis === "undefined") self.globalThis = self;`).
- **Library calls**: no `Object.fromEntries` (M73), `Array.prototype.at`, `structuredClone`,
  `String.prototype.replaceAll` (M85), `Promise.allSettled` (M76). Polyfilled only as needed
  (core-js entries, not the whole set), checked by a lint rule or a run on the TV.
- **Workers**: classic worker scripts only (module workers are M80): the core's worker is one
  bundled file.
- **CSS**: no `gap` on flexbox (M84): flex rows space their items with margins, or use grid
  (whose gap works); no `aspect-ratio` (M88; sized boxes or the padding trick), no `inset`
  (M87), no `:focus-visible` (M86; focus is our own class anyway).
- **WebAssembly** (M57) and IndexedDB are there, so sql.js works.
- **Speed**: the 2020 Frame's processor is the slowest we target: grids build only the cards
  on screen, images come at the size shown, focus moves with transforms only.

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
- **Icons: Material Symbols** (chosen 2026-12-16), as the Android TV's Material icons:
  Outlined, weight 400, each symbol's path copied into `ui/icons.tsx` from Google's
  `material-design-icons` repository (no font, nothing fetched; Apache-2.0, `LICENSES.md`),
  its filled variant where it differs. The menu's (the current section filled), the players'
  buttons (`ui/IconButton.tsx`: round, the symbol alone as on the Android TV, its name under it
  while focused), the mini player, the playing track (graphic_eq), a played episode (check),
  a heart wherever favorites are (the Favorites section, Favorite buttons, as every app has it), a
  star only for a rating and the recommendation sets. Buttons with words carry the Android TV's
  symbol before them wherever it has one (Play, Shuffle, Popular, Radio, Artist, Play Next, Add
  to Queue, Start over, Subscribe, Jump to Live, Guide, Favorite, Listen, …: the user's choice,
  to match); where it has none they stay text (sign-in, Profile, Cancel). A video page's
  buttons may run past its text column, as there.
- **Home**: the focused item large at the top (title, what's left), then the rows.
- **Details**: Resume / Start over, Favorite and a visible **More** button (Samsung's remote has
  no menu key; a long press of Enter on a card opens the same menu); progress, the audio and
  subtitle choices, cast.
- **Now Playing as a picture on the wall**: a large cover on a background taken from the
  cover's colour; the controls (previous, back 10 s, play/pause, ahead 30 s, next, queue) and
  Up next fade after a few seconds without a key, leaving the cover, the titles and a thin
  progress line, which slide down over 1.2 s (a CSS transform) to sit centred beside the cover.
  Radio and podcasts the same.
- **The look**: dark, one amber accent, Space Grotesk headings, Inter text; large type and
  darker greys than JetStream's for the Frame's matte screen (checked on the TV in phase 2).
  Focus is a white outline and a small scale. No large blurs or heavy animation: the TV's CPU
  is slower than the Chromecast's.

### Ruled out

In decision [019](../decisions/019-samsung-tv.md): the UI in Kotlin, Kotlin/Wasm, SQLDelight's
async web driver, Tizen .NET, Android TV's top tabs, a hosted web app.

## Phases

### 0. The TV and the risks (spike, nothing kept)

1. ~~Find the Frame's model year~~: QN50LS03TAFXZA, 2020, Tizen 5.5, Chromium
   69.0.3497.106. Workers, WebAssembly and IndexedDB are there; optional chaining isn't.
2. Toolchain on this machine: ~~Tizen Studio's CLI (`tizen`, `sdb`), the Samsung Certificate
   Extension, a certificate profile with the TV's DUID; Developer Mode on the TV~~ (2026-12-15:
   SDK 10.0 in `~/tizen-studio`; `sdb` sees the TV as Tizen 5.5, armv7, DUID KLCFU2PBA5MXO;
   profile `TakeoutFM` in `~/SamsungCertificate/TakeoutFM`, valid to December 2027). Two
   catches on Ubuntu 26.10: the package manager fails ("Some files are not moved properly")
   because `cp` is now uutils, so run it with GNU `cp` (`/usr/bin/gnucp`) first on `PATH`; and
   the graphical tools (Eclipse 4.7) need GTK 2 (`libgtk2.0-0t64`). ~~A hello-world
   `.wgt` installed and launched~~ (`tizen package -t wgt -s TakeoutFM`, `tizen install`,
   `tizen run`). `sdb shell 0 debug <app>` hangs on this TV, so the spike posts its results to
   a listener on this machine instead. Write the steps into `tizen/README.md`.
3. From that app, prove each, with the result written here:
   - ~~`fetch` to the Takeout server~~: works, see the risks above. ~~The device-code
     sign-in~~ works as on the other apps (code on screen, approved at `/link`).
   - ~~A Kotlin/JS build of a piece of the core runs in a worker on the TV; sql.js loads
     there~~: a Kotlin 2.1 JS build with coroutines, serialization, datetime, Ktor 3.1 (its
     JS engine) and sql.js 1.12, from a blob worker, after the two fixes in "Building for
     Chromium 69". Production bundle 0.9 MB plus sql.js's 650 KB wasm (passed in as bytes,
     no `file://` fetch assumed). Worker up in 457 ms; `GET /api/me` 235 ms; sql.js load plus
     1,000 single inserts 1.2 s; the exported database through IndexedDB and back 25 ms.
     Still to see: the worker from a packaged `file://` script, not a blob.
   - ~~AVPlay~~ (2026-12-15):
     - **The storage URL**: `fetch(location, {headers: {Authorization, Range: 'bytes=0-1'}})`
       follows the redirect and `response.url` is the presigned URL (206; Chromium drops our
       token at the cross-origin redirect). `redirect: 'manual'` gives an opaque redirect
       with no `Location`, and an XHR `HEAD` is refused (presigned for GET).
     - **Godzilla (1954)**, H.264 720×480: prepared in 1.9 s, plays. **Superman (2025)**,
       10-bit HEVC 1920×1012: plays (the emulators can't), prepared in 2.2 s.
     - **Tracks**: `getTotalTrackInfo()` lists what AVPlay can play, so its indexes are not
       the file's: Superman 5 of 11 (no TrueHD/Atmos, no PGS subtitles); Breaking Bad all
       11. `extra_info` is JSON: audio `language` (three letters, `eng`), `channels`,
       `fourCC` (AAC shows as `mpeg`); text `track_lang` (two letters, padded: `"fr  "`,
       `"po  "`). The shared ranking matches by language, codec and channels, never index,
       and maps two-letter codes to three.
     - **Subtitles work, text tracks only**: AVPlay doesn't draw them; `onsubtitlechange(duration,
       text, type, attr)` hands each cue to the app (`attr` has the start and stop in ms) and
       the app draws it. Breaking Bad's ASS track: every cue, after seeks too, and switching
       tracks works. The text needs cleaning: a trailing `\r`, `<br>` between lines. DVD
       bitmap tracks give nothing (and PGS isn't even listed), so only text tracks are
       offered. **The trap**: `setSelectTrack('TEXT', n)` while **paused** is accepted but the
       cues come blank until the player is reopened (choosing again while playing doesn't
       fix it); it throws in `READY`. So the player chooses a subtitle track only while
       `PLAYING` (the saved pick right after `play()`; from the menu, resume first), and
       reopens if it ever chose one paused. SRT not tried; it's text like ASS.
     - **Audio track switch** (`setSelectTrack('AUDIO', 2)`) and **seek** work while playing.
     - **The expired URL**: paused 17 min, then play: about 6 s from the buffer, then
       `onerror` `PLAYER_ERROR_CONNECTION_FAILED`; a late seek hung 90 s and failed with
       `PLAYER_ERROR_INVALID_OPERATION`. Recovery as planned: resolve again, `open`,
       `prepareAsync`, `seekTo` the position, play: back in about 4 s.
   - ~~`<audio>`~~:
     - FLAC and MP3 (a podcast's own URL) start in about 0.85 s; seeking in a FLAC works.
     - **One player at a time**: loading a second `<audio>` paused the one playing, so the
       next track can't wait in a second element. Changing `src` on the one element at the
       end leaves a **740 ms gap**; a `blob:` URL doesn't play at all (the platform player
       can't open it). Gapless needs another way; deferred (`music-playback.md`, Gapless).
     - A radio stream (AAC) plays in 0.8 s, `duration` Infinity; its titles by `fetch`, see
       the risks.
   - ~~The app hidden~~ (radio playing):
     - **Home** brings up Samsung's bar over the app: `blur` only, still `visible`, and the
       radio keeps playing. Back in: `focus`.
     - **Art Mode** (a short press of power): `visibilitychange` to `hidden`, the platform
       pauses the audio, and **no JavaScript runs** (no timer fired for 26 s). Back:
       `visible`, and the platform resumed the radio itself (it reconnected). So music stops
       in Art Mode, and pages catch up on `visibilitychange`, as `keeping-current.md` asks.
     - Still to see: the TV fully off (a long press), and how long a hidden app survives.

**Done when** each check has a result here.

### 1. The core on JS (done 2026-12-15)

- ~~`js` target, `jsMain` actuals, the sql.js driver, the worker transport.~~
- ~~Move the call table to `bridgeMain`; Linux still passes `ctest` and `linuxX64Test`.~~
- ~~`commonTest` runs on JS too~~ (`jsNodeTest`, on Node: 169 tests, the database tests on
  sql.js; `testDb()` became `suspend`, as sql.js loads asynchronously); in the Testing list in
  `PLAN.md`.
- Build notes: Kotlin/JS downloads Node.js and Yarn from the repositories declared in
  `settings.gradle.kts` (project repositories are off); `kotlin-js-store/yarn.lock` is
  committed, and `./gradlew kotlinUpgradeYarnLock` refreshes it when an npm package changes.

**Done when** `:shared:jsNodeTest`, `linuxX64Test` and `testDebugUnitTest` pass and a JS page in
desktop Chrome signs in to `~/takeout-dev` and lists movies through the bridge. Done: the
worker started in about 0.2 s, signed in by device code, and listed 1,131 movies in 137 ms
(66 ms after a reload, with the sign-in and database back from IndexedDB). The page reached
the dev server through a proxy on its own origin (no CORS headers there); phase 2's dev
server proxies the same way. Not yet on the TV: the bundle still needs the downlevel step and
the `globalThis` line (phase 2's build).

### 2. The app shell (done 2026-12-15)

- ~~`tizen/`: config.xml (privileges: internet, tv.inputdevice; the access policy from phase
  0), icon, version from `gradle.properties`.~~ Package `TakeoutFM1`, app
  `TakeoutFM1.TakeoutFM`; Takeout's icon. Built by `tizen/README.md`'s commands.
- ~~Focus manager, Back key, media keys~~ (`focus.ts`, `keys.ts`, `platform.ts`): the arrows
  go to the nearest focusable that way within a scope (a dialog, the open menu, the page); Left
  and Right stay in the row; Up and Down go to the next line first, then the nearest in it (a
  row whose cards end short of this column is still next, as on Android TV); a row or grid gives focus back to the card it last had, and the
  page to the card the menu was opened from. The media keys are registered and routed, for the
  players to take. `setScreenSaver` is there for the players (phase 3).
- ~~Sign-in by device code with a QR code for `<server>/link`~~ (SIGN-1, 2, 4, 5); ~~the
  Profile screen with server, user and Sign out~~ (asked first); Track Activity; ListenBrainz:
  Connect asks for the user token, typed with the TV's keyboard (a phone can type into it; a web
  app can't serve the Android TV's page on the local network), with a QR code for the
  ListenBrainz settings page that shows it; once accepted, Submit Listens (on) and Disconnect.
- ~~The side menu, its sections from `TakeoutLibrary`~~ (Movies only with movies, and so on, a
  section per recommendation set; Live only with channels). Home has the Android TV app's rows
  under the focused title; the other sections say which phase brings them. Back opens the
  menu; from the menu it goes Home, then leaves the app.
- ~~Scripts: build, package (signed), install on the TV.~~
- On the Frame: the worker starts on Chromium 69 (the build downlevels the core and adds
  `globalThis`), signs in to the dev server, and Home draws 87 cards with every image loaded.
  A focus move takes 55–80 ms from key to the second frame when the row scrolls, about 22 ms
  when it doesn't: repainting a scrolled row of posters is the cost (Chromium 69 doesn't
  composite these scrolls). The hero waits until focus settles (200 ms). Phase 3's grids are
  where to make scrolling cheaper (moving rows by `transform`, fewer images in the DOM).
- The TV has no working web inspector (`sdb shell 0 debug` hangs): a development build with
  `TAKEOUT_REPORT` posts errors and keys to `scripts/listen.py` and runs JavaScript it hands
  out (`tizen/README.md`).
- **Still to see**: the look on the Frame's matte screen (the greys, the type size), by eye.

### 3. Video (built 2026-12-15)

- ~~The Android TV app's video screens ([tv.md](tv.md) §Screens)~~: Home's rows open details,
  and a long press of OK on a Continue Watching card offers "Remove from Continue Watching"
  (VIDEO-12; Samsung's remote has no menu key, so Enter acts on release and a press held
  600 ms is a long press). Movies (A–Z, its genres above as chips, each opening a genre page),
  Shows, Favorites, one section per recommendation set, Search (results as the query is typed,
  in rows of movies, shows and episodes).
- ~~Details~~ (`Details.tsx`): backdrop and facts, one Play / "Resume · N min left" button and
  Start over, Favorite, an episode's series, a series' seasons (chips; focus picks the season)
  and episodes, Cast & Crew opening ~~person pages~~ (`Person.tsx`), More Like This.
- Pages open over the sections as a stack (`nav.ts`): Back closes the top one and focus goes
  back to the card that opened it. A page refocuses whenever what had focus goes (Play becomes
  Resume when the offset arrives; Home's rows redraw when the library refreshes): both lost
  focus on the Frame at first.
- ~~Poster grids~~ (`Grid.tsx`): six a row, only the rows near focus drawn, space standing in
  for the rest. On the Frame, Movies (about 1,100) opens in about 1 s with 30 cards in the
  DOM; Down takes 55–90 ms from key to frame, as Home's row scrolls do.
- ~~The player~~ (`Player.tsx`, `player/`): AVPlay behind an engine interface, with a
  `<video>` stand-in for desktop Chrome. The stream URL is resolved as phase 0 found. Resume
  by `resumePositionMs` (skipped for Start over); progress every 10 s while playing, on pause,
  when hidden and on leaving (VIDEO-1, 2). Controls fade after 4 s; then Left and Right skip
  back 10 s and ahead 30 s, any other key brings them back; the media keys play, pause, stop,
  skip and change episode. An episode that ends goes on to the next from its start (VIDEO-6);
  Previous and Next episode buttons; the screen saver stays off while playing.
- ~~Tracks by the shared rules~~: Linux's `audioTracks` and `subtitleTrack` calls moved to the
  bridge (`bridgeMain`, tests in `bridgeTest`), so both apps label and rank the same way.
  AVPlay's AAC (`mpeg`) is named `aac` for them. Picks by hand are kept by language in
  `localStorage` (TRACKS-7 to 10). Subtitles chosen only while playing; cues cleaned and
  drawn in HTML, raised above the controls when they show.
- On the Frame (progress calls held back in the test so the account's real progress stayed as
  it was): Godzilla (1954) played 3.3 s after Play with English chosen over two Japanese
  tracks by the TV's language; the Audio menu, Back closing it, then the player. Breaking Bad
  S1E1 reported progress every 10 s; at its end it went on to S1E2 in 4.4 s.
- **Not done**:
  - Playback speed (VIDEO): AVPlay's `setSpeed` is trick play (2×, 4×, … without sound), not
    0.5–2×.
  - The expired-URL reopen is built as phase 0's recovery but not yet seen on the TV (it needs
    a pause of over 15 minutes).
  - Subtitles in a file with DVD bitmap tracks: AVPlay lists them like text tracks (type 0,
    the language as the `fourCC`) and draws nothing for them, and it gives no forced flag.
    The player takes the first track in the language picked last (the user's call, for now:
    no server change); Breaking Bad's first English track is a bitmap one, so it shows nothing
    there. The menu numbers same-language tracks ("English 1", "English 2"). Blu-ray picture
    subtitles (PGS, `hdmv_pgs_subtitle`) aren't listed at all: Jurassic World Rebirth's five
    show no Subtitles button (2026-12-16).

### 4. Music, radio and podcasts (built 2026-12-15)

- ~~The music player~~ (`player/music.ts`): the Linux app's `Player` ported onto one `<audio>`
  element: the shared `MusicQueue`, Play Next and Add to Queue, repeat (Off and All kept in the
  settings, One for the queue), the shared `ListenSession` told what plays (listens, Track
  Activity, ListenBrainz), Recently Played's place every 5 s and on pause, podcast positions
  every 10 s and on pause (complete at the end), a stream's other sources (RADIO-2), live
  stations by the shared `LiveRadio` calls (`liveCheck`, `liveResume`, `liveMore`, Jump to
  Live). The server's streams play from their presigned address, the next one resolved ahead.
  A podcast episode plays from its feed's own address (the core's `episodeUrl`, from the
  server's episode): its location redirects to another site, whose answer a desktop browser's
  fetch can't read (no CORS; the Frame's `<access origin="*"/>` lets it through either way).
  A track that can't play stops there, saying why; Play tries it again (PLAY-12: going on ran
  a podcast's every episode into the same error).
  A video pauses the music; signing out stops it; the media keys work from every section.
- ~~ICY titles~~ (`player/icy.ts`): a second request with `Icy-MetaData: 1`, scanned for
  `StreamTitle='…'`; on the Frame the first title came 2.2 s after tuning in, shown as song over
  artist · station, and recorded in Stream History.
- ~~Music~~: one Home for everything new: after the video rows, Home has Recently Played,
  Recently Added Music, New Music and Stream History (its times kept current); a library with
  music and no video shows only those. The Music section is for browsing, with its own tabs in
  a bar across the top: Artists (the grid), Favorites (Play All, artists, tracks), Playlists
  (their pages), Radio. A tab opens when focus rests on it (300 ms) or with OK; Up from the
  content reaches the bar. Podcasts keeps its own entry in the side menu (the user's choice:
  no second Home, as Plex and Jellyfin keep one Home and browse inside a library).
  Left and Right stay in the row or bar they start in while it has more that way (the grid
  scrolls under the bar, level with the tabs). Artist pages (the photo, name and genre;
  Shuffle, Popular, Radio, Favorite; popular tracks as a row of covers; releases; similar),
  album pages (Play, Shuffle, Artist with a person icon; tracks
  by disc, similar). Track lists and the Popular row: OK plays from that track, a long press
  offers Play Next and Add to Queue. Search shows artists, albums, tracks and stations under the video.
- ~~Podcasts~~: Subscribed / All, the podcast page (Play Newest, Subscribe, then the episodes as
  on the Android TV: the title, then the date, progress and a summary on one line, a bar for a
  started one, a check for a played one; following the core's progress). OK on an episode opens
  its page, as on the Android TV: its art, title, podcast, date and progress; Play or Resume,
  Start over, Mark as Played or Unplayed; then the show notes, each paragraph focusable so the
  remote scrolls through them. A long press on an episode offers Play Next, Add to Queue and
  Mark as Played or Unplayed.
- ~~Now Playing~~: the cover over the artist's background, the titles and a thin progress line;
  the controls fade after 6 s and what stays slides to the middle. Music: Previous, Play, Next, Repeat, Favorite, Queue; a podcast:
  −10 s, Play, +30 s; a live station: Play, Favorite, Queue (its schedule), and Jump to Live when
  behind, with the station (and show) where the album goes; as on the Android TV (no station button: its page is a long press on its tile). The mini player
  sits at the bottom right of the sections, as the Android TV's: the cover, title and artist
  (OK opens Now Playing), Play/Pause and ✕ (stops the music and closes it), with no playing mark.
- On the Frame (takeout.fm, with listens, history and progress held back): an album played
  3.4 s after Play (resolving the address, then loading); track to track about 1.1 s; a SomaFM
  station in under a second, with its titles.
- **Deferred** (the user's call): making and editing playlists (new, delete, add, remove), and
  Activity.
- ~~A live station's page~~ (`screens/Station.tsx`, RADIO-14), as the Android TV's: what's on
  across the top over its cover blurred (ON AIR, the station and show, the track, how far in,
  Listen: Listening, Resume or Jump to Live while it's the station playing), then Up next as a
  row of covers (a show's name where it starts, more as focus nears the end; Down from Listen
  goes to the next song), then the shows coming up. A long press on a live station's card
  opens it, as does the station's name on Now Playing; OK on a track plays it alone, a long
  press plays, queues or ♥s it. What's on moves on as each track ends (checked against the
  clock every 5 s while seen, at once when seen again), with a fresh schedule when the loaded
  one runs short. The Radio tab's live cards show what's on (RADIO-1), fetched again as the
  first of those tracks ends.
- ~~Compilation albums~~ (LIB-18): an Albums row on a compilation's page (a card opens the
  album's page, a long press plays, shuffles or queues it), disc headings naming the album, Play
  Disc on a disc outside an album, a track playing on to the end of its album or disc; the
  album's page (`CompilationAlbumPage`): cover, name, year, "From …", Play, Shuffle, Add to
  Queue, the artist, its tracks.
- On the Frame (takeout.fm, listens held back): a station's page in 0.5–2 s, moving on at a
  track's end, 38 → 80 cards loaded as focus moved along; Anno Domini and Legacy as LIB-18 has
  them, Tyr's page and a track there queueing Tyr's 9 tracks. Not seen: show markers and Coming
  up (takeout.fm's stations have no shows), Play Disc (no unmatched disc there).
- **Not done**: gapless (the gap is about 1.1 s; deferred, the user's call: PLAY-15 and the ways
  to do it in `music-playback.md`);
  Art Mode with music playing (phase 0: the platform pauses it);
  **ICY titles on the stream itself** (open): `icy.ts`'s second request downloads a station
  twice (a 128 kbps SomaFM stream comes to about 256 kbps), counts as a second listener, and
  its titles can come a little before or after the song heard. One connection would do both:
  fetch with `Icy-MetaData: 1`, take the interval from where the first `StreamTitle=` block
  falls (the `icy-metaint` header can't be read, above), cut the title blocks out, and feed the
  audio to the `<audio>` element through Media Source Extensions (`audio/mpeg`, `audio/aac`).
  To try first: whether Chromium 69's MSE on the Frame plays SomaFM's MP3 and AAC (HE-AAC)
  streams. Then it owns what `<audio>` does now: trimming the buffer of a stream that never
  ends, pausing (keep reading, or reconnect and go back to live), and the errors behind RADIO-2's
  other sources and PLAY-14's network wait. Radio can't be tried on the
  dev server: its Takeout (0.29.6) predates the station schedule the core asks for.

### 5. Live TV (built 2026-12-15)

The guide and player from the shared `guide/` (`GuideLoader`, `tune`, `LiveWatch`), on AVPlay.
Keeping current ([keeping-current.md](../requirements/keeping-current.md)): a minute tick only
while visible; catch up on `visibilitychange` and on a clock jump (the TV sleeping in Art
Mode); never act on a timer without checking the clock.

- ~~The guide~~ (`screens/Live.tsx`), as the Android TV's: the selected program large at the
  top (backdrop, its special, title, episode or description, channel, day and times, rating,
  time left) with the clock, a row of days to the end of the schedule, then the channels by
  time (8 px a minute, a line at now, specials tinted, long music breaks dim, a program begun
  off the left edge marked ‹). The grid is one focusable taking the arrows itself
  (`data-arrows="all"`): a channel and a time, so Up and Down land on what overlaps that time;
  Left and Right step program by program; Up from the first channel reaches the days, Left at
  now the side menu; Channel ± page through the channels. OK on what's on tunes it, on a later
  program opens its details; a long press opens the details of either. Fetched in windows as
  it scrolls (`guideEnsure`). Kept current by the Linux page's rules: a minute tick while seen
  (at the minute, repeating), at once when seen again, a fresh guide when 30 minutes old, a
  failed reload tried again next minute, the grid's start moving with now.
- ~~The live player~~ (`screens/LivePlayer.tsx`), the Linux `LivePlayer` on AVPlay: `tune`
  decides; a retune at the slot's end checks the clock and never comes early (LIVE-6); break
  music on an `<audio>` element (AVPlay has no volume, LIVE-5's fade needs one) under the
  up-next slate with its countdown; pause and −10 s put the viewer behind live, +30 s stops at
  live, Jump to Live tunes again (LIVE-8); back from Art Mode, at live it tunes what's on now,
  behind live it carries on. Channel ± (and the next and previous keys) go through the lineup.
  Audio and subtitles by the video player's rules, now shared (`player/tracks.ts`, LIVE-10).
  `liveWatch` begin, save (on pause, each minute, when hidden) and leave (LIVE-11). Live
  pauses the music, as a video does.
- On the Frame (takeout.fm, `liveWatch` held back): the guide in 1.3–2.2 s; tuning from the
  guide 4.6 s (1.1 s to tune and resolve the stream, 2 s for AVPlay to prepare, 0.7 s to seek
  69 minutes in), though a three-hour film took 13 s; pause, −10 s, Jump to Live and Channel +
  as LIVE-8 has them; a slot's end retuned on time to the slate and break music, songs changing
  on schedule, the last fading over 3 s as the next film cut in on time.
- **Not checked**: back from Art Mode (LIVE-8's retune or staying behind), LIVE-11's place
  saved after 10 minutes (held back in the tests), a reserved slot's slate.

### 6. Requirements and release (done 2026-12-15)

- ~~A **Samsung TV** column in every requirements status table~~ (the Android TV's stays
  "TV"), with the rules that don't apply marked — (downloads and the cache, picture-in-picture,
  the system's media controls: the remote's media keys go to the app); ~~the open cells in
  `PLAN.md`'s gaps~~ (speed, a station's page and compilation pages (both since added), the Track Activity switch
  (since added to Profile, off by default as on the Android TV), connecting ListenBrainz and marking an episode played (both since added: Profile, the token typed with the TV keyboard; a long press on an episode), forced and bitmap subtitles, tokens in
  IndexedDB).
- ~~A row for the app in `PLAN.md` and `architecture.md`, `CLAUDE.md`'s commands and devices.~~
- Distribution: sideloaded with our certificate (Developer Mode): `npm run tv`, or
  `TakeoutFM.wgt` installed with `sdb`. The Samsung store (Seller Office review) only if wanted
  later.
- The Frame's Art Mode showing covers or posters is out of scope: third-party apps have no
  Art Mode API (only an unofficial LAN one).

## Open questions for the user

1. ~~The UI in TypeScript (planned) or in Kotlin?~~ TypeScript.
2. Sideload only, or the Samsung store some day? Sideloaded for now.
