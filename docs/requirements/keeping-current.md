# Keeping current

Pages whose content depends on the time: what's on now, a guide or a station's schedule, time
left, "until 9:02 PM", "5 minutes ago". They are often left open for hours (a TV on the Live
guide, a desktop on the Radio page, a phone put down on a station's page), and both live TV and
live radio have shown yesterday's schedule, or a track long over as "on now". This applies to
every such page in every app; the areas' own rules (**LIVE-4**, **RADIO-1**, **RADIO-14**) say
what each page shows. Design: [../design/keeping-current.md](../design/keeping-current.md).

## Rules

- **FRESH-1** A page that shows anything time-based keeps it current for as long as it's shown,
  however long that is: what's on moves along as each thing ends, and the data is fetched afresh
  before it runs out (a page left open overnight shows today, never an empty or ended schedule).
- **FRESH-2** It catches up at once when it's seen again: the page shown again (navigated back
  to, its tab or sidebar item chosen), the app back from the background, the screen or the
  computer waking from sleep. Time spent asleep or in the background counts: a wait that
  stopped while the device slept must not leave the page that far behind.
- **FRESH-3** Updates follow events where there are any: the end of what's on (the server's
  `refreshAtMs`, a track's or program's end), the page shown, the app active, the device awake.
  A timer that must stay runs only while the page can be seen, repeats rather than re-arming
  itself, and checks the clock when it fires (a timer can fire early, or late after sleep).
  Nothing polls for a page no one can see, including one covered by another page (Linux keeps
  a page under a pushed one `visible`: its timers run on `AppPage.onScreen`).
- **FRESH-4** A fetch that fails leaves what's shown and is tried again soon (about a minute),
  not at the next scheduled refresh. When the data has run out, the page says so rather than
  showing what ended.
- **FRESH-5** "Now" is the server's time (the device's clock plus the skew measured with the
  fetch), and time-based data is never answered from a kept copy: its time would be the time it
  was kept (**LIVE-4**). A schedule kept in memory is fine while "now" is still worked out
  from the device's clock and its skew: the Radio screen's what's-on comes from the half hour
  of every station's schedule fetched last, fetched again only as it runs out.
- **FRESH-6** Relative times ("5 minutes ago", "yesterday") should stay true while shown: they
  move on at least as often as they change (each minute under an hour), and at once when the
  page is seen again.

## Status

Settled against the code on 2026-11-30. Each row is a page, and its cell says whether the page
keeps current (FRESH-1–5; FRESH-6 for the relative-time row).

| Page | Phone | TV | Watch | Mac/iOS | Linux | tofm | Samsung TV |
|---|---|---|---|---|---|---|---|
| Live: On Now and the guide | ✅ | ✅ | — | ✅ | ✅ | — | ✅ |
| Live player (the slot's end, behind live) | ✅ | ✅ | — | ✅ | ✅ | — | ✅ |
| Radio: what's on each live station | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | — (no what's-on in its Radio) |
| A live station's page | ✅ | ✅ | — | ✅ | ✅ | ✅ | — (no station page) |
| A live station playing (queue, next, behind live) | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| Android Auto's Radio folder | ✅ | — | — | — | — | — | — |
| Search results' live stations (what's on) | — | — | — | ✅ | — | — | — |
| Relative times: Recently Played, Stream History, an episode's date | ✅ | ✅ | — | ✅ | ✅ | ✅ | ✅ (Stream History) |
