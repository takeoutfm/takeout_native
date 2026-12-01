# Radio — design

Requirements: [../requirements/radio.md](../requirements/radio.md). The server's design is
`RADIO.md` in the Takeout server: live stations are schedules of library tracks
(`/api/radio/schedule`, `/api/radio/{id}/schedule`, with the server's `Time`); nothing is
streamed for them.

## Shared (`:shared` `music/`)

- `TakeoutMusicRepository`: stations by kind (`StationGroup`, `StationKind.Live`/`Stream`;
  `Station.live`), `radioNow` (what's on each live station, from one schedule request, and when
  to ask again), `stationQueue` (a live station's `liveQueue`, else the stream's playlist),
  `liveMore` (the schedule from now for a window, or from the last queued track's end when
  that's over, so a queue behind live has no gap; tracks after the last queued one are added) and `replayQueue` (a Recently Played live station tunes in again).
- `LiveRadio.kt`: `RadioSchedule` and `onNow`; `LiveSlot` on a `QueueItem` (station, show,
  start / end by the server's clock, the clock skew when fetched), which is how every player
  knows a live track; and `LiveRadio`'s rules: `check` (as a track starts: as is, seek to the
  station, or jump to live), `keepBehind` (resume behind live or jump), `after`.
- `StationSchedule.kt`: the station page (RADIO-14). `stationPage` (the station, three hours of
  schedule, the shows coming up from `/api/radio/{id}/shows`, else from the schedule),
  `stationMore` (the next three hours) and `scheduleRows` (tracks under their hour, or their
  show while it's on). A page shows `trackOn` (the track on now, or none in a gap) above the
  list and draws `laterRows`: `scheduleRows` without that track, the rest of the show on now
  under its hours rather than the show's heading (the show is said with what's on), and
  without a heading left empty.
  Every app draws them (Linux and tofm through the core's `laterRows` call, which returns both).
  The page puts the station first (what it is, and Listen, which shows what the player is doing
  with it: Listening, Resume or Jump to live), then on now as its own entry.
- A stream is a `QueueItem` with no ETag, which is how every player tells it apart (no
  seeking, never cached). `listen/ListenRules.parseStreamTitle` splits an ICY title;
  `music/StreamHistory` keeps the songs heard (database).

## Per platform

- Android Auto (`auto/TakeoutBrowseTree`): the Radio folder's live stations are what's on
  (`radioNow`: the track's cover, station · show, "Artist – Title"); the service tells
  browsers the folder changed when that track ends, armed only by a browser asking for it. A
  voice request that names a station plays it through `stationQueue`, so it tunes in, and its
  search lists the stations named first. A request that resolves to nothing is refused (logged),
  never handed to the player without a URI.
- Android (phone, TV, watch: `:android-media`): `LiveFollower` in `TakeoutMusicService`
  follows the schedule, keeping the service's `liveWindow` queued (an hour on the phone and
  watch, `LiveWindowAway`), so every entry point works; the slot rides in the media item's extras
  (`MediaItem.liveSlot`). Behind live is the session's extras (`BehindLiveKey`) and Jump to live
  a custom command, both through `MusicPlayer`. The system controls lose skip, seek and repeat
  for a live track. The phone's Radio tab (`RadioScreen`) fetches `radioNow` again when the
  first track on ends, while shown; Now Playing's `LiveRadioDetails`. The TV's Radio row shows each live station as the cover of what's on with its name and "Artist – Title" (`OnNowCard`), and its Now Playing has LIVE or Behind live / Jump to live, a progress bar that can't be focused, and only play, ♥ and the schedule; the watch lists what's on under each station and has LIVE or a Jump to live chip.
- Android: the music service reads ICY metadata and records Stream History (`TakeoutMusicService`).
- Linux, tofm: `Player` follows a live track through the core's `liveCheck`, `liveResume` and
  `liveMore` calls (the shared rules); `liveRadio`, `behindLive`, `jumpToLive()` for QML; it
  refuses skip and seek, and MPRIS says so. tofm's bar shows LIVE or behind it and the time left, `L` jumps to live, and its Radio page's live rows show what's on (`radioNow`, again as tracks end). `RadioPage.qml` refetches `radioNow` when a track
  ends, only while visible. `Player` also watches mpv's `metadata/by-key/icy-title` and
  reports `streamSongHeard`; the KDE app lists the songs under Recently Played
  (`RecentPage.qml`) from `Core.streamHistory`.
- Station pages: the phone's `StationScreen` (`StationRoute`; a live tile's ⓘ, or
  the station line in Now Playing), the TV's `screens/music/radio/StationScreen` (long press on
  the card; a fixed hero of what's on, its show from the shared `showOn`, above rows that scroll), Linux's `StationPage.qml` (a live tile's ⓘ button or right-click; Now Playing's
  station line), the Mac/iOS `StationPageView` (`Route.station`; a live tile's ⓘ, or the station
  line in Now Playing: pushed on the Mac and iPad, a sheet over the iPhone's card; a hero over
  the cover blurred, the show from `showOn`, Up next from `laterRows` less its hour rows) and tofm's
  `stationPage` (→ on a live station; "… Later" loads more). Each moves
  "on now" along when a track ends, only while shown (tofm while the page is kept). Linux's
  catches up like the Live guide (shown again, wake, the app brought back) and fetches the page
  again once the loaded schedule has under 30 minutes left, so one left open overnight isn't
  empty. The Mac/iOS page does the same from one `.task` loop, sleeping until the track on
  now ends (a minute at most, so waking from sleep catches up too); the phone and TV from
  `StationViewModel.follow`, run in `repeatOnLifecycle(STARTED)`; tofm from its page's
  `catchUp` (shown again, `woke`). Tuned in, a station's page hides the player bar: Mac/iOS through
  `HidesPlayerBarKey`, the phone and TV through `HidePlayerBar` (a `PlayerBarHider` their
  scaffolds provide), Linux through `AppPage.hidesPlayerBar`, tofm through `barHidden()`.
- Mac/iOS: `AudioPlayer` follows a live track through `SwiftCalls`' `liveCheck`, `liveResume`
  and `liveMore` (the shared rules): as each track starts it keeps to the schedule (seek or
  jump to live) and, when two or fewer are left (`LiveRadio.needsMore`), appends the next ones
  to the AVQueuePlayer; it refuses skip, seek and repeat and turns off the system's next and
  previous; `behindLive` and `jumpToLive()` for the views. Now Playing, the bars and the Mac's
  menu bar player show LIVE or Behind live / Jump to live, the time left and what's next; the
  queue is "Up next on <station>" with start times. `RadioView` shows what's on each live
  station (on the Mac a grid of `StationCard`s like the streams', as the KDE app's tiles; on the
  iPhone the coloured `LiveStationTile`s, as the phone's), fetching `radioNow` again when the first track ends while
  shown; Recently Played replays through `replayQueue`. It also shows a stream's title and
  records Stream History.
