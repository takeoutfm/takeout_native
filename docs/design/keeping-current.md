# Keeping current

How time-based pages keep up ([../requirements/keeping-current.md](../requirements/keeping-current.md)):
the shape every such page takes, and what each platform's clocks and lifecycles do to it.

## The shape

1. **Fetch, with the server's time.** The data carries the server's clock (`skewMs` on a
   `RadioSchedule`, the guide's `now()`); "now" is always the device clock plus that skew.
   Never from a kept copy (`LIVE-4`).
2. **Wait for the next change, not a fixed period.** The next change is when the first thing
   shown ends: `RadioNow.refreshAtMs`, the track on now's `endMs`, a program's end. Clamp the
   wait (a second at least, ten minutes at most; a minute when there's nothing to wait for or
   the fetch failed), and add half a second so the change has happened when it fires.
3. **On waking, check the clock.** Whatever woke it (the wait, the page shown, the app active,
   the device awake): redraw from "now", and fetch afresh when the data has under 30 minutes
   left or is older than its limit (the guide: 30 minutes). Not more often than every 50
   seconds, so a station with nothing scheduled isn't asked again and again; under the minute's
   wait, since a timer that fires early (Qt's, up to 5%) would otherwise never ask again after a
   failed fetch (tofm's station page sat on an ended schedule after waking).
4. **Only while seen.** The waiting stops when the page can't be seen, and the catch-up in 3
   runs when it can again.

The shared core gives the data and the rules (`radioNow`, `stationPage`, `stationMore`,
`scheduleRows`, `GuideLoader`); each app owns the waiting, since that's where the lifecycles
are.

## Per platform

- **Android (phone, TV, watch).** `delay()` counts uptime, which stops in deep sleep: a wait
  started before the screen went off ends that much late. So the loop must restart when the
  screen is back: collect with `collectAsStateWithLifecycle` (a `Flow` that loops, as
  `MusicTabsViewModel.radioNow`), or run it in `repeatOnLifecycle(STARTED)` (the phone's Live
  `keepUp`, the station pages' `follow`, the watch's Radio page), or catch up on `ON_RESUME`
  (the TV's `LiveScreen`). A bare `LaunchedEffect` or `produceState` loop keeps running while
  stopped and doesn't catch up on return. Android Auto's Radio folder tells browsers it changed at
  `refreshAtMs` (`notifyChildrenChanged`), so only a car showing it asks again.
- **Mac/iOS.** A `.task` loop on the page: cancelled when it disappears, started again when it
  appears. `Task.sleep(for:)` is on the `ContinuousClock`, which counts time asleep, so a wait
  ends on time after the Mac wakes; on iOS the app is suspended in the background, and the
  `scenePhase` going `.active` catches up (`LiveView`). `StationPageView` follows the shape
  above; `RadioView` and search's `StationRow` share `followOnNow`.
- **Linux (KDE).** A QML `Timer` that runs only while the page is visible and the window isn't
  minimized, `repeat: true`, its interval set from the next change, checking the clock when it
  fires (QML timers can fire up to 5% early). Catch-up on `Core.woke` (logind's
  `PrepareForSleep`), on the application becoming active and when the timer starts running
  again (`RadioPage`, `StationPage`, `LivePage`).
- **tofm.** `QTimer::singleShot` on Qt's monotonic clock, which stops while the computer sleeps.
  A page that keeps up has a `catchUp` (the Radio page, a station page), run on the core's
  `woke` and when the page is shown again (back to it); its timer acts only while the page is
  the one on screen, and a counter (`Page::follow`) retires the timers of earlier fills.

## Relative times

"5 minutes ago" is a function of now, so the text must be redrawn as now moves, and says
"now" under a minute (no "9 seconds ago" or "0 minutes ago"). SwiftUI's
`TimelineView(.everyMinute)` (Recently Played and Stream History); in Compose
`rememberMinuteClock()` (the phone's `ui/common`, the TV's `presentation/utils`: a `now` moved
at each minute in `repeatOnLifecycle(STARTED)`, passed to `ago` / `published`); in QML
`RecentPage`'s `now`, moved by a repeating minute timer while visible, on `Core.woke` and when
the app is active; in tofm Recently Played rebuilt by a minute timer while it's the page shown,
and by its `catchUp` on waking.
