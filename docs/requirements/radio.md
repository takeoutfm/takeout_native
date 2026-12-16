# Radio

Live stations and internet radio streams. Design: [../design/radio.md](../design/radio.md);
the server's side is `RADIO.md` in the Takeout server (0.32 on).

- **RADIO-1** Stations by kind: **Live** (scheduled from the library) then **Streams**
  (internet radio), each in the server's order. Each live station shows what's on, not its own
  image and description: the track's cover, "Artist – Title" and the show while one is on,
  refreshed when that track ends; also in Android Auto's Radio folder, and a live station
  among the phone's recently played stations shows the cover of what's on.
- **RADIO-2** A stream plays as a queue of its sources from the server (**PLAY-1**). A live
  station that has nothing on plays its playlist, the schedule as plain tracks. The server lists
  a stream's sources (formats or places) in order: the first plays, and when it fails (its
  server down, a 502, a format the device can't play) the next is tried, until none are left.
  The device's own network dropping isn't a failed source (**PLAY-14**).
- **RADIO-3** A live stream has no length: no seeking, no skipping; the player shows it's
  live, and play/pause only, also in the system's controls (notification, lock screen,
  Android Auto).
- **RADIO-4** A stream's song (its ICY title, "Artist - Title") shows as title and artist,
  in the player and in the system's controls (notification, lock screen, Android Auto), with
  the station beside it.
- **RADIO-5** Songs heard on streams are kept on the device (**Stream History**) and listed
  with Recently Played; they count as listens for ListenBrainz (**LISTEN-2**).
- **RADIO-6** Live streams are never downloaded or cached (**DL-2**).
- ~~**RADIO-7** Custom stations from a search query~~: gone from the server with the old
  generated stations.
- **RADIO-8** Tuning in to a live station, from anywhere (the Radio page, search, voice,
  Android Auto and its voice requests by station name, Recently Played), plays the track on now from where it is, by the server's
  clock, like real radio; then each track from its top.
- **RADIO-9** The player follows the schedule: the next tracks are fetched as each track starts
  and added to the queue, about 30 minutes ahead (an hour on the watch, and on the phone for
  Android Auto, where the network may go); a track that starts more than 5 s off the schedule starts where the
  station is; an old queue (a Recently Played entry, repeat) tunes in again.
- **RADIO-10** A live station's track: play / pause only (no skip, seek or repeat, also in the
  system's controls), LIVE, a progress bar and the time left, and what's next. The queue is
  "Up next on <station>", from the track on now, not to pick from.
- **RADIO-11** The station, with the show while one is on ("Jazz FM · Jazz at Night"), is shown
  where the album would be, in the app and the system's controls. Where Now Playing has a
  background (the TVs), it's the track's artist's, as for any track (the schedule's `Background`,
  from the server after 0.34.1), else the cover, dimmed.
- **RADIO-12** Pause and resume: within 5 minutes (or the paused track's remaining time, if
  longer) playback carries on behind live, showing "Behind live · Jump to live"; longer jumps
  to live. Jump to live tunes in again at any time.
- **RADIO-13** Scheduled tracks are library tracks: listens as for any track (**LISTEN-1**),
  ♥ works.
- **RADIO-14** A live station's page, from its tile (an info button, a long press on the TV, or →)
  and from the station's name in Now Playing. What's on now comes first, as a hero over its own
  cover blurred: the cover, ON AIR with the station and the show on (until when), the track,
  how far into it, and Listen (while the station is the one playing: Listening, which pauses,
  Resume when paused, or Jump to Live when behind live); off the air, the station and what it
  is. Then the shows coming up in the next day ("Fri 6:00–9:00 PM"), and Up next: the schedule
  after what's on now (not again in the list), under a show's heading while one is on (but not
  the show on now: that's said with what's on), loading more as it scrolls. Each track has its
  time, so there are no hour headings, except in tofm, which keeps them. On the TV, Up next is
  a row of covers, then the shows coming up. Its tracks can be played on their own, queued or
  ♥'d. Not on the watch or Android Auto. The shows coming up need the server's
  `/api/radio/{id}/shows` (0.32.2); before that, only those in the loaded schedule. While the
  station is the one in the player, its page hides the player bar (the mini player, the
  phone's play button, the Now Playing bar): the hero is the player. The bar is back on any
  other page, and on another station's page.

## Status

| Rule | Phone | TV | Watch | Mac/iOS | Linux | tofm | Samsung TV |
|---|---|---|---|---|---|---|---|
| RADIO-1 live and streams | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ (what's on, on each live card; seen) |
| RADIO-2 streams | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| RADIO-2 a failed stream tries its next source | ⚠️ written (StreamFallback), not yet seen failing over | ⚠️ the same (shared service) | ⚠️ the same (shared service) | ✅ (seen failing over on the Mac, `-failFirstSource YES`) | ✅ (the shared player; `TAKEOUTFM_FAIL_FIRST_SOURCE=1`) | ✅ (seen failing over, `TAKEOUTFM_FAIL_FIRST_SOURCE=1`) | ⚠️ written (the shared calls), not yet seen failing over |
| RADIO-3/4 streams | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| RADIO-5 Stream History kept | ✅ | ✅ (shared service; recorded since 2026-11-24) | ✅ | ✅ | ✅ | ✅ (shared player) | ✅ (shared) |
| RADIO-5 Stream History listed | ✅ | ✅ on music Home | ✅ | ✅ under Recently Played | ✅ under Recently Played | ✅ under Recently Played | ✅ on Home |
| RADIO-8/9 tune in, follow | ✅ | ✅ | ✅ | ✅ (checked on the iPhone) | ✅ | ✅ (shared player) | ✅ |
| RADIO-10/11 live controls | ✅ | ✅ (the artist background: 🔨, needs the server change) | ✅ | ✅ (checked on the iPhone) | ✅ | ✅ | ✅ (the artist background: 🔨, needs the server change) |
| RADIO-12 behind live | ✅ | ✅ | ✅ | ✅ (checked on the iPhone) | ✅ | ✅ (L jumps to live) | ✅ |
| RADIO-13 listens, ♥ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| RADIO-14 station page | ✅ | ✅ | — | ✅ | ✅ | ✅ (more on request) | ✅ (a long press on a live station, or its name in Now Playing; seen on the Frame; shows and Coming up not seen: takeout.fm has none) |
