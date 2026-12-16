# Video playback

Movies and TV episodes: resuming, progress, episodes in a row, the player's controls. Track
choices: [video-tracks.md](video-tracks.md); live channels: [live-tv.md](live-tv.md). Design:
[../design/video-playback.md](../design/video-playback.md).

## Progress

- **VIDEO-1** Progress is saved by the media's ETag, synced with the server, every 10 s while
  playing, on pause and on leaving; kept on the device until the server has it (offline too).
- **VIDEO-2** Only once playback really started: a title that fails to load never resets its
  saved place.
- **VIDEO-3** A title resumes where it was left unless it's in its first 10 s or **finished**:
  within 2 minutes of the end, or (films and episodes) in the last 8%, which covers the
  credits. Start Over plays from the beginning.
- **VIDEO-4** Continue Watching lists what's started and unfinished, most recent first.
- **VIDEO-12** A Continue Watching card has a menu with **Remove from Continue Watching**: its
  place forgotten (saved as never started), so it starts over. Not "mark watched": nothing
  shows a video as watched, so the two would look the same.
  Opened by a long press, or right-click on a desktop, and also by a ⋮ (⋯ on the Mac) on the
  card where there's a pointer or touch; the TV has the long press alone (a button on each card
  would be another stop for the remote).

## Playing

- **VIDEO-5** A downloaded title plays from the device (offline too); others stream.
- **VIDEO-6** An episode that ends goes on to the next one, from its start; anything else
  ends by leaving the player (back to where it was played from), not a stopped picture.
- **VIDEO-7** Previous and next episode, skip back and ahead, play/pause, seek.
- **VIDEO-8** Playback speed (0.5× to 2×).
- **VIDEO-9** Full screen (desktop) and picture-in-picture where the platform has it (phone:
  on leaving the app while playing, with play/pause in the small window).
- **VIDEO-10** Music pauses when a video starts.
- **VIDEO-11** The player never blocks the interface waiting on the media engine (a frozen
  window was the result on Linux).
- **VIDEO-13** The system's controls follow the video while it plays, as for music (PLAY-11):
  the lock screen, Control Center or the notification, media keys and headsets show the
  title (an episode: its name, the series, season and episode) with its picture, and work
  play/pause, skip back and ahead, seek, and previous / next episode where there's one.
  Closing the player hands them back to the music, paused as it was left.

## Status

| Rule | Phone | TV | Mac/iOS | Linux | tofm | Samsung TV |
|---|---|---|---|---|---|---|
| VIDEO-1–4 progress, resume | ✅ | ✅ | ✅ | ✅ | ✅ (mpv's IPC) | ✅ |
| VIDEO-12 Continue Watching's menu | ✅ ⋮ and long press | ✅ long press | ✅ ⋯, right-click, long press | ✅ ⋮, right-click, long press, Menu key | — no Continue Watching list | ✅ long press |
| VIDEO-5 downloads | ✅ | — streams only | ✅ | ✅ | ✅ | — streams only |
| VIDEO-6 next episode, leave at end | ✅ | ✅ | ✅ (leaving seen on the Mac) | ✅ | ⚠️ mpv's own | ✅ |
| VIDEO-7 previous / next episode buttons | ✅ (⏮ ⏭ in Media3's controls; media keys too) | ✅ | ✅ | ✅ | — mpv's | ✅ |
| VIDEO-8 speed | ✅ Media3's menu | ✅ | ✅ | ✅ | — mpv's | ❌ (AVPlay's speeds are trick play) |
| VIDEO-9 full screen / PiP | ✅ PiP | — | ⚠️ full screen; Mac floats on top (P); iOS: no PiP until VLCKit 4 | ✅ full screen | — mpv's | — |
| VIDEO-10 music pauses | ✅ | ✅ | ✅ | ✅ | ✅ | ✅ |
| VIDEO-11 never blocks | ✅ | ✅ | ⚠️ VLCKit's stop is synchronous; no hang seen | ✅ | — | ✅ |
| VIDEO-13 system controls | ⚠️ not checked | ⚠️ not checked | ✅ Now Playing and remote commands (iPhone: info and commands seen; Mac: media keys pause and resume, music's back on close) | ⚠️ not checked | — mpv's | — (the remote's media keys) |

The watch has no video.
