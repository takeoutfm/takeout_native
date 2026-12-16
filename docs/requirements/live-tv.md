# Live TV

The server's scheduled channels (`/api/guide`): what's on, the guide, and the live player.
Server design: the Go project's `CHANNELS.md`. Design: [../design/live-tv.md](../design/live-tv.md).

## Guide

- **LIVE-1** Live shows only when the library index says the server has a guide.
- **LIVE-2** On Now: each channel's program, its time, how long is left, and what's next.
- **LIVE-3** The Guide: channels by time, loaded in windows as it scrolls, a day row up to the
  end of the schedule, titles of programs that began off the left edge kept in view, a detail
  panel for the selected program (Watch live, Details).
- **LIVE-4** The guide keeps up with the time: it's fetched again when old or running short,
  and catches up at once when the computer wakes from sleep or the page is shown again (a guide
  left open overnight must show today, not yesterday). The guide is never answered from a kept
  copy: its server time would set the clock back to when it was kept (woken before the network
  was back, the guide ran 15 hours behind). A fetch that fails leaves the guide the app has, and
  counts as not fetched: it's tried again a minute later, not 30 minutes later.

## Tuning

- **LIVE-5** Tuning a channel plays what's on now, from where it is in its slot; between
  programs, **break music** plays under an up-next slate (fading out over the last 3 s when
  the next program cuts it off); a silent break or a program off air shows the slate alone.
- **LIVE-6** At the end of a slot the player tunes again, never earlier (a timer that fires
  early would reload what's ending).
- **LIVE-7** Break music plays even when the video is hidden: a song's cover art must not hold
  up its audio.
- **LIVE-8** Pause puts the viewer **behind live**: the program plays on from there until it
  ends; Jump to Live tunes again. Rewinding (the remote's <<, the Mac and iOS players' ±10 s,
  where the player allows it) does the same, so the slot's end doesn't cut the program off;
  going forward stops at live, and reaching it while playing is being at live again. Back from sleep or the background, a viewer
  at live is tuned to what's on now (what played on meanwhile is gone by); one behind live stays
  put, also when the screen is rebuilt (the TV's activity recreated: it went back to live after
  a pause through the screensaver).
- **LIVE-9** Channels change from the guide while playing; the channel, program and what's
  next show over the picture.
- **LIVE-10** Audio and subtitles follow the viewer's choices ([video-tracks.md](video-tracks.md)).
- **LIVE-11** A movie or episode watched on a channel for **10 minutes** (played, not tuned
  past) keeps its place, as watching it on demand does ([video-playback.md](video-playback.md)),
  so it can be finished from Continue Watching: saved on pause, on leaving it (closing the
  player, another channel, the slot ending) and when the app goes to the background or the
  device sleeps; the player's position in the media, so behind live saves where the viewer is.
  Nothing for less (flicking past fills nothing), break music or the slate; nothing when it
  played to its end (joined part way, it isn't marked watched); never a place further back than
  the one saved, except a title finished before, which is being watched again.
- **LIVE-12** Closing the player, or anything else, never freezes the app (Linux froze in a
  blocking call to mpv during break music).
- **LIVE-13** Picture-in-picture (phone) on leaving the app while a channel plays, following
  the schedule, with the slate in the small window during breaks.
- **LIVE-14** The system's controls follow the channel while it plays (PLAY-11): the program
  (or the song during break music, or what's up next on the slate), the channel, and its
  picture, as a live stream; play/pause, and skip back and ahead on Mac/iOS (never past live),
  only during a program (pausing or rewinding puts it behind live, LIVE-8). Closing the player hands them back to the music.

## Status

| Rule | Phone | TV | Mac/iOS | Linux | Samsung TV |
|---|---|---|---|---|---|
| LIVE-1–4 guide | ✅ | ✅ | ✅ | ✅ | ✅ |
| LIVE-4 catches up after sleep | — | — | ✅ iPhone simulator: locked over a slot change, On Now showed the new program at once on unlocking; the Mac's wake not yet seen | ✅ on wake (logind); a wake before the network ran behind (a kept copy), then sat on the old guide (a failed reload counted as fetched): both fixed, not yet seen on a real wake | ✅ on a page shown again (Art Mode); a real sleep not yet seen |
| LIVE-5 tuning, break music, slate | ✅ | ✅ | ✅ | ✅ | ✅ |
| LIVE-6 never early | ✅ waits until the end | ✅ | ✅ (a program over five minutes was retuned mid-slot, reloading it; fixed) | ✅ (the same; fixed) | ✅ (the clock checked) |
| LIVE-7 music under a hidden video | ✅ Media3 plays audio without a surface | ✅ | ✅ VLC the same | ✅ | ✅ (an `<audio>` element) |
| LIVE-8 behind live, Jump to Live | ✅ | ✅ | ✅ | ✅ | ✅ |
| LIVE-8 rewinding puts you behind, forward stops at live | ✅ seen on the emulator (media keys through the session; the on-screen controls still don't seek) | ✅ seen on the Chromecast (the remote's << and >>; rewound, the film played past its slot) | ✅ ±10 s buttons, ←/→ on the Mac and the system's skip back/ahead: back puts it behind live (Jump to Live, "Behind live"), ahead returns to live (seen on the Mac and the iPhone simulator) | ⚠️ not checked | ✅ (the remote's << and >>, −10 s / +30 s) |
| LIVE-8 retunes after sleep or the background | ⚠️ retuning not checked; behind live kept in the activity's saved state across a recreated activity, paused or playing (seen on the emulator); after the process ends in the background, the same state, not yet seen | ✅ paused through the screensaver, still behind live (Chromecast); kept across a recreated activity, paused or playing (seen, forced by a font-scale change) | ⚠️ on wake (Mac), back from the background (iOS); not yet seen on a real wake | ⚠️ not checked | ⚠️ written (Art Mode), not yet seen |
| LIVE-10 track choices | ✅ | ✅ | ✅ | ✅ | ✅ |
| LIVE-11 keeps the place of what's watched | ⚠️ written (pause, leaving, the background), not yet seen | ✅ seen on the Chromecast | ✅ iPhone simulator: Galaxy Quest watched 12 minutes on a channel, then Resume on its page (each minute's save, then leaving); the five-minute retune had restarted the watch, never reaching 10 minutes (fixed) | ⚠️ written (pause, leaving, each minute, before sleep); the same five-minute retune restarted the watch (fixed, not yet seen) | ⚠️ written (pause, each minute, hidden, leaving), not yet seen |
| LIVE-12 never freezes | ✅ | ✅ | ⚠️ VLCKit's stop is synchronous; no hang seen | ✅ | ✅ (AVPlay calls are asynchronous) |
| LIVE-13 picture-in-picture | ✅ | — | ⚠️ Mac: floats on top (P), seen; iOS: none until VLCKit 4 | — | — |
| LIVE-14 system controls | ⚠️ not checked | ⚠️ not checked | ✅ Now Playing, play/pause and skip back/ahead (iPhone: info and commands seen; Mac: pause and resume, a minute paused too; skip back showed "Behind live", ahead returned to live) | ⚠️ not checked | — (the remote's media keys) |

None on the watch or in tofm. LIVE-6 and LIVE-7 were found on Linux (2026-11-14); the others
hold by how they wait (until the slot's end) and by their engines.
