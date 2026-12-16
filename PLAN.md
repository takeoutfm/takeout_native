# TakeoutFM native apps — plan

The roadmap: where each app stands, what's left, and the gaps between apps. What the apps must
do, how they're built and why are in [`docs/`](docs/README.md): requirements (numbered rules
with a status table per app), design (starting with [the architecture](docs/design/architecture.md))
and decision records.

The phase-by-phase log of how each app was built (2026-10-25 to 2026-11-14) is in git:
`git show 4bce83c:PLAN.md`.

## Goals

1. **Native apps for every platform** the Flutter apps served and more: phone and tablet, TV,
   watch, Mac, iPhone and iPad, Linux desktop and terminal.
2. **One core for the Takeout domain** (API, models, queues, progress, listens, offline):
   Kotlin Multiplatform, so a fix lands in every app ([007](docs/decisions/007-kmp-core.md)).
3. **Native UI and playback** on each platform, with its system integration.
4. **The apps behave the same**: the requirements apply to every app, and their status
   tables show where one falls short.
5. **No server changes needed**, except where a feature is waiting on the server.

## Where each app stands

| App | State | Open |
|---|---|---|
| Phone (`:android`) | Released (F-Droid repository, with the TV and watch: one version) | the gaps below |
| TV (`:tv`) | Released | the gaps below; `docs/design/tv.md` lists its own open items |
| Watch (`:wear`) | Released | not yet checked: downloads and offline play, the complication; downloads aren't limited to Wi-Fi |
| Mac/iOS (`apple/`) | In progress | iPad check; a real device (needs a team); picture-in-picture, Siri; CarPlay not started |
| Linux, KDE (`linux/`) | Working, released (apt repository, Ubuntu 26.04) | Flatpak (KDE runtime 6.x, an mpv module) |
| tofm (`linux/tui/`) | Working, released (apt repository, Ubuntu 26.04) | none of the gaps below; no person pages (LIB-9–11), and mpv decides what a video does at its end (VIDEO-6) |
| Samsung TV, Tizen (`tizen/`) | Working, sideloaded (Developer Mode, our certificate): [docs/design/tizen.md](docs/design/tizen.md) | the gaps below; not yet gapless (about 1.1 s between tracks); not yet checked: back from Art Mode while watching live, the TV fully off |

## Gaps between apps

From the requirements' status tables (❌ and ⚠️ there), roughly in order of how much a viewer
would notice. Fixing one updates its status table in the same commit.

| Gap | Apps missing it | Rule |
|---|---|---|
| Say why a track can't play | watch | PLAY-12 |
| Playback speed | Samsung TV (AVPlay's speeds are trick play, without sound) | VIDEO-8 |
| A station's page; what's on each live station | Samsung TV | RADIO-14, FRESH |
| A compilation's albums and their pages | Samsung TV | LIB-18 |
| Track Activity switch | Samsung TV (on, no switch) | LISTEN-4 |
| Play next / add to queue | watch | PLAY-4 |
| Back 10 s / ahead 30 s in Now Playing | watch (only previous, play, next) | PLAY-9 |
| Favorite an artist; the favorite artists list | watch | LIB-6, LIB-8 |
| Mark an episode played | watch, Samsung TV | POD-7 |
| Subscribe to a podcast; repeat | watch | POD-1, PLAY-5 |
| Connect ListenBrainz | watch, Samsung TV (the Android TV's QR page) | LISTEN-5, LISTEN-8 |
| Sizes and order on the Downloads page | watch | CACHE-17 |
| Picture-in-picture for video and live TV | iOS (waits for VLCKit 4, still alpha; the Mac floats on top instead) | VIDEO-9, LIVE-13 |
| Forced subtitles; DVD bitmap subtitles | Samsung TV (AVPlay gives no forced flag and draws no bitmap tracks: the first track in the language) | TRACKS-3, TRACKS-6 |
| Tokens in a secure store | Samsung TV (the app's IndexedDB: Tizen has no secure store for web apps) | SIGN-6 |

Deferred on the watch, as not useful there: search (LIB-12), editing playlists or showing them as
covers (LIB-13; it lists and plays them) and Activity (LIB-14). Deferred on the Samsung TV (the
user's call): making and editing playlists (LIB-13) and Activity (LIB-14).

Not done anywhere: the artist page's Tracks Like This.

Albums in compilations (a compilation's discs browsed and played as the original albums): the
server (0.34) and every app but the watch and the Samsung TV show a compilation's albums as the web does
(LIB-18: an Albums row whose cards open each album, Play disc on a disc outside an album), and Android Auto
opens a compilation to Play all and its albums. **An album's own page** (a card
opens it: Play, Shuffle, Add to queue, Download, its tracks; the card's menu plays it) is built
in every app with the Albums row (the TV's without Download: it has no downloads) (LIB-18); the
watch has no Albums row yet:
[docs/design/compilation-albums.md](docs/design/compilation-albums.md).

## Testing

- `:shared`: `commonTest` on the JVM (`testDebugUnitTest`), natively (`linuxX64Test`;
  `macosArm64Test` on a Mac) and on JS (`jsNodeTest`, Node, the database on sql.js). HTTP with
  Ktor's `MockEngine`, the database in memory.
- `:android-media`, `:tv`: JVM unit tests. The phone: instrumented tests run with
  `am instrument` (`BrowseTreeTest`, `TrackPicksTest`, `SavedRepeatTest`), never
  `connectedAndroidTest` (it uninstalls the app and its sign-in).
- Linux: `ctest` (the C API smoke test, `http_host_test`, `tofm_test`: tofm's screens rendered
  as text).
- By hand: the phone emulator (`Pixel_9`), the TV emulator and Chromecast (release builds),
  the Samsung Frame (`npm run tv`; a `TAKEOUT_REPORT` build to look inside), the watch emulator (`Wear_Round_API_36`), the iPhone simulator, this Linux desktop. Playing
  changes the user's real stats and progress: keep test playback short. See `CLAUDE.md`.
