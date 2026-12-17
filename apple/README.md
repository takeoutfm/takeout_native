# TakeoutFM for macOS and iOS

Native SwiftUI apps for the Mac and for iPhone / iPad on top of the Kotlin shared core
(`:shared`), linked as the static `Shared` framework. Music plays with AVFoundation (FLAC, MP3
and M4A; the media token goes in the Authorization header); video (MKV with embedded audio and
subtitle tracks, which AVFoundation can't open) with VLCKit (MobileVLCKit on iOS). Status and
what's open: `PLAN.md`; what the apps must do: `docs/`.

- `TakeoutFM/`: shared by both apps — `AppModel`, the player, stream proxy, downloads,
  listens, and almost every page.
- `macOS/`: the Mac app (`TakeoutFMApp`, the menu bar player, the video window), its
  entitlements and icon.
- `iOS/`: the iOS app (`TakeoutFMiOSApp`): on iPhone, iPhone conventions over the Android
  app's structure — tabs (Home · Artists · Recent · Radio · Search; Home is rows of artwork
  over the library's lists), a mini player, Now Playing as a swipe-down card, swipe actions on
  tracks; on iPad (regular width), the Mac's sidebar (`MainView`). The full-screen video
  player, and its icon.
- Platform differences inside shared files are `#if os(macOS)`; opening a video goes through
  the `playVideo` environment action (a window on the Mac, a full-screen cover on iOS), and
  page headers stack on iPhone (`compactLayout`, `HeaderStack`).

**Status:** builds and launches on the Mac (Xcode 27, first built 2026-10-27). It has:
device-code sign-in; a sidebar with Recently Added, New Releases, Recently Played, Artists,
Favorites, Playlists, Radio and Podcasts (podcast and episode pages with show notes; episodes resume where they
were left, synced); search from the toolbar; album, artist and playlist pages with
♥ for tracks; and an AVQueuePlayer queue with a Now Playing bar (a LIVE layout with the song
playing for streams), the menu's Playback commands and the system's Now Playing (media keys,
Control Center); Movies and TV pages, and a VLCKit video window (float on top with P: `FloatingWindow`, the
Mac's stand-in for picture-in-picture until VLCKit 4; audio and subtitle tracks,
resume, saved progress, next episode). Downloads (albums, playlists, favorites, episodes, movies and TV episodes; they play
offline) with a Downloads page. A full Now Playing screen (⌘L; a sidebar page under On This Mac, so the bar, ⌘L and Esc open and close it) with the queue, Play Next / Add to Queue on tracks, repeat, a
menu bar player, and Settings for the theme (System / Light / Dark), the menu bar
item, Track Activity and ListenBrainz. Plays are reported to the server's activity (Settings →
Track Activity, on by default as in the other apps), so playing music here changes your real
stats. The app icon is rendered by `tools/render-icon.swift` (see its header).

## Mac setup (once)

1. Install **Xcode** from the App Store, open it once to finish installing, then:
   ```
   sudo xcode-select -s /Applications/Xcode.app
   ```
2. Install [Homebrew](https://brew.sh), then a JDK for Gradle and XcodeGen (step 4 fetches VLCKit):
   ```
   brew install openjdk@17 xcodegen
   sudo ln -sfn "$(brew --prefix)/opt/openjdk@17/libexec/openjdk.jdk" /Library/Java/JavaVirtualMachines/openjdk-17.jdk
   ```
   (The link lets `/usr/libexec/java_home -v 17` find it; without it the Xcode build step
   falls back to Homebrew's `openjdk@17` directly.)
3. Get the code. There's no git remote; either clone straight from the Linux machine over SSH
   (it needs an SSH server running):
   ```
   git clone ssh://defsub@<linux-host>/home/defsub/projects/takeout_native
   ```
   and later `git pull` the same way, or push the repo to a private GitHub repository and
   clone that on both machines.

4. Fetch VLCKit and MobileVLCKit (VideoLAN's prebuilt frameworks, 88 + 264 MB downloads,
   LGPL 2.1; not committed):
   ```
   apple/fetch-vlckit.sh
   ```

No Android SDK is needed on the Mac: building `:shared` for macOS doesn't touch it.

## Build and run

```
cd takeout_native/apple
xcodegen                 # writes TakeoutFM.xcodeproj from project.yml (not committed)
open TakeoutFM.xcodeproj # then Run (⌘R)
```

or from the command line, keeping the build in `apple/build/` (git-ignored) instead of
`~/Library/Developer/Xcode/DerivedData`; the app is
`build/DerivedData/Build/Products/Debug/TakeoutFM.app`:

```
xcodebuild -project TakeoutFM.xcodeproj -scheme TakeoutFM -configuration Debug \
  -derivedDataPath build/DerivedData build
```

iOS (the `TakeoutFM-iOS` scheme, `com.takeoutfm.ios`), for the simulator:

```
xcodebuild -project TakeoutFM.xcodeproj -scheme TakeoutFM-iOS -configuration Debug \
  -destination 'platform=iOS Simulator,name=iPhone 17 Pro' \
  -derivedDataPath build/DerivedData build
```

A real iPhone needs signing: set your team in Xcode (TakeoutFM-iOS → Signing & Capabilities),
or `DEVELOPMENT_TEAM` in `project.yml`.

The build's first step runs `./gradlew :shared:embedAndSignAppleFrameworkForXcode`, which
compiles the Kotlin core for the SDK being built (the first time it downloads the
Kotlin/Native toolchain, a few minutes). Run `xcodegen` again after adding or removing Swift
files.

## How it fits together

- `TakeoutCore` (Kotlin, `shared/src/appleMain/…/apple/`) creates the shared classes once, as
  the Android apps' Hilt modules do. The session and ListenBrainz tokens go in the Keychain
  (`KeychainStore.swift`, implementing the shared `KeyValueStore`); other saved values in the
  user defaults (`UserDefaultsStore`); the database in Application Support/TakeoutFM.
- `SwiftCalls` wraps the suspend functions Swift calls with `@Throws`: without it a Kotlin
  exception (a network error) crashes the app instead of throwing in Swift. Add new calls
  there. Kotlin/Native prefixes names that start with `new`, `copy`, `alloc` or `init` with
  `do` (Objective-C ownership rules), so `newReleases()` is `doNewReleases()` in Swift.
- Debug builds differ in two ways: tokens go in `debug-tokens.json` in Application Support
  (`DebugTokenStore`), since each ad-hoc-signed rebuild counts as a new app to the Keychain,
  which then asks for the login password; and `TakeoutFM -playStations st-144,st-143` (the
  binary in `Contents/MacOS`) plays each station for 6 seconds, with the player's state in
  the log, to test playback without the UI.
- Downloads: `MediaCache` keeps whole files by ETag (stream URLs redirect to expiring
  presigned ones) in Application Support/TakeoutFM/Media, with `downloads.json` saying what
  each is and what it came with. A download resolves the presigned URL with the token
  (`StreamResolver`) and fetches it without, two at a time; interrupted ones restart at
  launch. `AudioPlayer` and `VideoPlayerModel` play the file when there is one. Playback
  Caching (Settings) keeps a track or episode once it plays to its end, by downloading it.
  A network drop (PLAY-14): `NetworkMonitor` (NWPathMonitor) says when the network is back;
  `AudioPlayer` holds a stream that failed for want of it (retrying every 5 s, giving up after
  a minute) rather than skipping, and `MediaCache` restarts downloads it cut off.
  Debug builds take `-downloadAlbum al-…`, `-playAlbum al-…` and `-seekNearEnd YES` (jump
  near the first track's end; with `-play_settings.playbackCaching true
  -play_settings.reportPlays false` it tests caching without changing settings or stats),
  `-play_settings.cacheLimit 1073741824` (a 1 GB cache for this launch, to see the purge),
  `-fakeFreeBytes 1000000000` (a nearly full disk: the warnings, and asking before a movie),
  `-failFirstSource YES` (each stream starts on a dead address, to see it try the next)
  and `-failTrack 2` (the queue's second track, if not downloaded, gets an address the server
  answers 404 the first time, to see playback stop there and play load it again: PLAY-12).
- Audio assets ask for precise timing: without it AVFoundation seeks FLAC approximately and
  the clock drifts from what's heard.
- Listens: `AudioPlayer` tells the shared `ListenSession` (`SwiftCalls.listenSession()`)
  when the item changes, playback starts or stops, every half second, and each ICY title
  (from an `AVPlayerItemMetadataOutput` on stream items); it decides and reports through
  `ListenReporter`, which keeps failures and is retried on launch and on activate.
- Video: `VideoPlayerModel` (VLCKit) plays in its own window (`WindowGroup` "video", opened
  with a `VideoPlayRequest`). VLC can't send the media token as a header, and after a
  redirect it keeps requesting (and seeking with) the presigned storage URL, which expires
  after 15 minutes. So VLC plays from `StreamProxy`, an HTTP server on 127.0.0.1 (the
  `network.server` entitlement): each video gets a random path while it's open, and every
  range VLC asks for is fetched from storage with a presigned URL from `StreamResolver` (the
  location requested with the token, redirects not followed), reused for 10 minutes and
  fetched again if storage answers 403. The bytes pass through the app on loopback; neither
  the token nor a presigned URL reaches VLC. Giving VLC the storage URL directly, as Android
  and Linux now do, was tried on 2026-11-13 and VLCKit can't recover from a seek or resume
  after the URL expires or from a network drop, without ever reporting an error: the details
  are in `StreamProxy`'s comment. Progress goes through the shared
  `TakeoutProgress` (first save 10 s in, then every 10 s, on pause and on close), so playing
  a title changes your real watch progress. Debug builds take `-playVideo e-57` (and
  `-noProgress YES` to save nothing; `-seekNearEnd YES` jumps to 5 s before the end) to test
  playback without the UI. `-subtitleLanguage en` (or `""` for off) stands in for the
  subtitles picked last, for this launch only.
- Live (`LiveViews.swift`, `LivePlayer.swift`; only when the library index has `hasGuide`):
  the page is On Now or the Guide (detail panel, day row, a grid of every loaded program that
  fetches the guide in 6-hour windows as it scrolls, `scrollPosition` telling where it is;
  each cell measures its own place to keep a cut-off title at the left edge). It keeps up
  with the time (`catchUp`): at once when the page comes back or the app returns from the
  background, then on each minute, the grid's start moves to now's half hour, a view left in
  the past comes back to now, an ended selection gives way to what's on now on its channel,
  and the guide reloads once it's 30 minutes old. It's in the
  sidebar under Video and on the iPhone's Home under Library. `LivePlayerModel` plays a
  channel with VLC through `StreamProxy` from where it is now, following the shared `tune`
  (`SwiftCalls.guideReload` / `guideEnsure` / `tune`, the same `guide/LiveViews.kt` types
  Linux gets as JSON): the program from its offset, break music fading out under the up-next
  slate, pause behind live and Jump to Live. It writes no watch progress. Its clock ticks once
  a second only while the controls or the slate show it (each program or song waits for its
  own end; the fade runs only during its last seconds), and after the Mac wakes or the iOS app
  comes back from the background it tunes to what's on now (unless watching behind live).
  Music's position lives in `AudioPlayer.progress` (`PlaybackProgress`, read through
  `WithProgress`), so only the seek bars redraw twice a second, not every view watching the
  player. The Mac has one
  Live window (`Window` "live", retuned through `AppModel.liveRequest`), iOS a full-screen
  cover. On iOS the video and live players share `PlayerChrome` (Apple's player layout: a
  close button alone at the top, the transport in the middle, the titles, menus and slider or
  live progress along the bottom, LIVE at the bar's end turning into Jump to Live); on the
  Mac both windows have the same bottom bar. Keep the two players alike. Debug builds take `-livePage YES`, `-liveGuideGrid YES` (holds the On Now / Guide
  switch while the app runs) and `-playLive "Action"`.
- `WatchKt.watch(flow:onEach:)` follows a Kotlin Flow on the main thread (e.g. the session
  state); `CodeSignIn` runs the device-code sign-in.
- Shared logic is tested on the JVM on Linux (`./gradlew :shared:testDebugUnitTest`), and the
  macOS klibs compile there too (`./gradlew :shared:compileKotlinMacosArm64`), so Kotlin
  changes can be checked without the Mac. Linking and all Swift need the Mac. On the Mac, also
  run `./gradlew :shared:macosArm64Test`: Kotlin/Native differs from the JVM in places (its
  `Regex` rejects Unicode classes like `\p{L}`, and a failed top-level initializer breaks
  every function in that file with `FileFailedToInitializeException`).
